package com.digitalwallet.orchestration.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record PaymentRequest(
        @NotNull UUID walletId,
        @NotBlank @Size(max = 64) String merchant,
        @Positive long amount,
        @NotNull @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
        @Size(max = 140) String reference
) {
}
