-- V1 baseline for the wallet-ledger service.
--
-- Phase 1 deliberately introduces NO business tables. Its only job is to
-- establish the Flyway migration history (flyway_schema_history) for this
-- service's database so every later schema change is versioned and ordered.
--
-- The double-entry ledger schema (account, ledger_transaction, ledger_entry,
-- idempotency_key, outbox) and its constraints land in Phase 2 as V2+,
-- per docs/03-ledger-design.md. Keeping the baseline empty makes the very
-- first real schema change a reviewable migration of its own.

DO $$
BEGIN
    RAISE NOTICE 'wallet-ledger baseline applied';
END $$;
