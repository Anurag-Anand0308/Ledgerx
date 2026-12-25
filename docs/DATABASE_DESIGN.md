# Database Design — LedgerX

> **Document Version:** 0.2  
> **Status:** Approved  
> **Last Updated:** 2026-12-25  
> **Engine:** PostgreSQL 16 (Authoritative Source of Truth — `ADR-002`)  
> **Migrations:** Flyway (incremental, versioned SQL scripts)  
> **Related:** [HLD.md](HLD.md) | [ARCHITECTURE_DECISIONS.md](ARCHITECTURE_DECISIONS.md) | [SRS.md](SRS.md)

---

## 1. Global Schema Conventions

| Concern | Convention | Rationale |
|---|---|---|
| **Primary Keys** | `UUID DEFAULT gen_random_uuid()` | Prevents sequential ID enumeration & works safely across future distributed writes |
| **Public Identifiers** | Separate `VARCHAR` `UNIQUE` codes (`LDX-W-...`, `LDX-TX-...`, `LDX-M-...`, `LDX-PR-...`) | Human-readable for UI/receipts/support while hiding internal UUIDs (`ADR-010`) |
| **Monetary Columns** | `NUMERIC(19, 2) NOT NULL` | Exact INR paisa precision; zero `float`/`double` bugs (`ADR-004`) |
| **Currency** | `CHAR(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR')` | Enforces single currency today without blocking multi-currency later |
| **Timestamps** | `TIMESTAMPTZ NOT NULL DEFAULT now()` | Always stored in UTC; formatted to `IST (Asia/Kolkata)` in API/UI |
| **Enums** | `VARCHAR(32)` + `CHECK (col IN (...))` | Easier & safer to evolve via Flyway than native PostgreSQL `ENUM` types |
| **Deletion Policy** | Never hard-delete financial rows, wallets, or transacted users | Preserves regulatory/audit integrity |
| **Naming** | `snake_case` tables (plural) & columns; explicit constraint names (`pk_`, `fk_`, `uq_`, `ck_`, `idx_`) | Readable errors & deterministic migrations |

---

## 2. Entity-Relationship Diagram (Full Target Schema)

```mermaid
erDiagram
    USERS ||--o{ REFRESH_TOKENS : "has sessions"
    USERS ||--o{ PASSWORD_RESET_TOKENS : "requests reset"
    USERS ||--o| WALLETS : "owns (1:1 INR)"
    USERS ||--o| MERCHANTS : "operates (if MERCHANT)"
    USERS ||--o{ IDEMPOTENCY_KEYS : "submits"
    USERS ||--o{ NOTIFICATIONS : "receives"
    USERS ||--o{ AUDIT_LOGS : "acts as actor"

    WALLETS ||--|| LEDGER_ACCOUNTS : "mapped to"
    WALLETS ||--o{ TRANSACTIONS : "source (source_wallet_id)"
    WALLETS ||--o{ TRANSACTIONS : "target (target_wallet_id)"

    MERCHANTS ||--o{ PAYMENT_REQUESTS : "issues"
    PAYMENT_REQUESTS ||--o{ TRANSACTIONS : "settled by"

    TRANSACTIONS ||--o{ TRANSACTIONS : "parent of refund/reversal"
    TRANSACTIONS ||--o{ LEDGER_ENTRIES : "balanced postings"
    LEDGER_ACCOUNTS ||--o{ LEDGER_ENTRIES : "debited/credited"

    TRANSACTIONS ||--o{ FRAUD_ALERTS : "flagged by"
    FRAUD_RULES ||--o{ FRAUD_ALERTS : "triggers"

    RECONCILIATION_RUNS ||--o{ RECONCILIATION_DISCREPANCIES : "records"
    WALLETS ||--o{ RECONCILIATION_DISCREPANCIES : "affected wallet"
```

*(Note: `outbox_events` and `processed_events` are standalone infrastructure tables in Phase 4 without strict FKs to keep decoupling clean.)*

---

## 3. Incremental Flyway Migration Plan

Schema tables are created **only in the phase that needs them**:

| Migration | Phase | Tables / Objects Introduced |
|---|---|---|
| `V1__init_auth_and_wallet.sql` | Phase 1 | `users`, `refresh_tokens`, `password_reset_tokens`, `wallets` |
| `V2__core_ledger_and_transactions.sql` | Phase 2 | `ledger_accounts`, `transactions`, `ledger_entries`, system clearing account seeds, **ledger immutability trigger** |
| `V3__reliability_idempotency_reconciliation.sql` | Phase 3 | `idempotency_keys`, `fraud_rules`, `reconciliation_runs`, `reconciliation_discrepancies`, refund tracking column checks |
| `V4__merchants_outbox_notifications_audit.sql` | Phase 4 | `merchants`, `payment_requests`, `fraud_alerts`, `outbox_events`, `notifications`, `processed_events`, `audit_logs`, **audit immutability trigger** |

---

## 4. Detailed Table Specifications

### 4.1 Phase 1 — Auth, User & Wallet (`V1`)

#### `users`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK DEFAULT gen_random_uuid()` | Internal ID |
| `email` | `VARCHAR(255)` | `NOT NULL`, `UNIQUE (LOWER(email))` | Case-insensitive uniqueness |
| `mobile_number` | `VARCHAR(15)` | `NOT NULL`, `UNIQUE` | E.164 or normalized 10-digit Indian mobile |
| `full_name` | `VARCHAR(120)` | `NOT NULL` | Display name (masked on P2P lookup) |
| `password_hash` | `VARCHAR(255)` | `NOT NULL` | BCrypt hash (cost >= 10) |
| `role` | `VARCHAR(20)` | `NOT NULL CHECK (role IN ('CUSTOMER','MERCHANT','ADMIN'))` | One primary role (`ADR-008`) |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED','LOCKED','CLOSED'))` | Account state |
| `failed_login_attempts` | `SMALLINT` | `NOT NULL DEFAULT 0` | Lockout counter |
| `locked_until` | `TIMESTAMPTZ` | `NULL` | Temporary brute-force lockout |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | UTC |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | UTC |

#### `refresh_tokens`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Token record ID |
| `user_id` | `UUID` | `NOT NULL FK -> users(id)` | Owner |
| `token_family_id` | `UUID` | `NOT NULL` | Groups rotated tokens for **reuse detection** |
| `token_hash` | `CHAR(64)` | `NOT NULL UNIQUE` | `SHA-256` hex of opaque cookie value (`ADR-006`) |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | 7 days from issue |
| `revoked_at` | `TIMESTAMPTZ` | `NULL` | Set on logout / rotation / reuse compromise |
| `replaced_by_id` | `UUID` | `NULL FK -> refresh_tokens(id)` | Rotation lineage |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | UTC |

#### `password_reset_tokens`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | |
| `user_id` | `UUID` | `NOT NULL FK -> users(id)` | |
| `token_hash` | `CHAR(64)` | `NOT NULL UNIQUE` | Hashed opaque token |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | Short TTL (e.g., 15–30 min) |
| `used_at` | `TIMESTAMPTZ` | `NULL` | Single-use enforcement |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |

#### `wallets`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Used for **canonical lock ordering** |
| `wallet_code` | `VARCHAR(32)` | `NOT NULL UNIQUE` | Public identifier (e.g., `LDX-W-8F3K2P9Q`) |
| `user_id` | `UUID` | `NOT NULL UNIQUE FK -> users(id)` | 1:1 INR wallet per user in MVP |
| `currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR' CHECK (currency = 'INR')` | Single currency |
| `balance` | `NUMERIC(19, 2)` | `NOT NULL DEFAULT 0.00 CHECK (balance >= 0)` | **Safety net invariant** |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','FROZEN','CLOSED'))` | `ADR-008` policy |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0` | Used for optimistic vs. pessimistic comparison tests (`ADR-005`) |
| `frozen_reason` | `VARCHAR(255)` | `NULL` | Set when `FROZEN` by admin |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |

---

### 4.2 Phase 2 — Double-Entry Ledger & Transactions (`V2`)

#### `ledger_accounts`
Unifies user/merchant wallets and internal system clearing accounts under one chart of accounts (`ADR-003`):

| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Referenced by `ledger_entries` |
| `account_code` | `VARCHAR(64)` | `NOT NULL UNIQUE` | e.g., `SYS_DEPOSIT_CLEARING`, `SYS_WITHDRAWAL_CLEARING`, `ACC-<wallet_code>` |
| `account_type` | `VARCHAR(32)` | `NOT NULL CHECK (account_type IN ('USER_WALLET','MERCHANT_WALLET','SYSTEM_CLEARING'))` | |
| `wallet_id` | `UUID` | `NULL UNIQUE FK -> wallets(id)` | Populated iff wallet-backed |
| `currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR' CHECK (currency = 'INR')` | |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |

**Constraint:**
`CHECK ((account_type = 'SYSTEM_CLEARING' AND wallet_id IS NULL) OR (account_type IN ('USER_WALLET','MERCHANT_WALLET') AND wallet_id IS NOT NULL))`

**Seeded System Clearing Accounts (in `V2`):**
- `SYS_DEPOSIT_CLEARING` (`SYSTEM_CLEARING`) — debited on deposits, credited to user wallet.
- `SYS_WITHDRAWAL_CLEARING` (`SYSTEM_CLEARING`) — credited on withdrawals, debited from user wallet.

#### `transactions`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Internal ID |
| `reference` | `VARCHAR(40)` | `NOT NULL UNIQUE` | Public reference (`LDX-TX-...`) |
| `type` | `VARCHAR(32)` | `NOT NULL CHECK (type IN ('DEPOSIT','WITHDRAWAL','P2P_TRANSFER','MERCHANT_PAYMENT','REFUND','REVERSAL'))` | |
| `status` | `VARCHAR(24)` | `NOT NULL CHECK (status IN ('INITIATED','PROCESSING','PENDING_REVIEW','SUCCESS','FAILED','REVERSED'))` | Includes fraud hold (`ADR-008`) |
| `amount` | `NUMERIC(19, 2)` | `NOT NULL CHECK (amount > 0)` | Always strictly positive |
| `refunded_amount` | `NUMERIC(19, 2)` | `NOT NULL DEFAULT 0.00 CHECK (refunded_amount >= 0 AND refunded_amount <= amount)` | DB guard against over-refund (`ADR-007`) |
| `currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR' CHECK (currency = 'INR')` | |
| `source_wallet_id` | `UUID` | `NULL FK -> wallets(id)` | `NULL` for external `DEPOSIT` |
| `target_wallet_id` | `UUID` | `NULL FK -> wallets(id)` | `NULL` for external `WITHDRAWAL` |
| `parent_transaction_id` | `UUID` | `NULL FK -> transactions(id)` | Required for `REFUND` / `REVERSAL` |
| `payment_request_id` | `UUID` | `NULL` | FK added in `V4` for `MERCHANT_PAYMENT` |
| `external_provider` | `VARCHAR(40)` | `NULL` | e.g., `MOCK_BANK_GW` |
| `external_reference` | `VARCHAR(100)` | `NULL` | Partial unique index with provider |
| `description` | `VARCHAR(255)` | `NULL` | Sanitized user note / memo |
| `failure_code` | `VARCHAR(64)` | `NULL` | Machine code (e.g., `INSUFFICIENT_FUNDS`) |
| `failure_reason` | `VARCHAR(255)` | `NULL` | Safe human-readable reason |
| `initiated_by_user_id` | `UUID` | `NOT NULL FK -> users(id)` | Who requested the operation |
| `completed_at` | `TIMESTAMPTZ` | `NULL` | Set on `SUCCESS`/`FAILED`/`REVERSED` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |

**Key Table Constraints:**
- `ck_tx_no_self_transfer`: `CHECK (source_wallet_id IS NULL OR target_wallet_id IS NULL OR source_wallet_id <> target_wallet_id)`
- `ck_tx_parent_required`: `CHECK ((type IN ('REFUND','REVERSAL') AND parent_transaction_id IS NOT NULL) OR type NOT IN ('REFUND','REVERSAL'))`
- Partial unique index `uq_tx_external_ref`: `UNIQUE (external_provider, external_reference) WHERE external_reference IS NOT NULL`

#### `ledger_entries` *(Append-Only / Immutable)*
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Entry ID |
| `transaction_id` | `UUID` | `NOT NULL FK -> transactions(id)` | Groups balanced journal legs |
| `ledger_account_id` | `UUID` | `NOT NULL FK -> ledger_accounts(id)` | Wallet or clearing account |
| `entry_type` | `VARCHAR(6)` | `NOT NULL CHECK (entry_type IN ('DEBIT','CREDIT'))` | Platform liability model (`ADR-003`) |
| `amount` | `NUMERIC(19, 2)` | `NOT NULL CHECK (amount > 0)` | Positive magnitude |
| `currency` | `CHAR(3)` | `NOT NULL DEFAULT 'INR' CHECK (currency = 'INR')` | |
| `balance_after` | `NUMERIC(19, 2)` | `NULL` | Optional wallet balance snapshot after posting (`NULL` for system clearing) |
| `description` | `VARCHAR(255)` | `NULL` | Audit line description |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | Immutable timestamp |

**Double-Entry Balance Check (Example P2P `₹250.00` from Alice → Bob):**
- Row 1: `ledger_account = ACC-ALICE`, `entry_type = 'DEBIT'`, `amount = 250.00`
- Row 2: `ledger_account = ACC-BOB`, `entry_type = 'CREDIT'`, `amount = 250.00`
- Invariant: `SUM(DEBIT) = 250.00 == SUM(CREDIT) = 250.00`.

**Database Immutability Trigger (`V2`):**
```sql
CREATE OR REPLACE FUNCTION prevent_immutable_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Table % is append-only: % operations are forbidden', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entries_immutable
BEFORE UPDATE OR DELETE ON ledger_entries
FOR EACH ROW EXECUTE FUNCTION prevent_immutable_mutation();
```
*(The same trigger function will be reused on `audit_logs` in `V4`!)*

---

### 4.3 Phase 3 — Idempotency, Limits & Reconciliation (`V3`)

#### `idempotency_keys`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | |
| `user_id` | `UUID` | `NOT NULL FK -> users(id)` | Scoped per user (`FR-09`) |
| `endpoint` | `VARCHAR(120)` | `NOT NULL` | e.g., `POST:/api/v1/transfers` |
| `idempotency_key` | `VARCHAR(128)` | `NOT NULL` | Client-provided header value |
| `request_hash` | `CHAR(64)` | `NOT NULL` | `SHA-256` of canonical JSON body |
| `status` | `VARCHAR(16)` | `NOT NULL CHECK (status IN ('IN_PROGRESS','COMPLETED'))` | |
| `response_status` | `SMALLINT` | `NULL` | Cached HTTP code (e.g., `201`) |
| `response_body` | `JSONB` | `NULL` | Cached JSON response for exact replay |
| `transaction_id` | `UUID` | `NULL FK -> transactions(id)` | Linked tx |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | Default: `now() + interval '24 hours'` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |

**Critical Concurrency Constraint:** `UNIQUE (user_id, endpoint, idempotency_key)`

#### `fraud_rules`
Stores configurable limits (`FR-14` — no hardcoded magic numbers):
- `id (UUID PK)`, `rule_code (VARCHAR UNIQUE)`, `rule_type (MAX_SINGLE_TX | MIN_SINGLE_TX | DAILY_AMOUNT_LIMIT | VELOCITY_COUNT)`, `applies_to_tx_type (VARCHAR NULL)`, `threshold_amount (NUMERIC(19,2) NULL)`, `threshold_count (INT NULL)`, `window_minutes (INT NULL)`, `action (HARD_BLOCK | HOLD_REVIEW)`, `enabled (BOOLEAN)`, `updated_at (TIMESTAMPTZ)`.

#### `reconciliation_runs` & `reconciliation_discrepancies`
- `reconciliation_runs`: `id (UUID PK)`, `run_type (SCHEDULED | MANUAL)`, `status (RUNNING | MATCHED | DISCREPANCY_FOUND | FAILED)`, `wallets_checked (INT)`, `discrepancies_found (INT)`, `global_debit_total (NUMERIC(19,2))`, `global_credit_total (NUMERIC(19,2))`, `triggered_by_user_id (UUID NULL FK)`, `started_at`, `completed_at`.
- `reconciliation_discrepancies`: `id (UUID PK)`, `run_id (UUID FK)`, `discrepancy_type (WALLET_LEDGER_MISMATCH | GLOBAL_UNBALANCED | REFUND_SUM_MISMATCH | NEGATIVE_BALANCE)`, `wallet_id (UUID NULL FK)`, `transaction_id (UUID NULL FK)`, `stored_value (NUMERIC(19,2))`, `ledger_derived_value (NUMERIC(19,2))`, `delta (NUMERIC(19,2))`, `resolution_status (OPEN | ACKNOWLEDGED | RESOLVED)`, `resolution_notes (VARCHAR(500))`, `created_at`.

---

### 4.4 Phase 4 — Merchants, Outbox, Notifications & Audit (`V4`)

#### `merchants`
- `id (UUID PK)`, `merchant_code (VARCHAR(32) UNIQUE)` (`LDX-M-...`), `user_id (UUID UNIQUE FK -> users(id))`, `business_name (VARCHAR(160) NOT NULL)`, `business_category (VARCHAR(64))`, `approval_status (PENDING_APPROVAL | ACTIVE | SUSPENDED)`, `approved_by_user_id (UUID NULL FK -> users(id))`, `approved_at`, `created_at`, `updated_at`.

#### `payment_requests`
- `id (UUID PK)`, `request_code (VARCHAR(40) UNIQUE)` (`LDX-PR-...`), `merchant_id (UUID FK -> merchants(id))`, `qr_token (VARCHAR(64) UNIQUE)` *(opaque random token encoded in QR — never embeds editable amount!)*, `amount (NUMERIC(19,2) NULL CHECK (amount > 0))` *(required for fixed-amount requests)*, `usage_mode (SINGLE_USE | MULTI_USE)`, `status (PENDING | PAID | EXPIRED | CANCELLED)`, `description (VARCHAR(255))`, `expires_at (TIMESTAMPTZ NOT NULL)`, `created_at`, `updated_at`.

#### `fraud_alerts`
- `id (UUID PK)`, `transaction_id (UUID FK -> transactions(id))`, `fraud_rule_id (UUID FK -> fraud_rules(id))`, `severity (LOW | MEDIUM | HIGH)`, `review_status (PENDING_REVIEW | APPROVED | REJECTED)`, `reviewed_by_user_id (UUID NULL FK -> users(id))`, `review_notes (VARCHAR(500))`, `created_at`, `reviewed_at`.

#### `outbox_events` (`ADR-009`)
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PK` | Used as `event_id` for consumer deduplication |
| `aggregate_type` | `VARCHAR(64)` | `NOT NULL` | e.g., `TRANSACTION`, `WALLET` |
| `aggregate_id` | `UUID` | `NOT NULL` | Entity ID |
| `event_type` | `VARCHAR(64)` | `NOT NULL` | e.g., `TRANSFER_COMPLETED` |
| `topic` | `VARCHAR(120)` | `NOT NULL` | Kafka topic name |
| `payload` | `JSONB` | `NOT NULL` | Event payload (no secrets/PII leaks) |
| `status` | `VARCHAR(16)` | `NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PUBLISHED','FAILED'))` | |
| `retry_count` | `SMALLINT` | `NOT NULL DEFAULT 0` | Backoff / dead-letter tracking |
| `next_attempt_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | Scheduled retry time |
| `published_at` | `TIMESTAMPTZ` | `NULL` | |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | |

#### `processed_events` *(Consumer Idempotency)*
- `event_id (UUID PK)`, `consumer_group (VARCHAR(100) NOT NULL)`, `processed_at (TIMESTAMPTZ NOT NULL DEFAULT now())`.

#### `notifications`
- `id (UUID PK)`, `user_id (UUID NOT NULL FK -> users(id))`, `event_id (UUID NULL UNIQUE)`, `type (DEPOSIT | TRANSFER | PAYMENT | REFUND | WALLET_STATUS | FRAUD_ALERT)`, `title (VARCHAR(160) NOT NULL)`, `message (VARCHAR(500) NOT NULL)`, `is_read (BOOLEAN NOT NULL DEFAULT false)`, `read_at (TIMESTAMPTZ NULL)`, `created_at (TIMESTAMPTZ NOT NULL DEFAULT now())`.

#### `audit_logs` *(Append-Only / Immutable)*
- `id (UUID PK)`, `actor_user_id (UUID NULL FK -> users(id))`, `actor_role (VARCHAR(20))`, `action (VARCHAR(80) NOT NULL)`, `target_type (VARCHAR(64) NOT NULL)`, `target_id (UUID NULL)`, `request_id (VARCHAR(64))`, `before_state (JSONB NULL)`, `after_state (JSONB NULL)`, `reason (VARCHAR(500))`, `ip_address (VARCHAR(45))`, `created_at (TIMESTAMPTZ NOT NULL DEFAULT now())`.
- Protected by `BEFORE UPDATE OR DELETE` trigger using `prevent_immutable_mutation()`.

---

## 5. Critical SQL Patterns & Locking Strategy

### 5.1 Canonical Wallet Lock Order (Deadlock Prevention — `ADR-005`)
Always sort wallet UUIDs ascending before acquiring row locks inside `@Transactional`:

```sql
SET LOCAL lock_timeout = '3s';

SELECT id, balance, status, version
FROM wallets
WHERE id IN (:firstWalletId, :secondWalletId)
ORDER BY id ASC
FOR UPDATE;
```
*(In Java, `firstWalletId.compareTo(secondWalletId) < 0` guarantees every concurrent `A → B` and `B → A` request locks rows in the exact same order.)*

### 5.2 Concurrent Refund Guard (`ADR-007`)
Lock the **original payment row** (and both wallets in canonical order):
```sql
SELECT id, amount, refunded_amount, status, source_wallet_id, target_wallet_id
FROM transactions
WHERE id = :originalTxId
FOR UPDATE;
```
Verify `refunded_amount + :requestedAmount <= amount`, increment `refunded_amount`, insert child `REFUND` transaction, and post compensating ledger entries — all atomically.

### 5.3 Outbox Relay Claim Query (Multi-Instance Safe — `ADR-009`)
```sql
SELECT id, topic, event_type, payload, retry_count
FROM outbox_events
WHERE status = 'PENDING' AND next_attempt_at <= now()
ORDER BY created_at ASC
LIMIT 50
FOR UPDATE SKIP LOCKED;
```

### 5.4 Ledger-Derived Wallet Balance (Reconciliation Query)
Under the **platform liability model** (`ADR-003`):
```sql
SELECT
    w.id AS wallet_id,
    w.balance AS stored_balance,
    COALESCE(SUM(CASE
        WHEN le.entry_type = 'CREDIT' THEN le.amount
        WHEN le.entry_type = 'DEBIT'  THEN -le.amount
    END), 0.00) AS ledger_balance
FROM wallets w
JOIN ledger_accounts la ON la.wallet_id = w.id
LEFT JOIN ledger_entries le ON le.ledger_account_id = la.id
GROUP BY w.id, w.balance
HAVING w.balance <> COALESCE(SUM(CASE
    WHEN le.entry_type = 'CREDIT' THEN le.amount
    WHEN le.entry_type = 'DEBIT'  THEN -le.amount
END), 0.00);
```
*(Returns **0 rows** when healthy!)*

---

## 6. Indexing Strategy

| Table | Index | Purpose |
|---|---|---|
| `users` | `UNIQUE (LOWER(email))`, `UNIQUE (mobile_number)` | Fast case-insensitive login & P2P lookup |
| `refresh_tokens` | `(token_family_id)`, `(user_id) WHERE revoked_at IS NULL` | Fast reuse revocation & active session lookup |
| `wallets` | `UNIQUE (wallet_code)`, `UNIQUE (user_id)` | O(1) lookup by user or public code |
| `transactions` | `(source_wallet_id, created_at DESC, id DESC)` | Wallet outgoing history & keyset/date filtering |
| `transactions` | `(target_wallet_id, created_at DESC, id DESC)` | Wallet incoming history |
| `transactions` | `(initiated_by_user_id, type, status, created_at DESC)` | **Rolling 24h daily limit & velocity checks** (`FR-14`) |
| `transactions` | `(parent_transaction_id) WHERE parent_transaction_id IS NOT NULL` | Refund/reversal lookups |
| `transactions` | `UNIQUE (external_provider, external_reference) WHERE external_reference IS NOT NULL` | Duplicate deposit callback prevention |
| `ledger_entries` | `(transaction_id)` | Per-tx balance assertion & receipt audit |
| `ledger_entries` | `(ledger_account_id, created_at DESC)` | Reconciliation & statement tracing |
| `idempotency_keys` | `UNIQUE (user_id, endpoint, idempotency_key)`, `(expires_at)` | Atomic duplicate gate & TTL cleanup |
| `outbox_events` | `(next_attempt_at, created_at) WHERE status = 'PENDING'` | Partial index — tiny & fast polling even with millions of published rows |
| `notifications` | `(user_id, is_read, created_at DESC)` | Unread inbox badge & paginated feed |
| `audit_logs` | `(target_type, target_id, created_at DESC)`, `(actor_user_id, created_at DESC)` | Admin investigation queries |

**Pagination Note:** Phase 2 starts with standard Spring Data `Pageable` offset pagination for simplicity; if history grows large, `(created_at DESC, id DESC)` indexes already support upgrading to **keyset/cursor pagination** (`O(log n)` vs `O(offset)`).
