-- V2 — durable saga state + transactional outbox + consumer dedup
-- (docs/06-saga-state-machine.md §3, docs/05-sequence-and-events.md §B).
--
-- The saga state change and its outbound event are written to saga_instance and
-- outbox in the SAME local transaction (no dual-write). A polling publisher relays
-- PENDING outbox rows to Kafka and marks them PUBLISHED, so the event survives a
-- crash between commit and publish. Consumers dedup via processed_event.

CREATE TABLE saga_instance (
    id              UUID PRIMARY KEY,
    type            VARCHAR(32)  NOT NULL,           -- PSP_PAYMENT
    state           VARCHAR(32)  NOT NULL,
    idempotency_key TEXT UNIQUE,                     -- one saga per client key
    wallet_id       UUID         NOT NULL,
    amount          BIGINT       NOT NULL,
    currency        VARCHAR(3)   NOT NULL,
    reference       VARCHAR(140),
    debit_txn_id    UUID,                            -- wallet-ledger debit (for compensation)
    charge_id       TEXT,                            -- PSP charge id
    failure_reason  VARCHAR(255),
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT saga_state_chk CHECK (state IN
        ('STARTED','WALLET_DEBITED','PSP_CONFIRMED','COMPLETED','COMPENSATING','COMPENSATED','FAILED'))
);

CREATE TABLE outbox (
    id            UUID PRIMARY KEY,
    aggregate_id  UUID         NOT NULL,
    event_type    VARCHAR(64)  NOT NULL,
    event_version INT          NOT NULL DEFAULT 1,
    payload       TEXT         NOT NULL,
    headers       TEXT         NOT NULL,             -- trace context / correlation id
    status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    published_at  TIMESTAMPTZ,
    CONSTRAINT outbox_status_chk CHECK (status IN ('PENDING','PUBLISHED'))
);
CREATE INDEX idx_outbox_pending ON outbox(status, created_at) WHERE status = 'PENDING';

-- Idempotent-consumer dedup: a redelivered event is applied at most once per consumer.
CREATE TABLE processed_event (
    event_id     UUID         NOT NULL,
    consumer     VARCHAR(64)  NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, consumer)
);
