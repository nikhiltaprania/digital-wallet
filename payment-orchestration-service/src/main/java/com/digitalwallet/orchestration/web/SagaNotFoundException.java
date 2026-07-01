package com.digitalwallet.orchestration.web;

import java.util.UUID;

public class SagaNotFoundException extends RuntimeException {
    public SagaNotFoundException(UUID id) {
        super("Payment/saga not found: " + id);
    }
}
