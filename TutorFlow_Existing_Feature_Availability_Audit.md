# TutorFlow Existing Feature Availability Audit (Read-Only)

## 1. Executive summary
- Read-only audit only (no code/config/data changes, no git write ops, no tests run). Evidence from source, migrations, configs, docs, and tests present.
- Stack: Spring Boot 3.5/Java 21 modular monolith + PostgreSQL/Flyway (`backend/pom.xml`, `backend/src/main/resources/db/migration/*`) and React/Vite frontend (`frontend/package.json`).
- Core admin/tutor tenant-scoped management is largely implemented (auth/sessions/RBAC, students/guardians, batches/timetable, attendance, fees ledger, academics, reports, WhatsApp logs UI). 
- Intended workflow `Admin/Tutor action -> backend save -> notification workflow -> WhatsApp -> delivery status` is **partial/disconnected**: only absent-attendance notifications are durably outbox-queued and worker-dispatched; fee reminders/announcements/remarks are sent synchronously (no outbox worker/retry pipeline), several notification categories are missing/not automated, and scheduled announcements/reminders are not auto-dispatched.

## 2. Overall feature availability table

| Feature | Backend | Frontend | Database | Tests | End-to-end status | Evidence |
|---|---|---|---|---|---|---|
| Centre registration/login/activation/reset/sessions | Yes | Yes | Yes | Yes (not run) | IMPLEMENTED (email delivery partial) | `identity/web/AuthController.java`, `identity/service/AuthService.java`, `security/SecurityConfig.java`, `V3__sprint1_tenant_auth_security.sql`, `frontend/src/features/auth/AuthPortal.tsx`, `Sprint1AuthAndTenantIsolationIntegrationTest.java` |
| Admin/Tutor roles, RBAC, tenant isolation | Yes | Partial | Yes | Yes (not run) | IMPLEMENTED | `identity/service/TutorAccountService.java`, `identity/web/TutorAccountController.java`, `common/tenant/TenantContext*.java`, `identity/security/JwtAuthenticationFilter.java`, `V2/V6` migrations, `Sprint4AdminTutorModesIntegrationTest.java` |
| Student/guardian management | Yes | Yes | Yes | Yes (not run) | IMPLEMENTED | `student/web/StudentController.java`, `student/web/GuardianController.java`, `student/service/*`, `V4__sprint2_student_guardian_schema.sql`, `frontend/src/features/students/*`, `Sprint2StudentGuardianIntegrationTest.java` |
| Batches/timetable/enrollment | Yes | Yes | Yes | Yes (not run) | IMPLEMENTED | `batch/web/BatchController.java`, `timetable/web/TimetableController.java`, `batch/service/BatchService.java`, `timetable/service/TimetableService.java`, `V5__sprint3_batch_timetable_schema.sql`, `Sprint3BatchTimetableIntegrationTest.java` |
| Attendance + correction/finalization | Yes | Yes | Yes | Yes (not run) | IMPLEMENTED (WhatsApp handoff partial) | `attendance/web/AttendanceController.java`, `attendance/service/AttendanceService.java` (`EVENT_ABSENT_FINALIZED` outbox), `V7__sprint5_attendance_schema.sql`, `frontend/src/features/attendance/*`, `Sprint5AttendanceIntegrationTest.java` |
| WhatsApp absent alerts pipeline | Yes | Yes (logs/templates) | Yes | Yes (not run) | PARTIALLY IMPLEMENTED | `notification/service/NotificationService.java`, `NotificationWorkerService.java`, `WhatsAppCloudApiGateway.java`, `web/NotificationController.java`, `web/WhatsAppWebhookController.java`, `V8__sprint6_whatsapp_notifications_schema.sql`, `Sprint6WhatsAppAutomationIntegrationTest.java` |
| Fees/invoices/payments/adjustments/reminders | Yes | Yes | Yes | Yes (not run) | PARTIALLY IMPLEMENTED (reminder dispatch disconnected) | `fee/web/FeeController.java`, `fee/service/FeeBillingService.java`, `PaymentLedgerService.java`, `FeeReminderService.java`, `V9__sprint7_fees_payments_schema.sql`, `frontend/src/features/fees/*`, `Sprint7FeesPaymentsIntegrationTest.java` |
| Academics/tests/marks/remarks/AI draft | Yes | Yes | Yes | Yes (not run) | PARTIALLY IMPLEMENTED (no auto result/marks WhatsApp) | `academic/web/AcademicAndAnnouncementController.java`, `academic/service/AcademicService.java`, `V11__sprint9_academics_announcements_schema.sql`, `frontend/src/features/academics/*`, `Sprint9AcademicsAndAdvancedIntegrationTest.java` |
| Reports/exports | Yes | Yes | Yes | Yes (not run) | IMPLEMENTED | `report/web/ReportController.java`, `report/service/*Exporter*.java`, `V10__sprint8_reports_schema.sql`, `frontend/src/features/reports/*`, `Sprint8ReportsIntegrationTest.java` |
| Announcements/scheduled reminders | Yes | Partial (academics screen) | Yes | Yes (not run) | DISCONNECTED/PARTIAL | `academic/service/AnnouncementReminderService.java`, `AcademicAndAnnouncementController.java`, `V11...`, no scheduler/worker consumer |
| Security/ops/deployment | Yes | N/A | Yes | Partial (not run) | PARTIALLY IMPLEMENTED | `SecurityConfig.java`, `JwtAuthenticationFilter.java`, `EnvironmentStartupValidator.java`, `AuditRecorder.java`, `docker-compose*.yml`, `deploy/nginx`, `Sprint10SecurityAndResilienceIntegrationTest.java` |

## 3. Authentication and access audit
- **Registration/login/activation/reset/sessions:** Implemented. `AuthController` exposes register/activate/resend/login/refresh/logout/logout-all/sessions/password reset/me (`/api/v1/auth/*`). `AuthService` validates password/rate limits, creates pending tenant+owner+CENTRE_ADMIN membership, issues hashed activation/reset tokens, activates tenant/user, issues JWT+refresh session, rotates refresh, revokes sessions (`identity/service/AuthService.java`).
- **Account activation/password reset email delivery:** PARTIALLY IMPLEMENTED / DISCONNECTED. `AuthTokenDeliveryService` enqueues outbox events (`AUTH_ACTIVATION_EMAIL_REQUESTED`/`AUTH_PASSWORD_RESET_EMAIL_REQUESTED`) and stores token in in-memory dev capture only; no worker/mailer consumes these outbox events. Dev-only inbox endpoint exists (`identity/web/DevAuthInboxController.java`, profile `dev`). `tutorflow.auth.expose-dev-tokens` default false, true in dev (`application*.yml`).
- **Roles/RBAC:** Implemented. `TutorAccountService`/`TutorAccountController` manage tutor accounts, role/permission overrides, self-tutor mode, disable/reactivate (`/api/v1/centre/tutors*`, `/permissions`). `CentreMemberService` protects last active admin and revokes sessions on disable.
- **Tenant isolation:** Implemented. `JwtAuthenticationFilter` validates JWT against server-side session/user/membership/tenant (`UserAuthorityResolver`), binds `TenantContextHolder`, rejects mismatched `X-Tenant-Id`/`tenantId` hints; services/controllers scope by `TenantContextHolder.requireTenantId()` and tenant-aware repository queries.
- **Tutor assignment/access restrictions:** Implemented. Batch/timetable/attendance/academics/report scoping checks assigned tutor/batch (`BatchService.requireAccessibleBatch`, `TimetableService.requireAccessibleSessionForAttendance`, report scope checks).

## 4. Student and guardian audit
- **Student CRUD/lifecycle:** Implemented. `StudentController` supports create/list/get/profile/update/deactivate/archive/anonymize/rejoin (`/api/v1/students...`); `StudentService` handles admission uniqueness, idempotent create, lifecycle/audit, profile tabs.
- **Guardian management/contact/links:** Implemented. `GuardianController` create/list/get/update; `StudentController` link/update/unlink guardian. `GuardianService` validates/normalizes phones (`PhoneValidator`), stores WhatsApp enabled/number, consent status/source/time, preferred language, primary/fallback ordering (`StudentGuardian.isPrimaryContact`).
- **Multiple guardians + primary/secondary:** Implemented (`student_guardians` table/entity; link/unlink/update endpoints; primary/fallback selection in `NotificationService.resolveGuardianTarget`).
- **Consent/preferences:** Implemented in model and notification eligibility checks (ACTIVE + receivesNotifications + whatsappEnabled + OPTED_IN + valid phone).
- **Student profile tabs/history:** Implemented backend aggregation (`StudentService.getStudentProfile` includes batch/attendance/communications/fees/academics tabs via ports); frontend `StudentProfilePanel.tsx`.
- **Not required / not missing:** Student login and parent portal (intentionally absent).

## 5. Batch and timetable audit
- **Batch CRUD/enrollment/tutor assignment:** Implemented (`BatchController`, `BatchService`). Capacity checked on create/update/enroll; enrollment/withdraw/transfer with effective dates; student cannot be double-active in same batch.
- **Timetable/sessions/holidays/rescheduling:** Implemented (`TimetableController`, `TimetableService`) with recurring schedules, deterministic generation, holidays, one-off session, cancel/reschedule, eligible-student lookup by session date.
- **Conflict detection:** Implemented/guarded in service layer (schedule/session/tutor conflict checks in `TimetableService`/`BatchService`, `TimeWindowHelper`); room conflict behavior evidenced by schedule/session validation code paths (not runtime-verified).
- **Frontend:** `BatchesWorkspaceView.tsx`, `BatchDetailPanel.tsx`.

## 6. Attendance audit
- **Tutor/admin access to assigned batches:** Implemented via batch access checks and attendance session access (`AttendanceService` uses `TimetableService.requireAccessibleSessionForAttendance`).
- **Marking/statuses/correction/finalization/history:** Implemented. Status enum includes `PRESENT/ABSENT/LATE/LEAVE` (`attendance/domain/AttendanceStatus.java`). Draft save, idempotent finalize (`Idempotency-Key`), correction with reason/version conflict checks, daily/batch/student history endpoints (`AttendanceController`, `AttendanceService`).
- **Automatic notification event after finalize:** Implemented for absent records only. `AttendanceService.saveOrFinalizeSession` creates `OutboxEvent` `ATTENDANCE_ABSENT_FINALIZED` per absent finalized record; corrections enqueue superseding/cancel logic.
- **Reaches WhatsApp sending workflow:** PARTIALLY IMPLEMENTED end-to-end for absent alerts. `NotificationWorkerService` polls pending outbox events and only handles `ATTENDANCE_ABSENT_FINALIZED`/`ATTENDANCE_ABSENT_SUPERSEDED`, then creates notifications and dispatches via `WhatsAppCloudApiGateway`; webhook updates statuses. Depends on scheduler enabled and valid WhatsApp config.

## 7. WhatsApp integration audit (HIGH PRIORITY)
- **Provider/config:** Implemented adapter `WhatsAppCloudApiGateway` (Meta Cloud API mode + SANDBOX fallback), config `WhatsAppProperties` (`mode/apiBaseUrl/phoneNumberId/accessToken/appSecret/verifyToken/scheduler/maxRetries/baseRetryDelaySeconds`). Secrets are server-side config/env (`application*.yml`, `EnvironmentStartupValidator` checks prod CLOUD_API secrets). No frontend secret exposure observed.
- **Templates/consent/recipient selection:** Implemented in `NotificationService` (template CRUD/list, default approved absent template auto-ensure, approval/active checks; guardian target resolution primary-first then fallback, consent/whatsapp/phone validation, failure codes).
- **Queue/outbox/retry/idempotency:** Partial. Durable outbox+worker exists only for attendance absent events (`OutboxEvent` + `NotificationWorkerService` + `REQUIRES_NEW` processing). Notifications/attempts tables exist; duplicate prevention via unique outbox/guardian indexes and provider message id unique index. Retry/backoff for worker-dispatched notifications implemented.
- **Webhook/security:** Implemented. `WhatsAppWebhookController` verifies challenge token and HMAC-SHA256 `X-Hub-Signature-256` via `NotificationService.verifyWebhookSignature`; idempotent webhook event keys stored in `webhook_events`.
- **Delivery tracking/admin visibility:** Implemented. Statuses supported: `PENDING, QUEUED, SENT, DELIVERED, READ, FAILED, CANCELLED`; attempt outcomes `ACCEPTED/TRANSIENT_FAILURE/PERMANENT_FAILURE`; dashboard/list/dispatch-now/manual retry endpoints + frontend `WhatsAppLogsView.tsx`.
- **Disconnected/incomplete links:**
  - `NotificationWorkerService` subscribes only to absent attendance event types; no worker path for fee/announcement/academic/payment notifications.
  - `retryFailedNotification` only rehydrates/revalidates attendance-absent records (`attendanceRecordId`, `EVENT_ABSENT_FINALIZED`) — not generic for other event types.
  - `FeeReminderService` and `AnnouncementReminderService`/`AcademicService.sendRemarkToParent` call `NotificationService` direct-send methods (synchronous) that create notification and call gateway immediately; failures are recorded but not queued for worker retry/backoff.
  - No automatic payment-confirmation WhatsApp send in `PaymentLedgerService` (records receipt/payment only).
  - No automatic marks/results WhatsApp send on test/result publish (`AcademicService` records/revises/publishes but no notification call).

### End-to-end traces (requested)
- **Absent attendance:** `AttendanceController.finalize` -> `AttendanceService.saveOrFinalizeSession` (save/finalize + outbox `ATTENDANCE_ABSENT_FINALIZED`) -> `outbox_events` -> `NotificationWorkerService` poll -> `NotificationService.processSingleOutboxEvent` (guardian/template/consent checks, create notification) -> `NotificationService.deliverSingleNotification` -> `WhatsAppCloudApiGateway.sendTemplate` -> `notification_attempts`/status -> `WhatsAppWebhookController` (signature verified) -> `NotificationService.ingestWebhookPayload` status update -> `NotificationController`/`WhatsAppLogsView`.
- **Fee reminder:** `FeeController /reminders/run` -> `FeeReminderService.runDueReminders` -> `NotificationService.sendFeeReminderNotification` -> direct gateway send + notification/attempt record (no outbox/worker). Status visible in notifications/dashboard; fee reminder log stored.
- **Academic remark:** `AcademicAndAnnouncementController /remarks/{id}/send-parent` -> `AcademicService.sendRemarkToParent` (approval/parent-visible gate) -> `NotificationService.sendDirectStudentWhatsApp` -> direct gateway send (no outbox/worker).
- **Announcement:** `AcademicAndAnnouncementController /announcements` -> `AnnouncementReminderService.createOrDispatchAnnouncement` -> if dispatch now: direct sends per student and recipient rows; if scheduled: announcement/recipient rows queued, no dispatcher.
- **Payment confirmation:** `FeeController /payments` -> `PaymentLedgerService.recordPayment` (receipt/allocations/audit) -> **no notification workflow**.
- **Marks/results:** `AcademicAndAnnouncementController` test/result endpoints -> `AcademicService` save/publish/revise -> **no notification workflow**.

## 8. Fees and payments audit
- **Implemented:** fee structures/discounts, monthly/custom invoice generation, invoice numbering (`INV-...`), partial/full allocations, payment methods cash/UPI/bank transfer/manual, payment history, receipts (`RCPT-...`), balance calculation, due/overdue refresh/late-fee application, reminder evaluation endpoint, refunds/reversals/waivers/late-fee adjustments, reconciliation (`FeeController`, `FeeBillingService`, `PaymentLedgerService`, `FeeReminderService`, `V9` schema).
- **Audit history:** financial actions recorded via `AuditRecorder` (`FEE_*`, `FEE_PAYMENT_*` etc.).
- **WhatsApp:** fee reminders can send WhatsApp only when manually run; no automatic scheduler. Payment confirmation/receipt WhatsApp is missing (no notification integration in `PaymentLedgerService`).

## 9. Academics and marks audit
- **Implemented:** subjects/tests/marks entry & revision with reason, result calculation/grade/pass, analytics, student academic history/tab, tutor remarks, AI draft generation, approval/review gate before parent visibility/send (`AcademicService`, `AcademicAndAnnouncementController`).
- **End-to-end gaps:** no automatic WhatsApp result notification after marks publish/record; parent send exists only for approved remarks via manual endpoint. “Academic remarks notifications” are manual-send, not automatic.

## 10. Reports and announcements audit
- **Reports:** Implemented endpoints for daily/monthly attendance, finance, centre admin, student report, direct export PDF/XLSX/CSV, async snapshot jobs/download (`ReportController`, `ReportAggregationService`, `ReportJobService`, PDF/Excel exporters). RBAC enforced.
- **Announcements:** Backend supports create/list, audience scopes (centre/batch/custom), duplicate idempotency key, inactive/opt-out filtering, recipient delivery rows. But scheduled announcements are not auto-dispatched; `dispatchNow=false` leaves recipients queued.
- **Scheduled reminders:** `evaluateAndDispatchReminders` endpoint exists; it sends unresolved-fee reminders immediately during evaluation but only records test/pending-attendance/upcoming-class reminders as `SENT` rows without actual notification dispatch; no scheduler invokes it.
- **Frontend:** `ReportsWorkspaceView.tsx` present; announcements UI appears embedded in academics workspace (no dedicated announcements screen).

## 11. Security and reliability audit
- **Security:** stateless JWT + server-side session validation + tenant context + tenant-hint rejection (`SecurityConfig`, `JwtAuthenticationFilter`), method RBAC (`@PreAuthorize`), BCrypt passwords, rate limiting in auth flows, audit logs (`AuditRecorder`), webhook HMAC verification.
- **Sensitive info:** WhatsApp secrets in server config/env; startup validator blocks placeholder prod secrets/wildcard CORS and enforces JWT secret rules (`EnvironmentStartupValidator`, `application-prod.yml`).
- **Reliability:** outbox/attempt tables and worker exist for attendance notifications; idempotency keys used for some operations (attendance finalize, student create, payment record, announcements). But notification worker scope is narrow; no scheduler for fee reminders/announcement dispatch/reminder evaluation; direct-send paths bypass retry queue.
- **Transactions/concurrency:** many service methods transactional; worker uses per-item `REQUIRES_NEW`; duplicate protections present (unique indexes). Runtime concurrency not verified.
- **Ops:** Dockerfiles/compose/prod compose/nginx config present (`docker-compose.yml`, `docker-compose.prod.yml`, `deploy/nginx`, Dockerfiles). HTTPS/TLS termination not fully evidenced in repo config alone (nginx conf present but cert/prod TLS setup not fully audited) — UNVERIFIED.
- **Backups/recovery:** backup volume mount (`./backups`) in prod compose; no automated backup/restore scripts/jobs evidenced beyond mount — PARTIAL/UNVERIFIED.
- **Tests:** JUnit integration/unit tests exist across modules (`Sprint1..10` etc.) but were **not executed** in this audit.

## 12. Missing and incomplete features
- Missing: automatic payment confirmation/receipt WhatsApp notification.
- Missing: automatic marks/exam result WhatsApp notification.
- Missing: real email delivery provider/worker for activation/password reset (outbox events queued only; dev inbox in-memory).
- Incomplete: WhatsApp template support is generic but operationally centered on absent template/defaults; other categories rely on direct-send templates ensured ad hoc.
- Incomplete: scheduled announcements dispatch (queued recipients not processed later).
- Incomplete: scheduled reminder evaluation is manual endpoint; some reminder kinds recorded as SENT without actual message send.
- Incomplete: generic retry/replay for non-attendance notifications.
- Missing by design (not required): parent/student login portals/accounts.

## 13. Disconnected workflows
- `AttendanceService` outbox -> `NotificationWorkerService` (absent/superseded only) -> WhatsApp: **connected (partial)**.
- `FeeReminderService.runDueReminders` -> `NotificationService.sendFeeReminderNotification` -> direct gateway send: **connected but bypasses outbox/worker scheduler/retry**.
- `PaymentLedgerService.recordPayment/verifyPayment` -> WhatsApp: **disconnected/missing**.
- `AcademicService` result record/publish -> WhatsApp: **disconnected/missing**.
- `AcademicService.sendRemarkToParent` -> `NotificationService.sendDirectStudentWhatsApp` -> direct gateway send: **manual path connected; no automation/queue worker**.
- `AnnouncementReminderService.createOrDispatchAnnouncement(dispatchNow=false)` -> future dispatch: **disconnected** (no scheduler/worker).
- `AnnouncementReminderService.evaluateAndDispatchReminders` -> actual sends for tests/pending attendance/upcoming classes: **disconnected** (rows saved as SENT, no send). Unresolved-fee branch sends directly.
- `AuthTokenDeliveryService` outbox (`AUTH_*`) -> email sender: **disconnected** (no consumer; dev in-memory inbox only).

## 14. Existing implementation that must be preserved
- Modular monolith boundaries/packages and existing domain services/controllers/repos.
- Tenant isolation model (`TenantContextHolder`, JWT session-bound tenant resolution, tenant-scoped queries).
- Auth/session/token-hash/rate-limit design (`AuthService`, `JwtService`, `AuthSession`/`AuthToken`).
- Attendance finalization + audited correction + absent outbox/idempotency design.
- Fee ledger immutability/adjustment/reconciliation approach and receipt/invoice numbering.
- WhatsApp notification/audit tables, webhook signature verification, and delivery status model.
- Existing Flyway migrations and test suites (use as baseline; do not rewrite).

## 15. Recommended implementation phases (smallest safe, priority order)
1. **Unify WhatsApp dispatch pipeline:** route fee reminders, academic remarks, announcements, payment/result notifications through one outbox-backed notification event type/worker path; make `retryFailedNotification` generic.
2. **Complete missing notification categories:** add payment confirmation/receipt and marks/results triggers (with consent/approval/template checks) using existing notification service.
3. **Wire schedulers/dispatchers:** scheduled job for due fee reminders, announcement dispatch for scheduled/queued recipients, and reminder evaluation dispatch (or avoid "SENT" placeholder rows until actually sent).
4. **Auth email delivery:** add real mail sender consuming `AUTH_*` outbox events; keep dev inbox behavior behind dev-only config.
5. **Hardening/verification:** add/extend integration tests for new event types, worker retries/idempotency, scheduler behavior, and webhook status transitions; verify prod TLS/nginx cert config and backup/restore runbook.

## 16. WhatsApp workflow summary

| Parent notification | Trigger | Recipient selection | WhatsApp integration | Delivery tracking | Status |
|---|---|---|---|---|---|
| Attendance | Manual attendance finalize (`POST /api/v1/attendance/sessions/{id}/finalize`) | Primary/fallback guardian; ACTIVE + receivesNotifications + WhatsApp enabled + OPTED_IN + valid phone | Outbox `ATTENDANCE_ABSENT_FINALIZED` -> worker -> Cloud API/SANDBOX | notifications/attempts/webhook statuses, admin dashboard, retry | PARTIAL (end-to-end path exists) |
| Absence | Same as attendance absent; correction can supersede/cancel | Same guardian resolution | Outbox supersede/cancel handling + worker | CANCELLED/FAILED/SENT/DELIVERED/READ tracked | PARTIAL |
| Marks/results | No automatic trigger (results recorded/published only) | N/A | Missing | Missing | MISSING |
| Academic remarks | Manual send (`POST /api/v1/academics/remarks/{id}/send-parent`) after approval | Guardian resolution + consent/phone checks | Direct synchronous send (no outbox/worker) | Notification/attempt recorded; webhook updates possible | PARTIAL/DISCONNECTED |
| Fee reminders | Manual run (`POST /api/v1/fees/reminders/run`) | Guardian resolution + consent/phone checks | Direct synchronous send (no outbox/worker/scheduler) | fee_reminders + notification/attempt/webhook statuses | PARTIAL/DISCONNECTED |
| Payment confirmation | Payment record/verify only | N/A | Missing | Receipt/payment ledger only; no WhatsApp record | MISSING |
| Announcements | Manual create/dispatch (`POST /api/v1/announcements`) | Audience expanded to students; inactive/opt-out skipped | Immediate dispatch sends directly; scheduled announcements not auto-dispatched | announcement_recipients + notifications (immediate only) | PARTIAL/DISCONNECTED |

## 17. Final recommendations / verdict
- **What already works:** tenant-scoped admin/tutor auth & RBAC, student/guardian management, batches/timetable, attendance capture/correction/history, fee ledger/reconciliation, academics/reporting core, WhatsApp absent-alert pipeline foundations (templates, consent checks, outbox/worker, webhook status tracking, admin logs UI).
- **What needs connection/completion:** unify all WhatsApp categories onto durable outbox+worker+scheduler path; implement scheduled announcement/reminder dispatch; add missing payment-confirmation and marks/results notifications; wire auth email delivery consumer.
- **Critical risks/gaps:** notification categories implied by product workflow are incomplete/misleadingly “sent” in some reminder rows; direct-send paths lack worker retry semantics; no automated scheduler coverage for reminders/announcements.
- **Do not do:** no rewrites of working modules, no parent/student portals/accounts, no schema/data mutation as part of audit.

**Verdict:** TutorFlow’s intended `Admin/Tutor -> WhatsApp -> Parent` workflow is **PARTIAL / DISCONNECTED** (absent-attendance is the only substantially end-to-end automated path; other categories are manual, synchronous, scheduled-but-undispatched, or missing).