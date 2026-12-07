# ADR-002: Multi-Tenancy Strategy & Server-Side Tenant Resolution

- **Status:** Accepted (Sprint 0)
- **Context:** Every tuition centre must operate in an isolated workspace. A tenant must never read, modify, infer, or export another tenant's students, guardians, attendance, fees, messages, or reports.
- **Decision:**
  1. **Shared Database with Discriminator (`tenant_id`):** Every tenant-owned table includes a non-null `tenant_id` UUID column referencing `tenants(id)`, indexed as the leading key on operational queries (`(tenant_id, ...)`).
  2. **Authenticated Tenant Resolution Only:** Active `tenant_id` is resolved strictly on the server from the authenticated user's verified `tenant_memberships` / token claim and stored in a request-scoped `TenantContext` cleared in a `finally` block. Any browser header/query/body `tenantId` is ignored or rejected if mismatched.
  3. **Tenant-Aware Uniqueness & Foreign Keys:** Unique business keys are scoped per tenant (`UNIQUE (tenant_id, admission_number)`). Every cross-entity link (e.g., enrolling a student into a batch, allocating payment to an invoice) validates same-tenant ownership in service logic and/or composite foreign keys.
  4. **PostgreSQL Row-Level Security (RLS) Readiness:** Service/repository scoping is mandatory on every query; PostgreSQL RLS policies may be layered in Sprint 1/10 as defence in depth.
  5. **Continuous Cross-Tenant Testing:** Automated integration tests assert that Tenant A cannot read, mutate, infer existence (via 403/404 leaks), or export Tenant B records.
- **Consequences:** Simple schema management via Flyway and cost-effective multi-centre hosting, with strict automated guardrails against cross-tenant leakage.
