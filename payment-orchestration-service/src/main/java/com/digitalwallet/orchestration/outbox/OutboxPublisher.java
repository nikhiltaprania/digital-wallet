package com.digitalwallet.orchestration.outbox;

import com.digitalwallet.orchestration.domain.OutboxEvent;
import com.digitalwallet.orchestration.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * Polling transactional-outbox publisher (ADR-0006). Relays PENDING rows to Kafka and
 * marks them PUBLISHED only AFTER the broker acks — so a crash between the saga commit
 * and the publish simply leaves the row PENDING to be re-sent on restart (at-least-once;
 * the consumer dedups for effectively-once). Debezium CDC is the noted future upgrade.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final ObjectMapper objectMapper;
    private final String topic;

    public OutboxPublisher(OutboxEventRepository outbox,
                           KafkaTemplate<String, String> kafka,
                           PlatformTransactionManager txManager,
                           ObjectMapper objectMapper,
                           @Value("${app.kafka.payment-events-topic:payment-events}") String topic) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.tx = new TransactionTemplate(txManager);
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:1000}")
    public void publishPending() {
        publishBatch(100);
    }

    /** Publishes up to {@code max} pending events. Returns the number published. */
    public int publishBatch(int max) {
        List<OutboxEvent> pending = outbox.findByStatusOrderByCreatedAtAsc(
                OutboxEvent.Status.PENDING, PageRequest.of(0, max));
        int published = 0;
        for (OutboxEvent event : pending) {
            try {
                send(event);
                // Mark published only after a successful broker ack.
                tx.executeWithoutResult(s ->
                        outbox.findById(event.getId()).orElseThrow().markPublished());
                published++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException e) {
                // Broker unreachable: leave PENDING and retry on the next poll.
                log.warn("Outbox publish failed for {}, will retry: {}", event.getId(), e.toString());
                break;
            }
        }
        return published;
    }

    private void send(OutboxEvent event) throws ExecutionException, InterruptedException {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, event.getAggregateId().toString(), event.getPayload());
        record.headers().add("eventId", event.getId().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventVersion",
                Integer.toString(event.getEventVersion()).getBytes(StandardCharsets.UTF_8));
        // Replay the trace context captured when the saga wrote this event, so the
        // consumer's span joins the original payment's trace (docs/09 §1).
        String traceparent = traceparentFrom(event.getHeaders());
        if (traceparent != null) {
            record.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
        }
        kafka.send(record).get();   // block until acked
    }

    private String traceparentFrom(String headersJson) {
        try {
            JsonNode node = objectMapper.readTree(headersJson).get("traceparent");
            return node == null || node.isNull() ? null : node.asText();
        } catch (Exception e) {
            return null;
        }
    }
}
