-- V5 — unify merchant identifiers into the UPI-style @wallet namespace (P2, docs/18).
-- Before: amazon@merchant.  After: merchant.amazon@wallet — one namespace for users
-- (alice@wallet) and merchants (merchant.amazon@wallet), the merchant. prefix distinguishing
-- a business from a person. Transforms every seeded identifier deterministically; existing
-- saga_instance.merchant_identifier rows are historical audit data and are left untouched.
UPDATE merchant
SET identifier = 'merchant.' || split_part(identifier, '@', 1) || '@wallet'
WHERE identifier LIKE '%@merchant';
