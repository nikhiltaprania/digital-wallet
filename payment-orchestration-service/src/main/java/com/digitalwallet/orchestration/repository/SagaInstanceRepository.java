package com.digitalwallet.orchestration.repository;

import com.digitalwallet.orchestration.domain.SagaInstance;
import com.digitalwallet.orchestration.domain.SagaState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SagaInstanceRepository extends JpaRepository<SagaInstance, UUID> {

    Optional<SagaInstance> findByIdempotencyKey(String idempotencyKey);

    /** Non-terminal sagas older than a cutoff — re-driven by the recovery sweep. */
    List<SagaInstance> findByStateInAndUpdatedAtBefore(List<SagaState> states, Instant cutoff);

    /** Saga counts by state — powers the Admin payments summary (docs/15 §11.6). */
    long countByState(SagaState state);
}
