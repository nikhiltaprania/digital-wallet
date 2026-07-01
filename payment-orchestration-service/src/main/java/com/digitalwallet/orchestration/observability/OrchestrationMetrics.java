package com.digitalwallet.orchestration.observability;

import com.digitalwallet.orchestration.domain.OutboxEvent;
import com.digitalwallet.orchestration.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Domain metrics for the saga (docs/09 §2). {@code payments_total{outcome}} counts saga
 * outcomes; {@code outbox_pending} is a gauge over un-published outbox rows — a growing
 * value means the publisher is stuck or Kafka is unreachable.
 */
@Component
public class OrchestrationMetrics {

    private final MeterRegistry registry;

    public OrchestrationMetrics(MeterRegistry registry, OutboxEventRepository outbox) {
        this.registry = registry;
        Gauge.builder("outbox_pending", outbox, r -> r.countByStatus(OutboxEvent.Status.PENDING))
                .description("Outbox events awaiting publication to Kafka")
                .register(registry);
    }

    public void paymentOutcome(String outcome) {
        registry.counter("payments_total", "outcome", outcome).increment();
    }
}
