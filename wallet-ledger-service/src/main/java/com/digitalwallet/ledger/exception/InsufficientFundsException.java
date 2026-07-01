package com.digitalwallet.ledger.exception;

import java.util.UUID;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException(UUID accountId, long balance, long amount) {
        super("Insufficient funds in account " + accountId + ": balance=" + balance + ", requested=" + amount);
    }
}
