package com.digitalwallet.psp.service;

/** Simulated transient provider error (mapped to HTTP 500). */
public class PspException extends RuntimeException {
    public PspException(String message) {
        super(message);
    }
}
