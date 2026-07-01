package com.digitalwallet.ledger.web.dto;

import java.util.List;
import java.util.UUID;

/**
 * Ledger view for reconciliation: the settlement position, the global zero-sum check,
 * and per-transaction amounts so an independent service can cross-check the books.
 */
public record ReconciliationSummary(
        long settlementBalance,
        long totalSystemBalance,
        List<LedgerTxnView> transactions
) {
    public record LedgerTxnView(UUID transactionId, String type, String status, long amount, String reference) {
    }
}
