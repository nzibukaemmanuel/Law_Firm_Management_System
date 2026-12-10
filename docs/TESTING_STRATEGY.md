# Testing Strategy
Backend: JUnit 5, Testcontainers (real PostgreSQL), MockMvc API tests, authorization and financial rule tests. Frontend: Angular unit/component tests (`ng test`). E2E for the key workflows in Phase 8.
Critical security acceptance tests are tracked in `IMPLEMENTATION_PROGRESS.md` and must pass before release.
Run: `cd backend && ./mvnw test` (Docker required); `cd frontend && npx ng test --watch=false`.
## Layout and conventions
- `rw.lexora.support.ApiTestBase` boots the full application against Testcontainers PostgreSQL/Redis and provides user/token helpers; module tests extend it (`clients`, `matters`, `conflicts`, `documents`). Authorization is tested through HTTP with real tokens, never by calling services directly.
- Every module must include tests for: the happy path, validation, permission denial (403), record-level denial (404), and audit/log side effects.
- Phase 3 security acceptance tests now passing: lawyer cannot read an unassigned matter; accountant cannot read privileged notes; writer without `LEGAL_NOTES_WRITE` cannot record privileged notes; unauthorized document download blocked; HIGHLY_CONFIDENTIAL needs a grant even for the Managing Partner; receptionist sees no matters or documents.
