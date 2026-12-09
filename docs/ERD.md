# TutorFlow — Entity Relationship Diagram (Sprint 0 Foundation + Roadmap)

## 1. Sprint 0 Foundation Schema (`V1__init_foundation_schema.sql`)

```mermaid
erDiagram
    tenants ||--|| tenant_settings : "has settings"
    tenants ||--o{ tenant_memberships : "has members"
    users ||--o{ tenant_memberships : "belongs to"
    tenants ||--o{ user_roles : "scopes"
    users ||--o{ user_roles : "assigned"
    roles ||--o{ user_roles : "grants"
    roles ||--o{ role_permissions : "includes"
    permissions ||--o{ role_permissions : "mapped to"
    tenants ||--o{ audit_logs : "records"
    tenants ||--o{ idempotency_records : "deduplicates"
    tenants ||--o{ outbox_events : "queues"

    tenants {
        uuid id PK
        varchar code UK
        varchar name
        varchar status
        varchar timezone
        timestamptz created_at
        timestamptz updated_at
    }

    tenant_settings {
        uuid id PK
        uuid tenant_id FK,UK
        varchar currency_code
        varchar attendance_late_policy
        varchar billing_mode
        boolean whatsapp_enabled
        jsonb extra_config
        timestamptz updated_at
    }

    users {
        uuid id PK
        varchar email UK
        varchar full_name
        varchar phone
        varchar password_hash
        varchar status
        boolean email_verified
        timestamptz last_login_at
        timestamptz created_at
        timestamptz updated_at
    }

    tenant_memberships {
        uuid id PK
        uuid tenant_id FK
        uuid user_id FK
        varchar status
        boolean is_owner
        timestamptz joined_at
    }

    roles {
        uuid id PK
        varchar code UK
        varchar name
        boolean is_system
    }

    permissions {
        uuid id PK
        varchar code UK
        varchar permission_group
        varchar description
    }

    role_permissions {
        uuid role_id PK,FK
        uuid permission_id PK,FK
    }

    user_roles {
        uuid id PK
        uuid tenant_id FK
        uuid user_id FK
        uuid role_id FK
        timestamptz assigned_at
    }

    audit_logs {
        uuid id PK
        uuid tenant_id FK
        uuid actor_user_id FK
        varchar action
        varchar entity_type
        varchar entity_id
        jsonb before_state
        jsonb after_state
        varchar correlation_id
        timestamptz created_at
    }

    idempotency_records {
        uuid id PK
        uuid tenant_id FK
        varchar operation
        varchar idempotency_key
        varchar request_hash
        integer response_status
        jsonb response_body
        timestamptz expires_at
        timestamptz created_at
    }

    outbox_events {
        uuid id PK
        uuid tenant_id FK
        varchar aggregate_type
        varchar aggregate_id
        varchar event_type
        jsonb payload
        varchar status
        integer retry_count
        timestamptz next_attempt_at
        timestamptz created_at
    }

    background_job_logs {
        uuid id PK
        uuid tenant_id
        varchar job_name
        varchar status
        timestamptz started_at
        timestamptz finished_at
        text summary
        text error_message
    }
```

## 2. Sprint 1 Schema Additions (`V3__sprint1_tenant_auth_security.sql`)

```mermaid
erDiagram
    tenants ||--o{ auth_sessions : "scopes active sessions"
    users ||--o{ auth_sessions : "owns sessions"
    users ||--o{ auth_tokens : "issues verification tokens"
    tenants ||--o{ auth_tokens : "associates centre"

    auth_sessions {
        uuid id PK
        uuid tenant_id FK
        uuid user_id FK
        varchar refresh_token_hash UK
        varchar previous_refresh_token_hash
        varchar user_agent
        varchar ip_address
        timestamptz expires_at
        timestamptz last_used_at
        timestamptz revoked_at
        varchar revocation_reason
        timestamptz created_at
    }

    auth_tokens {
        uuid id PK
        uuid user_id FK
        uuid tenant_id FK
        varchar token_type
        varchar token_hash UK
        timestamptz expires_at
        timestamptz consumed_at
        timestamptz created_at
    }
```

- **`tenants` extensions:** `owner_name`, `contact_email`, `phone`, `address`, `normalized_name`, `normalized_phone`, plus case-insensitive unique index `uq_tenants_code_lower` and partial unique index `uq_tenants_name_phone` to prevent accidental duplicate centre registrations.
- **`users` uniqueness hardening:** case-insensitive unique index `uq_users_email_lower` on `LOWER(email)`.

## 3. Sprint 2 Student & Guardian Schema (`V4__sprint2_student_guardian_schema.sql`)

```mermaid
erDiagram
    tenants ||--o{ students : "isolates"
    tenants ||--o{ guardians : "isolates"
    students ||--o{ student_guardians : "linked via"
    guardians ||--o{ student_guardians : "linked via"

    students {
        uuid id PK
        uuid tenant_id FK
        varchar full_name
        varchar admission_number
        varchar school_name
        varchar grade
        jsonb subjects
        date joining_date
        date date_of_birth
        varchar status
        varchar notes
        timestamptz deactivated_at
        timestamptz archived_at
        timestamptz rejoined_at
        timestamptz created_at
        timestamptz updated_at
    }

    guardians {
        uuid id PK
        uuid tenant_id FK
        varchar full_name
        varchar primary_phone
        varchar normalized_primary_phone
        varchar secondary_phone
        varchar email
        boolean whatsapp_enabled
        varchar whatsapp_number
        varchar consent_status
        timestamptz consent_updated_at
        varchar consent_source
        varchar preferred_language
        varchar status
        timestamptz created_at
        timestamptz updated_at
    }

    student_guardians {
        uuid id PK
        uuid tenant_id FK
        uuid student_id FK
        uuid guardian_id FK
        varchar relationship
        boolean is_primary_contact
        boolean receives_notifications
        timestamptz created_at
        timestamptz updated_at
    }
```

- **Tenant-Scoped Integrity:** `UNIQUE (tenant_id, admission_number)` + `uq_students_tenant_admission_lower`, `UNIQUE (tenant_id, normalized_primary_phone)`, `UNIQUE (tenant_id, student_id, guardian_id)`, and composite foreign keys `(tenant_id, student_id)` and `(tenant_id, guardian_id)` preventing cross-tenant joins at the database layer.

## 4. Sprint 3 Batch & Timetable Schema (`V5__sprint3_batch_timetable_schema.sql`)

```mermaid
erDiagram
    tenants ||--o{ tutor_profiles : "owns"
    tenants ||--o{ batches : "isolates"
    tutor_profiles ||--o{ batches : "assigned to"
    batches ||--o{ tutor_batch_assignments : "history"
    batches ||--o{ batch_students : "enrolls"
    students ||--o{ batch_students : "enrolled in"
    batches ||--o{ class_schedules : "recurring slots"
    batches ||--o{ holidays : "optional scope"
    batches ||--o{ class_sessions : "materializes"
    class_schedules ||--o{ class_sessions : "generates"
```

- **Tables Added:** `tutor_profiles`, `batches`, `tutor_batch_assignments`, `batch_students`, `class_schedules`, `holidays`, and `class_sessions`.
- **Integrity & Determinism:** `uq_batches_tenant_name_lower`, `uq_batch_students_active`, `uq_holiday_centre_date`, `uq_holiday_batch_date`, `uq_class_sessions_schedule_date` (prevents duplicate recurring session generation), and composite `(tenant_id, ...)` foreign keys across all relationships.

## 5. Sprint 4 Permission Overrides & Dual-Mode Schema (`V6__sprint4_permissions_tutor_modes.sql`)

```mermaid
erDiagram
    tenant_memberships ||--o{ user_permission_overrides : "customizes"
    permissions ||--o{ user_permission_overrides : "grants or revokes"
    users ||--o{ user_permission_overrides : "target user"
```

- **Table Added:** `user_permission_overrides` (`id`, `tenant_id`, `user_id`, `permission_id`, `effect` `GRANT`/`REVOKE`, `granted_by_user_id`, `created_at`, `updated_at`), with `UNIQUE (tenant_id, user_id, permission_id)` and composite foreign key `(tenant_id, user_id) -> tenant_memberships(tenant_id, user_id) ON DELETE CASCADE`.
- **Live Authority Resolution:** `UserAuthorityResolver` merges `user_roles -> role_permissions` with per-user `GRANT`/`REVOKE` overrides on every request so role and permission updates take effect immediately on active tokens.

## 6. Sprint 5 Attendance & Corrections Schema (`V7__sprint5_attendance_schema.sql`)

```mermaid
erDiagram
    class_sessions ||--o{ attendance_records : "records"
    batches ||--o{ attendance_records : "scopes"
    students ||--o{ attendance_records : "marks"
    attendance_records ||--o{ attendance_corrections : "audits"
```

- **Schema Additions (`V7`):**
  - `tenant_settings.attendance_leave_policy` (`EXCLUDE_FROM_ABSENCE` default or `COUNT_AS_ABSENT`).
  - `class_sessions` (`attendance_finalized`, `attendance_finalized_at`, `attendance_finalized_by_user_id`, `attendance_version`).
  - `attendance_records` (`PRESENT`, `ABSENT`, `LATE`, `LEAVE`, `@Version` optimistic lock, `UNIQUE (class_session_id, student_id)`, composite tenant FKs to `class_sessions`, `batches`, and `students`).
  - `attendance_corrections` (`old_status`, `new_status`, `old_remarks`, `new_remarks`, `actor_user_id`, `reason`, `alert_superseded`, `corrected_at`).
- **Transactional Outbox Integration:** `ATTENDANCE_ABSENT_FINALIZED` events in `outbox_events` are inserted **only** on session finalization (never drafts); post-finalization corrections cancelling an `ABSENT` record supersede `PENDING` outbox rows (`CANCELLED`) and record `ATTENDANCE_ABSENT_SUPERSEDED`.

## 7. Sprint 6 WhatsApp Notifications & Webhook Schema (`V8__sprint6_whatsapp_notifications_schema.sql`)

```mermaid
erDiagram
    tenants ||--o{ notification_templates : "configures"
    notification_templates ||--o{ notifications : "renders"
    students ||--o{ notifications : "targets"
    guardians ||--o{ notifications : "notifies"
    notifications ||--o{ notification_attempts : "logs retries"
```

- **Tables Added (`V8`):**
  - `notification_templates` (`code`, `provider_template_name`, `language_code`, `event_type`, `body_template`, `approval_status` in `DRAFT`/`PENDING_APPROVAL`/`APPROVED`/`REJECTED`, `active`, `UNIQUE (tenant_id, code, language_code)`).
  - `notifications` (channel `WHATSAPP`, 7 lifecycle states `PENDING`, `QUEUED`, `SENT`, `DELIVERED`, `READ`, `FAILED`, `CANCELLED`, `@Version` optimistic lock, `failure_code`, `failure_reason`, `retry_count`, `max_retries`, `next_attempt_at`, `provider_message_id`, composite `(tenant_id, student_id)` and `(tenant_id, guardian_id)` FKs).
  - `notification_attempts` (per-attempt audit history: `attempt_number`, `outcome`, `http_status`, `provider_message_id`, `error_code`, `error_message`).
  - `webhook_events` (`provider`, `provider_event_key`, `provider_message_id`, `event_status`, `signature_valid`, `raw_payload`, `processed`).
- **Idempotency & Integrity Indexes:** `uq_notifications_outbox_event_guardian` (partial unique on `(source_outbox_event_id, guardian_id)`), `uq_notifications_outbox_event_no_guardian`, `uq_notifications_provider_message_id`, and `uq_webhook_events_provider_key` (`UNIQUE (provider, provider_event_key)`).

## 8. Sprint 7 Fee & Payment Management Schema (`V9__sprint7_fees_payments_schema.sql`)

```mermaid
erDiagram
    tenants ||--o{ fee_structures : "configures"
    batches ||--o{ fee_structures : "optional scope"
    students ||--o{ student_fee_discounts : "applies"
    students ||--o{ fee_invoices : "billed"
    fee_invoices ||--o{ invoice_items : "itemizes"
    students ||--o{ payments : "pays"
    payments ||--o{ payment_allocations : "allocates"
    fee_invoices ||--o{ payment_allocations : "settles"
    fee_invoices ||--o{ payment_adjustments : "adjusts"
    fee_invoices ||--o{ fee_reminders : "reminds"
```

- **Tables Added (`V9`):**
  - `fee_structures` (`batch_id` nullable for per-batch or centre-wide billing, `billing_frequency`, `amount NUMERIC(12,2)`, `due_day_of_month`, `effective_from`/`effective_to`, `proration_policy` `'FULL_MONTH'|'PRO_RATA_DAILY'`, `late_fee_amount`, `late_fee_grace_days`).
  - `student_fee_discounts` (`FLAT`, `PERCENTAGE`, `EXEMPTION`, `effective_from`/`effective_to`, composite `(tenant_id, student_id)` FK).
  - `fee_invoices` & `invoice_items` (decimal money precision, `adjusted_for_holiday`, `original_due_date`, `due_date`, partial unique index `uq_fee_invoices_monthly_student` for idempotent monthly billing, `@Version` optimistic lock).
  - `payments`, `payment_allocations`, and append-only `payment_adjustments` (`REFUND`, `REVERSAL`, `WAIVER`, `LATE_FEE`, `MANUAL_CREDIT`) enforcing receiver attribution, `PENDING_VERIFICATION`/`VERIFIED`/`REJECTED`, and zero silent deletes.
  - `fee_reminders` (`UPCOMING`, `DUE_DATE`, `OVERDUE`, `UNIQUE (tenant_id, invoice_id, reminder_type, scheduled_date)`).

## 9. Sprint 8 Reports & Snapshot Export Jobs Schema (`V10`)

```mermaid
erDiagram
    tenants ||--o{ report_jobs : "queues"
    users ||--o{ report_jobs : "requests"
    report_jobs ||--|| generated_reports : "materializes"
```

- **Tables Added (`V10`):**
  - `report_jobs` (`id`, `tenant_id`, `requested_by_user_id`, `report_type` (`DAILY_ATTENDANCE`, `MONTHLY_ATTENDANCE`, `FINANCE`, `CENTRE_ADMIN`, `STUDENT_REPORT`), `export_format` (`PDF`, `XLSX`, `CSV`), `scope` (`ALL`, `ASSIGNED`), `parameters` JSONB, `snapshot_payload` JSONB frozen synchronously before async file rendering to eliminate mid-export edit tearing, `status` (`QUEUED`, `PROCESSING`, `COMPLETED`, `FAILED`), `error_message`, `row_count`, `started_at`, `completed_at`, `CONSTRAINT uq_report_jobs_tenant_id UNIQUE (tenant_id, id)`).
  - `generated_reports` (`id`, `tenant_id`, `report_job_id`, `report_type`, `export_format`, `file_name`, `content_type`, `byte_size`, `checksum_sha256`, `content_bytes` BYTEA, composite `(tenant_id, report_job_id)` FK referencing `report_jobs(tenant_id, id)`).

## 10. Sprint 9 Academics, Guardrailed AI, Announcements & Scheduled Reminders Schema (`V11`)

```mermaid
erDiagram
    tenants ||--o{ subjects : "defines"
    batches ||--o{ tests : "evaluates"
    subjects ||--o{ tests : "categorizes"
    tests ||--o{ test_results : "scores"
    test_results ||--o{ test_result_revisions : "audits edits"
    students ||--o{ tutor_remarks : "receives"
    tenants ||--o{ announcements : "schedules"
    announcements ||--o{ announcement_recipients : "audits delivery"
    tenants ||--o{ scheduled_reminders : "tracks"
```

- **Tables Added (`V11`):**
  - `subjects` (`id`, `tenant_id`, `code`, `name`, `active`, `UNIQUE (tenant_id, LOWER(name))`, `CONSTRAINT uq_subjects_tenant_id UNIQUE (tenant_id, id)`).
  - `tests` (`id`, `tenant_id`, `batch_id`, `subject_id`, `subject_name`, `title`, `test_date`, `max_marks`, `passing_marks`, `grading_policy` (`PERCENTAGE`, `PASS_FAIL`, `GRADE_BANDS`), `status` (`DRAFT`, `PUBLISHED`, `CANCELLED`), `assigned_tutor_id`, `@Version`, composite tenant FKs to `batches` & `subjects`).
  - `test_results` & append-only `test_result_revisions` (`APPEARED`, `ABSENT`, `EXEMPT`, derived `percentage`, `grade_label`, `passed`, `revision_count`, `revision_reason`).
  - `tutor_remarks` (`ai_generated`, `ai_insufficient_data`, `ai_data_points_count`, `ai_trend_flag`, `approval_status` (`DRAFT`, `PENDING_REVIEW`, `APPROVED`, `REJECTED`), `approved_by_user_id`, `parent_visible`, `delivered_at`).
  - `announcements` & `announcement_recipients` (`CENTRE_WIDE`, `BATCH`, `CUSTOM_STUDENTS`, partial `uq_announcements_tenant_idemp`, per-student `SENT` / `SKIPPED_INACTIVE` / `SKIPPED_OPT_OUT` / `QUEUED` / `FAILED`).
  - `scheduled_reminders` (`TEST`, `PENDING_ATTENDANCE`, `CLASS`, `UNRESOLVED_FEES`, `UNIQUE (tenant_id, idempotency_key)`).

## 11. Full 14-Domain Inventory Mapping (Sprints 1–9 Expansion)

| Domain | Sprint Added | Tables / Entities |
| :--- | :---: | :--- |
| Tenant | 0–5 | `tenants`, `tenant_settings` |
| Authentication | 0–4 | `users`, `roles`, `permissions`, `user_roles`, `role_permissions`, `user_permission_overrides`, `tenant_memberships`, `auth_sessions`, `auth_tokens` |
| Audit / Reliability | 0 | `audit_logs`, `idempotency_records`, `outbox_events`, `background_job_logs` |
| Student | 2 | `students`, `guardians`, `student_guardians` |
| Tutor | 3–4 | `tutor_profiles`, `tutor_batch_assignments` |
| Batch & Timetable | 3–5 | `batches`, `batch_students`, `class_schedules`, `class_sessions`, `holidays` |
| Attendance | 5 | `attendance_records`, `attendance_corrections` |
| Notifications | 6 | `notification_templates`, `notifications`, `notification_attempts`, `webhook_events` |
| Fees & Payments | 7 | `fee_structures`, `student_fee_discounts`, `fee_invoices`, `invoice_items`, `payments`, `payment_allocations`, `payment_adjustments`, `fee_reminders` |
| Reports | 8 | `report_jobs`, `generated_reports` |
| Academics & Announcements | 9 | `subjects`, `tests`, `test_results`, `test_result_revisions`, `tutor_remarks`, `announcements`, `announcement_recipients`, `scheduled_reminders` |

## 12. Flyway Migration & Rollback Considerations

- **Forward-Only Versioned SQL:** All schema changes live in `backend/src/main/resources/db/migration/V<N>__*.sql` with `spring.flyway.validate-on-migrate=true` and `spring.jpa.hibernate.ddl-auto=validate`.
- **Safe Rollback Approach (PostgreSQL):** Because automated Flyway `undo` drops data destructively, production rollbacks rely on:
  1. Pre-migration automated PostgreSQL snapshots / backups.
  2. Additive-first migrations (nullable columns or new tables before removing deprecated columns in a follow-up sprint).
  3. Idempotent seed data (`ON CONFLICT DO NOTHING` in `V2__seed_roles_and_permissions.sql`).
  4. For Sprint 9 (`V11`) in non-production environments, clean rollback drops `scheduled_reminders`, `announcement_recipients`, `announcements`, `tutor_remarks`, `test_result_revisions`, `test_results`, `tests`, and `subjects` in reverse FK order.
  5. For Sprint 8 (`V10`) in non-production environments, clean rollback drops `generated_reports` and `report_jobs` in reverse FK order.
  5. For Sprint 7 (`V9`) in non-production environments, clean rollback drops `fee_reminders`, `payment_adjustments`, `payment_allocations`, `payments`, `invoice_items`, `fee_invoices`, `student_fee_discounts`, and `fee_structures` in reverse FK order.
  5. For Sprint 6 (`V8`) in non-production environments, clean rollback drops `webhook_events`, `notification_attempts`, `notifications`, and `notification_templates` in reverse FK order.
  5. For Sprint 3 (`V5`) in non-production environments, clean rollback drops `class_sessions`, `holidays`, `class_schedules`, `batch_students`, `tutor_batch_assignments`, `batches`, and `tutor_profiles` in reverse FK order.
  5. For Sprint 2 (`V4`) in non-production environments, clean rollback drops `student_guardians`, `guardians`, and `students` in reverse FK order.
  5. For Sprint 1 (`V3`) in non-production environments, clean rollback drops `auth_tokens`, `auth_sessions`, `uq_users_email_lower`, `uq_tenants_name_phone`, `uq_tenants_code_lower`, and the added `tenants` columns before rolling back `V2`/`V1`.
  6. For Sprint 0 initial setup (`V1` + `V2`), clean rollback in non-production environments drops the 12 foundation tables in reverse FK dependency order (`background_job_logs`, `outbox_events`, `idempotency_records`, `audit_logs`, `user_roles`, `role_permissions`, `permissions`, `roles`, `tenant_memberships`, `users`, `tenant_settings`, `tenants`).

