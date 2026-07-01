package com.digitalwallet.orchestration.consumer;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Idempotent consumer of payment events: it dedups on the event id and applies its side
 * effect at most once, even if Kafka redelivers. A malformed event (missing/!UUID event id)
 * is acknowledged and dropped rather than blocking the partition — a real DLQ is the next step.
 *
 * <p>The {@code notification-service} is the product consumer of these events; this one is
 * kept deliberately as the in-service idempotent consumer that {@code OutboxPublishIT} uses to
 * prove effectively-once delivery (outbox → Kafka → dedup) within the orchestration service's
 * own integration test. It is NOT dead code (docs/16 §A7).
 */
@Component
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);
    private static final String CONSUMER = "orchestration-notifier";

    private final ProcessedEventStore processed;

    public PaymentEventConsumer(ProcessedEventStore processed) {
        this.processed = processed;
    }

    @KafkaListener(topics = "${app.kafka.payment-events-topic:payment-events}",
            groupId = "${app.kafka.consumer-group:orchestration-notifier}")
    public void onMessage(ConsumerRecord<String, String> record) {
        UUID eventId = parseEventId(record);
        if (eventId == null) {
            log.warn("Dropping event with missing/invalid eventId header on topic {}", record.topic());
            return;
        }
        if (!processed.markProcessed(eventId, CONSUMER)) {
            log.info("Duplicate event {} ignored (already processed)", eventId);
            return;
        }
        // Idempotent side effect (here: a log line standing in for a notification).
        log.info("Notification for event {} [{}]: {}", eventId, header(record, "eventType"), record.value());
    }

    private static UUID parseEventId(ConsumerRecord<String, String> record) {
        String raw = header(record, "eventId");
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String header(ConsumerRecord<String, String> record, String key) {
        Header header = record.headers().lastHeader(key);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
