package com.digitalwallet.reconciliation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One reconciliation batch: what it checked, what it found, and the settlement position. */
@Entity
@Table(name = "recon_run")
public class ReconRun {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private RunStatus status;

    @Column(name = "sagas_checked", nullable = false)
    private int sagasChecked;

    @Column(name = "charges_checked", nullable = false)
    private int chargesChecked;

    @Column(name = "discrepancy_count", nullable = false)
    private int discrepancyCount;

    @Column(name = "settlement_balance")
    private Long settlementBalance;

    @Column(name = "expected_settlement")
    private Long expectedSettlement;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected ReconRun() {
    }

    public static ReconRun started() {
        ReconRun r = new ReconRun();
        r.id = UUID.randomUUID();
        r.status = RunStatus.RUNNING;
        r.startedAt = Instant.now();
        return r;
    }

    public void complete(int sagasChecked, int chargesChecked, int discrepancyCount,
                         long settlementBalance, long expectedSettlement) {
        this.sagasChecked = sagasChecked;
        this.chargesChecked = chargesChecked;
        this.discrepancyCount = discrepancyCount;
        this.settlementBalance = settlementBalance;
        this.expectedSettlement = expectedSettlement;
        this.status = RunStatus.COMPLETED;
        this.finishedAt = Instant.now();
    }

    public void fail() {
        this.status = RunStatus.FAILED;
        this.finishedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public RunStatus getStatus() {
        return status;
    }

    public int getSagasChecked() {
        return sagasChecked;
    }

    public int getChargesChecked() {
        return chargesChecked;
    }

    public int getDiscrepancyCount() {
        return discrepancyCount;
    }

    public Long getSettlementBalance() {
        return settlementBalance;
    }

    public Long getExpectedSettlement() {
        return expectedSettlement;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
