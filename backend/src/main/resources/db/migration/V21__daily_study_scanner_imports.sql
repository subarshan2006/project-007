-- Sprint F4: Scanner import SHA-256 tracking for duplicate document detection & audit without storing sensitive photos permanently

CREATE TABLE IF NOT EXISTS daily_study_imports (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id UUID REFERENCES batches(id) ON DELETE SET NULL,
    uploaded_by_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    file_sha256 VARCHAR(64) NOT NULL,
    file_name VARCHAR(255),
    mime_type VARCHAR(100) NOT NULL,
    file_size_bytes BIGINT NOT NULL,
    page_number INTEGER NOT NULL DEFAULT 1,
    extraction_mode VARCHAR(32) NOT NULL,
    extracted_rows_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_daily_study_imports_tenant_hash
    ON daily_study_imports (tenant_id, file_sha256, created_at DESC);
