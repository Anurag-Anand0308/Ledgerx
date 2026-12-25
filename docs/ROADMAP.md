# Development Roadmap — LedgerX

> **Strategy:** Build incrementally from a rock-solid, strongly consistent financial core (PostgreSQL only) before adding distributed infrastructure (Redis, Kafka), UI, and deployment.

---

## Roadmap Overview

```mermaid
flowchart LR
    P0["Phase 0: Planning & Design"] --> P1["Phase 1: Foundation"]
    P1 --> P2["Phase 2: Core Financial Engine"]
    P2 --> P3["Phase 3: Financial Reliability"]
    P3 --> P4["Phase 4: Advanced Backend"]
    P4 --> P5["Phase 5: React Frontend"]
    P5 --> P6["Phase 6: Testing & Deployment"]
```

---

## Phase 0: Planning & System Design *(Current Phase)*

**Deliverables:**
- Workspace inspection & requirements review
- MVP vs. Advanced scope definition
- Software Requirements Specification ([SRS.md](SRS.md)) & measurable NFRs
- Initial ADRs ([ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md))
- *After approval:*
  - High-Level Design ([HLD.md](HLD.md))
  - Database ER diagram & constraints ([DATABASE_DESIGN.md](DATABASE_DESIGN.md))
  - Low-Level Design & state machines ([LLD.md](LLD.md))
  - REST API specification ([API_SPECIFICATION.md](API_SPECIFICATION.md))
  - Test plan ([TESTING.md](TESTING.md))
  - Project folder structure

**Exit Criteria:** User approves SRS decisions, HLD, DB schema, and API contracts.

---

## Phase 1: Foundation

**Infrastructure:** Java 21, Spring Boot, PostgreSQL (Docker), Flyway  
**Modules:** Common/Config, `auth`, `user`, `wallet` (creation & read)

**Deliverables:**
- Maven Spring Boot project scaffold + modular package structure
- PostgreSQL + Flyway baseline migrations (`users`, `refresh_tokens`, `wallets`)
- Standardized RFC 7807 `ProblemDetail` exception handling & `X-Request-Id` correlation filter
- Spring Security + BCrypt + JWT access tokens + DB-backed refresh token rotation & logout
- Role-based authorization (`CUSTOMER`, `MERCHANT`, `ADMIN`) + seeded admin bootstrap
- User profile endpoints & automatic INR wallet creation on customer registration
- OpenAPI / Swagger UI integration
- Unit & integration tests (Testcontainers PostgreSQL)

**Exit Criteria:** All auth & wallet tests pass; Swagger UI works; zero JPA entities exposed.

---

## Phase 2: Core Financial Engine

**Infrastructure:** Still **PostgreSQL only** (no Redis/Kafka yet)  
**Modules:** `transaction`, `ledger`, `wallet` (internal debit/credit)

**Deliverables:**
- System clearing accounts (`SYS_DEPOSIT_CLEARING`, `SYS_WITHDRAWAL_CLEARING`)
- Append-only `ledger_entries` table with DB immutability trigger
- Double-entry ledger posting service (`SUM(DEBIT) == SUM(CREDIT)` invariant assertion)
- Simulated deposit flow (with mock gateway success/failure)
- Transaction lifecycle state machine (`INITIATED → PROCESSING → SUCCESS | FAILED | REVERSED`) retaining failed transactions safely
- Atomic P2P transfer with recipient lookup (masked PII), self-transfer prevention, rollback handling
- Simulated withdrawal flow (basic limits & balance check)
- Paginated transaction history with filtering & search by reference
- Unit + Testcontainers integration tests verifying ledger invariants

**Exit Criteria:** Deposits, P2P, and withdrawals produce balanced, immutable ledger entries and pass negative/rollback tests.

---

## Phase 3: Financial Reliability

**Infrastructure:** PostgreSQL only  
**Modules:** `idempotency` (shared/transaction), `refund`, `reconciliation`, core `fraud` limits, minimal `admin` controls

**Deliverables:**
- Idempotency key handling (per-user scope, SHA-256 payload hash, DB `UNIQUE` gate, concurrent retry tests)
- Concurrency control: pessimistic locking (`SELECT ... FOR UPDATE`) with canonical lock ordering
- Deadlock handling (`40P01`) & lock timeout retry strategy
- Optimistic (`@Version`) vs. pessimistic locking comparison tests
- Min/max/daily (rolling 24h) transaction limits
- Full reversal & linked refund engine (prevent duplicate & over-refund under concurrency)
- Scheduled & on-demand reconciliation job (wallet balance vs ledger sum + global debit/credit balance)
- Minimal admin freeze/unfreeze wallet endpoint enforcing frozen-wallet rules
- Multi-threaded Testcontainers concurrency & invariant test suite

**Exit Criteria:** 50+ concurrent transfers/debits/refunds produce 0 negative balances, 0 duplicate executions, and 0 reconciliation discrepancies.

---

## Phase 4: Advanced Backend Features

**Infrastructure Introduced Here:** **Redis** (caching/rate-limiting), **Apache Kafka** (async events)  
**Modules:** `payment` (merchant/QR), `fraud` (full rule engine), `audit`, `notification`, full `admin`

**Deliverables:**
- Merchant registration, approval workflow, payment requests, opaque QR payloads, customer-to-merchant payments, receipts
- Full merchant partial & full refund endpoints linked to merchant payments
- Configurable rule-based fraud detection + flagged transaction review queue
- Immutable `audit_logs` for admin and security-sensitive actions
- Redis integration strictly for non-authoritative caching (e.g., merchant metadata/rate limits/read caches) — **never** authoritative balance storage
- Transactional Outbox pattern (`outbox_events` table + poller/relay)
- Apache Kafka producer & idempotent consumer for async in-app notifications (verified resilient when broker is down)
- CSV & PDF transaction statement export (capped window, CSV formula-injection safe)
- Full Admin APIs (users, wallets, transactions, suspicious reviews, reports, audit logs, rates)

**Exit Criteria:** Outbox survives Kafka downtime with zero lost financial commits and zero duplicate notifications; merchant QR and fraud review flows pass integration tests.

---

## Phase 5: Frontend Development

**Stack:** React.js, Vite, Tailwind CSS, Axios

**Deliverables:**
- Auth pages (login, register, token refresh interceptor)
- Customer dashboard (wallet overview, balance, status badge)
- Deposit, withdrawal, and P2P transfer flows (auto-generating idempotency keys per user action!)
- Transaction history table (pagination, filters, reference search, receipt modal, CSV/PDF export)
- Notification center (in-app unread/read)
- Merchant dashboard (create QR/payment request, receipts, merchant history, issue refund)
- Admin dashboard (users, freeze/unfreeze, flagged tx queue, reconciliation reports, audit logs)

**Exit Criteria:** End-to-end user journeys work seamlessly against the Spring Boot API.

---

## Phase 6: Testing, Containerization, Deployment & Monitoring

**Stack:** Docker, Docker Compose, GitHub Actions, AWS EC2, Actuator, Prometheus, Grafana, k6/JMeter

**Deliverables:**
- Security test suite & OWASP/secret-logging review
- Financial invariant regression suite
- k6 or JMeter load/contention tests with documented **actual measured results**
- Multi-stage Dockerfiles & full `docker-compose.yml` (Backend, Frontend, PostgreSQL, Redis, Kafka, Prometheus, Grafana)
- GitHub Actions CI pipeline (build, test, lint, Docker image build)
- AWS EC2 deployment guide & live demo setup
- Spring Boot Actuator + Prometheus scraping + Grafana dashboards (latency, TPS, errors, JVM, DB pool, reconciliation alerts)
- Polished portfolio `README.md` with architecture diagrams, measured benchmarks, and demo walkthrough

**Exit Criteria:** One-command local startup via Docker Compose, passing CI pipeline, documented load test benchmarks, and interview-ready documentation.
