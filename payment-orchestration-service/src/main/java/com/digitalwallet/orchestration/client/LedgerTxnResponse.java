package com.digitalwallet.orchestration.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/** Wallet-ledger response carrying the posted transaction id (other fields ignored). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LedgerTxnResponse(UUID transactionId) {
}
