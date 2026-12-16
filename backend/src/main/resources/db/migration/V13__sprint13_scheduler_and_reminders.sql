-- Sprint 13: Scheduled Announcement Dispatch Index & Genuine Reminder Channel/Status Support

CREATE INDEX IF NOT EXISTS idx_announcements_due_dispatch
    ON announcements (status, scheduled_for)
    WHERE status = 'SCHEDULED';

DO $$
DECLARE
    cons_name TEXT;
BEGIN
    SELECT c.conname INTO cons_name
    FROM pg_constraint c
    JOIN pg_class t ON c.conrelid = t.oid
    WHERE t.relname = 'scheduled_reminders'
      AND c.contype = 'c'
      AND pg_get_constraintdef(c.oid) ILIKE '%status%';

    IF cons_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE scheduled_reminders DROP CONSTRAINT %I', cons_name);
    END IF;
END $$;

ALTER TABLE scheduled_reminders
    ADD CONSTRAINT chk_sched_reminders_status
        CHECK (status IN ('SCHEDULED', 'PENDING_ACTION', 'SENT', 'SKIPPED', 'CANCELLED'));

ALTER TABLE scheduled_reminders
    ADD COLUMN IF NOT EXISTS channel VARCHAR(32) NOT NULL DEFAULT 'WHATSAPP',
    ADD COLUMN IF NOT EXISTS dispatched_count INTEGER NOT NULL DEFAULT 0;
