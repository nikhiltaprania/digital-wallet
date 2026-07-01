package com.digitalwallet.ledger.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * A wallet-to-wallet transfer request body (amounts in minor units). Address the recipient by
 * a human handle — username or wallet number (B2, docs/17) — via {@code recipient}; the
 * explicit {@code destinationAccountId} remains supported for internal/test callers. At least
 * one of the two must be provided.
 */
public record TransferRequest(
        @NotNull UUID sourceAccountId,
        UUID destinationAccountId,
        @Size(max = 64) String recipient,
        @Positive long amount,
        @NotNull @Pattern(regexp = "^[A-Za-z]{3}$", message = "currency must be a 3-letter ISO-4217 code")
        String currency,
        @Size(max = 140) String reference
) {
}
