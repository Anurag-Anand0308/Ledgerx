# LedgerX — Digital Wallet and Payment System

> A production-inspired digital wallet and payment platform built with **Java 25**, **Spring Boot 4.2.1**, **PostgreSQL**, and **React** — engineered to demonstrate financial data consistency, double-entry accounting, concurrency control, idempotency, and event-driven reliability.

> **Project Status:** Phase 5 Complete (Backend 64/64 Tests + React Frontend Built) → Ready for Phase 6 (Docker, CI/CD, Monitoring, Load Testing)  
> **Currency:** INR (`₹`) — Simulated funds only (no real banking integration)  
> **Architecture:** Modular Monolith (incremental infrastructure adoption)

---

## Key Engineering Highlights (Planned)

- **Double-Entry Ledger:** Append-only, immutable ledger where every completed transaction enforces `SUM(debits) == SUM(credits)`.
- **ACID & Concurrency Control:** Atomic balance updates, `SELECT ... FOR UPDATE` with canonical lock ordering (deadlock prevention), optimistic vs. pessimistic locking comparison, and DB `CHECK (balance >= 0)` invariants.
- **Idempotency:** Safe retries for all mutating financial endpoints via per-user idempotency keys, request payload hashing, and DB uniqueness constraints.
- **Transaction Lifecycle & Failure Retention:** Explicit state machine (`INITIATED → PROCESSING → SUCCESS | FAILED | REVERSED`) retaining failed records without committing failed postings.
- **Refunds & Compensating Entries:** Full and partial merchant refunds linked to original transactions, preventing over-refunds under concurrency.
- **Fraud & Reconciliation:** Rule-based configurable limits, scheduled ledger-vs-balance reconciliation, and immutable discrepancy reports.
- **Event-Driven Reliability (Later Phase):** Transactional Outbox pattern with Apache Kafka for decoupled, at-least-once notifications.
- **Observability & Quality:** Spring Boot Actuator, Prometheus, Grafana, JUnit 5, Mockito, Testcontainers, and k6/JMeter concurrency benchmarks.

---

## Planned Technology Stack (Introduced Incrementally)

| Layer | Technologies | Introduced In |
|---|---|---|
| Backend Core | Java 25, Spring Boot 4.2.1, Spring WebMVC, Maven Wrapper, Bean Validation | Phase 1 |
| Persistence | PostgreSQL, Spring Data JPA, Hibernate, Flyway | Phase 1 |
| Security | Spring Security, JWT (Access + Refresh rotation), BCrypt | Phase 1 |
| Testing | JUnit 5, Mockito, Testcontainers, Postman | Phases 1–6 |
| Caching & Events | Redis 7 (non-authoritative cache & rate limiter), Apache Kafka (KRaft + Transactional Outbox) | Phase 4 |
| Frontend | React.js, Vite, Tailwind CSS, Axios | Phase 5 |
| Docs & API | OpenAPI / Swagger UI, RFC 7807 `ProblemDetail` | Phase 1+ |
| DevOps & Monitoring | Docker, Docker Compose, GitHub Actions, AWS EC2, Actuator, Prometheus, Grafana | Phase 6 |
| Load Testing | k6 or Apache JMeter | Phase 6 |

---

## Documentation Index

| Document | Purpose | Status |
|---|---|---|
| [docs/SRS.md](docs/SRS.md) | Software Requirements Specification, scope, risks, NFRs, use cases | Approved (v0.2) |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Phased implementation roadmap and exit criteria | Approved Baseline |
| [docs/PROGRESS.md](docs/PROGRESS.md) | Live progress tracker, pending tasks, decisions, and next steps | Active |
| [docs/ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md) | Architecture Decision Records (ADRs) with trade-offs | Accepted (`ADR-001`–`ADR-010`) |
| [docs/HLD.md](docs/HLD.md) | High-Level Design & modular monolith architecture | Approved (v0.2) |
| [docs/LLD.md](docs/LLD.md) | Low-Level Design, class contracts, state machines, sequence diagrams | Approved (v0.2) |
| [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) | ER diagram, schema, constraints, indexing, locking strategy | Approved (v0.2) |
| [docs/API_SPECIFICATION.md](docs/API_SPECIFICATION.md) | Versioned REST API contracts (`/api/v1/...`), error payloads | Approved (v0.2) |
| [docs/TESTING.md](docs/TESTING.md) | Testing pyramid, financial invariants, concurrency & load test plan | Approved (v0.2) |

---

## Getting Started (Local Development)

```powershell
# 1. Start PostgreSQL 16 (Kafka & Redis optional via KAFKA_ENABLED / REDIS_ENABLED)
docker compose up -d --wait

# 2. Build & run backend tests (uses Testcontainers PostgreSQL 16)
.\ledgerx-backend\mvnw.cmd -f ledgerx-backend\pom.xml test

# 3. Run the backend (profile: dev, port 8080)
.\ledgerx-backend\mvnw.cmd -f ledgerx-backend\pom.xml spring-boot:run

# 4. Install & run the React frontend (Vite proxies /api -> localhost:8080, port 5173)
npm.cmd --prefix ledgerx-frontend install
npm.cmd --prefix ledgerx-frontend run dev
```

*Active endpoints (dev profile):* `/swagger-ui.html`, `/api/v1/auth/*`, `/api/v1/users/*`, `/api/v1/wallets/*`, `/api/v1/deposits`, `/api/v1/withdrawals`, `/api/v1/transfers`, `/api/v1/transactions/*`, `/api/v1/merchants/*`, `/api/v1/payments/*`, `/api/v1/refunds/*`, `/api/v1/notifications/*`, `/api/v1/admin/*`, `/actuator/health/*`.
