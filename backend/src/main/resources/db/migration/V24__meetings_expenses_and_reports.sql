-- Sprint F7: Parent Meetings, Staff Meeting Slots, Centre Expenses/Salaries, and Branded Monthly Student Reports

CREATE TABLE IF NOT EXISTS parent_meetings (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    guardian_id UUID REFERENCES guardians(id) ON DELETE SET NULL,
    tutor_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    requested_by VARCHAR(16) NOT NULL DEFAULT 'STAFF' CHECK (requested_by IN ('PARENT', 'STAFF')),
    scheduled_date DATE NOT NULL,
    start_time VARCHAR(5) NOT NULL,
    end_time VARCHAR(5) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'REQUESTED'
        CHECK (status IN ('REQUESTED', 'APPROVED', 'RESCHEDULED', 'REJECTED', 'COMPLETED')),
    agenda TEXT,
    private_notes TEXT,
    reminder_sent_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_parent_meetings_tenant_date
    ON parent_meetings (tenant_id, scheduled_date DESC);

CREATE TABLE IF NOT EXISTS staff_meeting_slots (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    tutor_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    day_of_week VARCHAR(16) NOT NULL,
    start_time VARCHAR(5) NOT NULL,
    end_time VARCHAR(5) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS centre_expenses (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    category VARCHAR(24) NOT NULL CHECK (category IN ('SALARY', 'RENT', 'UTILITIES', 'MATERIALS', 'MAINTENANCE', 'OTHER')),
    title VARCHAR(200) NOT NULL,
    amount NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
    expense_date DATE NOT NULL,
    staff_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    notes TEXT,
    created_by_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_centre_expenses_tenant_date
    ON centre_expenses (tenant_id, expense_date DESC);

CREATE TABLE IF NOT EXISTS monthly_student_reports (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    reporting_month VARCHAR(7) NOT NULL,
    preferred_language VARCHAR(16) NOT NULL DEFAULT 'en',
    tutor_remarks TEXT,
    next_month_goals TEXT,
    attendance_percentage NUMERIC(5, 2) NOT NULL DEFAULT 0,
    total_sums INTEGER NOT NULL DEFAULT 0,
    total_questions INTEGER NOT NULL DEFAULT 0,
    total_chapters INTEGER NOT NULL DEFAULT 0,
    delivery_status VARCHAR(24) NOT NULL DEFAULT 'GENERATED'
        CHECK (delivery_status IN ('GENERATED', 'QUEUED', 'SENT', 'FAILED')),
    notification_id UUID,
    generated_by_user_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_monthly_student_report UNIQUE (tenant_id, student_id, reporting_month)
);
