-- Sprint 9: Academic Progress, Tutor Remarks, Guardrailed AI Summaries, Announcements & Multi-Category Reminders

CREATE TABLE subjects (
    id         UUID        PRIMARY KEY,
    tenant_id  UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    code       VARCHAR(32),
    name       VARCHAR(80) NOT NULL,
    active     BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_subjects_tenant_id UNIQUE (tenant_id, id)
);

CREATE UNIQUE INDEX uq_subjects_tenant_name_lower
    ON subjects (tenant_id, LOWER(name));

CREATE TABLE tests (
    id                 UUID          PRIMARY KEY,
    tenant_id          UUID          NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id           UUID          NOT NULL,
    subject_id         UUID,
    subject_name       VARCHAR(80)   NOT NULL,
    title              VARCHAR(120)  NOT NULL,
    test_date          DATE          NOT NULL,
    max_marks          NUMERIC(8,2)  NOT NULL CHECK (max_marks > 0),
    passing_marks      NUMERIC(8,2)  NOT NULL DEFAULT 0 CHECK (passing_marks >= 0),
    grading_policy     VARCHAR(24)   NOT NULL CHECK (grading_policy IN ('PERCENTAGE', 'PASS_FAIL', 'GRADE_BANDS')),
    status             VARCHAR(24)   NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED', 'CANCELLED')),
    assigned_tutor_id  UUID,
    created_by_user_id UUID          REFERENCES users(id),
    published_at       TIMESTAMPTZ,
    cancelled_at       TIMESTAMPTZ,
    cancel_reason      VARCHAR(300),
    version            INTEGER       NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_tests_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_tests_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_tests_subject FOREIGN KEY (tenant_id, subject_id)
        REFERENCES subjects(tenant_id, id) ON DELETE SET NULL
);

CREATE INDEX idx_tests_tenant_batch_date
    ON tests (tenant_id, batch_id, test_date DESC);

CREATE TABLE test_results (
    id                         UUID         PRIMARY KEY,
    tenant_id                  UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    test_id                    UUID         NOT NULL,
    student_id                 UUID         NOT NULL,
    attendance_status          VARCHAR(16)  NOT NULL CHECK (attendance_status IN ('APPEARED', 'ABSENT', 'EXEMPT')),
    marks_obtained             NUMERIC(8,2),
    percentage                 NUMERIC(6,2),
    grade_label                VARCHAR(16),
    passed                     BOOLEAN,
    remarks                    VARCHAR(300),
    revision_count             INTEGER      NOT NULL DEFAULT 0,
    last_edited_by_user_id     UUID         REFERENCES users(id),
    created_at                 TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at                 TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_test_results_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_test_results_tenant_test_student UNIQUE (tenant_id, test_id, student_id),
    CONSTRAINT fk_test_results_test FOREIGN KEY (tenant_id, test_id)
        REFERENCES tests(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_test_results_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_test_results_tenant_student
    ON test_results (tenant_id, student_id, created_at DESC);

CREATE TABLE test_result_revisions (
    id                         UUID         PRIMARY KEY,
    tenant_id                  UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    test_result_id             UUID         NOT NULL,
    test_id                    UUID         NOT NULL,
    student_id                 UUID         NOT NULL,
    previous_marks             NUMERIC(8,2),
    new_marks                  NUMERIC(8,2),
    previous_attendance_status VARCHAR(16)  NOT NULL,
    new_attendance_status      VARCHAR(16)  NOT NULL,
    revision_reason            VARCHAR(300) NOT NULL,
    edited_by_user_id          UUID         REFERENCES users(id),
    created_at                 TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at                 TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_revisions_result FOREIGN KEY (tenant_id, test_result_id)
        REFERENCES test_results(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_test_revisions_tenant_test
    ON test_result_revisions (tenant_id, test_id, created_at DESC);

CREATE TABLE tutor_remarks (
    id                   UUID         PRIMARY KEY,
    tenant_id            UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id           UUID         NOT NULL,
    batch_id             UUID,
    author_user_id       UUID         REFERENCES users(id),
    author_name          VARCHAR(120) NOT NULL,
    remark_text          TEXT         NOT NULL,
    ai_generated         BOOLEAN      NOT NULL DEFAULT FALSE,
    ai_insufficient_data BOOLEAN      NOT NULL DEFAULT FALSE,
    ai_data_points_count INTEGER      NOT NULL DEFAULT 0,
    ai_trend_flag        VARCHAR(40),
    approval_status      VARCHAR(24)  NOT NULL CHECK (approval_status IN ('DRAFT', 'PENDING_REVIEW', 'APPROVED', 'REJECTED')),
    approved_by_user_id  UUID         REFERENCES users(id),
    approved_by_name     VARCHAR(120),
    approved_at          TIMESTAMPTZ,
    rejection_reason     VARCHAR(300),
    parent_visible       BOOLEAN      NOT NULL DEFAULT FALSE,
    delivered_at         TIMESTAMPTZ,
    version              INTEGER      NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_tutor_remarks_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_tutor_remarks_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_tutor_remarks_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id) ON DELETE SET NULL
);

CREATE INDEX idx_tutor_remarks_tenant_student
    ON tutor_remarks (tenant_id, student_id, created_at DESC);

CREATE TABLE announcements (
    id                 UUID         PRIMARY KEY,
    tenant_id          UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    title              VARCHAR(160) NOT NULL,
    message_body       TEXT         NOT NULL,
    audience_scope     VARCHAR(24)  NOT NULL CHECK (audience_scope IN ('CENTRE_WIDE', 'BATCH', 'CUSTOM_STUDENTS')),
    batch_id           UUID,
    category           VARCHAR(32)  NOT NULL CHECK (category IN ('GENERAL', 'TEST_ALERT', 'CLASS_REMINDER', 'ATTENDANCE_ALERT', 'FEE_REMINDER')),
    scheduled_for      TIMESTAMPTZ  NOT NULL,
    idempotency_key    VARCHAR(100),
    status             VARCHAR(24)  NOT NULL CHECK (status IN ('DRAFT', 'SCHEDULED', 'DISPATCHED', 'CANCELLED')),
    created_by_user_id UUID         REFERENCES users(id),
    dispatched_at      TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_announcements_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_announcements_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id) ON DELETE SET NULL
);

CREATE UNIQUE INDEX uq_announcements_tenant_idemp
    ON announcements (tenant_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE TABLE announcement_recipients (
    id              UUID         PRIMARY KEY,
    tenant_id       UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    announcement_id UUID         NOT NULL,
    student_id      UUID         NOT NULL,
    guardian_id     UUID,
    recipient_phone VARCHAR(32),
    delivery_status VARCHAR(24)  NOT NULL CHECK (delivery_status IN ('QUEUED', 'SENT', 'SKIPPED_INACTIVE', 'SKIPPED_OPT_OUT', 'FAILED')),
    notification_id UUID,
    skip_reason     VARCHAR(240),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_ann_recipients_ann FOREIGN KEY (tenant_id, announcement_id)
        REFERENCES announcements(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_ann_recipients_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_ann_recipients_student UNIQUE (tenant_id, announcement_id, student_id)
);

CREATE INDEX idx_ann_recipients_tenant_ann
    ON announcement_recipients (tenant_id, announcement_id);

CREATE TABLE scheduled_reminders (
    id              UUID         PRIMARY KEY,
    tenant_id       UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    reminder_kind   VARCHAR(32)  NOT NULL CHECK (reminder_kind IN ('TEST', 'PENDING_ATTENDANCE', 'CLASS', 'UNRESOLVED_FEES')),
    reference_id    UUID         NOT NULL,
    batch_id        UUID,
    student_id      UUID,
    target_date     DATE         NOT NULL,
    message_summary VARCHAR(300) NOT NULL,
    status          VARCHAR(24)  NOT NULL CHECK (status IN ('SCHEDULED', 'SENT', 'SKIPPED', 'CANCELLED')),
    idempotency_key VARCHAR(140) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_sched_reminders_tenant_idemp UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX idx_sched_reminders_tenant_date
    ON scheduled_reminders (tenant_id, target_date DESC, created_at DESC);
