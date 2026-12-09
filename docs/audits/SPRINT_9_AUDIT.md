# Sprint 9 Audit Report — Academic & Advanced Features

- **Scope:**
  - Create subjects and assessments with dates, maximum marks, passing thresholds, and grading policies (`PERCENTAGE`, `PASS_FAIL`, `GRADE_BANDS`), recording `APPEARED` / `ABSENT` / `EXEMPT` scores plus mandatory post-publish revision reasons and immutable edit audit trails.
  - Generate cohort and individual student progress analytics grounded in recorded test results and 90-day attendance rates.
  - Provide tutor remarks and strictly data-grounded AI summary drafts flagged `AI Draft • Review Required` (`PENDING_REVIEW`) that block external parent delivery unless approved by a human reviewer (`ACADEMICS_APPROVE_AI`).
  - Deliver centre-wide and batch-scoped announcements with recipient eligibility tracking (skipping inactive/archived students and opted-out guardians) plus duplicate schedule idempotency.
  - Schedule and idempotently evaluate multi-category reminders across upcoming tests, pending attendance, upcoming classes, and unresolved fees, and support test reassignment when a tutor leaves.

- **Implementation:**
  - **Flyway Migration (`V11__sprint9_academics_announcements_schema.sql`):** Added `subjects`, `tests`, `test_results`, `test_result_revisions`, `tutor_remarks`, `announcements`, `announcement_recipients`, and `scheduled_reminders` with composite tenant FKs, `@Version` optimistic locking on tests/remarks, partial idempotency unique index `uq_announcements_tenant_idemp`, and `uq_sched_reminders_tenant_idemp`.
  - **Backend (`backend/`):**
    - `com.tutorflow.academic`: Added domain entities/enums, 8 JPA repositories, `AcademicDtos`, `AcademicService` (implementing `StudentAcademicTabPort` and `TutorAcademicCleanupPort`), `AnnouncementReminderService`, and `AcademicAndAnnouncementController` (`/api/v1/academics/*` and `/api/v1/announcements*`).
    - Cross-module wiring: Added `StudentAcademicTabPort` to `StudentService`, `TutorAcademicCleanupPort` to `BatchService.deactivateAndReassignTutor`, `NotificationService.sendDirectStudentWhatsApp` sharing `dispatchTemplateNow`, live `AcademicHook` counts in `DashboardService`, and module boundary assertions in `ModularBoundariesTest`.
  - **Frontend (`frontend/`):**
    - Added `academicsApi.ts` and `AcademicsWorkspaceView.tsx` (Tests & Marks with revision audit view, Progress & AI Review with `AI Draft • Review Required` gate, Announcements & Multi-Category Reminders).
    - Upgraded Student Profile Academics tab in `StudentProfilePanel.tsx`, gated `academics` nav item in `AppShell.tsx`, and wired `AcademicsWorkspaceView` into `App.tsx`.
  - **Documentation:** Updated `docs/ERD.md` (Section 10 `V11` schema & Section 12 rollback steps), `docs/API_CONVENTIONS.md` (Section 14 Sprint 9 contract), and `SPRINT_PLAN.md` (Sprint 9 tracker, edge cases, and Milestone 6 complete).

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `127.0.0.1:5433`):**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `Sprint2StudentGuardianIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint3BatchTimetableIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint4AdminTutorModesIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint5AttendanceIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint6WhatsAppAutomationIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint7FeesPaymentsIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint8ReportsIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint9AcademicsAndAdvancedIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `ReportExportersAndSanitizerTest`: **2 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `WhatsAppCloudApiGatewayTest`: **4 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest`: **7 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `PhoneValidatorTest`: **1 passed, 0 failed, 0 skipped**
    - `TimeWindowHelperTest`: **1 passed, 0 failed, 0 skipped**
    - **Backend Total:** **42 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **12 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - **Missed/cancelled test, max-marks breach, post-publish mark edit & subject change:** `marksObtained > maxMarks` fails with `400 VALIDATION_ERROR`; cancelled tests block subsequent mark recording (`409 CONFLICT`); post-publish mark modifications require non-blank `revisionReason` (`400`) and insert immutable `test_result_revisions` records; subject updates audit cleanly.
  - **Tutor leaving workflow:** Deactivating a tutor with a replacement tutor cleanly reassigns open `DRAFT`/`PUBLISHED` tests (`assignedTutorId`) via `TutorAcademicCleanupPort`.
  - **Announcements targeting inactive/opted-out users & duplicate schedules:** Inactive students (`SKIPPED_INACTIVE`) and non-consented/WhatsApp-disabled guardians (`SKIPPED_OPT_OUT`) are cleanly excluded and audited; duplicate `idempotencyKey` requests replay idempotently while altered payloads reject `409 CONFLICT`; tutors are blocked (`403 FORBIDDEN`) from centre-wide blasts.
  - **AI insufficient data & anti-leakage approval gate:** Students with `< 2` stored data points emit explicit insufficient-data warnings (`aiInsufficientData = true`, zero invented metrics); unapproved `PENDING_REVIEW` AI drafts return `409 CONFLICT` on external `send-parent` attempts; revoking `ACADEMICS_APPROVE_AI` blocks approval (`403 FORBIDDEN`).
  - **Multi-category reminders & cross-tenant isolation:** Evaluating reminders covers tests, pending attendance, upcoming classes, and unpaid invoices while skipping duplicate runs on the same day; Tenant B requests to Tenant A tests/announcements return `404 RESOURCE_NOT_FOUND` / empty lists.

- **Security:**
  - Strict method-level and service-level authorization across `@PreAuthorize`, assigned batch checks, AI approval checks, and centre-wide announcement restrictions.
  - Secret hygiene scan clean (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `127.0.0.1:5433` via `TUTORFLOW_TEST_DB_URL`; CI runs on Java 21 with Docker/Testcontainers.

- **Regression:**
  - All Sprint 0 through Sprint 8 backend and frontend unit/integration/UI suites re-executed cleanly (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 9 tasks, edge cases, Milestone 6 deliverables, and Definition of Done checks verified.

- **Checkpoint:** Verified commit `5d1a5bb` on `feat/sprint-9-academic-advanced` (audited in `SPRINT_9_AUDIT.md`, merged into `develop` and `main`).
