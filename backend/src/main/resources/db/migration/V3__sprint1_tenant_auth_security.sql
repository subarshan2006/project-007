-- Sprint 1: Authentication, Session Management, Verification Tokens, and Centre Registration Details

ALTER TABLE tenants
    ADD COLUMN owner_name       VARCHAR(160) NOT NULL DEFAULT '',
    ADD COLUMN contact_email    VARCHAR(255),
    ADD COLUMN phone            VARCHAR(32),
    ADD COLUMN address          VARCHAR(500),
    ADD COLUMN normalized_name  VARCHAR(160),
    ADD COLUMN normalized_phone VARCHAR(32);

CREATE UNIQUE INDEX uq_tenants_code_lower
    ON tenants (LOWER(code));

CREATE UNIQUE INDEX uq_tenants_name_phone
    ON tenants (normalized_name, normalized_phone)
    WHERE normalized_name IS NOT NULL AND normalized_phone IS NOT NULL;

CREATE UNIQUE INDEX uq_users_email_lower
    ON users (LOWER(email));

CREATE TABLE auth_sessions (
    id                         UUID         PRIMARY KEY,
    tenant_id                  UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    user_id                    UUID         NOT NULL REFERENCES users(id)   ON DELETE CASCADE,
    refresh_token_hash         VARCHAR(128) NOT NULL UNIQUE,
    previous_refresh_token_hash VARCHAR(128),
    user_agent                 VARCHAR(255),
    ip_address                 VARCHAR(64),
    expires_at                 TIMESTAMPTZ  NOT NULL,
    last_used_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    revoked_at                 TIMESTAMPTZ,
    revocation_reason          VARCHAR(64),
    created_at                 TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_auth_sessions_user_active
    ON auth_sessions (user_id, revoked_at, expires_at);

CREATE INDEX idx_auth_sessions_tenant_user
    ON auth_sessions (tenant_id, user_id);

CREATE TABLE auth_tokens (
    id          UUID         PRIMARY KEY,
    user_id     UUID         NOT NULL REFERENCES users(id)   ON DELETE CASCADE,
    tenant_id   UUID         REFERENCES tenants(id) ON DELETE CASCADE,
    token_type  VARCHAR(32)  NOT NULL,
    token_hash  VARCHAR(128) NOT NULL UNIQUE,
    expires_at  TIMESTAMPTZ  NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_auth_tokens_user_type
    ON auth_tokens (user_id, token_type, consumed_at);
