-- Sprint F5: Homework management, Syllabus progress tracking, and configurable Rule-Based Early-Warning Alerts

CREATE TABLE IF NOT EXISTS homework_assignments (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id UUID REFERENCES batches(id) ON DELETE SET NULL,
    student_id UUID REFERENCES students(id) ON DELETE CASCADE,
    created_by_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    subject VARCHAR(120) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    due_date DATE NOT NULL,
    notify_parents BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_homework_assignments_tenant_due
    ON homework_assignments (tenant_id, due_date DESC);

CREATE TABLE IF NOT EXISTS homework_submissions (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    homework_id UUID NOT NULL REFERENCES homework_assignments(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL DEFAULT 'ASSIGNED'
        CHECK (status IN ('ASSIGNED', 'COMPLETED', 'PARTIALLY_COMPLETED', 'PENDING', 'OVERDUE')),
    tutor_remarks TEXT,
    completed_at TIMESTAMPTZ,
    last_notified_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_homework_submission UNIQUE (homework_id, student_id)
);

CREATE INDEX IF NOT EXISTS idx_homework_submissions_student
    ON homework_submissions (tenant_id, student_id, created_at DESC);

CREATE TABLE IF NOT EXISTS syllabus_entries (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id UUID NOT NULL REFERENCES batches(id) ON DELETE CASCADE,
    education_board VARCHAR(32) NOT NULL DEFAULT 'STATE_BOARD'
        CHECK (education_board IN ('STATE_BOARD', 'CBSE', 'ICSE', 'CUSTOM')),
    subject VARCHAR(120) NOT NULL,
    chapter_name VARCHAR(200) NOT NULL,
    topics TEXT,
    completion_pct INTEGER NOT NULL DEFAULT 0 CHECK (completion_pct >= 0 AND completion_pct <= 100),
    status VARCHAR(24) NOT NULL DEFAULT 'NOT_STARTED'
        CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED', 'REVISION')),
    completed_date DATE,
    revision_count INTEGER NOT NULL DEFAULT 0,
    last_revised_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_syllabus_entries_tenant_batch
    ON syllabus_entries (tenant_id, batch_id, subject);

CREATE TABLE IF NOT EXISTS early_warning_configs (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    continuous_absence_days INTEGER NOT NULL DEFAULT 3,
    repeated_late_count INTEGER NOT NULL DEFAULT 3,
    incomplete_homework_count INTEGER NOT NULL DEFAULT 3,
    marks_decline_pct INTEGER NOT NULL DEFAULT 15,
    lookback_days INTEGER NOT NULL DEFAULT 30,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_early_warning_config_tenant UNIQUE (tenant_id)
);
