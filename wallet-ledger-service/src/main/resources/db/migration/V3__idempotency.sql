-- V3 — durable idempotency for money-moving endpoints (docs/03-ledger-design.md §2,
-- ADR-0003). The PRIMARY KEY is the exactly-once guarantee: a repeated key cannot
-- insert twice, and a concurrent duplicate insert BLOCKS on the unique index until
-- the first request commits — at which point it sees the stored result and replays it.
--
-- Written/updated in the SAME transaction as the transfer it guards, so the key and
-- the money movement commit together or not at all. (Redis is only a future fast-path
-- in front of this row; correctness never depends on it — docs/07-caching-strategy.md.)

CREATE TABLE idempotency_key (
    idempotency_key TEXT PRIMARY KEY,
    request_hash    VARCHAR(64) NOT NULL,         -- SHA-256 of the canonical request
    status          VARCHAR(16) NOT NULL,         -- IN_PROGRESS | COMPLETED
    response_status INT,                           -- HTTP status to replay
    response_body   TEXT,                          -- original response body to replay verbatim
    transaction_id  UUID REFERENCES ledger_transaction(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT idempotency_status_chk CHECK (status IN ('IN_PROGRESS','COMPLETED'))
);
