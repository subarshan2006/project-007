# Sprint 7 Audit Report — Fee & Payment Management

- **Scope:**
  - Configure monthly or custom fee structures (per-batch or centre-wide), due dates, effective windows, student discounts & exemptions, `PRO_RATA_DAILY` vs `FULL_MONTH` rules, holiday-adjusted due dates, and late-fee grace settings.
  - Idempotently generate decimal monthly invoices for active students, supporting mid-month admission/exit proration, mid-period fee changes, multiple batches with distinct fees, and excluding inactive students from new recurring charges while keeping existing debt open and payable.
  - Record offline payments (`CASH`, `UPI`, `BANK_TRANSFER`, `CHEQUE`, `CARD`) with receiver attribution, `Idempotency-Key` duplicate prevention, `PENDING_VERIFICATION` / `VERIFIED` / `REJECTED` verification workflows, explicit or oldest-first invoice allocation, and optimistic `@Version` concurrency safety.
  - Support append-only `WAIVER`, `REFUND`, `REVERSAL`, `LATE_FEE`, and `MANUAL_CREDIT` adjustments with mandatory audit reasons (zero silent deletes), itemized receipts, and full ledger reconciliation.
  - Evaluate `UPCOMING`, `DUE_DATE`, and `OVERDUE` fee reminders idempotently while excluding settled/waived invoices and respecting guardian consent and WhatsApp preferences.

- **Implementation:**
  - **Flyway Migration (`V9__sprint7_fees_payments_schema.sql`):** Added `fee_structures`, `student_fee_discounts`, `fee_invoices`, `invoice_items`, `payments`, `payment_allocations`, `payment_adjustments`, and `fee_reminders` tables with `NUMERIC(12,2)` currency columns, composite tenant FKs, `@Version` columns, and partial unique index `uq_fee_invoices_monthly_student`.
  - **Backend (`backend/`):**
    - `fee`: Added domain entities/enums, 8 Spring Data JPA repositories, `FeeDtos`, `FeeBillingService` (implementing `StudentFeeTabPort`), `PaymentLedgerService`, `FeeReminderService`, and `FeeController` (`/api/v1/fees/*`).
    - `student`, `batch`, `notification`, `dashboard`: Added `StudentFeeTabPort`, `StudentService.findActiveBillingStudentsForTenant`, `BatchService.findEnrollmentsOverlappingPeriod`, `NotificationService.sendFeeReminderNotification` (using `FEE_REMINDER_V1` template), and wired live `FeeHook` counts/overdue totals in `DashboardService`.
    - `ModularBoundariesTest`: Added dependency checks isolating `com.tutorflow.fee.` from `identity`, `attendance`, and `dashboard` and preventing lower layers from importing `fee`.
  - **Frontend (`frontend/`):**
    - Added `feesApi.ts` and `FeesWorkspaceView.tsx` (reconciliation summary cards, Invoices & Monthly Billing, Payments & Receipts Ledger with verify/reject actions, Record Payment & Adjust/Refund modals, Fee Structures, Discounts, and Reminders panel).
    - Wired live invoice breakdown into `StudentProfilePanel.tsx`, Dashboard Fees Ledger deep-link in `AdminDashboardView.tsx`, RBAC-filtered navigation in `AppShell.tsx`, and routing in `App.tsx`.
  - **Documentation:** Updated `docs/ERD.md`, `docs/API_CONVENTIONS.md`, and `SPRINT_PLAN.md` (marked `Billing Policy`, `Payment Verification`, and Milestone 4 complete).

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `127.0.0.1:5433`):**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `Sprint2StudentGuardianIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint3BatchTimetableIntegrationTest`: **2 passed, 0 failed, 0 skipped**
    - `Sprint4AdminTutorModesIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint5AttendanceIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint6WhatsAppAutomationIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `Sprint7FeesPaymentsIntegrationTest`: **1 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `WhatsAppCloudApiGatewayTest`: **4 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest`: **7 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `PhoneValidatorTest`: **1 passed, 0 failed, 0 skipped**
    - `TimeWindowHelperTest`: **1 passed, 0 failed, 0 skipped**
    - **Backend Total:** **38 passed, 0 failed, 0 skipped**, Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`, mocked `fetch`): **10 passed, 0 failed**
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - **Mid-month admission/exit & mid-period rate changes:** `PRO_RATA_DAILY` computes exact fractional days across join date and split rate windows; `FULL_MONTH` deduplicates updated rates with the same fee code cleanly.
  - **Holiday due dates & multiple batches:** Centre holidays shift computed `dueDate` forward (`adjustedForHoliday = true`); students enrolled across multiple differently priced batches receive itemized combined monthly invoices.
  - **Discounts, exemptions & inactive students with debt:** Percentage/flat discounts calculate cleanly; `EXEMPTION` generates `WAIVED` `0.00` invoice; deactivated students skip recurring monthly billing while keeping existing unpaid invoices payable.
  - **Partial, excess, duplicate, wrong student/invoice, oldest-invoice & pending verification:** Partial payments auto-allocate oldest-first; duplicate `Idempotency-Key` returns cached receipt (`409 IDEMPOTENCY_CONFLICT` on modified payload); excess payment and mismatched `studentId`/`invoiceId` rejected with `409 CONFLICT`; pending cheques leave invoice balance untouched until verified or rejected (`approve=true/false`).
  - **Append-only refunds, waivers, reversals & late fees:** All adjustments create immutable `payment_adjustments` rows (`LATE_FEE` applies once after grace period), reversals deactivate allocations and restore balances cleanly, and `GET /api/v1/fees/reconciliation` confirms `reconciled = true`.
  - **Reminders & consent:** Reminders run idempotently (`DUE_DATE`/`OVERDUE`), exclude `PAID`/`WAIVED` invoices, skip unconsented guardians (`NO_CONSENT`), and surface live WhatsApp records on the Student Profile Communications tab.

- **Security:**
  - Granular RBAC permissions enforced (`FEES_VIEW_ALL`, `FEES_MANAGE`, `PAYMENT_RECORD`, `PAYMENT_ADJUST`), including delegated tutor `PAYMENT_RECORD` access with `PAYMENT_ADJUST` strictly blocked (`403 FORBIDDEN`).
  - Cross-tenant access to invoices, payments, and structures returns `404 RESOURCE_NOT_FOUND` / empty lists.
  - Secret hygiene clean (`SECRET_HYGIENE_OK`).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 instance on `localhost:5433` via `TUTORFLOW_TEST_DB_URL`; CI runs on Java 21 with Docker/Testcontainers.

- **Regression:**
  - All Sprint 0 through Sprint 6 backend and frontend unit/integration/UI suites re-executed cleanly (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 7 tasks, edge cases, Milestone 4 deliverables, and Definition of Done checks verified.

- **Checkpoint:**
  - **Implementation Commit Hash:** `7a460d0`
  - **Commit Message:** `feat(sprint-7): implement fee structures, monthly billing, payment ledger, adjustments, reminders, and UI`
  - **Branch:** `feat/sprint-7-fees-payments` -> `develop` -> `main`
  - **Documentation Location:** `docs/audits/SPRINT_7_AUDIT.md`
