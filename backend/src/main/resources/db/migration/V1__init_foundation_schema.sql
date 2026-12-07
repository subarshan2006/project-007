-- Sprint 0 Foundation Schema
-- Multi-tenant baseline: tenant, settings, identity/RBAC, memberships, audit & reliability tables.

CREATE TABLE tenants (
    id          UUID PRIMARY KEY,
    code        VARCHAR(64)  NOT NULL UNIQUE,
    name        VARCHAR(160) NOT NULL,
    status      VARCHAR(32)  NOT NULL,
    timezone    VARCHAR(64)  NOT NULL DEFAULT 'UTC',
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE tenant_settings (
    id                     UUID PRIMARY KEY,
    tenant_id              UUID         NOT NULL UNIQUE REFERENCES tenants(id) ON DELETE CASCADE,
    currency_code          VARCHAR(10)  NOT NULL DEFAULT 'INR',
    attendance_late_policy VARCHAR(40)  NOT NULL DEFAULT 'COUNT_AS_PRESENT',
    billing_mode           VARCHAR(40)  NOT NULL DEFAULT 'PER_BATCH',
    whatsapp_enabled       BOOLEAN      NOT NULL DEFAULT FALSE,
    extra_config           JSONB        NOT NULL DEFAULT '{}'::jsonb,
    updated_at             TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE users (
    id             UUID PRIMARY KEY,
    email          VARCHAR(255) NOT NULL UNIQUE,
    full_name      VARCHAR(160) NOT NULL,
    phone          VARCHAR(32),
    password_hash  VARCHAR(255) NOT NULL,
    status         VARCHAR(32)  NOT NULL,
    email_verified BOOLEAN      NOT NULL DEFAULT FALSE,
    last_login_at  TIMESTAMPTZ,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE tenant_memberships (
    id         UUID PRIMARY KEY,
    tenant_id  UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    user_id    UUID        NOT NULL REFERENCES users(id)   ON DELETE CASCADE,
    status     VARCHAR(32) NOT NULL,
    is_owner   BOOLEAN     NOT NULL DEFAULT FALSE,
    joined_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_tenant_membership UNIQUE (tenant_id, user_id)
);

CREATE INDEX idx_tenant_memberships_user ON tenant_memberships(user_id);

CREATE TABLE roles (
    id        UUID PRIMARY KEY,
    code      VARCHAR(64)  NOT NULL UNIQUE,
    name      VARCHAR(120) NOT NULL,
    is_system BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE permissions (
    id               UUID PRIMARY KEY,
    code             VARCHAR(96)  NOT NULL UNIQUE,
    permission_group VARCHAR(48)  NOT NULL,
    description      VARCHAR(255) NOT NULL
);

CREATE TABLE role_permissions (
    role_id       UUID NOT NULL REFERENCES roles(id)       ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE user_roles (
    id          UUID PRIMARY KEY,
    tenant_id   UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    user_id     UUID        NOT NULL REFERENCES users(id)   ON DELETE CASCADE,
    role_id     UUID        NOT NULL REFERENCES roles(id)   ON DELETE CASCADE,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_user_roles_tenant_user_role UNIQUE (tenant_id, user_id, role_id)
);

CREATE INDEX idx_user_roles_tenant_user ON user_roles(tenant_id, user_id);

CREATE TABLE audit_logs (
    id             UUID PRIMARY KEY,
    tenant_id      UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    actor_user_id  UUID        REFERENCES users(id) ON DELETE SET NULL,
    action         VARCHAR(96) NOT NULL,
    entity_type    VARCHAR(96) NOT NULL,
    entity_id      VARCHAR(96) NOT NULL,
    before_state   JSONB,
    after_state    JSONB,
    correlation_id VARCHAR(64),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_logs_tenant_created ON audit_logs(tenant_id, created_at DESC);

CREATE TABLE idempotency_records (
    id              UUID PRIMARY KEY,
    tenant_id       UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    operation       VARCHAR(96)  NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(128) NOT NULL,
    response_status INTEGER,
    response_body   JSONB,
    expires_at      TIMESTAMPTZ  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_idempotency_tenant_op_key UNIQUE (tenant_id, operation, idempotency_key)
);

CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    tenant_id       UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    aggregate_type  VARCHAR(64) NOT NULL,
    aggregate_id    VARCHAR(96) NOT NULL,
    event_type      VARCHAR(96) NOT NULL,
    payload         JSONB       NOT NULL,
    status          VARCHAR(32) NOT NULL,
    retry_count     INTEGER     NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_outbox_events_dispatch ON outbox_events(status, next_attempt_at);
CREATE INDEX idx_outbox_events_tenant   ON outbox_events(tenant_id, created_at DESC);

CREATE TABLE background_job_logs (
    id            UUID PRIMARY KEY,
    tenant_id     UUID        REFERENCES tenants(id) ON DELETE SET NULL,
    job_name      VARCHAR(96) NOT NULL,
    status        VARCHAR(32) NOT NULL,
    started_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at   TIMESTAMPTZ,
    summary       TEXT,
    error_message TEXT
);

CREATE INDEX idx_background_job_logs_name ON background_job_logs(job_name, started_at DESC);
