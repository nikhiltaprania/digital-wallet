-- Runs once on first Postgres init (mounted into /docker-entrypoint-initdb.d).
--
-- Enforces "database-per-service" locally (docs/02-data-ownership.md §7): each
-- service gets its OWN logical database and its OWN credentials. No service has
-- grants on another's database, so the boundary is honest even on one container.
-- Moving to physically separate instances later is just a connection-string change.

CREATE USER wallet_user WITH PASSWORD 'wallet_pw';
CREATE DATABASE wallet_ledger OWNER wallet_user;
-- Postgres grants CONNECT to PUBLIC by default; revoke it so ONLY the owning
-- service user can reach this database. This makes the boundary real, not just
-- documented (a foreign service user gets "permission denied for database").
REVOKE CONNECT ON DATABASE wallet_ledger FROM PUBLIC;
GRANT CONNECT ON DATABASE wallet_ledger TO wallet_user;

CREATE USER orchestration_user WITH PASSWORD 'orchestration_pw';
CREATE DATABASE orchestration OWNER orchestration_user;
REVOKE CONNECT ON DATABASE orchestration FROM PUBLIC;
GRANT CONNECT ON DATABASE orchestration TO orchestration_user;

CREATE USER reconciliation_user WITH PASSWORD 'reconciliation_pw';
CREATE DATABASE reconciliation OWNER reconciliation_user;
REVOKE CONNECT ON DATABASE reconciliation FROM PUBLIC;
GRANT CONNECT ON DATABASE reconciliation TO reconciliation_user;

CREATE USER auth_user WITH PASSWORD 'auth_pw';
CREATE DATABASE auth OWNER auth_user;
REVOKE CONNECT ON DATABASE auth FROM PUBLIC;
GRANT CONNECT ON DATABASE auth TO auth_user;
