# System Architecture
Modular monolith: one deployable, independent business modules with clear boundaries.

## Backend package layout (`rw.lexora`)
```
common/api   ApiResponse, ApiException, PageResponse (stable envelope + pagination)
common/web   CorrelationIdFilter, GlobalExceptionHandler
config       SecurityConfig (deny-by-default, stateless), CORS, Argon2id encoder
<module>/    one package per domain (identity, clients, matters, documents, calendar,
             tasks, billing, staff, portal, communications, reports, admin)
             each: api (controllers+DTOs) -> application (services) -> domain -> persistence
```
Rules: controllers hold no business logic; entities never leave the persistence layer (DTOs only); every protected endpoint authorizes on the server.

## Cross-cutting conventions (implemented in Phase 1)
- Versioned REST under `/api/v1`.
- Envelope `{success, data | error{code,message,fields,correlationId}, timestamp}`.
- `X-Correlation-Id` on every response and in the log MDC.
- Bean Validation errors -> 400 `VALIDATION_FAILED` with field list; unexpected errors never leak internals.
- UTC everywhere (`timestamptz`, `hibernate.jdbc.time_zone=UTC`). Hibernate `ddl-auto=validate`; Flyway owns the schema.
- Anonymous access is limited to health, system info and API docs.

## Frontend
Standalone components, lazy routes, one `ApiService` that unwraps the envelope, Tailwind v4 theme tokens + `lx-*` component primitives in `src/styles.css`.

## Deliberate Phase 1 decisions
- Object storage deferred to Phase 3; public MinIO images are no longer distributed, so an S3-compatible store (e.g. cloud S3-compatible service, SeaweedFS, Garage) must be chosen.
- Redis health indicator disabled until caching is actually used.