# Decision Log (ADRs)

A running log of non-obvious decisions. One short entry each: **context · decision · alternatives rejected · consequences.** New ADRs are appended as the project evolves; superseding is explicit, never silent.

| ADR | Title | Status |
|---|---|---|
| 0001 | Microservices by capability + monorepo | Accepted |
| 0002 | Materialized balance + immutable entries | Accepted |
| 0003 | Idempotency: durable DB key + Redis fast-path | Accepted |
| 0004 | Money as BIGINT minor units; same-currency MVP | Accepted |
| 0005 | Orchestration saga, not choreography | Accepted |
| 0006 | Polling transactional outbox for v1 | Accepted |
| 0007 | Optimistic-by-default concurrency + deterministic lock order | Accepted |
| 0008 | Build tool: Maven (chosen by owner; superseded original Gradle pick) | Accepted |
| 0009 | Validate-only auth; defer mTLS & full IdP | Accepted |
| 0010 | Redpanda locally for Kafka | Accepted |
| 0011 | Mock PSP is in-memory; saga drive is synchronous (MVP) | Accepted |
| 0012 | Don't provision unused infra (Redis/Mongo); use framework JWT authorities converter | Accepted |

---

## ADR-0001 — Microservices by business capability, in a monorepo
**Context.** The brief mandates true microservices with database-per-service, but warns against decorative services and shared schemas.
**Decision.** Four MVP services decomposed by *capability with a transactional boundary* (gateway, wallet/ledger, orchestration, mock-PSP), each owning its DB, in a single multi-module Gradle repo. Boundaries enforced in code (no cross-service entity imports, DTO/event-only communication, per-service Flyway).
**Rejected.** (a) Finer split (separate account/transfer/history services) — would force distributed transactions over one ACID invariant. (b) Polyrepo — adds coordination cost for cross-cutting contract changes with no boundary benefit at this scale.
**Consequences.** Strong boundaries with low operational friction; one PR can evolve an event contract across producer+consumer; physical DB separation is a connection-string change away.

## ADR-0002 — Materialized balance column alongside an immutable entry table
**Context.** Balance can be derived (`SUM(entries)`) or materialized. Derivation is always correct but O(n) per read; materialization is fast but can drift.
**Decision.** Keep the append-only `ledger_entry` table as truth **and** a `balance` column on `account`, both updated in the same transaction. An invariant test (and Phase-5 reconciliation) continuously asserts `balance == SUM(signed entries)`; a metric pages if violated.
**Rejected.** Pure-derived balances — unacceptable read cost and lock duration under the contention we must handle.
**Consequences.** O(1) authoritative balance for write decisions; full immutable audit trail retained; drift becomes a loud, tested alarm rather than silent corruption.

## ADR-0003 — Idempotency via durable unique DB key, Redis as fast-path
**Context.** Every mutation must be exactly-once under client retries and at-least-once delivery.
**Decision.** Each service persists an `idempotency_key` row with a **unique constraint**, written inside the money transaction; the original response is stored and replayed. Redis caches completed responses as an optimization.
**Rejected.** (a) Redis-only idempotency — loses the guarantee on cache eviction/restart. (b) A central idempotency microservice — single point of failure on every write.
**Consequences.** Exactly-once holds even with a cold/wiped cache; concurrent same-key requests resolve via the unique constraint; correctness never depends on Redis.

## ADR-0004 — Money as BIGINT minor units; same-currency transfers in MVP
**Context.** Floating point cannot represent money safely; multi-currency adds FX + rounding policy.
**Decision.** Amounts are `BIGINT` minor units with explicit ISO-4217 currency; entries store positive amounts with a `DEBIT`/`CREDIT` direction. MVP transfers are same-currency only.
**Rejected.** (a) `double`/`float` — rounding errors, non-negotiable no. (b) Cross-currency now — pulls FX pricing and rounding into a correctness-first MVP prematurely.
**Consequences.** Exact arithmetic; simple invariants; FX is a clean, deferred extension with its own ADR when needed.

## ADR-0005 — Orchestration saga, not choreography
**Context.** Cross-service money flows (ledger ↔ PSP) need coordinated, compensatable, auditable state.
**Decision.** A central orchestrator owns a durable, queryable state machine and runs ordered compensations.
**Rejected.** Choreography — scatters flow state across services; "what compensates what, in what order" becomes emergent and hard to audit; wrong trade when money correctness and traceability dominate.
**Consequences.** Explicit "where is this payment" state, deterministic compensation, centralized audit/recovery; modest coupling at the orchestrator, accepted deliberately.

## ADR-0006 — Polling transactional outbox for v1 (CDC deferred)
**Context.** State change and its event must not be a dual write; we need at-least-once to Kafka surviving crashes.
**Decision.** Write an `outbox` row in the same transaction; a scheduled poller publishes pending rows and marks them published. Consumers dedup via `processed_event` ⇒ effectively-once.
**Rejected.** (a) Direct publish from the app — classic dual-write loss. (b) Debezium CDC now — more infra/operational weight than a v1 needs.
**Consequences.** Simple, robust, no extra infra; minor publish latency and a poller to operate; **Debezium CDC is a noted future ADR** to remove the poller at scale.

## ADR-0007 — Optimistic locking by default; pessimistic on proven contention; deterministic lock order
**Context.** Must prevent lost updates/double-spend without crippling throughput, and avoid deadlocks on transfers that lock two rows.
**Decision.** Default to optimistic `@Version` + bounded retry; switch a path to pessimistic `SELECT … FOR UPDATE` only where measured contention justifies it. Multi-row locks are always acquired in deterministic id order.
**Rejected.** (a) Pessimistic everywhere — needless contention/throughput loss on the common case. (b) No lock ordering — opposing transfers (A→B, B→A) deadlock.
**Consequences.** Correct under heavy concurrency, good throughput on the common path, deadlock structurally impossible on the transfer path; a small retry budget to tune.

## ADR-0008 — Build tool: Maven
**Context.** Multi-module build; brief asks to pick one and justify. The Phase-0 draft recommended Gradle as a close call.
**Decision.** **Maven**, chosen by the project owner. Implemented as a multi-module reactor with a parent aggregator POM (`spring-boot-starter-parent` 3.3.5, Spring Cloud BOM 2023.0.3, Testcontainers BOM), one module per service. Builds run via the bundled Maven wrapper / a pinned `maven:3.9.9-eclipse-temurin-21` image.
**Rejected.** Gradle — fine ergonomics and faster incremental builds, but Maven is more ubiquitous in Spring shops, more immediately readable to reviewers, and the incremental-build edge doesn't matter at this module count. (This supersedes the original Phase-0 Gradle recommendation.)
**Consequences.** Conventional, reviewer-friendly build; the BOM-driven `dependencyManagement` keeps versions aligned across modules; no Gradle wrapper/DSL learning curve.

## ADR-0009 — Validate-only auth in MVP; defer mTLS and a full IdP
**Context.** The system must authenticate/authorize robustly but the brief says not to rebuild an IdP and to avoid over-engineering.
**Decision.** Each service is an OAuth2 Resource Server validating JWTs against a configurable JWKS; RBAC + ownership enforced server-side; internal APIs require `ROLE_SERVICE` and aren't exposed at the gateway. mTLS and a production IdP are deferred.
**Rejected.** (a) Building a full IdP — no architectural insight for a wallet platform, large surface. (b) mTLS mesh now — belongs to the K8s/mesh stage; over-engineering for local Compose.
**Consequences.** Strong, standard auth with low build cost; mTLS/IdP are documented future hardening, so their absence is a choice, not a gap.
**Implemented (Phase 5 extension).** A minimal `auth-server` issues JWKS-verifiable RS256 tokens (password grant for users, client-credentials for services). All five services validate via `jwk-set-uri`; the gateway validates at the edge (reactive) and re-validates at each service. Ownership derives from the token `sub` (the `X-Owner-Id` stand-in is gone); `/internal` + PSP require `ROLE_SERVICE`, PSP fault-injection requires `ROLE_ADMIN`. The orchestration obtains a cached service token (client-credentials) to call downstreams, and propagates the paying user's id so the wallet debit is authorized against that user's ownership. mTLS remains the documented future step.

## ADR-0010 — Redpanda locally as the Kafka broker
**Context.** Need the Kafka programming model locally on free/local infra with fast startup.
**Decision.** Use the Redpanda image locally (Kafka-API wire-compatible); code/clients target the Kafka API, so a swap to Apache Kafka is config-only.
**Rejected.** Full Apache Kafka + ZooKeeper/KRaft locally — heavier startup and resource use for identical app-level semantics in dev.
**Consequences.** Fast `docker compose up`, lower local footprint, no lock-in (standard Kafka clients); production can run either broker unchanged.

## ADR-0011 — Mock PSP is in-memory; the saga drives synchronously (MVP)
**Context.** Phase 4 needs a controllable external provider and a saga to coordinate it. Two implementation choices arose: whether the Mock PSP persists charges, and whether the saga runs asynchronously.
**Decision.** (a) The **Mock PSP keeps charges in memory** (idempotent on the charge key) with no database — it is a test double whose purpose is fault injection, not a system of record (this narrows the Phase-0 sketch in doc 02 that gave it a Postgres). (b) The **saga drives synchronously** within the `POST /payments` request to a terminal state, rather than returning 202 and driving on a background worker; durable saga state + a recovery sweep still provide crash recovery.
**Rejected.** (a) A Postgres for the mock — extra infra for a stub that the tests and demos don't need. (b) Fully async saga with 202 + polling — more moving parts than the MVP requires, and synchronous driving makes the saga-rollback behaviour deterministic and easy to demo/test. Async is a clean, noted future change (the orchestrator's `drive()` is already idempotent and recovery-driven).
**Consequences.** Smaller footprint and simpler demos now; the request blocks for the PSP call duration (bounded by the Resilience4j timeout); moving to async later is a controller-level change, not an architectural one.

## ADR-0012 — Don't run infra nothing uses; prefer the framework's JWT authorities converter
**Context.** An architecture-simplification review found two infrastructure components provisioned in Compose that **no service connects to** — Redis and MongoDB — plus three identical hand-written `JwtGrantedAuthoritiesConverter` copies that duplicate a framework capability.
**Decision.** (a) **Remove Redis and MongoDB from the running stack.** They remain *designed-in*: Redis as the idempotency fast-path / rate-limit cache (doc 07, ADR-0003) and Mongo as audit/notification history for the *deferred* Notification service (doc 02). They are re-provisioned the moment a real consumer exists. (b) Replace the custom roles converter with Spring Security's `JwtGrantedAuthoritiesConverter` configured for the `roles` claim with an empty prefix.
**Rejected.** (a) Keeping Redis/Mongo "because the docs mention them" — running infrastructure nothing talks to is precisely the over-engineering a fintech review should cut, and "I don't run infra I don't use" is a stronger answer than a dead container. (b) Consolidating services or thinning the observability stack — that would trade away the distributed-systems substance the project exists to demonstrate; the bloat was unused datastores, not structure. (c) Extracting a shared module for the ~15-line converter/`AuthSupport` duplication — adds build coupling for negligible gain.
**Consequences.** Two fewer containers (7 → 5 infra), less custom code, and a running system that matches its description. The caching/audit *design* is preserved in the docs as a deliberate, justified next step rather than dead weight.
