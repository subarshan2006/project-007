# ADR-003: Unified RBAC Authorization & Admin/Tutor Mode Switching

- **Status:** Accepted (Sprint 0)
- **Context:** A tuition centre owner operates in Admin Mode with centre-wide visibility, tutors operate in Tutor Mode scoped to assigned batches/students, and solo teachers hold both capabilities under a single account.
- **Decision:**
  1. **Single Identity, Granular Permissions:** Users belong to a tenant via `tenant_memberships` and hold roles (`CENTRE_ADMIN`, `TUTOR`) mapped to fine-grained permissions across 9 functional groups:
     - `centre`, `student`, `batch`, `attendance`, `fees`, `academics`, `reports`, `users`, `settings`.
  2. **Backend Enforcement Is Authoritative:** Every API endpoint and domain service verifies both (a) required permission(s) and (b) resource-level scope (centre-wide for Admin permissions vs. assigned batches/students only for Tutor-scoped permissions).
  3. **Mode Switching Is a Presentation & Scoping Context:** Switching between Admin Mode and Tutor Mode in React changes the Blue UI shell (`Navy` Admin vs. `Sky` Tutor) and active workspace navigation; it never creates duplicate user records, elevates privilege, or weakens server checks.
  4. **Safety Guardrail:** Prevent deactivating or stripping Admin permissions from the last active `CENTRE_ADMIN` of a tenant.
- **Consequences:** Clean security model without duplicate accounts for solo teachers, and verifiable authorization tests across both roles.
