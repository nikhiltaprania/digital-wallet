package com.digitalwallet.ledger.service;

import java.util.UUID;

/** A row from the {@code idempotency_key} table. */
public record IdempotencyRecord(
        String key,
        String requestHash,
        String status,
        Integer responseStatus,
        String responseBody,
        UUID transactionId
) {
    public boolean isCompleted() {
        return "COMPLETED".equals(status);
    }
}
