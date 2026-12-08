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
- **Student Endpoints:** `POST /api/v1/students` (supports `Idempotency-Key`), `GET /api/v1/students` (query/status/grade/subject filters + `PageResponse`), `GET /api/v1/students/{studentId}`, `GET /api/v1/students/{studentId}/profile`, `PATCH /api/v1/students/{studentId}`, `POST /api/v1/students/{studentId}/deactivate`, `POST /api/v1/students/{studentId}/archive`, `POST /api/v1/students/{studentId}/rejoin`.
- **Guardian & Relationship Endpoints:** `POST /api/v1/guardians`, `GET /api/v1/guardians`, `GET /api/v1/guardians/{guardianId}`, `PATCH /api/v1/guardians/{guardianId}`, `POST /api/v1/students/{studentId}/guardians`, `PATCH /api/v1/students/{studentId}/guardians/{guardianId}`, `DELETE /api/v1/students/{studentId}/guardians/{guardianId}`.
- **Authorization:** Read routes require `STUDENT_VIEW_ALL`; registration/edits/linking require `STUDENT_REGISTER`; deactivate/archive/rejoin transitions require `STUDENT_ARCHIVE`.

## 8. Sprint 3 Batch & Timetable Contract
- **Tutor & Batch Endpoints:** `POST /api/v1/tutors`, `GET /api/v1/tutors`, `POST /api/v1/batches`, `GET /api/v1/batches`, `GET /api/v1/batches/{batchId}`, `PATCH /api/v1/batches/{batchId}`, `POST /api/v1/batches/{batchId}/activate`, `POST /api/v1/batches/{batchId}/deactivate`.
- **Enrollment & Transfer Endpoints:** `GET /api/v1/batches/{batchId}/enrollments`, `POST /api/v1/batches/{batchId}/enrollments`, `POST /api/v1/batches/{batchId}/enrollments/{studentId}/withdraw`, `POST /api/v1/batches/{batchId}/enrollments/{studentId}/transfer`.
- **Timetable, Session & Holiday Endpoints:** `POST/GET /api/v1/batches/{batchId}/schedules`, `PATCH /api/v1/schedules/{scheduleId}`, `POST /api/v1/batches/{batchId}/sessions/generate`, `POST /api/v1/batches/{batchId}/sessions/one-off`, `GET /api/v1/class-sessions`, `GET /api/v1/class-sessions/{sessionId}`, `GET /api/v1/class-sessions/{sessionId}/eligible-students`, `POST /api/v1/class-sessions/{sessionId}/cancel`, `POST /api/v1/class-sessions/{sessionId}/reschedule`, `POST/GET /api/v1/holidays`, `DELETE /api/v1/holidays/{holidayId}`.
- **Authorization:** Read routes require `BATCH_VIEW_ALL` or `BATCH_VIEW_ASSIGNED`; mutations require `BATCH_MANAGE`.
