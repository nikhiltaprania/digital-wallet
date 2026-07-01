package com.digitalwallet.orchestration;

import com.digitalwallet.orchestration.consumer.ProcessedEventStore;
import com.digitalwallet.orchestration.domain.OutboxEvent;
import com.digitalwallet.orchestration.outbox.OutboxPublisher;
import com.digitalwallet.orchestration.repository.OutboxEventRepository;
import com.digitalwallet.orchestration.support.AbstractPostgresIT;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.redpanda.RedpandaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Invariant I4 (no dual-write loss) + I6 (idempotent consumer) against a real Kafka
 * (Redpanda). A committed outbox row is published by the polling publisher exactly
 * once and survives until it is (the publisher only marks PUBLISHED after the broker
 * acks); the consumer records it once and ignores a redelivery.
 */
@SpringBootTest
class OutboxPublishIT extends AbstractPostgresIT {

    static final RedpandaContainer REDPANDA = new RedpandaContainer("redpandadata/redpanda:v24.2.7");

    static {
        REDPANDA.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers",
                () -> REDPANDA.getBootstrapServers().replace("PLAINTEXT://", ""));
        // Downstreams are unused here; publish is triggered manually, recovery off.
        registry.add("clients.wallet-ledger.url", () -> "http://localhost:1");
        registry.add("clients.psp.url", () -> "http://localhost:1");
        registry.add("app.outbox.poll-interval-ms", () -> "600000");
        registry.add("app.saga.recovery-interval-ms", () -> "600000");
    }

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private OutboxPublisher publisher;

    @Autowired
    private ProcessedEventStore processed;

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Value("${app.kafka.payment-events-topic}")
    private String topic;

    @Test
    void committedOutboxRowIsPublishedOnceAndConsumedIdempotently() {
        // A saga committed this event but the publisher hadn't run yet (e.g. crash).
        OutboxEvent event = outbox.saveAndFlush(OutboxEvent.pending(
                UUID.randomUUID(), "PaymentCompleted", 1,
                "{\"hello\":\"world\"}", "{\"sagaId\":\"x\"}"));
        UUID eventId = event.getId();

        // The publisher relays it and marks it PUBLISHED only after the broker acks.
        assertThat(publisher.publishBatch(10)).isEqualTo(1);
        assertThat(outbox.findById(eventId)).get()
                .extracting(OutboxEvent::getStatus).isEqualTo(OutboxEvent.Status.PUBLISHED);

        // The idempotent consumer records it exactly once.
        await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(processed.countFor(eventId)).isEqualTo(1L));

        // Re-running the publisher publishes nothing new (row already PUBLISHED).
        assertThat(publisher.publishBatch(10)).isZero();

        // A redelivered copy of the same event is ignored by the consumer (dedup).
        kafka.send(duplicate(eventId)).join();
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(processed.countFor(eventId)).isEqualTo(1L));
    }

    private ProducerRecord<String, String> duplicate(UUID eventId) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, eventId.toString(), "{\"hello\":\"world\"}");
        record.headers().add("eventId", eventId.toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventType", "PaymentCompleted".getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
