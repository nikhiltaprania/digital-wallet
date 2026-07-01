package com.digitalwallet.ledger.service;

import com.digitalwallet.ledger.domain.LedgerTransaction;
import com.digitalwallet.ledger.domain.TransactionType;
import com.digitalwallet.ledger.exception.ConcurrencyConflictException;
import com.digitalwallet.ledger.exception.IdempotencyConflictException;
import com.digitalwallet.ledger.web.dto.TransferResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Idempotent wallet-to-wallet transfer (Phase 3). One transaction composes:
 * <ol>
 *   <li>insert the idempotency key (IN_PROGRESS) — the unique-index guard;</li>
 *   <li>verify ownership;</li>
 *   <li>apply the balanced transfer ({@link LedgerService#applyTransfer});</li>
 *   <li>mark the key COMPLETED with the stored response.</li>
 * </ol>
 * A repeated key (sequential or concurrent) cannot move money twice: a concurrent
 * duplicate blocks on the unique index, then replays the original response. A
 * lock conflict (contended accounts) is retried within a bounded budget (ADR-0007).
 */
@Service
public class TransferService {

    private static final int MAX_ATTEMPTS = 5;

    private final LedgerService ledger;
    private final IdempotencyStore idempotency;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    public TransferService(LedgerService ledger,
                           IdempotencyStore idempotency,
                           ObjectMapper objectMapper,
                           PlatformTransactionManager txManager) {
        this.ledger = ledger;
        this.idempotency = idempotency;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    /** Public wallet-to-wallet transfer: ownership-checked, type TRANSFER. */
    public TransferResult transfer(String idempotencyKey, UUID ownerId, TransferCommand cmd) {
        return execute(idempotencyKey, ownerId, cmd, TransactionType.TRANSFER);
    }

    /**
     * Internal money movement for the saga, with an explicit transaction type (e.g.
     * WITHDRAWAL for a debit, REVERSAL for the compensation) and an optional expected
     * source owner. The orchestration passes the authenticated user's id when debiting a
     * wallet, so a service token can only move a user's money with that user's consent;
     * {@code null} (system-sourced moves like reversals/deposits) skips the check.
     */
    public TransferResult internalTransfer(String idempotencyKey, TransferCommand cmd,
                                           TransactionType type, UUID expectedSourceOwner) {
        return execute(idempotencyKey, expectedSourceOwner, cmd, type);
    }

    private TransferResult execute(String idempotencyKey, UUID ownerId, TransferCommand cmd, TransactionType type) {
        if (!StringUtils.hasText(idempotencyKey)) {
            throw new IllegalArgumentException("Idempotency-Key must not be blank");
        }
        String requestHash = canonicalHash(ownerId, cmd, type);

        int attempt = 0;
        while (true) {
            attempt++;
            try {
                return txTemplate.execute(status -> doTransfer(idempotencyKey, requestHash, ownerId, cmd, type));
            } catch (DuplicateKeyException duplicate) {
                // Key already used (committed by the winner) — replay its result.
                return replay(idempotencyKey, requestHash);
            } catch (ObjectOptimisticLockingFailureException | CannotAcquireLockException conflict) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw new ConcurrencyConflictException(
                            "Could not complete transfer after " + MAX_ATTEMPTS + " attempts due to contention");
                }
                backoff(attempt);
            }
        }
    }

    private TransferResult doTransfer(String key, String requestHash, UUID ownerId,
                                      TransferCommand cmd, TransactionType type) {
        // (1) Reserve the key. Throws DuplicateKeyException (or blocks on a concurrent
        //     duplicate) — this is the exactly-once guard.
        idempotency.insertInProgress(key, requestHash);

        // (2) Apply the balanced transfer in this same transaction. Ownership (if an
        //     owner is given) is enforced on the LOCKED source row inside applyTransfer.
        LedgerTransaction txn = ledger.applyTransfer(
                new PostTransactionCommand(
                        cmd.sourceAccountId(), cmd.destinationAccountId(), cmd.amount(),
                        cmd.currency(), type, cmd.reference()),
                ownerId);

        // (3) Store the response and mark the key COMPLETED — all commits together.
        String body = toJson(TransferResponse.of(txn, cmd));
        idempotency.complete(key, 201, body, txn.getId());
        return new TransferResult(201, body, false);
    }

    private TransferResult replay(String key, String requestHash) {
        IdempotencyRecord record = idempotency.find(key)
                .orElseThrow(() -> new ConcurrencyConflictException(
                        "Idempotency record vanished on replay; retry: " + key));
        if (!record.requestHash().equals(requestHash)) {
            throw new IdempotencyConflictException(key);
        }
        if (record.isCompleted()) {
            int statusCode = record.responseStatus() != null ? record.responseStatus() : 200;
            return new TransferResult(statusCode, record.responseBody(), true);
        }
        // A blocking insert that returned a duplicate implies the winner committed,
        // so an IN_PROGRESS row here is a transient race — let the caller retry.
        throw new ConcurrencyConflictException("Idempotent request still in progress; retry: " + key);
    }

    private String toJson(TransferResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize transfer response", e);
        }
    }

    private static String canonicalHash(UUID ownerId, TransferCommand cmd, TransactionType type) {
        String canonical = String.join("|",
                String.valueOf(ownerId),
                String.valueOf(type),
                String.valueOf(cmd.sourceAccountId()),
                String.valueOf(cmd.destinationAccountId()),
                Long.toString(cmd.amount()),
                String.valueOf(cmd.currency()),
                String.valueOf(cmd.reference()));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void backoff(int attempt) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(5L, 15L) * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConcurrencyConflictException("Interrupted during retry backoff");
        }
    }
}
