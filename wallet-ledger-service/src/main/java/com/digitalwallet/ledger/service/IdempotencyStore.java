package com.digitalwallet.ledger.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Durable idempotency store backed by the {@code idempotency_key} table (ADR-0003).
 *
 * <p>Uses plain SQL (not JPA) on purpose: a direct {@code INSERT} gives exact,
 * predictable unique-violation and row-lock semantics. JPA {@code save()} on an
 * assigned-id entity would SELECT-then-UPDATE and silently miss the concurrent
 * duplicate. All methods participate in the caller's active transaction.
 */
@Component
public class IdempotencyStore {

    private final JdbcTemplate jdbc;

    public IdempotencyStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts an IN_PROGRESS row. Throws {@link org.springframework.dao.DuplicateKeyException}
     * if the key already exists; a concurrent insert of the same key BLOCKS on the
     * primary-key index until the first transaction commits or rolls back.
     */
    public void insertInProgress(String key, String requestHash) {
        jdbc.update(
                "INSERT INTO idempotency_key (idempotency_key, request_hash, status) VALUES (?, ?, 'IN_PROGRESS')",
                key, requestHash);
    }

    public void complete(String key, int responseStatus, String responseBody, UUID transactionId) {
        jdbc.update(
                "UPDATE idempotency_key SET status = 'COMPLETED', response_status = ?, response_body = ?, "
                        + "transaction_id = ? WHERE idempotency_key = ?",
                responseStatus, responseBody, transactionId, key);
    }

    public Optional<IdempotencyRecord> find(String key) {
        return jdbc.query(
                "SELECT idempotency_key, request_hash, status, response_status, response_body, transaction_id "
                        + "FROM idempotency_key WHERE idempotency_key = ?",
                (rs, rowNum) -> new IdempotencyRecord(
                        rs.getString("idempotency_key"),
                        rs.getString("request_hash"),
                        rs.getString("status"),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("response_body"),
                        rs.getObject("transaction_id", UUID.class)),
                key).stream().findFirst();
    }
}
