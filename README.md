# LedgerX — Digital Wallet and Payment System

> A production-inspired digital wallet and payment platform built with **Java 25**, **Spring Boot 4.2.1**, **PostgreSQL 16**, and **React** — engineered to demonstrate financial data consistency, double-entry accounting, concurrency control, idempotency, and event-driven reliability.

> **Project Status:** **All Phases Complete (Phases 0–6)** — Backend (`64/64` tests passing), React Frontend (`vite build` green), Docker Compose Full Stack, Prometheus + Grafana, GitHub Actions CI, k6 Load Script & AWS EC2 Guide  
> **Currency:** INR (`₹`) — Simulated funds only (no real banking integration)  
> **Architecture:** Modular Monolith with acyclic domain dependencies and PostgreSQL as sole financial source of truth

---

## Architecture Overview

```mermaid
flowchart LR
    Client["React SPA\n(Vite / Nginx)"] -->|"/api/v1 (Same-Origin\nHttpOnly Cookie + JWT)"| API["LedgerX Backend\n(Spring Boot 4.2.1 / Java 25)"]
    API --> PG[("PostgreSQL 16\nAuthoritative Ledger SoT")]
    API -.->|"Optional non-authoritative\nmetadata cache & rate limit"| Redis[("Redis 7")]
    API -.->|"Transactional Outbox\nFOR UPDATE SKIP LOCKED"| Kafka[["Apache Kafka 3.9\n(KRaft)"]]
    Kafka -.->|"Idempotent Consumer"| API
    Prom["Prometheus"] -->|"/actuator/prometheus\n(internal only)"| API
    Graf["Grafana"] --> Prom
```

---

## Key Engineering Highlights

- **Double-Entry Immutable Ledger:** Append-only `ledger_entries` guarded by PostgreSQL trigger `trg_ledger_entries_immutable`; every completed transaction enforces `SUM(debits) == SUM(credits)` using `BigDecimal` + `NUMERIC(19, 2)`.
- **ACID & Concurrency Control:** `SELECT ... FOR UPDATE` with canonical ascending UUID lock ordering (deadlock prevention), `SET LOCAL lock_timeout = '3s'`, `DeadlockRetryExecutor`, and DB `CHECK (balance >= 0)` invariants.
- **Idempotency:** Atomic `INSERT ... ON CONFLICT DO NOTHING` PostgreSQL gate with canonical SHA-256 request hashing (`422` on payload mismatch, `409` while in progress, `Idempotent-Replayed: true` on replay).
- **Transaction Lifecycle & Failure Retention:** Explicit state machine (`INITIATED → PROCESSING → SUCCESS | FAILED | PENDING_REVIEW | REVERSED`) retaining `FAILED` records via `REQUIRES_NEW` without committing failed ledger postings.
- **Refunds, Reversals & Reconciliation:** Full/partial merchant refunds with row-locked parent transactions preventing concurrent over-refunds; compensating reversals; scheduled read-only reconciliation checking 4 invariants without silently altering history.
- **Fraud & Audit Logging:** Strategy-pattern fraud rules (`MIN_TX_AMOUNT`, `MAX_TX_AMOUNT`, rolling 24h `DAILY_OUTGOING_CAP`, `VELOCITY_BURST` review queue) plus immutable JSONB `audit_logs`.
- **Event-Driven Reliability:** Transactional Outbox pattern with `FOR UPDATE SKIP LOCKED` relay, Kafka KRaft broker, and idempotent in-app notifications (`processed_events` + `UNIQUE (event_id, user_id)`).
- **Security:** BCrypt hashing, in-memory JWT access tokens, SHA-256 hashed rotating `HttpOnly; SameSite=Strict` refresh cookies with reuse family revocation, RBAC + IDOR enforcement, RFC 7807 `ProblemDetail` errors, CSV formula-injection neutralization, and env-driven `AdminBootstrapRunner` (zero hardcoded credentials).
- **Observability & DevOps:** Spring Boot Actuator health probes, Micrometer Prometheus metrics (blocked externally by Nginx), Grafana dashboard provisioning, multi-stage non-root Dockerfiles, GitHub Actions CI, and k6 load script.

---

## Verified Test & Concurrency Benchmark Highlights

*Measured on Testcontainers PostgreSQL `16-alpine`, Java `25.0.5.1`, HikariCP pool `10` (see [docs/TESTING.md](docs/TESTING.md) for full details):*

| Scenario | Result | Invariants |
|---|---|---|
| Full backend suite (`mvnw test`) | **64 / 64 passed** (`0` failures, `0` errors) | All 5 SQL invariants verified |
| Hot-wallet contention — **Pessimistic (`FOR UPDATE`)** (30 threads × ₹10) | **30/30 succeeded**, `0` retries, `237 ms` | Exact `₹300.00` (0 lost updates) |
| Hot-wallet contention — **Optimistic (`@Version`, max 5 retries)** (30 threads × ₹10) | **14/30 succeeded**, `101` retries, `16` exhausted, `236 ms` | Exact `₹140.00` (0 lost updates) |
| Double-spend race (50 threads × ₹100 on ₹1,000 wallet) | **10 succeeded**, **40 `INSUFFICIENT_FUNDS`** | Final balance `₹0.00` |
| Opposite-direction deadlock (25 `A→B` + 25 `B→A`) | **50/50 succeeded**, `0` unhandled deadlocks | Sum preserved exactly |
| Live E2E seeding + P2P + QR Pay + Reconciliation (`seed-dev-accounts.ps1`) | **10/10 workflows passed** (Runs 1, 2 & 3 idempotent) | `MATCHED`, `debits == credits == 20750.00`, `0` discrepancies |

*Load test script (`load-tests/p2p-transfer.js`) is ready for k6 execution — no synthetic load numbers are claimed until executed against your target host.*

---

## Technology Stack

| Layer | Technologies |
|---|---|
| Backend Core | Java 25, Spring Boot 4.2.1, Spring WebMVC, Spring Security, JJWT 0.13, Bean Validation, Maven Wrapper |
| Persistence | PostgreSQL 16, Spring Data JPA, Hibernate 7, Flyway (`V1`–`V5`) |
| Caching & Events | Redis 7 (non-authoritative cache & rate limiter), Apache Kafka 3.9 (KRaft + Transactional Outbox) |
| Frontend | React 18, Vite 6, Tailwind CSS, Axios, Lucide React |
| Testing | JUnit 5, Mockito, Spring MockMvc, Testcontainers (`postgres:16-alpine`), k6 |
| Observability & DevOps | Actuator, Micrometer Prometheus, Grafana 11, Docker, Docker Compose, Nginx, GitHub Actions, AWS EC2 guide |

---

## Quick Start

### Option A — Local Development (PostgreSQL in Docker, fast inner loop)

```powershell
# 1. Start PostgreSQL 16 (Kafka & Redis optional via KAFKA_ENABLED / REDIS_ENABLED)
docker compose up -d --wait postgres

# 2. Run full backend test suite (Testcontainers PostgreSQL 16)
.\ledgerx-backend\mvnw.cmd -f ledgerx-backend\pom.xml test

# 3. Start backend (port 8080, dev profile) with env-driven ADMIN bootstrap
$env:ADMIN_BOOTSTRAP_ENABLED="true"
$env:ADMIN_BOOTSTRAP_EMAIL="admin@ledgerx.local"
$env:ADMIN_BOOTSTRAP_MOBILE="9000000000"
$env:ADMIN_BOOTSTRAP_FULL_NAME="LedgerX Admin"
$env:ADMIN_BOOTSTRAP_PASSWORD="<your-strong-admin-password>"
.\ledgerx-backend\mvnw.cmd -f ledgerx-backend\pom.xml spring-boot:run

# 4. Seed demo accounts (copy ADMIN_BOOTSTRAP_* & SEED_* from .env.example to scripts\dev-accounts.local.env)
powershell -ExecutionPolicy Bypass -File .\scripts\seed-dev-accounts.ps1

# 5. Start React frontend (Vite proxies /api -> localhost:8080, port 5173)
npm.cmd --prefix ledgerx-frontend install
npm.cmd --prefix ledgerx-frontend run dev
```

*Demo accounts:* `ADMIN` (`/admin`), `CUSTOMER` 1 & 2 (`/dashboard`, funded with `₹10,000.00` simulated INR), and approved `MERCHANT` (`/merchant`). Passwords must be 10–72 characters and mobile numbers must match `^[6-9][0-9]{9}$`. The seeding script enforces loopback-only URLs, refuses `prod`, never bypasses the ledger, and never logs passwords or tokens.

### Option B — Full Containerized Stack (App + Infra + Prometheus + Grafana)

```powershell
# Populate .env from .env.example (set JWT_SECRET, DB passwords, etc.), then:
docker compose -f docker-compose.full.yml up --build -d
```

- Frontend (Nginx): `http://localhost:8088`
- Backend API (loopback): `http://127.0.0.1:8080`
- Prometheus (loopback): `http://127.0.0.1:9090`
- Grafana (loopback): `http://127.0.0.1:3000` (auto-provisioned *LedgerX Backend Overview* dashboard)

---

## Documentation Index

| Document | Purpose |
|---|---|
| [docs/SRS.md](docs/SRS.md) | Software Requirements Specification, scope, risks, NFRs, use cases |
| [docs/HLD.md](docs/HLD.md) | High-Level Design & modular monolith architecture |
| [docs/LLD.md](docs/LLD.md) | Low-Level Design, class contracts, state machines, sequence diagrams |
| [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) | ER diagram, schema, constraints, indexing, locking strategy |
| [docs/API_SPECIFICATION.md](docs/API_SPECIFICATION.md) | Versioned REST API contracts (`/api/v1/...`), RFC 7807 errors |
| [docs/ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md) | ADRs (`ADR-001` through `ADR-011`) with trade-offs |
| [docs/TESTING.md](docs/TESTING.md) | Testing strategy, invariants, measured concurrency benchmarks, k6 plan |
| [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) | AWS EC2 deployment, firewall, TLS, secrets & backup guide |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Phased implementation roadmap and exit criteria |
| [docs/PROGRESS.md](docs/PROGRESS.md) | Complete project milestone & decision log |
