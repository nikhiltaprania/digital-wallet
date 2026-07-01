package com.digitalwallet.ledger.event;

import com.digitalwallet.ledger.domain.Account;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

/**
 * Publishes an {@code AccountCreated} event for the Notification service. Best-effort:
 * a wallet is opened in Postgres regardless, and a missed notification is not a money
 * loss — so this is a direct, fire-and-forget publish (no outbox needed for a non-money
 * notification signal).
 */
@Component
public class AccountEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(AccountEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper objectMapper;
    private final String topic;

    public AccountEventPublisher(KafkaTemplate<String, String> kafka, ObjectMapper objectMapper,
                                 @Value("${app.kafka.account-events-topic:account-events}") String topic) {
        this.kafka = kafka;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    public void accountCreated(Account account) {
        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                    "accountId", account.getId().toString(),
                    "ownerId", account.getOwnerId().toString(),
                    "currency", account.getCurrency()));
            ProducerRecord<String, String> record =
                    new ProducerRecord<>(topic, account.getId().toString(), payload);
            record.headers().add("eventId", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("eventType", "AccountCreated".getBytes(StandardCharsets.UTF_8));
            kafka.send(record);
        } catch (Exception e) {
            log.warn("Failed to publish AccountCreated for {}: {}", account.getId(), e.toString());
        }
    }
}
