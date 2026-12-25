# High-Level Design (HLD) — LedgerX

> **Document Version:** 0.2  
> **Status:** Approved  
> **Last Updated:** 2026-12-25  
> **Related:** [SRS.md](SRS.md) | [ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md) | [ROADMAP.md](ROADMAP.md)

---

## 1. Architectural Goals & Design Principles

LedgerX is built as a **Modular Monolith** (`ADR-001`) with **incremental infrastructure adoption**:

1. **Strong consistency where money moves:** Every balance mutation, transaction state transition, ledger posting, and outbox insert executes inside a single PostgreSQL ACID transaction.
2. **Eventual consistency where decoupled:** Notifications, reconciliation reporting, and analytics never sit on the synchronous financial commit path.
3. **Defense in depth:** Business rules live in Java services, backed by PostgreSQL constraints (`CHECK`, `UNIQUE`, `FK`, immutability triggers) so bugs cannot silently corrupt balances.
4. **Clear module boundaries:** Domain packages interact through explicit **service interfaces** (never directly accessing another module's repository or entity tables), avoiding circular dependencies.
5. **No premature distributed infrastructure:** Phases 1–3 use **PostgreSQL only**; Redis and Kafka are introduced in Phase 4 once core financial correctness is proven.

---

## 2. System Context Diagram

```mermaid
flowchart TB
    Customer(["Customer\n(Browser / React SPA)"])
    Merchant(["Merchant\n(Browser / React SPA)"])
    Admin(["Administrator\n(Browser / React SPA)"])

    subgraph LedgerXSystem["LedgerX Platform (Modular Monolith — Spring Boot)"]
        API["REST API Layer\n/api/v1/* + OpenAPI"]
        Core["Domain Modules\n(Auth, User, Wallet, Transaction, Ledger,\nPayment, Refund, Fraud, Reconciliation, Admin, Audit)"]
        MockGW["Simulated Payment Gateway\n(Internal Adapter — Non-Real Funds)"]
        Scheduler["Internal Schedulers\n(Reconciliation, Sweeper, Outbox Relay)"]
    end

    PG[("PostgreSQL\nAuthoritative Source of Truth\n(Phases 1+)")]

    subgraph Phase4Infra["Phase 4+ Infrastructure (Non-Authoritative)"]
        Redis[("Redis\nCache & Rate Limiting\n(Never Wallet Balance SoT)")]
        Kafka[("Apache Kafka\nAsync Domain Events")]
        NotifConsumer["Notification Consumer\n(Idempotent, In-App)"]
    end

    subgraph Phase6Obs["Phase 6 Observability"]
        Prom["Prometheus"]
        Graf["Grafana"]
    end

    Customer -->|"HTTPS / JSON + Bearer JWT\n+ HttpOnly Refresh Cookie"| API
    Merchant -->|"HTTPS / JSON + Bearer JWT\n+ HttpOnly Refresh Cookie"| API
    Admin -->|"HTTPS / JSON + Bearer JWT\n+ HttpOnly Refresh Cookie"| API

    API --> Core
    Core --> MockGW
    Core -->|"ACID Transactions\n(JPA + Flyway)"| PG
    Scheduler --> PG

    Core -.->|"Phase 4: Read Cache\n& Rate Limit"| Redis
    Scheduler -.->|"Phase 4: Outbox Relay\n(At-Least-Once)"| Kafka
    Kafka -.->|"Phase 4: Consume Events"| NotifConsumer
    NotifConsumer -.->|"Persist In-App\nNotification"| PG

    API -.->|"Phase 6: /actuator/prometheus"| Prom
    Prom -.-> Graf
```

---

## 3. Modular Monolith Architecture

### 3.1 Domain Modules & Responsibilities

| Module (`com.ledgerx.*`) | Phase | Core Responsibility | Owns Tables (High-Level) |
|---|---|---|---|
| `common` | 1 | Shared kernel: `ProblemDetail` error handling, `X-Request-Id` filter, `Clock` bean, `Money`/validation helpers, base exceptions, pagination DTOs | *(None)* |
| `auth` | 1 | Registration, login, JWT issue/verify, refresh token rotation & reuse detection, logout, password reset, admin bootstrap | `refresh_tokens`, `password_reset_tokens` |
| `user` | 1 | User accounts, roles, lifecycle (`ACTIVE`/`SUSPENDED`/`LOCKED`), profile read/update, recipient masked lookup | `users` |
| `wallet` | 1 | INR wallet creation, public wallet codes, status (`ACTIVE`/`FROZEN`/`CLOSED`), balance reads, **locked internal debit/credit operations** | `wallets` |
| `ledger` | 2 | Chart/system clearing accounts, immutable double-entry postings (`SUM(DEBIT) == SUM(CREDIT)`), balance derivation queries | `ledger_accounts`, `ledger_entries` |
| `transaction` | 2 | Financial orchestrator (deposit, P2P, withdrawal), transaction lifecycle state machine, failed tx retention (`REQUIRES_NEW`), history/filtering, **idempotency gate** (Phase 3) | `transactions`, `idempotency_keys` |
| `refund` | 3 | Full reversals & partial/full merchant refunds linked to parent tx, over-refund concurrency guard | `refunds` *(or linked tx metadata)* |
| `reconciliation` | 3 | Scheduled & on-demand invariants: wallet balance vs. ledger sum, global debit==credit, discrepancy reports | `reconciliation_runs`, `reconciliation_discrepancies` |
| `fraud` | 3 / 4 | Phase 3: min/max/rolling 24h limits. Phase 4: configurable rule engine, velocity checks, suspicious holds (`PENDING_REVIEW`) | `fraud_rules`, `fraud_alerts` |
| `payment` | 4 | Merchant profiles/approval, payment requests, opaque QR payloads, customer-to-merchant checkout, receipts | `merchants`, `payment_requests` |
| `notification` | 4 | Transactional Outbox writer/relay (`outbox_events`), Kafka producer/consumer, in-app notification inbox | `outbox_events`, `notifications`, `processed_events` |
| `audit` | 4 | Immutable audit log recording security-sensitive and admin actions (actor, reason, before/after state, request ID) | `audit_logs` |
| `admin` | 3 / 4 | Admin orchestration APIs: user/merchant management, wallet freeze/unfreeze, fraud review queue, reconciliation triggers, reports | *(None — orchestrates other modules)* |

> **Why `admin` owns no tables:** `admin` is strictly an authorization/orchestration façade that delegates to `user`, `wallet`, `fraud`, `reconciliation`, `payment`, and `audit` services — guaranteeing admins never bypass business invariants or mutate balances directly.

### 3.2 Allowed Module Dependency Diagram (Acyclic!)

To keep the modular monolith maintainable (and extractable if needed later), dependencies flow **strictly downward** — zero circular dependencies:

```mermaid
flowchart TD
    Admin["admin"]
    Payment["payment"]
    Refund["refund"]
    Tx["transaction"]
    Reconcile["reconciliation"]
    Auth["auth"]
    User["user"]
    Wallet["wallet"]
    Ledger["ledger"]
    Fraud["fraud"]
    Audit["audit"]
    Notif["notification\n(Outbox API)"]
    Common["common"]

    Auth --> User
    Auth --> Wallet
    Auth --> Audit

    Admin --> User
    Admin --> Wallet
    Admin --> Tx
    Admin --> Payment
    Admin --> Refund
    Admin --> Fraud
    Admin --> Reconcile
    Admin --> Audit

    Payment --> Wallet
    Payment --> Tx
    Payment --> Audit

    Refund --> Tx
    Refund --> Wallet
    Refund --> Ledger
    Refund --> Fraud
    Refund --> Notif
    Refund --> Audit

    Tx --> Wallet
    Tx --> Ledger
    Tx --> Fraud
    Tx --> Notif
    Tx --> Audit

    Reconcile --> Wallet
    Reconcile --> Ledger
    Reconcile --> Tx
    Reconcile --> Notif

    Wallet --> User
    Wallet --> Ledger

    Auth --> Common
    User --> Common
    Wallet --> Common
    Ledger --> Common
    Tx --> Common
    Refund --> Common
    Payment --> Common
    Fraud --> Common
    Reconcile --> Common
    Notif --> Common
    Audit --> Common
```

**Enforcement Rules:**
- **Rule 1:** Module A may inject Module B's **service interface / public façade**, never Module B's `@Repository`.
- **Rule 2:** REST controllers never inject repositories; they call services and return DTOs only (never JPA entities).
- **Rule 3:** Lower-level financial modules (`ledger`, `wallet`) never depend on `transaction`, `payment`, `refund`, or `admin`.
- *(Optional Phase 1/6 enhancement: verify these package rules automatically using ArchUnit!)*

---

## 4. Request Lifecycle & Security Pipeline

Every incoming HTTP request passes through a deterministic chain:

```mermaid
sequenceDiagram
    autonumber
    participant Client
    participant ReqId as RequestIdFilter (MDC)
    participant Sec as Spring Security Filter Chain
    participant Ctrl as REST Controller
    participant Idemp as Idempotency Guard (Phase 3)
    participant Svc as Domain Service (@Transactional)
    participant DB as PostgreSQL

    Client->>ReqId: HTTP Request (/api/v1/...)
    ReqId->>ReqId: Read/Generate X-Request-Id, put in MDC
    ReqId->>Sec: Forward
    Sec->>Sec: Validate JWT signature, expiry & roles\n(401 if invalid/expired)
    Sec->>Ctrl: Authenticated SecurityContext
    Ctrl->>Ctrl: Bean Validation (@Valid) on Request DTO\n(scale <= 2, positive amount, required fields)
    Ctrl->>Idemp: Check Idempotency-Key (for financial mutations)
    Idemp->>DB: INSERT key / Verify SHA-256 payload hash
    alt Duplicate completed key (same hash)
        Idemp-->>Client: Return cached HTTP response
    else Hash mismatch / In-progress
        Idemp-->>Client: 422 / 409 RFC 7807 ProblemDetail
    else New key
        Ctrl->>Svc: Execute financial use case
        Svc->>DB: Begin TX -> Lock wallets (canonical order)\n-> Check status/balance/fraud\n-> Update balance + Insert ledger entries\n-> (Phase 4) Insert outbox_events -> Commit
        DB-->>Svc: Committed
        Svc-->>Ctrl: Response DTO
        Ctrl-->>Client: 200/201 JSON + X-Request-Id header
    end
    Note over Ctrl,Client: Any exception is mapped centrally by\n@RestControllerAdvice to RFC 7807 ProblemDetail\n(no stack traces, no leaked SQL/secrets)
```

---

## 5. Strong vs. Eventual Consistency Boundaries

| Operation / Data Flow | Boundary | Mechanism | Why |
|---|---|---|---|
| Deposit / P2P / Merchant Pay / Withdrawal | **Strong (Sync ACID)** | Single PostgreSQL transaction: row lock + balance update + balanced ledger posting + tx status | Zero tolerance for lost updates, negative balances, or unbalanced books |
| Refund / Reversal | **Strong (Sync ACID)** | Lock original payment row + canonical wallet locks + compensating ledger entries | Prevents concurrent over-refunds & negative merchant balance |
| Idempotency Key Claim | **Strong (Sync ACID)** | PostgreSQL `UNIQUE (user_id, endpoint, idempotency_key)` constraint | Eliminates TOCTOU races on simultaneous retries |
| Failed Transaction Record | **Strong (Isolated TX)** | Separate committed TX (`INITIATED` first or `REQUIRES_NEW` failure writer) | Ensures failure audit trail survives rollback of aborted financial posting |
| Outbox Event Insert | **Strong (Same TX)** | Written to `outbox_events` inside the financial commit transaction | Eliminates dual-write loss between DB and Kafka |
| Kafka Publish & In-App Notification | **Eventual (Async)** | Background relay → Kafka (at-least-once) → idempotent consumer (`processed_events`) | Broker/notification failure must never roll back a committed payment |
| Reconciliation & Admin Reports | **Eventual (Scheduled/Async)** | Periodic read-only scans against PostgreSQL (+ optional read replica later) | Heavy aggregation does not contend with hot financial write rows |
| Redis Metadata / Rate Limiting | **Non-Authoritative (Phase 4)** | TTL cache with fallback to DB / fail-safe behavior | Redis eviction/restart can never corrupt money |

---

## 6. Transactional Outbox & Notification Pipeline (Phase 4)

```mermaid
flowchart LR
    subgraph SyncTX["1. Synchronous Financial Transaction (ACID)"]
        W["Update wallets.balance"]
        L["Insert ledger_entries"]
        T["Update transactions = SUCCESS"]
        O["Insert outbox_events (PENDING)"]
    end

    Relay["2. Outbox Relay Job\n(@Scheduled, SELECT ... FOR UPDATE SKIP LOCKED)"]
    Kafka[("3. Apache Kafka\nledgerx.financial-events")]
    Consumer["4. Notification Consumer\n(Checks processed_events.event_id)"]
    Inbox[("5. PostgreSQL\nnotifications")]

    SyncTX -->|"Single DB Commit"| O
    O -->|"Poll pending batch"| Relay
    Relay -->|"Publish event"| Kafka
    Relay -->|"Mark PUBLISHED"| O
    Kafka -->|"Deliver (at-least-once)"| Consumer
    Consumer -->|"Deduplicate & insert"| Inbox
```

**Key Guarantees:**
- **Zero lost events:** Even if Kafka is down when a transfer completes, the event sits safely in `outbox_events` and is relayed once Kafka recovers.
- **No duplicate relay across multiple app instances:** `FOR UPDATE SKIP LOCKED` lets multiple backend instances claim disjoint outbox batches safely.
- **No duplicate user notifications:** Consumer inserts `event_id` into `processed_events` (unique PK) inside the same transaction as inserting into `notifications`.

---

## 7. Security Architecture

| Layer | Control | Notes |
|---|---|---|
| **Password Storage** | BCrypt (cost >= 10, env-configurable) | Never logged or returned in DTOs |
| **Access Token** | Short-lived JWT (`<= 15 min`) in `Authorization: Bearer` | Stateless signature check; kept in memory on React client |
| **Refresh Token** | Opaque random token, 7-day TTL, `SHA-256` hashed in PostgreSQL | `HttpOnly; SameSite=Strict` cookie (`Secure` in prod); rotated on every refresh; **reuse triggers revocation of entire token family** |
| **CSRF Defense** | `SameSite=Strict` cookie + `Origin` validation on `/api/v1/auth/refresh` & `/logout` | Bearer-token APIs are immune to classic cookie CSRF |
| **CORS** | Explicit allow-list of frontend origin(s) via env config | No `*` with `allowCredentials(true)` |
| **Authorization** | Role-based (`@PreAuthorize`) **AND** ownership check in service layer | Prevents IDOR (e.g., User A reading User B's wallet or tx by guessing ID) |
| **Input & Export Safety** | Bean Validation, `scale <= 2` money check, CSV formula prefixing | Prevents injection, silent rounding, and malicious spreadsheet exports |
| **Log Hygiene** | Correlation ID in MDC; explicit DTO/masking discipline | Passwords, JWTs, refresh cookies, and full bank/card strings never logged |
| **Secrets** | Environment variables / `.env.example` (never committed `.env`) | Hardcoded secrets strictly forbidden |

---

## 8. Observability & Deployment Topology

### Incremental Deployment Evolution
- **Phases 1–3 (Core Dev):** Local Spring Boot + PostgreSQL (Docker or local install). Testcontainers PostgreSQL for automated integration & concurrency tests.
- **Phase 4 (Advanced Backend):** Add Redis & Apache Kafka containers via `docker-compose.yml`.
- **Phase 5 (Full Stack):** Add React/Vite frontend container/dev server.
- **Phase 6 (Portfolio Deployment):** AWS EC2 (or single-VM Docker Compose) behind reverse proxy (HTTPS/TLS), CI/CD via GitHub Actions, observability via **Spring Boot Actuator → Prometheus → Grafana**.

### Planned Core Metrics (Phase 6)
- `http.server.requests` (p50/p95/p99 latency by route & status)
- `ledgerx.transactions.total` (tags: `type`, `status`)
- `ledgerx.transactions.amount.inr` (distribution summary)
- `ledgerx.locks.deadlock_retries.total`
- `ledgerx.reconciliation.discrepancies.count` (alert if > 0!)
- `ledgerx.outbox.pending.count` & publish lag
- HikariCP active/pending DB connections & JVM heap/GC

---

## 9. Failure Modes & Resilience Matrix

| Failure Scenario | Expected System Behavior | Financial Impact |
|---|---|---|
| **Client retries transfer after network timeout** | Idempotency gate returns original committed response (`200/201`) | Zero double-charge |
| **Concurrent `A → B` and `B → A` transfers** | Canonical wallet ID lock ordering prevents deadlock; if `40P01` occurs, bounded retry | Zero corruption |
| **50 concurrent debits on wallet with ₹1,000** | Pessimistic lock serializes debits; exact valid subset succeeds, rest get `INSUFFICIENT_FUNDS` | Balance >= `0.00` always |
| **Simulated payment gateway throws/fails** | Tx transitions to `FAILED` via isolated persistence; zero ledger entries posted | Zero phantom funds |
| **Exception thrown mid-transfer (after debit)** | Spring rolls back the entire PostgreSQL transaction atomically | Both wallets unchanged; `FAILED` recorded separately |
| **App crashes mid-request before DB commit** | PostgreSQL aborts uncommitted TX; stuck-tx sweeper reconciles orphaned `INITIATED` rows | Consistent DB state |
| **PostgreSQL goes down** | `/actuator/health/readiness` returns `503`; financial writes fail fast with `503 ProblemDetail` | Zero partial writes |
| **Redis goes down (Phase 4)** | Metadata cache falls back to PostgreSQL; financial correctness unaffected | Zero balance impact |
| **Kafka goes down (Phase 4)** | Financial TX commits normally with `outbox_events = PENDING`; relay drains backlog on recovery | Zero lost payments or notifications |
| **Reconciliation detects balance mismatch** | Creates immutable discrepancy report & alerts admins; **never auto-edits history** | Audit integrity preserved |
| **Merchant lacks funds to refund customer** | Rejects refund with `INSUFFICIENT_FUNDS` | Zero negative merchant balance |

---

## 10. Open Questions Before Database Design

No blocking architectural gaps remain. Upon your approval of this HLD, the next step is **[DATABASE_DESIGN.md](DATABASE_DESIGN.md)** (ER diagram, exact PostgreSQL DDL/Flyway migration plan, constraints, immutability triggers, and indexing strategy).
