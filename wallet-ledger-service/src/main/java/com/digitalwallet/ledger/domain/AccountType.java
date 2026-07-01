package com.digitalwallet.ledger.domain;

/**
 * USER wallets may never go negative. SYSTEM accounts represent money entering or
 * leaving the platform (external funding, settlement) and may be negative, which
 * is what keeps the sum across ALL accounts at exactly zero.
 */
public enum AccountType {
    USER,
    SYSTEM
}
