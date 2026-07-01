package com.digitalwallet.reconciliation.repository;

import com.digitalwallet.reconciliation.domain.Discrepancy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DiscrepancyRepository extends JpaRepository<Discrepancy, UUID> {

    List<Discrepancy> findByRunIdOrderByDetectedAtAsc(UUID runId);
}
