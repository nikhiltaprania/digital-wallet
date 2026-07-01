package com.digitalwallet.ledger.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

/**
 * Request body for the internal debit/reversal endpoints used by the saga. {@code ownerId}
 * is the authenticated user the orchestration is acting for — on a debit, the wallet must
 * be owned by them; it is ignored for system-sourced reversals.
 */
public record InternalMoveRequest(
        @NotNull UUID walletId,
        @Positive long amount,
        @NotNull @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
        String reference,
        UUID ownerId
) {
}
