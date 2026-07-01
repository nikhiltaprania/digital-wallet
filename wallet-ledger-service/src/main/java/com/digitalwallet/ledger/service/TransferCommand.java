package com.digitalwallet.ledger.service;

import java.util.UUID;

/** A wallet-to-wallet transfer request (always type TRANSFER). */
public record TransferCommand(
        UUID sourceAccountId,
        UUID destinationAccountId,
        long amount,
        String currency,
        String reference
) {
}
