-- V4 — merchants for the payment flow (M-series, docs/17).
-- A payment is User→Merchant: the merchant is validated and shown before paying, and recorded
-- on the saga so history/notifications/recon identify it. Seeded with a few demo merchants.

CREATE TABLE merchant (
    id         UUID PRIMARY KEY,
    identifier VARCHAR(64)  NOT NULL UNIQUE,
    name       VARCHAR(120) NOT NULL,
    category   VARCHAR(64),
    active     BOOLEAN      NOT NULL DEFAULT true
);

INSERT INTO merchant (id, identifier, name, category, active) VALUES
    (gen_random_uuid(), 'amazon@merchant',      'Amazon',                  'Shopping',      true),
    (gen_random_uuid(), 'netflix@merchant',     'Netflix',                 'Entertainment', true),
    (gen_random_uuid(), 'swiggy@merchant',      'Swiggy',                  'Food',          true),
    (gen_random_uuid(), 'uber@merchant',        'Uber',                    'Transport',     true),
    (gen_random_uuid(), 'electricity@merchant', 'State Electricity Board', 'Utilities',     true);

-- The merchant a payment was made to, recorded on the saga (denormalized for history/recon).
ALTER TABLE saga_instance ADD COLUMN merchant_identifier VARCHAR(64);
ALTER TABLE saga_instance ADD COLUMN merchant_name       VARCHAR(120);
