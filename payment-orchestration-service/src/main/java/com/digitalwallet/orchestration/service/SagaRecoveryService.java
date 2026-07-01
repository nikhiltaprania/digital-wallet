package com.digitalwallet.orchestration.service;

import com.digitalwallet.orchestration.domain.SagaInstance;
import com.digitalwallet.orchestration.domain.SagaState;
import com.digitalwallet.orchestration.repository.SagaInstanceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Crash recovery (docs/06 §5). Periodically finds non-terminal sagas that have been
 * idle too long (e.g. the process died mid-flow) and re-drives them. Safe because every
 * saga step is idempotent — re-issuing a completed step returns its prior result.
 */
@Component
public class SagaRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(SagaRecoveryService.class);
    private static final List<SagaState> NON_TERMINAL = List.of(
            SagaState.STARTED, SagaState.WALLET_DEBITED, SagaState.PSP_CONFIRMED, SagaState.COMPENSATING);

    private final SagaInstanceRepository sagas;
    private final SagaOrchestrator orchestrator;
    private final long staleAfterSeconds;

    public SagaRecoveryService(SagaInstanceRepository sagas,
                               SagaOrchestrator orchestrator,
                               @Value("${app.saga.stale-after-seconds:30}") long staleAfterSeconds) {
        this.sagas = sagas;
        this.orchestrator = orchestrator;
        this.staleAfterSeconds = staleAfterSeconds;
    }

    @Scheduled(fixedDelayString = "${app.saga.recovery-interval-ms:15000}")
    public void recoverStuckSagas() {
        Instant cutoff = Instant.now().minus(Duration.ofSeconds(staleAfterSeconds));
        List<SagaInstance> stuck = sagas.findByStateInAndUpdatedAtBefore(NON_TERMINAL, cutoff);
        for (SagaInstance saga : stuck) {
            try {
                log.info("Recovering stuck saga {} in state {}", saga.getId(), saga.getState());
                orchestrator.drive(saga.getId());
            } catch (Exception e) {
                log.warn("Recovery of saga {} failed, will retry next sweep: {}", saga.getId(), e.toString());
            }
        }
    }
}
