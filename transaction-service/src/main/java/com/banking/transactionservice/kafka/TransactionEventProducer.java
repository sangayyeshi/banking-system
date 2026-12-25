
package com.banking.transactionservice.kafka;

import com.banking.common.events.TransactionCompletedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
@RequiredArgsConstructor
@Slf4j
public class TransactionEventProducer {

    private final KafkaTemplate<String, TransactionCompletedEvent> kafkaTemplate;

    @Value("${app.kafka.topic:money-transferred}")
    private String topic;

    public void publishTransactionEvent(TransactionCompletedEvent event) {
        publishTransactionEvent(topic, event);
    }

    public void publishTransactionEvent(
            String targetTopic,
            TransactionCompletedEvent event) {

        try {
            kafkaTemplate.send(
                    targetTopic,
                    event.getTransactionId().toString(),
                    event
            ).get(10, TimeUnit.SECONDS);

            log.info(
                    "Event published successfully. Topic: {}, Transaction ID: {}",
                    targetTopic,
                    event.getTransactionId()
            );

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while publishing transaction event", e
            );

        } catch (ExecutionException | TimeoutException e) {
            log.error(
                    "Failed to publish event. Topic: {}, Transaction ID: {}",
                    targetTopic,
                    event.getTransactionId(),
                    e
            );

            throw new IllegalStateException(
                    "Could not publish transaction event to Kafka", e
            );
        }
    }
}
