package com.digitalwallet.psp.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record ChargeRequest(
        @Positive long amount,
        @NotNull @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
        String reference
) {
}
