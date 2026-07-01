package com.digitalwallet.ledger.exception;

/** No active wallet matches the recipient handle (username or wallet number) — B2, docs/17. */
public class RecipientNotFoundException extends RuntimeException {
    public RecipientNotFoundException(String handle) {
        super("No wallet found for recipient: " + handle);
    }
}
