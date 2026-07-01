package com.digitalwallet.reconciliation.repository;

import com.digitalwallet.reconciliation.domain.ReconRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReconRunRepository extends JpaRepository<ReconRun, UUID> {

    Page<ReconRun> findAllByOrderByStartedAtDesc(Pageable pageable);
}
