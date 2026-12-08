# Sprint 5 Audit Report — Attendance Management

- **Scope:**
  - Session-based attendance marking against scheduled/one-off class sessions (`PRESENT`, `ABSENT`, `LATE`, `LEAVE`), loading only eligible students on the session's centre-timezone local date.
  - Draft attendance persistence without parent notification triggers, followed by atomic idempotent finalization (`Idempotency-Key`), bulk mark-present confirmation safeguard, optimistic concurrency locks (`attendance_version` + JPA `@Version`), and database uniqueness on `(class_session_id, student_id)`.
  - Post-finalization audited attendance corrections (`old_status`, `new_status`, `old_remarks`, `new_remarks`, `actor_user_id`, `reason`, `corrected_at`) gated behind `ATTENDANCE_CORRECT`, reconciling queued `ATTENDANCE_ABSENT_FINALIZED` outbox events (`CANCELLED` / `ATTENDANCE_ABSENT_SUPERSEDED`).
  - Daily, batch, date-range, and student attendance histories plus live Student Profile Attendance tab integration and configurable `attendanceLatePolicy` (`COUNT_AS_PRESENT`, `HALF_DAY`, `COUNT_AS_ABSENT`) & `attendanceLeavePolicy` (`EXCLUDE_FROM_ABSENCE`, `COUNT_AS_ABSENT`).

- **Implementation:**
  - **Flyway Migration (`V7__sprint5_attendance_schema.sql`):** Extended `tenant_settings` with `attendance_leave_policy`; added `attendance_finalized`, `attendance_finalized_at`, `attendance_finalized_by_user_id`, and `attendance_version` to `class_sessions`; created `attendance_records` (`uq_attendance_session_student`) and `attendance_corrections` with composite tenant foreign keys.
  - **Backend (`backend/`):**
    - `attendance`: Added `AttendanceStatus`, `AttendanceRecord`, `AttendanceCorrection`, repositories, `AttendanceDtos`, `AttendanceService` (implementing `StudentAttendanceTabPort` and transactional outbox event emission), and `AttendanceController` (`/api/v1/attendance/*`).
    - `tenant`, `timetable`, `student`, `dashboard`, `common`: Added configurable attendance late/leave policies on `TenantService`/`CentreController`, session attendance lock transitions on `TimetableService`, `ObjectOptimisticLockingFailureException -> 409 CONFLICT` handler in `GlobalExceptionHandler`, live Attendance tab wiring in `StudentService`, and `attendanceFinalized` readiness flags in `DashboardService`.
    - `ModularBoundariesTest`: Added dependency checks verifying no lower layer (`common`, `tenant`, `audit`, `student`, `batch`, `timetable`, `identity`) depends on `attendance`, and `attendance` never imports `identity` or `dashboard`.
  - **Frontend (`frontend/`):**
    - Added `attendanceApi.ts` and `AttendanceWorkspaceView.tsx` (Session Register with bulk safeguard + `Idempotency-Key` retries + correction drawer + correction audit trail, Daily Summary, and Batch/Student History tabs).
    - Wired live Attendance deep-links in `AdminDashboardView.tsx`, `TutorDashboardView.tsx`, `App.tsx`, live attendance records in `StudentProfilePanel.tsx`, and late/leave policy settings in `CentreSettingsView.tsx`.
  - **Documentation:** Updated `docs/ERD.md`, `docs/API_CONVENTIONS.md`, and `SPRINT_PLAN.md`.

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `127.0.0.1:5433`):**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `Sprint2StudentGuardianIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint3BatchTimetableIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint4AdminTutorModesIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint5AttendanceIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest`: **7 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `PhoneValidatorTest`: **1 passed, 0 failed, 0 skipped**
    - `TimeWindowHelperTest`: **1 passed, 0 failed, 0 skipped**
    - **Backend Total:** **32 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **8 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - **Double submit / network retry:** Replay with identical `Idempotency-Key` returns cached response with `0` duplicate `attendance_records` or `outbox_events`; double finalize without key returns `409 CONFLICT`.
  - **Cancelled session:** Blocked with `409 CONFLICT`; sessions with draft or finalized attendance cannot be cancelled retroactively.
  - **Ineligible student & mid-period joins/transfers:** Rejected cleanly with `409 CONFLICT` based on enrollment effective dates vs session calendar date.
  - **Overnight class (`23:30–01:00` IST):** Evaluates student eligibility cleanly against start calendar date in centre timezone.
  - **Empty session:** Finalizes cleanly (`200 OK`, `totalProcessed = 0`, `absentOutboxEventsQueued = 0`).
  - **Concurrent edits:** Stale `expectedVersion` or concurrent JPA `@Version` modification returns `409 CONFLICT`.
  - **Accidental bulk present:** `bulkStatus` without `confirmBulkMark = true` rejected (`400 VALIDATION_ERROR`); UI requires explicit confirmation dialog.
  - **Outbox trigger timing & post-alert correction:** Draft saves emit `0` absent outbox events; finalization queues `ATTENDANCE_ABSENT_FINALIZED` solely for `ABSENT` rows; correcting `ABSENT -> PRESENT` with mandatory reason cancels pending outbox alerts (`CANCELLED`) and logs `alert_superseded = true`.
  - **Access control & tenant isolation:** Assigned-tutor session ownership enforced (`403 FORBIDDEN` on unassigned session), `ATTENDANCE_CORRECT` strictly enforced on post-finalization edits, cross-tenant lookups return `404 RESOURCE_NOT_FOUND`.

- **Security:**
  - RBAC permissions (`ATTENDANCE_MARK`, `ATTENDANCE_CORRECT`, `ATTENDANCE_VIEW_ALL`) and session assignment ownership enforced in backend controllers/services.
  - Secret hygiene clean (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `localhost:5433` via `TUTORFLOW_TEST_DB_URL`; CI uses Docker/Testcontainers on Java 21.

- **Regression:**
  - All Sprint 0, Sprint 1, Sprint 2, Sprint 3, and Sprint 4 unit/integration/UI suites re-executed and passed (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 5 tasks, edge cases, and Definition of Done checks verified.

- **Checkpoint:**
  - **Implementation Commit Hash:** `1d09060`
  - **Commit Message:** `feat(sprint-5): implement attendance marking, finalization outbox, audited corrections, history, and UI`
  - **Branch:** `feat/sprint-5-attendance-management` -> `develop` -> `main`
  - **Documentation Location:** `docs/audits/SPRINT_5_AUDIT.md`
