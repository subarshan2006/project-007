-- Sprint 6: WhatsApp Business Cloud API Templates, Durable Notifications Queue, Delivery Attempts & Webhooks

CREATE TABLE notification_templates (
    id                     UUID          PRIMARY KEY,
    tenant_id              UUID          NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    code                   VARCHAR(96)   NOT NULL,
    name                   VARCHAR(160)  NOT NULL,
    provider_template_name VARCHAR(160)  NOT NULL,
    language_code          VARCHAR(16)   NOT NULL DEFAULT 'en',
    event_type             VARCHAR(96)   NOT NULL,
    body_template          VARCHAR(1000) NOT NULL,
    approval_status        VARCHAR(32)   NOT NULL CHECK (approval_status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED')),
    active                 BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_notif_templates_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_notif_templates_tenant_code_lang UNIQUE (tenant_id, code, language_code)
);

CREATE INDEX idx_notif_templates_tenant_event
    ON notification_templates (tenant_id, event_type, active, approval_status);

CREATE TABLE notifications (
    id                     UUID         PRIMARY KEY,
    tenant_id              UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    template_id            UUID,
    student_id             UUID         NOT NULL,
    guardian_id            UUID,
    attendance_record_id   UUID,
    class_session_id       UUID,
    source_outbox_event_id UUID,
    channel                VARCHAR(24)  NOT NULL DEFAULT 'WHATSAPP',
    event_type             VARCHAR(96)  NOT NULL,
    recipient_phone        VARCHAR(32),
    template_name          VARCHAR(160),
    language_code          VARCHAR(16)  NOT NULL DEFAULT 'en',
    template_params        JSONB        NOT NULL DEFAULT '[]'::jsonb,
    rendered_message       TEXT,
    status                 VARCHAR(24)  NOT NULL CHECK (status IN ('PENDING', 'QUEUED', 'SENT', 'DELIVERED', 'READ', 'FAILED', 'CANCELLED')),
    failure_code           VARCHAR(64),
    failure_reason         VARCHAR(500),
    retry_count            INTEGER      NOT NULL DEFAULT 0,
    max_retries            INTEGER      NOT NULL DEFAULT 3,
    next_attempt_at        TIMESTAMPTZ,
    provider_message_id    VARCHAR(192),
    sent_at                TIMESTAMPTZ,
    delivered_at           TIMESTAMPTZ,
    read_at                TIMESTAMPTZ,
    cancelled_at           TIMESTAMPTZ,
    version                BIGINT       NOT NULL DEFAULT 0,
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_notifications_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_notif_template FOREIGN KEY (tenant_id, template_id)
        REFERENCES notification_templates(tenant_id, id) ON DELETE SET NULL,
    CONSTRAINT fk_notif_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_notif_guardian FOREIGN KEY (tenant_id, guardian_id)
        REFERENCES guardians(tenant_id, id) ON DELETE SET NULL
);

CREATE UNIQUE INDEX uq_notifications_outbox_event_guardian
    ON notifications (source_outbox_event_id, guardian_id)
    WHERE source_outbox_event_id IS NOT NULL AND guardian_id IS NOT NULL;

CREATE UNIQUE INDEX uq_notifications_outbox_event_no_guardian
    ON notifications (source_outbox_event_id)
    WHERE source_outbox_event_id IS NOT NULL AND guardian_id IS NULL;

CREATE UNIQUE INDEX uq_notifications_provider_message_id
    ON notifications (provider_message_id)
    WHERE provider_message_id IS NOT NULL;

CREATE INDEX idx_notifications_tenant_status_created
    ON notifications (tenant_id, status, created_at DESC);

CREATE INDEX idx_notifications_dispatch_queue
    ON notifications (status, next_attempt_at)
    WHERE status IN ('PENDING', 'QUEUED');

CREATE INDEX idx_notifications_tenant_student
    ON notifications (tenant_id, student_id, created_at DESC);

CREATE INDEX idx_notifications_tenant_attendance
    ON notifications (tenant_id, attendance_record_id);

CREATE TABLE notification_attempts (
    id                  UUID         PRIMARY KEY,
    tenant_id           UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    notification_id     UUID         NOT NULL,
    attempt_number      INTEGER      NOT NULL,
    provider_name       VARCHAR(64)  NOT NULL DEFAULT 'WHATSAPP_CLOUD_API',
    outcome             VARCHAR(32)  NOT NULL CHECK (outcome IN ('QUEUED', 'ACCEPTED', 'TRANSIENT_FAILURE', 'PERMANENT_FAILURE')),
    http_status         INTEGER,
    provider_message_id VARCHAR(192),
    error_code          VARCHAR(64),
    error_message       VARCHAR(500),
    attempted_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_notif_attempts_notification FOREIGN KEY (tenant_id, notification_id)
        REFERENCES notifications(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_notif_attempts_notification
    ON notification_attempts (tenant_id, notification_id, attempt_number DESC);

CREATE TABLE webhook_events (
    id                  UUID         PRIMARY KEY,
    provider            VARCHAR(64)  NOT NULL DEFAULT 'WHATSAPP_CLOUD_API',
    provider_event_key  VARCHAR(255) NOT NULL,
    provider_message_id VARCHAR(192),
    event_status        VARCHAR(32),
    signature_valid     BOOLEAN      NOT NULL DEFAULT TRUE,
    raw_payload         JSONB        NOT NULL,
    processed           BOOLEAN      NOT NULL DEFAULT FALSE,
    processed_at        TIMESTAMPTZ,
    error_message       VARCHAR(500),
    received_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_webhook_events_provider_key UNIQUE (provider, provider_event_key)
);

CREATE INDEX idx_webhook_events_message_id
    ON webhook_events (provider_message_id);
