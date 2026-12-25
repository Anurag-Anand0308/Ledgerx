# Software Requirements Specification (SRS) — LedgerX

> **Document Version:** 0.2 (Baseline Approved)  
> **Status:** Approved (Ready for Architecture & DB Design)  
> **Last Updated:** 2026-12-25  
> **Scope:** Digital Wallet and Payment System (Educational, Simulated Funds, INR Only)

---

## 1. Purpose & Project Overview

**LedgerX** is a production-inspired, educational digital wallet and payment backend built to demonstrate strong backend engineering fundamentals:

- ACID database transaction management
- Double-entry accounting invariants
- Concurrent request handling & deadlock prevention
- Idempotent financial API design
- API security & role-based access control
- Reliable asynchronous event processing (Transactional Outbox + Kafka)
- Automated testing, observability, and cloud deployment

**Out of Scope (Explicit Non-Goals):**
- Real banking, UPI, NEFT/IMPS, card network, or RBI-regulated payment integrations
- Multi-currency conversion / FX rates (INR only)
- Machine-learning fraud detection
- Interest calculation, lending, credit lines, or split-bill groups
- Microservices decomposition (start as a modular monolith)

---

## 2. Actors & Roles

| Actor | Role Code | Description |
|---|---|---|
| **Customer** | `CUSTOMER` | Registers, holds a wallet, deposits simulated funds, sends/receives P2P transfers, pays merchants, withdraws funds, views history & notifications. |
| **Merchant** | `MERCHANT` | Accepts customer payments via payment requests / QR codes, views merchant transaction history, issues full or partial refunds. |
| **Administrator** | `ADMIN` | Bootstrapped privileged account (never self-registered). Manages user/wallet status (`FREEZE`/`UNFREEZE`), reviews flagged transactions, monitors reconciliation & audit logs. **Cannot** arbitrarily edit balances or delete financial records. |
| **System Scheduler** | Internal | Runs reconciliation jobs, stuck-transaction recovery, expired payment request cleanup, and outbox relay. |
| **Simulated Gateway** | Internal Mock | Simulates external deposit/withdrawal clearing outcomes (success, failure, latency/timeout) deterministically for testing. |

---

## 3. High-Level Use Case Diagram

```mermaid
flowchart LR
    Customer(["Customer"])
    Merchant(["Merchant"])
    Admin(["Administrator"])
    Scheduler(["System Scheduler"])

    subgraph LedgerX["LedgerX Platform"]
        UC_Auth["Register / Login / Refresh / Logout / Reset Password"]
        UC_Wallet["View Wallet Balance & Status"]
        UC_Deposit["Deposit Simulated Funds"]
        UC_P2P["P2P Transfer"]
        UC_Pay["Pay Merchant / Scan QR Request"]
        UC_Withdraw["Withdraw Simulated Funds"]
        UC_History["View & Export Transaction History"]
        UC_Notif["View In-App Notifications"]

        UC_MerchantReq["Create QR / Payment Request"]
        UC_Refund["Issue Full / Partial Refund"]
        UC_MerchantTx["View Merchant Receipts & History"]

        UC_Freeze["Freeze / Unfreeze Wallet"]
        UC_Fraud["Review Flagged Transactions"]
        UC_Users["Manage Users & Merchants"]
        UC_Audit["View Audit Logs & Reports"]
        UC_Reconcile["Run & Review Reconciliation"]
    end

    Customer --> UC_Auth
    Customer --> UC_Wallet
    Customer --> UC_Deposit
    Customer --> UC_P2P
    Customer --> UC_Pay
    Customer --> UC_Withdraw
    Customer --> UC_History
    Customer --> UC_Notif

    Merchant --> UC_Auth
    Merchant --> UC_Wallet
    Merchant --> UC_MerchantReq
    Merchant --> UC_Refund
    Merchant --> UC_MerchantTx
    Merchant --> UC_Notif

    Admin --> UC_Auth
    Admin --> UC_Freeze
    Admin --> UC_Fraud
    Admin --> UC_Users
    Admin --> UC_Audit
    Admin --> UC_Reconcile

    Scheduler --> UC_Reconcile
```

---

## 4. Scope Breakdown: MVP vs. Advanced Features

Separating the **MVP** from **Advanced** phases keeps delivery focused and ensures financial correctness is rock-solid before layering on distributed infrastructure.

| Capability | MVP (Phases 1–3) | Advanced (Phase 4+) |
|---|---|---|
| Auth & RBAC (`FR-01`) | Register, login, BCrypt, JWT access + DB-backed refresh token rotation, logout, role guards, profile read/update | Password reset flow (simulated delivery), account lockout / login rate limiting, Redis token revocation cache (optional) |
| Wallet (`FR-02`) | Auto-created INR wallet on customer registration, unique wallet code, view balance/details, `ACTIVE`/`FROZEN`/`CLOSED` enforcement | Merchant settlement wallet lifecycle, closure workflow checks |
| Deposits (`FR-03`) | Simulated deposit with deterministic mock gateway, validation, unique ref, success/fail recording | Simulated async gateway callback / timeout recovery |
| P2P Transfers (`FR-04`) | Lookup by wallet ID/email/mobile (masked), atomic debit/credit, self-transfer block, rollback on failure | Saved/recent payees, transfer notes sanitization |
| Double-Entry Ledger (`FR-05`) | Append-only ledger, system clearing accounts, strict `SUM(debit) == SUM(credit)`, DB immutability guard | Balance snapshot checkpoints for fast historical auditing |
| Merchant Payments (`FR-06`) | Deferred (schema designed cleanly) | Merchant registration/approval, payment requests, QR payload generation (opaque ID), customer pay, receipts |
| Transaction History (`FR-07`) | Paginated list, filter by type/status/date/amount, search by ref, detail view | Streaming CSV & PDF export (with formula-injection protection) |
| Transaction Lifecycle (`FR-08`) | `INITIATED`, `PROCESSING`, `SUCCESS`, `FAILED`, `REVERSED`; retained failed records | Stuck transaction sweeper job |
| Idempotency (`FR-09`) | Idempotency-Key header on deposit/transfer/refund, SHA-256 payload check, DB unique gate, concurrent handling | Configurable key TTL cleanup job |
| Concurrency (`FR-10`) | Pessimistic locking + canonical lock order, deadlock retry, optimistic vs pessimistic comparison tests | k6 / JMeter contention benchmarks & tuning |
| Withdrawals (`FR-11`) | Basic simulated withdrawal with limits & balance check (Phase 2/3) | Two-phase hold + mock bank confirmation & failure reversal |
| Refunds & Reversals (`FR-12`) | Full reversal + linked refund design (engine in Phase 3) | Merchant partial/full refunds linked to payment requests, over-refund concurrency guard |
| Notifications (`FR-13`) | Deferred (in-app DB table optional stub) | Transactional Outbox + Apache Kafka + async idempotent consumer + in-app notification APIs |
| Fraud Detection (`FR-14`) | Hard min/max per-tx & daily transfer limits (Phase 3) | Configurable rule engine (frequency, velocity, suspicious flags) + admin review queue |
| Reconciliation (`FR-15`) | On-demand & scheduled balance-vs-ledger check + global debit==credit check (Phase 3) | Discrepancy alerting, incremental checkpointing, rich admin reports |
| Administration (`FR-16`) | Basic freeze/unfreeze + tx view (Phase 3) | Full user/merchant management, flagged queue, audit log viewer, success/failure metrics |
| Caching & Messaging | **PostgreSQL only** | Redis (read-only caches / rate limits — never balance source of truth), Kafka |
| Frontend (`Phase 5`) | API tested via Swagger/Postman/Testcontainers | React + Vite + Tailwind CSS + Axios UI for Customer, Merchant, Admin |

---

## 5. Functional Requirements Summary & Review Notes

Each requirement below maps to the planned domain modules: `auth`, `user`, `wallet`, `transaction`, `ledger`, `payment`, `refund`, `notification`, `fraud`, `reconciliation`, `admin`, `audit`.

### FR-01: Authentication & Authorization
- Register (`CUSTOMER`, `MERCHANT`), login, logout, refresh token rotation, RBAC (`CUSTOMER`, `MERCHANT`, `ADMIN`), profile management, password reset.
- **Identified Gaps / Rules to Confirm:**
  - `ADMIN` accounts must be seeded via environment-driven bootstrap, never self-registered.
  - Refresh tokens must be stored **hashed** (SHA-256) in PostgreSQL for revocation and reuse detection.
  - Password reset requires an out-of-band delivery mechanism; in dev/portfolio mode use a simulated sink (never log raw tokens in production profiles).
  - Add login rate limiting / temporary lockout after consecutive failures.

### FR-02: Wallet Management
- Auto-create INR wallet on customer registration; unique public wallet code (distinct from internal PK); states `ACTIVE`, `FROZEN`, `CLOSED`; strict ownership authorization.
- **Identified Gaps / Rules to Confirm:**
  - Define whether `FROZEN` wallets can still receive **incoming** credits (recommended: allow refunds, clarify policy for deposits/P2P).
  - `CLOSED` requires zero balance (`0.00`) and zero in-flight transactions; closure is irreversible.
  - Confirm if `MERCHANT` accounts automatically get a merchant wallet on activation (recommended: yes).

### FR-03: Deposit Management
- Add simulated funds, validate amounts, simulate gateway responses, unique reference, retain failed deposits, prevent duplicates.
- **Identified Gaps / Rules to Confirm:**
  - Deterministic failure triggers for testing (e.g., configurable mock header/rule or test-mode amount range — never magic rules hidden in prod logic).
  - Enforce min/max deposit limits and unique `(provider, external_reference)` in addition to idempotency keys.

### FR-04: Peer-to-Peer Money Transfer
- Lookup recipient by wallet ID, email, or mobile; atomic debit/credit; balance check; block self-transfer; rollback on failure.
- **Identified Gaps / Rules to Confirm:**
  - Recipient lookup must return **masked** PII (e.g., wallet code + masked name) to prevent email/phone enumeration.
  - Lock both wallets in **canonical ID order** (smaller UUID/ID first) to prevent A→B / B→A deadlocks.
  - Define minimum transfer (`₹1.00`) and reject input amounts with > 2 decimal places (never silently round!).

### FR-05: Double-Entry Ledger
- Balanced entries per completed transaction (`SUM(debits) == SUM(credits)`), immutable/append-only, reference transaction ID, compensating entries for reversals, system clearing accounts.
- **Proposed Accounting Convention (Platform Perspective — Liability Model):**
  - Customer/Merchant wallets are **Liability** accounts (LedgerX owes the user that balance):
    - `CREDIT` increases wallet balance.
    - `DEBIT` decreases wallet balance.
  - System clearing accounts (`SYS_DEPOSIT_CLEARING`, `SYS_WITHDRAWAL_CLEARING`) balance external inflows/outflows:
    - Deposit `₹500`: `DEBIT SYS_DEPOSIT_CLEARING ₹500` | `CREDIT USER_WALLET ₹500`.
    - P2P `₹200` (A→B): `DEBIT WALLET_A ₹200` | `CREDIT WALLET_B ₹200`.
    - Withdrawal `₹100`: `DEBIT USER_WALLET ₹100` | `CREDIT SYS_WITHDRAWAL_CLEARING ₹100`.
    - Refund `₹150` (M→C): `DEBIT MERCHANT_WALLET ₹150` | `CREDIT CUSTOMER_WALLET ₹150`.
  - DB-level trigger/privilege guard rejects `UPDATE` and `DELETE` on `ledger_entries`.

### FR-06: Merchant Payments
- Merchant registration, unique merchant ID, payment requests, QR-based payments, receipts, merchant history.
- **Identified Gaps / Rules to Confirm:**
  - QR codes must encode an **opaque payment request token/ID**, never a client-editable amount.
  - Payment requests need `EXPIRES_AT`, `SINGLE_USE` vs `MULTI_USE` flag, and status (`PENDING`, `PAID`, `EXPIRED`, `CANCELLED`).
  - Confirm merchant approval step (`PENDING_APPROVAL` → `ACTIVE`) vs instant activation.

### FR-07: Transaction History
- Pagination, sorting, filtering (date, amount, type, status), search by reference, detail view, CSV/PDF export.
- **Identified Gaps / Rules to Confirm:**
  - Store all timestamps in UTC (`TIMESTAMPTZ`), render/export in `IST (Asia/Kolkata)`.
  - Cap export ranges/rows (e.g., max 90 days / 10,000 rows) and sanitize CSV fields to prevent CSV formula injection (`=`, `+`, `-`, `@`).

### FR-08: Transaction Lifecycle
- States: `INITIATED`, `PROCESSING`, `SUCCESS`, `FAILED`, `REVERSED`.
- **Proposed Rules:**
  - Terminal states for normal execution: `SUCCESS`, `FAILED`; `SUCCESS` may transition to `REVERSED` only for full reversal.
  - Partial/full **refunds** are modeled as separate linked transactions (`type = REFUND`, `parent_transaction_id`) so original transaction history remains immutable.
  - Retain `FAILED` transactions safely by committing `INITIATED` first (or recording `FAILED` in a `REQUIRES_NEW` transaction) separately from the rolled-back financial posting transaction.

### FR-09: Idempotency
- Idempotency key required on financial mutations (`POST` deposits, transfers, payments, withdrawals, refunds).
- **Proposed Rules:**
  - Scoped per `(user_id, endpoint, idempotency_key)` with DB `UNIQUE` constraint to stop concurrent duplicates at the database level.
  - Compare `SHA-256` hash of canonical request payload; reject mismatched reuse with `422 Unprocessable Entity` (or `409 Conflict`).
  - If an identical request arrives while the first is still `IN_PROGRESS`, return `409 Conflict` with `Retry-After`.
  - Default retention TTL: 24 hours (or 7 days — to confirm).

### FR-10: Concurrent Transaction Handling
- Prevent race conditions, double spending, negative balances, deadlocks; compare optimistic vs pessimistic locking.
- **Proposed Rules:**
  - Primary financial path: pessimistic `SELECT ... FOR UPDATE` with canonical ID lock ordering + bounded retry on deadlock (`40P01`) / lock timeout.
  - Dedicated test/demo comparison against optimistic `@Version` locking under high contention.
  - Safety net: DB `CHECK (balance >= 0)` constraint.

### FR-11: Withdrawal Management
- Withdraw simulated funds, check limits & balance, generate records/receipts, handle failures.
- **Identified Gaps / Rules to Confirm:**
  - Define two-phase simulated payout (debit wallet → call mock bank payout → confirm or auto-compensate/reverse on payout failure).
  - Mask any simulated destination account/IFSC/UPI string.

### FR-12: Refunds and Reversals
- Full & partial merchant refunds linked to original tx, prevent duplicates & over-refunds, compensating ledger entries.
- **Critical Concurrency Guard:** Lock the **original payment transaction row** (plus both wallets in canonical order) before verifying `SUM(completed_refunds) + requested_amount <= original_amount`.
- **Edge Case:** If merchant wallet has insufficient balance, reject refund with `INSUFFICIENT_FUNDS` (never allow negative merchant balance).

### FR-13: Notification Management
- Deposit, transfer, payment, refund, wallet-status in-app notifications; Kafka + Transactional Outbox in Phase 4.
- **Mandatory Guarantee:** Notification failures must **never** fail or roll back a committed financial transaction. Consumers must be idempotent (deduplicate by `event_id`).

### FR-14: Fraud Detection
- Rule-based configurable limits (max single tx, daily limits, frequency/velocity, suspicious flags, frozen wallet checks, admin review).
- **Identified Gaps / Rules to Confirm:**
  - Clarify whether flagged transactions are **hard-blocked**, **held for review** (`PENDING_REVIEW`), or **allowed with alert**. (Recommended: hard-block limit violations; flag & hold high-velocity/unusual patterns for admin review.)
  - Use **rolling 24-hour window** for daily limits to avoid midnight burst bypasses (e.g., 23:59 + 00:01).

### FR-15: Transaction Reconciliation
- Compare `wallets.balance` vs ledger-derived balance, detect discrepancies, generate reports, notify admins, scheduled execution, never silently alter history.
- **Additional Invariants to Check:**
  - Global ledger balance: `SUM(all DEBIT) == SUM(all CREDIT)`.
  - Per-transaction ledger balance: every `SUCCESS`/`REVERSED` tx has balanced entries.
  - Zero negative balances across all wallets.
  - No orphaned ledger entries or duplicate idempotency executions.

### FR-16: Administration
- Manage users, monitor transactions, freeze/unfreeze wallets, review suspicious transactions, view reports, audit logs, success/failure metrics.
- **Mandatory Restriction:** Zero endpoints to arbitrarily edit wallet balances or delete financial records. All admin actions emit immutable audit log records (actor, reason, before/after state, timestamp, request ID).

---

## 6. Financial Engineering Invariants (Mandatory)

1. Zero `float` / `double` usage anywhere for money — `BigDecimal` in Java, `NUMERIC(19, 2)` (pending ADR-004 confirmation) in PostgreSQL.
2. Strict input scale validation (`scale <= 2`); reject excess precision instead of silently rounding. `RoundingMode.HALF_EVEN` only for derived calculations (e.g., future fees/percentages).
3. All multi-row financial updates execute inside a single ACID database transaction.
4. `wallets.balance >= 0` enforced at both service layer AND PostgreSQL `CHECK` constraint.
5. PostgreSQL is the sole authoritative source of financial truth; Redis is strictly non-authoritative.
6. Financial correctness never depends solely on Java `synchronized`/JVM locks (must hold across multiple instances).
7. All mutating financial endpoints require idempotency keys.
8. `ledger_entries` is strictly append-only (no `UPDATE`/`DELETE`).
9. Corrections use compensating transactions, never in-place edits.
10. Notification/event failures never roll back committed financial operations.
11. Ownership/RBAC authorization verified on every wallet and transaction query/mutation.
12. No passwords, JWTs, refresh tokens, or sensitive credentials ever written to logs.
13. Use database constraints (`CHECK`, `UNIQUE`, `FOREIGN KEY`, `NOT NULL`) as final defense in depth.
14. Never claim performance numbers or production readiness without reproducible test evidence.

---

## 7. Non-Functional Requirements (Measurable Targets)

> **Important:** These are *engineering targets* to be verified in Phase 6 via automated tests and load testing (k6/JMeter) — not claimed results.

### Consistency Model (Strong vs. Eventual)

| Domain | Consistency Model | Rationale |
|---|---|---|
| Wallet balance updates, deposits, P2P, payments, withdrawals, refunds | **Strong Consistency (ACID, Serializable-equivalent via row locking)** | Zero tolerance for double-spending, lost updates, or unbalanced ledgers. |
| Double-entry ledger writes | **Strong Consistency (same DB transaction as wallet update)** | Balance and ledger must never diverge on commit. |
| Idempotency key registration | **Strong Consistency (DB `UNIQUE` constraint)** | Concurrent retries must never execute twice. |
| Notifications (Kafka / in-app) | **Eventual Consistency (at-least-once via Transactional Outbox)** | Decouples financial commit path; target lag < 5s p95. |
| Reconciliation reports & analytics dashboards | **Eventual Consistency (scheduled/async read models)** | Read-heavy aggregation should not contend with hot financial writes. |

### Measurable Targets

| Category | Metric | Target | Verification Method |
|---|---|---|---|
| **Performance** | Balance read API latency (local Docker env) | p95 < 100 ms, p99 < 250 ms | k6 / JMeter load test |
| **Performance** | P2P transfer / deposit write latency (no contention) | p95 < 250 ms, p99 < 500 ms | k6 / JMeter load test |
| **Throughput** | Sustained P2P transfers (single-node Postgres, Docker) | >= 50 TPS with 0 consistency violations | k6 concurrent transfer scenario |
| **Concurrency Correctness** | Race / double-spend test (e.g., 50 concurrent debits on funded wallet) | 0 negative balances, 0 lost updates, exact expected success count | Testcontainers + `CountDownLatch` / `ExecutorService` |
| **Data Integrity** | Ledger balance invariant after any test suite run | `SUM(DEBIT) == SUM(CREDIT)` (delta = `0.00`), 0 mismatches | Reconciliation invariant test |
| **Availability (Design Goal)** | Readiness/liveness endpoints, graceful shutdown | Zero dropped in-flight tx during graceful stop; HTTP 503 when DB down | Actuator health check + manual kill test |
| **Security** | Auth, OWASP basics, secret hygiene | BCrypt cost >= 10; JWT access TTL <= 15 min; refresh TTL 7 days (hashed in DB); 0 critical/high dependency CVEs; 0 leaked secrets in logs | Spring Security tests + secret/log scan |
| **Reliability & Fault Tolerance** | Outbox relay / Kafka consumer outage | Financial tx still succeeds 100%; queued events delivered once broker recovers; 0 duplicate notifications | Integration test stopping Kafka/failing consumer |
| **Recoverability** | DB migration & schema reproducibility | Fresh PostgreSQL container boots to working schema via Flyway in < 15s | Testcontainers clean start |
| **Observability** | Traceability & metrics | 100% of API requests carry `X-Request-Id` in response & logs; Actuator + Prometheus metrics scraped | Automated filter test + Grafana check |
| **Maintainability** | Code structure & API docs | Zero JPA entities exposed in controllers; 100% endpoints documented in OpenAPI | ArchUnit (optional) + Swagger check |
| **Testability** | Automated test coverage | >= 80% line coverage on financial service & ledger domain logic; deterministic `Clock` injection | JaCoCo report |

---

## 8. Resolved Baseline Decisions

All Phase 0 baseline ambiguities were approved on **2026-12-25** and recorded in [ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md):

| # | Decision Area | Approved Decision | Reference |
|---|---|---|---|
| 1 | Monetary Scale | `NUMERIC(19, 2)` + `BigDecimal` (scale 2); reject input with > 2 decimal digits | `ADR-004` |
| 2 | Frozen Wallet Policy | Blocks outgoing debits, deposits, and incoming P2P; allows incoming refunds | `ADR-008` |
| 3 | Fraud Flag Action | Hard-block limit breaches; hold suspicious velocity/patterns as `PENDING_REVIEW` | `ADR-008` |
| 4 | Role & Merchant Model | One primary role per account (`CUSTOMER`, `MERCHANT`, `ADMIN`); merchants require `PENDING_APPROVAL → ACTIVE` | `ADR-008` |
| 5 | Refresh Token Transport | `HttpOnly; SameSite=Strict` cookie (`Secure` in prod), SHA-256 hashed in PostgreSQL | `ADR-006` |
| 6 | Admin Bootstrap | Environment-variable driven startup seed (never hardcoded, never self-registered) | `ADR-008` |
| 7 | Double-Entry Convention | Platform liability model (`CREDIT` increases user wallet, `DEBIT` decreases it) | `ADR-003` |
| 8 | Identifiers | Internal `UUID` PKs + distinct public codes (`LDX-W-...`, `LDX-TX-...`) | `ADR-010` |
| 9 | Mock Gateway Failure Mode | Configurable test-mode header/rule strictly restricted to non-prod profiles *(finalized in API Spec)* | `FR-03` |

---

## 9. Revision History

| Version | Date | Author | Notes |
|---|---|---|---|
| 0.1 | 2026-12-25 | Team / Mentor | Initial SRS draft from project brief & requirements review. |
| 0.2 | 2026-12-25 | Team / Mentor | Resolved baseline decisions & approved SRS for HLD design. |
