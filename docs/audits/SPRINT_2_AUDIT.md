# Sprint 2 Audit Report — Student & Guardian Management

- **Scope:**
  - Student CRUD, search & filter (query, status, grade, subject), soft lifecycle transitions (`deactivate`, `archive`, `rejoin`) preserving historical records, and tenant-scoped admission number uniqueness.
  - Guardian records with validated E.164/8–15-digit phone numbers, WhatsApp preferences, and audited consent status (`NOT_ASKED`, `OPTED_IN`, `WITHDRAWN`) with timestamp & source.
  - Many-to-many `student_guardians` relationships supporting one guardian across multiple siblings and multiple guardians per student with primary contact switching.
  - Consolidated student profile API and UI tabs covering Guardians, Batches, Attendance, Fees & Payments, Academics, and Communication/Lifecycle History.

- **Implementation:**
  - **Flyway Migration (`V4__sprint2_student_guardian_schema.sql`):** Created `students`, `guardians`, and `student_guardians` with `UNIQUE (tenant_id, admission_number)`, `uq_students_tenant_admission_lower`, `UNIQUE (tenant_id, normalized_primary_phone)`, `UNIQUE (tenant_id, student_id, guardian_id)`, and composite foreign keys `(tenant_id, student_id)` and `(tenant_id, guardian_id)` enforcing tenant isolation at the database level.
  - **Backend (`backend/`):**
    - `audit`: Added `IdempotencyService` and entity-scoped `AuditRecorder.findEntityAuditLogs(...)` / `AuditLogRepository` query.
    - `student`: Added `Student`, `Guardian`, `StudentGuardian`, `StudentStatus`, `GuardianConsentStatus`, `GuardianStatus`, `GuardianRelationship`, `PhoneValidator`, `StudentRepository` (with `jsonb_array_elements_text` subject search), `GuardianRepository`, `StudentGuardianRepository`, `StudentDtos`, `StudentService`, `GuardianService`, `StudentController`, and `GuardianController`.
    - `ModularBoundariesTest`: Enforced `student` cannot import `identity`, and `common`/`audit`/`tenant` cannot import `student`.
  - **Frontend (`frontend/`):** Added `studentsApi.ts`, `StudentsWorkspaceView.tsx`, `StudentProfilePanel.tsx`, and wired `Students & Guardians` navigation in `App.tsx`.
  - **Documentation:** Updated `docs/ERD.md`, `docs/API_CONVENTIONS.md`, and `SPRINT_PLAN.md`.

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `localhost:5433`):**
    - `Sprint2StudentGuardianIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest`: **4 passed, 0 failed, 0 skipped**
    - `PhoneValidatorTest`: **1 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - **Backend Total:** **24 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **4 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - Same-name students (`Aarav Sharma` with `ADM-001` & `ADM-002`) allowed in the same centre; duplicate `admissionNumber` (`ADM-001` vs `adm-001`) rejected with `409 CONFLICT` inside the same centre and allowed across different centres.
  - `Idempotency-Key` on `POST /api/v1/students` replays cleanly on identical retry and rejects mismatched payload with `409 IDEMPOTENCY_CONFLICT`.
  - Invalid phone numbers rejected (`400 VALIDATION_ERROR` with `fieldErrors`); phone updates propagate across linked siblings and reject duplicate primary phone collisions (`409 CONFLICT`).
  - One guardian linked to multiple siblings (`totalLinkedStudents == 2`), multiple guardians per student (`Mother` + `Father`), `No WhatsApp` (`whatsappEnabled=false`), and consent withdrawal (`WITHDRAWN` with `consentUpdatedAt` and `consentSource`) verified.
  - Student `deactivate` (`INACTIVE`), soft `archive` (`ARCHIVED`), and `rejoin` (`ACTIVE` with `rejoinedAt`) preserve guardian links and audit lifecycle history (`STUDENT_CREATED`, `GUARDIAN_LINKED`, `STUDENT_DEACTIVATED`, `STUDENT_ARCHIVED`, `STUDENT_REJOINED`).
  - Cross-tenant student/guardian reads, updates, archival, and cross-tenant guardian linking rejected with `404 RESOURCE_NOT_FOUND` (zero leakage).

- **Security:**
  - Every query and repository lookup is strictly scoped to `TenantContextHolder.requireTenantId()` and backed by composite `(tenant_id, id)` foreign keys.
  - RBAC enforced via `@PreAuthorize` (`STUDENT_VIEW_ALL`, `STUDENT_REGISTER`, `STUDENT_ARCHIVE`).
  - Secret hygiene check passed (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not running locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `localhost:5433` via `TUTORFLOW_TEST_DB_URL`; CI uses Docker/Testcontainers on Java 21.
  - Profile history sections for `Batches` (Sprint 3), `Attendance` (Sprint 5), `Communications` (Sprint 6), `Fees & Payments` (Sprint 7), and `Academics` (Sprint 9) render empty-state contracts until their respective sprint modules are implemented.
  - Section 4 business policy checklist items in `SPRINT_PLAN.md` remain open for explicit owner confirmation prior to Sprints 3–7.

- **Regression:**
  - All Sprint 0 and Sprint 1 unit/integration/UI suites re-executed and passed (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 2 scope items, edge cases, tenant-isolation checks, and Definition of Done criteria verified.

- **Checkpoint:**
  - **Implementation Commit Hash:** `9421912`
  - **Commit Message:** `feat(sprint-2): implement student and guardian management, sibling links, consent tracking, and profile UI`
  - **Branch:** `feat/sprint-2-student-guardian` -> `develop` -> `main`
  - **Documentation Location:** `docs/audits/SPRINT_2_AUDIT.md`
