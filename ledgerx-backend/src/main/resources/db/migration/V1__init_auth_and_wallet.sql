-- =============================================================================
-- V1: Auth, User, and Wallet Core Schema (Phase 1)
-- Conventions: UUID PKs, TIMESTAMPTZ (UTC), NUMERIC(19,2) INR, VARCHAR + CHECK
-- =============================================================================

CREATE TABLE users (
    id                      UUID            NOT NULL DEFAULT gen_random_uuid(),
    email                   VARCHAR(255)    NOT NULL,
    mobile_number           VARCHAR(15)     NOT NULL,
    full_name               VARCHAR(120)    NOT NULL,
    password_hash           VARCHAR(255)    NOT NULL,
    role                    VARCHAR(20)     NOT NULL,
    status                  VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    failed_login_attempts   SMALLINT        NOT NULL DEFAULT 0,
    locked_until            TIMESTAMPTZ,
    created_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_users PRIMARY KEY (id),
    CONSTRAINT uq_users_mobile_number UNIQUE (mobile_number),
    CONSTRAINT ck_users_role CHECK (role IN ('CUSTOMER', 'MERCHANT', 'ADMIN')),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'LOCKED', 'CLOSED')),
    CONSTRAINT ck_users_failed_attempts_non_negative CHECK (failed_login_attempts >= 0)
);

-- Case-insensitive email uniqueness (prevents Alice@x.com vs alice@x.com duplicates)
CREATE UNIQUE INDEX uq_users_email_lower ON users (LOWER(email));

CREATE TABLE refresh_tokens (
    id                UUID          NOT NULL DEFAULT gen_random_uuid(),
    user_id           UUID          NOT NULL,
    token_family_id   UUID          NOT NULL,
    token_hash        CHAR(64)      NOT NULL,
    expires_at        TIMESTAMPTZ   NOT NULL,
    revoked_at        TIMESTAMPTZ,
    replaced_by_id    UUID,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT pk_refresh_tokens PRIMARY KEY (id),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_refresh_tokens_replaced_by FOREIGN KEY (replaced_by_id) REFERENCES refresh_tokens (id),
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (token_family_id);
CREATE INDEX idx_refresh_tokens_active_user ON refresh_tokens (user_id) WHERE revoked_at IS NULL;

CREATE TABLE password_reset_tokens (
    id          UUID          NOT NULL DEFAULT gen_random_uuid(),
    user_id     UUID          NOT NULL,
    token_hash  CHAR(64)      NOT NULL,
    expires_at  TIMESTAMPTZ   NOT NULL,
    used_at     TIMESTAMPTZ,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT pk_password_reset_tokens PRIMARY KEY (id),
    CONSTRAINT fk_password_reset_tokens_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uq_password_reset_tokens_hash UNIQUE (token_hash)
);

CREATE TABLE wallets (
    id             UUID            NOT NULL DEFAULT gen_random_uuid(),
    wallet_code    VARCHAR(32)     NOT NULL,
    user_id        UUID            NOT NULL,
    currency       CHAR(3)         NOT NULL DEFAULT 'INR',
    balance        NUMERIC(19, 2)  NOT NULL DEFAULT 0.00,
    status         VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    version        BIGINT          NOT NULL DEFAULT 0,
    frozen_reason  VARCHAR(255),
    created_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_wallets PRIMARY KEY (id),
    CONSTRAINT fk_wallets_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uq_wallets_code UNIQUE (wallet_code),
    CONSTRAINT uq_wallets_user UNIQUE (user_id),
    CONSTRAINT ck_wallets_currency_inr CHECK (currency = 'INR'),
    CONSTRAINT ck_wallets_balance_non_negative CHECK (balance >= 0),
    CONSTRAINT ck_wallets_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    CONSTRAINT ck_wallets_version_non_negative CHECK (version >= 0)
);
