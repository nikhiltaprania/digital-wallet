-- V7 — human business identity on wallets (B1, docs/17).
-- Wallets are addressed by username handle and shown with a shareable wallet number; the
-- owner's display name is denormalized here so the ledger can show "who" without calling auth
-- (auth stays the source of truth). UUIDs remain for ownership/traceability.

ALTER TABLE account ADD COLUMN owner_name    VARCHAR(64);
ALTER TABLE account ADD COLUMN wallet_number VARCHAR(16);

-- Unique only among real (non-null) wallet numbers; SYSTEM accounts keep NULL.
CREATE UNIQUE INDEX ux_account_wallet_number ON account (wallet_number) WHERE wallet_number IS NOT NULL;

-- Backfill existing USER wallets with a wallet number (11 digits). Existing rows have no
-- denormalized owner_name (the old tokens carried none) — new wallets populate it going forward.
UPDATE account
   SET wallet_number = lpad(((random() * 89999999999)::bigint + 10000000000)::text, 11, '0')
 WHERE type = 'USER' AND wallet_number IS NULL;
