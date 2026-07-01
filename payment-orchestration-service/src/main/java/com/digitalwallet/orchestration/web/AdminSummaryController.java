package com.digitalwallet.orchestration.web;

import com.digitalwallet.orchestration.domain.OutboxEvent;
import com.digitalwallet.orchestration.domain.SagaState;
import com.digitalwallet.orchestration.repository.OutboxEventRepository;
import com.digitalwallet.orchestration.repository.SagaInstanceRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operational read model for the Admin dashboard (docs/15 §11.6): payment outcome counts
 * and the outbox backlog. ROLE_ADMIN (enforced in SecurityConfig). Reached via the gateway's
 * existing {@code /api/v1/payments/**} route — the literal {@code /summary} path takes
 * precedence over {@code /{paymentId}}.
 */
@RestController
@RequestMapping("/api/v1/payments")
public class AdminSummaryController {

    private final SagaInstanceRepository sagas;
    private final OutboxEventRepository outbox;

    public AdminSummaryController(SagaInstanceRepository sagas, OutboxEventRepository outbox) {
        this.sagas = sagas;
        this.outbox = outbox;
    }

    @GetMapping("/summary")
    public PaymentsSummary summary() {
        long inFlight = sagas.countByState(SagaState.STARTED)
                + sagas.countByState(SagaState.WALLET_DEBITED)
                + sagas.countByState(SagaState.PSP_CONFIRMED)
                + sagas.countByState(SagaState.COMPENSATING);
        return new PaymentsSummary(
                sagas.countByState(SagaState.COMPLETED),
                sagas.countByState(SagaState.COMPENSATED),
                sagas.countByState(SagaState.FAILED),
                inFlight,
                outbox.countByStatus(OutboxEvent.Status.PENDING));
    }

    public record PaymentsSummary(long completed, long compensated, long failed, long inFlight, long outboxPending) {
    }
}
