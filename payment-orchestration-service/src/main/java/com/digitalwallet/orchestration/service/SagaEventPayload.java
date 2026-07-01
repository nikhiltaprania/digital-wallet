package com.digitalwallet.orchestration.service;

import java.util.UUID;

/** The JSON payload carried by PaymentCompleted / PaymentFailed events. */
public record SagaEventPayload(
        UUID sagaId,
        UUID ownerId,
        UUID walletId,
        long amount,
        String currency,
        String state,
        String reference,
        String failureReason,
        String merchantName,
        String merchantIdentifier
) {
}
