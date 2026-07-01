package com.digitalwallet.orchestration.web;

import com.digitalwallet.orchestration.domain.SagaInstance;

import java.util.UUID;

/** Read-only saga projection for reconciliation (the recorded intent + outcome). */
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
    public static SagaView from(SagaInstance s) {
        return new SagaView(s.getId(), s.getState().name(), s.getWalletId(), s.getAmount(),
                s.getCurrency(), s.getDebitTxnId(), s.getChargeId(), s.getReference());
    }
}
