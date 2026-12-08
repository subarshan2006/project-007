-- Sprint 2: Student & Guardian Management (Multi-tenant, Many-to-Many Sibling/Guardian Support)

CREATE TABLE students (
    id               UUID         PRIMARY KEY,
    tenant_id        UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    full_name        VARCHAR(160) NOT NULL,
    admission_number VARCHAR(64)  NOT NULL,
    school_name      VARCHAR(160),
    grade            VARCHAR(64)  NOT NULL,
    subjects         JSONB        NOT NULL DEFAULT '[]'::jsonb,
    joining_date     DATE         NOT NULL,
    date_of_birth    DATE,
    status           VARCHAR(32)  NOT NULL,
    notes            VARCHAR(500),
    deactivated_at   TIMESTAMPTZ,
    archived_at      TIMESTAMPTZ,
    rejoined_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_students_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_students_tenant_admission UNIQUE (tenant_id, admission_number)
);

CREATE UNIQUE INDEX uq_students_tenant_admission_lower
    ON students (tenant_id, LOWER(admission_number));

CREATE INDEX idx_students_tenant_status
    ON students (tenant_id, status);

CREATE INDEX idx_students_tenant_grade
    ON students (tenant_id, grade);

CREATE INDEX idx_students_tenant_name_lower
    ON students (tenant_id, LOWER(full_name));

CREATE TABLE guardians (
    id                       UUID         PRIMARY KEY,
    tenant_id                UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    full_name                VARCHAR(160) NOT NULL,
    primary_phone            VARCHAR(32)  NOT NULL,
    normalized_primary_phone VARCHAR(32)  NOT NULL,
    secondary_phone          VARCHAR(32),
    email                    VARCHAR(255),
    whatsapp_enabled         BOOLEAN      NOT NULL DEFAULT TRUE,
    whatsapp_number          VARCHAR(32),
    consent_status           VARCHAR(32)  NOT NULL,
    consent_updated_at       TIMESTAMPTZ,
    consent_source           VARCHAR(96),
    preferred_language       VARCHAR(16)  NOT NULL DEFAULT 'en',
    status                   VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_guardians_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_guardians_tenant_primary_phone UNIQUE (tenant_id, normalized_primary_phone)
);

CREATE INDEX idx_guardians_tenant_name_lower
    ON guardians (tenant_id, LOWER(full_name));

CREATE INDEX idx_guardians_tenant_consent
    ON guardians (tenant_id, consent_status);

CREATE TABLE student_guardians (
    id                     UUID        PRIMARY KEY,
    tenant_id              UUID        NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    student_id             UUID        NOT NULL,
    guardian_id            UUID        NOT NULL,
    relationship           VARCHAR(48) NOT NULL,
    is_primary_contact     BOOLEAN     NOT NULL DEFAULT FALSE,
    receives_notifications BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_student_guardian_pair UNIQUE (tenant_id, student_id, guardian_id),
    CONSTRAINT fk_sg_student  FOREIGN KEY (tenant_id, student_id)  REFERENCES students(tenant_id, id)  ON DELETE CASCADE,
    CONSTRAINT fk_sg_guardian FOREIGN KEY (tenant_id, guardian_id) REFERENCES guardians(tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_sg_tenant_student
    ON student_guardians (tenant_id, student_id);

CREATE INDEX idx_sg_tenant_guardian
    ON student_guardians (tenant_id, guardian_id);
