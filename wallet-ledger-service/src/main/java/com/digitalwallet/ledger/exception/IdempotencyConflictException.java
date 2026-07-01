package com.digitalwallet.ledger.exception;

/**
 * The same Idempotency-Key was reused with a different request body (docs/04). The
 * original effect stands; the new, conflicting request is rejected with 409.
 */
public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException(String key) {
        super("Idempotency-Key reused with a different request: " + key);
    }
}
