-- V1 — reconciliation runs + discrepancies.
-- A run is one batch comparison of the three independent sources (ledger, saga, PSP).
-- Each anomaly it finds is a discrepancy row, typed and severity-tagged for triage.

CREATE TABLE recon_run (
    id                 UUID PRIMARY KEY,
    status             VARCHAR(16)  NOT NULL,            -- RUNNING | COMPLETED | FAILED
    sagas_checked      INT          NOT NULL DEFAULT 0,
    charges_checked    INT          NOT NULL DEFAULT 0,
    discrepancy_count  INT          NOT NULL DEFAULT 0,
    settlement_balance BIGINT,
    expected_settlement BIGINT,
    started_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at        TIMESTAMPTZ,
    CONSTRAINT recon_run_status_chk CHECK (status IN ('RUNNING','COMPLETED','FAILED'))
);

CREATE TABLE discrepancy (
    id          UUID PRIMARY KEY,
    run_id      UUID         NOT NULL REFERENCES recon_run(id),
    type        VARCHAR(48)  NOT NULL,
    severity    VARCHAR(16)  NOT NULL,                   -- INFO | WARNING | CRITICAL
    saga_id     UUID,
    charge_id   TEXT,
    detail      VARCHAR(512) NOT NULL,
    detected_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT discrepancy_severity_chk CHECK (severity IN ('INFO','WARNING','CRITICAL'))
);
CREATE INDEX idx_discrepancy_run ON discrepancy(run_id);
