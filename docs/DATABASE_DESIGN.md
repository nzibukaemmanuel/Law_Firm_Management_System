# Database Design
PostgreSQL 17, Flyway migrations in `backend/src/main/resources/db/migration`.

Conventions: UUID primary keys (`gen_random_uuid()`), `timestamptz` in UTC, snake_case, `numeric` for money, foreign keys everywhere, unique indexes on natural keys (e.g. `lower(email)`), no document binaries in the database.

## Implemented: V1 `identity_audit_baseline`
`permissions`, `roles`, `role_permissions`, `users`, `user_roles`, `refresh_tokens` (hash only, rotation family), `audit_log`, `system_settings`. Six system roles seeded. `audit_log` is append-only: a trigger rejects UPDATE/DELETE (verified by an integration test).

## Implemented: V2 `rbac_permissions_and_password_tokens`
`password_tokens` (hashed one-time reset/invite tokens, single use, expiring). Seeds 34 permissions and the default role-permission matrix. Roles/permissions are data, so they can be edited without a code change.

## Planned (per phase)
P3 clients, client_contacts, client_users, conflict_checks, matters, matter_parties, matter_assignments, matter_status_history, documents, document_versions, document_permissions; P4 appointments, hearings, deadlines, tasks, task_assignments, task_comments, notifications; P5 invoices, invoice_items, payments (unique idempotency key), expenses, time_entries; P6 messages, communication_log; P7 consent_records, retention_policies, approval_workflows; plus staff, departments, branches.
See `ER_DIAGRAM.md`.