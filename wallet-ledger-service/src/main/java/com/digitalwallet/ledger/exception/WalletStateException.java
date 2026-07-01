package com.digitalwallet.ledger.exception;

/**
 * An invalid wallet-lifecycle transition (R3) — e.g. closing a wallet that still holds a
 * balance, or unfreezing one that isn't frozen. Mapped to 409 Conflict.
 */
public class WalletStateException extends RuntimeException {
    public WalletStateException(String message) {
        super(message);
    }
}
