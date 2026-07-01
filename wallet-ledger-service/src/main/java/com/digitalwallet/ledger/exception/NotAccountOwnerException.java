package com.digitalwallet.ledger.exception;

import java.util.UUID;

/**
 * The caller tried to move money from an account they do not own. Surfaces as 403.
 * Ownership is checked server-side against the authenticated subject — never trusted
 * from the request body (docs/08-security-architecture.md §2).
 */
public class NotAccountOwnerException extends RuntimeException {
    public NotAccountOwnerException(UUID accountId) {
        super("Caller does not own account: " + accountId);
    }
}
