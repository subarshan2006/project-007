# Sprint 4 Audit Report — Admin & Tutor Modes

- **Scope:**
  - Deep Navy Admin Dashboard (`/api/v1/dashboard/admin`) displaying centre-wide students, batches, unassigned-batch alerts, active tutors, today's/upcoming classes, Sprint 5–7 hooks, and recent audit activity.
  - Light Cerulean Tutor Dashboard (`/api/v1/dashboard/tutor`) strictly scoped to assigned batches, students, today's classes, pending attendance queue, and Sprint 5/6/9 hooks.
  - Instant dual-mode switching on one user identity (`ADMIN` <-> `TUTOR`) for owners/solo teachers (`POST /api/v1/centre/tutors/enable-self`), while dedicated Tutor accounts remain locked to Tutor Mode both in UI (`ModeSwitcher`) and server-side (`UserAuthorityResolver.resolveEffectiveMode`).
  - Per-user granular `GRANT` / `REVOKE` permission overrides across all 9 seeded permission groups and 22 permissions (`user_permission_overrides`), enabling owners to delegate capabilities (e.g., `STUDENT_REGISTER`, `ATTENDANCE_CORRECT`, `PAYMENT_RECORD`) without granting full Admin access.
  - Authoritative server-side assigned-data scoping across Student, Batch, Timetable, Centre, and Dashboard services, plus owner tutor account lifecycle (provisioning, batch sync, immediate session revocation & clean pending batch/session reassignment on disable, last-active-admin `409 CONFLICT` protection).
  - Completes **Milestone 2** (Admin and Tutor modes with enforced permissions).

- **Implementation:**
  - **Flyway Migration (`V6__sprint4_permissions_tutor_modes.sql`):** Added `user_permission_overrides` with unique `(tenant_id, user_id, permission_id)` and composite foreign key to `tenant_memberships`.
  - **Backend (`backend/`):**
    - `common`: Extended `TenantContext` with resolved `roles` and `permissions` (keeping backward-compatible 3-arg constructor).
    - `identity`: Added `PermissionOverrideEffect`, `UserPermissionOverride`, `UserPermissionOverrideRepository`, enhanced `UserAuthorityResolver` to merge live `GRANT`/`REVOKE` overrides on every request and compute `availableModes`, hardened `JwtAuthenticationFilter` against spoofed `X-Workspace-Mode` headers, and added `TutorAccountService` & `TutorAccountController` (`/api/v1/centre/permissions`, `/api/v1/centre/tutors/*`).
    - `student`, `batch`, `timetable`, `tenant`: Added assigned-only batch/student/session filtering and `403 FORBIDDEN` guards when callers lack `STUDENT_VIEW_ALL` / `BATCH_VIEW_ALL`; gated `/api/v1/centre/audit-logs` and `/api/v1/centre/members` behind `CENTRE_MANAGE` or `USERS_MANAGE_TUTORS`; introduced `TutorSessionCleanupPort` for safe future-session cleanup on tutor deactivation while keeping historical attended sessions intact.
    - `dashboard`: Added `DashboardService` & `DashboardController` (`/api/v1/dashboard/admin`, `/api/v1/dashboard/tutor`).
    - `ModularBoundariesTest`: Updated architectural layer tests covering `identity` and `dashboard`.
  - **Frontend (`frontend/`):**
    - Added `dashboardApi.ts`, `AdminDashboardView.tsx`, `TutorDashboardView.tsx`, and `TutorManagementView.tsx` (`Tutors & Access` section in Admin Mode).
    - Updated `AuthContext.tsx`, `ModeContext.tsx`, `ModeSwitcher.tsx`, `AppShell.tsx`, `apiClient.ts`, `App.tsx`, `StudentsWorkspaceView.tsx`, `BatchesWorkspaceView.tsx`, and `BatchDetailPanel.tsx` for permission-filtered navigation, locked Tutor Mode display, delegated permission surfacing, and assigned-scope queries.
  - **Documentation:** Updated `docs/ERD.md`, `docs/API_CONVENTIONS.md`, and `SPRINT_PLAN.md`.

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `localhost:5433`):**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `Sprint2StudentGuardianIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint3BatchTimetableIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint4AdminTutorModesIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest`: **7 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `PhoneValidatorTest`: **1 passed, 0 failed, 0 skipped**
    - `TimeWindowHelperTest`: **1 passed, 0 failed, 0 skipped**
    - **Backend Total:** **31 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **7 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - Tutor attempts to access another tutor's batch, enrollments, schedules, session, eligible students, or unassigned students -> blocked server-side with `403 FORBIDDEN`.
  - Tutor calls Admin-only APIs (`/api/v1/dashboard/admin`, `/api/v1/centre/audit-logs`, `/api/v1/centre/members`, `/api/v1/centre/tutors`, `POST /api/v1/students`) or spoofs `X-Workspace-Mode: ADMIN` -> rejected (`403 FORBIDDEN`) and Tutor Dashboard remains strictly scoped.
  - Delegated tutor permissions (`STUDENT_REGISTER`, `ATTENDANCE_CORRECT`, `PAYMENT_RECORD`) applied and later revoked live on an already-issued active JWT without locking out or promoting to Admin Mode.
  - Multi-batch tutor assignment & Tutor-mode scoping verified end-to-end.
  - Solo teacher dual-mode via `POST /api/v1/centre/tutors/enable-self`: same user identity views centre-wide batches in Admin Mode and personal assigned batch in Tutor Mode.
  - Last active admin safeguard rejects removing `CENTRE_ADMIN`, revoking core admin permissions, or disabling the final admin (`409 CONFLICT`).
  - Disabling a tutor while historical attended sessions and future unmarked sessions exist immediately revokes active sessions (`401 UNAUTHORIZED` on existing JWT, `403 FORBIDDEN` on login), preserves historical `tutor_id` attribution on attended sessions, and cleanly reassigns active batches & upcoming unmarked sessions.
  - Cross-tenant tutor management attempts blocked cleanly (`404 RESOURCE_NOT_FOUND`).

- **Security:**
  - Server-side `UserAuthorityResolver`, `@PreAuthorize`, and service-layer `TenantContext` ownership checks prevent UI-bypass escalation.
  - Secret hygiene clean (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `localhost:5433` via `TUTORFLOW_TEST_DB_URL`; CI uses Docker/Testcontainers on Java 21.

- **Regression:**
  - All Sprint 0, Sprint 1, Sprint 2, and Sprint 3 unit/integration/UI suites re-executed and passed (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 4 tasks, edge cases, Milestone 2 capabilities, and Definition of Done checks verified.

- **Checkpoint:**
  - **Implementation Commit Hash:** `dd58906`
  - **Commit Message:** `feat(sprint-4): implement Admin & Tutor modes, live 9-group permission overrides, assigned scoping, dashboards, and tutor lifecycle`
  - **Branch:** `feat/sprint-4-admin-tutor-modes` -> `develop` -> `main`
  - **Documentation Location:** `docs/audits/SPRINT_4_AUDIT.md`
