package com.digitalwallet.reconciliation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A single financial anomaly found in a run — typed, severity-tagged, with detail for triage. */
@Entity
@Table(name = "discrepancy")
public class Discrepancy {

    @Id
    private UUID id;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private DiscrepancyType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false)
    private Severity severity;

    @Column(name = "saga_id")
    private UUID sagaId;

    @Column(name = "charge_id")
    private String chargeId;

    @Column(name = "detail", nullable = false, length = 512)
    private String detail;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    protected Discrepancy() {
    }

    public static Discrepancy of(UUID runId, DiscrepancyType type, Severity severity,
                                 UUID sagaId, String chargeId, String detail) {
        Discrepancy d = new Discrepancy();
        d.id = UUID.randomUUID();
        d.runId = runId;
        d.type = type;
        d.severity = severity;
        d.sagaId = sagaId;
        d.chargeId = chargeId;
        d.detail = detail != null && detail.length() > 512 ? detail.substring(0, 512) : detail;
        d.detectedAt = Instant.now();
        return d;
    }

    public UUID getId() {
        return id;
    }

    public UUID getRunId() {
        return runId;
    }

    public DiscrepancyType getType() {
        return type;
    }

    public Severity getSeverity() {
        return severity;
    }

    public UUID getSagaId() {
        return sagaId;
    }

    public String getChargeId() {
        return chargeId;
    }

    public String getDetail() {
        return detail;
    }

    public Instant getDetectedAt() {
        return detectedAt;
    }
}
