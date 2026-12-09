# TutorFlow — API Conventions & Standards

**Status:** Sprint 0 Baseline  
**OpenAPI / Swagger UI:** `/swagger-ui.html` | Spec JSON: `/v3/api-docs`  
**Health Endpoint:** `/actuator/health` | Custom System Ping: `/api/v1/system/health`

---

## 1. URL & Versioning Conventions
- All REST endpoints are prefixed with `/api/v1`.
- Use plural nouns for collections (`/api/v1/students`, `/api/v1/batches`, `/api/v1/class-sessions`).
- Never accept `tenantId` in URL paths or untrusted query parameters to switch tenants; active tenant is always derived from the authenticated principal.

## 2. Standard Error Format (RFC 7807 `ProblemDetail`)
All `4xx` and `5xx` errors return `application/problem+json` via `GlobalExceptionHandler`:

```json
{
  "type": "https://tutorflow.app/errors/validation-failed",
  "title": "Validation Failed",
  "status": 400,
  "detail": "One or more request fields failed validation.",
  "instance": "/api/v1/students",
  "errorCode": "VALIDATION_ERROR",
  "correlationId": "c1f8c2a9-9f4c-4c3e-9a48-34f9f7b12345",
  "timestamp": "2026-12-07T13:10:00Z",
  "fieldErrors": [
    { "field": "admissionNumber", "message": "must not be blank" }
  ]
}
```

### Standard Error Codes
- `VALIDATION_ERROR` (`400`)
- `MALFORMED_REQUEST` (`400`)
- `UNAUTHORIZED` (`401`)
- `FORBIDDEN` (`403`)
- `RESOURCE_NOT_FOUND` (`404`)
- `CONFLICT` / `DUPLICATE_RESOURCE` (`409`)
- `IDEMPOTENCY_CONFLICT` (`409`)
- `RATE_LIMIT_EXCEEDED` (`429`)
- `INTERNAL_ERROR` (`500` — never leaks stack traces or SQL details)

## 3. Pagination & Sorting Standard
List endpoints return `PageResponse<T>`:

```json
{
  "items": [],
  "page": 0,
  "size": 20,
  "totalElements": 0,
  "totalPages": 0,
  "hasNext": false,
  "hasPrevious": false
}
```
- Query params: `?page=0&size=20&sort=createdAt,desc`
- Server caps `size` (default `20`, max `100`) to prevent unbounded queries.

## 4. Headers & Observability
- **`X-Request-Id`:** Accepted from caller (if valid UUID/safe token) or generated per request by `CorrelationIdFilter`, echoed on responses, and bound to MDC logging (`correlationId`, `tenantId`).
- **`Idempotency-Key`:** Required/supported on retriable state-changing POST endpoints (attendance finalization, payments, notification triggers).

## 5. Validation & Time Rules
- Use Jakarta Bean Validation (`@Valid`, `@NotBlank`, `@NotNull`, `@Size`, `@Pattern`) on request DTOs.
- All JSON timestamps serialize in ISO-8601 UTC (`2026-12-07T13:10:00Z`); local calendar dates use `YYYY-MM-DD` evaluated in the centre's configured IANA timezone.

## 6. Sprint 1 Authentication & Centre Workspace Contract
- **Public Auth Endpoints:** `POST /api/v1/auth/register-centre`, `POST /api/v1/auth/activate`, `POST /api/v1/auth/activate/resend`, `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh`, `POST /api/v1/auth/password-reset/request`, `POST /api/v1/auth/password-reset/confirm`.
- **Authenticated Session & Profile Endpoints:** `GET /api/v1/auth/me`, `POST /api/v1/auth/logout`, `POST /api/v1/auth/logout-all`, `GET /api/v1/auth/sessions`, `DELETE /api/v1/auth/sessions/{sessionId}`.
- **Tenant-Scoped Centre Endpoints:** `GET /api/v1/centre`, `PATCH /api/v1/centre`, `GET /api/v1/centre/audit-logs`, `GET /api/v1/centre/members`, `PATCH /api/v1/centre/members/{userId}/status`.
- **Security Headers & Rate Limiting:** `429 RATE_LIMIT_EXCEEDED` responses include `Retry-After` (seconds) and `retryAfterSeconds`. Any `X-Tenant-Id` header or `tenantId` query parameter that conflicts with the authenticated session's resolved tenant is rejected with `403 FORBIDDEN`.

## 7. Sprint 2 Student & Guardian Contract
- **Student Endpoints:** `POST /api/v1/students` (supports `Idempotency-Key`), `GET /api/v1/students` (query/status/grade/subject/scope filters + `PageResponse`), `GET /api/v1/students/{studentId}`, `GET /api/v1/students/{studentId}/profile`, `PATCH /api/v1/students/{studentId}`, `POST /api/v1/students/{studentId}/deactivate`, `POST /api/v1/students/{studentId}/archive`, `POST /api/v1/students/{studentId}/rejoin`.
- **Guardian & Relationship Endpoints:** `POST /api/v1/guardians`, `GET /api/v1/guardians`, `GET /api/v1/guardians/{guardianId}`, `PATCH /api/v1/guardians/{guardianId}`, `POST /api/v1/students/{studentId}/guardians`, `PATCH /api/v1/students/{studentId}/guardians/{guardianId}`, `DELETE /api/v1/students/{studentId}/guardians/{guardianId}`.
- **Authorization:** Read routes require `STUDENT_VIEW_ALL` or `STUDENT_VIEW_ASSIGNED` (users without `STUDENT_VIEW_ALL` are strictly scoped server-side to students enrolled in their assigned batches); registration/edits/linking require `STUDENT_REGISTER`; deactivate/archive/rejoin transitions require `STUDENT_ARCHIVE`.

## 8. Sprint 3 Batch & Timetable Contract
- **Tutor & Batch Endpoints:** `POST /api/v1/tutors`, `GET /api/v1/tutors`, `POST /api/v1/batches`, `GET /api/v1/batches`, `GET /api/v1/batches/{batchId}`, `PATCH /api/v1/batches/{batchId}`, `POST /api/v1/batches/{batchId}/activate`, `POST /api/v1/batches/{batchId}/deactivate`.
- **Enrollment & Transfer Endpoints:** `GET /api/v1/batches/{batchId}/enrollments`, `POST /api/v1/batches/{batchId}/enrollments`, `POST /api/v1/batches/{batchId}/enrollments/{studentId}/withdraw`, `POST /api/v1/batches/{batchId}/enrollments/{studentId}/transfer`.
- **Timetable, Session & Holiday Endpoints:** `POST/GET /api/v1/batches/{batchId}/schedules`, `PATCH /api/v1/schedules/{scheduleId}`, `POST /api/v1/batches/{batchId}/sessions/generate`, `POST /api/v1/batches/{batchId}/sessions/one-off`, `GET /api/v1/class-sessions`, `GET /api/v1/class-sessions/{sessionId}`, `GET /api/v1/class-sessions/{sessionId}/eligible-students`, `POST /api/v1/class-sessions/{sessionId}/cancel`, `POST /api/v1/class-sessions/{sessionId}/reschedule`, `POST/GET /api/v1/holidays`, `DELETE /api/v1/holidays/{holidayId}`.
- **Authorization:** Read routes require `BATCH_VIEW_ALL` or `BATCH_VIEW_ASSIGNED` (users without `BATCH_VIEW_ALL` are restricted to batches/sessions assigned to their `TutorProfile`, returning `403 FORBIDDEN` on unassigned resources); mutations require `BATCH_MANAGE`.

## 9. Sprint 4 Admin/Tutor Modes, Dashboards & Permission Overrides Contract
- **Dashboard Endpoints:** `GET /api/v1/dashboard/admin` (requires `CENTRE_MANAGE`, `STUDENT_VIEW_ALL`, or `BATCH_VIEW_ALL`), `GET /api/v1/dashboard/tutor` (requires `BATCH_VIEW_ASSIGNED`, `ATTENDANCE_MARK`, or `STUDENT_VIEW_ASSIGNED`; always scoped strictly to caller's `TutorProfile`).
- **Tutor Access & Permission Endpoints:**
  - `GET /api/v1/centre/permissions` — returns all 9 permission groups, 22 granular permissions, and role baselines.
  - `GET /api/v1/centre/tutors`, `POST /api/v1/centre/tutors` — list & create tutor accounts with roles, `permissionOverrides`, linked `TutorProfile`, and initial batches.
  - `POST /api/v1/centre/tutors/enable-self` — enables Tutor Mode profile & `TUTOR` role for the authenticated centre admin/owner on the same account.
  - `PUT /api/v1/centre/tutors/{userId}/permissions` — updates roles and `GRANT`/`REVOKE` overrides (enforces last-active-admin safeguard with `409 CONFLICT`; live-reflected on existing tokens).
  - `PUT /api/v1/centre/tutors/{userId}/batches` — syncs active batch assignments & upcoming unmarked session ownership.
  - `POST /api/v1/centre/tutors/{userId}/disable`, `POST /api/v1/centre/tutors/{userId}/reactivate` — revokes sessions immediately while cleanly reassigning or clearing future unmarked sessions and preserving attended historical sessions.
- **Mode Header & Fail-Closed Resolution:** Clients may pass `X-Workspace-Mode: ADMIN | TUTOR` as a UI workspace hint; `JwtAuthenticationFilter` clamps it strictly against `UserAuthorityResolver.resolveAvailableModes(...)` so tutors cannot elevate privileges via headers.

## 10. Sprint 5 Attendance Management Contract
- **Session Register & Marking Endpoints:**
  - `GET /api/v1/attendance/sessions/{sessionId}` (`ATTENDANCE_MARK`, `ATTENDANCE_VIEW_ALL`, or `BATCH_VIEW_ASSIGNED`) — returns eligible students for `sessionDate`, saved draft/finalized rows, `attendanceVersion`, policies, and correction audit trail.
  - `PUT /api/v1/attendance/sessions/{sessionId}/draft` (`ATTENDANCE_MARK`) — saves draft marks (`finalized = false`) without emitting absent notification outbox events; blocks cancelled/rescheduled/already-finalized sessions (`409 CONFLICT`).
  - `POST /api/v1/attendance/sessions/{sessionId}/finalize` (`ATTENDANCE_MARK`, supports `Idempotency-Key` header) — validates all eligible students, checks `expectedVersion` + `confirmBulkMark` safeguard, sets session `COMPLETED` + `attendanceFinalized = true`, and writes `ATTENDANCE_ABSENT_FINALIZED` outbox events transactionally.
  - `POST /api/v1/attendance/records/{recordId}/correct` (`ATTENDANCE_CORRECT`) — requires non-blank `reason`, writes immutable `attendance_corrections` audit row, reconciles/cancels `PENDING` absent outbox events, and emits `ATTENDANCE_ABSENT_SUPERSEDED` or new `ATTENDANCE_ABSENT_FINALIZED`.
- **History & Policy Endpoints:**
  - `GET /api/v1/attendance/history/daily?date=YYYY-MM-DD`, `GET /api/v1/attendance/history/batches/{batchId}`, `GET /api/v1/attendance/history/students/{studentId}`.
  - `PATCH /api/v1/centre` supports configurable `attendanceLatePolicy` (`COUNT_AS_PRESENT`, `HALF_DAY`, `COUNT_AS_ABSENT`) and `attendanceLeavePolicy` (`EXCLUDE_FROM_ABSENCE`, `COUNT_AS_ABSENT`).

## 11. Sprint 6 WhatsApp Automation & Webhooks Contract
- **Template & Delivery Management Endpoints (Admin RBAC):**
  - `GET /api/v1/notifications/templates` (`CENTRE_MANAGE`, `SETTINGS_MANAGE`, or `ATTENDANCE_VIEW_ALL`) — lists centre templates and ensures default `ABSENT_ALERT_V1` (`APPROVED`) exists.
  - `POST /api/v1/notifications/templates`, `PATCH /api/v1/notifications/templates/{templateId}` (`CENTRE_MANAGE` or `SETTINGS_MANAGE`) — create and approve/reject templates (`DRAFT`, `PENDING_APPROVAL`, `APPROVED`, `REJECTED`).
  - `GET /api/v1/notifications?status=&studentId=&page=0&size=20` (`CENTRE_MANAGE`, `SETTINGS_MANAGE`, or `ATTENDANCE_VIEW_ALL`) — returns `whatsappEnabled`, 7-state counts (`PENDING`, `QUEUED`, `SENT`, `DELIVERED`, `READ`, `FAILED`, `CANCELLED`), filtered notification items, failure reasons, and `attempts` history.
  - `POST /api/v1/notifications/dispatch-now`, `POST /api/v1/notifications/{notificationId}/retry` (`CENTRE_MANAGE` or `SETTINGS_MANAGE`) — drains centre outbox/retry queue asynchronously and re-evaluates fixed failures (consent, phone, approved template) for retry.
- **Public Verified Webhook Endpoints (`/api/v1/webhooks/whatsapp`):**
  - `GET /api/v1/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=...&hub.challenge=...` — verifies configured challenge token (`200` echo or `403 FORBIDDEN`).
  - `POST /api/v1/webhooks/whatsapp` — validates constant-time `X-Hub-Signature-256` HMAC-SHA256 signature against raw payload (`401 UNAUTHORIZED` on mismatch), deduplicates by `(provider, provider_event_key)` (`webhook_events`), and progresses delivery states forward without regressive downgrades (`SENT -> DELIVERED -> READ` or `FAILED`).
- **Server-Side Secret Boundary:** WhatsApp Cloud API credentials (`accessToken`, `phoneNumberId`, `appSecret`, `verifyToken`) reside exclusively in server environment/configuration (`WhatsAppProperties`) and are never exposed in REST payloads or frontend bundles.

## 12. Sprint 7 Fee & Payment Management Contract
- **Fee Structures & Discounts Endpoints (`FEES_VIEW_ALL`, `FEES_MANAGE`):**
  - `GET /api/v1/fees/structures`, `POST /api/v1/fees/structures`, `PATCH /api/v1/fees/structures/{structureId}` — configure per-batch or centre-wide fees, `PRO_RATA_DAILY` vs `FULL_MONTH` rules, effective date ranges, due days, and late-fee grace settings.
  - `GET /api/v1/fees/discounts`, `POST /api/v1/fees/discounts`, `POST /api/v1/fees/discounts/{discountId}/deactivate` — assign `FLAT`, `PERCENTAGE`, or `EXEMPTION` rules per student/batch.
- **Invoices & Billing Endpoints:**
  - `POST /api/v1/fees/invoices/generate-monthly` (`FEES_MANAGE`) — idempotently generates monthly invoices (`YYYY-MM`), prorates mid-month join/exit/rate changes, respects active exemptions/discounts, skips inactive students, and shifts holiday due dates forward (`adjustedForHoliday`).
  - `POST /api/v1/fees/invoices/custom`, `GET /api/v1/fees/invoices`, `GET /api/v1/fees/invoices/{invoiceId}`, `POST /api/v1/fees/invoices/apply-late-fees`.
- **Payments, Verification, Append-Only Adjustments, Reconciliation & Reminders:**
  - `GET /api/v1/fees/payments`, `POST /api/v1/fees/payments` (`PAYMENT_RECORD`, supports `Idempotency-Key`, oldest-invoice auto-allocation or explicit invoice allocations, `pendingVerification`, receiver metadata).
  - `POST /api/v1/fees/payments/{paymentId}/verify` (`PAYMENT_ADJUST` or `FEES_MANAGE`) — verifies or rejects pending payments without silent deletion.
  - `POST /api/v1/fees/adjustments` (`PAYMENT_ADJUST`) — appends immutable `REFUND`, `REVERSAL`, `WAIVER`, `LATE_FEE`, or `MANUAL_CREDIT` records with mandatory audit reason.
  - `GET /api/v1/fees/reconciliation`, `GET /api/v1/fees/reminders`, `POST /api/v1/fees/reminders/run`.

## 13. Sprint 8 Reports, Branded Exports & Snapshot Jobs Contract
- **RBAC-Scoped Analytical Endpoints:**
  - `GET /api/v1/reports/attendance/daily?date=YYYY-MM-DD&batchId=&scope=` (`REPORTS_VIEW_ALL` or `REPORTS_VIEW_ASSIGNED`) — centre-timezone daily attendance summary, per-session & batch breakdown, and WhatsApp absent alert delivery counts (`SENT`, `DELIVERED`, `READ`, `FAILED`, `QUEUED`, `CANCELLED`).
  - `GET /api/v1/reports/attendance/monthly?month=YYYY-MM&batchId=&scope=` (`REPORTS_VIEW_ALL` or `REPORTS_VIEW_ASSIGNED`) — monthly attendance rate, absence trend by day, batch comparison, and student comparison excluding cancelled sessions.
  - `GET /api/v1/reports/finance?fromDate=&toDate=` (`REPORTS_VIEW_ALL` only; `403 FORBIDDEN` for tutor-scoped users) — reconciled billing summary (`totalBilled`, `totalDiscounts`, `totalLateFees`, `totalWaived`, `totalCollectedGross`, `totalRefunded`, `netCollected`, `totalOutstanding`, `overdueAmount`, `reconciled`), period trend, and invoice ledger rows.
  - `GET /api/v1/reports/centre?fromDate=&toDate=` (`REPORTS_VIEW_ALL` only; `403 FORBIDDEN` for tutor-scoped users) — centre student funnel (`activeStudents`, `newAdmissionsInPeriod`, `inactiveStudents`, `archivedStudents`), batch utilization, and tutor activity breakdown.
  - `GET /api/v1/reports/students/{studentId}?fromDate=&toDate=&scope=` (`REPORTS_VIEW_ALL` or `REPORTS_VIEW_ASSIGNED` for students in assigned batches) — consolidated student profile, attendance metrics, fee invoices/balance, test/remark counts, and WhatsApp notifications sent.
- **Branded Exports & OWASP Spreadsheet Sanitization:**
  - `GET /api/v1/reports/export?reportType=&format=PDF|XLSX|CSV&...` — synchronous export returning `application/pdf` (OpenPDF `#0F2744` Deep Navy headers, multi-page header repeat & empty state handling), `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` (Apache POI `#0F2744` styling), or UTF-8 CSV. All cell strings starting with `=`, `+`, `-`, `@`, `\t`, or `\r` (after leading-whitespace normalization) are neutralized with a leading apostrophe (`'`).
- **Async Point-in-Time Snapshot Export Jobs:**
  - `POST /api/v1/reports/jobs` (`202 ACCEPTED`) — captures the tabular snapshot transactionally before triggering background rendering (`@Async`) so concurrent edits never cause mid-export tearing; persists artifact SHA-256 & bytes in `generated_reports`.
  - `GET /api/v1/reports/jobs`, `GET /api/v1/reports/jobs/{jobId}`, `GET /api/v1/reports/jobs/{jobId}/download` — poll job lifecycle (`QUEUED`, `PROCESSING`, `COMPLETED`, `FAILED`) and download binary attachment within strict tenant + role scope.

## 14. Sprint 9 Academics, Guardrailed AI, Announcements & Scheduled Reminders Contract
- **Subjects, Tests, Mark Revisions & Analytics (`/api/v1/academics/*`):**
  - `GET /api/v1/academics/subjects`, `POST /api/v1/academics/subjects` (`ACADEMICS_MANAGE`) — manage centre subjects with case-insensitive uniqueness.
  - `GET /api/v1/academics/tests`, `POST /api/v1/academics/tests`, `PATCH /api/v1/academics/tests/{testId}`, `POST /api/v1/academics/tests/{testId}/cancel` — manage tests (`PERCENTAGE`, `PASS_FAIL`, `GRADE_BANDS`), change subjects cleanly, cancel assessments (`409` blocks subsequent mark entry), and automatically reassign open tests when a tutor departs.
  - `GET /api/v1/academics/tests/{testId}/results`, `PUT /api/v1/academics/tests/{testId}/results`, `GET /api/v1/academics/tests/{testId}/revisions` — record `APPEARED` / `ABSENT` / `EXEMPT` scores (validating `0 <= marks <= maxMarks`) and enforce mandatory `revisionReason` + immutable `test_result_revisions` rows on post-publish edits.
  - `GET /api/v1/academics/analytics?batchId=&studentId=` — cohort and student progress summaries uniting stored test percentages with 90-day attendance rates.
- **Tutor Remarks & Bounded AI Draft Gate (`/api/v1/academics/remarks*`):**
  - `POST /api/v1/academics/remarks/ai-draft` — generates strictly data-grounded AI summaries tagged `AI Draft • Review Required` (`PENDING_REVIEW`, `parentVisible = false`), flagging `aiInsufficientData = true` when `< 2` stored records exist.
  - `POST /api/v1/academics/remarks/{remarkId}/review` (`ACADEMICS_APPROVE_AI` enforced for AI drafts) — human approval/rejection workflow; `POST /api/v1/academics/remarks/{remarkId}/send-parent` blocks unapproved AI drafts (`409 CONFLICT`) and dispatches approved updates respecting active student + guardian opt-in rules.
- **Announcements & Multi-Category Scheduled Reminders (`/api/v1/announcements*`):**
  - `GET /api/v1/announcements`, `POST /api/v1/announcements` — dispatch `CENTRE_WIDE` (`CENTRE_MANAGE` / `BATCH_VIEW_ALL` / `REPORTS_VIEW_ALL` required; `403` for tutors), `BATCH`, or `CUSTOM_STUDENTS` announcements with duplicate `idempotencyKey` protection (`409` on altered payload) and per-student recipient audit (`SENT`, `SKIPPED_INACTIVE`, `SKIPPED_OPT_OUT`).
  - `GET /api/v1/announcements/reminders`, `POST /api/v1/announcements/reminders/evaluate` — evaluate and idempotently trigger reminders across upcoming tests, pending attendance, upcoming classes, and unresolved fee invoices.

## 15. Sprint 10 Security Hardening, Operational Monitoring & Privacy Contract
- **Defensive Security Headers & Fail-Closed Production Checks:**
  - All HTTP responses enforce `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin`, and `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'`.
  - When `prod` profile is active (`application-prod.yml`), Swagger/OpenAPI endpoints (`/swagger-ui/**`, `/v3/api-docs/**`) are disabled and refused, wildcard `*` CORS is blocked on startup, and `CLOUD_API` WhatsApp mode rejects placeholder credentials.
  - Suspended centres (`tenants.status = SUSPENDED`) immediately fail closed with `403 FORBIDDEN` across all active sessions.
- **Privacy Portability & Student PII Anonymization:**
  - `POST /api/v1/students/{studentId}/anonymize` (`STUDENT_ARCHIVE` + `CENTRE_MANAGE`) — redacts student name/school/DOB/notes (`ARCHIVED`) and deletes guardian notification links while preserving immutable financial invoices, attendance history, and `STUDENT_PII_ANONYMIZED` audit logs.
  - `GET /api/v1/system/privacy-export` (`CENTRE_MANAGE` + `SETTINGS_MANAGE`) — exports tenant-scoped compliance metadata and student summaries excluding credentials and secret hashes.
- **Operational Telemetry:**
  - `GET /api/v1/system/monitoring` (`CENTRE_MANAGE` or `SETTINGS_MANAGE`) — returns `alertState` (`HEALTHY` vs `ATTENTION_REQUIRED`), `pendingOutboxCount`, `failedOutboxCount`, `queuedNotificationsCount`, `failedNotificationsCount`, and `ledgerReconciled`.


