package com.digitalwallet.ledger.web.dto;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.Vpa;

import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
        UUID accountId,
        UUID ownerId,
        String ownerName,
        // The user's shareable UPI-style address, e.g. alice@wallet (P2, docs/18).
        String vpa,
        String walletNumber,
        String type,
        String currency,
        long balance,
        String status,
        long version,
        Instant createdAt
) {
    public static AccountResponse from(Account a) {
        return new AccountResponse(
                a.getId(),
                a.getOwnerId(),
                a.getOwnerName(),
                Vpa.forUser(a.getOwnerName()),
                a.getWalletNumber(),
                a.getType().name(),
                a.getCurrency(),
                a.getBalance(),
                a.getStatus().name(),
                a.getVersion(),
                a.getCreatedAt());
    }
}
