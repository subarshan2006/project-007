# TutorFlow — Workflow Completion Sprint Plan (Sprints 11–14)

> **Baseline Audit:** [TutorFlow_Existing_Feature_Availability_Audit.md](./TutorFlow_Existing_Feature_Availability_Audit.md)  
> **Previous Roadmap (Sprints 0–10):** [SPRINT_PLAN.md](./SPRINT_PLAN.md)  
> **Architecture Guardrail:** [ModularBoundariesTest.java](./backend/src/test/java/com/tutorflow/ModularBoundariesTest.java)

---

## 1. Why This Plan Exists (Flow Check Summary)

After verifying [TutorFlow_Existing_Feature_Availability_Audit.md](./TutorFlow_Existing_Feature_Availability_Audit.md) directly against the backend and frontend codebase, the core product modules (Auth/RBAC, Students/Guardians, Batches/Timetable, Attendance, Fees Ledger, Academics, Reports) are implemented, **but the intended working workflow**:

```text
Admin / Tutor Action -> Backend DB Save -> Durable Outbox Event -> Worker / Scheduler -> WhatsApp / Email -> Webhook Status -> Admin / Student UI
```

is **only end-to-end connected for Absent Attendance**. All other notification and delivery flows are synchronous (no outbox/retry), scheduled-without-dispatch, fake-marked `SENT`, or missing:

| Working Flow | Current State in Codebase | Target State After Plan |
| :--- | :--- | :--- |
| **Absent Attendance Alert** | Outbox (`ATTENDANCE_ABSENT_FINALIZED` / `ATTENDANCE_ABSENT_SUPERSEDED`) -> `NotificationWorkerService` -> `WhatsAppCloudApiGateway` -> webhook (`NotificationController` / `WhatsAppLogsView`) | Preserved as the canonical pattern |
| **Fee Reminders** | Manual trigger (`FeeReminderService.runDueReminders`) -> synchronous `NotificationService.sendFeeReminderNotification` -> `dispatchTemplateNow` (no outbox, no retry/backoff, no automatic scheduler) | Outbox-queued + worker retry/backoff + `@Scheduled` tenant-timezone runner + pre-dispatch settled-invoice guard |
| **Payment Confirmation / Receipt** | `PaymentLedgerService.recordPayment` & `verifyPayment` record receipts only; **no WhatsApp workflow** | Automatic outbox-queued WhatsApp receipt notification on verified payment (and upon approval of `PENDING_VERIFICATION` payment) |
| **Marks / Exam Results** | `AcademicService.recordOrReviseResults` saves/publishes results; **no WhatsApp workflow** | Outbox-queued WhatsApp result notification on test publish / explicit parent result dispatch (plus revision notification option) |
| **Academic Remarks** | `AcademicService.sendRemarkToParent` (after human approval) -> synchronous `NotificationService.sendDirectStudentWhatsApp` (no outbox/retry; throws `CONFLICT` on provider failure) | Outbox-queued after approval check; durable retry/backoff; `deliveredAt` / status synced cleanly |
| **Announcements (Immediate & Scheduled)** | `dispatchNow=true` sends synchronously in request loop; `dispatchNow=false` creates `SCHEDULED` announcement + `QUEUED` recipients with **no dispatcher**; `AcademicsWorkspaceView.tsx` hardcodes `dispatchNow: true` | Scheduled poller activates due announcements -> enqueues outbox events per recipient -> worker dispatches & syncs `AnnouncementRecipient` status; UI supports scheduling |
| **Multi-Category Scheduled Reminders** | `AnnouncementReminderService.evaluateAndDispatchReminders` is manual-only; `TEST`, `PENDING_ATTENDANCE`, `CLASS` rows are saved as `SENT` **without sending anything**; `UNRESOLVED_FEES` sends synchronously | Automatic scheduler per centre timezone; genuine dispatch (WhatsApp to parents for `TEST`/`CLASS`/`UNRESOLVED_FEES`, internal/tutor alert or notification log for `PENDING_ATTENDANCE`); no fake `SENT` rows |
| **Auth Activation & Password Reset Email** | `AuthTokenDeliveryService` queues `AUTH_*` outbox events without raw token and stores tokens only in an in-memory `ConcurrentHashMap`; no mail dependency (`pom.xml`) or worker exists | Real SMTP/Mailgun-compatible mail sender inside `identity` (or mail adapter) consuming `AUTH_*` jobs securely; dev inbox preserved behind `dev` profile / `expose-dev-tokens` |
| **Generic Retry & Template UI** | `NotificationService.retryFailedNotification` only re-evaluates eligibility for `ATTENDANCE_ABSENT_FINALIZED`; `WhatsAppLogsView.tsx` hardcodes `eventType: 'ATTENDANCE_ABSENT_FINALIZED'` | Generic retry re-evaluation across all event types; template UI supports all event types; delivery log filters by event type |

---

## 2. Non-Negotiable Architecture Rules

1. **Preserve Modular Boundaries:** Per [ModularBoundariesTest.java](./backend/src/test/java/com/tutorflow/ModularBoundariesTest.java):
   - `notification` **must not** import `fee`, `academic`, `identity`, `report`, or `dashboard`.
   - `identity` **must not** import `notification`, `fee`, `academic`, etc.
   - Use `AuditRecorder.enqueueOutbox(...)` (or domain-level generic outbox payloads + `common` interfaces/ports if needed) so `fee` and `academic` push generic/typed WhatsApp outbox events without `notification` depending back on them.
2. **Preserve Existing Baseline:** Do not rewrite working attendance, fee ledger, RBAC, or tenant-isolation logic. Never modify existing migrations `V1`–`V11`; add new Flyway migrations (`V12__...`, `V13__...`).
3. **Consent & Human-Approval Gates:** Keep `ACTIVE` + `receivesNotifications` + `whatsappEnabled` + `OPTED_IN` + valid phone checks, plus the `APPROVED` human-review gate on AI/tutor remarks (`ACADEMICS_APPROVE_AI`).
4. **No Student/Parent Accounts:** Keep parent delivery purely outbound via WhatsApp + webhook tracking.

---

## 3. Sprint Roadmap Overview

| Sprint | Focus | Est. Duration | Primary Outcome | Status |
| :---: | :--- | :---: | :--- | :---: |
| **11** | Unified WhatsApp Outbox, Generic Retry & Template Governance | 1–2 weeks | All WhatsApp categories run through one durable outbox -> worker -> retry -> webhook pipeline | `[x] Complete` |
| **12** | Missing Parent Workflows: Payment Receipts & Exam Results | 1–2 weeks | Verified payments and published test results automatically notify opted-in parents via WhatsApp | `[x] Complete` |
| **13** | Automated Schedulers, Scheduled Announcements & Real Reminders | 2 weeks | Due fee reminders, scheduled announcements, and test/class/attendance/fee reminders run automatically on schedule without fake `SENT` rows | `[x] Complete` |
| **14** | Auth Email Delivery, UI Wiring & Production Hardening | 1–2 weeks | Real activation/reset email delivery, full frontend controls (scheduling, event filters, template types), and prod TLS/backup verification | `[x] Complete` |

---

## 4. Detailed Sprint Plans

---

### Sprint 11 – Unified WhatsApp Outbox, Generic Retry & Template Governance
**Duration:** 1–2 weeks | **Focus:** Eliminate brittle synchronous `dispatchTemplateNow` paths by routing all WhatsApp messages through `outbox_events` -> `NotificationWorkerService`, and make manual retry + template management work for every event type.

#### Implementation Tasks
1. **Generic WhatsApp Outbox Contract (`notification` + `audit`):**
   - Define a generic WhatsApp outbox event type (e.g., `WHATSAPP_NOTIFICATION_REQUESTED`) or subscribe `NotificationWorkerService` to a unified list (`ATTENDANCE_ABSENT_FINALIZED`, `ATTENDANCE_ABSENT_SUPERSEDED`, `WHATSAPP_NOTIFICATION_REQUESTED`, or typed event constants).
   - Store structured metadata in `outbox_events.payload`: `studentId`, `eventType` (e.g. `FEE_REMINDER_UPCOMING`, `ACADEMIC_REMARK`, `ANNOUNCEMENT_GENERAL`, `PAYMENT_CONFIRMATION`, `TEST_RESULT_PUBLISHED`), `templateCode`, `defaultTemplateName`, `defaultBodyTemplate`, `templateParams`, `referenceType`, `referenceId`, and optional `dedupKey`.
   - Add `reference_type VARCHAR(64)` and `reference_id UUID` (plus nullable `source_outbox_event_id` uniqueness updates if needed) in a new migration `V12__sprint11_unified_notification_outbox.sql` so `notifications` cleanly links to invoices, payments, test results, remarks, or announcements without coupling `notification` to those domain packages.
2. **Refactor `NotificationService` & `NotificationWorkerService`:**
   - Update `NotificationService.buildBaseNotification` to preserve the actual `eventType` from the outbox payload instead of hardcoding `EVENT_ABSENT_FINALIZED`.
   - Add an outbox-enqueue helper on `NotificationService` (e.g., `enqueueStudentWhatsAppNotification(...)` using `AuditRecorder.enqueueOutbox(...)`) that callers in `fee` and `academic` invoke inside their existing `@Transactional` boundaries.
   - Update `NotificationWorkerService.runBatch(...)` to process all subscribed outbox event types and dispatch all queued notifications with exponential backoff (`maxRetries`, `baseRetryDelaySeconds`).
3. **Migrate Existing Direct-Send Callers to Outbox:**
   - **`FeeReminderService.runDueReminders`:** Enqueue outbox event instead of synchronous `dispatchTemplateNow`; create `FeeReminder` in `SCHEDULED`/`QUEUED` state and update `FeeReminder.status` (`SENT` / `FAILED` / `SKIPPED`) cleanly (via callback/reconciliation or status query, without marking `SENT` before worker dispatch).
   - **`AcademicService.sendRemarkToParent`:** Validate `RemarkApprovalStatus.APPROVED` and `StudentStatus.ACTIVE`, enqueue outbox event, set remark status/queued timestamp (or `deliveredAt` updated when worker accepts / keep `queuedForDeliveryAt` + `deliveredAt`).
   - **`AnnouncementReminderService.createOrDispatchAnnouncement(dispatchNow=true)`:** Enqueue outbox event per eligible `ACTIVE` student instead of calling `whatsAppGateway.sendTemplate` inside the HTTP request transaction.
4. **Generic Retry & Pre-Dispatch Guards:**
   - Update `NotificationService.retryFailedNotification(UUID notificationId)` so **any** `FAILED` notification (fee, remark, announcement, payment, result, attendance) re-checks `centre.whatsappEnabled()`, re-runs `resolveGuardianTarget`, re-resolves the `APPROVED` template for `n.getEventType()`, re-renders `renderedMessage`, and re-queues for worker pickup.
   - Keep `ATTENDANCE_CORRECTED` pre-dispatch guard for attendance records; introduce a lightweight pluggable/status-check hook (interface in `notification` implemented by `fee`/`academic`, or `NotificationCancellationPort`) so settled invoices or retracted remarks/cancelled announcements cancel queued notifications before calling Meta API.
5. **Template & Logs API/UI Improvements:**
   - Update `NotificationController` & `NotificationService.getDeliveryDashboard(...)` to support optional `eventType` filter.
   - Update [WhatsAppLogsView.tsx](./frontend/src/features/notifications/WhatsAppLogsView.tsx) so template creation exposes an `Event Type` selector (`ATTENDANCE_ABSENT_FINALIZED`, `FEE_REMINDER`, `PAYMENT_CONFIRMATION`, `TEST_RESULT_PUBLISHED`, `ACADEMIC_REMARK`, `ANNOUNCEMENT`, `SCHEDULE_REMINDER`) instead of hardcoding `ATTENDANCE_ABSENT_FINALIZED`, and displays `eventType` badges + filter in delivery logs.

#### Edge Cases & Failure Scenarios to Verify
- Provider returns transient `429`/`5xx` on a fee reminder, remark, or announcement -> notification transitions `QUEUED` -> backoff retry -> `SENT` (no longer stuck at immediate `FAILED`).
- Duplicate `dispatch-now` or concurrent worker polls -> partial unique indexes on `source_outbox_event_id` prevent duplicate `notifications` rows.
- Guardian opts out or changes phone before manual retry -> `retryFailedNotification` re-resolves primary/fallback guardian and updates phone/template cleanly.
- `ModularBoundariesTest` continues to pass with zero forbidden cross-module imports.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Zero synchronous `whatsAppGateway.sendTemplate` calls left in `FeeReminderService`, `AcademicService`, or `AnnouncementReminderService`; all WhatsApp categories support async outbox queueing, exponential-backoff retries, webhook status updates (`SENT -> DELIVERED -> READ`), and generic manual retry.
- **Deliverables:** `V12__sprint11_unified_notification_outbox.sql`, updated `NotificationService` / `NotificationWorkerService` / `NotificationController`, updated `WhatsAppLogsView.tsx`, and integration tests in `Sprint11UnifiedNotificationsIntegrationTest.java`.

---

### Sprint 12 – Missing Parent Workflows: Payment Confirmations & Marks/Results
**Duration:** 1–2 weeks | **Focus:** Implement the two completely missing `Admin/Tutor -> WhatsApp -> Parent` product workflows: automatic payment receipt confirmation and exam/test result notifications.

#### Implementation Tasks
1. **Payment Confirmation / Receipt WhatsApp (`fee` -> `notification` outbox):**
   - Define `EVENT_PAYMENT_CONFIRMATION = "PAYMENT_CONFIRMATION"` and default template `PAYMENT_RECEIPT_V1` (e.g., `"Hello, payment of {{1}} {{2}} for {{3}} received (Receipt {{4}}). Remaining balance: {{5}} {{6}} ({{7}})."`).
   - Trigger in `PaymentLedgerService`:
     - In `recordPayment(...)`: when `pending == false` (`VerificationStatus.VERIFIED`), enqueue payment confirmation outbox event after saving payment & allocations. When `pending == true` (`PENDING_VERIFICATION`), **do not** notify yet.
     - In `verifyPayment(paymentId, approve=true, ...)`: enqueue payment confirmation outbox event once payment is verified and allocated. (Do not notify on `approve=false` / `REJECTED`.)
   - Respect idempotency (`idempotencyKey` replay on `recordPayment` must not enqueue a second outbox event) and skip inactive/opted-out guardians via standard `NotificationService` pipeline (recorded transparently in `notifications` / Student Communication tab).
   - Add optional per-payment `sendWhatsAppReceipt` flag (default `true` for verified payments) in `RecordPaymentCommand` / [FeesWorkspaceView.tsx](./frontend/src/features/fees/FeesWorkspaceView.tsx) so staff can see receipt notification status.
2. **Marks / Exam Result WhatsApp (`academic` -> `notification` outbox):**
   - Define `EVENT_TEST_RESULT_PUBLISHED = "TEST_RESULT_PUBLISHED"` and default template `TEST_RESULT_V1` (e.g., `"Hello, {{1}} scored {{2}}/{{3}} ({{4}}%, Grade {{5}}) in {{6}} - {{7}} ({{8}})."`), plus an absent-in-test variant or status parameter (`APPEARED` vs `ABSENT`; skip `EXEMPT` or render clearly).
   - Define clear trigger rules in `AcademicService`:
     - When `recordOrReviseResults(testId, publishTest=true, entries)` transitions a test from `DRAFT` to `PUBLISHED`, enqueue result notifications for all recorded students on that test (including previously saved draft results on that test!).
     - When adding/revising results on an **already `PUBLISHED`** test, add an explicit boolean option `notifyParents` (default `true` for newly recorded results, explicit opt-in or toggle for revised marks so accidental typo edits don't spam parents until confirmed) + an explicit endpoint `POST /api/v1/academics/tests/{testId}/notify-results` for re-sending or notifying after draft-to-publish.
   - Deduplicate per `(testId, studentId, notificationVersion/revisionCount)` so repeated clicks do not send duplicate marks messages.
3. **Frontend & Student Profile Visibility:**
   - Update [FeesWorkspaceView.tsx](./frontend/src/features/fees/FeesWorkspaceView.tsx) payment modal & payment history table to show WhatsApp receipt status (linked from `Notification` / communication log) and `sendReceipt` toggle.
   - Update [AcademicsWorkspaceView.tsx](./frontend/src/features/academics/AcademicsWorkspaceView.tsx) test results entry/publish panel with a `"Publish & Notify Parents"` action / `"Notify Parents"` button and per-student notification status indicator.
   - Verify `StudentProfilePanel.tsx` (`Communication` tab via `StudentCommunicationTabPort`) shows Payment Receipt and Test Result WhatsApp messages alongside Absent alerts and Remarks.

#### Edge Cases & Failure Scenarios to Verify
- Offline payment recorded as `PENDING_VERIFICATION` -> zero WhatsApp sent; later verified -> exactly 1 WhatsApp receipt sent; later rejected -> zero WhatsApp sent.
- Duplicate `recordPayment` call with same `Idempotency-Key` -> replays cached response and creates zero duplicate outbox/notification rows.
- Test saved as `DRAFT` -> zero WhatsApp sent; later published with `publishTest=true` -> notifications queued for all eligible active students with recorded marks (`EXEMPT` or `INACTIVE` students handled safely).
- Guardian has `OPTED_IN` missing or `whatsappEnabled = false` -> payment/result save **still succeeds**; `notifications` records `FAILED` (`NO_CONSENT` / `NO_WHATSAPP_ACCOUNT`) for admin visibility.
- Cross-tenant test: Centre A payment/test result never leaks or resolves Centre B guardian/template.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Verified payments and published test results automatically trigger outbox-queued WhatsApp notifications, respect consent/template rules, appear in `WhatsAppLogsView` and Student `Communications` tab, and never block financial/academic saves if WhatsApp fails.
- **Deliverables:** Updated `PaymentLedgerService`, `AcademicService`, `AcademicAndAnnouncementController`, `FeeController`, `FeesWorkspaceView.tsx`, `AcademicsWorkspaceView.tsx`, and `Sprint12PaymentAndResultNotificationsIntegrationTest.java`.

---

### Sprint 13 – Automated Schedulers, Scheduled Announcements & Real Reminders
**Duration:** 2 weeks | **Focus:** Eliminate manual-only reminder endpoints, auto-dispatch scheduled announcements when `scheduledFor <= now`, and fix `evaluateAndDispatchReminders` so reminders are never marked `SENT` without actual delivery.

#### Implementation Tasks
1. **Scheduled Announcement Dispatcher (`academic`):**
   - Add a `@Scheduled` job (configurable via `tutorflow.scheduler.announcements-enabled`, e.g., every 60s) + manual trigger endpoint `POST /api/v1/announcements/dispatch-due` for testing/admin override.
   - Query `announcements` where `status = 'SCHEDULED'` and `scheduledFor <= clock.instant()`.
   - Claim/process each due announcement transactionally:
     - Re-verify each `QUEUED` `AnnouncementRecipient` student is still `ACTIVE` (if deactivated/archived since scheduling, mark `SKIPPED_INACTIVE`).
     - Enqueue outbox WhatsApp event for each active student (`AnnouncementRecipient` gets `notificationId` and transitions `QUEUED -> DISPATCHED/SENT` or tracks delivery via `notifications` status).
     - Transition `Announcement.status` to `DISPATCHED` and set `dispatchedAt`.
   - Ensure `AnnouncementRecipientStatus` / `AnnouncementStatus` cleanly reflects `QUEUED` -> `SENT` / `FAILED` / `SKIPPED_*` (syncing or reading live `NotificationStatus` where `notification_id` is linked).
2. **Automated Fee Reminder Scheduler (`fee`):**
   - Add a `@Scheduled` job (e.g., hourly or daily cron per `tutorflow.scheduler.fee-reminders-enabled`, using `background_job_logs` for run auditability) that iterates active (`ACTIVE`) tenants, computes `todayInZone(centre.timezone())`, refreshes overdue invoices (`FeeBillingService`), and executes `FeeReminderService.runDueRemindersForTenant(tenantId, today, windowDays)` idempotently.
   - Keep `POST /api/v1/fees/reminders/run` working for manual admin runs without duplicating reminders already evaluated for `(tenant_id, invoice_id, reminder_type, scheduled_date)`.
3. **Fix Multi-Category Reminder Evaluation (`AnnouncementReminderService`):**
   - Stop marking `TEST`, `PENDING_ATTENDANCE`, and `CLASS` `ScheduledReminder` rows as `SENT` without sending anything!
   - Implement genuine dispatch per `ReminderKind` (or add `V13__sprint13_scheduler_and_reminders.sql` for `channel` / `notification_id` / `batch_job_locks` if needed):
     - **`TEST` (Upcoming Test):** Enqueue WhatsApp outbox reminder to active enrolled students' eligible guardians in that batch (with idempotency key per `(testId, studentId, targetDate)`).
     - **`CLASS` (Upcoming Class Session):** Enqueue WhatsApp outbox reminder (or opt-in per centre setting `classReminderWhatsappEnabled`) for eligible students in the scheduled session's batch.
     - **`PENDING_ATTENDANCE` (Internal Staff/Tutor Alert):** Persist as an in-app pending-action alert surfaced in Tutor/Admin Dashboard (`GET /api/v1/dashboard/...` or `PENDING_ACTION` status) and optionally email/WhatsApp the assigned tutor if configured—never falsely label as parent WhatsApp `SENT`.
     - **`UNRESOLVED_FEES`:** Delegate to the unified outbox path (or unify with `FeeReminderService` so there aren't two conflicting fee reminder loops sending duplicate messages on the same day!).
   - Wire a `@Scheduled` job to run `evaluateAndDispatchReminders` per active tenant in the centre's timezone (logging each run to `background_job_logs`).
4. **Concurrency / Multi-Instance Safety:**
   - Guard scheduled jobs against duplicate execution (e.g., PostgreSQL advisory lock or `SELECT ... FOR UPDATE SKIP LOCKED` on due `announcements` / `outbox_events` / `notifications`, plus existing unique idempotency constraints).
5. **Frontend Announcement Scheduling UI:**
   - Update [AcademicsWorkspaceView.tsx](./frontend/src/features/academics/AcademicsWorkspaceView.tsx) so users can choose **Send Now** vs **Schedule for Date/Time** (`dispatchNow: false` + `scheduledFor` in centre timezone) instead of hardcoding `dispatchNow: true`, and show `SCHEDULED` vs `DISPATCHED` badges and scheduled time.

#### Edge Cases & Failure Scenarios to Verify
- Announcement scheduled for future timestamp -> stays `SCHEDULED` with `QUEUED` recipients; once clock passes `scheduledFor`, scheduler dispatches once and ignores on next poll.
- Student archived between announcement scheduling and `scheduledFor` -> marked `SKIPPED_INACTIVE`, no WhatsApp sent.
- Two scheduler ticks or two backend replicas run simultaneously -> `SKIP LOCKED` + idempotency unique constraints guarantee zero duplicate reminders/announcements.
- Centre timezone boundary (e.g. `Asia/Kolkata` vs `UTC`) -> due fee reminders and class/test reminders evaluate against the centre's local date, not UTC server date.
- Pending attendance reminder does not show up as a fake WhatsApp `SENT` parent message.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Scheduled announcements auto-dispatch at `scheduledFor`; due fee reminders and test/class/attendance reminders run automatically on schedule; zero `ScheduledReminder` rows are marked `SENT` unless an actual delivery was dispatched; UI supports scheduling future announcements.
- **Deliverables:** `V13__sprint13_scheduler_and_reminders.sql`, scheduled jobs + locking queries, unified fee/scheduled reminder logic, updated `AcademicsWorkspaceView.tsx`, and `Sprint13SchedulersAndRemindersIntegrationTest.java`.

---

### Sprint 14 – Auth Email Delivery, Ops Verification & Release Candidate v1.1
**Duration:** 1–2 weeks | **Focus:** Connect `AUTH_ACTIVATION_EMAIL_REQUESTED` / `AUTH_PASSWORD_RESET_EMAIL_REQUESTED` to a real email sender, add any remaining UI polish, and verify production TLS/backup readiness.

#### Implementation Tasks
1. **Real Auth Email Delivery (`identity` + `spring-boot-starter-mail`):**
   - Add `spring-boot-starter-mail` to [backend/pom.xml](./backend/pom.xml) and configure `spring.mail.*` + `tutorflow.mail.*` (`enabled`, `from-address`, `frontend-base-url`) in `application.yml` / `application-prod.yml` / `.env.example`.
   - Solve raw-token security cleanly while keeping `outbox_events` free of plaintext tokens:
     - Option A (Recommended): Store an encrypted/short-lived delivery payload or dispatch via an `AuthEmailSender` interface (`SmtpAuthEmailSender` when `tutorflow.mail.enabled=true`, `DevNoopAuthEmailSender` in dev/test) triggered reliably with retry/backoff, and update the `AUTH_*` `outbox_events` row status (`DISPATCHED` / `FAILED`) so ops governance (`OpsGovernanceController`) accurately reflects email delivery state instead of leaving `AUTH_*` rows forever `PENDING`!
     - Keep `DevAuthInboxController` and `AuthTokenDeliveryService` in-memory capture strictly gated behind `@Profile("dev")` / `tutorflow.auth.expose-dev-tokens=true` so existing Sprint 1 tests and dev workflows remain intact.
   - Update `EnvironmentStartupValidator` so `prod` profile validates mail configuration when email delivery is enabled.
2. **Ops & Governance Visibility:**
   - Ensure `OpsGovernanceController` / `background_job_logs` exposes recent scheduler runs (WhatsApp worker, fee reminders, announcement dispatcher, scheduled reminders) and failed outbox counts cleanly.
   - Verify [deploy/nginx/tutorflow.conf](./deploy/nginx/tutorflow.conf) TLS server block / certificate mount instructions in [docker-compose.prod.yml](./docker-compose.prod.yml) and verify [scripts/ops/backup_postgres.sh](./scripts/ops/backup_postgres.sh) + [scripts/ops/restore_verify_drill.sh](./scripts/ops/restore_verify_drill.sh) against a real container run (plus document cron/systemd timer setup in ops runbook).
3. **Full End-to-End Regression & Smoke Verification:**
   - Run full backend Maven test suite (`Sprint1`–`Sprint14` + `ModularBoundariesTest`).
   - Run frontend typecheck/build/tests (`npm run build`, lint/test).
   - Execute end-to-end API/UI smoke checklist covering all 7 parent notification categories + auth email activation/reset.

#### Edge Cases & Failure Scenarios to Verify
- SMTP server unreachable during registration or password reset -> error logged/retried without crashing `AuthService` or leaking raw token in logs/outbox.
- Production startup with missing `TUTORFLOW_MAIL_*` when mail enabled -> fails fast in `EnvironmentStartupValidator`.
- Dev/test profiles with `tutorflow.mail.enabled=false` -> all existing `Sprint1AuthAndTenantIsolationIntegrationTest` assertions pass unchanged.
- Duplicate webhook deliveries and retry exhaustion across all new notification types (`PAYMENT_CONFIRMATION`, `TEST_RESULT_PUBLISHED`, `FEE_REMINDER_*`, `ANNOUNCEMENT_*`, `ACADEMIC_REMARK`).

#### Acceptance Criteria & Deliverables
- **Acceptance:** Account activation and password reset send real emails in SMTP-enabled environments without storing plaintext tokens in `outbox_events` or `audit_logs`; all `AUTH_*` outbox events transition out of `PENDING`; full Sprint 1–14 test suite passes; production TLS and PostgreSQL backup/restore drill verified.
- **Deliverables:** `pom.xml` mail dependency, `AuthEmailSender` implementation, `EnvironmentStartupValidator` updates, verified `deploy/` & `scripts/ops/` runbook updates, and `Sprint14AuthEmailAndE2EIntegrationTest.java`.

---

## 5. Recommended Execution Order & Verification Gates

1. **Execute strictly in order (Sprint 11 -> 12 -> 13 -> 14):**
   - Sprint 11 builds the unified outbox/retry backbone so Sprint 12 (Payment & Result triggers) and Sprint 13 (Schedulers) never add new synchronous gateway calls.
2. **After every sprint:**
   - Run `cd backend && ./mvnw test` (or `mvn test`) including `ModularBoundariesTest`.
   - Run `cd frontend && npm run build` (and any configured lint/test scripts).
   - Record a sprint audit report in `docs/audits/SPRINT_<N>_AUDIT.md` using the template in [SPRINT_PLAN.md](./SPRINT_PLAN.md#L437-L449).
