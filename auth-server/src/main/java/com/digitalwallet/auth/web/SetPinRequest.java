package com.digitalwallet.auth.web;

import jakarta.validation.constraints.Pattern;

/** Set or change the 6-digit transaction PIN (P1, docs/18). Exactly six digits. */
public record SetPinRequest(
        @Pattern(regexp = "\\d{6}", message = "PIN must be exactly 6 digits") String pin) {
}
