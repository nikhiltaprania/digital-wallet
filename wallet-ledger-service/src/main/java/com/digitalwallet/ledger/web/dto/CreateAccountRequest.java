package com.digitalwallet.ledger.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Request to open a USER wallet. The owner is taken from the authenticated
 * principal (the JWT {@code sub} claim) — never from the request body
 * (docs/08-security §2).
 */
public record CreateAccountRequest(
        @NotBlank
        @Pattern(regexp = "^[A-Za-z]{3}$", message = "currency must be a 3-letter ISO-4217 code")
        String currency
) {
}
