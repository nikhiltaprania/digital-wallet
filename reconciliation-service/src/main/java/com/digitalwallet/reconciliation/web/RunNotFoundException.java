package com.digitalwallet.reconciliation.web;

import java.util.UUID;

public class RunNotFoundException extends RuntimeException {
    public RunNotFoundException(UUID id) {
        super("Reconciliation run not found: " + id);
    }
}
