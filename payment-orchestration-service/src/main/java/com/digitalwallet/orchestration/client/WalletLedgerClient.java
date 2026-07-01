package com.digitalwallet.orchestration.client;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.UUID;

/**
 * Calls the wallet-ledger internal money-movement endpoints. Both calls are
 * idempotent (keyed by a saga-derived Idempotency-Key), so re-driving a saga step
 * after a crash re-issues the same call without moving money twice (docs/06 §5).
 */
@Component
public class WalletLedgerClient {

    private final RestClient walletLedger;

    public WalletLedgerClient(RestClient walletLedgerRestClient) {
        this.walletLedger = walletLedgerRestClient;
    }

    /** Debit the wallet (wallet -> PSP-settlement) on behalf of {@code ownerId}. Returns the ledger transaction id. */
    public UUID debit(UUID ownerId, UUID walletId, long amount, String currency, String reference, String idempotencyKey) {
        LedgerTxnResponse response = walletLedger.post()
                .uri("/internal/v1/debits")
                .header("Idempotency-Key", idempotencyKey)
                .body(new LedgerMoveRequest(walletId, amount, currency, reference, ownerId))
                .retrieve()
                .body(LedgerTxnResponse.class);
        return response == null ? null : response.transactionId();
    }

    /** Compensation: reverse the debit (PSP-settlement -> wallet). System-sourced, idempotent. */
    public UUID reverse(UUID walletId, long amount, String currency, String reference, String idempotencyKey) {
        LedgerTxnResponse response = walletLedger.post()
                .uri("/internal/v1/reversals")
                .header("Idempotency-Key", idempotencyKey)
                .body(new LedgerMoveRequest(walletId, amount, currency, reference, null))
                .retrieve()
                .body(LedgerTxnResponse.class);
        return response == null ? null : response.transactionId();
    }
}
