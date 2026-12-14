# Authentication and Security

## Authentication model (implemented in Phase 2)

| Concern | Implementation |
|---|---|
| Passwords | Argon2id (Spring Security `Argon2PasswordEncoder`). Policy: 12-128 chars, upper, lower, digit (`PasswordPolicy`, mirrored in the UI). |
| Access token | HS256 JWT, 10 min, `sub` = user id only. **Roles/permissions are not read from the token**; they are loaded from the database on every request, so permission changes and account disabling take effect immediately. |
| Refresh token | 256-bit random, stored only as a SHA-256 hash, delivered as an `HttpOnly`, `SameSite=Strict` cookie scoped to `/api/v1/auth` (set `COOKIE_SECURE=true` behind HTTPS). 7-day lifetime. The browser keeps the access token in memory only - nothing in localStorage/sessionStorage. |
| Rotation & theft detection | Every refresh issues a new token in the same *family*. Presenting an already-used token revokes the entire family and is audited (`REFRESH_TOKEN_REUSE_DETECTED`). |
| Lockout | 5 consecutive failures lock the account for 15 min (HTTP 423); counters reset on success or password reset. |
| Enumeration resistance | Unknown account and wrong password return the same 401; a dummy hash check equalises timing; `forgot-password` always returns 202. |
| MFA | RFC 6238 TOTP. Seeds are encrypted with AES-256-GCM (`ENCRYPTION_KEY`). Login returns `MFA_REQUIRED` until a valid code is supplied. Administrators can reset a user's MFA. **Enforced for administrators and managing partners** (`lexora.security.mfa-enforced`, default on): until they enable MFA they can sign in but every endpoint except `/api/v1/auth/*` returns 403 `MFA_ENROLMENT_REQUIRED`, and their profile shows no permissions. Other roles and portal users may enable it. Enabling MFA returns 8 one-time recovery codes (stored only as SHA-256 hashes); a recovery code can be typed in place of the 6-digit code at login and is audited as `MFA_RECOVERY_CODE_USED`. An administrator reset clears the codes. |
| Password reset / invite | One-time tokens (60 min reset, 72 h invite), hashed at rest, single use, invalidate all refresh tokens on completion. |
| Rate limiting | Per-IP sliding window (default 20/min) on login, refresh, forgot and reset. In-memory: move to Redis before running multiple instances; configure trusted forwarded headers at the proxy. |
| Sessions | Logout revokes the session family; "sign out everywhere" and password change revoke all of a user's refresh tokens. |
| Secrets | `JWT_SECRET`, `ENCRYPTION_KEY`, bootstrap admin come from the environment. The app refuses to start without them. No default credentials exist. |

## Authorization (RBAC)

- 34 permission codes (migration V2) grouped by module; 6 system roles with default mappings; custom roles can be created in the UI.
- Administrators edit role permissions in **Administration > Roles & permissions** - no code change. Each change is audited with before/after diffs.
- Endpoints are protected with `@PreAuthorize("hasAuthority('...')")`. Anything not explicitly permitted requires authentication. Frontend guards and hidden menu items are UX only.
- Safety rails: the Administrator role must keep `USER_MANAGE` and `ROLE_MANAGE`; administrators cannot disable themselves or remove their own Administrator role.
- **Record-level rules (implemented in Phase 3)**: matters are visible only to assigned users (or holders of `MATTER_READ_ALL`); inaccessible records return 404 so their existence is not disclosed. Privileged matter notes need `LEGAL_NOTES_READ`/`LEGAL_NOTES_WRITE` (so an Accountant cannot read them). Documents require `DOCUMENT_READ` plus access to the owning matter; HIGHLY_CONFIDENTIAL documents additionally need the uploader, the lead lawyer or an explicit grant, so even the Managing Partner needs one. Conflict checks are private to their requester unless the viewer holds `CONFLICT_REVIEW`. Client-portal rules arrive in Phase 6.

## Document handling

Files live in a private directory behind the `DocumentStorage` interface (S3-compatible adapter pending a provider decision); keys are server-generated UUIDs and are never returned to clients. Uploads are limited to 25 MB, an extension allow-list and a magic-byte check; the client-supplied content type is ignored. Downloads are attachments with `nosniff`, `no-store` and a sandbox CSP; only PDF/PNG/JPEG may be previewed inline. Every view, download, upload, share and permission change is written to the append-only `document_access_log` and the audit trail. Malware scanning is **not** implemented yet and must be added before production use.

## Audit trail

`audit_log` is append-only (database trigger blocks UPDATE/DELETE). Audited in Phase 2: login success/failure/lockout/block, refresh-token reuse, logout, password change/reset/request, MFA enable/reset, user create/update/roles/status/invite, role create, role-permission changes, bootstrap admin. Audit rows are written in the same transaction as the change; failure paths use `noRollbackFor` so evidence is kept. Records carry actor, IP, correlation id. Secrets and tokens are never logged.

## Known limitations / to do

- Email delivery is behind `MessageSender`; production has no email provider yet (Phase 4 reminders and notifications use it, so they stay in-app until a provider is chosen) (non-dev profiles log only that a message was not delivered). Dev profile prints messages including links to the log.
- MFA enrolment shows the secret and an otpauth URI (no QR image yet).
- Refresh is single-use: two simultaneous refreshes from different tabs can trip reuse detection. The SPA uses a single-flight refresh per tab.
- Lost authenticator: use a recovery code, or ask an administrator to reset MFA. If the only administrator loses both, recovery needs database access. Keep at least two administrators.
- A TOTP code can be reused within its 30-90 second window (no replay cache yet).
- CSRF protection is disabled because the API is bearer-token based; the only cookie is `SameSite=Strict` and path-scoped to `/auth`. Revisit if cross-site deployments are introduced.

## Rwanda data protection (Law No. 058/2021)

Designed for data minimisation, purpose limitation, retention policies, access restriction, audit trails and subject-rights workflows. **No automatic compliance is claimed.** Registration, DPO/DPIA duties, hosting location and cross-border transfer must be validated by qualified Rwandan privacy counsel.

## Calendar, tasks and notifications (Phase 4)
- Calendar events and tasks follow the matter's record-level rule: not visible means 404. Attendees and assignees must themselves be able to see the matter, so scheduling cannot be used to leak a matter's existence.
- Notification text and reminder emails are deliberately generic ("A task was assigned to you"); no matter name, client or note content is stored in them. The recipient opens the record, where access rules apply.
- Notifications can only be read or marked by their owner.
- Scheduled reminders run every 15 minutes in the application process, once per item (events within 24 hours; tasks due by tomorrow or overdue, firm time zone Africa/Kigali). If more than one application instance is run, add a distributed lock before enabling the job on all of them.

## Billing (Phase 5)
- Financial separation: lawyers can read invoices of their own matters and log their own time but cannot create invoices or record payments; accountants can bill and record payments but have no access to privileged notes; receptionists have no billing access; the managing partner can read everything and change nothing financial.
- Payments are append-only (trigger), idempotent on a client key, and applied under a row lock; every invoice, void and payment action is written to the audit log.
- Money is stored as integers; the server computes subtotals, tax and balances.

## Client portal (Phase 6)
- Isolation by construction: every portal query starts from the client linked to the signed-in user in `client_users`. No endpoint accepts a client id, so an ID-swap cannot reach another client. Tests cover cross-client matters, documents, invoices and messages.
- A client never sees privileged notes, the internal timeline, other parties, internal or HIGHLY_CONFIDENTIAL documents, draft or void invoices, or staff other than the lead lawyer.
- The CLIENT role holds only `PORTAL_ACCESS`, so staff endpoints reject it; staff cannot call portal endpoints.
- Client uploads are checked like staff uploads (type list, size, file signature), held in private storage and not part of any matter until staff accept them. Rejected files are deleted. Notifications about uploads and appointments are generic and never include a file name or topic. A client can have at most 20 pending uploads and 10 pending appointment requests. Every uploaded file (staff upload, new version, client upload) is scanned by ClamAV before it is stored. An infected file is refused (400 `FILE_INFECTED`) and the block is audited as `UPLOAD_BLOCKED_INFECTED` with the signature name, in its own transaction so the record survives the rollback. If the scanner cannot be reached the upload is refused (503 `SCAN_UNAVAILABLE`), never accepted unscanned. The production profile will not start without `ANTIVIRUS_HOST`. A clean scan does not prove a file is safe: ClamAV finds known threats only, and files should still be opened with care.
- Portal accounts are created by staff with `PORTAL_MANAGE`, activated through the normal invite link (the password is chosen by the client), and revoking disables the account and its refresh tokens. Same lockout, rate limits and optional MFA as staff.
- Every portal document download is written to the append-only document access log and the audit log.
- Messages are visible to the client; staff are told so in the UI. Notifications are generic (no content).

## Reports and privacy (Phase 7)
- Reports are limited by `REPORT_OPERATIONS`, `REPORT_FINANCE` and `REPORT_STAFF` (managing partner holds all three, accountant finance only). They aggregate only and are never exposed to portal users. CSV export neutralises spreadsheet formulas and every export is audit-logged.
- Consent is an append-only ledger (database trigger blocks edits and deletes); the current position of a purpose is its latest entry.
- Data-subject requests carry a response deadline and a recorded decision by a `PRIVACY_MANAGE` holder. Actually erasing, correcting or exporting data is a supervised manual step, because legal-hold, retention and billing records may have to be kept; automated erasure is deliberately not offered.

## Hardening (Phase 8)
- API responses carry `Content-Security-Policy: default-src 'none'`, `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, a restrictive `Permissions-Policy`, HSTS and `Cache-Control: no-store`. The web container adds an application CSP (self only, no inline scripts) and the same headers on every route.
- Unknown paths return 404, wrong methods 405, wrong content types 415 and malformed requests 400, never a 500 and never a stack trace or SQL text.
- The `prod` profile turns on Secure cookies and switches off the API schema and Swagger UI; actuator exposes only health and info, without details.
- Containers run as non-root users; only the web container publishes a port; the database and Redis are on an internal network.
- CI builds both images, audits frontend dependencies (fails on high or critical) and Dependabot proposes weekly updates for Maven, npm, Docker and GitHub Actions.
- Known limits: the rate limiter is in memory (per instance); `style-src` allows inline styles because Angular component styles need it; no WAF or intrusion detection; no independent penetration test yet.

## Staff mobile app (Phase 11)
- The app sends `X-Lexora-Client: mobile` on sign-in. Only then does the API return the refresh token in the response body (no cookie). Refresh and logout take it from the body and ignore any cookie; in browser mode the body is ignored. A browser therefore never receives a script-readable refresh token.
- On the device the refresh token is kept in the iOS Keychain / Android Keystore (secure-storage plugin). In a browser preview it is held in memory only. The access token is never persisted.
- Refresh tokens rotate; reuse of an old token revokes the whole family (same as the web).
- The app refuses sign-in for client accounts and for privileged users who still have to enrol in MFA (enrolment is done on the web).
- CORS: the app's origins (`https://localhost` on Android, `capacitor://localhost` on iOS) must be listed in `CORS_ALLOWED_ORIGINS`.

## MFA hardening (Phase 12)
- Replay protection: the TOTP time step of each accepted code is stored (`users.mfa_last_step`, claimed with one atomic UPDATE). A code for that step or an earlier one is refused, so an observed code cannot be reused. Consequence: the code used to confirm enrolment cannot also be used to sign in; wait for the next code.
- The set-up screen draws a QR code in the browser (the `qrcode` package); the secret is not sent to any external QR service. The text key stays as a fallback.

## Re-scanning and quarantine (Phase 13)
- Each stored file version has a scan status (UNSCANNED, CLEAN, QUARANTINED). When a real scanner is configured, an hourly job scans unscanned versions first, then re-scans clean ones older than `lexora.antivirus.rescan-after-days` (default 7), `rescan-batch-size` (default 50) per run.
- An infected version is quarantined: it is kept in storage but every download or preview returns 423 `FILE_QUARANTINED`, including the client portal. The event is audited as `DOCUMENT_QUARANTINED` (actor "system").
- Administrators (SETTINGS_MANAGE) see the list under Administration > Quarantined files, can scan now, and can release a file with a written reason (`DOCUMENT_QUARANTINE_RELEASED`).
- If the scanner or the file is unavailable the version is left as it was and retried next run. Excel client imports are still not scanned.

## Development accounts and user deletion (Phase 14)
- `DevUserSeeder` (off by default; `lexora.dev-seed.enabled=true`) creates one account per staff role (`*@lexora.example`) with random passwords written to the git-ignored `dev-credentials.txt`. It refuses to start under the `prod` profile. There are no fixed passwords anywhere.
- `DELETE /api/v1/users/{id}` (USER_MANAGE) permanently removes an account that appears in no other record. Otherwise 409 `USER_HAS_HISTORY` (disable it instead). You cannot delete yourself or the last active administrator. Audited as `USER_DELETED`.

## Administrator access (V17)
- The Administrator role holds every permission except PORTAL_ACCESS (client portal accounts only), so an administrator can open every area. New permissions added later must be granted to the role in their own migration.
- Two explicit override permissions (V18), held by the Administrator role only: `MATTER_WRITE_ALL` (change any matter without an assignment) and `CONFIDENTIAL_ACCESS` (open HIGHLY_CONFIDENTIAL documents without being the uploader, the lead lawyer or granted). Every such opening is audited as `DOCUMENT_CONFIDENTIAL_OVERRIDE`. Other roles, including the Managing Partner, are unchanged. Administrators cannot hand out document grants (only the uploader or lead lawyer can).
- An administrator must still enrol in MFA first; until then the account sees only the Account page.
- Every administrator action is audited. Because the role can now read client records, the firm should restrict it to the people who need it.
