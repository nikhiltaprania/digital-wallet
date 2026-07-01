package com.digitalwallet.orchestration.client;

import java.util.UUID;

/** Request body for the wallet-ledger internal debit/reversal endpoints. */
public record LedgerMoveRequest(UUID walletId, long amount, String currency, String reference, UUID ownerId) {
}
