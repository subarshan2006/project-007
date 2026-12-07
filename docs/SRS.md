# TutorFlow — Software Requirements Specification (SRS Baseline v1.0)

**Status:** Sprint 0 Foundation Baseline  
**Source:** `TutorFlow_Complete_Sprint_Plan.pdf` (v1.0)  
**Product Principle:** One tuition centre = one independent management workspace. Each centre's users, students, guardians, batches, attendance, fees, messages, and reports must remain strictly isolated from every other centre.

---

## 1. Product Scope & Operating Model

### 1.1 In-Scope (Sprints 0–10)
- Multi-tenant centre registration, authentication, and workspace isolation
- Unified RBAC + granular permission model supporting **Admin Mode** and **Tutor Mode** (including solo teachers holding both under one account)
- Student & guardian records with flexible many-to-many sibling/guardian links and communication consent tracking
- Batches, recurring weekly timetables, deterministic session generation, holidays, cancellations, rescheduling
- Session-based attendance (`Present`, `Absent`, `Late`, `Leave`) with correction audit logs
- Asynchronous official WhatsApp Business Platform / Cloud API notifications for finalized absences and reminders, with webhook tracking and retry backoff
- Fee structures, monthly/custom invoices (decimal currency), offline payment allocations (cash/UPI/bank transfer), append-only adjustments/reversals, receipts, and reminders
- Daily/monthly attendance, finance, student, batch, and centre admin reports with PDF and Excel exports
- Academics (tests, marks, edit history, remarks), announcements, advanced reminders, multi-tutor assignment management, and human-approved AI summaries
- Security review, load/resilience verification, backup/restore drills, and production Docker deployment

### 1.2 Explicitly Out of Scope (Deferred)
- Student mobile application or student login accounts
- Parent portal or parent mobile application
- Online payment gateway integration
- Full school management ERP features
- Microservices decomposition
- Advanced SaaS subscription billing and marketplace

---

## 2. User Roles & Capabilities

| Capability | Centre Admin / Owner | Tutor |
| :--- | :--- | :--- |
| View all centre students | Yes | Assigned students only |
| Register / deactivate students | Yes | Only if permission granted |
| Create batches and schedules | Yes | No by default |
| Mark attendance | Yes | Assigned batches |
| Correct attendance | Yes (audited) | Permission-based (audited) |
| View centre-wide fee records | Yes | No by default |
| Record payments | Yes | Optional permission |
| View centre reports | Yes | Assigned data only |
| Manage tutors and permissions | Yes | No |
| Manage centre settings | Yes | No |

> **Solo Teacher Rule:** A single user account may hold both Admin and Tutor permissions. Switching between Admin Mode and Tutor Mode changes UI context and scoped views without creating separate identities or weakening backend authorization.

---

## 3. Functional Requirements by Sprint Domain

- **FR-1 (Tenant & Auth — Sprint 1):** Register tuition centre with owner details and timezone; generate unique `tenant_id`; authenticate users with hashed credentials, session/token expiry, password reset, account activation, rate limiting, and login audit events; resolve active tenant strictly from authenticated membership.
- **FR-2 (Students & Guardians — Sprint 2):** CRUD, search/filter, deactivate, archive, and rejoin students; tenant-scoped unique admission number; many-to-many guardian relationships; consent timestamp and source; historical retention across archival.
- **FR-3 (Batches & Timetable — Sprint 3):** Batch configuration, multi-batch enrollment, transfers with effective dates, recurring weekly schedules in centre timezone, deterministic `class_sessions` generation, holidays/cancellations/rescheduling, historical stability when recurring timetables change.
- **FR-4 (Admin & Tutor Modes — Sprint 4):** Mode-specific dashboards, mode switching, server-enforced permission checks across 9 permission groups (`centre`, `student`, `batch`, `attendance`, `fees`, `academics`, `reports`, `users`, `settings`), tutor lifecycle & batch assignment.
- **FR-5 (Attendance — Sprint 5):** Session-based marking (`Present`, `Absent`, `Late`, `Leave`), bulk mark-present, transactional finalization, `(class_session_id, student_id)` uniqueness, audited corrections, durable outbox event emission post-finalization.
- **FR-6 (WhatsApp Automation — Sprint 6):** Server-side Cloud API integration, approved template mapping, opt-in checks, async outbox processing, webhook verification + idempotency, retry backoff, delivery dashboard.
- **FR-7 (Fees & Payments — Sprint 7):** Fee structures, policy-based invoice generation, offline payment recording + allocations, immutable payment ledger with reversals/adjustments/waivers, receipts, scheduled reminders excluding settled invoices.
- **FR-8 (Reports & Exports — Sprint 8):** Daily/monthly attendance, finance, centre administration, and individual student reports; timezone-aligned date boundaries; PDF and formula-safe Excel exports; async export jobs for large datasets.
- **FR-9 (Academics, Announcements & Constrained AI — Sprint 9):** Tests, mark revisions, tutor remarks, targeted announcements, scheduled reminders, multi-tutor reassignment, and clearly badged AI summaries requiring human tutor approval before parent delivery.

---

## 4. Non-Functional Requirements (NFR)

1. **Security:** Fail-closed Spring Security defaults, least-privilege RBAC, server-side tenant resolution, no hardcoded secrets, input validation, rate limiting.
2. **Privacy:** Minimum necessary student/guardian PII, explicit guardian messaging consent audit, defined archival/export/deletion workflow.
3. **Reliability:** ACID transactions for attendance finalization/invoicing/payment allocation; idempotency keys; durable outbox; retry with backoff; verified PostgreSQL backup/restore.
4. **Auditability:** Immutable audit logs for login, attendance corrections, financial reversals/adjustments, permission changes, and centre settings updates.
5. **Performance:** Offset/keyset pagination on list endpoints, composite `(tenant_id, ...)` indexes, asynchronous generation for heavy reports.
6. **Usability & Accessibility:** Responsive Blue UI ([BLUE_COLOR_SYSTEM.md](./BLUE_COLOR_SYSTEM.md)), WCAG 2.1 AA contrast, keyboard navigation, clear empty/error states, confirmation dialogs for bulk actions.
7. **Observability & Time Handling:** Structured logs with correlation ID (`X-Request-Id`), Actuator health checks, UTC persistence (`TIMESTAMPTZ`) with per-centre timezone rendering.

---

## 5. Section 11 Policy Baseline (Tracked Before Business Modules)

The following business rules from Section 11 of the sprint plan have default architectural hooks in Sprint 0 and **must be confirmed before Sprint 2/5/6/7 implementation**:

| Policy Area | Architectural Readiness in Sprint 0 | Open Business Decision to Confirm |
| :--- | :--- | :--- |
| **Billing Policy** | `tenant_settings` JSON/columns reserved for policy config; decimal currency standard | Per-student vs. per-batch vs. per-subject; mid-month pro-rata & holiday rules |
| **Attendance Policy** | Explicit enum (`PRESENT`, `ABSENT`, `LATE`, `LEAVE`) + audit history | Whether `LEAVE` is excluded from absence % and whether `LATE` counts as present |
| **Guardian Messaging** | Consent timestamp + source + WhatsApp opt-in model | Primary recipient priority when multiple guardians exist; approved template wording |
| **Tutor Permissions** | Granular permission catalog seeded in `V2__seed_roles_and_permissions.sql` | Default delegable permissions (registration, correction window, payment recording) |
| **Centre Subscription** | Platform tenant status (`ACTIVE`, `SUSPENDED`) kept separate from student fee tables | Tier/usage quota limits for future SaaS billing |
| **Data Lifecycle** | Soft-archival status + `audit_logs` | Retention period for archived students and export/deletion SLA |
| **Payment Verification** | Receiver metadata + verification status hooks in payment plan | Whether tutor-recorded offline payments require Admin verification |
