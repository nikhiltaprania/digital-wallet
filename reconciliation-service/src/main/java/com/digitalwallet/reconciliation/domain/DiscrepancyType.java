package com.digitalwallet.reconciliation.domain;

/** The financial anomalies reconciliation can detect across ledger / saga / PSP. */
public enum DiscrepancyType {
    COMPLETED_WITHOUT_AUTHORIZED_CHARGE,   // saga COMPLETED but the PSP charge isn't AUTHORIZED
    COMPLETED_WITHOUT_LEDGER_DEBIT,        // saga COMPLETED but no matching ledger debit
    AMOUNT_MISMATCH,                       // saga / ledger / PSP amounts disagree
    COMPENSATED_WITH_ACTIVE_CHARGE,        // saga COMPENSATED but the charge was left authorized (failed compensation)
    ORPHAN_CHARGE,                         // an AUTHORIZED charge with no completed saga
    SETTLEMENT_IMBALANCE,                  // settlement balance != expected (sum of completed payments)
    LEDGER_NOT_BALANCED                    // sum of all account balances != 0 (the double-entry invariant)
}
