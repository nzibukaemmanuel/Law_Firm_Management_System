# Testing Strategy

Backend: JUnit 5, Testcontainers (real PostgreSQL 17 and Redis), MockMvc API tests through the real security chain, authorization and financial rule tests. Frontend: Angular unit/component tests (`ng test`, vitest). CI runs both on every pull request, plus a Docker image build and a dependency audit.

Run: `cd backend && ./mvnw test` (Docker required); `cd frontend && npx ng test --watch=false`.

## Layout and conventions
- Backend integration tests extend `ApiTestBase` (real database, helper users per role, `as(request, token)`); one class per module under `src/test/java/rw/lexora/<module>`.
- Every module's tests cover: the happy path, validation errors, **record-level access** (another lawyer, other client, wrong role get 403/404), and audit/immutability where the data is evidence.
- Frontend specs use TestBed with `HttpTestingController`; they assert the request that would be sent (including idempotency keys and absence of client ids) and what is rendered for each permission.

## What exists (Phase 8 snapshot)
| Area | Backend tests | Frontend specs |
|---|---|---|
| Auth, MFA, lockout, reset | 21 | interceptor, guards, service |
| Clients, import | 13 | form, import gating |
| Matters, conflicts, documents | 25 | - |
| Dashboard | 4 | bar chart |
| Calendar, tasks, notifications, reminders | 16 | calendar, bell |
| Billing and payments | 7 | billing page |
| Portal and communications | 6 | portal, comms |
| Reports, consent, data requests | 7 | reports |
| Security hardening (headers, errors, CORS, tokens) | 6 | - |
| End-to-end firm journey | 1 | - |
Totals: backend 109, frontend 35.

## Security acceptance tests
Lawyer cannot open an unassigned matter - passing. Accountant cannot read privileged notes - passing. Unauthorized document download blocked - passing. Receptionist cannot read or change billing - passing. No duplicate or excess payments (idempotency key, row lock, overpayment rejected, append-only table) - passing. Reports respect permissions - passing. A client cannot reach another client's matters, documents, invoices or messages - passing. Unauthenticated and tampered tokens rejected on every module - passing. Backup restore verified on the production-style stack - passing (manual, repeat quarterly).

## Not covered yet
- Browser end-to-end tests (Playwright) - the full journey is tested at API level; screens have only been unit-tested and were not walked through by a person.
- Load and soak testing; penetration test; accessibility audit with assistive technology; mobile app.

## Virus scanning
`ClamAvScannerTest` checks the clamd INSTREAM framing, chunking, the FOUND and ERROR replies and an unreachable scanner against a stand-in server, plus the production refusal to start without a scanner. `VirusScanIntegrationTest` uses a stub scanner to prove that staff uploads, new versions and client uploads are all scanned, that nothing is stored for an infected file, that the audit record survives, and that a scanner outage refuses the upload. The real scanner was exercised by hand against the production stack with the EICAR test file (blocked, signature Eicar-Test-Signature, audited) and with the scanner stopped (503). That manual check is not part of CI.

## Mobile (Phase 11)
- Backend: `MobileAuthIntegrationTest` (6 tests) covers header-driven token delivery, cookie-ignoring, rotation, reuse and the CORS preflight.
- Mobile: 28 unit tests (auth service, interceptor, calendar/task/time helpers, screens). Run with `cd mobile && npx ng test --watch=false`. CI job "Mobile".
- The app's real calls were also run once against a production-profile stack (20 checks). Native builds and device runs were not done.

## Seeding bulk test data

`node scripts/seed-test-data.mjs` adds realistic Rwandan test data (clients, matters, time, expenses, invoices with payments, tasks, calendar events, documents) to a **local** running backend through its API, so business rules, permissions and the audit log still apply. `--factor 2` (the default) adds twice what exists, tripling the system; `--dry-run` only shows the counts; `--only tasks,events` runs part of it. It signs in with the development accounts in `dev-credentials-local.txt` (git-ignored; lawyers and the accountant, who need no MFA) and refuses non-local addresses. Run it once per tripling; sign-ins are rate limited, so wait a minute between runs. Users, approvals, trust accounts, retention and scheduled reports need MFA-protected roles and are not seeded.
