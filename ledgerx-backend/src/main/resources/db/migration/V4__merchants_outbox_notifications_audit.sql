-- =============================================================================
-- V4: Merchants, Payment Requests, Fraud Alerts, Outbox, Notifications & Audit
-- =============================================================================

CREATE TABLE merchants (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    merchant_code       VARCHAR(32)     NOT NULL,
    user_id             UUID            NOT NULL,
    business_name       VARCHAR(160)    NOT NULL,
    business_category   VARCHAR(64)     NOT NULL,
    approval_status     VARCHAR(24)     NOT NULL DEFAULT 'PENDING_APPROVAL',
    approved_by_user_id UUID,
    approved_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_merchants PRIMARY KEY (id),
    CONSTRAINT uq_merchants_code UNIQUE (merchant_code),
    CONSTRAINT uq_merchants_user UNIQUE (user_id),
    CONSTRAINT fk_merchants_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_merchants_approved_by FOREIGN KEY (approved_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_merchants_approval_status CHECK (approval_status IN ('PENDING_APPROVAL', 'ACTIVE', 'SUSPENDED'))
);

CREATE TABLE payment_requests (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    request_code        VARCHAR(40)     NOT NULL,
    merchant_id         UUID            NOT NULL,
    qr_token            VARCHAR(64)     NOT NULL,
    amount              NUMERIC(19, 2),
    usage_mode          VARCHAR(16)     NOT NULL DEFAULT 'SINGLE_USE',
    status              VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    description         VARCHAR(255),
    expires_at          TIMESTAMPTZ     NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_payment_requests PRIMARY KEY (id),
    CONSTRAINT uq_payment_requests_code UNIQUE (request_code),
    CONSTRAINT uq_payment_requests_qr_token UNIQUE (qr_token),
    CONSTRAINT fk_payment_requests_merchant FOREIGN KEY (merchant_id) REFERENCES merchants (id),
    CONSTRAINT ck_payment_requests_amount_positive CHECK (amount IS NULL OR amount > 0),
    CONSTRAINT ck_payment_requests_usage_mode CHECK (usage_mode IN ('SINGLE_USE', 'MULTI_USE')),
    CONSTRAINT ck_payment_requests_status CHECK (status IN ('PENDING', 'PAID', 'EXPIRED', 'CANCELLED'))
);

CREATE INDEX idx_payment_requests_merchant_created ON payment_requests (merchant_id, created_at DESC);

ALTER TABLE transactions
    ADD CONSTRAINT fk_transactions_payment_request
    FOREIGN KEY (payment_request_id) REFERENCES payment_requests (id);

CREATE TABLE fraud_alerts (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    transaction_id      UUID            NOT NULL,
    fraud_rule_id       UUID            NOT NULL,
    severity            VARCHAR(16)     NOT NULL DEFAULT 'MEDIUM',
    review_status       VARCHAR(24)     NOT NULL DEFAULT 'PENDING_REVIEW',
    reviewed_by_user_id UUID,
    review_notes        VARCHAR(500),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    reviewed_at         TIMESTAMPTZ,

    CONSTRAINT pk_fraud_alerts PRIMARY KEY (id),
    CONSTRAINT fk_fraud_alerts_tx FOREIGN KEY (transaction_id) REFERENCES transactions (id),
    CONSTRAINT fk_fraud_alerts_rule FOREIGN KEY (fraud_rule_id) REFERENCES fraud_rules (id),
    CONSTRAINT fk_fraud_alerts_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_fraud_alerts_severity CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT ck_fraud_alerts_status CHECK (review_status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED'))
);

CREATE INDEX idx_fraud_alerts_pending ON fraud_alerts (review_status, created_at DESC)
    WHERE review_status = 'PENDING_REVIEW';

CREATE TABLE outbox_events (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    aggregate_type      VARCHAR(64)     NOT NULL,
    aggregate_id        UUID            NOT NULL,
    event_type          VARCHAR(64)     NOT NULL,
    topic               VARCHAR(120)    NOT NULL,
    payload             JSONB           NOT NULL,
    status              VARCHAR(16)     NOT NULL DEFAULT 'PENDING',
    retry_count         SMALLINT        NOT NULL DEFAULT 0,
    next_attempt_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),
    published_at        TIMESTAMPTZ,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_outbox_events PRIMARY KEY (id),
    CONSTRAINT ck_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

-- Partial index keeps outbox polling tiny even with millions of historical PUBLISHED rows
CREATE INDEX idx_outbox_pending ON outbox_events (next_attempt_at, created_at)
    WHERE status = 'PENDING';

CREATE TABLE processed_events (
    event_id            UUID            NOT NULL,
    consumer_group      VARCHAR(100)    NOT NULL,
    processed_at        TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_processed_events PRIMARY KEY (event_id)
);

CREATE TABLE notifications (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    user_id             UUID            NOT NULL,
    event_id            UUID,
    type                VARCHAR(32)     NOT NULL,
    title               VARCHAR(160)    NOT NULL,
    message             VARCHAR(500)    NOT NULL,
    is_read             BOOLEAN         NOT NULL DEFAULT false,
    read_at             TIMESTAMPTZ,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_notifications PRIMARY KEY (id),
    CONSTRAINT uq_notifications_event_user UNIQUE (event_id, user_id),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_notifications_type CHECK (
        type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'PAYMENT', 'REFUND', 'WALLET_STATUS', 'FRAUD_ALERT')
    )
);

CREATE INDEX idx_notifications_user_feed ON notifications (user_id, is_read, created_at DESC);

CREATE TABLE audit_logs (
    id                  UUID            NOT NULL DEFAULT gen_random_uuid(),
    actor_user_id       UUID,
    actor_role          VARCHAR(20),
    action              VARCHAR(80)     NOT NULL,
    target_type         VARCHAR(64)     NOT NULL,
    target_id           UUID,
    request_id          VARCHAR(64),
    before_state        JSONB,
    after_state         JSONB,
    reason              VARCHAR(500),
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_audit_logs PRIMARY KEY (id),
    CONSTRAINT fk_audit_logs_actor FOREIGN KEY (actor_user_id) REFERENCES users (id)
);

CREATE INDEX idx_audit_logs_target ON audit_logs (target_type, target_id, created_at DESC);
CREATE INDEX idx_audit_logs_actor ON audit_logs (actor_user_id, created_at DESC);

-- Reuse immutable trigger from V2 so audit_logs is strictly append-only
CREATE TRIGGER trg_audit_logs_immutable
BEFORE UPDATE OR DELETE ON audit_logs
FOR EACH ROW EXECUTE FUNCTION prevent_immutable_mutation();
