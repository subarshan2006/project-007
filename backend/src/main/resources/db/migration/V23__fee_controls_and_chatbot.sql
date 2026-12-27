-- Sprint F6: Fee reminder schedule controls (quiet hours, max reminders, pause/extend) + Parent WhatsApp Chatbot & Leave Requests

ALTER TABLE fee_invoices
    ADD COLUMN IF NOT EXISTS reminders_paused BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS reminder_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS reminder_pause_reason VARCHAR(300);

CREATE TABLE IF NOT EXISTS fee_reminder_configs (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    reminders_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    upcoming_days_before INTEGER NOT NULL DEFAULT 2,
    overdue_repeat_days INTEGER NOT NULL DEFAULT 2,
    max_reminders_per_invoice INTEGER NOT NULL DEFAULT 6,
    quiet_hours_start VARCHAR(5) NOT NULL DEFAULT '21:00',
    quiet_hours_end VARCHAR(5) NOT NULL DEFAULT '08:00',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_fee_reminder_cfg_tenant UNIQUE (tenant_id)
);

CREATE TABLE IF NOT EXISTS chatbot_sessions (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    guardian_id UUID NOT NULL REFERENCES guardians(id) ON DELETE CASCADE,
    guardian_phone VARCHAR(32) NOT NULL,
    selected_student_id UUID REFERENCES students(id) ON DELETE SET NULL,
    state VARCHAR(32) NOT NULL DEFAULT 'MENU',
    last_command VARCHAR(64),
    handover_open BOOLEAN NOT NULL DEFAULT FALSE,
    handover_note TEXT,
    handover_resolved_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    handover_resolved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_chatbot_session_tenant_guardian UNIQUE (tenant_id, guardian_id)
);

CREATE TABLE IF NOT EXISTS student_leave_requests (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id UUID NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    guardian_id UUID REFERENCES guardians(id) ON DELETE SET NULL,
    leave_date DATE NOT NULL,
    reason TEXT,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    reviewed_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_chatbot_sessions_handover
    ON chatbot_sessions (tenant_id, handover_open, updated_at DESC);
