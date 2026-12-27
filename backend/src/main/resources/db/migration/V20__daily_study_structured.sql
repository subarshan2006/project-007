-- Sprint F3: Daily Study unified structured activities, input method, verification status, remarks, and NLP/Voice modes

ALTER TABLE session_updates
    DROP CONSTRAINT IF EXISTS session_updates_mode_check;

ALTER TABLE session_updates
    ADD CONSTRAINT session_updates_mode_check
        CHECK (mode IN ('BATCH_WISE', 'STUDENT_WISE', 'IMAGE_SHEET', 'MESSAGE_NLP', 'VOICE'));

ALTER TABLE session_update_entries
    ADD COLUMN IF NOT EXISTS activities_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS verification_status VARCHAR(24) NOT NULL DEFAULT 'VERIFIED'
        CHECK (verification_status IN ('DRAFT', 'NEEDS_REVIEW', 'VERIFIED')),
    ADD COLUMN IF NOT EXISTS input_method VARCHAR(24) NOT NULL DEFAULT 'MANUAL'
        CHECK (input_method IN ('MANUAL', 'MESSAGE', 'SCANNER', 'VOICE')),
    ADD COLUMN IF NOT EXISTS remarks TEXT;

CREATE INDEX IF NOT EXISTS idx_session_update_entries_verification_status
    ON session_update_entries (tenant_id, verification_status);
