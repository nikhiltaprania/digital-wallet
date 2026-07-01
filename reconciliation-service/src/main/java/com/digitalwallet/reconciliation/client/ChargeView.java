package com.digitalwallet.reconciliation.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** A charge as reported by the Mock PSP (what the provider actually did). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChargeView(
        String chargeId,
        String idempotencyKey,
        String status,
        long amount,
        String currency
) {
}
