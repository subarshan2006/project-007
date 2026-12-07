# ADR-001: Modular Monolith & Package Boundaries

- **Status:** Accepted (Sprint 0)
- **Context:** TutorFlow covers 14 interrelated business domains (Tenant, Auth, Tutor, Student, Batch, Timetable, Attendance, Fees, Payments, Academics, Notifications, Reports, Announcements, Audit) built iteratively across 11 sprints by a focused team. Deploying microservices early adds distributed-transaction, network, and DevOps overhead without immediate scale justification.
- **Decision:** Build the backend as a **Modular Monolith** in a single Spring Boot (Java 21) application organized by strict top-level domain packages under `com.tutorflow`:
  - `common` (cross-cutting security context, tenant context, `ProblemDetail` exception handling, pagination, validation, base entities)
  - `tenant` (centre lifecycle & settings)
  - `identity` (users, roles, permissions, memberships, authentication, authorization)
  - `audit` (audit logs, idempotency records, outbox events, background job logs)
  - Future sprint modules (`student`, `batch`, `timetable`, `attendance`, `notification`, `fee`, `payment`, `academic`, `report`, `announcement`) added cleanly per sprint.
- **Boundary Rules:**
  1. Cross-module communication uses public service interfaces or domain/outbox events — never reach directly into another module's JPA repositories for writes.
  2. Each module owns its Flyway schema entities and DTOs; API controllers never expose raw JPA entities.
  3. Enforce package dependency checks via automated unit tests from Sprint 0 onward.
- **Consequences:** Low operational complexity (one backend JAR/Docker container + PostgreSQL) while keeping clean boundaries for future extraction if required.
