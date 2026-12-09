# Sprint 6 Audit Report — WhatsApp Automation

- **Scope:**
  - Integrate official Meta WhatsApp Business Platform / Cloud API via server-side credentials (`WhatsAppProperties` & `WhatsAppCloudApiGateway`) plus offline `SANDBOX` mode for dev and automated test runs.
  - Approved template management (`DRAFT`, `PENDING_APPROVAL`, `APPROVED`, `REJECTED`; default `ABSENT_ALERT_V1`) and guardian opt-in / consent / notification-preference resolution with eligible secondary-guardian fallback.
  - Consume durable `OutboxEvent` rows emitted by attendance finalization (`ATTENDANCE_ABSENT_FINALIZED`) and corrections (`ATTENDANCE_ABSENT_SUPERSEDED`) asynchronously in independent transaction boundaries without blocking attendance saves.
  - Track all 7 notification lifecycle states (`PENDING`, `QUEUED`, `SENT`, `DELIVERED`, `READ`, `FAILED`, `CANCELLED`), immutable attempt history (`notification_attempts`), and exponential backoff retries for transient failures (`429 RATE_LIMITED`, `5xx PROVIDER_OUTAGE`) until `max_retries` (`RETRY_EXHAUSTED`).
  - Process public provider webhooks (`GET` challenge verify token + `POST /api/v1/webhooks/whatsapp` with constant-time `X-Hub-Signature-256` HMAC-SHA256 validation and `webhook_events` deduplication).
  - Expose Admin WhatsApp Logs & Templates UI, live Student Profile Communications tab, Centre Settings `whatsappEnabled` toggle, and Dashboard queued alert counts.

- **Implementation:**
  - **Flyway Migration (`V8__sprint6_whatsapp_notifications_schema.sql`):** Added `notification_templates`, `notifications`, `notification_attempts`, and `webhook_events` tables along with composite tenant foreign keys and partial unique idempotency indexes (`uq_notifications_outbox_event_guardian`, `uq_notifications_outbox_event_no_guardian`, `uq_notifications_provider_message_id`, `uq_webhook_events_provider_key`).
  - **Backend (`backend/`):**
    - `notification`: Added `WhatsAppProperties`, `TemplateApprovalStatus`, `NotificationStatus`, `AttemptOutcome`, `NotificationTemplate`, `Notification`, `NotificationAttempt`, `WebhookEvent`, repositories, `WhatsAppGateway`, `WhatsAppCloudApiGateway`, `NotificationDtos`, `NotificationService` (implementing `StudentCommunicationTabPort` and outbox/delivery/webhook logic), `NotificationWorkerService` (`@Scheduled` worker & manual tenant queue drainer), `NotificationController` (`/api/v1/notifications/*`), and `WhatsAppWebhookController` (`/api/v1/webhooks/whatsapp`).
    - `tenant`, `student`, `audit`, `dashboard`, `identity`, `common`: Extended `TenantService`/`CentreController` with `whatsappEnabled` toggle; added `PhoneValidator.tryNormalize`, `GuardianService.findMessagingTargetsForStudent`, `StudentService.findStudentBriefsForTenant`, and `StudentCommunicationTabPort`; added event-type-filtered outbox polling methods on `OutboxEventRepository`; permitted webhook routes in `SecurityConfig` and `JwtAuthenticationFilter`; wired `DashboardService` Sprint 6 readiness & queued counts; enabled `@EnableScheduling`; updated `ModularBoundariesTest` boundaries.
  - **Frontend (`frontend/`):**
    - Added `notificationsApi.ts` and `WhatsAppLogsView.tsx` (7-state status counters, status filters, manual `Process Queue Now` dispatch, failed notification retry trigger, attempt/failure details, and template creation/approval controls).
    - Updated `authApi.ts` (`UpdateCentrePayload.whatsappEnabled`), `CentreSettingsView.tsx` (automated WhatsApp notifications toggle), `StudentProfilePanel.tsx` (live `communications.messages` list), `AppShell.tsx` (`whatsapp` permission filter), `AdminDashboardView.tsx` (WhatsApp Logs link), and `App.tsx` (route wiring).
  - **Documentation:** Updated `docs/ERD.md`, `docs/API_CONVENTIONS.md`, and `SPRINT_PLAN.md` (marked `Guardian Messaging` resolved and Milestone 3 complete).

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `127.0.0.1:5433`):**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `Sprint2StudentGuardianIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint3BatchTimetableIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint4AdminTutorModesIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint5AttendanceIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint6WhatsAppAutomationIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `WhatsAppCloudApiGatewayTest`: **4 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest`: **7 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `PhoneValidatorTest`: **1 passed, 0 failed, 0 skipped**
    - `TimeWindowHelperTest`: **1 passed, 0 failed, 0 skipped**
    - **Backend Total:** **37 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **9 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - **Invalid phone, no WhatsApp, no consent & fallback:** Missing consent (`NO_CONSENT`), disabled WhatsApp (`NO_WHATSAPP_ACCOUNT`), invalid phone (`INVALID_PHONE`), and ineligible primary guardians are handled deterministically — falling back automatically to eligible secondary guardians when available or recording explicit `FAILED` status with failure codes and retry support after remediation.
  - **Siblings & preferences:** Sibling students sharing the same eligible guardian each receive independent notifications without collision or suppression.
  - **Outbox deduplication & worker crash recovery:** Resetting a processed `OutboxEvent` back to `PENDING` creates `0` duplicate notifications (`uq_notifications_outbox_event_guardian`), and non-notification outbox event types are preserved for future modules.
  - **Template governance:** `DRAFT`/`REJECTED` matching templates fail fast with `UNAPPROVED_TEMPLATE`; approving the template and triggering manual retry sends cleanly (and `ABSENT_ALERT_V1` seeds automatically whenever absent from a tenant even if custom draft templates were created earlier).
  - **Transient errors, rate limits, outage, credentials & retry exhaustion:** `WhatsAppCloudApiGatewayTest` verifies `429 RATE_LIMITED` (`Retry-After`), `503`/`ResourceAccessException` `PROVIDER_OUTAGE`, `401`/`190` `INVALID_CREDENTIALS`, `132001` `UNAPPROVED_TEMPLATE`, and `131026` `NO_WHATSAPP_ACCOUNT`; integration tests verify 3-attempt transient backoff success, `RETRY_EXHAUSTED` after `max_retries`, immediate non-retried failure on `INVALID_CREDENTIALS`, and non-blocking attendance finalization when gateway calls fail.
  - **Post-finalization correction reconciliation:** Correcting `ABSENT -> PRESENT` cancels `PENDING` outbox rows (`ATTENDANCE_ABSENT_FINALIZED`) and cancels already-queued `QUEUED` notifications (`ATTENDANCE_CORRECTED`) on `ATTENDANCE_ABSENT_SUPERSEDED`.
  - **Webhook HMAC security & idempotency:** Challenge handshake (`403` invalid token / `200` valid challenge), `POST` signature check (`401` invalid HMAC), duplicate webhook skip (`duplicateSkipped = 1`), ordered state transitions (`SENT -> DELIVERED -> READ`), and ignore stale out-of-order `sent` updates after `READ`.

- **Security:**
  - Server-side `WhatsAppProperties` never exposed in API DTOs or frontend code.
  - Constant-time `MessageDigest.isEqual` verification of `X-Hub-Signature-256` HMAC-SHA256 webhook signatures.
  - Admin-only RBAC enforced on `/api/v1/notifications/*` (`403 FORBIDDEN` for tutors) and cross-tenant isolation enforced (`404` on other tenants' notification IDs).
  - Secret hygiene clean (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `localhost:5433` via `TUTORFLOW_TEST_DB_URL`; CI runs on Java 21 with Docker/Testcontainers.

- **Regression:**
  - All Sprint 0, Sprint 1, Sprint 2, Sprint 3, Sprint 4, and Sprint 5 backend & frontend unit/integration/UI suites re-executed and passed (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 6 tasks, edge cases, Milestone 3 deliverables, and Definition of Done checks verified.

- **Checkpoint:**
  - **Implementation Commit Hash:** `2aaac4f`
  - **Commit Message:** `feat(sprint-6): implement WhatsApp Business Cloud API automation, HMAC webhooks, retries, and Admin UI`
  - **Branch:** `feat/sprint-6-whatsapp-automation` -> `develop` -> `main`
  - **Documentation Location:** `docs/audits/SPRINT_6_AUDIT.md`
