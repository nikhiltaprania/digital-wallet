package com.digitalwallet.reconciliation.service;

import com.digitalwallet.reconciliation.domain.Discrepancy;
import com.digitalwallet.reconciliation.domain.ReconRun;
import com.digitalwallet.reconciliation.domain.Severity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Publishes a ReconciliationCompleted event so the Notification service can alert
 * operators. Best-effort: the run + discrepancies are durably in this service's DB and
 * queryable regardless, so a missed publish is not a lost record (no outbox needed here).
 */
@Component
public class ReconciliationEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper objectMapper;
    private final String topic;

    public ReconciliationEventPublisher(KafkaTemplate<String, String> kafka, ObjectMapper objectMapper,
                                        @Value("${app.kafka.reconciliation-events-topic:reconciliation-events}") String topic) {
        this.kafka = kafka;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    public void publishCompleted(ReconRun run, List<Discrepancy> discrepancies) {
        long critical = discrepancies.stream().filter(d -> d.getSeverity() == Severity.CRITICAL).count();
        // Best-effort: a failed alert must never fail the (already durable) run, so any
        // serialization/broker problem is swallowed and logged.
        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                    "runId", run.getId().toString(),
                    "status", run.getStatus().name(),
                    "discrepancyCount", discrepancies.size(),
                    "criticalCount", critical));
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, run.getId().toString(), payload);
            record.headers().add("eventId", run.getId().toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("eventType", "ReconciliationCompleted".getBytes(StandardCharsets.UTF_8));
            kafka.send(record);
        } catch (Exception e) {
            log.warn("Failed to publish reconciliation event for run {}: {}", run.getId(), e.toString());
        }
    }
}
