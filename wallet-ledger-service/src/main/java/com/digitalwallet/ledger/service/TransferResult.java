package com.digitalwallet.ledger.service;

/**
 * The outcome of a transfer attempt. {@code body} is the JSON response (stored and
 * replayed verbatim on a duplicate key, so a replay is byte-identical to the
 * original). {@code replayed} indicates the key had already been processed.
 */
public record TransferResult(int status, String body, boolean replayed) {
}
