# Implementation Progress

## Phase 1 - Project foundation (2026-12-10)
**Completed**
- Backend: Spring Boot 4.2 / Java 21 skeleton, Flyway V1, API envelope, correlation ids, global error handler, deny-by-default security, OpenAPI.
- Frontend: Angular 22 standalone app, Tailwind v4 brand tokens, ApiService, lazy home route showing live API status.
- Docker Compose: PostgreSQL 17 + Redis 7.
- Documentation set.

**Tests executed**
- Backend `./mvnw test`: 3/3 pass (public info + correlation id; anonymous -> 401; seeded roles + append-only audit log) on a Testcontainers PostgreSQL.
- Frontend `ng test`: 1/1 pass (envelope unwrapping).
- Manual: backend health UP, Flyway V1 applied, `/api/v1/docs` 200, Angular dev proxy reaches API.

**Not yet done / outstanding**
- Object storage (S3-compatible) - choose provider before Phase 3.
- GitHub Actions CI, Ionic mobile project, requirements IDs in REQUIREMENTS.md.

**Known issues / environment notes**
- Dev machine already runs Apache on :8080 and PostgreSQL on :5432, so Lexora uses 8081 / 5433 / 6380.

**Decisions required**
1. Approved requirements document (to trace REQ IDs).
2. S3-compatible storage provider and hosting region.
3. Mobile Money providers, banks, currency and tax rules (before Phase 5).
4. Whether leave management is in scope.

**Next: Phase 2** - authentication, JWT + refresh rotation, MFA, RBAC and permission seed, user/role admin, audited changes, login screen and route guards.