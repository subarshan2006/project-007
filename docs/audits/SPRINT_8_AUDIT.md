# Sprint 8 Audit Report — Reports & Analytics

- **Scope:**
  - Deliver daily attendance, monthly attendance, finance reconciliation, centre administration, and individual student analytical reports scoped by role (`REPORTS_VIEW_ALL` vs `REPORTS_VIEW_ASSIGNED`) and aligned to each tuition centre's configured IANA timezone.
  - Provide branded PDF (`#0F2744` Deep Navy headers via OpenPDF `2.0.3`), styled Excel `.xlsx` (Apache POI `5.3.0`), and formula-safe CSV exports with OWASP spreadsheet formula-injection sanitization (`=`, `+`, `-`, `@`, `\t`, `\r`).
  - Persist async point-in-time snapshot export jobs (`report_jobs`, `generated_reports`) so exports freeze their dataset transactionally before asynchronous artifact rendering and prevent concurrent-edit tearing or blocking core APIs.
  - Build a unified Admin Mode & Tutor Mode Reports & Exports frontend workspace with interactive tabs, filters, direct download actions, and async snapshot job history.

- **Implementation:**
  - **Flyway Migration (`V10__sprint8_reports_schema.sql`):** Added `report_jobs` (with `parameters` & frozen `snapshot_payload` JSONB columns, lifecycle `QUEUED`/`PROCESSING`/`COMPLETED`/`FAILED`, composite `(tenant_id, id)` constraint) and `generated_reports` (`BYTEA` payload, SHA-256 checksum, byte size, composite `(tenant_id, report_job_id)` FK).
  - **Backend (`backend/`):**
    - Enabled `@EnableAsync` in `TutorFlowApplication.java`.
    - `com.tutorflow.report`: Added domain entities/enums (`ReportType`, `ExportFormat`, `ReportJobStatus`, `ReportJob`, `GeneratedReport`), repositories (`ReportJobRepository`, `GeneratedReportRepository`), `SpreadsheetSanitizer`, `ReportDtos`, `ReportAggregationService`, `PdfReportExporter`, `ExcelReportExporter`, `ReportJobService`, and `ReportController` (`/api/v1/reports/*`).
    - Cross-module read helpers: Added tenant-scoped read queries/summaries in `AttendanceRecordRepository`, `AttendanceService.computePercentage`, `NotificationRepository`, `StudentRepository`, and `StudentService.findAllStudentsSummaryForTenant`.
    - `ModularBoundariesTest`: Added dependency isolation rules guarding `com.tutorflow.report.`.
  - **Frontend (`frontend/`):**
    - Added `apiFetchBlob` in `shared/api/apiClient.ts` preserving `X-Request-Id`, `Authorization`, `X-Workspace-Mode`, and 401 token refresh retries for binary downloads.
    - Added `reportsApi.ts` and `ReportsWorkspaceView.tsx` covering Daily Attendance, Monthly Attendance, Finance & Reconciliation, Centre Administration, Student Individual Report, direct PDF/Excel/CSV downloads, and Async Snapshot Export Jobs.
    - Wired `REPORTS_VIEW_ALL` / `REPORTS_VIEW_ASSIGNED` navigation filters in `AppShell.tsx` and routing in `App.tsx`.
  - **Documentation:** Updated `docs/ERD.md` (Section 9 `V10` schema & Section 11 rollback steps), `docs/API_CONVENTIONS.md` (Section 13 Sprint 8 contract), and `SPRINT_PLAN.md` (Sprint 8 tracker, edge cases, and Milestone 5 complete).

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
    - **Backend Total:** **41 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **11 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - **Daily/monthly attendance reconciliation & policies:** Cancelled sessions excluded from attendance rates; late/leave policies applied identically to attendance module calculations; daily WhatsApp absent-alert breakdown (`SENT`, `DELIVERED`, `READ`, `FAILED`, `QUEUED`, `CANCELLED`) reconciled cleanly.
  - **Finance reconciliation, refunds & partial payments:** Gross collections, refunds (`netCollected = gross - refunded`), waivers, discounts, overdue totals, and outstanding balances reconcile (`reconciled = true`) with Sprint 7 payment/invoice ledgers.
  - **Centre-timezone UTC boundary handling:** `Asia/Kolkata` boundary timestamps near UTC midnight map accurately to local reporting dates.
  - **Branded PDF multi-page overflow & Excel/CSV formula injection:** `ReportExportersAndSanitizerTest` confirms clean empty-state rendering, 75-row multi-page OpenPDF generation without errors, and OWASP prefix sanitization (`'` prepended to `=`, `+`, `-`, `@`, `\t`, `\r` payloads) in XLSX and CSV outputs.
  - **Async point-in-time snapshot isolation:** Freezing `snapshot_payload` at queue time guarantees downloaded `.xlsx`/`.pdf` artifacts match the point-in-time state even when records are mutated afterward.
  - **RBAC & cross-tenant isolation:** Tutor without `REPORTS_VIEW_ALL` receives `403 FORBIDDEN` on `/api/v1/reports/finance`, `/api/v1/reports/centre`, unassigned batches/students, and cross-tenant entities return `404 RESOURCE_NOT_FOUND` / empty scoped data.

- **Security:**
  - Method-level `@PreAuthorize` enforcement across `ReportController`, scoped batch/student filtering in `ReportAggregationService`, and job ownership/scope verification in `ReportJobService`.
  - Secret hygiene scan clean (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `127.0.0.1:5433` via `TUTORFLOW_TEST_DB_URL`; CI runs on Java 21 with Docker/Testcontainers.

- **Regression:**
  - All Sprint 0 through Sprint 7 backend and frontend unit/integration/UI suites re-executed cleanly (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 8 tasks, edge cases, Milestone 5 deliverables, and Definition of Done checks verified.

- **Checkpoint:** Verified commit `0be46ca` on `feat/sprint-8-reports-analytics` (audited in `SPRINT_8_AUDIT.md`, merged into `develop` and `main`).
