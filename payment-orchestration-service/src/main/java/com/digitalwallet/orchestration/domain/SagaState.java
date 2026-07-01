package com.digitalwallet.orchestration.domain;

/** States of the PSP-payment saga (docs/06-saga-state-machine.md §2). */
public enum SagaState {
    STARTED,
    WALLET_DEBITED,
    PSP_CONFIRMED,
    COMPLETED,
    COMPENSATING,
    COMPENSATED,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == COMPENSATED || this == FAILED;
    }
}
