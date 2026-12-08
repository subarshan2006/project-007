-- Sprint 3: Tutor Profiles, Batches, Student Enrollments/Transfers, Recurring Schedules, Holidays, and Class Sessions

CREATE TABLE tutor_profiles (
    id         UUID         PRIMARY KEY,
    tenant_id  UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    user_id    UUID         REFERENCES users(id) ON DELETE SET NULL,
    full_name  VARCHAR(160) NOT NULL,
    email      VARCHAR(255),
    phone      VARCHAR(32),
    subjects   JSONB        NOT NULL DEFAULT '[]'::jsonb,
    status     VARCHAR(32)  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_tutor_profiles_tenant_id UNIQUE (tenant_id, id)
);

CREATE UNIQUE INDEX uq_tutor_profiles_tenant_user
    ON tutor_profiles (tenant_id, user_id)
    WHERE user_id IS NOT NULL;

CREATE INDEX idx_tutor_profiles_tenant_status
    ON tutor_profiles (tenant_id, status);

CREATE TABLE batches (
    id                UUID         PRIMARY KEY,
    tenant_id         UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    name              VARCHAR(160) NOT NULL,
    code              VARCHAR(64),
    subjects          JSONB        NOT NULL DEFAULT '[]'::jsonb,
    grade             VARCHAR(64)  NOT NULL,
    capacity          INTEGER,
    assigned_tutor_id UUID,
    default_room      VARCHAR(120),
    status            VARCHAR(32)  NOT NULL,
    notes             VARCHAR(500),
    deactivated_at    TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_batches_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_batches_tutor FOREIGN KEY (tenant_id, assigned_tutor_id)
        REFERENCES tutor_profiles(tenant_id, id) ON DELETE SET NULL
);

CREATE UNIQUE INDEX uq_batches_tenant_name_lower
    ON batches (tenant_id, LOWER(name));

CREATE INDEX idx_batches_tenant_status
    ON batches (tenant_id, status);

CREATE INDEX idx_batches_tenant_tutor
    ON batches (tenant_id, assigned_tutor_id);

CREATE TABLE tutor_batch_assignments (
    id             UUID        PRIMARY KEY,
    tenant_id      UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id       UUID        NOT NULL,
    tutor_id       UUID        NOT NULL,
    effective_from DATE        NOT NULL,
    effective_to   DATE,
    is_primary     BOOLEAN     NOT NULL DEFAULT TRUE,
    status         VARCHAR(32) NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_tba_batch FOREIGN KEY (tenant_id, batch_id) REFERENCES batches(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_tba_tutor FOREIGN KEY (tenant_id, tutor_id) REFERENCES tutor_profiles(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_tba_tenant_batch
    ON tutor_batch_assignments (tenant_id, batch_id, status);

CREATE TABLE batch_students (
    id                       UUID        PRIMARY KEY,
    tenant_id                UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id                 UUID        NOT NULL,
    student_id               UUID        NOT NULL,
    enrolled_from            DATE        NOT NULL,
    enrolled_to              DATE,
    status                   VARCHAR(32) NOT NULL,
    transfer_target_batch_id UUID,
    notes                    VARCHAR(500),
    created_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_bs_batch FOREIGN KEY (tenant_id, batch_id) REFERENCES batches(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_bs_student FOREIGN KEY (tenant_id, student_id) REFERENCES students(tenant_id, id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX uq_batch_students_active
    ON batch_students (tenant_id, batch_id, student_id)
    WHERE status = 'ACTIVE';

CREATE INDEX idx_bs_tenant_batch
    ON batch_students (tenant_id, batch_id, status);

CREATE INDEX idx_bs_tenant_student
    ON batch_students (tenant_id, student_id, status);

CREATE TABLE class_schedules (
    id             UUID        PRIMARY KEY,
    tenant_id      UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id       UUID        NOT NULL,
    day_of_week    VARCHAR(16) NOT NULL,
    start_time     TIME        NOT NULL,
    end_time       TIME        NOT NULL,
    spans_next_day BOOLEAN     NOT NULL DEFAULT FALSE,
    effective_from DATE        NOT NULL,
    effective_to   DATE,
    room           VARCHAR(120),
    active         BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_class_schedules_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_cs_batch FOREIGN KEY (tenant_id, batch_id) REFERENCES batches(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_class_schedules_tenant_batch
    ON class_schedules (tenant_id, batch_id, active);

CREATE TABLE holidays (
    id           UUID         PRIMARY KEY,
    tenant_id    UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    holiday_date DATE         NOT NULL,
    name         VARCHAR(160) NOT NULL,
    batch_id     UUID,
    notes        VARCHAR(500),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_holiday_batch FOREIGN KEY (tenant_id, batch_id) REFERENCES batches(tenant_id, id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX uq_holiday_centre_date
    ON holidays (tenant_id, holiday_date)
    WHERE batch_id IS NULL;

CREATE UNIQUE INDEX uq_holiday_batch_date
    ON holidays (tenant_id, holiday_date, batch_id)
    WHERE batch_id IS NOT NULL;

CREATE TABLE class_sessions (
    id                          UUID         PRIMARY KEY,
    tenant_id                   UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    batch_id                    UUID         NOT NULL,
    schedule_id                 UUID,
    tutor_id                    UUID,
    session_date                DATE         NOT NULL,
    starts_at                   TIMESTAMPTZ  NOT NULL,
    ends_at                     TIMESTAMPTZ  NOT NULL,
    timezone                    VARCHAR(64)  NOT NULL,
    subject                     VARCHAR(160),
    room                        VARCHAR(120),
    session_type                VARCHAR(32)  NOT NULL,
    status                      VARCHAR(32)  NOT NULL,
    cancellation_reason         VARCHAR(500),
    rescheduled_from_session_id UUID,
    has_attendance              BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at                  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at                  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_class_sessions_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_sess_batch FOREIGN KEY (tenant_id, batch_id) REFERENCES batches(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_sess_schedule FOREIGN KEY (tenant_id, schedule_id) REFERENCES class_schedules(tenant_id, id) ON DELETE SET NULL,
    CONSTRAINT fk_sess_tutor FOREIGN KEY (tenant_id, tutor_id) REFERENCES tutor_profiles(tenant_id, id) ON DELETE SET NULL
);

CREATE UNIQUE INDEX uq_class_sessions_schedule_date
    ON class_sessions (tenant_id, schedule_id, session_date)
    WHERE schedule_id IS NOT NULL;

CREATE INDEX idx_class_sessions_tenant_date
    ON class_sessions (tenant_id, session_date, starts_at);

CREATE INDEX idx_class_sessions_tenant_batch_date
    ON class_sessions (tenant_id, batch_id, session_date);

CREATE INDEX idx_class_sessions_tenant_tutor_time
    ON class_sessions (tenant_id, tutor_id, starts_at, ends_at)
    WHERE status = 'SCHEDULED';
