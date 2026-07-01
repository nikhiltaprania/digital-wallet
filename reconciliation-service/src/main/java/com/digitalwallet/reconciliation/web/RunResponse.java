package com.digitalwallet.reconciliation.web;

import com.digitalwallet.reconciliation.domain.ReconRun;

import java.time.Instant;
import java.util.UUID;

public record RunResponse(
        UUID runId,
        String status,
        int sagasChecked,
        int chargesChecked,
        int discrepancyCount,
        Long settlementBalance,
        Long expectedSettlement,
        Instant startedAt,
        Instant finishedAt
) {
    public static RunResponse from(ReconRun r) {
        return new RunResponse(r.getId(), r.getStatus().name(), r.getSagasChecked(), r.getChargesChecked(),
                r.getDiscrepancyCount(), r.getSettlementBalance(), r.getExpectedSettlement(),
                r.getStartedAt(), r.getFinishedAt());
    }
}
