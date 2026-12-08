-- Sprint 4: Granular Per-User Permission Overrides & Admin/Tutor Mode Support

CREATE TABLE user_permission_overrides (
    id                 UUID        PRIMARY KEY,
    tenant_id          UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    user_id            UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    permission_id      UUID        NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    effect             VARCHAR(16) NOT NULL CHECK (effect IN ('GRANT', 'REVOKE')),
    granted_by_user_id UUID        REFERENCES users(id) ON DELETE SET NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_user_perm_overrides_tenant_user_perm UNIQUE (tenant_id, user_id, permission_id),
    CONSTRAINT fk_user_perm_overrides_membership FOREIGN KEY (tenant_id, user_id)
        REFERENCES tenant_memberships(tenant_id, user_id) ON DELETE CASCADE
);

CREATE INDEX idx_user_perm_overrides_tenant_user
    ON user_permission_overrides (tenant_id, user_id);
