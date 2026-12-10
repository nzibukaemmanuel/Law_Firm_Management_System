# Testing Strategy
Backend: JUnit 5, Testcontainers (real PostgreSQL), MockMvc API tests, authorization and financial rule tests. Frontend: Angular unit/component tests (`ng test`). E2E for the key workflows in Phase 8.
Critical security acceptance tests are tracked in `IMPLEMENTATION_PROGRESS.md` and must pass before release.
Run: `cd backend && ./mvnw test` (Docker required); `cd frontend && npx ng test --watch=false`.