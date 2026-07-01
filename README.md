# Distributed Digital Wallet & Payment Processing Platform

A microservices digital-wallet and payment platform whose source of truth for all money
movement is an **immutable double-entry ledger**. It supports registration/authentication,
wallet lifecycle, wallet-to-wallet transfers, merchant payments processed through a saga,
event-driven notifications, reconciliation, and full auditability — with correctness of
money movement as the defining requirement.

> **Status — functionally complete.** Double-entry ledger · idempotency on every mutation ·
> orchestrated saga with compensation · transactional outbox · idempotent consumers ·
> Resilience4j around a fault-injectable Mock PSP · OAuth2/JWT security (RBAC + ownership +
> PIN step-up) · reconciliation · event-driven notifications · distributed tracing +
> Prometheus/Grafana. **7 services**; every money-correctness invariant is enforced in code
> **and** by database constraints, and proven by Testcontainers integration tests.

This README is the **single source of truth**. The only other documents kept are the
architecture **decision log** ([`docs/adr/`](docs/adr/README.md)) — a chronological record of
non-obvious decisions worth preserving in their own right.

---

## Table of contents

- [Architecture](#architecture)
- [Services](#services)
- [The ledger & correctness invariants](#the-ledger--correctness-invariants)
- [The payment saga](#the-payment-saga)
- [Events & the transactional outbox](#events--the-transactional-outbox)
- [Security model](#security-model)
- [Business workflows](#business-workflows)
- [Frontend (SPA)](#frontend-spa)
- [Observability](#observability)
- [Run it with Docker Compose](#run-it-with-docker-compose)
- [Local development (IntelliJ)](#local-development-intellij)
- [Configuration & environment variables](#configuration--environment-variables)
- [Testing](#testing)
- [API reference](#api-reference)
- [Deployment & production hardening](#deployment--production-hardening)
- [Failure scenarios & recovery](#failure-scenarios--recovery)
- [Troubleshooting](#troubleshooting)
- [Repository layout](#repository-layout)

---

## Architecture

The platform is decomposed **by business capability with a transactional boundary** — a
service earns independence only if it owns a distinct capability, owns its own database, and
splitting it does not force a distributed transaction across what should be one atomic unit
of work. **Database-per-service; no shared schema; no cross-service DB access.** Services
talk over REST (DTOs) and versioned Kafka events only.

```mermaid
graph TB
  U[Browser SPA / API client]

  subgraph Edge
    GW[API Gateway :8080<br/>routing · JWT validation · correlation-id · serves the SPA]
  end

  subgraph Services
    AUTH[auth-server :9000<br/>JWT issuer / JWKS]
    WL[wallet-ledger :8081<br/>accounts + double-entry ledger]
    PO[payment-orchestration :8082<br/>payment saga + outbox]
    PSP[mock-psp :8083<br/>fault-injectable stub PSP]
    REC[reconciliation :8084<br/>independent financial control]
    NOT[notification :8085<br/>event-driven notifications]
  end

  subgraph Infra
    PG[(PostgreSQL)]
    K[(Kafka / Redpanda)]
    M[(MongoDB)]
  end

  U -->|HTTPS + JWT| GW
  GW --> WL & PO & REC & NOT
  GW -.admin/ops.-> PSP
  GW -. validates token .-> AUTH
  PO -->|REST + Resilience4j| WL
  PO -->|REST + Resilience4j| PSP
  WL & PO & REC --> PG
  WL -- outbox/events --> K
  PO -- outbox --> K
  K -.consumed by.-> REC & NOT
  NOT --> M
```

**Why these boundaries** (recorded in [ADR-0001](docs/adr/README.md)):

- **Account management is folded into the ledger** — an account and its balance share one
  transactional invariant (*balance = sum of its entries*). Splitting them would put two
  halves of one ACID invariant in two databases.
- **A transfer is a method on the ledger, not a service** — an intra-ledger transfer is one
  local ACID transaction (debit + credit sharing a `transaction_id`); a network hop would add
  a distributed transaction for zero benefit.
- **Orchestration is separate from the ledger** — the ledger stays a pure, strongly-consistent
  store of money *facts*; saga coordination is a different concern (long-running,
  partial-failure-prone, compensating) — money *flows*. Facts vs. flows.
- **The Mock PSP is a real network service, not an in-process stub** — the circuit-breaker,
  retry, timeout, and saga-rollback behavior only mean something across a boundary that can
  fail for real.

## Services

| Service | Port | Store | Owns |
|---|---|---|---|
| `auth-server` | 9000 | Postgres `auth` | Minimal RS256 JWT issuer: JWKS endpoint, password grant (users) + client-credentials (services), transaction-PIN. **Demo issuer** — point at a real IdP in production. |
| `gateway` | 8080 | — | Edge: static routing, JWT validation, CORS, correlation-id; also serves the SPA as static content (single origin). |
| `wallet-ledger-service` | 8081 | Postgres `wallet_ledger` | Accounts + the immutable double-entry ledger; idempotent deposits/transfers; account lifecycle; statements; recipient (VPA) resolution. **The heart of the system.** |
| `payment-orchestration-service` | 8082 | Postgres `orchestration` | The payment saga + compensation; transactional outbox; idempotent event consumer; merchant registry. |
| `mock-psp-service` | 8083 | in-memory | Stub external PSP, idempotent on a charge key, with on-demand latency/decline/error fault injection. No DB (it's a test double). |
| `reconciliation-service` | 8084 | Postgres `reconciliation` | Independent control: re-derives the books from ledger/saga/PSP, flags discrepancies by type + severity. |
| `notification-service` | 8085 | MongoDB `notifications` | Event-driven notifications (payment/account/transfer/reconciliation): generation, delivery tracking, retry, SSE stream, history. |

**Infra (6 containers):** PostgreSQL `5432` · Redpanda/Kafka `19092` (admin `9644`) ·
MongoDB `27017` · Jaeger `16686` (OTLP `4318`) · Prometheus `9090` · Grafana `3000`.

**Why PostgreSQL for everything that touches money, MongoDB only for history:** money movement
needs multi-row atomic transactions, storage-level invariant enforcement (`CHECK`/unique/FK),
row-level locking, and strong read-after-write consistency — all native to Postgres. MongoDB is
used **only** for the notification service's append-only, schema-flexible, high-volume history
that never backs a write decision. *If you ever want Mongo near a balance, that's the smell.*
Redis (idempotency fast-path / rate-limit cache) is designed-in but **not run** — Postgres
provides idempotency correctness on its own, and running infrastructure nothing connects to
would be dead weight ([ADR-0012](docs/adr/README.md)).

## The ledger & correctness invariants

Money is stored as **`BIGINT` minor units** with an explicit ISO-4217 currency (never floating
point). Each movement writes a `ledger_transaction` grouping two `ledger_entry` rows — a
`DEBIT` and a `CREDIT` of equal positive amount — plus a materialized `balance` update on each
account, all in one transaction. `ledger_entry` is **append-only, enforced by a database
trigger**; corrections are new reversing transactions, never edits.

Storage-level guard rails (`wallet-ledger-service/.../db/migration/V2__ledger_schema.sql`) make
the invariants impossible to violate even if application logic regresses: `CHECK` constraints
(USER balance ≥ 0, amount > 0, valid direction/status/type), an append-only trigger, and
indexes on the hot statement/owner query paths.

The **non-negotiable invariants**, each covered by an integration test:

| # | Invariant | Proven by (test) |
|---|---|---|
| I1 | Ledger always balances: every transaction's entries sum to zero; each balance = signed sum of its entries; total system balance is unchanged; no USER wallet goes negative — under hundreds of concurrent transfers. | `LedgerInvariantIT` |
| I2 | Idempotency: a repeated `Idempotency-Key` (sequential *or* concurrent) moves money once and replays the original response; a different body reuse → `409`. | `DuplicateKeyTransferIT` |
| I3 | No lost updates / double-spend: 50 parallel transfers against a source funded for 40 → exactly 40 succeed, source lands at 0, debits = credits. | `ParallelTransfersIT` |
| I4 | No dual-write loss: state change + its event commit in one DB transaction (outbox); the event reaches Kafka even across a crash. | `OutboxPublishIT` |
| I5 | Saga recovers from partial failure: a payment that fails after the debit compensates (reverses it) and leaves the books balanced. | `SagaRollbackIT`, `DebitReversalIT` |
| I6 | Idempotent consumers: re-delivered events are de-duplicated, never double-applied. | `OutboxPublishIT` |

**Concurrency control** ([ADR-0007](docs/adr/README.md)): optimistic `@Version` with bounded
retry by default; the contended transfer path takes pessimistic `SELECT … FOR UPDATE` locks in
**deterministic id order**, so opposing transfers (A→B and B→A) serialize instead of deadlocking.

## The payment saga

A merchant payment debits the user's wallet (ledger) and charges the external provider (Mock
PSP). The **payment-orchestration-service** coordinates this as an **orchestration saga** (a
central, queryable, durable state machine — not choreography), so "where is this payment right
now," the compensation order, and the audit trail are all explicit
([ADR-0005](docs/adr/README.md)).

```mermaid
stateDiagram-v2
    [*] --> STARTED
    STARTED --> WALLET_DEBITED: debit wallet (ledger)
    STARTED --> FAILED: debit rejected (e.g. insufficient funds) — no compensation needed
    WALLET_DEBITED --> PSP_CONFIRMED: PSP charge AUTHORIZED
    WALLET_DEBITED --> COMPENSATING: PSP DECLINED / TIMEOUT / breaker-open
    PSP_CONFIRMED --> COMPLETED: emit PaymentCompleted (+ MerchantPaymentReceived)
    COMPENSATING --> COMPENSATED: reverse the wallet debit (ledger), emit PaymentFailed
    COMPLETED --> [*]
    COMPENSATED --> [*]
    FAILED --> [*]
```

- Each transition is a small local transaction that persists the new state **and** (at terminal
  states) the outbox event atomically. External calls happen *between* transitions.
- Because every external step is idempotent (keyed by saga id), the saga is a deterministic
  function of persisted state — a scheduled **recovery sweep** re-drives any non-terminal saga
  after a crash. Durable state in Postgres, never memory.
- The PSP call is wrapped with **Resilience4j** — read timeout, bounded retry for transient
  errors only (not for a business `DECLINE`), and a circuit breaker that fails fast into
  `COMPENSATING` under sustained failure. On any exhausted failure the fallback returns a
  declined result, so the saga **compensates rather than guessing whether money moved**; the
  divergence a timeout might cause is exactly what reconciliation exists to catch.
- The Mock PSP's fault-config endpoint is what makes each of these demonstrable for real
  ([ADR-0011](docs/adr/README.md): in-memory PSP, synchronous saga drive).

## Events & the transactional outbox

State change and its outbound event are written to the **same Postgres in one transaction**
(business rows + an `outbox` row). A scheduled poller relays PENDING rows to Kafka and marks
them PUBLISHED **only after the broker acks** — a crash between commit and publish leaves the
row PENDING to be re-sent (at-least-once). Consumers de-duplicate via a `processed_event`
store (effectively-once). Trace context captured at write time is replayed as the Kafka
`traceparent`, so a payment and its async consumer stay in **one distributed trace**
([ADR-0006](docs/adr/README.md); Debezium CDC is the noted future upgrade to remove the poller).

**Kafka topics** → consumed by the notification service (`groupId=notification-service`):

| Topic | Producer |
|---|---|
| `payment-events` | payment-orchestration (`PaymentCompleted` / `PaymentFailed` / `MerchantPaymentReceived`) |
| `account-events` | wallet-ledger (account created / lifecycle) |
| `transfer-events` | wallet-ledger (wallet-to-wallet transfer) |
| `reconciliation-events` | reconciliation (discrepancy detected) |

## Security model

Every business call requires a JWT, **validated at the gateway *and* re-validated at each
service** (defence in depth) against the auth-server's JWKS. Two independent checks, both
required ([ADR-0009](docs/adr/README.md)):

1. **RBAC** — `ROLE_USER` for customer APIs, `ROLE_ADMIN` for admin/PSP fault injection,
   `ROLE_SERVICE` for the saga-facing `/internal/**` endpoints (which are **not** exposed at
   the gateway). Roles come from the `roles` claim.
2. **Ownership** — a valid token is not enough to touch *an* account; you must own *that*
   account. `owner_id` is taken from the token `sub`, never from the request body. An admin may
   act on any wallet.

**PIN step-up (second factor):** irreversible / money-out actions (payments, transfers, wallet
close) require a fresh transaction-PIN proof — the client obtains a short-lived step-up token
from `POST /auth/verify-pin` and sends it as `X-Txn-Authorization`.

**Service-to-service:** the orchestration obtains a cached client-credentials service token to
call downstreams, and propagates the paying user's id so a service token can only move a user's
money with that user's ownership.

**Demo identities** (seeded on startup; passwords are dev defaults — override in production):

| User | Roles | Password | Transaction PIN |
|---|---|---|---|
| `alice`, `bob` | `ROLE_USER` | `password` | `123456` |
| `admin` | `ROLE_ADMIN`, `ROLE_USER` | `password` | `123456` |

Passwords are BCrypt-hashed; `ROLE_ADMIN` is only ever seeded, never self-granted at
registration.

## Business workflows

- **Register / authenticate** — `POST /auth/register` (self-service, `ROLE_USER` only) →
  `POST /auth/token` (password grant) returns an RS256 access token. Set a transaction PIN with
  `POST /auth/pin`.
- **Wallet lifecycle** — create a wallet (`POST /api/v1/accounts`, owner = token `sub`); list
  your wallets; view balance/statement; **freeze/unfreeze** (reversible hold) and **close**
  (requires zero balance + PIN step-up; wallets are never deleted).
- **Add money** — `POST /api/v1/accounts/{id}/deposits` moves funds from the system funding
  account into the wallet (idempotent). In production this inbound flow would itself be a
  PSP-backed saga.
- **Transfer** — `POST /api/v1/transfers` moves money wallet-to-wallet in one atomic,
  idempotent, ownership-checked, PIN-stepped-up transaction. Recipients resolve by **VPA**
  (`alice@wallet`), wallet number, or username (`GET /api/v1/transfers/recipient`).
- **Pay a merchant** — `POST /api/v1/payments` starts the saga against a merchant identifier;
  drives to `COMPLETED` / `COMPENSATED` / `FAILED`; emits a `MerchantPaymentReceived` event.
- **Notifications** — generated from events; live via SSE (`GET /api/v1/notifications/stream`),
  with read/read-all/delete and durable MongoDB history.
- **Reconciliation** — `POST /api/v1/reconciliation/runs` (admin) re-derives the books and
  records discrepancies by type/severity.
- **Admin** — reconciliation runs/summary, payment summary, and PSP fault control.

## Frontend (SPA)

A **plain vanilla-JS single-page app** (`web/`) — no framework, **no build step, no Node,
no npm**. It's static files (HTML/CSS + native ES modules) loaded straight by the browser,
organized into a handful of cohesive modules:

```
web/
├─ index.html · config.js          # shell + per-environment runtime config
├─ css/                            # design tokens → base → layout → components → utilities
└─ js/
   ├─ app.js        bootstrap (session restore, routes, session-expiry)
   ├─ store.js      observable store + session (JWT decode)
   ├─ router.js     hash router + guards
   ├─ api.js        one fetch client + endpoint groups (auth/wallets/payments/…)
   ├─ utils.js      DOM builder, money/date formatting, idempotency, a11y, recipients
   ├─ ui.js         toast, modal, drawer, top bar, shell, chart, saga stepper, data grid
   ├─ flows.js      create-wallet · add-money · send · pay · PIN step-up
   ├─ notifications.js   live notifications (SSE)
   └─ views/        login · home · transactions · admin · payment-status
```

It is **served by the gateway as static content** (the gateway build copies `web/` into its
static resources), so the whole app is one origin at `http://localhost:8080` — no separate
static server, no CORS in the deployed path.

**AG Grid Community Edition** (the tables that earn sort/filter/paginate — Transactions,
Admin) is loaded **lazily from the official Community CDN** on first use. Community Edition
only — no Enterprise features. To change the version, edit `AG_VERSION` in `js/ui.js`.

## Observability

All services export **OpenTelemetry** traces to **Jaeger** and expose **Prometheus** metrics
scraped into **Grafana** (anonymous admin; the provisioned *Digital Wallet Platform* dashboard).
Trace context propagates across HTTP **and** the async outbox→Kafka hop, so a payment plus its
compensation is a **single trace** (gateway → orchestration → ledger/PSP → the event consumer).
Key custom metrics: `outbox_pending` (should hover at 0), payment outcomes by state, PSP
circuit-breaker state, `reconciliation_discrepancies_total{type}`.

- Jaeger UI — http://localhost:16686 (service `payment-orchestration-service`)
- Prometheus — http://localhost:9090
- Grafana — http://localhost:3000

## Run it with Docker Compose

The canonical way to run and demo the platform. From the repo root:

```bash
docker compose up --build -d      # build images, start infra + all 7 services
docker compose ps                 # every container should report (healthy)
docker compose down               # stop  ·  add -v to also wipe data volumes
```

Compose starts infra first, waits for Postgres/Redpanda/Mongo to be **healthy**, runs each
service's Flyway migrations at boot, and gates each service on its dependencies' health. Every
service image has a `HEALTHCHECK` hitting `/actuator/health/readiness`, so `depends_on:
condition: service_healthy` reflects real readiness.

**Verify:**

```bash
curl http://localhost:8081/actuator/health/readiness   # {"status":"UP"}
curl http://localhost:8082/actuator/health/readiness   # {"status":"UP"}
```

Then open **http://localhost:8080** and sign in as `alice` / `bob` / `admin` (password
`password`), or run the smoke demo below.

### End-to-end demo (the saga + a forced rollback)

Wallets are held in **INR** (the platform is single-currency; the seeded system funding
account is INR). Payments require a `merchant` handle and a fresh **PIN step-up** token
(`X-Txn-Authorization`), obtained from `/auth/verify-pin` with the demo PIN `123456`.

```bash
tok()  { curl -s -XPOST localhost:9000/auth/token -H 'Content-Type: application/json' \
           -d "{\"grantType\":\"password\",\"username\":\"$1\",\"password\":\"password\"}" | jq -r .accessToken; }
step() { curl -s -XPOST localhost:9000/auth/verify-pin -H "Authorization: Bearer $1" \
           -H 'Content-Type: application/json' -d '{"pin":"123456"}' | jq -r .accessToken; }
# A unique Idempotency-Key per request (uuidgen if present, else a timestamp — portable).
ik()   { command -v uuidgen >/dev/null && uuidgen || echo "ik-$(date +%s%N)-$RANDOM"; }

# 1) Log in (user + admin)
USER=$(tok alice); ADMIN=$(tok admin); A="Authorization: Bearer $USER"

# 2) Create an INR wallet + top it up (deposit is idempotent, no step-up)
WALLET=$(curl -s -XPOST localhost:8080/api/v1/accounts -H "$A" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(ik)" -d '{"currency":"INR"}' | jq -r .accountId)
curl -s -XPOST localhost:8080/api/v1/accounts/$WALLET/deposits -H "$A" -H "Idempotency-Key: $(ik)" \
  -H 'Content-Type: application/json' -d '{"amount":100000,"currency":"INR","reference":"top-up"}' >/dev/null

# 3) Happy-path payment to a merchant → COMPLETED (needs a PIN step-up token)
curl -s -XPOST localhost:8080/api/v1/payments -H "$A" -H "Idempotency-Key: $(ik)" \
  -H "X-Txn-Authorization: $(step $USER)" -H 'Content-Type: application/json' \
  -d "{\"walletId\":\"$WALLET\",\"merchant\":\"merchant.amazon@wallet\",\"amount\":5000,\"currency\":\"INR\",\"reference\":\"order-1\"}" | jq .state

# 4) Force the PSP to decline (admin), pay again → COMPENSATED, wallet refunded
curl -s -XPOST localhost:8080/api/v1/admin/psp/fault-config -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"mode":"DECLINE","failureRate":1.0}' >/dev/null
curl -s -XPOST localhost:8080/api/v1/payments -H "$A" -H "Idempotency-Key: $(ik)" \
  -H "X-Txn-Authorization: $(step $USER)" -H 'Content-Type: application/json' \
  -d "{\"walletId\":\"$WALLET\",\"merchant\":\"merchant.amazon@wallet\",\"amount\":5000,\"currency\":\"INR\",\"reference\":\"order-2\"}" | jq '.state, .failureReason'
curl -s -XPOST localhost:8080/api/v1/admin/psp/fault-config -H "Authorization: Bearer $ADMIN" \
  -H 'Content-Type: application/json' -d '{"mode":"NORMAL"}' >/dev/null   # reset the PSP
```

The wallet's final balance reflects only the `COMPLETED` payment; the `COMPENSATED` one was
reversed. Merchant handles come from `GET /api/v1/payments/merchants` (Amazon, Netflix, Swiggy,
Uber, …). Set the PSP `mode` to `TIMEOUT` (with `latencyMs` above the read timeout) or
`ERROR_500` to drive the Resilience4j retry/circuit-breaker path before the saga compensates.
Then inspect the single trace in Jaeger and the outcome metrics in Grafana. Executable request
collections for the whole API live in `api.http` (open in IntelliJ / VS Code REST Client).

## Local development (IntelliJ)

For studying the services individually: **infra in Docker, the Java services in IntelliJ.**

```bash
docker compose -f docker-compose.dev.yml up -d   # Postgres + Redpanda + Mongo only
```

- JDK **21**; open the root `pom.xml` as a Maven project.
- To serve the SPA from the gateway, enable *Settings → Build Tools → Maven → Runner → "Delegate
  IDE build/run to Maven"*, or run `./mvnw -pl gateway -am process-resources` after editing
  `web/`.
- Run the `*Application` main classes. Startup order: **Postgres first, then `auth-server`,
  then the business services, `gateway` last** (services connect lazily, so beyond that the
  order is flexible). Recommended VM option: `-Duser.timezone=UTC`.
- Tracing export is off unless `MANAGEMENT_TRACING_SAMPLING_PROBABILITY` is set; use the full
  `docker compose up` when you want Jaeger.

Open **http://localhost:8080**.

## Configuration & environment variables

Every service reads config from the environment with local-friendly defaults, so the same image
runs locally and in Compose. Databases and credentials are created by
[`infra/postgres/init.sql`](infra/postgres/init.sql) (one logical DB + user per service; each
DB revokes `CONNECT` from `PUBLIC` so the boundary is enforced, not just documented).

| Variable | Used by | Default | Purpose |
|---|---|---|---|
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | ledger, orchestration, reconciliation, auth | e.g. `jdbc:postgresql://localhost:5432/wallet_ledger`, `wallet_user`, `wallet_pw` | Per-service Postgres connection. |
| `MONGO_URI` | notification | `mongodb://localhost:27017/notifications` | Notification history store. |
| `KAFKA_BOOTSTRAP` | ledger, orchestration, reconciliation, notification | `localhost:19092` | Kafka/Redpanda bootstrap. |
| `AUTH_ISSUER` | auth-server | `http://localhost:9000` | Token issuer identity. |
| `AUTH_JWKS_URI` | all resource servers + gateway | `http://localhost:9000/.well-known/jwks.json` | JWKS for JWT validation. |
| `AUTH_URL` / `AUTH_URI` | orchestration, reconciliation / gateway | `http://localhost:9000` | Token endpoint for service tokens / gateway auth route. |
| `AUTH_CLIENT_ID` / `AUTH_CLIENT_SECRET` | orchestration, reconciliation | e.g. `orchestration-service` / `orchestration-secret` | Client-credentials identity for service-to-service calls. |
| `WALLET_LEDGER_URL`/`_URI`, `PSP_URL`/`_URI`, `ORCHESTRATION_URL`/`_URI`, `RECONCILIATION_URI`, `NOTIFICATION_URI` | orchestration, reconciliation, gateway | Compose DNS names | Downstream service locations. |
| `MANAGEMENT_TRACING_SAMPLING_PROBABILITY` | all | unset (off) / `1.0` in Compose | Trace sampling. |
| `MANAGEMENT_OTLP_TRACING_ENDPOINT` | all | `http://jaeger:4318/v1/traces` in Compose | OTLP trace export. |
| `WEB_CORS_ALLOWED_ORIGIN_PATTERNS` | gateway | `http://localhost:*,http://127.0.0.1:*` | CORS origins (only relevant when the SPA runs on a separate origin). |

> The default DB passwords and client secrets are **development conveniences** and must be
> overridden in any non-local deployment — see [production hardening](#deployment--production-hardening).

## Testing

Money-path tests use **Testcontainers** (a real PostgreSQL 16, real Kafka), never mocks for the
database — so **Docker must be running**. `*IT` integration tests run in Maven's `verify` phase
(failsafe); fast `*Test` units run in `test` (surefire). All forked test JVMs run in UTC (forced
by the parent POM).

```bash
./mvnw -B verify        # build + all tests, all modules
```

CI (`.github/workflows/ci.yml`) runs exactly this on Linux + JDK 21, no special setup.

**On a Windows + Docker-Desktop host running JDK 26** (not 21), three settings let the forked
test JVMs reach Docker and run Hibernate's bytecode tooling; the build is otherwise identical:

```powershell
$env:DOCKER_HOST = "npipe:////./pipe/dockerDesktopLinuxEngine"
$env:JAVA_TOOL_OPTIONS = "-Dnet.bytebuddy.experimental=true"
.\mvnw.cmd -B -ntp verify
```

## API reference

All customer/admin traffic goes through the gateway on `:8080`. Money mutations require an
`Idempotency-Key` header; money-out actions also require an `X-Txn-Authorization` PIN step-up
token. Responses expose `X-Idempotency-Replayed` and `X-Correlation-Id`.

**Auth (`auth-server` :9000, via `/auth/**`)** — public: `POST /auth/register`,
`POST /auth/token`; authenticated: `POST /auth/pin`, `GET /auth/pin/status`,
`POST /auth/verify-pin`; `GET /.well-known/jwks.json`.

**Wallet & ledger (`/api/v1/accounts`, `/api/v1/transfers`)** —
`POST /accounts`, `GET /accounts`, `GET /accounts/{id}`, `GET /accounts/{id}/statement`,
`POST /accounts/{id}/deposits`, `POST /accounts/{id}/freeze` · `/unfreeze` · `/close`;
`POST /transfers`, `GET /transfers/recipient?handle=…`.

**Payments (`/api/v1/payments`)** — `POST /payments`, `GET /payments/{id}`,
`GET /payments/summary` (admin), `GET /payments/merchants`, `GET /payments/merchant?…`.

**Reconciliation (`/api/v1/reconciliation`, admin)** — `POST /runs`, `GET /runs`,
`GET /runs/{id}`, `GET /runs/{id}/discrepancies`.

**Notifications (`/api/v1/notifications`)** — `GET /` (list), `GET /stream` (SSE),
`PATCH /{id}/read`, `POST /read-all`, `DELETE /{id}`, `POST /admin/delivery-fault`.

**Ops — PSP fault control (`/api/v1/admin/psp/**`, admin)** — rewritten at the gateway to the
Mock PSP admin API; `POST /api/v1/admin/psp/fault-config` sets `mode` (`NORMAL`/`DECLINE`/
`TIMEOUT`/`ERROR_500`), `failureRate`, `latencyMs`.

**Internal (`/internal/**`, `ROLE_SERVICE`, not exposed at the gateway)** — the ledger's
debit/reversal API the saga calls, saga inspection, and reconciliation source endpoints.

## Deployment & production hardening

**Default (recommended for a portfolio):** Compose-only, run locally, record a demo. No hosting
cost. **Optional single small VM:** one host running the same `docker compose up`, plus a reverse
proxy + TLS if a public URL is needed. **Kubernetes/Helm:** a deferred extension — the
architecture assumes no rework to move there. **Cost trap to avoid:** do *not* provision managed
cloud Postgres + managed Kafka + managed Redis as separate billed services for a portfolio —
keep stateful infra as containers on one host.

Before any non-local deployment, address this **hardening checklist** — most items are
configuration, not code:

- **Secrets** — override every dev default via env/secrets manager: DB passwords, each
  `AUTH_CLIENT_SECRET`, the Grafana admin password. Nothing sensitive is baked into images.
- **Identity** — the bundled `auth-server` is a demo issuer; point `AUTH_JWKS_URI` at a real IdP
  (Keycloak / your OIDC provider) and rotate signing keys. Registration/demo-user seeding should
  be disabled.
- **Transport** — terminate TLS at the edge; only the gateway should be publicly reachable
  (services already sit on the internal network).
- **Actuator** — health detail is already `when-authorized`; keep `/actuator/prometheus`
  network-restricted to the metrics scraper.
- **Rate limiting** — the gateway's Redis-backed rate limiting is designed but not enabled (no
  Redis is run); enable it (and Redis) for a public deployment.
- **Service-to-service** — mTLS between services is deferred (appropriate at a mesh/K8s stage).
- **Outbox at scale** — the polling publisher is intentional for v1; Debezium CDC removes the
  poller when throughput justifies it ([ADR-0006](docs/adr/README.md)).

## Failure scenarios & recovery

Every failure mode maps to an invariant test (I1–I6 above):

| Scenario | Behavior | Recovery |
|---|---|---|
| Client retries / double-submit | Idempotency key → money moves once; original response replayed (I2) | Automatic |
| Concurrent transfers on one account | Deterministic-ordered locks + `@Version`; no lost update / double-spend (I1, I3) | Automatic (bounded retry) |
| Crash between commit and event publish | Outbox row stays PENDING; re-published on restart; consumer dedups (I4, I6) | Automatic on restart |
| PSP decline / timeout / breaker-open after debit | Saga compensates — reverses the debit, books stay balanced (I5) | Automatic |
| Orchestrator crash mid-saga | Durable saga state; scheduled recovery sweep re-drives (idempotent steps) | Automatic |
| Ledger/PSP divergence (e.g. PSP charged but we timed out) | Reconciliation re-derives the books and flags the discrepancy | Detect → operator |
| Kafka unreachable | Money state is safe (committed); `outbox_pending` grows, drains when Kafka returns | Automatic when Kafka recovers |

**Recovery principles:** fail closed on the money path; durability before signalling; idempotency
everywhere makes retry the universal recovery tool; detect (metrics), don't hope; compensate,
never edit.

## Troubleshooting

| Symptom | Likely cause / action |
|---|---|
| `outbox_pending` keeps growing | Kafka unreachable or publisher stopped. Money state is safe; events resume when Kafka returns. Check Redpanda health + orchestration logs. |
| Payment stuck non-terminal | Orchestrator crashed mid-saga; the recovery sweep re-drives it. Check `saga_instance.state` + logs. |
| Reconciliation run `FAILED` | A source (ledger/saga/PSP) was unreachable. Re-run; check downstream health (the run is recorded FAILED, not partial). |
| `401` everywhere | auth-server/JWKS unreachable, or expired token. Check `:9000/.well-known/jwks.json` and re-login. |
| `403` on a call | Wrong role (USER hitting an ADMIN/SERVICE endpoint) or another user's resource — expected; verify the token `roles`/`sub`. |
| Money-out call rejected despite a valid token | Missing/expired PIN step-up. Call `POST /auth/verify-pin` and send `X-Txn-Authorization`. |
| Notifications not appearing | Consumer lag or a delivery-fault left on. Check notification logs, the `delivery-fault` toggle, Kafka lag. |
| Local `mvn verify` hangs / HTTP 400 from Docker | Host quirk — see [Testing](#testing) (DOCKER_HOST pipe, byte-buddy flag); Docker Desktop must be running. |
| First `docker compose build` fails with `Could not transfer artifact … Premature end of Content-Length` | Transient Maven Central download hiccup during the first (cold) dependency resolution — not a repo issue. Simply re-run `docker compose build`; partially-downloaded artifacts are re-fetched and the build resumes. |

## Repository layout

```
digital-wallet/
├─ pom.xml                        # parent aggregator (Spring Boot 3.3.5, Spring Cloud 2023.0.3)
├─ docker-compose.yml             # full stack: infra + all 7 services + observability
├─ docker-compose.dev.yml         # infra only (Postgres, Redpanda, Mongo) for IntelliJ dev
├─ infra/                         # postgres init.sql, prometheus + grafana provisioning
├─ auth-server/                   # JWT issuer / JWKS
├─ gateway/                       # edge + serves the SPA (web/ bundled into static)
├─ wallet-ledger-service/         # accounts + double-entry ledger  (Flyway: db/migration)
├─ payment-orchestration-service/ # payment saga + outbox           (Flyway: db/migration)
├─ mock-psp-service/              # fault-injectable stub PSP
├─ reconciliation-service/        # independent financial control    (Flyway: db/migration)
├─ notification-service/          # event-driven notifications (MongoDB)
├─ web/                           # vanilla-JS SPA — static files, no build step (AG Grid via CDN)
├─ api.http                       # executable API request collection (IntelliJ / REST Client)
└─ docs/adr/                      # architecture decision log (ADR-0001 … ADR-0012)
```

Each service owns its controllers, services, repositories, entities, DTOs, config, clients,
events, exceptions, and Flyway migrations — no cross-service entity/repository imports;
communication is DTOs and versioned events only.
