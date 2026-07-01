package com.digitalwallet.auth.web;

import jakarta.validation.constraints.Pattern;

/** Verify the transaction PIN to obtain a short-lived step-up token (P1, docs/18). */
public record VerifyPinRequest(
        @Pattern(regexp = "\\d{6}", message = "PIN must be exactly 6 digits") String pin) {
}
