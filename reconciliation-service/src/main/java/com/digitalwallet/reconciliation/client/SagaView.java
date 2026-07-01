package com.digitalwallet.reconciliation.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/** A saga record as reported by the orchestration service (the recorded intent + outcome). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SagaView(
        UUID sagaId,
        String state,
        UUID walletId,
        long amount,
        String currency,
        UUID debitTransactionId,
        String chargeId,
        String reference
) {
}
