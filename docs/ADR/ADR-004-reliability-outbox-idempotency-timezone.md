# ADR-004: Reliability, Outbox Pattern, Idempotency & Timezone Handling

- **Status:** Accepted (Sprint 0)
- **Context:** Attendance finalization, WhatsApp Cloud API delivery, monthly invoicing, and offline payment recording must remain reliable under network drops, retries, worker restarts, and regional timezones.
- **Decision:**
  1. **Transactional Outbox (`outbox_events`):** Business state changes (e.g., finalizing attendance in Sprint 5) write an `outbox_events` row within the **same ACID database transaction**. Asynchronous workers process pending outbox rows so attendance saves never depend on WhatsApp availability.
  2. **Idempotency Keys (`idempotency_records`):** Mutating endpoints prone to double-submit/retry (attendance finalization, payment recording, invoice batch runs, webhook ingestion) support `Idempotency-Key` scoped by `(tenant_id, operation, idempotency_key)`.
  3. **Immutable Financial Ledger:** All monetary columns use fixed-scale `NUMERIC(12, 2)` / Java `BigDecimal`. Payments are append-only; corrections use explicit reversal/adjustment rows.
  4. **UTC Storage + Explicit Centre Timezone:** Persist all database timestamps as `TIMESTAMPTZ` in UTC (`hibernate.jdbc.time_zone = UTC`). Store each tuition centre's IANA timezone (e.g., `Asia/Kolkata`) on `tenants` / `tenant_settings` and convert explicitly when generating schedules, due dates, and daily/monthly reports.
- **Consequences:** Zero lost notifications on worker crashes, reproducible financial totals, and accurate midnight/boundary handling per centre.
