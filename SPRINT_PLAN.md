# TutorFlow — Master Sprint Planner

> **Source Specification:** [TutorFlow_Complete_Sprint_Plan.pdf](./TutorFlow_Complete_Sprint_Plan.pdf) (Planning baseline • Version 1.0 • 7 December 2026)  
> **UI Color & Theme Spec:** [docs/BLUE_COLOR_SYSTEM.md](./docs/BLUE_COLOR_SYSTEM.md)

---

## 1. Project Baseline & Core Product Principle

| Dimension | Baseline |
| :--- | :--- |
| **Project Model** | Multi-tenant SaaS |
| **Operating Modes** | Admin + Tutor (one account may hold both permission sets) |
| **Architecture** | Modular monolith (separated domains in code, single initial backend deployment) |
| **Tech Stack** | React + TypeScript + Tailwind CSS \| Java 21 + Spring Boot \| PostgreSQL |
| **Roadmap** | Sprint 0–10 (11 sprints • approximately 22 weeks) |
| **Primary Users** | Tuition owners and tutors (parents receive WhatsApp notifications; students do not need accounts) |

**Product Principle:** One tuition centre = one independent management workspace. Each centre's users, students, guardians, batches, attendance, fees, messages, and reports must remain strictly isolated from every other centre.

### Scope Boundaries

- **Included in Initial Roadmap:** Centre registration, authentication, tenant isolation; Admin and Tutor modes, permissions; Students, guardians, batches, timetable; Attendance, WhatsApp notifications; Invoices, payments, reminders, reports; Academic records, tutor support, AI insights.
- **Deferred / Optional Later:** Student mobile application or student login; Parent portal or parent mobile application; Online payment gateway integration; School management functionality; Microservices architecture; Advanced subscription billing and marketplace.

---

## 2. Technology Stack & Architecture Rules

| Layer | Technology / Responsibility |
| :--- | :--- |
| **Frontend** | React + TypeScript; responsive web interface; Tailwind CSS (Blue theme via `docs/BLUE_COLOR_SYSTEM.md`) |
| **Backend** | Java 21 + Spring Boot; REST APIs; domain services |
| **Security** | Spring Security; JWT or secure session strategy; role/permission checks |
| **Database** | PostgreSQL; Spring Data JPA / Hibernate |
| **Migrations** | Flyway; versioned, repeatable database changes |
| **Background Work** | Spring Scheduler initially; durable job/queue pattern for notifications |
| **Messaging** | Official WhatsApp Business Platform / Cloud API |
| **Exports** | PDF generation library and Apache POI for Excel |
| **Testing** | JUnit 5, Mockito, Testcontainers, API and UI tests |
| **Deployment** | Docker, HTTPS, managed database, backups, monitoring |
| **API Docs** | OpenAPI / Swagger |

### Multi-Tenancy Strategy (Mandatory)
- Shared PostgreSQL database with `tenant_id` on every tenant-owned entity.
- Resolve active tenant from authenticated user's membership — **never trust a `tenant_id` supplied only by the browser**.
- Apply tenant scoping in service/repository access paths; consider PostgreSQL Row-Level Security (RLS) as defence in depth.
- Use tenant-aware unique constraints (e.g., `unique (tenant_id, admission_number)`).
- Validate that every relationship (student, guardian, batch, tutor, invoice) belongs to the same tenant.
- Run automated cross-tenant access tests continuously.

### Core Architecture Safeguards (Mandatory)
- Database transactions for attendance finalization, invoice generation, and payment allocation.
- Idempotency keys for operations that may be retried.
- Outbox or durable notification record so committed business events are not lost if a worker stops.
- Treat WhatsApp API calls as external, asynchronous operations; never block attendance saving on provider availability.
- Keep financial events auditable — reverse or adjust incorrect payments rather than deleting them; decimal currency only (never floating-point).
- Store timestamps in UTC and apply an explicit timezone per tuition centre for schedules, due dates, and reports.

---

## 3. Sprint Roadmap & Execution Tracker

> **Execution Rule:** Complete Sprint 0 foundation and resolve Section 4 pre-implementation decisions before building business modules. A sprint is only marked `COMPLETE` after passing the Definition of Done (Section 8) and recording a Sprint Audit Report.

| Sprint | Focus | Est. Duration | Milestone | Status | Audit Report |
| :---: | :--- | :---: | :--- | :---: | :---: |
| **0** | Architecture & project foundation | 1 week | Build-ready baseline | `[x] Complete` | [SPRINT_0_AUDIT.md](./docs/audits/SPRINT_0_AUDIT.md) |
| **1** | Authentication & tenant management | 2 weeks | Independent centre workspaces | `[x] Complete` | [SPRINT_1_AUDIT.md](./docs/audits/SPRINT_1_AUDIT.md) |
| **2** | Student & guardian management | 2 weeks | Student records | `[x] Complete` | [SPRINT_2_AUDIT.md](./docs/audits/SPRINT_2_AUDIT.md) |
| **3** | Batch & timetable management | 2 weeks | Scheduled class sessions | `[x] Complete` | [SPRINT_3_AUDIT.md](./docs/audits/SPRINT_3_AUDIT.md) |
| **4** | Admin & Tutor modes | 2 weeks | Role-based operations | `[x] Complete` | [SPRINT_4_AUDIT.md](./docs/audits/SPRINT_4_AUDIT.md) |
| **5** | Attendance management | 2 weeks | Reliable attendance | `[x] Complete` | [SPRINT_5_AUDIT.md](./docs/audits/SPRINT_5_AUDIT.md) |
| **6** | WhatsApp automation | 2 weeks | Parent absent alerts | `[x] Complete` | [SPRINT_6_AUDIT.md](./docs/audits/SPRINT_6_AUDIT.md) |
| **7** | Fee & payment management | 2 weeks | Financial tracking | `[x] Complete` | [SPRINT_7_AUDIT.md](./docs/audits/SPRINT_7_AUDIT.md) |
| **8** | Reports & analytics | 2 weeks | Daily/monthly reporting | `[x] Complete` | [SPRINT_8_AUDIT.md](./docs/audits/SPRINT_8_AUDIT.md) |
| **9** | Academic & advanced features | 2 weeks | Expanded management | `[x] Complete` | [SPRINT_9_AUDIT.md](./docs/audits/SPRINT_9_AUDIT.md) |
| **10** | Security, audit & production release | 3 weeks | Production candidate | `[x] Complete` | [SPRINT_10_AUDIT.md](./docs/audits/SPRINT_10_AUDIT.md) |

---

## 4. Pre-Implementation Risks & Decisions Checklist (Resolve Before Sprint 1 / In Sprint 0)

- [x] **Billing Policy:** Decided & implemented in Sprint 7 — configurable per-batch or centre-wide `fee_structures` (`FULL_MONTH` or `PRO_RATA_DAILY` daily proration for mid-month joins/exits and rate changes), holiday-shifted due dates (`holidays` check advances `dueDate` to next non-holiday day), student discounts/exemptions, and inactive-student exclusion from new recurring billing while keeping existing debt payable.
- [x] **Attendance Policy:** Decided & implemented in Sprint 5 — `LEAVE` defaults to excluded from attendance % (`EXCLUDE_FROM_ABSENCE`, configurable to `COUNT_AS_ABSENT`), and `LATE` defaults to counted as present (`COUNT_AS_PRESENT`, configurable to `HALF_DAY` or `COUNT_AS_ABSENT`) per tuition centre via `tenant_settings`.
- [x] **Guardian Messaging:** Decided & implemented in Sprints 2 & 6 — consent tracked with timestamp & source (`OPTED_IN` required); primary recipient selected by (`primaryContact DESC`, `createdAt ASC`) among `ACTIVE` guardians with `receivesNotifications = true`, `whatsappEnabled = true`, `OPTED_IN`, and valid phone, automatically falling back to eligible secondary guardian; explicit approved template management (`ABSENT_ALERT_V1` default) and immutable delivery/attempt logging.
- [x] **Tutor Permissions:** Decided & implemented in Sprint 4 — owners can delegate specific capabilities (`STUDENT_REGISTER`, `ATTENDANCE_CORRECT`, `PAYMENT_RECORD`, etc.) to tutors via `user_permission_overrides` without granting Admin Mode access.
- [ ] **Centre Subscription Model:** Plan future SaaS subscription and usage limits, keeping platform billing strictly separate from tuition fee accounting.
- [x] **Data Lifecycle:** Decided & implemented in Sprint 10 — explicit student soft-archival (`ARCHIVE` retaining ledger/audit history), GDPR/DPDP PII anonymization (`POST /api/v1/students/{studentId}/anonymize` redacting personal/guardian PII while preserving financial reconciliation & `STUDENT_PII_ANONYMIZED` audit trail), tenant privacy portability export (`GET /api/v1/system/privacy-export`), and tenant suspension blocking (`SUSPENDED` -> `403 FORBIDDEN`).
- [x] **Payment Verification:** Decided & implemented in Sprint 7 — every offline payment captures `receivedByUserId`/`receivedByName` and `verificationStatus` (`VERIFIED` or `PENDING_VERIFICATION`), keeping unverified payments excluded from invoice settlement until explicitly verified or rejected (`verify`/`reject` audit logs).

---

## 5. Detailed Sprint Execution Plans

---

### Sprint 0 – Architecture & Project Foundation
**Duration:** 1 week | **Focus:** Establish the technical and product foundation before feature implementation.

#### Implementation Tasks
- [x] Finalize SRS, functional and non-functional requirements, and acceptance criteria ([docs/SRS.md](./docs/SRS.md)).
- [x] Define modular monolith boundaries, tenant model, authorization model, and API conventions ([docs/ADR/](./docs/ADR/), [docs/API_CONVENTIONS.md](./docs/API_CONVENTIONS.md)).
- [x] Create Spring Boot backend (Java 21), React + TypeScript + Tailwind frontend, PostgreSQL database, and Flyway migrations.
- [x] Implement the Blue UI Color System tokens (`docs/BLUE_COLOR_SYSTEM.md` -> `frontend/src/styles/tokens.css`).
- [x] Configure Git repository, branch strategy, CI pipeline, test profiles, and environment variables.
- [x] Define standard error responses, logging conventions, pagination, validation, and OpenAPI/Swagger documentation.
- [x] Create initial `tenant`, `user`, `role`, `permission`, `membership`, `settings`, and `audit` structures.

#### Edge Cases & Failure Scenarios to Verify
- [x] Missing environment variables; database unavailable; invalid configuration.
- [x] Flyway migration rerun idempotency; incompatible API response contract.
- [x] Secrets committed to Git check; dev/test configuration accidentally shared.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Frontend and backend start locally; DB connects; migrations run; CI executes; API docs available; secrets not committed; dev and test environments isolated.
- **Deliverables:** Backend/frontend skeleton; database baseline; CI pipeline; architecture decision records (ADRs); initial SRS; UI color token baseline.

---

### Sprint 1 – Authentication & Tuition Centre Management
**Duration:** 2 weeks | **Focus:** Allow a centre owner to register a tuition centre and securely access its isolated workspace.

#### Implementation Tasks
- [x] Centre registration with name, owner, email, phone, address, and password (plus centre timezone).
- [x] Secure password hashing, login, logout, token/session expiry, password reset, account activation.
- [x] Generate unique `tenant_id` and create the first owner/admin membership.
- [x] Implement tenant resolution from authenticated identity and tenant-scoped data access across services/repositories.
- [x] Add account status, centre status, login audit events, and basic rate limiting.

#### Edge Cases & Failure Scenarios to Verify
- [x] Duplicate email; accidental duplicate centre registration.
- [x] Expired token; disabled user; suspended tenant; password reset account enumeration.
- [x] Concurrent sessions; owner loses access; user guesses another `tenant_id`; direct API cross-tenant request.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Multiple centres can register; each gets a unique tenant; owner can log in; tenant scoping enforced in backend; cross-tenant tests pass; unauthorized requests rejected.
- **Deliverables:** Authentication module; tenant registration; owner account; tenant isolation tests; security baseline.

---

### Sprint 2 – Student & Guardian Management
**Duration:** 2 weeks | **Focus:** Create student profiles and flexible parent/guardian relationships.

#### Implementation Tasks
- [x] Student create, view, update, search, filter, deactivate, archive, and rejoin workflows.
- [x] Student fields: name, admission number (`unique(tenant_id, admission_number)`), school, grade, subjects, joining date, status, optional DOB.
- [x] Guardian records: name, relationship, primary/secondary phone, WhatsApp preference, consent status (with timestamp & source).
- [x] Support many-to-many relationships: one guardian for multiple students (siblings) and multiple guardians for one student.
- [x] Consolidated student profile view with batch, attendance, fee, academic, and communication history tabs.

#### Edge Cases & Failure Scenarios to Verify
- [x] Same-name students; duplicate admission number within a centre (allowed across different centres).
- [x] One parent with siblings; two guardians; invalid phone format; phone number changes.
- [x] No WhatsApp; consent withdrawn; student leaves; student rejoins; duplicate registration; historical invoices or attendance preserved on archive.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Student & guardian CRUD works; relationships are tenant-safe; duplicate rules work; profiles show history; archived students retain financial and attendance history.
- **Deliverables:** Student & guardian modules; profile UI; validation; relationship tests; archive/rejoin behaviour.

---

### Sprint 3 – Batch & Timetable Management
**Duration:** 2 weeks | **Focus:** Define class groups and generate the scheduled sessions that attendance and reports depend on.

#### Implementation Tasks
- [x] Create, edit, activate, deactivate batches; configure subjects, grade, capacity, and assigned tutor.
- [x] Enroll students; support multiple batches per student and batch transfers with effective dates.
- [x] Create recurring weekly schedules with start/end times and centre timezone.
- [x] Generate individual `class_sessions` deterministically from recurring schedules.
- [x] Manage holidays, one-off classes, cancellations, rescheduling, and optional room details.
- [x] Keep generated historical sessions stable when a recurring timetable changes.

#### Edge Cases & Failure Scenarios to Verify
- [x] Empty batch; no tutor assigned; tutor schedule overlap; student enrolled in multiple simultaneous sessions.
- [x] Schedule edited after sessions generated; holiday conflict; cancelled class with existing attendance; reschedule collision.
- [x] Mid-month joining; transfer effective date; timezone boundary around midnight.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Batch management, student/tutor assignments, weekly timetable, holidays/cancellations work; session generation is deterministic; historical sessions preserved.
- **Deliverables:** Batch & timetable modules; class-session generation; scheduling validation; edge-case tests.

> **Milestone 1 (After Sprint 3):** Centre registration, students, guardians, batches, timetable.

---

### Sprint 4 – Admin & Tutor Modes
**Duration:** 2 weeks | **Focus:** Provide centre-wide owner control and restricted tutor workflows using one permission system.

#### Implementation Tasks
- [x] Build **Admin Dashboard** (Deep Navy shell) with centre-wide students, batches, tutors, classes, attendance, fees, notifications, and activity.
- [x] Build **Tutor Dashboard** (Cerulean Sky accent shell) with assigned classes, batches, students, pending attendance, timetable, tests, and remarks.
- [x] Implement instant mode switching UI for users holding both permission sets (same account/identity).
- [x] Create granular permission groups: `centre`, `student`, `batch`, `attendance`, `fees`, `academics`, `reports`, `users`, `settings`.
- [x] Enforce every permission in backend services and APIs (frontend visibility is supplementary only).
- [x] Allow owner to add, disable, and assign tutors.

#### Edge Cases & Failure Scenarios to Verify
- [x] Tutor attempts to access another tutor's batch or calls restricted API directly.
- [x] Admin revokes access during active session; tutor assigned to multiple batches; tutor removed while work is pending.
- [x] Solo teacher uses both modes; accidental removal of last active admin blocked; permission changes reflected cleanly.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Admin & Tutor dashboards work; mode switching works; permissions enforced server-side; assigned-data filtering works; centre-wide view is admin-only; critical access tests pass.
- **Deliverables:** Admin/Tutor interfaces; permission model; tutor assignment; authorization integration tests.

> **Milestone 2 (After Sprint 4):** Admin and Tutor modes with enforced permissions.

---

### Sprint 5 – Attendance Management
**Duration:** 2 weeks | **Focus:** Record accurate attendance against scheduled class sessions.

#### Implementation Tasks
- [x] Select today's scheduled class and load eligible enrolled students.
- [x] Mark `Present`, `Absent`, `Late`, or `Leave`; support bulk mark-present (with confirmation safeguard) and individual overrides.
- [x] Finalize attendance with validation and database transaction handling.
- [x] Enforce uniqueness on `(class_session_id, student_id)` via database constraint.
- [x] Provide student, batch, date-range, and daily attendance history.
- [x] Record corrections with `old_value`, `new_value`, `actor`, `timestamp`, and `reason`.
- [x] Emit a durable outbox event for absent-notification processing **only after finalization**.

#### Edge Cases & Failure Scenarios to Verify
- [x] Double submit; missed attendance; cancelled session cannot be marked; student not eligible for session.
- [x] Approved leave; late arrival; class spans midnight; student joins/transfers mid-period.
- [x] Two tutors edit concurrently; network drops during submit; accidental bulk present; edit after alert queued; empty session.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Attendance is session-based; duplicates prevented; cancelled sessions blocked; corrections audited; bulk marking works; history/summaries accurate; retries create no duplicates.
- **Deliverables:** Attendance UI/API; attendance history; correction audit; session eligibility logic; automated tests.

---

### Sprint 6 – WhatsApp Automation
**Duration:** 2 weeks | **Focus:** Send and track approved attendance notifications to eligible guardians.

#### Implementation Tasks
- [x] Integrate official WhatsApp Business Platform / Cloud API using server-side credentials.
- [x] Configure approved templates and guardian opt-in/consent management.
- [x] Create notification records from finalized absent attendance events (via outbox/durable queue).
- [x] Queue notifications and process asynchronously without blocking attendance saves.
- [x] Track states: `pending`, `queued`, `sent`, `delivered`, `read` (if provided), `failed`, `cancelled`.
- [x] Process provider webhooks with signature verification and idempotency.
- [x] Retry eligible transient errors with backoff; expose delivery status dashboard to Admin.

#### Edge Cases & Failure Scenarios to Verify
- [x] Invalid phone number; no WhatsApp account; no consent; multiple guardians; guardian preferences; parent with siblings.
- [x] Duplicate event; duplicate webhook; rate limit; provider outage; unapproved template; expired credentials; retry exhaustion.
- [x] Attendance corrected from Absent to Present after alert queued; worker crashes mid-batch.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Attendance save independent of WhatsApp availability; zero duplicate sends on retries; provider statuses recorded accurately; consent checked; failed messages visible; secrets server-side only.
- **Deliverables:** WhatsApp integration; template config; notification queue/outbox; webhook handler; delivery dashboard; retry tests.

> **Milestone 3 (After Sprint 6):** ✅ Completed — Usable attendance and WhatsApp absent-alert workflow.

---

### Sprint 7 – Fee & Payment Management
**Duration:** 2 weeks | **Focus:** Track fee obligations, payments, balances, receipts, and reminders accurately.

#### Implementation Tasks
- [x] Configure monthly or custom fee structures, due dates, effective dates, discounts, exemptions, and optional late fee rules.
- [x] Generate monthly invoices for eligible active students per documented billing policy (decimal currency only).
- [x] Record offline payments (cash, UPI, bank transfer, etc.) with receiver metadata and verification flag.
- [x] Support full and partial payments, payment allocation, receipts, and outstanding balances.
- [x] Support refunds, reversals, waivers, and adjustments via append-only traceable entries (never silent delete).
- [x] Schedule upcoming, due-date, and overdue reminders respecting guardian preferences and settled invoices.
- [x] Maintain immutable transaction history and reconcile invoice totals against allocations.

#### Edge Cases & Failure Scenarios to Verify
- [x] Mid-month admission or exit; fee changes mid-period; partial/excess/duplicate payment; wrong student/invoice; old invoice payment.
- [x] Refund; discount; waived fee; multiple batches with different fees; inactive student with debt; payment pending verification.
- [x] Due date on holiday; reminder sent right after payment; concurrent payment submissions.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Invoices follow policy; partial payments calculate accurately; payment records immutable; adjustments auditable; reminders exclude settled invoices; financial totals reconcile.
- **Deliverables:** Fee structures; invoice generation; payment ledger/allocation; receipts; reminder jobs; reconciliation tests.

> **Milestone 4 (After Sprint 7):** ✅ Completed — Fee invoices, payments, balances, and reminders.

---

### Sprint 8 – Reports & Analytics
**Duration:** 2 weeks | **Focus:** Give owners and authorized tutors accurate daily, monthly, student, batch, and finance reports.

#### Implementation Tasks
- [x] Daily attendance report: scheduled classes, present, absent, late, leave, batch breakdown, notification status.
- [x] Monthly attendance report: eligible sessions, attendance rate, absence trend, student and batch comparisons.
- [x] Finance report: billed amount, collected amount, outstanding, overdue, discounts, refunds, collection trend.
- [x] Centre administration report: active students, admissions, discontinued students, batches, tutor activity.
- [x] Individual student report: profile, attendance, fee history, test results, tutor remarks.
- [x] Export PDF (branded `#0F2744` navy headers) and Excel (Apache POI) with permission checks and CSV/formula-injection sanitization.
- [x] Use consistent centre-timezone date/time boundaries and report-generation snapshots/async jobs for large exports.

#### Edge Cases & Failure Scenarios to Verify
- [x] No data / clear empty states; student joins/leaves mid-month; cancelled sessions; multiple batches; partial invoices; refunds.
- [x] Report generated during concurrent edits; large exports blocking core APIs; timezone boundaries; PDF page overflow.
- [x] Spreadsheet formula injection (`=`, `+`, `-`, `@`); tutor attempts to request centre-wide report.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Reports reconcile with source data; date filters accurate; PDF/Excel exports work safely; permissions enforced; large exports async; empty states clear.
- **Deliverables:** Daily/monthly dashboards; student & batch reports; finance reports; PDF/Excel exports; reconciliation tests.

> **Milestone 5 (After Sprint 8):** ✅ Completed — Daily/monthly reports and exports.

---

### Sprint 9 – Academic & Advanced Features
**Duration:** 2 weeks | **Focus:** Add academic progress, announcements, reminders, multiple-tutor administration, and carefully bounded AI assistance.

#### Implementation Tasks
- [x] Create tests with subject, date, maximum marks, and grading rules; record and revise results with edit history.
- [x] Generate academic summaries and student progress comparisons.
- [x] Add tutor remarks and approval controls for parent-facing summaries.
- [x] Create batch-specific and centre-wide announcements with recipient selection and delivery tracking.
- [x] Schedule reminders for tests, pending attendance, classes, and unresolved fees.
- [x] Manage multiple tutors, assignments, permissions, and reassignment workflows.
- [x] Add AI-assisted summaries/trend flags grounded strictly in stored records; **clearly mark AI drafts and require tutor human approval before parent delivery**.

#### Edge Cases & Failure Scenarios to Verify
- [x] Missed/cancelled test; marks exceed maximum; marks edited after publication; subject changes; tutor leaves.
- [x] Announcement targets inactive students; parent opts out; duplicate scheduled announcement.
- [x] AI has insufficient data; inaccurate AI summary; prevention of unreviewed AI text sent externally.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Academic records/reports work; announcements respect consent and recipient scope; tutor assignments auditable; AI output visually marked (`AI Draft • Review Required`) and blocked from external delivery without human approval.
- **Deliverables:** Academic module; announcements; advanced reminders; tutor administration; constrained AI assistant.

> **Milestone 6 (After Sprint 9):** ✅ Completed — Academic tracking, multiple tutors, advanced reminders, AI assistance.

---

### Sprint 10 – Security, Audit & Production Release
**Duration:** 3 weeks | **Focus:** Harden the product, verify data integrity, test operational recovery, and prepare production deployment.

#### Implementation Tasks
- [x] Conduct tenant-isolation, authentication, authorization, input validation, and API security review.
- [x] Review rate limits, upload validation, secrets management, webhook security, sensitive data handling, and structured logging.
- [x] Verify transaction boundaries, idempotency, audit logs, and full financial reconciliation.
- [x] Configure automated PostgreSQL backups and perform verified restore drills.
- [x] Load test representative centre/student volumes, bulk attendance submissions, invoice runs, and large reports.
- [x] Configure Docker production deployment, HTTPS, monitoring, health checks, alerts, and documented rollback.
- [x] Complete user acceptance testing (UAT), release notes, operational runbooks, and known-issue register.

#### Edge Cases & Failure Scenarios to Verify
- [x] DB outage during payment; app restart during invoice generation; notification worker crash; duplicate scheduled job.
- [x] Concurrent admin updates; failed backup/restore; tenant suspension; data export/deletion request.
- [x] Lost session; WhatsApp outage; malformed webhook; deployment rollback.

#### Acceptance Criteria & Deliverables
- **Acceptance:** Security review passed; tenant isolation verified; financial reconciliation passes; backup/restore verified; 0 critical/high defects; monitoring/alerts active; deployment & rollback documented.
- **Deliverables:** Production candidate; security report; test evidence; runbooks; release notes; verified backup/restore.

> **Milestone 7 (After Sprint 10):** ✅ Completed — Security-reviewed production release candidate (`v1.0.0`).

---

## 6. Initial Database Entity Inventory (14 Domains / 41 Proposed Tables)

> Planning baseline from Section 5 of the specification. Exact columns, keys, indexes, and constraints are finalized in Sprint 0 and refined per sprint.

| Domain | Proposed Tables / Entities |
| :--- | :--- |
| **Tenant** | `tenants`, `tenant_settings` |
| **Authentication** | `users`, `roles`, `permissions`, `user_roles`, `role_permissions`, `tenant_memberships` |
| **Tutor** | `tutor_profiles`, `tutor_batch_assignments` |
| **Student** | `students`, `guardians`, `student_guardians` |
| **Batch** | `batches`, `batch_students` |
| **Timetable** | `class_schedules`, `class_sessions`, `holidays` |
| **Attendance** | `attendance_records`, `attendance_corrections` |
| **Fees** | `fee_structures`, `fee_invoices`, `invoice_items` |
| **Payments** | `payments`, `payment_allocations`, `payment_adjustments` |
| **Academics** | `subjects`, `tests`, `test_results`, `tutor_remarks` |
| **Notifications** | `notification_templates`, `notifications`, `notification_attempts`, `webhook_events` |
| **Reports** | `report_jobs`, `generated_reports` |
| **Announcements** | `announcements`, `announcement_recipients` |
| **Audit / Reliability** | `audit_logs`, `idempotency_records`, `outbox_events`, `background_job_logs` |

### Mandatory Data Integrity Rules
1. Every tenant-owned row includes `tenant_id` with tenant-aware foreign-key or service-level relationship validation.
2. Unique constraints are scoped to tenant where appropriate (e.g., `(tenant_id, admission_number)`).
3. Attendance enforces a unique constraint on `(class_session_id, student_id)`.
4. Invoice and payment allocations use decimal currency types (`NUMERIC`/`BigDecimal`), never floating-point arithmetic.
5. Payment records are append-only in normal operation; corrections use reversal/adjustment records.
6. Class sessions preserve historical schedule and enrolment eligibility needed to explain past attendance.
7. Guardian communication preferences and consent store timestamp and source.

---

## 7. Cross-Sprint Non-Functional Requirements & Test Strategy

### Non-Functional Requirements (Section 6)
- **Security:** Authentication, least privilege, tenant isolation, safe secrets, secure APIs.
- **Privacy:** Minimum necessary student/guardian data; restricted access; retention/deletion policy.
- **Reliability:** Transactions, idempotency, durable jobs, retry policy, backup/restore.
- **Auditability:** Record sensitive changes to attendance, fees, permissions, and centre settings.
- **Performance:** Paginate lists; index tenant and date filters; run large exports asynchronously.
- **Usability:** Responsive UI; clear empty/error states; confirm/prevent accidental bulk actions.
- **Accessibility:** Keyboard support, labels, WCAG AA contrast (`docs/BLUE_COLOR_SYSTEM.md`), readable validation feedback.
- **Observability:** Structured logs, metrics, health checks, failed-job & provider alerts.
- **Time Handling:** Consistent UTC storage; apply each centre's timezone to schedules and reports.
- **Compliance:** Privacy, messaging, and WhatsApp Business Platform requirements.

### 9-Layer Test Strategy (Section 7)
1. **Unit:** Business rules, fee calculations, attendance eligibility, permission checks.
2. **Integration:** Spring services with PostgreSQL (Testcontainers), transactions, migrations, scheduled jobs.
3. **API:** Validation, response contracts, authentication, authorization, pagination.
4. **Tenant Isolation:** Centre A cannot read, modify, infer, or export Centre B data.
5. **UI / Workflow:** Admin & tutor tasks, form validation, mode switching, mobile responsiveness.
6. **External Integration:** WhatsApp failures, duplicate webhooks, template errors, retries.
7. **Financial:** Invoice totals, allocations, partial payments, reversals, outstanding balances.
8. **Regression:** Every completed sprint's critical workflows continue to pass.
9. **Load / Resilience:** Bulk attendance, invoice generation, large reports, worker restart, DB outage.

---

## 8. Definition of Done (Per Sprint)

- [x] All sprint scope items implemented and reviewed.
- [x] Database migrations and rollback considerations documented.
- [x] API validation and backend authorization enforced.
- [x] Identified edge cases have automated tests or documented manual verification evidence.
- [x] Unit, integration, and relevant regression tests pass.
- [x] Frontend and backend workflows verified end-to-end.
- [x] Zero unresolved critical or high-severity defects.
- [x] Security and tenant-isolation checks pass for the changed area.
- [x] Documentation and OpenAPI contracts updated.
- [x] Sprint audit report completed and verified Git checkpoint created.

---

## 9. Sprint Audit Report Template

Copy this structure into `docs/audits/SPRINT_<N>_AUDIT.md` at the close of every sprint:

```markdown
# Sprint <N> Audit Report — <Sprint Title>

- **Scope:** Planned requirements and acceptance criteria
- **Implementation:** Features completed; files created/modified; Flyway migrations / DB changes
- **Tests:** Commands run, test counts, pass/fail results, manual scenarios
- **Edge Cases:** Verified cases, failures found, fixes applied
- **Security:** Authorization, tenant isolation, sensitive-data review
- **Known Issues:** Remaining limitations and severity
- **Regression:** Previously completed functionality rechecked
- **Decision:** COMPLETE / NOT COMPLETE (with reasons)
- **Checkpoint:** Commit hash, commit message, branch, documentation location
```
