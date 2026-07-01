package com.digitalwallet.psp.domain;

/** An in-memory charge record. Status is mutable only via refund. */
public class Charge {

    public enum Status { AUTHORIZED, DECLINED, REFUNDED }

    private final String chargeId;
    private final String idempotencyKey;
    private final long amount;
    private final String currency;
    private final String reference;
    private final String providerRef;
    private volatile Status status;

    public Charge(String chargeId, String idempotencyKey, long amount, String currency,
                  String reference, String providerRef, Status status) {
        this.chargeId = chargeId;
        this.idempotencyKey = idempotencyKey;
        this.amount = amount;
        this.currency = currency;
        this.reference = reference;
        this.providerRef = providerRef;
        this.status = status;
    }

    public String getChargeId() {
        return chargeId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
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

    public String getProviderRef() {
        return providerRef;
    }

    public Status getStatus() {
        return status;
    }

    public void markRefunded() {
        this.status = Status.REFUNDED;
    }
}
