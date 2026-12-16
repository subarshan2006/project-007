# TutorFlow Production Deployment, Monitoring & Incident Runbooks

## 1. Architecture & Container Topology
- **Compose Definition:** [`docker-compose.prod.yml`](../../docker-compose.prod.yml)
  - `postgres`: PostgreSQL 16 (`pg_isready` health check, persistent volume `tutorflow_pg_prod`).
  - `backend`: Multi-stage Spring Boot 3.5 / Java 21 image ([`backend/Dockerfile`](../../backend/Dockerfile)), running as non-root user `tutorflow` with `SPRING_PROFILES_ACTIVE=prod` and `/api/v1/system/health` Docker `HEALTHCHECK`.
  - `frontend`: Nginx `1.27-alpine` serving Vite production bundle and reverse-proxying `/api/` via [`deploy/nginx/tutorflow.conf`](../../deploy/nginx/tutorflow.conf) with HSTS/TLS ready configuration and defensive headers (`X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy`).

## 2. Production Startup Guardrails (`application-prod.yml`)
When `SPRING_PROFILES_ACTIVE=prod`:
1. Swagger UI & OpenAPI JSON endpoints are disabled (`/swagger-ui/**`, `/v3/api-docs/**` blocked and not permitted anonymously).
2. `EnvironmentStartupValidator` aborts startup immediately if:
   - `TUTORFLOW_JWT_SECRET` is `< 32` characters or contains dev/placeholder markers (`dev-only`, `replace_with`).
   - `tutorflow.auth.expose-dev-tokens` is `true`.
   - `tutorflow.cors.allowed-origins` contains wildcard `*`.
   - `tutorflow.whatsapp.mode=CLOUD_API` lacks non-placeholder `app-secret` and `access-token`.
   - `tutorflow.mail.enabled=true` lacks live `TUTORFLOW_MAIL_HOST` or uses a `.local` `from-address`.
3. `server.forward-headers-strategy=framework` ensures client IP extraction for rate limiting and HTTPS scheme detection behind TLS reverse proxies.
4. **TLS Certificate Wiring:** Uncomment the `443` server block in [`deploy/nginx/tutorflow.conf`](../../deploy/nginx/tutorflow.conf) and the `./deploy/certs:/etc/nginx/certs:ro` volume mount in [`docker-compose.prod.yml`](../../docker-compose.prod.yml) when terminating TLS directly in Nginx.

## 3. Monitoring, Structured Logging & Alert Thresholds
- **Structured Logging:** Every log line emits UTC ISO timestamp, thread, `corr=<correlationId>` (`X-Request-Id`), and `tenant=<tenantId>` via `CorrelationIdFilter` and `TenantContextHolder`.
- **Health Endpoints:**
  - Public liveness probe: `GET /api/v1/system/health` (`{"status":"UP"}`) & `/actuator/health`.
  - Operational monitoring telemetry (`CENTRE_MANAGE` or `SETTINGS_MANAGE`): `GET /api/v1/system/monitoring` returns `alertState` (`HEALTHY` vs `ATTENTION_REQUIRED`), `pendingOutboxCount`, `failedOutboxCount`, `queuedNotificationsCount`, `failedNotificationsCount`, and `ledgerReconciled`.
  - Recent background scheduler runs (`CENTRE_MANAGE` or `SETTINGS_MANAGE`): `GET /api/v1/system/jobs` returns recent `FEE_REMINDERS_DAILY`, `ACADEMIC_REMINDERS_DAILY`, and `SCHEDULED_ANNOUNCEMENTS_DISPATCH` executions from `background_job_logs`.
- **Recommended Production Alert Rules:**
  - **P1 Critical:** `/api/v1/system/health` fails 3 consecutive probes OR `ledgerReconciled == false`.
  - **P2 High:** `failedOutboxCount > 0` or `failedNotificationsCount > 10` within 15 minutes.
  - **P2 High:** PostgreSQL nightly backup checksum or restore drill exit code non-zero.

## 4. Automated PostgreSQL Backups & Verified Restore Drill
- **Backup Script:** [`scripts/ops/backup_postgres.sh`](../../scripts/ops/backup_postgres.sh)
  - Produces compressed `pg_dump --format=custom` artifacts + `.sha256` integrity manifests and prunes archives older than `RETENTION_DAYS` (default `14`).
- **Restore Drill Script:** [`scripts/ops/restore_verify_drill.sh`](../../scripts/ops/restore_verify_drill.sh)
  - Verifies `.sha256` checksum, creates an ephemeral drill DB, executes `pg_restore --no-owner --no-privileges --exit-on-error`, checks Flyway schema version + row parity (`tenants`, `students`), and drops the scratch database cleanly.
- **Suggested Nightly Host Cron Schedule (UTC):**
  ```cron
  0 2 * * * PGHOST=127.0.0.1 PGPORT=5432 PGUSER=tutorflow PGDATABASE=tutorflow BACKUP_DIR=/var/backups/tutorflow /opt/tutorflow/scripts/ops/backup_postgres.sh >> /var/log/tutorflow-backup.log 2>&1
  ```

## 5. Incident Recovery Runbooks
- **DB Outage / Connection Exhaustion:**
  1. Transactions fail closed cleanly with zero partial commits; inspect `docker logs tutorflow-postgres-prod` and connection saturation.
  2. Restore DB availability (`pg_isready`), verify Hikari pool reconnects automatically, and verify `/api/v1/system/monitoring` returns `ledgerReconciled: true`.
- **WhatsApp Cloud API Outage:**
  1. Core attendance finalization and billing transactions commit independently using the transactional `outbox_events` pattern.
  2. Provider failures transition `notifications` into exponential backoff retries or `FAILED` diagnostics. Once upstream recovers, admins trigger `POST /api/v1/notifications/dispatch-now` or per-message `/retry`.
- **App Restart During Batch / Notification Worker:**
  1. Monthly invoice generation uses `uq_fee_invoices_monthly_student` for idempotency — re-running `generate-monthly` skips already billed students without duplicates.
  2. Outbox events and scheduled reminders rely on DB transaction boundaries and unique idempotency keys (`uq_sched_reminders_tenant_idemp`).
- **Deployment Rollback Procedure:**
  1. Tag prior release before deploying (`IMAGE_TAG=<prev>`).
  2. If application regression occurs with additive migrations: `IMAGE_TAG=<prev> docker compose -f docker-compose.prod.yml up -d --no-deps backend frontend`.
  3. If schema rollback is required: stop app containers, restore pre-upgrade PostgreSQL dump using `pg_restore --clean --if-exists`, then start `IMAGE_TAG=<prev>`.
