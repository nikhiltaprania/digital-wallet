package com.digitalwallet.ledger.web.dto;

import com.digitalwallet.ledger.domain.Account;
import com.digitalwallet.ledger.domain.LedgerEntry;
import com.digitalwallet.ledger.domain.LedgerTransaction;
import com.digitalwallet.ledger.domain.Vpa;

import java.time.Instant;
import java.util.UUID;

/**
 * A statement line. Enriched with the owning transaction's {@code type} + {@code reference}
 * (R5) and the **counterparty** name + wallet number (B3, docs/17) — so the UI shows "Sent to
 * Bob" / "Received from Alice" instead of bare UUIDs, while {@code transactionId} preserves
 * full traceability. Counterparty is null for system-side movements (top-up, payment, refund).
 */
public record EntryResponse(
        long entryId,
        UUID transactionId,
        UUID accountId,
        String direction,
        long amount,
        String currency,
        String type,
        String reference,
        String counterpartyName,
        // The counterparty's VPA (alice@wallet) when the other side is a user (P2, docs/18).
        String counterpartyVpa,
        String counterpartyWalletNumber,
        Instant createdAt
) {
    public static EntryResponse from(LedgerEntry e, LedgerTransaction t, Account counterparty) {
        boolean userCounterparty = counterparty != null && counterparty.getOwnerName() != null;
        return new EntryResponse(
                e.getId(),
                e.getTransactionId(),
                e.getAccountId(),
                e.getDirection().name(),
                e.getAmount(),
                e.getCurrency(),
                t != null ? t.getType().name() : null,
                t != null ? t.getReference() : null,
                userCounterparty ? counterparty.getOwnerName() : null,
                userCounterparty ? Vpa.forUser(counterparty.getOwnerName()) : null,
                userCounterparty ? counterparty.getWalletNumber() : null,
                e.getCreatedAt());
    }

    public static EntryResponse from(LedgerEntry e, LedgerTransaction t) {
        return from(e, t, null);
    }

    public static EntryResponse from(LedgerEntry e) {
        return from(e, null, null);
    }
}
