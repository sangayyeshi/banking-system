
package com.banking.transactionservice.service;

import com.banking.common.Core.AccountResponse;
import com.banking.common.events.TransactionCompletedEvent;
import com.banking.common.expections.InvalidTransactionException;
import com.banking.transactionservice.dto.TransactionRequest;
import com.banking.transactionservice.dto.TransactionResponse;
import com.banking.transactionservice.entity.Transaction;
import com.banking.transactionservice.enumrate.TransactionType;
import com.banking.transactionservice.feign.AccountClient;
import com.banking.transactionservice.kafka.TransactionEventProducer;
import com.banking.transactionservice.repo.TransactionRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TransactionService {

    private final TransactionRepo transactionRepo;
    private final AccountClient accountClient;
    private final TransactionEventProducer transactionEventProducer;

    // 1. Deposit
    public TransactionResponse deposit(TransactionRequest request) {

        AccountResponse account = accountClient.credit(
                request.getAccountId(),
                request.getAmount()
        );

        Transaction transaction = Transaction.builder()
                .accountId(account.getId())
                .type(TransactionType.DEPOSIT)
                .amount(request.getAmount())
                .description(request.getDescription())
                .createdAt(LocalDateTime.now())
                .build();

        Transaction saved = transactionRepo.save(transaction);

        publishEvent(saved, account, null);

        return map(saved);
    }

    // 2. Withdrawal
    public TransactionResponse withdraw(TransactionRequest request) {

        AccountResponse account = accountClient.debit(
                request.getAccountId(),
                request.getAmount()
        );

        Transaction transaction = Transaction.builder()
                .accountId(account.getId())
                .type(TransactionType.WITHDRAW)
                .amount(request.getAmount())
                .description(request.getDescription())
                .createdAt(LocalDateTime.now())
                .build();

        Transaction saved = transactionRepo.save(transaction);

        publishEvent(saved, account, null);

        return map(saved);
    }

    // 3. Transfer
    public TransactionResponse transfer(TransactionRequest request) {

        if (request.getReceiverAccountId() == null) {
            throw new InvalidTransactionException(
                    "Receiver account ID is required for transfer"
            );
        }

        AccountResponse fromAccount = accountClient.getAccountById(
                request.getAccountId()
        );

        AccountResponse toAccount = accountClient.getAccountById(
                request.getReceiverAccountId()
        );

        if (fromAccount.getId().equals(toAccount.getId())) {
            throw new InvalidTransactionException(
                    "Cannot transfer money to the same account"
            );
        }

        // Debit sender and capture updated balance
        AccountResponse senderAfterDebit = accountClient.debit(
                fromAccount.getId(),
                request.getAmount()
        );

        AccountResponse receiverAfterCredit;

        try {
            // Credit receiver and capture updated balance
            receiverAfterCredit = accountClient.credit(
                    toAccount.getId(),
                    request.getAmount()
            );

        } catch (Exception e) {

            // Rollback sender debit if receiver credit fails
            accountClient.credit(
                    fromAccount.getId(),
                    request.getAmount()
            );

            throw e;
        }

        // Save transfer transaction
        Transaction transaction = Transaction.builder()
                .accountId(fromAccount.getId())
                .receiverAccountId(toAccount.getId())
                .type(TransactionType.TRANSFER)
                .amount(request.getAmount())
                .description(request.getDescription())
                .createdAt(LocalDateTime.now())
                .build();

        Transaction saved = transactionRepo.save(transaction);

        // Publish sender notification event
        publishEvent(
                saved,
                senderAfterDebit,
                receiverAfterCredit.getAccountNumber()
        );

        // Publish receiver notification event
        publishEvent(
                saved,
                receiverAfterCredit,
                senderAfterDebit.getAccountNumber()
        );

        return map(saved);
    }

    // Publish transaction event to Kafka
    private void publishEvent(
            Transaction transaction,
            AccountResponse recipient,
            String otherPartyAccountNumber) {

        TransactionCompletedEvent event =
                TransactionCompletedEvent.builder()
                        .transactionId(transaction.getId())
                        .transactionType(transaction.getType().name())
                        .amount(transaction.getAmount())
                        .description(transaction.getDescription())
                        .createdAt(transaction.getCreatedAt())
                        .recipientEmail(recipient.getEmail())
                        .recipientName(recipient.getAccountHolderName())
                        .recipientAccountNumber(recipient.getAccountNumber())
                        .otherPartyAccountNumber(otherPartyAccountNumber)
                        .balanceAfterTransaction(recipient.getBalance())
                        .build();

        transactionEventProducer.publishTransactionEvent(event);
    }

    // 4. Get transaction history by account
    public List<TransactionResponse> getTransactionsByAccountId(Long accountId) {

        return transactionRepo
                .findByAccountIdOrReceiverAccountIdOrderByCreatedAtDesc(
                        accountId,
                        accountId
                )
                .stream()
                .map(this::map)
                .toList();
    }

    // Map Transaction to TransactionResponse
    public TransactionResponse map(Transaction transaction) {

        return TransactionResponse.builder()
                .id(transaction.getId())
                .accountId(transaction.getAccountId())
                .receiverAccountId(transaction.getReceiverAccountId())
                .amount(transaction.getAmount())
                .transactionType(transaction.getType().name())
                .description(transaction.getDescription())
                .createdAt(transaction.getCreatedAt())
                .build();
    }
}
