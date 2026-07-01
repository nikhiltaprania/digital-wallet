package com.digitalwallet.ledger.exception;

/**
 * Thrown when an optimistic-lock conflict could not be resolved within the
 * bounded retry budget (ADR-0007). Surfaces as HTTP 409 so the caller can retry.
 */
public class ConcurrencyConflictException extends RuntimeException {
    public ConcurrencyConflictException(String message) {
        super(message);
    }
}
