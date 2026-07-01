package com.digitalwallet.reconciliation.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.UUID;

/** The wallet-ledger's reconciliation view (settlement position + transaction amounts). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LedgerSummary(
        long settlementBalance,
        long totalSystemBalance,
        List<LedgerTxn> transactions
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LedgerTxn(UUID transactionId, String type, String status, long amount, String reference) {
    }
}
