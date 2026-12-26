# Project Progress — LedgerX

> This file serves as persistent project memory across sessions. Keep it updated at the end of every major milestone.

---

## Current Status

- **Current Phase:** **Phase 6 Complete (All Roadmap Phases 0–6 Finished!)**
- **Current Step:** Added Prometheus metrics + Grafana dashboard, multi-stage Dockerfiles + Nginx reverse proxy, `docker-compose.full.yml`, GitHub Actions CI, k6 load test script, AWS EC2 deployment guide, and polished portfolio `README.md`
- **Application Code Written:** Full `ledgerx-backend/` (`V1`–`V5`, 13 modules + Micrometer Prometheus), full `ledgerx-frontend/` (React + Vite + Tailwind + Nginx), `scripts/seed-dev-accounts.ps1`, `monitoring/`, `.github/workflows/ci.yml`, `load-tests/p2p-transfer.js`, `docker-compose.full.yml`
- **Last Updated:** 2026-12-25

---

## Workspace Inspection Findings

- **Directory:** `d:\pojects\23 dec`
- **Existing Files:** Empty workspace (no code, git repo, Maven/Gradle config, Docker files, or docs existed prior to Phase 0 docs).
- **Environment Check:**
  - `java`: Found at `C:\Program Files\Java\jdk-25.0.5.1` (**JDK 25**, no JDK 21 installed)
  - `git`: Found at `C:\Program Files\Git\cmd\git.exe` *(not on sandbox shell PATH)*
  - `docker`: Found at `C:\Program Files\Docker\Docker\resources\bin\docker.exe` *(Docker Desktop installed — will run PostgreSQL 16 & Testcontainers)*
  - `node` / `npm`: Found on PATH
  - `mvn`: Not on PATH — we will include **Maven Wrapper (`mvnw.cmd`)** in `ledgerx-backend/`

---

## Completed Tasks

- [x] Inspected project workspace (`d:\pojects\23 dec`)
- [x] Reviewed FR-01 through FR-16 and identified gaps, ambiguities, and risks
- [x] Separated MVP scope (Phases 1–3) from Advanced features (Phase 4+)
- [x] Drafted Software Requirements Specification ([SRS.md](SRS.md)) with measurable NFRs and consistency model
- [x] Drafted incremental roadmap ([ROADMAP.md](ROADMAP.md))
- [x] Drafted initial proposed ADRs ([ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md))
- [x] Created placeholder templates for `HLD.md`, `LLD.md`, `DATABASE_DESIGN.md`, `API_SPECIFICATION.md`, and `TESTING.md`
- [x] Created root `README.md`
- [x] Resolved and accepted `ADR-001` through `ADR-010` ([ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md))
- [x] Updated SRS to v0.2 Approved ([SRS.md](SRS.md))
- [x] Approved High-Level Design ([HLD.md](HLD.md))
- [x] Approved Database Design ([DATABASE_DESIGN.md](DATABASE_DESIGN.md))
- [x] Approved Low-Level Design ([LLD.md](LLD.md))
- [x] Approved REST API Specification ([API_SPECIFICATION.md](API_SPECIFICATION.md))
- [x] Approved Testing Strategy ([TESTING.md](TESTING.md)) — **Phase 0 Complete!**
- [x] Recorded `ADR-011` (Java 25 LTS + Spring Boot `4.2.1`) in [ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md)
- [x] **Phase 1, Task 1:** Scaffolded `ledgerx-backend/` (Spring Boot `4.2.1`, Maven Wrapper `mvnw.cmd`, `docker-compose.yml` with `postgres:16-alpine`, `.gitignore`, `.env.example`, `application*.yml`, `V1__init_auth_and_wallet.sql`)
- [x] Verified `ledgerx-postgres` container is **healthy** and `.\mvnw.cmd test` passed (`Tests run: 2, Failures: 0, Errors: 0` — Flyway `V1` migration + `ck_wallets_balance_non_negative` constraint verified on PostgreSQL `16.16`)
- [x] **Phase 1, Task 2:** Implemented `com.ledgerx.common.*` (`ClockConfig`, `ErrorCode`, `LedgerXException`, `GlobalExceptionHandler` RFC 7807 `ProblemDetail`, `RequestIdFilter` with MDC cleanup, `@ValidMoney` / `MoneyValidator` / `MoneyUtils`, `PageResponse<T>`) + fixed Testcontainers `2.0.5` import deprecation
- [x] Verified full test suite (`.\mvnw.cmd -o test`): **`Tests run: 23, Failures: 0, Errors: 0, Skipped: 0`** in `13.382s`
- [x] **Phase 1, Task 3:** Implemented `com.ledgerx.user.*` (`User`, `UserRole`, `UserStatus`, `UserRepository`, `UserProfileDto`, `RecipientLookupDto`, `UserMapper`, `PiiMasker`, `UserService`) and `com.ledgerx.wallet.*` (`Wallet`, `WalletStatus`, `WalletRepository`, `WalletDto`, `WalletMapper`, `WalletCodeGenerator`, `WalletService`) with zero HTTP endpoints exposed prematurely
- [x] Verified full test suite (`.\mvnw.cmd -o test`): **`Tests run: 27, Failures: 0, Errors: 0, Skipped: 0`** in `17.288s` (Hibernate `ddl-auto: validate` passed cleanly against `V1` on PostgreSQL `16.16`)
- [x] **Phase 1, Task 4 (Phase 1 Complete!):**
  - Added `spring-boot-starter-security`, `jjwt 0.13.0`, `springdoc-openapi-starter-webmvc-ui 3.3.0`, `webmvc-test`, `security-test`
  - Implemented `SecurityConfig`, `JwtService`, `JwtAuthenticationFilter`, `SecurityProblemWriter`, `OpenApiConfig`
  - Implemented `com.ledgerx.auth.*` (SHA-256 hashed `RefreshToken` rotation + `REQUIRES_NEW` reuse family revocation, `PasswordResetToken` single-use reset, `AuthSecurityStateService` brute-force lockout, `AdminBootstrapRunner`, `AuthController` with `HttpOnly; SameSite=Strict` cookie & `Origin` check)
  - Exposed protected `UserController` (`/users/me`), `WalletController` (`/wallets/me`, `/wallets/{walletCode}`), and `RecipientLookupController` (`/users/lookup` — placed in `wallet` module to preserve acyclic DAG `wallet -> user`)
  - Fixed root cause of `@PreAuthorize` returning `500` by adding explicit `AccessDeniedException` and `AuthenticationException` handlers in `GlobalExceptionHandler`
  - Verified full test suite (`.\mvnw.cmd -o test`): **`Tests run: 31, Failures: 0, Errors: 0, Skipped: 0`** in `23.624s`

- [x] **Phase 2, Task 1:** Added `V2__core_ledger_and_transactions.sql` (clearing account seeds `SYS_DEPOSIT_CLEARING` / `SYS_WITHDRAWAL_CLEARING`, `transactions` constraints & indexes, `ledger_entries`, and `trg_ledger_entries_immutable`), implemented `com.ledgerx.ledger.*` (`@Immutable` `LedgerEntry`, `LedgerAccountService`, `LedgerPostingService` with `Propagation.MANDATORY` & balance check), wired automatic `ledger_accounts` creation into `WalletService` (strictly keeping `wallet -> ledger`), and verified `.\mvnw.cmd -o test`: **`Tests run: 36, Failures: 0, Errors: 0, Skipped: 0`** in `28.084s`

- [x] **Phase 2, Task 2:** Implemented `Transaction`, `TransactionType`, `TransactionStatus` (explicit `ALLOWED_TRANSITIONS` state machine + `recordRefund` cap guard), `TransactionRepository`, `TransactionReferenceGenerator` (`LDX-TX-YYYYMMDD-XXXXXXXX`), and `TransactionRecordService` (`REQUIRES_NEW` `createInitiated` / `markFailed` / `markPendingReview`); verified `.\mvnw.cmd -o test`: **`Tests run: 42, Failures: 0, Errors: 0, Skipped: 0`** in `31.528s`

- [x] **Phase 2, Task 3:** Implemented locked wallet mutation primitives (`Wallet.debit/credit/requireActive/requireCanReceiveRefund`, `WalletRepository.findAllByIdInOrderByIdAscForUpdate`, `WalletMutationService` with `SET LOCAL lock_timeout = '3s'`), `SimulatedPaymentGateway` / `MockBankPaymentGateway`, `DepositService` (gateway outside DB lock + TOCTOU re-check), `WithdrawalService` (debit-first hold + auto-compensating `REVERSAL` on failed payout), `DepositWithdrawalController` (`X-Mock-Gateway-Outcome` ignored in `prod`), and unit + E2E Testcontainers tests; verified `.\mvnw.cmd -o test`: **`Tests run: 45, Failures: 0, Errors: 0, Skipped: 0`** in `35.395s`

- [x] **Phase 2, Task 4 (Phase 2 Complete!):** Implemented `TransferService` (canonical wallet lock ordering, self-transfer block, frozen-wallet block, atomic debit/credit + balanced double-entry posting, `FAILED` tx retention), `TransferController` (`/api/v1/transfers`), `TransactionQueryService` (`JpaSpecificationExecutor` dynamic filters, page size cap, allow-listed sort fields, batch wallet-code resolution to avoid N+1, IDOR checks, `ADMIN` ledger view), `TransactionController` (`/api/v1/transactions/*`), and `TransferAndHistoryIntegrationTest`; verified `.\mvnw.cmd -o test`: **`Tests run: 46, Failures: 0, Errors: 0, Skipped: 0`** in `39.132s`

- [x] **Phase 3, Task 1:** Added `V3__reliability_idempotency_reconciliation.sql` (`idempotency_keys`, seeded `fraud_rules`, `reconciliation_runs`, `reconciliation_discrepancies`), implemented `CanonicalRequestHasher` (SHA-256 length-prefixed sorted fields) and `IdempotencyService` (atomic `INSERT ... ON CONFLICT DO NOTHING`, cached `2xx` + deterministic `4xx` replay, `422` payload mismatch, `409` in-progress + `Retry-After: 1`, `Idempotent-Replayed: true`), wired into `/deposits`, `/withdrawals`, `/transfers`, added `FinancialInvariantVerifier`, and verified `.\mvnw.cmd -o test`: **`Tests run: 47, Failures: 0, Errors: 0, Skipped: 0`** in `44.404s` (including 20-thread simultaneous duplicate key race!)

- [x] **Phase 3, Task 2:** Implemented `DeadlockRetryExecutor` (wrapping outside `TransactionTemplate` with exponential backoff + jitter), wired into `DepositService` / `WithdrawalService` / `TransferService`, added `DeadlockRetryExecutorTest` + `ConcurrencyStressIntegrationTest` (50-thread double-spend: exact 10/40; 50-thread `A↔B`: 50/50 with 0 deadlocks; 30-thread locking benchmark recorded in [TESTING.md](TESTING.md)), verified `.\mvnw.cmd -o test`: **`Tests run: 53, Failures: 0, Errors: 0, Skipped: 0`**

- [x] **Phase 3, Task 3:** Implemented Strategy-pattern `com.ledgerx.fraud.*` module (`FraudRule`, `FraudRuleEvaluator`, `MinSingleAmountEvaluator`, `MaxSingleAmountEvaluator`, `RollingDailyAmountEvaluator`, `FraudEvaluationService`), added `TransactionRepository.sumOutgoingAmountSince(...)` (including `PROCESSING` & `PENDING_REVIEW`), evaluated rolling 24h caps **inside** the locked wallet transaction to block concurrent cap bypass, added `FraudRulesUnitTest` + `FraudLimitsIntegrationTest`, and verified `.\mvnw.cmd -o test`: **`Tests run: 56, Failures: 0, Errors: 0, Skipped: 0`**

- [x] **Phase 3, Task 4 (Phase 3 Complete!):** Implemented `com.ledgerx.refund.*` (`RefundService` locking parent tx `FOR UPDATE` + canonical wallet locks, partial/full refunds allowing frozen customer wallets per `ADR-008`, admin full `REVERSAL`, idempotent `RefundController`), `com.ledgerx.reconciliation.*` (`ReconciliationService` checking all 4 read-only invariants + immutable discrepancy logging + `ReconciliationScheduler`), `com.ledgerx.admin.*` (`AdminController` façade with zero repositories), `SchedulingConfig`, and `RefundAndReconciliationIntegrationTest` (5-thread concurrent partial refunds -> exact 2/3, discrepancy detection without altering history); verified `.\mvnw.cmd -o test`: **`Tests run: 57, Failures: 0, Errors: 0, Skipped: 0`**

- [x] **Phase 4, Task 1:** Added `V4__merchants_outbox_notifications_audit.sql` (including `trg_audit_logs_immutable` & `fk_transactions_payment_request`), implemented `com.ledgerx.audit.*` (`AuditLogService` append-only JSONB audit trail) and `com.ledgerx.payment.*` (`Merchant` `PENDING_APPROVAL → ACTIVE`, `PaymentRequest` with opaque `qrToken` & `FOR UPDATE` single-use lock, `410 GONE` expiry, server-side amount check, `MerchantController`, `PaymentController`), wired merchant approval/audit logs into `AdminController`, and verified `.\mvnw.cmd -o test`: **`Tests run: 58, Failures: 0, Errors: 0, Skipped: 0`**

- [x] **Phase 4, Task 2:** Added `V5__seed_velocity_fraud_rule.sql` (`VELOCITY_BURST` rule), `CsvStatementExporter` (`IST` timestamps, formula-injection safe, 90d / 10k row cap) + `GET /api/v1/transactions/export?format=csv`, `VelocityCountEvaluator` + `FraudAlertService` (`202 Accepted PENDING_REVIEW` → admin approve/reject), `AdminQueryService` (`/users`, `/wallets`, `/transactions`, `/reports/summary`), and unit + E2E tests; verified `.\mvnw.cmd -o test`: **`Tests run: 60, Failures: 0, Errors: 0, Skipped: 0`**

- [x] **Phase 4, Task 3:** Added Apache Kafka (KRaft mode) to `docker-compose.yml` and `spring-boot-starter-kafka:4.2.1` to `pom.xml`, implemented `com.ledgerx.notification.*` (`OutboxEventService` `Propagation.MANDATORY`, `OutboxRelayService` `FOR UPDATE SKIP LOCKED` + exponential backoff, `KafkaOutboxPublisher`, `NotificationKafkaListener`, idempotent `NotificationService` via `processed_events`, `NotificationController` `/api/v1/notifications/*`), wired outbox inserts into Deposit/Withdrawal/Transfer/Payment/Refund, and verified `OutboxAndNotificationIntegrationTest`: **`Tests run: 61, Failures: 0, Errors: 0, Skipped: 0`**

- [x] **Phase 4, Task 4 (Phase 4 & Entire Backend Complete!):** Added `redis:7-alpine` to `docker-compose.yml` and `spring-boot-starter-data-redis:4.2.1` to `pom.xml`, implemented `MetadataCachePort` (`NoOp` / `RedisMetadataCache` blocking wallet balance keys per `ADR-002` + graceful PG fallback) and `LoginRateLimiter` (`NoOp` / `RedisLoginRateLimiter` failing open to DB lockout), wired into `MerchantService` and `AuthService`, added `ErrorCode.TOO_MANY_REQUESTS` (`429`) + `RedisNonAuthoritativeTest`, and verified **`Tests run: 64, Failures: 0, Errors: 0, Skipped: 0`**

---

## Completed Tasks (Phase 5: Frontend Development — React + Vite + Tailwind CSS + Axios)

- [x] **Phase 5, Task 1:** Scaffolded `ledgerx-frontend/` (Vite 6, React 18, Tailwind CSS, Axios, Lucide icons) with `/api` dev proxy (same-origin `SameSite=Strict` refresh cookies), in-memory JWT + single-flight `refreshAccessToken()` queue (guards both concurrent 401s and React `StrictMode` double-mount against refresh-token reuse detection), Login/Register pages, and role-based `ProtectedRoute` shell
- [x] **Phase 5, Task 2:** Implemented `CustomerDashboard` (available balance & wallet card, Deposit/Withdraw/masked P2P lookup + Transfer/QR Pay tabs with auto-generated `Idempotency-Key`, paginated/filtered History with reference search, CSV statement export, and in-app Notifications inbox with single & bulk mark-read)
- [x] **Phase 5, Task 3 (Phase 5 Complete!):** Implemented `MerchantDashboard` (settlement wallet, onboarding profile, QR payment request generator/cancel, full/partial refund form, recent transactions) and `AdminDashboard` (KPI summary, reconciliation runner/history, fraud alert review approve/reject queue, merchant approve/suspend, wallet freeze/unfreeze, read-only wallet table, users, and immutable audit logs)
- [x] Verified production frontend bundle (`npm.cmd --prefix ledgerx-frontend run build` → `vite v6.4.6`, 0 errors) and audited all dashboard routes/DTOs against backend controllers
- [x] **Dev-Only Account Seeding (`scripts/seed-dev-accounts.ps1`):** Added idempotent PowerShell seeding script using existing REST APIs only (verifies env-bootstrapped `ADMIN`, registers/logs in 2 `CUSTOMER`s + 1 `MERCHANT`, creates merchant profile, approves via admin API, deposits ₹10,000 simulated INR via `/deposits` with persistent marker + deterministic `Idempotency-Key`, loopback/non-`prod` guard, pre-flight length/mobile validation, RFC 7807 `fieldErrors` surfacing, zero hardcoded credentials or logged secrets) and updated `.env.example`, `.gitignore`, `README.md`
- [x] **Live E2E Verification (Isolated PostgreSQL 16 DB):** Verified all 10 workflows live against Spring Boot `4.2.1` + PostgreSQL `16.16` — `ADMIN`/`CUSTOMER`×2/`MERCHANT` logins, initial `₹10,000.00` balances, P2P transfer (`₹500.00`), merchant approval (`ACTIVE`), QR merchant payment (`₹250.00`), transaction history counts (`C1=3, C2=2, M1=1`), ledger reconciliation (`MATCHED`, `debits=20750.00 == credits=20750.00`, `discrepancies=0`), and repeated seed runs (Runs 2 & 3 skipped deposits with zero balance mutation)

## Completed Tasks (Phase 6: Containerization, CI/CD, Observability & Portfolio Polish)

- [x] Added `io.micrometer:micrometer-registry-prometheus` to `ledgerx-backend/pom.xml`, exposed `/actuator/prometheus` in `application.yml` & `SecurityConfig.java` (blocked externally at Nginx with `403`)
- [x] Created `monitoring/prometheus.yml`, Grafana datasource & dashboard provisioning, and `monitoring/grafana/dashboards/ledgerx-overview.json` (HTTP rate, p95 latency, HikariCP pool, JVM heap)
- [x] Created multi-stage `ledgerx-backend/Dockerfile` (Temurin 25 JDK/JRE, non-root `ledgerx` user, CRLF-safe `mvnw`, readiness healthcheck) & `.dockerignore`
- [x] Created multi-stage `ledgerx-frontend/Dockerfile` (Node 22 → Nginx 1.27), `ledgerx-frontend/nginx.conf` (`/api/` reverse proxy for `SameSite=Strict` cookies, security headers, blocks `/actuator/prometheus`, SPA fallback), & `.dockerignore`
- [x] Created `docker-compose.full.yml` (PostgreSQL 16, Redis 7, Kafka 3.9 KRaft, backend, frontend, Prometheus, Grafana — infra/metrics bound to `127.0.0.1`)
- [x] Created `.github/workflows/ci.yml` (GitHub Actions running backend `mvnw test` with JDK 25 + frontend `npm ci && npm run build` with Node 22)
- [x] Created `load-tests/p2p-transfer.js` (k6 smoke/steady script reading credentials from `__ENV`, unique `Idempotency-Key` per iteration; no synthetic numbers claimed)
- [x] Created [DEPLOYMENT.md](DEPLOYMENT.md) (AWS EC2 sizing, Security Group rules, TLS, secrets, smoke tests, PostgreSQL backup/restore)
- [x] Polished root [README.md](../README.md) with Mermaid architecture diagram, verified benchmark table, and quick-start options
- [x] Added cross-role **Profile page** (`/profile`, `ledgerx-frontend/src/pages/ProfilePage.jsx`) wired to existing `GET`/`PATCH /api/v1/users/me`, `GET /api/v1/wallets/me`, and `GET /api/v1/merchants/me` — editable display name with live `AuthContext` header sync, masked mobile reveal toggle, and private/internal fields intentionally omitted (`vite build` green)
- [x] Wired remaining backend endpoints in frontend: **Transaction/Refund Receipt Modal + Admin Double-Entry Ledger Viewer** (`TransactionDetailModal.jsx`), **Admin Platform Transactions Monitor + Full Reversal + Configurable Fraud Rules Editor**, **Merchant Withdrawals + Notifications + CSV Export + QR Token Copy**, **Forgot/Reset Password Flow** (`/forgot-password`), and **Date/Amount History Filters** (`IST`-aware)

---

## Technical Decisions Summary

| ADR | Topic | Status |
|---|---|---|
| ADR-001 | Modular Monolith First | ACCEPTED |
| ADR-002 | PostgreSQL as Sole Financial Source of Truth | ACCEPTED |
| ADR-003 | Double-Entry Liability Accounting Model | ACCEPTED |
| ADR-004 | Monetary Representation (`BigDecimal` + `NUMERIC(19, 2)`) | ACCEPTED |
| ADR-005 | Pessimistic Locking + Canonical Order (with Optimistic Comparison) | ACCEPTED |
| ADR-006 | JWT Access + Hashed DB Refresh Tokens (`HttpOnly` Cookie) | ACCEPTED |
| ADR-007 | Refunds as Separate Linked Transactions | ACCEPTED |
| ADR-008 | Frozen Wallet Policy, Role Model, Merchant Approval & Fraud Actions | ACCEPTED |
| ADR-009 | Transactional Outbox + Kafka (Deferred to Phase 4) | ACCEPTED |
| ADR-010 | API Versioning (`/api/v1`), RFC 7807 Errors & Public Codes | ACCEPTED |
| ADR-011 | Java 25 LTS & Spring Boot `4.2.1` Baseline | ACCEPTED |

---

## Known Issues / Risks

- **Note on Mockito self-attach warning on JDK 25:** Normal on JDK 25; can add explicit agent config in Surefire later if desired.

---

## Next Steps

All planned phases (0–6) are implemented! Optional follow-ups when you are ready:
1. Update the 3 short passwords in your local `scripts/dev-accounts.local.env` and run `.\scripts\seed-dev-accounts.ps1`.
2. Run `load-tests/p2p-transfer.js` with k6 locally (once k6 is installed) and record measured p50/p95/p99 latency in [TESTING.md](TESTING.md).
3. Test `docker compose -f docker-compose.full.yml up --build -d` (requires `.env` populated from `.env.example`).
4. Push to GitHub to trigger `.github/workflows/ci.yml` and showcase the repository!
