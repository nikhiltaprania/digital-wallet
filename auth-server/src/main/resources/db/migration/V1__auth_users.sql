-- V1 — persisted user store for the auth-server (R1, docs/16 §A3).
-- Passwords are stored only as BCrypt hashes. The id is the stable JWT subject used by
-- every resource server for ownership checks. Roles are comma-separated; ROLE_ADMIN is
-- provisioned (seeded), never granted at self-registration.

CREATE TABLE app_user (
    id            UUID PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    roles         VARCHAR(128) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
