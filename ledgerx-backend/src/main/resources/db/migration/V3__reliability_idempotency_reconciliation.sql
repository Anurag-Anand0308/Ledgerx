-- =============================================================================
-- V3: Financial Reliability — Idempotency, Fraud Rules & Reconciliation (Phase 3)
-- =============================================================================

CREATE TABLE idempotency_keys (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    user_id             UUID            NOT NULL,
    endpoint            VARCHAR(120)    NOT NULL,
    idempotency_key     VARCHAR(128)    NOT NULL,
    request_hash        CHAR(64)        NOT NULL,
    status              VARCHAR(16)     NOT NULL,
    response_status     SMALLINT,
    response_content_type VARCHAR(80),
    response_body       JSONB,
    transaction_ref     VARCHAR(40),
    expires_at          TIMESTAMPTZ     NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_idempotency_keys PRIMARY KEY (id),
    CONSTRAINT fk_idempotency_keys_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uq_idempotency_scope UNIQUE (user_id, endpoint, idempotency_key),
    CONSTRAINT ck_idempotency_status CHECK (status IN ('IN_PROGRESS', 'COMPLETED'))
);

CREATE INDEX idx_idempotency_expires_at ON idempotency_keys (expires_at);

CREATE TABLE fraud_rules (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    rule_code           VARCHAR(64)     NOT NULL,
    rule_type           VARCHAR(32)     NOT NULL,
    applies_to_tx_type  VARCHAR(32),
    threshold_amount    NUMERIC(19, 2),
    threshold_count     INT,
    window_minutes      INT,
    action              VARCHAR(20)     NOT NULL,
    enabled             BOOLEAN         NOT NULL DEFAULT true,
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_fraud_rules PRIMARY KEY (id),
    CONSTRAINT uq_fraud_rules_code UNIQUE (rule_code),
    CONSTRAINT ck_fraud_rules_type CHECK (
        rule_type IN ('MIN_SINGLE_TX', 'MAX_SINGLE_TX', 'DAILY_AMOUNT_LIMIT', 'VELOCITY_COUNT')
    ),
    CONSTRAINT ck_fraud_rules_action CHECK (action IN ('HARD_BLOCK', 'HOLD_REVIEW'))
);

-- Seed conservative default INR limits (configurable by ADMIN in Phase 4)
INSERT INTO fraud_rules (rule_code, rule_type, applies_to_tx_type, threshold_amount, threshold_count, window_minutes, action, enabled)
VALUES
    ('MIN_TX_AMOUNT',       'MIN_SINGLE_TX',      NULL, 1.00,      NULL, NULL, 'HARD_BLOCK', true),
    ('MAX_TX_AMOUNT',       'MAX_SINGLE_TX',      NULL, 50000.00,  NULL, NULL, 'HARD_BLOCK', true),
    ('DAILY_OUTGOING_CAP',  'DAILY_AMOUNT_LIMIT', NULL, 100000.00, NULL, 1440, 'HARD_BLOCK', true);

CREATE TABLE reconciliation_runs (
    id                      UUID            NOT NULL DEFAULT gen_random_uuid(),
    run_type                VARCHAR(20)     NOT NULL,
    status                  VARCHAR(24)     NOT NULL,
    wallets_checked         INT             NOT NULL DEFAULT 0,
    discrepancies_found     INT             NOT NULL DEFAULT 0,
    global_debit_total      NUMERIC(19, 2)  NOT NULL DEFAULT 0.00,
    global_credit_total     NUMERIC(19, 2)  NOT NULL DEFAULT 0.00,
    triggered_by_user_id    UUID,
    started_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),
    completed_at            TIMESTAMPTZ,

    CONSTRAINT pk_reconciliation_runs PRIMARY KEY (id),
    CONSTRAINT fk_reconciliation_triggered_by FOREIGN KEY (triggered_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_reconciliation_run_type CHECK (run_type IN ('SCHEDULED', 'MANUAL')),
    CONSTRAINT ck_reconciliation_status CHECK (status IN ('RUNNING', 'MATCHED', 'DISCREPANCY_FOUND', 'FAILED'))
);

CREATE TABLE reconciliation_discrepancies (
    id                      UUID            NOT NULL DEFAULT gen_random_uuid(),
    run_id                  UUID            NOT NULL,
    discrepancy_type        VARCHAR(40)     NOT NULL,
    wallet_id               UUID,
    transaction_id          UUID,
    stored_value            NUMERIC(19, 2)  NOT NULL,
    ledger_derived_value    NUMERIC(19, 2)  NOT NULL,
    delta                   NUMERIC(19, 2)  NOT NULL,
    resolution_status       VARCHAR(24)     NOT NULL DEFAULT 'OPEN',
    resolution_notes        VARCHAR(500),
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_reconciliation_discrepancies PRIMARY KEY (id),
    CONSTRAINT fk_disc_run FOREIGN KEY (run_id) REFERENCES reconciliation_runs (id),
    CONSTRAINT fk_disc_wallet FOREIGN KEY (wallet_id) REFERENCES wallets (id),
    CONSTRAINT fk_disc_tx FOREIGN KEY (transaction_id) REFERENCES transactions (id),
    CONSTRAINT ck_disc_type CHECK (
        discrepancy_type IN ('WALLET_LEDGER_MISMATCH', 'GLOBAL_UNBALANCED', 'REFUND_SUM_MISMATCH', 'NEGATIVE_BALANCE')
    ),
    CONSTRAINT ck_disc_resolution CHECK (resolution_status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED'))
);
