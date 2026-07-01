-- V3 — record which authenticated user a payment saga is acting for, so the wallet
-- debit can be authorized against that user's ownership at the ledger (docs/08 §2).
ALTER TABLE saga_instance ADD COLUMN owner_id UUID;
