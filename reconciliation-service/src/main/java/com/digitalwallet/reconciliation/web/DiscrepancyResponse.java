package com.digitalwallet.reconciliation.web;

import com.digitalwallet.reconciliation.domain.Discrepancy;

import java.time.Instant;
import java.util.UUID;

public record DiscrepancyResponse(
        UUID id,
        String type,
        String severity,
        UUID sagaId,
        String chargeId,
        String detail,
        Instant detectedAt
) {
    public static DiscrepancyResponse from(Discrepancy d) {
        return new DiscrepancyResponse(d.getId(), d.getType().name(), d.getSeverity().name(),
                d.getSagaId(), d.getChargeId(), d.getDetail(), d.getDetectedAt());
    }
}
