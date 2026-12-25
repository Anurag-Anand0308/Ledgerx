# Testing Strategy — LedgerX

> **Document Version:** 0.2  
> **Status:** Approved  
> **Last Updated:** 2026-12-25  
> **Stack:** JUnit 5, Mockito, Spring MockMvc, Testcontainers (PostgreSQL, Kafka/Redis in Phase 4), k6 / JMeter  
> **Rule:** *Never claim test coverage, concurrency safety, or performance benchmarks without reproducible test evidence recorded here.*

---

## 1. Testing Pyramid

```mermaid
flowchart TB
    Load["Load & Contention Tests (k6 / JMeter)\nLatency p95/p99, TPS under real DB contention"]
    Sec["Security & Fault-Tolerance Tests\nRBAC, IDOR, JWT/cookie rotation, Outbox recovery"]
    Conc["Concurrency & Invariant Tests\nExecutorService + CountDownLatch + Testcontainers PG"]
    Integ["Integration Tests\n@SpringBootTest + Testcontainers PostgreSQL + Flyway"]
    Unit["Unit Tests (Fast, No DB)\nJUnit 5 + Mockito + Fixed Clock"]

    Unit --> Integ --> Conc --> Sec --> Load
```

| Layer | Phase | Tools | Target Speed / Focus |
|---|---|---|---|
| **Unit** | 1+ | JUnit 5, Mockito, AssertJ, fixed `Clock` | ms-scale; business logic, state machine, `BigDecimal` math, fraud evaluators, ledger balance check |
| **Integration** | 1+ | Testcontainers PostgreSQL, Flyway, MockMvc | Real SQL constraints, triggers, JSON serialization, `ProblemDetail` errors |
| **Concurrency** | 3+ | `ExecutorService`, `CountDownLatch`, Testcontainers PG | Double-spend, deadlocks, duplicate idempotency keys, concurrent partial refunds |
| **Security** | 1+ | Spring Security Test, MockMvc | RBAC, IDOR ownership checks, token expiry, refresh reuse detection, CSV injection |
| **Fault Tolerance** | 2–4 | Mock gateway faults, stopped Kafka container | Failed tx retention, Outbox drain on broker recovery, consumer idempotency |
| **Load / Benchmark** | 6 | k6 or Apache JMeter | Actual measured TPS & p50/p95/p99 latency *(recorded only after running!)* |

---

## 2. Mandatory Financial Invariant Assertions

Every integration and concurrency test suite calls a shared `FinancialInvariantVerifier` asserting:

1. **Zero negative balances:** `SELECT COUNT(*) FROM wallets WHERE balance < 0` == `0`.
2. **Global double-entry balance:** `SUM(DEBIT) == SUM(CREDIT)` across all `ledger_entries` (delta = `0.00`).
3. **Per-transaction balance:** For every `SUCCESS` / `REVERSED` transaction, its `ledger_entries` debits equal credits.
4. **Wallet vs. ledger match:** Reconciliation discrepancy query returns **0 rows**.
5. **Refund consistency:** Every transaction satisfies `0 <= refunded_amount <= amount` AND `refunded_amount == SUM(child REFUND transactions)`.
6. **Immutability:** Executing `UPDATE` or `DELETE` on `ledger_entries` (and `audit_logs`) raises a PostgreSQL trigger exception.
7. **Zero duplicate executions:** Concurrent retries with identical `Idempotency-Key` yield exactly **1** transaction row and **1** set of ledger entries.

---

## 3. Unit Testing Plan (`src/test/java/com/ledgerx/unit`)

- **Money & Validation:** reject `0.00`, `-10.00`, `10.123` (`scale > 2`), null; accept `0.01`, `100`, `100.50`.
- **Transaction State Machine:** verify every legal and illegal transition in [LLD.md §2](LLD.md#2-transaction-lifecycle-state-machine).
- **Ledger Posting Validator:** reject `< 2` lines, negative/zero amount, currency mismatch, unbalanced debits vs credits (`LedgerImbalanceException`).
- **Fraud Rule Evaluators:** min/max single tx, rolling 24h boundary test using deterministic `Clock` (e.g., `23:59` + `00:01` caught inside rolling 24h window!).
- **JWT & Refresh Token Hashing:** verify SHA-256 hashing, expiry checks, and reuse family revocation.
- **CSV Export Sanitizer:** verify cells starting with `=`, `+`, `-`, `@` are neutralized against spreadsheet formula injection.

*Coverage goal:* >= 80% line coverage on financial services & ledger domain logic (verified via JaCoCo).

---

## 4. Integration Testing Plan (`src/test/java/com/ledgerx/integration`)

- **Clean Flyway Migration Test:** fresh PostgreSQL Testcontainer applies `V1`–`V4` cleanly in `< 15s`.
- **Why Testcontainers over H2?** H2 diverges from PostgreSQL on `SELECT ... FOR UPDATE`, `SKIP LOCKED`, `CHECK` trigger syntax, `JSONB`, partial unique indexes, and deadlock SQLState `40P01`. Financial consistency **must** be tested against real PostgreSQL!
- **Failed Transaction Retention:** trigger simulated gateway decline & insufficient funds; verify HTTP error returned, balance unchanged, zero ledger entries, **and** `FAILED` transaction row persisted.
- **Ledger Immutability Trigger:** raw SQL `UPDATE ledger_entries` / `DELETE FROM ledger_entries` fails with expected exception.
- **Constraint Enforcement:** direct SQL attempting `balance = -1.00`, self-transfer, or `refunded_amount > amount` is rejected by PostgreSQL.

---

## 5. Concurrency & Deadlock Test Matrix (`src/test/java/com/ledgerx/concurrency`)

All scenarios fire threads simultaneously using `CountDownLatch` start-gate so threads collide on the exact same millisecond:

| Scenario | Setup | Expected Outcome |
|---|---|---|
| **Double-Spend Race** | Wallet has `₹1,000.00`; 50 threads each withdraw/transfer `₹100.00` | Exactly **10 succeed**, **40 fail (`INSUFFICIENT_FUNDS`)**, final balance = **`₹0.00`**, 0 invariants violated |
| **Opposite-Direction Deadlock Test** | 25 threads transfer `A → B` (`₹10`) & 25 threads transfer `B → A` (`₹10`) simultaneously | **0 unhandled deadlocks**, all 50 settle cleanly (or bounded retry), sum `A + B` unchanged |
| **Simultaneous Idempotency Race** | 20 threads send exact same `POST /transfers` with same `Idempotency-Key` | Exactly **1 transaction & 1 debit**, remaining 19 receive cached replay or `409 IN_PROGRESS` |
| **Idempotency Payload Mismatch** | Reuse existing key with changed `amount` | Rejected with `422 IDEMPOTENCY_KEY_MISMATCH` |
| **Concurrent Partial Refunds** | Original payment = `₹1,000.00`; 5 threads each refund `₹400.00` | Exactly **2 succeed** (`₹800.00` total refunded), **3 fail (`REFUND_LIMIT_EXCEEDED`)**, merchant balance exact |
| **Merchant Insufficient Balance Refund** | Merchant withdrew payment proceeds; refund requested | Rejected with `422 INSUFFICIENT_FUNDS`; merchant balance never negative |

### Optimistic vs. Pessimistic Locking Comparison Test (Phase 3)
Run the same hot-wallet contention harness (`50` concurrent ₹10 transfers into/out of one wallet) against:
1. **Pessimistic (`SELECT ... FOR UPDATE` ordered by ID)** — primary production path.
2. **Optimistic (`@Version` + retry)** — isolated test harness.

Compare & record: total elapsed time, retry count, throughput, and failure/exhaustion rate.

---

## 6. Security & Fault-Tolerance Test Matrix

| Category | Test Case | Expected Result |
|---|---|---|
| **RBAC** | `CUSTOMER` calls `/admin/wallets/{code}/freeze` | `403 Forbidden` |
| **IDOR** | User A calls `GET /wallets/{userBCode}` or `GET /transactions/{userBTxRef}` | `403 Forbidden` |
| **JWT & Cookie** | Expired/tampered JWT; refresh token reuse after rotation | `401 Unauthorized`; reused token revokes entire session family |
| **Admin Bootstrap** | Attempt `POST /auth/register` with `accountType: "ADMIN"` | `400 Bad Request` |
| **Privacy** | `GET /users/lookup` by email/mobile | Returns masked name + wallet code only (no raw email/mobile) |
| **Log Hygiene** | Inspect captured logs during register/login/refresh | Zero passwords, JWTs, or refresh cookies printed |
| **Outbox Resilience (Phase 4)** | Complete transfers while Kafka container is paused/stopped | Transfers commit `201`; `outbox_events` stays `PENDING`; once Kafka restarts, events drain with **0 duplicate notifications** |
| **DB Outage** | Stop DB container & hit `/actuator/health/readiness` | Returns `503 Service Unavailable` |

---

## 7. Load Testing Plan (Phase 6 — k6 / JMeter)

- **Script:** [load-tests/p2p-transfer.js](../load-tests/p2p-transfer.js) *(ready to run; requires local k6 install — zero fabricated numbers recorded)*
- **Smoke Test:** 5 VUs, 30s — verify zero 5xx errors (`MODE=smoke`).
- **Steady P2P Load:** 20 VUs, 1m (`MODE=steady`) — measure p50/p95/p99 latency & TPS against NFR targets in [SRS.md §7](SRS.md#7-non-functional-requirements-measurable-targets).
- **Hot-Wallet Contention:** 20 VUs paying 1 merchant wallet — observe lock wait time & HikariCP pool usage in Grafana (`http://127.0.0.1:3000`).
- **Post-Test Gate:** Run reconciliation invariant check (`POST /api/v1/admin/reconciliation/run`) — **0 discrepancies required**.

### Measured Results Log *(Populated Only After Real Runs)*

| Date | Scenario | Tool | Environment | Outcome / Retries | Elapsed | Invariant Result |
|---|---|---|---|---|---|---|
| 2026-12-25 | Hot-wallet contention — **Pessimistic (`FOR UPDATE`)** (30 threads, ₹10 credits) | `ConcurrencyStressIntegrationTest` | Testcontainers PG `16-alpine`, Docker Desktop, Java `25.0.5.1`, Hikari pool `10` | **30/30 succeeded**, 0 retries | `237 ms` | Exact balance `₹300.00` (0 lost updates) |
| 2026-12-25 | Hot-wallet contention — **Optimistic (`@Version`, max 5 retries)** (30 threads, ₹10 credits) | `ConcurrencyStressIntegrationTest` | Testcontainers PG `16-alpine`, Docker Desktop, Java `25.0.5.1`, Hikari pool `10` | **14/30 succeeded**, **101 retries**, **16 exhausted** | `236 ms` | Exact balance `₹140.00` (0 lost updates) |
| 2026-12-25 | Double-spend race (50 threads × ₹100 on ₹1,000 wallet) | `ConcurrencyStressIntegrationTest` | Testcontainers PG `16-alpine` | **10 succeeded**, **40 `INSUFFICIENT_FUNDS`** | — | Balance `₹0.00`, all 5 invariants PASSED |
| 2026-12-25 | Opposite-direction deadlock (25 `A→B` + 25 `B→A` simultaneous) | `ConcurrencyStressIntegrationTest` | Testcontainers PG `16-alpine` | **50/50 succeeded**, 0 unhandled deadlocks | — | `A=₹5,000.00`, `B=₹5,000.00`, all 5 invariants PASSED |
