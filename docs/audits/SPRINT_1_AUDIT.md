# Sprint 1 Audit Report — Authentication & Tuition Centre Management

- **Scope:**
  - Multi-tenant tuition centre registration (centre name, owner name, email, phone, address, password, IANA timezone, currency code) generating unique `tenant_id`, unique `tenantCode`, and first `CENTRE_ADMIN` owner membership.
  - Secure BCrypt-12 password hashing, account activation, login, logout, logout-all, short-lived JWT access tokens (`30m`) + rotating refresh tokens (`7d`) backed by server-side `auth_sessions`, and anti-enumeration password reset.
  - Strict server-side tenant resolution (`TenantContextHolder` + `JwtAuthenticationFilter`), tenant-scoped workspace APIs (`/api/v1/centre/**`, `/api/v1/auth/sessions/**`), login/security audit events (`audit_logs`), account/centre status enforcement, last-active-admin safeguard, and sliding-window rate limiting.
  - End-to-end Blue Design System frontend onboarding & workspace portal (`AuthPortal`, `CentreOverviewView`, `CentreSettingsView`, updated `AppShell` and `AuthContext`).

- **Implementation:**
  - **Flyway Migration (`V3__sprint1_tenant_auth_security.sql`):** Extended `tenants` (`owner_name`, `contact_email`, `phone`, `address`, `normalized_name`, `normalized_phone`), added `uq_tenants_code_lower`, partial unique index `uq_tenants_name_phone`, `uq_users_email_lower`, and created `auth_sessions` and `auth_tokens`.
  - **Backend (`backend/`):**
    - `common`: `AuthProperties`, `TimeConfig`, `EnvironmentStartupValidator` (`expose-dev-tokens` rejected in `prod`), `ApiException` & `GlobalExceptionHandler` (`Retry-After` on `429`).
    - `audit`: `AuditRecorder.recordInNewTransaction(...)`, `enqueueOutbox(...)`, and `findTenantAuditLogs(...)`.
    - `tenant`: `Tenant` normalization helpers, `TenantRepository`, `TenantService`, `TenantProfileDto`, `CentreController` (`GET/PATCH /api/v1/centre`, `GET /api/v1/centre/audit-logs`).
    - `identity`: `AuthSession`, `AuthToken`, `AuthTokenType`, `JwtService`, `JwtAuthenticationFilter`, `UserAuthorityResolver`, `RateLimiterService`, `TokenHashUtil`, `AuthTokenDeliveryService`, `AuthService`, `CentreMemberService`, `AuthController`, `CentreMemberController`, `DevAuthInboxController` (`@Profile("dev")` only), `SecurityConfig`.
  - **Frontend (`frontend/`):** `apiClient.ts` (Bearer injection + single-flight 401 refresh retry + `fieldErrors`), `authApi.ts`, `AuthContext.tsx`, `AuthPortal.tsx`, `CentreOverviewView.tsx`, `CentreSettingsView.tsx`, `AppShell.tsx`, `App.tsx`, `App.test.tsx`.
  - **Documentation:** Updated `docs/ERD.md`, `docs/API_CONVENTIONS.md`, and `SPRINT_PLAN.md`.

- **Tests:**
  - **Backend (`mvn -B clean verify` against isolated PostgreSQL 14.23 on `localhost:5433`):**
    - `Sprint1AuthAndTenantIsolationIntegrationTest`: **3 passed, 0 failed, 0 skipped**
    - `FoundationIntegrationTest` (Sprint 0 regression + OpenAPI path checks): **3 passed, 0 failed, 0 skipped**
    - `ModularBoundariesTest` (`common`, `tenant`, `audit` boundary checks): **3 passed, 0 failed, 0 skipped**
    - `EnvironmentStartupValidatorTest`: **6 passed, 0 failed, 0 skipped**
    - `CommonWebContractsTest`: **3 passed, 0 failed, 0 skipped**
    - `JwtServiceTest`: **1 passed, 0 failed, 0 skipped**
    - `RateLimiterServiceTest`: **1 passed, 0 failed, 0 skipped**
    - **Backend Total:** **20 passed, 0 failed, 0 skipped**; Spring Boot fat JAR packaged cleanly.
  - **Frontend (`CI=true npm test && npm run typecheck && npm run build`):**
    - `vitest run` (`src/App.test.tsx`): **3 passed, 0 failed** (health check + offline fallback, register -> activate -> login -> Admin/Tutor mode toggle -> Centre Settings/audit log -> sign out, `401 ProblemDetail` error banner).
    - `tsc --noEmit` & `tsc -b && vite build`: **0 errors**, production bundle built cleanly.

- **Edge Cases Verified:**
  - Duplicate owner email (`LOWER(email)`) and accidental duplicate centre registration (`(normalized_name, normalized_phone)`) rejected with `409 CONFLICT`.
  - Unactivated login blocked (`403 FORBIDDEN`); invalid, expired, and reused activation/reset tokens rejected (`400 VALIDATION_ERROR`).
  - Concurrent sessions supported independently; individual session revocation, `logout`, `logout-all`, and refresh-token rotation + replay detection verified.
  - Expired JWT access tokens rejected (`401 UNAUTHORIZED`); disabled users and suspended tenants block both active JWTs and new logins immediately (`403 FORBIDDEN`).
  - Password reset request and activation resend return identical `202 Accepted` responses for existing and unknown emails (zero account enumeration); wrong password on disabled user returns generic `401 UNAUTHORIZED`.
  - Last active owner/admin self-disable/suspension blocked (`409 CONFLICT`).
  - Failed login `LOGIN_FAILED` audit logs persisted in independent `REQUIRES_NEW` transaction even on `401`; brute-force login attempts trigger `429 RATE_LIMIT_EXCEEDED` with `Retry-After`.
  - Spoofed `X-Tenant-Id` header or `tenantId` query parameter mismatched with authenticated workspace rejected (`403 FORBIDDEN`); cross-tenant session/member targeting returns `404 RESOURCE_NOT_FOUND` with zero data/existence leakage.

- **Security:**
  - BCrypt strength 12 password hashing; SHA-256 hashed refresh, activation, and password reset tokens (no raw tokens stored in DB or `outbox_events`).
  - `expose-dev-tokens` defaults `false` and is rejected on `prod` startup by `EnvironmentStartupValidator`.
  - Secret hygiene scan passed (`SECRET_HYGIENE_OK`: no `.env` files tracked in Git).

- **Known Issues:**
  - Docker daemon was not active locally during verification, so PostgreSQL integration tests ran against an ephemeral isolated PostgreSQL 14.23 cluster on `localhost:5433` via `TUTORFLOW_TEST_DB_URL`; CI uses Docker/Testcontainers on Java 21.
  - Pre-implementation Section 4 policy decisions for future business modules (Billing, Attendance, Guardian Messaging, Tutor Permissions, Data Lifecycle, Payment Verification) remain open for owner sign-off prior to Sprints 2/4/5/6/7.

- **Regression:**
  - All Sprint 0 foundation checks (`FoundationIntegrationTest`, `ModularBoundariesTest`, `EnvironmentStartupValidatorTest`, `CommonWebContractsTest`, Admin/Tutor mode switching in `App.test.tsx`) re-executed and passed (`0` regressions).

- **Decision:** **COMPLETE** — All Sprint 1 requirements, edge cases, security checks, and Definition of Done criteria verified.

- **Checkpoint:**
  - **Implementation Commit Hash:** `e796380`
  - **Commit Message:** `feat(sprint-1): implement tuition centre registration, JWT sessions, security guardrails, and workspace UI`
  - **Branch:** `feat/sprint-1-tenant-auth` -> `develop` -> `main`
  - **Documentation Location:** `docs/audits/SPRINT_1_AUDIT.md`
