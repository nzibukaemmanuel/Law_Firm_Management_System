# API Documentation
Base path `/api/v1`. Interactive docs: Swagger UI `/api/v1/swagger-ui.html`, OpenAPI JSON `/api/v1/docs`.

## Conventions
- Envelope: `{ "success": true, "data": {...}, "timestamp": "..." }` or `{ "success": false, "error": { "code", "message", "fields": [...], "correlationId" } }`.
- Auth: `Authorization: Bearer <access token>`; the refresh token travels only in the `lexora_rt` HttpOnly cookie.
- Pagination (`PageResponse`): `items, page, size, totalElements, totalPages` (`page` is 0-based, `size` capped at 100).
- Every response carries `X-Correlation-Id`. Financial writes (Phase 5) require an `Idempotency-Key` header.
- Error codes you will meet: `VALIDATION_FAILED` (400), `INVALID_CREDENTIALS`/`INVALID_SESSION`/`MFA_REQUIRED`/`INVALID_MFA_CODE` (401), `FORBIDDEN` (403), `NOT_FOUND` (404), `CONFLICT` (409), `ACCOUNT_LOCKED` (423), `RATE_LIMITED` (429), plus `WEAK_PASSWORD`, `INVALID_TOKEN`, `PROTECTED_ROLE`, `SELF_LOCKOUT`, `UNKNOWN_ROLE`, `UNKNOWN_PERMISSION` (400).

## Public
| Method | Path | Purpose |
|---|---|---|
| GET | /system/info | Product/API info |
| GET | /actuator/health | Liveness/readiness |
| POST | /auth/login | `{email,password,mfaCode?}` -> `{accessToken,expiresIn,user}` + refresh cookie |
| POST | /auth/refresh | Rotate refresh cookie -> new access token |
| POST | /auth/logout | Revoke the session, clear cookie (204) |
| POST | /auth/forgot-password | `{email}` -> always 202 |
| POST | /auth/reset-password | `{token,newPassword}` (also activates invited accounts) (204) |

## Authenticated (any signed-in user)
| Method | Path | Purpose |
|---|---|---|
| GET | /auth/me | Profile, roles, effective permissions |
| POST | /auth/logout-all | Revoke all sessions (204) |
| POST | /auth/change-password | `{currentPassword,newPassword}`; revokes all sessions (204) |
| POST | /auth/mfa/setup | Generate TOTP secret -> `{secret,otpauthUri}` |
| POST | /auth/mfa/enable | `{code}` confirms enrolment (204) |

## Administration
| Method | Path | Permission | Purpose |
|---|---|---|---|
| GET | /users?q=&status=&page=&size= | USER_READ | Search/list users |
| GET | /users/{id} | USER_READ | User detail |
| POST | /users | USER_MANAGE | Create user (status PENDING) and email an invite |
| PUT | /users/{id} | USER_MANAGE | Update name/phone |
| PUT | /users/{id}/roles | USER_MANAGE | Replace role set |
| POST | /users/{id}/status | USER_MANAGE | `{status: ACTIVE|DISABLED}` |
| POST | /users/{id}/mfa/reset | USER_MANAGE | Clear MFA (204) |
| POST | /users/{id}/invite | USER_MANAGE | Re-send invite (202) |
| GET | /roles | USER_READ or ROLE_MANAGE | Roles with permission codes |
| GET | /permissions | USER_READ or ROLE_MANAGE | Permission catalogue |
| POST | /roles | ROLE_MANAGE | Create custom role |
| PUT | /roles/{id}/permissions | ROLE_MANAGE | Replace role permissions (audited diff) |
