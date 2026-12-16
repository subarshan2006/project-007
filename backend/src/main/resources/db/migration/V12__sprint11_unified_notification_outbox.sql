-- Sprint 11: Unified Notification Outbox Reference Metadata & Event-Type Indexing

ALTER TABLE notifications
    ADD COLUMN IF NOT EXISTS reference_type VARCHAR(64),
    ADD COLUMN IF NOT EXISTS reference_id   UUID;

CREATE INDEX IF NOT EXISTS idx_notifications_tenant_event_created
    ON notifications (tenant_id, event_type, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_notifications_tenant_reference
    ON notifications (tenant_id, reference_type, reference_id);
