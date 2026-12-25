-- =============================================================================
-- V2: Double-Entry Ledger & Transactions Core Schema (Phase 2)
-- Accounting Model: Platform Liability Perspective (ADR-003)
--   CREDIT to user/merchant wallet = increases balance
--   DEBIT  to user/merchant wallet = decreases balance
-- =============================================================================

CREATE TABLE ledger_accounts (
    id              UUID            NOT NULL DEFAULT gen_random_uuid(),
    account_code    VARCHAR(64)     NOT NULL,
    account_type    VARCHAR(32)     NOT NULL,
    wallet_id       UUID,
    currency        CHAR(3)         NOT NULL DEFAULT 'INR',
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_ledger_accounts PRIMARY KEY (id),
    CONSTRAINT uq_ledger_accounts_code UNIQUE (account_code),
    CONSTRAINT uq_ledger_accounts_wallet UNIQUE (wallet_id),
    CONSTRAINT fk_ledger_accounts_wallet FOREIGN KEY (wallet_id) REFERENCES wallets (id),
    CONSTRAINT ck_ledger_accounts_type CHECK (account_type IN ('USER_WALLET', 'MERCHANT_WALLET', 'SYSTEM_CLEARING')),
    CONSTRAINT ck_ledger_accounts_currency_inr CHECK (currency = 'INR'),
    CONSTRAINT ck_ledger_accounts_wallet_link CHECK (
        (account_type = 'SYSTEM_CLEARING' AND wallet_id IS NULL)
        OR (account_type IN ('USER_WALLET', 'MERCHANT_WALLET') AND wallet_id IS NOT NULL)
    )
);

-- Seed platform clearing accounts for simulated external inflows/outflows
INSERT INTO ledger_accounts (account_code, account_type, wallet_id, currency)
VALUES
    ('SYS_DEPOSIT_CLEARING', 'SYSTEM_CLEARING', NULL, 'INR'),
    ('SYS_WITHDRAWAL_CLEARING', 'SYSTEM_CLEARING', NULL, 'INR');

CREATE TABLE transactions (
    id                      UUID            NOT NULL DEFAULT gen_random_uuid(),
    reference               VARCHAR(40)     NOT NULL,
    type                    VARCHAR(32)     NOT NULL,
    status                  VARCHAR(24)     NOT NULL,
    amount                  NUMERIC(19, 2)  NOT NULL,
    refunded_amount         NUMERIC(19, 2)  NOT NULL DEFAULT 0.00,
    currency                CHAR(3)         NOT NULL DEFAULT 'INR',
    source_wallet_id        UUID,
    target_wallet_id        UUID,
    parent_transaction_id   UUID,
    payment_request_id      UUID,
    external_provider       VARCHAR(40),
    external_reference      VARCHAR(100),
    description             VARCHAR(255),
    failure_code            VARCHAR(64),
    failure_reason          VARCHAR(255),
    initiated_by_user_id    UUID            NOT NULL,
    completed_at            TIMESTAMPTZ,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_transactions PRIMARY KEY (id),
    CONSTRAINT uq_transactions_reference UNIQUE (reference),
    CONSTRAINT fk_transactions_source_wallet FOREIGN KEY (source_wallet_id) REFERENCES wallets (id),
    CONSTRAINT fk_transactions_target_wallet FOREIGN KEY (target_wallet_id) REFERENCES wallets (id),
    CONSTRAINT fk_transactions_parent FOREIGN KEY (parent_transaction_id) REFERENCES transactions (id),
    CONSTRAINT fk_transactions_initiated_by FOREIGN KEY (initiated_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_transactions_type CHECK (
        type IN ('DEPOSIT', 'WITHDRAWAL', 'P2P_TRANSFER', 'MERCHANT_PAYMENT', 'REFUND', 'REVERSAL')
    ),
    CONSTRAINT ck_transactions_status CHECK (
        status IN ('INITIATED', 'PROCESSING', 'PENDING_REVIEW', 'SUCCESS', 'FAILED', 'REVERSED')
    ),
    CONSTRAINT ck_transactions_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_transactions_refunded_range CHECK (refunded_amount >= 0 AND refunded_amount <= amount),
    CONSTRAINT ck_transactions_currency_inr CHECK (currency = 'INR'),
    CONSTRAINT ck_transactions_no_self_transfer CHECK (
        source_wallet_id IS NULL OR target_wallet_id IS NULL OR source_wallet_id <> target_wallet_id
    ),
    CONSTRAINT ck_transactions_parent_required CHECK (
        (type IN ('REFUND', 'REVERSAL') AND parent_transaction_id IS NOT NULL)
        OR type NOT IN ('REFUND', 'REVERSAL')
    )
);

-- History & filtering indexes (ready for offset or keyset pagination)
CREATE INDEX idx_tx_source_wallet_created ON transactions (source_wallet_id, created_at DESC, id DESC);
CREATE INDEX idx_tx_target_wallet_created ON transactions (target_wallet_id, created_at DESC, id DESC);
CREATE INDEX idx_tx_user_limit_window ON transactions (initiated_by_user_id, type, status, created_at DESC);
CREATE INDEX idx_tx_parent ON transactions (parent_transaction_id) WHERE parent_transaction_id IS NOT NULL;
CREATE UNIQUE INDEX uq_tx_external_ref ON transactions (external_provider, external_reference)
    WHERE external_reference IS NOT NULL;

CREATE TABLE ledger_entries (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    transaction_id      UUID            NOT NULL,
    ledger_account_id   UUID            NOT NULL,
    entry_type          VARCHAR(6)      NOT NULL,
    amount              NUMERIC(19, 2)  NOT NULL,
    currency            CHAR(3)         NOT NULL DEFAULT 'INR',
    balance_after       NUMERIC(19, 2),
    description         VARCHAR(255),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_ledger_entries PRIMARY KEY (id),
    CONSTRAINT fk_ledger_entries_tx FOREIGN KEY (transaction_id) REFERENCES transactions (id),
    CONSTRAINT fk_ledger_entries_account FOREIGN KEY (ledger_account_id) REFERENCES ledger_accounts (id),
    CONSTRAINT ck_ledger_entries_type CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_ledger_entries_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_ledger_entries_currency_inr CHECK (currency = 'INR')
);

CREATE INDEX idx_ledger_entries_tx ON ledger_entries (transaction_id);
CREATE INDEX idx_ledger_entries_account_created ON ledger_entries (ledger_account_id, created_at DESC);

-- Reusable immutability trigger (also attached to audit_logs in Phase 4)
CREATE OR REPLACE FUNCTION prevent_immutable_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Table % is append-only: % operations are forbidden', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_entries_immutable
BEFORE UPDATE OR DELETE ON ledger_entries
FOR EACH ROW EXECUTE FUNCTION prevent_immutable_mutation();
