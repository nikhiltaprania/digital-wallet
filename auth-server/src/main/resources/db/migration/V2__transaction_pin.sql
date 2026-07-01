-- V2 — transaction PIN (P1, docs/18). A separate 6-digit PIN authorizes money movement,
-- distinct from the login password. Stored ONLY as a BCrypt hash (never plaintext), like
-- the password. Nullable: existing/new users have no PIN until they set one; the money
-- services reject a transfer/payment/close until a PIN-backed step-up token is presented.
ALTER TABLE app_user ADD COLUMN pin_hash VARCHAR(100);
