package com.digitalwallet.orchestration.web;

import com.digitalwallet.orchestration.domain.SagaInstance;

import java.util.UUID;

public record PaymentResponse(
        UUID paymentId,
        UUID walletId,
        long amount,
        String currency,
        String merchantName,
        String merchantIdentifier,
        String state,
        UUID debitTransactionId,
        String chargeId,
        String failureReason
) {
    public static PaymentResponse from(SagaInstance saga) {
        return new PaymentResponse(
                saga.getId(),
                saga.getWalletId(),
                saga.getAmount(),
                saga.getCurrency(),
                saga.getMerchantName(),
                saga.getMerchantIdentifier(),
                saga.getState().name(),
                saga.getDebitTxnId(),
                saga.getChargeId(),
                saga.getFailureReason());
    }
}
