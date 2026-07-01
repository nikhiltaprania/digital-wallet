# Claude Code Project Brief — Distributed Digital Wallet & Payment Processing Platform

---

## 0. How you must operate (read this first — these are hard rules)

1. **Plan before you build. Do not write application code until I approve the plan.** Your first deliverable is the architecture artifact set in Phase 0. Produce it, present it, and **stop for my confirmation**. Only then proceed to Phase 1.

2. **One phase at a time. Stop at every checkpoint.** Each phase below ends with a "🛑 CHECKPOINT." When you reach it, stop, summarize what you built, show the passing tests, and wait for me to say continue. Never run ahead into the next phase unprompted.

3. **Correctness over surface area.** This is a fintech ledger. A smaller system that is provably correct beats a larger one that is plausibly correct. If you are ever choosing between adding a feature and hardening money-movement correctness, harden correctness.

4. **Simpler beats clever. Justify every moving part.** Do not add a technology, service, pattern, or abstraction unless it solves a concrete problem *in this phase*. If Spring Boot / Spring Cloud / Postgres / Redis / Kafka already provide it, use the built-in — do not hand-roll infrastructure. When you make a non-obvious decision, record it as a short ADR (see §6).

5. **No decorative microservices.** Every service must own a real business capability with its own database. Three correct services beat seven thin ones. If a "service" would just be a CRUD pass-through, fold it into a neighbor and tell me why.

6. **Never fabricate.** No placeholder logic presented as working, no invented library APIs, no "this would work in production" hand-waves. If you're unsure of an API, check it. If something can't be done in the current scope, say so plainly.

7. **Test as you go. A phase isn't done until its acceptance tests pass.** Use Testcontainers (real Postgres/Kafka/Redis) for integration tests — no mocking the database for money-path tests. Show me green output at each checkpoint.

8. **Small, reviewable commits with clear messages.** Commit per logical unit. Keep the build green on `main` at every checkpoint.

When in doubt about scope, boundaries, or a tradeoff, **ask me rather than guessing big.**

---

## 1. Role & review standard

Act as a Principal Architect, Staff Engineer, Senior Java Developer, Distributed Systems Engineer, Security Engineer, and Database Architect. Treat every decision as if it will be reviewed by senior engineers at a fintech company. The bar is: *would a payments team trust this with money?* Continuously evaluate each decision against correctness, maintainability, scalability, observability, resilience, security, and operational simplicity — and prefer operational simplicity when they conflict at this project's scale.

---

## 2. What we're building

A **distributed, microservices-based digital wallet and payment processing platform** whose source of truth for all money movement is an **immutable double-entry ledger**. It supports wallet/account creation, wallet-to-wallet transfers, payment processing through an (external, mocked) payment provider, transaction history, reconciliation, notifications, and full transaction-lifecycle management with auditability.

The defining requirement is **correctness of money movement**: strong consistency on the ledger, idempotency on every mutation, durable saga state for cross-service flows, concurrency control, auditability, and provable failure recovery.

---

## 3. Tech stack (pinned — do not drift without asking)

- **Language/Runtime:** Java 21, Spring Boot 3.3.x, Spring Cloud 2023.x
- **Gateway:** Spring Cloud Gateway
- **Transactional datastore:** PostgreSQL 16 (system of record for anything touching money: wallet, ledger, payment, saga/orchestration state, outbox)
- **Document datastore:** MongoDB — **only** for audit-event history and notification history (high-volume, schema-flexible, no cross-entity transactions). If you find yourself wanting Mongo anywhere near a balance, stop — that's a smell.
- **Cache / coordination:** Redis (idempotency-result cache, distributed locks via Redisson, gateway rate limiting, hot read cache). Redis is never a system of record.
- **Event backbone:** Apache Kafka (use Redpanda image locally for speed — wire-compatible).
- **Resilience:** Resilience4j
- **Security:** Spring Security, OAuth2 Resource Server, JWT
- **Observability:** Micrometer + OpenTelemetry tracing, Prometheus, Grafana, structured JSON logging with correlation IDs
- **Testing:** JUnit 5, Testcontainers (Postgres, Kafka, Redis, Mongo), REST-assured for API tests
- **Local orchestration:** Docker Compose. Design so a later move to Kubernetes/Helm needs no architectural rework — but **do not** introduce Kubernetes now.
- **Build/CI:** Gradle (or Maven — pick one and state why in an ADR), GitHub Actions.

**Do not** introduce MySQL (it overlaps Postgres without adding a story), service meshes, GraphQL, or any extra datastore unless I ask. Every addition must earn its place.

---

## 4. Service decomposition (MVP vs. deferred)

Decompose by business capability. **Database-per-service. No shared schemas. No cross-service DB access.**

**MVP services (Phases 1–4 — build these, in this order of priority):**

1. **API Gateway** — routing, JWT validation, rate limiting, correlation-ID injection.
2. **Wallet/Ledger service** — accounts + the double-entry ledger. *The heart of the system.* Owns PostgreSQL.
3. **Payment Orchestration service** — the saga coordinator for cross-service money flows + compensating transactions; persists saga state. Owns PostgreSQL.
4. **Mock PSP service** — a stub external payment gateway with configurable latency/failure, so resilience and saga-rollback can be demonstrated for real.

**Deferred services (later phases — do NOT build until MVP is green and I approve):**

5. **Reconciliation/Settlement service** — idempotent batch jobs re-balancing against the mock PSP, flagging mismatches.
6. **Notification service** — purely event-driven Kafka consumer; MongoDB for notification history.
7. **Auth/Identity** — reuse my existing JWT/OAuth2 approach; scaffold a minimal issuer or use the gateway's resource-server validation against a configurable JWKS. Don't rebuild a full IdP.

Each service owns its controllers, services + impls, repositories, entities, DTOs, config, clients, events, exceptions, and schema/migrations (Flyway). No leakage of internal entities across service boundaries — communicate via DTOs and events only.

---

## 5. Non-negotiable correctness invariants (write these as automated tests)

These are acceptance criteria, not aspirations. Each must be covered by an integration test that I can run:

- **Ledger always balances.** Every transaction writes balanced double-entry rows sharing a `transaction_id`; the sum of entries per transaction is zero, and an account's balance always equals the sum of its entries. Enforce in code *and* with DB constraints where feasible. Test: after N randomized concurrent transfers, total system balance is unchanged and every invariant holds.
- **Idempotency on every mutation.** Money-moving endpoints require an `Idempotency-Key`; a repeated key returns the original result and moves money exactly once. Test: same key fired twice (including concurrently) → one effect.
- **No lost updates / no double-spend under concurrency.** Optimistic locking (`@Version`) on balances with bounded retry; pessimistic (`SELECT … FOR UPDATE`) or a Redis lock on genuinely contended paths — justify the choice. Test: 50+ parallel transfers on one account, no lost updates, no negative balance, no double-spend.
- **No dual-write loss.** State change and its outbound event are written in the **same DB transaction** (transactional outbox); the event reaches Kafka even if the app crashes after commit. Test: kill the publisher between commit and publish, restart, event still delivered exactly once (effectively-once at the consumer via idempotent consumer + dedup).
- **Saga recovers from partial failure.** A money flow that fails after debiting must compensate (reverse the debit) and leave the ledger balanced. Test: force the credit/PSP step to fail mid-saga; assert clean rollback and balanced books.
- **Idempotent consumers.** Re-delivered Kafka events do not double-apply. Dead-letter strategy for poison messages; event versioning from day one.

If you cannot make one of these pass, stop and tell me — do not paper over it.

---

## 6. Architecture artifacts (Phase 0 deliverable — produce before any app code)

Deliver these as markdown + diagrams (Mermaid is fine) in a `/docs` folder, then 🛑 stop for my review:

- Service-boundary map and the **bounded-context justification for each service** (and why each deferred service is deferred).
- Database-ownership map, with the **explicit justification for Postgres vs. Mongo vs. Redis per service** — including why Mongo is rejected for anything touching money.
- API contracts for the MVP endpoints (OpenAPI sketch is enough).
- Sequence diagram + event-flow diagram for a wallet-to-wallet transfer.
- **Saga workflow / state machine** for the cross-service payment (states, transitions, compensations).
- Caching strategy: what's cached, ownership, TTLs, invalidation, and the rule that a cached balance is never used for a write decision.
- Security architecture: token flow, RBAC + ownership validation, inter-service trust, audit logging.
- Observability design: trace propagation across the saga, key metrics, health/readiness.
- Failure-scenario catalog and recovery strategy (this doubles as my interview prep — make it thorough).
- A running **decision log (ADRs)** — one short entry per non-obvious choice: context, decision, alternatives rejected, consequences.

---

## 7. Phased delivery plan (each phase ends with a 🛑 CHECKPOINT)

**Phase 0 — Architecture artifacts.** Produce §6. 🛑 Wait for approval before any code.

**Phase 1 — Foundations.** Repo structure, Docker Compose (Postgres, Redis, Kafka/Redpanda, Mongo), gateway + two empty service skeletons with health/readiness probes, Flyway baseline, CI running an empty test suite. *Done when:* `docker compose up` brings everything healthy and the gateway routes to both services. 🛑

**Phase 2 — The ledger.** Double-entry schema, account creation, balance, statement, and the ledger invariants as enforced constraints + tests. *Done when:* the "ledger always balances under N random transactions" test passes. 🛑 *(Do not rush this phase — everything depends on it.)*

**Phase 3 — Idempotent transfer + concurrency.** `POST /transfers` with idempotency keys, intra-ledger transfer in one transaction with optimistic locking + bounded retry. *Done when:* the duplicate-key and 50-parallel-transfer tests pass. 🛑

**Phase 4 — The saga + outbox + mock PSP.** Orchestrated saga with durable state machine and one compensating transaction; transactional outbox (polling publisher is acceptable for v1 — note CDC/Debezium as a future ADR); idempotent consumer; Resilience4j (circuit breaker + retry + timeout) around the mock PSP. *Done when:* the saga-rollback and outbox-survives-crash tests pass and a transfer is traceable end-to-end. 🛑 **This is the MVP. It is resume-ready here.**

**Phase 5+ — Extensions (only on my go-ahead, one at a time):** Reconciliation/settlement service · Notification service (Mongo) · Debezium CDC replacing the polling outbox · CQRS read projection for history · full OpenTelemetry tracing + Prometheus/Grafana dashboards · Kubernetes/Helm deployment · multi-tenancy.

---

## 8. Operating reminders

- Keep a top-level `README.md` current: how to run, architecture diagram, and an explicit **"Failure scenarios & recovery"** section (this is what reviewers and interviewers actually read).
- Prefer framework capability over custom infrastructure every time.
- Surface tradeoffs to me; don't silently pick the heavier option.
- At each checkpoint: what you built, the passing tests (show output), decisions logged, and what's next. Then stop.

---

## 9. Running & deployment (cost & infra constraints — read before suggesting anything)

**Constraint: this project must build and run entirely on free, local, open-source infrastructure. I do not have, and do not want to require, any paid API or paid cloud service. Respect this throughout.**

- **No real/paid third-party APIs.** There is **no real payment provider** in this system. The external PSP is the **Mock PSP service we build ourselves** — a stub that imitates a provider and is *configurable to inject latency, timeouts, and failures on demand*. This is intentional and superior for our goals: forced failures are what drive the saga-rollback, circuit-breaker, and recovery demos. Never integrate, suggest, or require Stripe/Razorpay/PayPal or any keyed external API. No real money, cards, or credentials anywhere.
- **No LLM/AI dependency.** This platform has no AI component. Do not add Spring AI, OpenAI, or any model API — there is nothing here that needs one.
- **Local-first is the primary run target.** "Done" means it runs cleanly via `docker compose up` with all infra (Postgres, Redis, Kafka/Redpanda, Mongo, Prometheus/Grafana/Jaeger) as **local containers**. This is the canonical way to run and demo the project. Do not assume a live URL exists or is needed.
- **The deliverable is the architecture, not a hosted website.** Value is demonstrated through the README, architecture diagrams, passing test output, and ideally a short recorded terminal demo of a transfer + a forced saga rollback being traced — *not* through a public link. Do not spend effort making it publicly reachable unless I explicitly ask.

**If — and only if — I later ask to deploy it live, follow this order and stay cheap:**

1. **Default:** keep it Compose-only and record a demo. No hosting cost. This is the recommended path for a portfolio.
2. **Single small VM (optional, low cost):** one box (Hetzner / DigitalOcean droplet / Oracle Cloud free tier) running the same `docker compose up`. Everything co-located on one host. Minimal new config — reuse the existing Compose file; add only a reverse proxy + TLS if a public URL is genuinely needed.
3. **Kubernetes/Helm (deferred extension only):** the architecture already assumes no rework is needed to move to K8s. Treat this purely as an optional "deployment story" phase, done only on my explicit request, and only if I want the K8s talking point.

**Cost trap to avoid — flag it, don't do it:** do **not** provision *managed* cloud Postgres + managed Kafka + managed Redis as separate billed services. For a portfolio that is needlessly expensive. Keep stateful infra as containers on a single host, or local. If you ever find yourself about to recommend a paid managed service, stop and surface it to me first with the free alternative.

---

**Begin with Phase 0 only. Produce the architecture artifacts and stop for my review.**
