-- Sprint 5: Attendance Records, Corrections, Session Finalization State, and Leave Policy

ALTER TABLE tenant_settings
    ADD COLUMN attendance_leave_policy VARCHAR(40) NOT NULL DEFAULT 'EXCLUDE_FROM_ABSENCE';

ALTER TABLE class_sessions
    ADD COLUMN attendance_finalized          BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN attendance_finalized_at       TIMESTAMPTZ,
    ADD COLUMN attendance_finalized_by_user_id UUID      REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN attendance_version            BIGINT      NOT NULL DEFAULT 0;

CREATE TABLE attendance_records (
    id                 UUID         PRIMARY KEY,
    tenant_id          UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    class_session_id   UUID         NOT NULL,
    batch_id           UUID         NOT NULL,
    student_id         UUID         NOT NULL,
    session_date       DATE         NOT NULL,
    status             VARCHAR(24)  NOT NULL CHECK (status IN ('PRESENT', 'ABSENT', 'LATE', 'LEAVE')),
    remarks            VARCHAR(300),
    marked_by_user_id  UUID         REFERENCES users(id) ON DELETE SET NULL,
    marked_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    finalized          BOOLEAN      NOT NULL DEFAULT FALSE,
    finalized_at       TIMESTAMPTZ,
    version            BIGINT       NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_attendance_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_attendance_session_student UNIQUE (class_session_id, student_id),
    CONSTRAINT fk_att_session FOREIGN KEY (tenant_id, class_session_id)
        REFERENCES class_sessions(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_att_batch FOREIGN KEY (tenant_id, batch_id)
        REFERENCES batches(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_att_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_attendance_records_tenant_session
    ON attendance_records (tenant_id, class_session_id);

CREATE INDEX idx_attendance_records_tenant_student_date
    ON attendance_records (tenant_id, student_id, session_date DESC);

CREATE INDEX idx_attendance_records_tenant_batch_date
    ON attendance_records (tenant_id, batch_id, session_date DESC);

CREATE INDEX idx_attendance_records_tenant_date_status
    ON attendance_records (tenant_id, session_date, status);

CREATE TABLE attendance_corrections (
    id                   UUID         PRIMARY KEY,
    tenant_id            UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    attendance_record_id UUID         NOT NULL,
    class_session_id     UUID         NOT NULL,
    student_id           UUID         NOT NULL,
    old_status           VARCHAR(24)  NOT NULL CHECK (old_status IN ('PRESENT', 'ABSENT', 'LATE', 'LEAVE')),
    new_status           VARCHAR(24)  NOT NULL CHECK (new_status IN ('PRESENT', 'ABSENT', 'LATE', 'LEAVE')),
    old_remarks          VARCHAR(300),
    new_remarks          VARCHAR(300),
    actor_user_id        UUID         REFERENCES users(id) ON DELETE SET NULL,
    reason               VARCHAR(500) NOT NULL,
    alert_superseded     BOOLEAN      NOT NULL DEFAULT FALSE,
    corrected_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_att_corr_record FOREIGN KEY (tenant_id, attendance_record_id)
        REFERENCES attendance_records(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_att_corr_session FOREIGN KEY (tenant_id, class_session_id)
        REFERENCES class_sessions(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_att_corr_student FOREIGN KEY (tenant_id, student_id)
        REFERENCES students(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_attendance_corrections_tenant_session
    ON attendance_corrections (tenant_id, class_session_id, corrected_at DESC);

CREATE INDEX idx_attendance_corrections_tenant_student
    ON attendance_corrections (tenant_id, student_id, corrected_at DESC);
