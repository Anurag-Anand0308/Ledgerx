# Low-Level Design (LLD) — LedgerX

> **Document Version:** 0.2  
> **Status:** Approved  
> **Last Updated:** 2026-12-25  
> **Related:** [HLD.md](HLD.md) | [DATABASE_DESIGN.md](DATABASE_DESIGN.md) | [ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md)

---

## 1. Backend Project & Package Layout (`com.ledgerx`)

```text
ledgerx-backend/
├── pom.xml
├── mvnw / mvnw.cmd
├── src/main/
│   ├── java/com/ledgerx/
│   │   ├── LedgerXApplication.java
│   │   ├── common/
│   │   │   ├── config/          # ClockConfig, OpenApiConfig, CorsConfig, SchedulingConfig
│   │   │   ├── exception/       # Base LedgerXException, ErrorCode enum, GlobalExceptionHandler (ProblemDetail)
│   │   │   ├── filter/          # RequestIdFilter (MDC X-Request-Id)
│   │   │   ├── security/        # SecurityConfig, JwtAuthenticationFilter, CurrentUserProvider
│   │   │   ├── validation/      # @ValidMoney (scale <= 2, > 0), custom validators
│   │   │   └── dto/             # PageResponse<T>, ApiMeta
│   │   ├── auth/                # controller, service, repository, entity, dto, mapper, validator, exception
│   │   ├── user/                # controller, service, repository, entity, dto, mapper
│   │   ├── wallet/              # controller, service, repository, entity, dto, mapper, exception
│   │   ├── ledger/              # service, repository, entity, dto, exception (no public controller)
│   │   ├── transaction/         # controller, service, repository, entity, dto, mapper, gateway, idempotency, exception
│   │   ├── refund/              # controller, service, dto, validator, exception
│   │   ├── fraud/               # service, repository, entity, rule (Strategy impls), dto
│   │   ├── reconciliation/      # service, repository, entity, job, dto
│   │   ├── payment/             # controller, service, repository, entity, dto, mapper, qr
│   │   ├── notification/        # controller, service, repository, entity, outbox, kafka, dto
│   │   ├── audit/               # service, repository, entity, dto
│   │   └── admin/               # controller, service, dto (orchestration only — no repositories)
│   └── resources/
│       ├── application.yml
│       ├── application-dev.yml
│       ├── application-prod.yml
│       └── db/migration/
│           ├── V1__init_auth_and_wallet.sql
│           ├── V2__core_ledger_and_transactions.sql
│           ├── V3__reliability_idempotency_reconciliation.sql
│           └── V4__merchants_outbox_notifications_audit.sql
└── src/test/java/com/ledgerx/
    ├── unit/                    # Pure JUnit 5 + Mockito + fixed Clock
    ├── integration/             # Testcontainers PostgreSQL + Flyway
    ├── concurrency/             # ExecutorService + CountDownLatch race/deadlock tests
    └── security/                # MockMvc RBAC, IDOR, JWT & cookie tests
```

> **Note:** Each module exposes only its `service` interface/class and DTOs to other modules; `repository` and `entity` stay package-private/internal to their owning module.

---

## 2. Transaction Lifecycle State Machine

```mermaid
stateDiagram-v2
    [*] --> INITIATED : Request accepted & validated

    INITIATED --> PROCESSING : Locks acquired / gateway call started
    INITIATED --> PENDING_REVIEW : Fraud rule triggers HOLD_REVIEW
    INITIATED --> FAILED : Hard limit / wallet frozen / insufficient funds

    PENDING_REVIEW --> PROCESSING : Admin approves flagged tx
    PENDING_REVIEW --> FAILED : Admin rejects flagged tx

    PROCESSING --> SUCCESS : Balance updated + balanced ledger posted
    PROCESSING --> FAILED : Gateway decline / DB constraint / unexpected error

    SUCCESS --> REVERSED : Full compensating reversal (admin/system)

    FAILED --> [*]
    REVERSED --> [*]
    SUCCESS --> [*]
```

### Valid State Transition Table

| From | Allowed Next States | Notes |
|---|---|---|
| `INITIATED` | `PROCESSING`, `PENDING_REVIEW`, `FAILED` | Committed **before** financial posting so failures stay auditable |
| `PENDING_REVIEW` | `PROCESSING`, `FAILED` | Only `ADMIN` fraud review transitions this state (`ADR-008`) |
| `PROCESSING` | `SUCCESS`, `FAILED` | Atomic DB posting transitions to `SUCCESS` |
| `SUCCESS` | `REVERSED` | Only for **full reversals**; merchant **partial/full refunds** create a *new child transaction* (`type = REFUND`, `parent_transaction_id`) and increment `refunded_amount` (`ADR-007`) |
| `FAILED` | *(Terminal)* | Cannot be retried in place — client must submit a new transaction/key |
| `REVERSED` | *(Terminal)* | Permanent compensating marker |

Every status update goes through `transaction.transitionTo(nextStatus)` which enforces the transition table and throws `InvalidTransactionStateException` on illegal jumps.

---

## 3. Core Sequence Diagrams

### 3.1 Simulated Deposit Flow (`FR-03`)

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant Ctrl as TransactionController
    participant Idemp as IdempotencyService
    participant TxSvc as DepositService
    participant TxLog as TransactionRecordService<br/>(REQUIRES_NEW)
    participant GW as SimulatedPaymentGateway
    participant Wallet as WalletService
    participant Ledger as LedgerPostingService<br/>(MANDATORY)
    participant DB as PostgreSQL

    User->>Ctrl: POST /api/v1/deposits (Idempotency-Key)
    Ctrl->>Idemp: claimKey(userId, endpoint, key, payloadHash)
    Idemp-->>Ctrl: Claimed (NEW)
    Ctrl->>TxSvc: deposit(cmd)
    TxSvc->>Wallet: validateActiveForDeposit(walletId)
    TxSvc->>TxLog: createInitiated(DEPOSIT, amount)
    TxLog->>DB: COMMIT tx row (INITIATED)
    TxSvc->>GW: charge(reference, amount, mockHints)
    alt Gateway returns FAILURE
        TxSvc->>TxLog: markFailed(txId, GATEWAY_DECLINED)
        TxLog->>DB: COMMIT tx row (FAILED)
        TxSvc-->>Ctrl: Failure result (saved tx ref)
    else Gateway returns SUCCESS
        TxSvc->>DB: BEGIN posting TX
        TxSvc->>Wallet: lockWallet(walletId) & credit(amount)
        TxSvc->>Ledger: postDoubleEntry(DEBIT SYS_DEPOSIT_CLEARING, CREDIT userAcc)
        TxSvc->>DB: Update tx = SUCCESS + external_ref (+ Phase 4 outbox_events)
        TxSvc->>DB: COMMIT posting TX
        TxSvc-->>Ctrl: DepositResponseDTO (201)
    end
    Ctrl->>Idemp: completeKey(key, status, responseBody, txId)
    Ctrl-->>User: Response JSON
```

> **Notice:** The simulated gateway call happens **outside** the PostgreSQL row-lock transaction! Never hold a DB lock open while waiting on an external network/gateway call (prevents connection pool exhaustion).

### 3.2 Peer-to-Peer Transfer Flow (`FR-04`, `FR-05`, `FR-10`)

```mermaid
sequenceDiagram
    autonumber
    actor Sender
    participant Retry as DeadlockRetryExecutor<br/>(Outside @Transactional!)
    participant TxSvc as TransferService
    participant Fraud as FraudService
    participant Wallet as WalletService
    participant Ledger as LedgerPostingService
    participant DB as PostgreSQL

    Sender->>Retry: POST /api/v1/transfers (Idempotency-Key)
    Retry->>TxSvc: executeWithRetry (max 3 attempts)
    TxSvc->>TxSvc: Validate sender != receiver, amount > 0, scale <= 2
    TxSvc->>Fraud: evaluate(senderId, P2P_TRANSFER, amount)
    alt Hard limit breached
        TxSvc->>DB: Record FAILED (REQUIRES_NEW)
        TxSvc-->>Sender: 422 ProblemDetail (LIMIT_EXCEEDED)
    else Suspicious pattern (Phase 4)
        TxSvc->>DB: Record PENDING_REVIEW + fraud_alerts
        TxSvc-->>Sender: 202 Accepted (PENDING_REVIEW)
    else Allowed
        TxSvc->>DB: BEGIN TX (SET LOCAL lock_timeout = '3s')
        TxSvc->>Wallet: lockWalletsInCanonicalOrder(senderId, receiverId)
        Wallet->>DB: SELECT ... WHERE id IN (min, max) ORDER BY id ASC FOR UPDATE
        TxSvc->>Wallet: verifyStatus(ACTIVE) & sender.balance >= amount
        TxSvc->>Wallet: debit(sender, amount) & credit(receiver, amount)
        TxSvc->>Ledger: postDoubleEntry(DEBIT senderAcc, CREDIT receiverAcc)
        TxSvc->>DB: Mark tx = SUCCESS (+ Phase 4 outbox_events)
        TxSvc->>DB: COMMIT TX
        TxSvc-->>Sender: 201 TransferResponseDTO
    end
```

### 3.3 Merchant Payment (Opaque QR) & Linked Partial Refund (`FR-06`, `FR-12`)

```mermaid
sequenceDiagram
    autonumber
    actor Merchant
    participant RefundSvc as RefundService
    participant DB as PostgreSQL
    participant Wallet as WalletService
    participant Ledger as LedgerPostingService

    Merchant->>RefundSvc: POST /api/v1/refunds (originalTxRef, amount, Idempotency-Key)
    RefundSvc->>DB: BEGIN TX
    RefundSvc->>DB: SELECT original_tx ... FOR UPDATE
    RefundSvc->>RefundSvc: Verify merchant owns target_wallet\n& status == SUCCESS & refunded_amount + amount <= original.amount
    RefundSvc->>Wallet: lockWalletsInCanonicalOrder(merchantWallet, customerWallet)
    RefundSvc->>Wallet: Verify merchant.balance >= amount\n(allow customer FROZEN per ADR-008!)
    RefundSvc->>Wallet: debit(merchant, amount) & credit(customer, amount)
    RefundSvc->>DB: original_tx.refunded_amount += amount
    RefundSvc->>DB: INSERT child tx (type=REFUND, parent=originalTxId, status=SUCCESS)
    RefundSvc->>Ledger: postDoubleEntry(DEBIT merchantAcc, CREDIT customerAcc)
    RefundSvc->>DB: (+ Phase 4 outbox_events) -> COMMIT TX
    RefundSvc-->>Merchant: 201 RefundResponseDTO
```

---

## 4. Idempotency Gate Algorithm (`FR-09`)

1. Require `Idempotency-Key` header (8–128 chars, trimmed) on all financial mutation `POST` endpoints.
2. Compute `requestHash = SHA-256(canonicalJson(requestDto))` (sorted keys, normalized `BigDecimal` scale `2`).
3. Attempt atomic insert inside a short committed transaction (`REQUIRES_NEW`):
   ```sql
   INSERT INTO idempotency_keys (id, user_id, endpoint, idempotency_key, request_hash, status, expires_at)
   VALUES (:id, :userId, :endpoint, :key, :hash, 'IN_PROGRESS', now() + interval '24 hours')
   ON CONFLICT (user_id, endpoint, idempotency_key) DO NOTHING;
   ```
4. **If inserted (`1 row`):** Caller owns execution. Run business logic, then update row to `COMPLETED` with `response_status`, `response_body`, and `transaction_id`.
   - *Note:* If a **definitive business rejection** occurs (e.g., `INSUFFICIENT_FUNDS`, `LIMIT_EXCEEDED`), cache and mark `COMPLETED` so retries return the same deterministic response — whereas if a transient infrastructure error (`503`, deadlock exhausted) occurs, **delete** the `IN_PROGRESS` key so the client can safely retry.
5. **If conflict (`0 rows`):** Fetch existing row:
   - If `existing.request_hash != requestHash` → return **`422 Unprocessable Entity` (`IDEMPOTENCY_KEY_MISMATCH`)**.
   - If `existing.status == 'IN_PROGRESS'` → return **`409 Conflict` (`IDEMPOTENCY_REQUEST_IN_PROGRESS`)** with header `Retry-After: 1`.
   - If `existing.status == 'COMPLETED'` → replay exact stored `response_status` and `response_body` without re-executing business logic.

---

## 5. Canonical Lock Ordering & Deadlock Retry Algorithm (`FR-10`)

```java
// Called from DeadlockRetryExecutor OUTSIDE @Transactional!
public <T> T executeWithRetry(Supplier<T> transactionalAction) {
    int maxAttempts = 3;
    for (int attempt = 1; attempt <= maxAttempts; attempt++) {
        try {
            return transactionalAction.get(); // Starts a brand-new Spring transaction each attempt
        } catch (PessimisticLockingFailureException | CannotAcquireLockException | ConcurrencyFailureException ex) {
            // Includes PostgreSQL deadlock (SQLState 40P01) & lock_timeout (55P03)
            metrics.incrementDeadlockRetry();
            if (attempt == maxAttempts) {
                throw new ConflictException(ErrorCode.CONCURRENT_UPDATE_RETRY_EXHAUSTED, ex);
            }
            sleepBackoffWithJitter(attempt); // e.g., 25ms, 75ms + small jitter
        }
    }
    throw new IllegalStateException("Unreachable");
}
```

> **Classic Spring AOP Pitfall:** Calling a `@Transactional` method on `this.doTransfer()` bypasses Spring's proxy, AND putting a `try/catch` retry *inside* `@Transactional` fails because PostgreSQL aborts the entire transaction on `40P01`. The retry loop **must** live in a separate caller outside the transactional boundary!

Canonical wallet ID sorting helper:
```java
List<UUID> sortedIds = Stream.of(sourceWalletId, targetWalletId)
        .distinct()
        .sorted() // UUID natural order (always lock min first)
        .toList();
```

---

## 6. Failed Transaction Retention Pattern (`FR-08`)

Why simple `@Transactional` loses `FAILED` records:
When a service throws `InsufficientFundsException` (a `RuntimeException`), Spring rolls back the entire transaction — including any `transactionRepository.save(failedTx)` executed inside it!

**LedgerX Pattern:**
1. **`TransactionRecordService.createInitiated(...)`** annotated with `@Transactional(propagation = Propagation.REQUIRES_NEW)` commits the `INITIATED` row immediately.
2. **Financial posting** runs in its own `@Transactional` method.
3. On business/system failure, the posting transaction rolls back cleanly (zero partial balance changes, zero ledger entries), and the orchestrator catches the exception and calls **`TransactionRecordService.markFailed(txId, failureCode, safeReason)`** (`REQUIRES_NEW`), then rethrows the domain exception for `GlobalExceptionHandler` to render RFC 7807 `ProblemDetail`.

---

## 7. Double-Entry Ledger Posting Service Contract (`FR-05`)

- **Propagation:** `@Transactional(propagation = Propagation.MANDATORY)` — throws an exception immediately if accidentally called outside an active database transaction! (Guarantees ledger entries and wallet balance updates always commit or roll back together.)
- **Input:** `LedgerPostingCommand(UUID transactionId, List<LedgerLine> lines)` where each `LedgerLine` has `(ledgerAccountId, EntryType, BigDecimal amount, BigDecimal balanceAfter, String description)`.
- **Pre-insert Invariants:**
  1. `lines.size() >= 2`
  2. Every `amount > 0` and `amount.scale() <= 2`
  3. `debitTotal.compareTo(creditTotal) == 0` *(throws `LedgerImbalanceException` — rolls back the entire financial tx!)*
  4. Account currencies all match `INR`.

---

## 8. Fraud Rule Engine Strategy Pattern (`FR-14`)

```java
public interface FraudRuleEvaluator {
    RuleType supportedType();
    Optional<FraudEvaluationResult> evaluate(FraudCheckContext ctx, FraudRule rule);
}
```
- **Phase 3 evaluators:** `MinSingleAmountEvaluator`, `MaxSingleAmountEvaluator`, `RollingDailyAmountEvaluator` (all `HARD_BLOCK`).
- **Phase 4 evaluator:** `VelocityCountEvaluator` (e.g., > N transfers in M minutes → `HOLD_REVIEW` + inserts `fraud_alerts` + transitions tx to `PENDING_REVIEW`).
- New rules plug in as Spring beans collected via `List<FraudRuleEvaluator>` (Open/Closed Principle — no giant `if/else` chain).

---

## 9. Reconciliation Job Design (`FR-15`)

`ReconciliationService.run(RunType type, UUID triggeredBy)`:
1. Insert `reconciliation_runs` row with status `RUNNING`.
2. Execute **4 read-only invariant queries**:
   - **Wallet vs. Ledger:** `wallets.balance == SUM(CREDIT) - SUM(DEBIT)` per wallet.
   - **Global Double-Entry:** `SUM(all DEBIT) == SUM(all CREDIT)` across `ledger_entries`.
   - **Refund Sum Consistency:** `transactions.refunded_amount == SUM(child REFUND amounts)`.
   - **Non-Negative Sanity:** count of wallets with `balance < 0` (must be `0`).
3. Insert immutable `reconciliation_discrepancies` rows for any mismatch; **never** mutate historical wallets/ledger entries.
4. Update run status to `MATCHED` or `DISCREPANCY_FOUND`; in Phase 4 publish an `OUTBOX` alert event to notify admins.

---

## 10. Exception Hierarchy & RFC 7807 Error Codes

Base exception: `LedgerXException(ErrorCode code, String safeMessage, Map<String, Object> properties)`.

| Error Code | HTTP Status | Trigger |
|---|---|---|
| `VALIDATION_FAILED` | `400 Bad Request` | Invalid input, amount `<= 0`, `scale > 2` |
| `UNAUTHORIZED` | `401 Unauthorized` | Missing/expired/invalid JWT or refresh cookie |
| `FORBIDDEN` | `403 Forbidden` | Wrong role or accessing another user's wallet/tx (IDOR) |
| `RESOURCE_NOT_FOUND` | `404 Not Found` | Wallet, transaction, payment request not found |
| `SELF_TRANSFER_NOT_ALLOWED` | `400 Bad Request` | Sender wallet == receiver wallet |
| `WALLET_FROZEN` / `WALLET_CLOSED` | `409 Conflict` | Prohibited operation on non-active wallet |
| `INSUFFICIENT_FUNDS` | `422 Unprocessable Entity` | Debit or refund exceeds available balance |
| `REFUND_LIMIT_EXCEEDED` | `422 Unprocessable Entity` | `refunded_amount + amount > original.amount` |
| `LIMIT_EXCEEDED` | `422 Unprocessable Entity` | Min/max/rolling 24h limit breached |
| `IDEMPOTENCY_KEY_MISMATCH` | `422 Unprocessable Entity` | Same key reused with different payload hash |
| `IDEMPOTENCY_REQUEST_IN_PROGRESS` | `409 Conflict` | Concurrent duplicate still executing |
| `CONCURRENT_UPDATE_RETRY_EXHAUSTED` | `409 Conflict` | Deadlock/lock timeout persisted after retries |
| `INVALID_TRANSACTION_STATE` | `409 Conflict` | Illegal state transition |
| `SERVICE_UNAVAILABLE` | `503 Service Unavailable` | PostgreSQL down |
