# Database Design
PostgreSQL 17, Flyway migrations in `backend/src/main/resources/db/migration`.

Conventions: UUID primary keys (`gen_random_uuid()`), `timestamptz` in UTC, snake_case, `numeric` for money, foreign keys everywhere, unique indexes on natural keys (e.g. `lower(email)`), no document binaries in the database.

## Implemented: V1 `identity_audit_baseline`
`permissions`, `roles`, `role_permissions`, `users`, `user_roles`, `refresh_tokens` (hash only, rotation family), `audit_log`, `system_settings`. Six system roles seeded. `audit_log` is append-only: a trigger rejects UPDATE/DELETE (verified by an integration test).

## Implemented: V2 `rbac_permissions_and_password_tokens`
`password_tokens` (hashed one-time reset/invite tokens, single use, expiring). Seeds 34 permissions and the default role-permission matrix. Roles/permissions are data, so they can be edited without a code change.

## Implemented (Phase 3, in progress)
- **V3 `clients_departments_categories`**: `pg_trgm` extension; sequences `client_ref_seq`, `matter_ref_seq`, `conflict_ref_seq` (race-free references such as `CL-2026-00001`); `clients` (type INDIVIDUAL/CORPORATE, status PROSPECT/ACTIVE/INACTIVE/ARCHIVED, trigram index on name for duplicate detection), `client_contacts`, `departments`, `matter_categories` (10 seeded + OTHER).
- **V4 `matters`**: `matters`, `matter_parties`, `matter_assignments` (partial unique index: exactly one LEAD per matter), `matter_status_history`, `matter_events` (timeline with a `privileged` flag). Adds permissions `LEGAL_NOTES_READ`, `LEGAL_NOTES_WRITE`, `CLIENT_IMPORT` and their default role mappings.
- **V5 `conflict_checks`**: `conflict_checks`, `conflict_subjects`, `conflict_matches` (matches store references only); `matters.conflict_check_id` foreign key.
- **V6 `documents`**: `document_categories` (seeded), `retention_policies` (**intentionally empty**: periods are a legal decision), `document_folders` (schema only, no API yet), `documents`, `document_versions` (storage key, SHA-256, size), `document_permissions` (explicit grants), `document_access_log` (append-only: trigger rejects UPDATE). File bytes are never stored in the database.

## Planned (per phase)
P4 (built, V7): `calendar_events` (type, matter, times, court, status, reschedule_count, reminder_sent_at), `calendar_event_attendees`, `tasks`, `task_comments`, `notifications` - tasks have a single assignee, so there is no task_assignments table; P5 (built, V8): `invoices` (status, tax_rate, subtotal, tax_amount, total, paid_amount, numbered on issue from a sequence), `invoice_items`, `time_entries`, `expenses`, `payments` (unique idempotency key; update and delete blocked by trigger). Amounts are BIGINT whole RWF; P6 (built, V9): `client_users` (portal login to client link, one client per portal user), `messages` (client-staff thread, optional matter), `communication_log`; new permission `PORTAL_MANAGE` (Administrator, Lawyer); P7 (built, V10): `consent_records` (append-only ledger per purpose, trigger-protected), `data_requests` (type, due date, decision); permission `PRIVACY_MANAGE` (Administrator, Managing Partner). Approval workflows are not built; plus staff and branches.
V11: `matters.conflict_override_reason` and `conflict_override_by` (set only when a partner opened the matter without a conflict check); Managing Partner gains `MATTER_WRITE`.
V12: `mfa_recovery_codes` (user, SHA-256 hash, used_at).
V13: `portal_uploads` (staging for client files: private storage key, hash, PENDING/ACCEPTED/REJECTED, link to the document created on acceptance), `appointment_requests` (preferred time, topic, PENDING/CONFIRMED/DECLINED, link to the calendar event).
See `ER_DIAGRAM.md`.

- V14: `users.mfa_last_step` (highest accepted TOTP step, replay protection).

- V15: `document_versions.scan_status`, `scanned_at`, `scan_signature`.

- V16: `leave_types`, `leave_requests`; permissions LEAVE_REQUEST (all staff roles) and LEAVE_APPROVE (Administrator, Managing Partner).

- V17: grants the ADMINISTRATOR role every permission except PORTAL_ACCESS.
- V18: permissions MATTER_WRITE_ALL and CONFIDENTIAL_ACCESS, granted to ADMINISTRATOR.

