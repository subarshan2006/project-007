# Git Strategy, Environments & CI Workflow

## 1. Branching Strategy
- `main`: Protected release-ready baseline. Only updated via verified sprint merges / PRs passing CI + Sprint Audit Report.
- `develop`: Integration branch for ongoing sprint work.
- `feat/sprint-<n>-<short-slug>`: Feature/task branches off `develop` (e.g., `feat/sprint-0-foundation`, `feat/sprint-1-tenant-auth`).
- `fix/<short-slug>`: Defect fixes off `develop` or hotfix off `main`.

## 2. Commit Conventions
Use Conventional Commits:
- `feat(sprint-0): ...`
- `fix(auth): ...`
- `docs(srs): ...`
- `chore(ci): ...`
- `test(tenant-isolation): ...`

## 3. Environment Separation (`dev` vs `test` vs `prod`)
- **Never share databases or profiles between `dev` and `test`.**
  - `dev`: `SPRING_PROFILES_ACTIVE=dev` -> `tutorflow_dev` (port `5432`)
  - `test`: `SPRING_PROFILES_ACTIVE=test` -> isolated Testcontainers PostgreSQL or `tutorflow_test` (port `5433`)
- Startup validation rejects simultaneous `dev` + `test` active profiles or missing required environment variables.
- Never commit `.env` files, API tokens, WhatsApp credentials, or database passwords; keep `.env.example` placeholder-only.

## 4. CI Pipeline (`.github/workflows/ci.yml`)
Every push/PR triggers:
1. Secret hygiene scan (fail if `.env` or secret key patterns are tracked in Git).
2. Backend build, Flyway migration check, unit + integration tests (`mvn verify`).
3. Frontend typecheck (`npm run typecheck`), unit tests (`npm test`), and production bundle (`npm run build`).
