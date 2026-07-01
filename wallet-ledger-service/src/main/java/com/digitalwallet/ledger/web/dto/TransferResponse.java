package com.digitalwallet.ledger.web.dto;

import com.digitalwallet.ledger.domain.LedgerTransaction;
import com.digitalwallet.ledger.service.TransferCommand;

import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
        UUID transactionId,
        String status,
        UUID sourceAccountId,
        UUID destinationAccountId,
        long amount,
        String currency,
        String reference,
        Instant createdAt
) {
    public static TransferResponse of(LedgerTransaction txn, TransferCommand cmd) {
        return new TransferResponse(
                txn.getId(),
                txn.getStatus().name(),
                cmd.sourceAccountId(),
                cmd.destinationAccountId(),
                cmd.amount(),
                cmd.currency() == null ? null : cmd.currency().trim().toUpperCase(),
                cmd.reference(),
                txn.getCreatedAt());
    }
}
