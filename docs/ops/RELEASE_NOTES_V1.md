# TutorFlow v1.0.0 Release Notes & UAT Sign-Off

## 1. Release Summary
TutorFlow v1.0.0 completes all 10 planned delivery sprints (`V1` through `V11` Flyway schema migrations), delivering an isolated multi-tenant SaaS operations platform for tuition centres with strict Admin Mode vs. Tutor Mode workspaces.

### Core Capabilities Included
- **Foundation & Identity (Sprints 0–1, 4):** Centre self-registration, email activation, JWT access + revocable refresh sessions, strict server-resolved tenant isolation, rate-limited auth endpoints, 9-group granular RBAC with per-user permission overrides, and multi-tutor lifecycle reassignment.
- **Students, Batches & Timetable (Sprints 2–3):** Student & guardian directory, multi-guardian consent tracking, batch enrollment capacity & overlap protection, effective-dated mid-month transfers, holiday calendars, and deterministic class session generation.
- **Attendance & WhatsApp Automation (Sprints 5–6):** Draft/finalize concurrency-safe attendance sheets, configurable late/leave policies, audited post-finalization corrections, durable transactional outbox -> WhatsApp Cloud API delivery with exponential backoff retries, HMAC-SHA256 webhook verification, and approved templates.
- **Fees, Accounting & Reporting (Sprints 7–8):** Decimal monthly billing with pro-rata & holiday-shifted due dates, discounts/exemptions, immutable ledger payments & adjustments (`WAIVER`, `REFUND`, `REVERSAL`, `LATE_FEE`), automated reminders, daily/monthly/finance/centre/student reports, branded `#0F2744` PDF/Excel/CSV exports with OWASP formula sanitization, and async snapshot export jobs.
- **Academics, Announcements & Bounded AI (Sprint 9):** Assessments, post-publish mark revision audits, student/cohort progress analytics, consent-aware announcements with inactive/opt-out filtering, multi-category scheduled reminders, and strictly data-grounded AI drafts gated behind human approval (`ACADEMICS_APPROVE_AI`).
- **Security Hardening, Privacy & Production Ops (Sprint 10):** Production Spring profile (`application-prod.yml`), defensive HTTP security headers, tenant suspension enforcement, GDPR/DPDP student PII anonymization (`POST /api/v1/students/{studentId}/anonymize`) & tenant privacy portability export (`GET /api/v1/system/privacy-export`), operational telemetry (`GET /api/v1/system/monitoring`), multi-stage Docker images, Nginx reverse proxy, and automated PostgreSQL backup/restore verification scripts.

## 2. User Acceptance Testing (UAT) & Gate Status
- Multi-tenant data isolation verified across all endpoints (`401`/`403`/`404` fail-closed guards).
- End-to-end Admin & Tutor UI workflows verified (`12/12` Vitest workflow tests + clean TypeScript & Vite production build).
- Full backend verification suite passed (`45/45` JUnit/Spring Boot tests against PostgreSQL 14.23, `0` critical/high defects).
- 50-student bulk scale benchmark (`attendance finalize`, `monthly invoice generation`, `PDF/XLSX export`, `ledgerReconciled=true`) completed within latency budgets.
- Automated PostgreSQL `pg_dump` SHA-256 verification and `pg_restore` drill verified against live Flyway `V1`–`V11` database.

## 3. Known Issues & Limitations Register
| ID | Description | Severity | Mitigation / Tracked Owner |
| :--- | :--- | :---: | :--- |
| KI-01 | Local workstation Docker daemon unavailable during final local test run; integration & restore drills executed directly against local PostgreSQL 14.23 while CI executes Docker/Testcontainers. | Low | CI runs full Testcontainers + Docker builds on every push. |
| KI-02 | Scheduled outbox/reminder automation runs in-process via Spring scheduling; multi-replica backend scaling requires distributed scheduler locks (e.g., ShedLock) when horizontally scaling >1 replica. | Medium (Future HA) | Single-instance backend default in `docker-compose.prod.yml`; schedule HA lock planned post-v1.0. |
| KI-03 | Frontend bundle (`index.js` ~550 kB raw / ~129 kB gzip) emits Vite >500 kB chunk-size informational warning. | Low | Future route-level `React.lazy` code splitting planned for v1.1. |
