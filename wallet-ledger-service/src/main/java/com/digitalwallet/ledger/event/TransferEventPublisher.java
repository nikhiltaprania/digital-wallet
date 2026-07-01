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
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Publishes transfer events for the Notification service so BOTH parties are told (B4, docs/17):
 * a {@code TransferSent} event targeting the sender and a {@code TransferReceived} event
 * targeting the receiver. Best-effort, fire-and-forget — the money already moved in Postgres,
 * and a missed notification is not a money loss (same rationale as AccountCreated).
 */
@Component
public class TransferEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(TransferEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper objectMapper;
    private final String topic;

    public TransferEventPublisher(KafkaTemplate<String, String> kafka, ObjectMapper objectMapper,
                                  @Value("${app.kafka.transfer-events-topic:transfer-events}") String topic) {
        this.kafka = kafka;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    public void transferCompleted(Account sender, Account receiver, long amount, String currency, String reference) {
        publish("TransferSent", sender.getOwnerId(), display(receiver), amount, currency, reference);
        // Skip a duplicate "received" when moving between one's own wallets.
        if (!receiver.getOwnerId().equals(sender.getOwnerId())) {
            publish("TransferReceived", receiver.getOwnerId(), display(sender), amount, currency, reference);
        }
    }

    private void publish(String eventType, UUID userId, String otherName, long amount, String currency, String reference) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("userId", userId.toString());
            payload.put("otherName", otherName);
            payload.put("amount", amount);
            payload.put("currency", currency);
            payload.put("reference", reference == null ? "" : reference);

            ProducerRecord<String, String> record =
                    new ProducerRecord<>(topic, userId.toString(), objectMapper.writeValueAsString(payload));
            record.headers().add("eventId", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("eventType", eventType.getBytes(StandardCharsets.UTF_8));
            kafka.send(record);
        } catch (Exception e) {
            log.warn("Failed to publish {} for user {}: {}", eventType, userId, e.toString());
        }
    }

    private static String display(Account a) {
        if (a.getOwnerName() != null) return a.getOwnerName();
        return a.getWalletNumber() != null ? a.getWalletNumber() : "another wallet";
    }
}
