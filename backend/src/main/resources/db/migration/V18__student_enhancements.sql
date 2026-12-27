-- Sprint F1: Single-centre student enhancements (education board, tutor assignment, Tanglish support, notification preferences)

ALTER TABLE students
    ADD COLUMN IF NOT EXISTS education_board            VARCHAR(48),
    ADD COLUMN IF NOT EXISTS assigned_tutor_id          UUID,
    ADD COLUMN IF NOT EXISTS alternative_contact_number VARCHAR(32),
    ADD COLUMN IF NOT EXISTS preferred_language         VARCHAR(16) NOT NULL DEFAULT 'en',
    ADD COLUMN IF NOT EXISTS notification_preferences   JSONB NOT NULL DEFAULT '{"attendance":true,"dailyStudy":true,"fees":true,"exams":true,"announcements":true}'::jsonb;

CREATE INDEX IF NOT EXISTS idx_students_tenant_tutor
    ON students (tenant_id, assigned_tutor_id);

CREATE INDEX IF NOT EXISTS idx_students_tenant_board
    ON students (tenant_id, education_board);
