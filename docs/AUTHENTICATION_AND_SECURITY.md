# Authentication and Security
## In place (Phase 1)
Stateless API, deny-by-default authorization, 401 for anonymous callers, Argon2id password encoder bean, CORS allow-list from `CORS_ALLOWED_ORIGINS`, HSTS / no-sniff / frame-deny headers, no error detail leakage, correlation ids, append-only audit table, secrets via environment only (`.env` is git-ignored).

## Phase 2
JWT access tokens (short-lived), rotating refresh tokens stored as hashes with reuse detection, MFA (TOTP) for staff and privileged roles, lockout and rate limiting, RBAC with configurable permissions plus record-level checks (matter assignment, client ownership, document ACLs), audited permission changes.

## Rwanda data protection (Law No. 058/2021)
Designed for data minimisation, purpose limitation, retention policies, access restriction, audit trails and subject-rights workflows. **No automatic compliance is claimed.** Registration, DPO/DPIA duties, hosting location and cross-border transfer must be validated by qualified Rwandan privacy counsel.