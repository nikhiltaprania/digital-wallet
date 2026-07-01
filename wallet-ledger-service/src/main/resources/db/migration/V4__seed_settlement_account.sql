-- V4 — a well-known PSP-settlement SYSTEM account.
--
-- A PSP-bound payment debits the user's wallet INTO this account; a compensation
-- reverses it back OUT. As a SYSTEM account it may hold any balance, so the sum
-- across all accounts stays exactly zero (double-entry invariant preserved).
-- Single-currency (USD) for the MVP; a per-currency settlement account is the
-- natural extension when multi-currency lands.

INSERT INTO account (id, owner_id, type, currency, status, balance, version)
VALUES ('00000000-0000-0000-0000-000000000001',
        '00000000-0000-0000-0000-000000000000',
        'SYSTEM', 'USD', 'ACTIVE', 0, 0);
