-- V1 baseline for the payment-orchestration service.
--
-- Phase 1 introduces NO business tables — it only establishes this service's
-- Flyway migration history. The durable saga schema (saga_instance, saga_step,
-- idempotency_key, processed_event, outbox) lands in Phase 4 as V2+,
-- per docs/06-saga-state-machine.md §3.

DO $$
BEGIN
    RAISE NOTICE 'payment-orchestration baseline applied';
END $$;
