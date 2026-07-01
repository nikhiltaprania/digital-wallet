package com.digitalwallet.ledger.service;

import com.digitalwallet.ledger.domain.TransactionType;

import java.util.UUID;

/**
 * A request to post one balanced double-entry transaction: move {@code amount}
 * (minor units) from {@code sourceAccountId} (DEBIT) to {@code destinationAccountId}
 * (CREDIT). Same-currency only in the MVP (ADR-0004).
 */
public record PostTransactionCommand(
        UUID sourceAccountId,
        UUID destinationAccountId,
        long amount,
        String currency,
        TransactionType type,
        String reference
) {
    public PostTransactionCommand {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive (minor units)");
        }
        if (sourceAccountId.equals(destinationAccountId)) {
            throw new IllegalArgumentException("source and destination must differ");
        }
    }
}
