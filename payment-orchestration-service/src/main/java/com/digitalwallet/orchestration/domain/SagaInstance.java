package com.digitalwallet.orchestration.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable saga state for one PSP payment. Every transition is persisted (with its
 * outbox event in the same transaction), so the orchestrator is a deterministic
 * function of stored state and can resume after a crash (docs/06 §5).
 */
@Entity
@Table(name = "saga_instance")
public class SagaInstance {

    @Id
    private UUID id;

    @Column(name = "type", nullable = false)
    private String type;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false)
    private SagaState state;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(name = "wallet_id", nullable = false)
    private UUID walletId;

    @Column(name = "amount", nullable = false)
    private long amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "reference", length = 140)
    private String reference;

    @Column(name = "merchant_identifier", length = 64)
    private String merchantIdentifier;

    @Column(name = "merchant_name", length = 120)
    private String merchantName;

    @Column(name = "debit_txn_id")
    private UUID debitTxnId;

    @Column(name = "charge_id")
    private String chargeId;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SagaInstance() {
        // for JPA
    }

    public static SagaInstance start(String idempotencyKey, UUID ownerId, UUID walletId, long amount,
                                     String currency, String merchantIdentifier, String merchantName,
                                     String reference) {
        SagaInstance s = new SagaInstance();
        s.id = UUID.randomUUID();
        s.type = "PSP_PAYMENT";
        s.state = SagaState.STARTED;
        s.idempotencyKey = idempotencyKey;
        s.ownerId = ownerId;
        s.walletId = walletId;
        s.amount = amount;
        s.currency = currency;
        s.merchantIdentifier = merchantIdentifier;
        s.merchantName = merchantName;
        s.reference = reference;
        Instant now = Instant.now();
        s.createdAt = now;
        s.updatedAt = now;
        return s;
    }

    public void walletDebited(UUID debitTxnId) {
        this.debitTxnId = debitTxnId;
        transition(SagaState.WALLET_DEBITED);
    }

    public void pspConfirmed(String chargeId) {
        this.chargeId = chargeId;
        transition(SagaState.PSP_CONFIRMED);
    }

    public void completed() {
        transition(SagaState.COMPLETED);
    }

    public void compensating(String reason) {
        this.failureReason = truncate(reason);
        transition(SagaState.COMPENSATING);
    }

    public void compensated() {
        transition(SagaState.COMPENSATED);
    }

    public void failed(String reason) {
        this.failureReason = truncate(reason);
        transition(SagaState.FAILED);
    }

    private void transition(SagaState next) {
        this.state = next;
        this.updatedAt = Instant.now();
    }

    private static String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 255 ? s.substring(0, 255) : s;
    }

    public UUID getId() {
        return id;
    }

    public String getType() {
        return type;
    }

    public SagaState getState() {
        return state;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public UUID getWalletId() {
        return walletId;
    }

    public long getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getReference() {
        return reference;
    }

    public String getMerchantIdentifier() {
        return merchantIdentifier;
    }

    public String getMerchantName() {
        return merchantName;
    }

    public UUID getDebitTxnId() {
        return debitTxnId;
    }

    public String getChargeId() {
        return chargeId;
    }

    public String getFailureReason() {
        return failureReason;
    }
}
