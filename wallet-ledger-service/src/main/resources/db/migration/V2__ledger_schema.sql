-- V2 — the double-entry ledger schema (docs/03-ledger-design.md).
-- Constraints here are the storage-level guard rails that make the §5 invariants
-- impossible to violate even if application logic regresses.

-- ----------------------------------------------------------------- account
CREATE TABLE account (
    id          UUID PRIMARY KEY,
    owner_id    UUID        NOT NULL,
    -- USER wallets may never go negative. SYSTEM accounts (external funding /
    -- settlement) may, since they represent money entering or leaving the
    -- platform — and the sum across ALL accounts therefore stays exactly 0.
    type        VARCHAR(16) NOT NULL DEFAULT 'USER',
    currency    VARCHAR(3)  NOT NULL,
    status      VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    -- Materialized balance in minor units (ADR-0002, ADR-0004). Authoritative for
    -- write decisions; reconciled against SUM(entries) by the invariant test.
    balance     BIGINT      NOT NULL DEFAULT 0,
    version     BIGINT      NOT NULL DEFAULT 0,   -- optimistic lock (@Version)
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT account_type_chk    CHECK (type   IN ('USER','SYSTEM')),
    CONSTRAINT account_status_chk  CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
    CONSTRAINT account_balance_chk CHECK (type = 'SYSTEM' OR balance >= 0)
);
CREATE INDEX idx_account_owner ON account(owner_id);

-- --------------------------------------------------------- ledger_transaction
-- Groups the balanced entries of one money movement.
CREATE TABLE ledger_transaction (
    id              UUID PRIMARY KEY,
    type            VARCHAR(16) NOT NULL,   -- TRANSFER | DEPOSIT | WITHDRAWAL | REVERSAL
    status          VARCHAR(16) NOT NULL,   -- PENDING | COMPLETED | REVERSED
    reverses_txn_id UUID REFERENCES ledger_transaction(id),
    reference       VARCHAR(140),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ledger_txn_type_chk   CHECK (type   IN ('TRANSFER','DEPOSIT','WITHDRAWAL','REVERSAL')),
    CONSTRAINT ledger_txn_status_chk CHECK (status IN ('PENDING','COMPLETED','REVERSED'))
);

-- --------------------------------------------------------------- ledger_entry
-- The immutable source of truth. Direction carries the sign; amount is positive.
CREATE TABLE ledger_entry (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transaction_id  UUID        NOT NULL REFERENCES ledger_transaction(id),
    account_id      UUID        NOT NULL REFERENCES account(id),
    direction       VARCHAR(6)  NOT NULL,
    amount          BIGINT      NOT NULL,
    currency        VARCHAR(3)  NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ledger_entry_direction_chk CHECK (direction IN ('DEBIT','CREDIT')),
    CONSTRAINT ledger_entry_amount_chk    CHECK (amount > 0)
);
CREATE INDEX idx_entry_account ON ledger_entry(account_id, created_at DESC);
CREATE INDEX idx_entry_txn     ON ledger_entry(transaction_id);

-- Append-only enforcement: an entry, once written, can never be changed or
-- removed. Corrections are new reversing transactions (docs/03-ledger-design.md §8).
CREATE OR REPLACE FUNCTION reject_ledger_entry_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'ledger_entry is append-only (no UPDATE/DELETE allowed)';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entry_no_mutation
    BEFORE UPDATE OR DELETE ON ledger_entry
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_entry_mutation();
