-- V6 — standardize the platform on a single currency: INR (R4, docs/16 §A5).
--
-- Multi-currency without an FX engine was misleading (you can't meaningfully move money
-- between a USD and an EUR wallet with no exchange rates). We commit to one currency. The
-- two well-known SYSTEM accounts were seeded USD (V4/V5); flip them to INR so deposits and
-- PSP payments to INR wallets currency-match. (Historical entries keep their own currency.)

UPDATE account SET currency = 'INR', updated_at = now()
WHERE id IN ('00000000-0000-0000-0000-000000000001',   -- PSP-settlement
             '00000000-0000-0000-0000-000000000002');  -- external-funding
