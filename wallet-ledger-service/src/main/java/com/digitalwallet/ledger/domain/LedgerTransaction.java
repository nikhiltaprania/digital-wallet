package com.digitalwallet.ledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Groups the balanced entries of a single money movement. Its entries always sum
 * to zero (docs/03-ledger-design.md). A correction is a new REVERSAL transaction
 * that links back via {@code reversesTxnId} — entries are never edited.
 */
@Entity
@Table(name = "ledger_transaction")
public class LedgerTransaction {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private TransactionStatus status;

    @Column(name = "reverses_txn_id")
    private UUID reversesTxnId;

    @Column(name = "reference", length = 140)
    private String reference;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected LedgerTransaction() {
        // for JPA
    }

    public static LedgerTransaction completed(TransactionType type, String reference) {
        LedgerTransaction t = new LedgerTransaction();
        t.id = UUID.randomUUID();
        t.type = type;
        t.status = TransactionStatus.COMPLETED;
        t.reference = reference;
        t.createdAt = Instant.now();
        return t;
    }

    public UUID getId() {
        return id;
    }

    public TransactionType getType() {
        return type;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public UUID getReversesTxnId() {
        return reversesTxnId;
    }

    public String getReference() {
        return reference;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
