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

## Clients (Phase 3)
| Method | Path | Permission | Purpose |
|---|---|---|---|
| GET | /clients?q=&type=&status=&page=&size= | CLIENT_READ | Search (archived hidden unless `status=ARCHIVED`) |
| GET | /clients/{id} | CLIENT_READ | Detail; lists only the matters the caller may see |
| POST | /clients?confirmDuplicate=false | CLIENT_WRITE | Create. A suspected duplicate returns **409 `DUPLICATE_SUSPECTED`** with `error.details` candidates; resend with `confirmDuplicate=true` to proceed |
| PUT | /clients/{id} | CLIENT_WRITE | Update (client type is immutable) |
| POST | /clients/duplicate-check | CLIENT_WRITE | Check name / ID / registration / email / phone before saving |
| POST | /clients/{id}/archive, /restore | CLIENT_ARCHIVE | Archive is refused (409) while the client has open matters |
| GET | /clients/{id}/history | CLIENT_READ | Audit history |

## Matters (Phase 3)
Record-level rule: read = `MATTER_READ_ALL`, or `MATTER_READ` and assigned; write = `MATTER_WRITE` and assigned; assign = `MATTER_ASSIGN` or lead lawyer. Matters the caller may not see return **404**.
| Method | Path | Permission | Purpose |
|---|---|---|---|
| GET | /matters?q=&status=&category=&priority=&client=&lead= | MATTER_READ / READ_ALL | Search, filtered by assignment |
| GET | /matters/{id} | same + assignment | Detail with parties, lawyers, conflict check, access flags |
| POST | /matters | MATTER_WRITE | Create; creator becomes lead unless `leadUserId` is given (needs MATTER_ASSIGN for others). Optional `conflictCheckId` must be cleared (409 `CONFLICT_NOT_CLEARED`) |
| PUT | /matters/{id} | MATTER_WRITE + assigned | Update details |
| POST | /matters/{id}/status | MATTER_WRITE + assigned | `{status, reason}`; invalid transitions 400 `INVALID_TRANSITION`; reason required to close, archive or reopen |
| PUT | /matters/{id}/lawyers | lead or MATTER_ASSIGN | `{leadUserId, supportingUserIds}` |
| POST/PUT/DELETE | /matters/{id}/parties[/{partyId}] | MATTER_WRITE + assigned | Parties |
| GET | /matters/{id}/timeline | read access | Status history and events; privileged entries need `LEGAL_NOTES_READ` |
| POST | /matters/{id}/events | MATTER_WRITE + assigned | Privileged entries (default) need `LEGAL_NOTES_WRITE` |
| GET | /matters/{id}/activity | read access | Audit activity |
| GET | /matters/assignable-lawyers | MATTER_WRITE or ASSIGN | Active users who can be assigned |
| GET/POST | /matter-categories, /departments | read / SETTINGS_MANAGE, STAFF_WRITE | Reference data |

## Conflict checks (Phase 3)
| Method | Path | Permission | Purpose |
|---|---|---|---|
| POST | /conflicts/checks | CONFLICT_CHECK | Run a search; returns flagged matches only |
| GET | /conflicts/checks, /conflicts/checks/{id} | CONFLICT_CHECK (own) / CONFLICT_REVIEW (all) | List / detail |
| POST | /conflicts/checks/{id}/review | CONFLICT_REVIEW | `{decision: NO_CONFLICT|CONFLICT_EXISTS|NEEDS_ESCALATION, notes}`; notes required unless NO_CONFLICT; one review only |

## Documents (Phase 3)
| Method | Path | Permission | Purpose |
|---|---|---|---|
| GET | /documents?matterId=&clientId=&q=&includeArchived= | DOCUMENT_READ | Filtered by matter access and confidentiality |
| GET | /documents/{id} | DOCUMENT_READ + access | Detail with version history |
| POST | /documents (multipart: file, title, matterId or clientId, categoryId, confidentiality, description) | DOCUMENT_WRITE + matter write | Upload (max 25 MB; allow-listed types; content signature checked) |
| POST | /documents/{id}/versions (multipart: file, comment) | DOCUMENT_WRITE | New version |
| PUT | /documents/{id} | DOCUMENT_WRITE | Metadata, confidentiality (uploader/lead only), retention policy |
| GET | /documents/{id}/download?version= | DOCUMENT_READ + access | Attachment; access logged |
| GET | /documents/{id}/preview?version= | DOCUMENT_READ + access | Inline for PDF/PNG/JPEG only (415 otherwise) |
| POST | /documents/{id}/share | DOCUMENT_SHARE | `{shared}`; HIGHLY_CONFIDENTIAL cannot be shared |
| POST | /documents/{id}/archive | DOCUMENT_WRITE | Archive |
| PUT | /documents/{id}/permissions | uploader or lead | Explicit grants `{userIds}` |
| GET | /documents/{id}/access-log | uploader, lead or AUDIT_READ | Who viewed/downloaded what |
| GET | /document-categories, /retention-policies; POST /retention-policies | read; SETTINGS_MANAGE | Reference data |

Error codes added: `DUPLICATE_SUSPECTED`, `INVALID_TRANSITION`, `REASON_REQUIRED`, `INVALID_ASSIGNEE`, `CONFLICT_NOT_CLEARED`, `NOTES_REQUIRED`, `FILE_TYPE_NOT_ALLOWED`, `FILE_CONTENT_MISMATCH`, `FILE_TOO_LARGE`, `PREVIEW_NOT_SUPPORTED`.

## Dashboard (Phase 3)
| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | /dashboard | DASHBOARD_VIEW | Returns only the sections the caller may see; others are `null`. `matters` counts only matters the caller is assigned to unless they hold `MATTER_READ_ALL`; `clients` needs `CLIENT_READ`; `workload` needs `FIRM_DASHBOARD_VIEW`; `conflictsAwaitingReview` needs `CONFLICT_REVIEW`. `recentActivity` is status history only (no privileged content). |

## Client import (Phase 3)
| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | /clients/import-template | CLIENT_IMPORT | Downloads the `.xlsx` template |
| POST | /clients/import (multipart: `file`, `dryRun` default **true**) | CLIENT_IMPORT | `.xlsx` only, max 5 MB and 1000 rows, exact headers required, formulas are never evaluated. Returns `{dryRun,total,imported,duplicates,errors,rows[{row,outcome,displayName,reference,message}]}`; outcomes `IMPORTED`, `WOULD_IMPORT`, `DUPLICATE`, `ERROR`. Suspected duplicates are skipped, existing clients are never overwritten. |
