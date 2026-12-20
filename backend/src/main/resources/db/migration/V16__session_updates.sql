-- End-of-Session Updates (Batch-wise, Per-Student, and Image Sheet OCR) with Tamil/English Parent Delivery

CREATE TABLE session_updates (
    id                 UUID         PRIMARY KEY,
    tenant_id          UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id           UUID,
    class_session_id   UUID,
    created_by_user_id UUID         NOT NULL REFERENCES users(id),
    update_date        DATE         NOT NULL,
    mode               VARCHAR(24)  NOT NULL CHECK (mode IN ('BATCH_WISE', 'STUDENT_WISE', 'IMAGE_SHEET')),
    default_topics     VARCHAR(500),
    default_summary    TEXT,
    homework           TEXT,
    tamil_topics       VARCHAR(500),
    tamil_summary      TEXT,
    status             VARCHAR(32)  NOT NULL CHECK (status IN ('DRAFT', 'DISPATCHED', 'PARTIALLY_DISPATCHED')),
    sent_count         INTEGER      NOT NULL DEFAULT 0,
    failed_count       INTEGER      NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_session_updates_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_session_updates_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id) ON DELETE SET NULL,
    CONSTRAINT fk_session_updates_session FOREIGN KEY (tenant_id, class_session_id)
        REFERENCES class_sessions(tenant_id, id) ON DELETE SET NULL
);

CREATE INDEX idx_session_updates_tenant_date
    ON session_updates (tenant_id, update_date DESC, created_at DESC);

CREATE TABLE session_update_entries (
    id                     UUID          PRIMARY KEY,
    tenant_id              UUID          NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    session_update_id      UUID          NOT NULL,
    student_id             UUID          NOT NULL,
    extracted_student_name VARCHAR(160),
    topics                 VARCHAR(500)  NOT NULL,
    session_covered        TEXT          NOT NULL,
    homework               TEXT,
    tamil_topics           VARCHAR(500),
    tamil_session_covered  TEXT,
    confidence_score       NUMERIC(4, 2),
    delivery_status        VARCHAR(24)   NOT NULL CHECK (delivery_status IN ('PENDING', 'QUEUED', 'SENT', 'FAILED', 'SKIPPED')),
    notification_id        UUID,
    failure_reason         VARCHAR(500),
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_sue_update FOREIGN KEY (tenant_id, session_update_id)
        REFERENCES session_updates(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_sue_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_session_update_entries_update
    ON session_update_entries (tenant_id, session_update_id, created_at ASC);

CREATE INDEX idx_session_update_entries_student
    ON session_update_entries (tenant_id, student_id, created_at DESC);
