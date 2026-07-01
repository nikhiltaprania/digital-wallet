package com.digitalwallet.ledger.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Top-up request: credit a wallet from the external-funding account. */
public record DepositRequest(
        @Positive long amount,
        @NotNull @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
        @Size(max = 140) String reference
) {
}
