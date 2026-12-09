-- Sprint 8: Branded Reports, Point-in-Time Snapshot Export Jobs & Generated Artifacts

CREATE TABLE report_jobs (
    id                   UUID         PRIMARY KEY,
    tenant_id            UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    requested_by_user_id UUID         REFERENCES users(id),
    report_type          VARCHAR(48)  NOT NULL CHECK (report_type IN ('DAILY_ATTENDANCE', 'MONTHLY_ATTENDANCE', 'FINANCE', 'CENTRE_ADMIN', 'STUDENT_REPORT')),
    export_format        VARCHAR(16)  NOT NULL CHECK (export_format IN ('PDF', 'XLSX', 'CSV')),
    scope                VARCHAR(24)  NOT NULL CHECK (scope IN ('ALL', 'ASSIGNED')),
    parameters           JSONB        NOT NULL DEFAULT '{}'::jsonb,
    snapshot_payload     JSONB,
    status               VARCHAR(24)  NOT NULL CHECK (status IN ('QUEUED', 'PROCESSING', 'COMPLETED', 'FAILED')),
    error_message        VARCHAR(500),
    row_count            INTEGER      NOT NULL DEFAULT 0,
    started_at           TIMESTAMPTZ,
    completed_at         TIMESTAMPTZ,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_report_jobs_tenant_id UNIQUE (tenant_id, id)
);

CREATE INDEX idx_report_jobs_tenant_created
    ON report_jobs (tenant_id, created_at DESC);

CREATE TABLE generated_reports (
    id              UUID         PRIMARY KEY,
    tenant_id       UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    report_job_id   UUID         NOT NULL,
    report_type     VARCHAR(48)  NOT NULL,
    export_format   VARCHAR(16)  NOT NULL,
    file_name       VARCHAR(180) NOT NULL,
    content_type    VARCHAR(128) NOT NULL,
    byte_size       BIGINT       NOT NULL,
    checksum_sha256 VARCHAR(64)  NOT NULL,
    content_bytes   BYTEA        NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_gen_reports_job FOREIGN KEY (tenant_id, report_job_id)
        REFERENCES report_jobs(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_generated_reports_job UNIQUE (report_job_id)
);

CREATE INDEX idx_generated_reports_tenant_created
    ON generated_reports (tenant_id, created_at DESC);
