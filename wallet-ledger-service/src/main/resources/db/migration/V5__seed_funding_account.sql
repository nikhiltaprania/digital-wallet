-- V5 — a well-known EXTERNAL-FUNDING SYSTEM account.
--
-- A wallet top-up moves money from this account INTO the user's wallet (modelling
-- funds entering the platform). As a SYSTEM account it may go negative, so the sum
-- across all accounts stays exactly zero. In production this inbound flow would itself
-- be a PSP-backed saga; this endpoint is the minimal funding primitive for the MVP.

INSERT INTO account (id, owner_id, type, currency, status, balance, version)
VALUES ('00000000-0000-0000-0000-000000000002',
        '00000000-0000-0000-0000-000000000000',
        'SYSTEM', 'USD', 'ACTIVE', 0, 0);
