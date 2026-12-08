# Sprint 3 Audit Report — Batch & Timetable Management

- **Scope:**
  - Batch CRUD, activation/deactivation, subjects, grade, capacity limits, optional room, and tutor directory/assignment (`tutor_profiles`, `tutor_batch_assignments`).
  - Student enrollment, multi-batch enrollment, mid-month joining bounds, withdrawals, and effective-date batch transfers (`batch_students`).
  - Recurring weekly schedules in centre timezone, deterministic idempotent `class_sessions` generation, holiday management, one-off sessions, cancellations, rescheduling, and preservation of historical generated sessions when recurring schedules change.
  - Completes **Milestone 1** (Centre registration, students, guardians, batches, timetable).

- **Implementation:**
  - **Flyway Migration (`V5__sprint3_batch_timetable_schema.sql`):** Created `tutor_profiles`, `batches`, `tutor_batch_assignments`, `batch_students`, `class_schedules`, `holidays`, and `class_sessions` with composite tenant foreign keys, `uq_batches_tenant_name_lower`, `uq_batch_students_active`, `uq_holiday_centre_date`, `uq_holiday_batch_date`, and `uq_class_sessions_schedule_date`.
  - **Backend (`backend/`):**
    - `batch`: `TutorProfile`, `Batch`, `TutorBatchAssignment`, `BatchStudent`, `TutorDirectoryService`, `BatchService` (implementing `StudentBatchTabPort` for live student profile Batches tab), `ScheduleConflictChecker` port, `TutorController`, `BatchController`.
    - `timetable`: `ClassSchedule`, `Holiday`, `ClassSession`, `TimeWindowHelper` (centre-timezone UTC conversions + overnight/midnight wraparound overlap detection), `TimetableConflictAdapter`, `TimetableService`, `TimetableController`.
    - `ModularBoundariesTest`: Enforced `batch` cannot import `timetable` or `identity`, and `timetable` cannot import `identity`.
  - **Frontend (`frontend/`):** Added `batchesApi.ts`, `BatchesWorkspaceView.tsx`, `BatchDetailPanel.tsx`, wired `Batches & Timetable` in `App.tsx`, and rendered live batch enrollments inside `StudentProfilePanel.tsx`.
  - **Documentation:** Updated `docs/ERD.md`, `docs/API_CONVENTIONS.md`, and `SPRINT_PLAN.md`.

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `localhost:5433`):**
    - `Sprint3BatchTimetableIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint2StudentGuardianIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest`: **6 passed, 0 failed, 0 skipped**
    - `TimeWindowHelperTest`: **1 passed, 0 failed, 0 skipped**
    - `PhoneValidatorTest`: **1 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - **Backend Total:** **29 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **5 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - Empty batch (0 students) and unassigned batch (`assignedTutorId = null`) support session generation and return `[]` eligible students.
  - Capacity limits (`409 CONFLICT`), multi-batch enrollment on non-overlapping days, and simultaneous session overlap rejection (`409 CONFLICT`) verified.
  - Tutor schedule overlap blocked on both schedule creation and tutor reassignment (`409 CONFLICT`).
  - Mid-month joining and effective-date batch transfer (`2026-12-15`) close source enrollment (`2026-12-14`) and accurately filter `GET /api/v1/class-sessions/{id}/eligible-students` by session calendar date.
  - Deterministic session generation produces 0 duplicates on overlapping re-runs; holiday dates are skipped before generation, and retroactive holidays auto-cancel unmarked `SCHEDULED` sessions (blocked if `has_attendance = true`).
  - Cancelling a session with `has_attendance = true` rejected (`409 CONFLICT`); rescheduling checks holiday, batch, and tutor collisions (`409 CONFLICT`) and preserves original recurring date slot via `RESCHEDULED` status.
  - Editing recurring schedules preserves historical/attended sessions intact.
  - Timezone boundary and overnight (`spansNextDay = true`, `23:30–01:00 IST`) UTC calculations verified.
  - Cross-tenant batch, schedule, session, and tutor access rejected (`404 RESOURCE_NOT_FOUND`).

- **Security:**
  - All entities and lookups strictly scoped by `TenantContextHolder.requireTenantId()` and composite `(tenant_id, id)` foreign keys.
  - RBAC enforced via `@PreAuthorize` (`BATCH_VIEW_ALL` / `BATCH_VIEW_ASSIGNED`, `BATCH_MANAGE`).
  - Secret hygiene clean (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `localhost:5433` via `TUTORFLOW_TEST_DB_URL`; CI uses Docker/Testcontainers on Java 21.
  - Section 4 business policy checklist items in `SPRINT_PLAN.md` remain open ahead of Sprint 4–7 policy enforcement (`Tutor Permissions`, `Attendance Policy`, `Guardian Messaging`, `Billing Policy`, `Payment Verification`).

- **Regression:**
  - All Sprint 0, Sprint 1, and Sprint 2 unit/integration/UI suites re-executed and passed (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 3 tasks, edge cases, Milestone 1 capabilities, and Definition of Done checks verified.

- **Checkpoint:**
  - **Implementation Commit Hash:** `0729ce4`
  - **Commit Message:** `feat(sprint-3): implement batches, tutors, enrollments, transfers, recurring schedules, holidays, and session generation`
  - **Branch:** `feat/sprint-3-batch-timetable` -> `develop` -> `main`
  - **Documentation Location:** `docs/audits/SPRINT_3_AUDIT.md`
