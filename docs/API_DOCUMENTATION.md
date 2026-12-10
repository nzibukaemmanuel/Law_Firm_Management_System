# API Documentation
Base path `/api/v1`. Interactive docs: Swagger UI `/api/v1/swagger-ui.html`, OpenAPI JSON `/api/v1/docs`.

## Conventions
Envelope: `{ "success": true, "data": {...}, "timestamp": "..." }` or `{ "success": false, "error": { "code", "message", "fields": [...], "correlationId" } }`.
Pagination (`PageResponse`): `items, page, size, totalElements, totalPages`. Financial writes require an `Idempotency-Key` header.

## Endpoints (Phase 1)
| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | /api/v1/system/info | public | Product/API info |
| GET | /actuator/health | public | Liveness/readiness |