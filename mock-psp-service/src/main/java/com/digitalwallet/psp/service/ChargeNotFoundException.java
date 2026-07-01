package com.digitalwallet.psp.service;

/** No charge exists for the given id (mapped to HTTP 404). */
public class ChargeNotFoundException extends RuntimeException {
    public ChargeNotFoundException(String chargeId) {
        super("Charge not found: " + chargeId);
    }
}
