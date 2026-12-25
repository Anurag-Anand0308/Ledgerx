# Architecture Decision Records (ADRs) — LedgerX

> Every significant architectural or engineering trade-off is recorded here before implementation.  
> Status values: `PROPOSED` | `OPEN` | `ACCEPTED` | `SUPERSEDED`

---

## ADR-001: Modular Monolith First (Over Microservices)

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** LedgerX requires strict ACID transactions across wallets, transactions, and ledger entries, while being built incrementally by a student learning Spring Boot.
- **Options Considered:**
  1. **Microservices from Day 1:** Independent services for Wallet, Ledger, Payment, Auth. *Con:* Distributed transactions (2PC/Sagas) needed immediately for basic transfers, high operational overhead, slower learning curve.
  2. **Modular Monolith (Chosen):** Single deployable Spring Boot application with strict domain-oriented packages (`auth`, `user`, `wallet`, `transaction`, `ledger`, `payment`, `refund`, `notification`, `fraud`, `reconciliation`, `admin`, `audit`).
- **Trade-offs:** Scales vertically first; requires discipline to keep module boundaries clean (services call public service interfaces/APIs, never another module's repository directly). Makes future extraction into microservices possible if ever needed.
- **Consequences:** Local PostgreSQL ACID transactions give us strong consistency simply and reliably.

---

## ADR-002: PostgreSQL as Sole Authoritative Source of Financial Truth

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** Redis and Kafka will be introduced in Phase 4 for caching, rate limiting, and async notifications.
- **Decision:** All balances, transactions, ledger entries, idempotency keys, and refresh tokens live authoritatively in PostgreSQL. Redis **must never** be the source of truth for wallet balances.
- **Trade-offs:** Slightly higher read latency than serving balances from Redis, mitigated by primary-key indexing and optional non-authoritative caching for static metadata (e.g., merchant profiles).
- **Consequences:** Eliminates cache-invalidation-induced double-spending and ensures crash recovery via PostgreSQL WAL/ACID.

---

## ADR-003: Double-Entry Accounting Sign Convention (Liability Model)

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** Accounting debit/credit conventions often confuse wallet developers if not explicitly documented.
- **Decision:** Model from **LedgerX's (the platform's) perspective**:
  - User and merchant wallets are **Liability** accounts (money owed to the user): `CREDIT` increases balance, `DEBIT` decreases balance.
  - Platform external clearing accounts (`SYS_DEPOSIT_CLEARING`, `SYS_WITHDRAWAL_CLEARING`) represent external simulated funding/payout legs so every transaction sums to zero (`SUM(DEBIT) == SUM(CREDIT)`).
- **Alternative:** Wallet-holder perspective (`DEBIT` = inflow, `CREDIT` = outflow). Less standard in core banking/fintech ledgers.
- **Consequences:** Every posting method explicitly checks `debitTotal.compareTo(creditTotal) == 0` before commit, and `ledger_entries` is strictly append-only.

---

## ADR-004: Monetary Representation & Precision

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** `float` and `double` cause binary floating-point rounding errors (e.g., `0.1 + 0.2 != 0.3`). INR uses 2 fractional digits (paisa).
- **Decision:** Use **`NUMERIC(19, 2)`** in PostgreSQL and **`java.math.BigDecimal`** (scale 2) in Java.
  - Input amounts with `scale > 2` (after stripping trailing zeros if needed, e.g., `100.500` → validate carefully or reject > 2 decimal digits) are **rejected** with `400 Bad Request` — never silently rounded.
  - `RoundingMode.HALF_EVEN` applies solely to derived calculations (e.g., future percentage fees).
- **Alternatives Considered:** `NUMERIC(19, 4)` (adds display/comparison friction not needed for INR MVP) and `BIGINT` minor units (fast, requires conversion at every API/DB boundary).
- **Consequences:** Exact representation of INR up to `99,999,999,999,999,999.99`, clean SQL readability, zero binary float bugs.

---

## ADR-005: Concurrency Strategy — Pessimistic Locking with Canonical Ordering

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** Simultaneous transfers, withdrawals, and refunds risk double-spending, lost updates, and A→B / B→A deadlocks.
- **Decision:** Use pessimistic row-level locking (`SELECT ... FOR UPDATE`) on wallet rows in **canonical ID order** (sort IDs ascending before locking) as the primary write path, backed by `CHECK (balance >= 0)` and bounded retry on deadlock (`40P01`) / lock timeout.
- **Alternative:** Optimistic locking (`@Version`). Great under low contention, causes retry storms on hot merchant/system wallets.
- **Consequences:** We will also implement an isolated comparison test between optimistic and pessimistic locking in Phase 3 to demonstrate trade-offs empirically.

---

## ADR-006: Authentication — Short-Lived JWT + Hashed DB Refresh Tokens (`HttpOnly` Cookie)

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** Stateless JWTs alone cannot be revoked immediately upon logout or password reset, and storing refresh tokens in `localStorage` exposes them to XSS theft in the React SPA.
- **Decision:**
  - Short-lived JWT access token (`<= 15 min`), signed with strong env-injected secret (or asymmetric keypair in Phase 6). Held in memory on the React client and sent via `Authorization: Bearer <token>`.
  - Refresh token (opaque random string, TTL 7 days), stored **hashed (SHA-256)** in PostgreSQL with rotation and reuse detection (family revocation).
  - Delivered via **`HttpOnly; SameSite=Strict` cookie** (`Secure` enabled in HTTPS/prod profile; scoped to `/api/v1/auth`).
  - CSRF protection: `SameSite=Strict` + explicit `Origin`/`Referer` verification on the refresh/logout endpoints (standard CSRF disabled only for stateless bearer-authenticated endpoints).
- **Trade-offs:** Slightly more setup for Postman/CLI cookie handling compared to JSON body, significantly stronger browser XSS security for Phase 5 React frontend.
- **Consequences:** Revocation works immediately in Phase 1 without requiring Redis.

---

## ADR-007: Refunds Modeled as Separate Linked Transactions

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** Partial refunds (`₹300` of a `₹1,000` payment, followed by another `₹200`) must not mutate historical transaction amounts or lose auditability.
- **Decision:** Full reversals may mark the original transaction `REVERSED` via compensating ledger entries. All merchant refunds (partial or full) create a **new transaction record** (`type = REFUND`, `parent_transaction_id = original_tx_id`) and lock the original payment row to enforce `SUM(refunds) <= original_amount`.
- **Consequences:** Clean audit trail, supports multiple partial refunds safely under concurrency.

---

## ADR-008: Frozen Wallet Policy, Role Model & Merchant Onboarding

- **Status:** `ACCEPTED` (2026-12-25)
- **Decision:**
  1. **`FROZEN` wallet policy:** Blocks all outgoing debits, new deposits, and incoming P2P transfers; **still allows incoming refunds** (so disputed merchant payments can return funds safely).
  2. **Role model:** One primary role per user account for MVP (`CUSTOMER`, `MERCHANT`, or `ADMIN`). `ADMIN` is bootstrapped via environment config (never self-registered).
  3. **Merchant onboarding:** Merchants start in `PENDING_APPROVAL` and require `ADMIN` approval to transition to `ACTIVE` before creating payment requests or accepting payments.
  4. **Fraud flag action (`FR-14`):** Hard limit violations (min/max/daily limits) are **hard-blocked** (`FAILED`). Suspicious velocity/pattern anomalies are **held as `PENDING_REVIEW`** for admin approval/rejection rather than silently allowed.
- **Consequences:** Clear security posture and realistic fintech review workflow with minimal RBAC complexity.

---

## ADR-009: Reliable Async Notifications — Transactional Outbox + Kafka

- **Status:** `ACCEPTED` (2026-12-25 — *Introduced in Phase 4*)
- **Context:** Writing to PostgreSQL and publishing directly to Kafka creates a dual-write problem (one can succeed while the other fails).
- **Decision:** Insert domain event into `outbox_events` inside the **same database transaction** as the financial write. A background relay publishes pending rows to Kafka with at-least-once semantics; notification consumers deduplicate via `event_id`.
- **Consequences:** Broker outages never fail committed financial transactions and never lose events.

---

## ADR-010: REST API Conventions & Error Handling

- **Status:** `ACCEPTED` (2026-12-25)
- **Decision:**
  - Versioned base path: `/api/v1/...`.
  - Standardized error responses using RFC 7807 `ProblemDetail` (native in Spring Boot 3+), including `X-Request-Id` correlation header, field validation errors, and machine-readable error codes (e.g., `INSUFFICIENT_FUNDS`, `IDEMPOTENCY_KEY_MISMATCH`, `WALLET_FROZEN`).
  - Never expose stack traces or JPA entities.
  - Public human-readable codes (`LDX-W-...`, `LDX-TX-...`) kept distinct from internal `UUID` primary keys.

---

## ADR-011: Java 25 LTS & Spring Boot 4.2.1 Baseline

- **Status:** `ACCEPTED` (2026-12-25)
- **Context:** The development machine has **JDK 25 (`25.0.5.1`)** installed (no JDK 21). Spring Boot 3.x is past OSS EOL and has bytecode/tooling friction with Java 25.
- **Decision:** Standardize on **Java 25 (LTS)** and **Spring Boot `4.2.1`** (Spring Framework 7, Jakarta EE 11, Jackson 3), with `springdoc-openapi 3.x` when OpenAPI UI is added in Phase 1.
- **Trade-offs:** Active OSS patches and native Java 25 support without installing an older JDK. Older Spring Boot 3.x tutorials may show legacy starter names (e.g., `spring-boot-starter-web` → `spring-boot-starter-webmvc` in modularized Boot 4).
- **Consequences:** All backend Maven dependencies and test libraries inherit Spring Boot 4.2.1 managed versions.
