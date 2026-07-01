package com.digitalwallet.ledger.domain;

/**
 * The sign of a ledger entry. Amounts are always stored positive; the direction
 * determines whether the entry adds to or subtracts from an account's balance.
 */
public enum Direction {
    DEBIT,
    CREDIT
}
