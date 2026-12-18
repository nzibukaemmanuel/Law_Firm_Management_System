# Implementation Progress

## Status on 2026-12-16 (database migrations up to V29)
Built since Phase 15: permanent deletion of archived clients with a second person's approval (V26); a chat pop-up for client messages with audited message deletion (V27); erasing a portal login (V28); a document preview pop-up for PDFs, images and text; Managing Partners may manage portal logins (V29); an Email delivery page with a test message for administrators. Backend about 206 tests and web about 115 tests, all passing at that point. Not yet clicked through in a browser by a person.

Still open: a Redis-backed login rate limiter (it is in memory today); the production email provider and document storage choices (the S3-compatible storage and SMTP code exist and are switched on by settings); Word, Excel and PowerPoint preview; monitoring and alerts; push notifications; online payment by the client; e-signature; Mobile Money and EBM tax integration; TLS and domain; scheduled off-site backups. See `docs/DEPLOYMENT_GUIDE.md` for the go-live steps.

## Phase 8 - Hardening, deployment and end-to-end checks - COMPLETE for what can be verified here (branch `phase-8-hardening-deployment`)

**Completed**
- Production Docker images (non-root, health checks), `docker-compose.prod.yml`, nginx with security headers and SPA fallback, `.env.prod.example`.
- Backup, restore (with pre-checks and confirmation) and stack smoke-test scripts. The stack was built and started, the smoke test passed, and a backup-change-restore round trip was verified.
- Security headers on API and web, `prod` profile (secure cookie, no Swagger), 404/405/415/400 instead of 500.
- CI: image build and dependency audit jobs; Dependabot.
- End-to-end API journey test across all modules; security hardening tests.
- Deployment guide with go-live checklist; testing strategy updated.

**Defects found and fixed during this phase**: unknown paths returned 500; nginx dropped security headers in locations that set their own; restore deleted documents before validating the archive; `.env.prod` was not git-ignored; the image build depended on the local pom Java version.

**Tests executed**: backend **109/109 pass**, frontend **35/35 pass**, `ng build` and both Docker builds succeed.

**Not done / cannot be done by me**: penetration test; load test; browser end-to-end tests; accessibility audit; TLS and real domain; production email, object storage and monitoring accounts; mobile app; every open decision listed in earlier phases. **Do not treat the system as production-ready until the go-live checklist in DEPLOYMENT_GUIDE.md is complete.**

---

## Phase 7 - Reports, consent and data requests - PARTIAL (branch `phase-7-reports-privacy`)

**Completed**
- Migration V10: consent ledger, data-subject requests, `PRIVACY_MANAGE`.
- Reports: operations, finance (monthly, ageing, top balances, unbilled work), staff time; CSV export, formula-safe and audited.
- Consent recording and history, data-request queue with due dates and decisions.
- Frontend: Reports page, consent and requests on the client page, Data requests queue.

**Tests executed**: backend `./mvnw test` **102/102 pass** (95 + reports 4 + privacy 3). Frontend `ng test` **35/35 pass**, `ng build` succeeds. Not walked through in a browser by a person.

**Not built**
- Approval workflows (for example approval before voiding or writing off an invoice) - the rules are a firm decision.
- Staff directory, leave management and branches (leave scope undecided).
- Charts in reports (tables only), scheduled or emailed reports, PDF output, report filters by date range.
- Automated retention enforcement and erasure execution; breach register; DPIA records.

**Decisions required**: legal response period for data requests and who may decide them; which actions need approval and by whom; leave-management scope; report distribution (email schedule); retention periods.

---

## Phase 6 - Client portal and communications - PARTIAL (branch `phase-6-client-portal`)

**Completed (web + API)**
- Migration V9: portal accounts, secure messages, communication log; permission `PORTAL_MANAGE`.
- Staff: invite/revoke portal users, message a client, log calls/meetings/emails.
- Portal: matters (status only), shared documents with logged downloads, issued invoices, messages. Strict per-client isolation, tested.
- Malformed requests now return 400 instead of 500.
- Frontend: portal page, client page communications section, login redirect for portal users.

**Tests executed**: backend `./mvnw test` **95/95 pass** (89 + 6 portal). Frontend `ng test` **34/34 pass**, `ng build` succeeds. Not walked through in a browser by a person.

**Not built yet**
- **Mobile app (Ionic/Capacitor)** - a separate project against this same API; not started. *(Update 2026-12-16: the staff app was built in Phase 11.)*
- Email delivery of messages (no provider), SMS, push notifications, online payment by the client, e-signature, client-side document upload, appointment booking by clients, client MFA enforcement.
- Document folders API and virus scanning (carried over).
- *(Update 2026-12-16: this list is from the end of Phase 6. Since then SMTP email and Africa's Talking SMS (Phase 9), client document upload and appointment requests (Phase 9), MFA enforcement and QR codes (Phases 9 and 12) and virus scanning with hourly re-scan (Phases 10 and 13) have been built. Still not built: push notifications, online payment by the client, e-signature.)*

**Decisions required**: email/SMS provider; whether clients may upload documents or book appointments; should portal accounts require MFA; mobile scope (staff app, client app, or both) and distribution (store or private); data-residency of messages.

---

## Phase 5 - Billing and payments - COMPLETE (branch `phase-5-billing-payments`)

**Completed**
- Migration V8: invoices, items, time entries, expenses, append-only payments.
- Time entries (own time on assigned matters), expenses, invoices (draft, issue with sequential number, void with reason), payments with idempotency key, row-locked balance check, overpayment rejection, DB-level immutability.
- Billing summary (outstanding, overdue, collected this month).
- Frontend: Billing page with invoice detail, payment, new invoice, time and expense dialogs.

**Tests executed**: backend `./mvnw test` **89/89 pass** (82 + 7 billing). Frontend `ng test` **29/29 pass**, `ng build` succeeds. Not walked through in a browser by a person.

**Known gaps**
- Tax: rate is typed per invoice; Rwanda VAT/withholding rules and EBM/e-invoicing integration are not implemented pending the firm and accountant.
- No payment reversal or credit notes (a wrong payment needs a correcting process to be designed), no PDF invoice output, no email sending, no client portal payment.
- No trust/client-money accounting (should be designed with the firm's accountant and the Bar rules).
- Single currency (RWF); no mobile-money provider integration, so payments are recorded manually.
- Invoice numbers come from a database sequence, so a rolled-back issue can leave a gap.
- Financial reports beyond the summary (Phase 7) are not built.

**Decisions required**: VAT/withholding tax rules and invoice template; whether EBM receipts are required; payment methods and Mobile Money provider; invoice number format; handling of client trust money; credit-note and refund policy.

---

## Phase 4 - Calendar, tasks and notifications - COMPLETE (branch `phase-4-calendar-tasks-notifications`)

**Completed**
- Migration V7: calendar events, attendees, tasks, task comments, notifications.
- Calendar API: appointments, hearings, deadlines, meetings; reschedule (with reason and count), cancel, complete; record-level visibility; attendees validated against matter access.
- Tasks API: assignment, priorities, due dates, status, comments, overdue filter (Africa/Kigali date).
- Notifications: in-app inbox API; scheduled reminders every 15 minutes (events within 24 h, tasks due or overdue), once per item; reminder email goes through `MessageSender` with generic text.
- Dashboard: My tasks and Next 7 days.
- Frontend: Calendar, Tasks, notification bell, dashboard widgets.

**Tests executed**: backend `./mvnw test` **82/82 pass** (66 + calendar 7, tasks 6, reminders/notifications/dashboard 3). Frontend `ng test` **26/26 pass**, `ng build` succeeds.

**Known gaps**
- No production email provider (decision pending), so reminders are in-app only outside dev; the dev profile logs the email.
- No double-booking warning when an attendee already has an overlapping event.
- No recurring events, iCal/Google calendar sync, week or day grid view, or SMS reminders.
- Attendee and assignee pickers use the matter staffing list, which roles without matter permissions (for example receptionist) cannot load; they can still schedule appointments without attendees.
- Reminder job is not cluster-safe (single instance assumed).
- Screens were not walked through in a browser by a person.

**Decisions required**: production email provider and sender domain; reminder lead times (currently 24 h); who may see firm-wide calendars (currently `MATTER_READ_ALL` holders only); court-calendar or Rwanda public-holiday rules for deadline calculation.

---

## Phase 3 - Core legal operations - COMPLETE (parts 1 and 2)

**Completed (backend, tested)**
- Clients: individual/corporate, contacts, duplicate detection (pg_trgm + exact identifiers) with confirm-to-override, archive/restore rules, history.
- Matters: references, categories, departments, parties, lead + supporting lawyers, status lifecycle with history and reasons, privileged timeline, activity, record-level access.
- Conflict checks: flag-only search, human review decision, matter creation gated on a cleared check.
- Documents: private storage interface + local implementation, upload validation, versions, download/preview, client-share flag, explicit permissions, access log, retention policy records.
- Migrations V3-V6; new permissions `LEGAL_NOTES_READ`, `LEGAL_NOTES_WRITE`, `CLIENT_IMPORT`.
- Brand logo added to the sign-in screens.

**Added in part 2**
- Dashboard API (`GET /dashboard`) with role-scoped sections and real aggregates; hearings/tasks/finance widgets arrive with their phases.
- Excel client import (template, dry run, duplicate skipping, 1000-row/5 MB limits).
- Frontend: dashboard with SVG charts, clients (list, detail, form, import), conflict checks, matters (list, form, detail tabs), documents.

**Known gaps (not blocking Phase 4)**
- Document folders API, malware scanning, S3-compatible adapter, client-portal sharing (Phase 6).
- Conflict check is optional when opening a matter; making it mandatory is a firm-policy decision.

**Tests executed**: backend `./mvnw test` **66/66 pass** (57 + dashboard 4 + import 5). Frontend `ng test` **21/21 pass**, `ng build` succeeds. Screens were built against the real API contracts but have not yet been walked through in a browser by a person.

**Security acceptance tests (update)**: lawyer cannot access an unauthorized matter - Passing; accountant cannot access privileged notes - Passing; unauthorized document downloads blocked - Passing. Others unchanged.

**Decisions required (new)**: mandatory conflict check before opening a matter?; document retention periods (none seeded); which file types and size limit; object-storage provider/region; logo in a transparent, light/dark variant.

---


## Phase 2 - Authentication and access control (branch `phase-2-authentication-access-control`)

**Completed**
- Login/logout, JWT access tokens, rotating refresh tokens in HttpOnly cookies with reuse detection, lockout, rate limiting.
- Password reset, invite-based onboarding, change password, sign out everywhere.
- TOTP multi-factor authentication (AES-GCM encrypted seeds); admin MFA reset.
- RBAC: 34 permissions, 6 system roles with default mappings (migration V2), custom roles, editable permissions without code changes.
- Backend authorization on every endpoint (`@PreAuthorize`, deny-by-default); permissions evaluated from the database per request.
- User administration API and UI; role/permission matrix UI; audit of all sensitive operations; first-admin bootstrap from environment.
- Frontend: login (with MFA step), forgot/reset password, authenticated shell with permission-filtered navigation, account & security page, route guards, refresh-and-retry interceptor.

**Database changes**: `V2__rbac_permissions_and_password_tokens.sql` (table `password_tokens`; 34 permissions; role-permission seed).

**API endpoints**: see `API_DOCUMENTATION.md` (auth, users, roles, permissions).

**Tests executed**
- Backend `./mvnw test`: **24/24 pass** - 15 integration tests (Testcontainers PostgreSQL) covering login/cookie flags, generic credential errors, lockout, refresh rotation + reuse revocation, logout, permission-based 403s, immediate effect and audit of permission changes, protected Administrator role, password reset single-use, no account enumeration, MFA enrolment/login/encrypted seed, disabled-user token rejection, self-lockout guards, invite activation, validation envelope; plus unit tests for RFC 6238 vectors, rate limiter, password policy.
- Frontend `ng test`: **13/13 pass** (auth service, interceptor refresh-and-retry, guards). `ng build` succeeds.
- Manual live run against PostgreSQL: bootstrap admin, login, invite, activation, lawyer 403 on admin API, cookie refresh, audit rows written.

**Security acceptance tests (from the brief)**
| Test | Status |
|---|---|
| Permission changes are audited | Passing |
| Unauthorized endpoint access blocked on the backend | Passing (users/roles) |
| Lawyer cannot access an unauthorized matter | Pending - needs matters (Phase 3) |
| Client cannot access another client's records | Pending (Phase 3/6) |
| Accountant cannot access privileged legal notes | Pending (Phase 3) |
| Receptionist cannot modify financial records | Pending (Phase 5) |
| Unauthorized document downloads blocked | Pending (Phase 3) |
| No duplicate payments | Pending (Phase 5) |
| Reports respect permissions | Pending (Phase 7) |
| Backup restore verified | Verified on the production stack in Phase 8 (back up, change data, restore). Re-checked 2026-12-16 on a throwaway PostgreSQL 17 with all 28 migrations: `pg_dump --format=custom`, drop the database, `pg_restore --no-owner`, 58 tables and role, permission and audit data identical. Repeat on the real stack before go-live and every quarter |

**Known limitations** *(as of Phase 2; update 2026-12-16: email through SMTP is now in place, MFA is enforced for administrators and managing partners, and the MFA set-up screen shows a QR code, so only the in-memory rate limiter below is still true)*: no email provider yet (dev logs messages); MFA not yet enforced by policy for privileged roles; no QR image for MFA; rate limiter is in-memory; access-token revocation relies on the 10-minute lifetime plus per-request user status/permission lookup.

**Decisions required**
1. Enforce MFA for Managing Partner and Administrator (and which other roles)?
2. Email provider for production (SMTP vs API) and sender domain - needed for Phase 4 notifications.
3. Access-token/refresh lifetimes and lockout thresholds - currently 10 min / 7 days / 5 attempts / 15 min.
4. Carried over: approved requirements document, object-storage provider and hosting region, Mobile Money/bank/tax rules, leave-management scope.

**Local setup changes**: new required environment variables `JWT_SECRET`, `ENCRYPTION_KEY`, `BOOTSTRAP_ADMIN_EMAIL`, `BOOTSTRAP_ADMIN_PASSWORD` (see `.env.example`). Start the API with the `dev` profile to print invite/reset links to the log.



---

## Phase 1 - Project foundation (2026-12-10)
**Completed**: Spring Boot 4.2 / Java 21 skeleton, Flyway V1, API envelope, correlation ids, global error handler, deny-by-default security, OpenAPI; Angular 22 standalone app with Tailwind brand tokens; Docker Compose (PostgreSQL 17, Redis 7); documentation set.
**Tests**: backend 3/3, frontend 1/1 at the time.
**Environment notes**: dev machine already runs Apache on :8080 and PostgreSQL on :5432, so Lexora uses API 8081 / PostgreSQL 5433 / Redis 6380.

---

## Phase 9 - Decisions applied (in progress, 2026-12-14)
Decisions are in `DECISIONS.md`.
**Done**: invoice numbers `LEX-YYYY-NNNN`; conflict check required to open a matter, partner override with a reason (migration V11, audited). Found while testing: no role could override, because Managing Partner lacked `MATTER_WRITE`; it was granted (editing still needs assignment to the matter).
**Tests**: backend 125/125, frontend 41/41, `ng build` succeeds.
Email through SMTP and SMS through Africa's Talking are in place, switched on by configuration. Staff with a phone number get a generic SMS with reminders. Tested against a local stand-in server, not against the real providers.
MFA is enforced for administrators and managing partners, with one-time recovery codes (migration V12); portal users can enable it from their account page as before.
Clients can send documents (held until staff accept them) and request appointments (confirmed onto the calendar by staff); migration V13.
**Not yet done**: staff mobile app. *(Built in Phase 11.)*

---

## Phase 10 - Virus scanning (2026-12-14)
**Completed**: ClamAV in the production stack; every file that is uploaded is scanned before storage; fail-closed when the scanner is down; production refuses to start without it; blocked files are audited.
**Tests**: backend 133/133. Real ClamAV verified on the production stack (EICAR blocked, clean file accepted, scanner stopped gives 503).
**Not done**: scanning of files already stored, re-scanning when signatures update, quarantine review screen, scan of the Excel client import (it is parsed and not stored).

## Phase 11 - Staff mobile app (2026-12-14, branch `phase-11-staff-mobile-app`)
- Backend: mobile token flow (header `X-Lexora-Client: mobile`, refresh token in body), CORS header allowed, configurable origins.
- `mobile/`: Ionic 9 + Capacitor 8 + Angular 22. Sign-in (MFA code / recovery code), calendar (next 14 days), my tasks (mark done), matters (search, read-only detail), time entry (remembers hourly rate), notifications, sign out.
- Verified: backend 139/139, mobile 28/28, dev and production builds, real-API contract run 20/20.
- Not done: native Android/iOS builds on a device, offline mode, push notifications, in-app MFA enrolment, store release.

## Phase 12 - MFA hardening (2026-12-14)
- TOTP replay protection and a QR code on the web MFA set-up screen. Backend 139/139, frontend 42/42. The mobile app does not enrol MFA.

## Phase 13 - Re-scan and quarantine (2026-12-14)
- Hourly re-scan of stored files, quarantine of infected versions, administrator screen with release-by-reason. Verified by an integration test with a stand-in scanner and a frontend spec; the scanner client was then run against a real ClamAV daemon (2026-12-16: test virus found and named, clean file and a 5 MB streamed file accepted; see ClamAvScannerLiveTest).

## Phase 15 - Leave management (2026-12-14)
- Leave requests, balances and approval (backend + web screen "Leave"); notifications to approvers and requesters. Not done: mobile screen, public holidays, carry-over, leave on the team calendar, an admin screen for allowances (API only).

- Payment dates are checked on entry: not in the future, not before the invoice was issued (payments), not in the future (refunds). The dashboard counts money in only up to today.

- A payment keyed in by mistake is reversed, not edited: the payment stays on record marked reversed with who, when and why. The balance and invoice status go back, the client is told, and reports, statements and the portal leave the money out. Reversals wait for a second person when approvals are on. Payments from trust money are reversed in the trust ledger, and a payment whose money was partly refunded cannot be reversed.
- A client payment report that is waiting shows on the invoice for people who confirm payments. A payment keyed in by staff with the same reference (or the same amount and date when the report has no reference) settles that report instead of counting twice; paying the invoice in full, by trust transfer or credit note too, closes a report that is still waiting and tells the client.
- Payments keyed in by hand need the reference from the bank, card, cheque or mobile money receipt (cash does not). A reference used on an earlier payment is refused until the person confirms it is a different payment; the form warns while typing.

- Staff can keep a bank slip or Mobile Money screenshot (PDF, PNG or JPEG, up to three per payment) with a payment from the invoice window. The receipt a client sends with a payment report becomes the proof when the report is accepted or matched. Opening a proof is audited.
- Invoice reminders (due soon, overdue) use the real balance, so an invoice settled by credit notes, withheld tax or payments is not chased, and a client whose payment report is waiting for the firm is not reminded until the firm answers.
- The client statement PDF adds up from billed to amount owed: credit notes, cash kept (received less refunded) and tax withheld each have their own column and total, payment lines show tax withheld and its certificate, refunds have their own list, and reversed payments are left out.
- Every payment has a receipt number (REC-2026-0001, given by the database) and a printable receipt that staff download from the invoice window and the client downloads from their invoice. A reversed payment has no receipt.

- The billing summary and dashboard keep three figures apart for the month: cash collected (received less refunds, reversed payments left out), tax withheld by clients and credit notes. The staff invoice list also shows a Paid column beside Total and Balance.

- Hearings and deadlines are reminded 7 days, 3 days and 24 hours ahead (V51), to whoever set them, the attendees and the whole matter team; only the 24-hour step sends an SMS. A hearing or deadline still SCHEDULED two hours after it passed is escalated once to the team and every managing partner (last 30 days only). A task two days overdue is told to the matter lead and the person who set it. Rescheduling or moving a due date starts the steps again.
- When a client pays more than an invoice needs, staff are told how much too much and can choose Pay the invoice and keep the extra in trust: the invoice takes its balance and the excess is deposited in the client trust account in the same step (V50). Tax withheld is never kept in trust, a retry deposits once, and a payment with money in trust is reversed only after that trust deposit is reversed.

- The matter timeline now gathers everything on the matter: status changes and notes as before, plus who was assigned, hearings and deadlines (past and coming), tasks when set and when done, and ordinary documents when added (confidential ones are left out; entries follow the viewer's task, calendar and document permissions). The page filters by kind and marks coming dates. The firm-wide dashboard adds a workload table per lawyer: matters, open tasks, overdue tasks and hearings or deadlines in the next 14 days, listing those with most overdue first.
- Conflict checks now have a shelf life and a client: a cleared check older than 30 days, or one run for another client, cannot open a matter. A party added to a matter later is compared with the firm's other clients and contacts, and the conflict reviewers and the matter lead are told when it resembles one. The new-client form shows a quick look-up (GET /conflicts/checks/quick) of existing clients, contacts and matter parties; it only advises and records nothing.

- Messages show when the other side has read them: staff see Seen by the client (or Not seen yet) under what the firm sent, and the client sees Seen by your law firm under what they wrote. A client message with no staff reply for two days is raised once (V53) with the lead lawyer of its matter, or of the client's open matters for a general message; the notification carries no message text, and only the last 30 days are looked at.
- The client portal shows, on each matter, a next step the firm writes in plain words (with an optional date, set from the Client updates tab, V52) and the next hearing (date and court only; the internal title and notes are never shown). Coming hearings also appear in the matter progress, and a hearing or a booked appointment can be saved to the client's own calendar as an .ics file. The client is told once when the next step changes. French and Kinyarwanda wording is a draft for native review.

- Matter list bulk actions: with the assign or write permission, matters can be ticked and handed over to a new lead in one step (up to 100). The previous lead can stay on as supporting, supporting lawyers are kept, and open tasks can move to the new lead. Each matter is reported on its own, so one that cannot move (not yours, already led by that lawyer) does not stop the rest. The API can also hand over every open matter of a lawyer who is leaving (POST /matters/bulk-reassign with fromUserId). The list also remembers named filter combinations ("saved views") in the browser. The hand-over is recorded in the audit trail.
- Administrators (and anyone with the audit permission) have an Audit trail page under Administration. It lists who did what and when, can be filtered by person, action, kind of record, result and dates, and can be downloaded as a spreadsheet (newest 5000 matches; spreadsheet formulas in cells are defused). Entries are read-only (the database already blocks changes and deletes), and each download is itself recorded. Only counts and references are kept in the trail, never message or document content.
- Staff have one search box in the header (press / to jump to it): it looks up clients, matters, documents and invoices at once through GET /search?q=, five hits per area. It asks each area's own search, so matter access rules and document confidentiality still apply, and an area the person has no permission for is not searched. Choosing a result opens the client or matter, or the documents or billing page already narrowed to it. Portal clients cannot use it.

- Document versions: a new version can carry a note on what changed; uploading a file identical to the current version is refused with a clear message instead of adding a duplicate; an earlier version can be restored as the newest one (staff with write access, POST /documents/{id}/versions/{n}/restore). Restoring adds a new version with its own stored copy, so no history is rewritten or deleted; a version found to contain malware cannot be restored; the restore is written to the document log and the audit trail. The current version is marked in the list.
- Spreadsheet downloads: the Clients, Matters and Billing (invoices) lists have a download button that exports what the current search and filters match as a CSV (newest 5000). The file follows the same access rules as the list (a lawyer only gets matters they can open), cells that look like formulas are defused, and Excel reads accents correctly. Each download is recorded in the audit trail with a row count only.

- PDF downloads for every list and record: Clients, Matters, Billing (invoices) and the Audit trail now have "Download as PDF" next to the spreadsheet download, and the Trust page can print balances, reconciliations and each client ledger as PDF. (The three firm reports already had Excel, PDF and CSV.) PDFs are landscape tables in the firm colours with the newest 2000 matching rows; they follow the same access rules as the screen and each download is recorded in the audit trail with a count only.

- Client correcting a rejected payment report (V56): when the firm cannot confirm a payment the client reported, the portal shows the reason and a "Correct and send again" button. The form is filled from the rejected report; the receipt already sent is kept unless a new one is attached. A report can be corrected once, only by its own client, only while the invoice still has a balance and no newer report exists. Staff see "The client corrected this report. The firm first said: ..." and the duplicate-reference warning no longer flags a correction against the report it corrects. Finance is told it is a correction and it is audited (PAYMENT_CLAIM_CORRECTED). French and Kinyarwanda wording is a draft for native review.
- One payment for several invoices (V55): on the Billing page, "Record one payment for several invoices" lets the person choose a client, see the invoices that still have a balance, share the money (or share it automatically, oldest due first) and record it in one step. Each invoice gets its own payment and receipt, so balances and reversals work as before; the payments of one sum are linked and an invoice shows "Part of one payment shared over N invoices". All parts are recorded or none, nothing can be over-paid, one client at most, a reference already used is warned about once for the whole sum, and sending the same key again records nothing twice. Needs the payment-record permission.
- End-of-day reconciliation (V54): a Day-end close page under Finance. For a chosen day it shows what the system recorded for each payment method (reversed payments left out and shown apart), the person who handles money types what they actually hold, and the difference is shown at once. Closing needs every method with payments to be counted, and a note when the count does not match; the managing partners are told of a difference and the close is audited. A closed day is locked by the database and is never edited; a later correction is a payment reversal. Needs the payment-record permission to close; billing readers can look.

- Where you are signed in: under Account & security, the Sessions card now lists every device or browser the person is signed in on (for example "Chrome on Windows", with when it signed in, when it was last active and the address), marks "This device", and lets them sign out one other device or all the other devices at once. Useful after a lost phone or a shared computer. Each sign-in is one refresh-token family; ending it stops that device renewing its session. The short access token already issued stays valid until it expires (minutes). A person can only see and end their own sign-ins, and cannot end the one they are using (they use Sign out). Endpoints: `GET /auth/sessions`, `DELETE /auth/sessions/{id}`, `POST /auth/sessions/end-others`; ending is audited. The mobile app (which sends its token in the body) is listed but cannot tell which one is "this device", so "end others" is refused there. No database change.
- Matter closing check: when someone chooses "Closed" in Change status, the matter page now lists what is still open: tasks not done, hearings/deadlines/meetings still ahead, billable time and expenses not yet invoiced, invoices in draft, invoices with a balance to pay, and money held in trust for the matter (amounts in RWF). If anything is listed, the person must tick that they have seen it before the close is sent; the server enforces this too (409 OPEN_ITEMS unless the request confirms), and the number of open items is recorded in the audit entry. It is advice, not a block: nothing is moved or cancelled. Anyone who can see the matter can read the check (`GET /matters/{id}/closing-check`). No database change.

- Tax withheld in the finance report: the Finance report now has two more tables. "Tax withheld by clients and credit notes, by month" shows, for the last twelve months, the tax clients withheld and paid to the tax authority for us and the credit notes issued, next to (not inside) the cash collected. "Tax withheld by client, this year" lists the clients with the number of payments and the tax withheld. Reversed payments are left out. The tables come out in the screen, Excel, PDF and CSV downloads with the same access rule as the rest of the report (finance report permission). No database change.

- Letter templates (V57): an administrator (settings permission) writes standard letters under Admin > Letter templates, using blanks such as {{client.name}}, {{matter.reference}}, {{matter.title}}, {{matter.court}}, {{matter.caseNumber}}, {{lead.name}}, {{me.name}}, {{today}} and the firm name, address, phone and email. Unknown blanks are refused when saving. On a matter's Documents tab, anyone who can write documents on that matter gets "Create from template": choose a template, check the filled-in text (blanks with nothing recorded are listed), then it is saved as a PDF document on the firm's letterhead (internal confidentiality), going through the normal document checks and audit (LETTER_CREATED). A switched-off template is hidden from lawyers. Letters are PDF only for now (no Word output); the text is plain with paragraphs split on blank lines. Screen text is English only for now (French / Kinyarwanda to follow with the native review).

- Fix: migration V48 (receipt numbers) failed on any database that already had payments, because payments are append-only and the numbering of old rows is an UPDATE (error "payments are append-only" at start-up). It now switches the protection off for that single step and back on straight after. A new test migrates a database up to V47, records payments, then applies every later migration, and checks the old payments get numbers and the protection is on again. Databases that already ran the old V48 (only possible with no payments) will report a checksum difference once; `flyway repair` clears it.
- Matter fee budget (V58): on a matter's Overview tab, a Fee budget card shows the agreed budget (whole RWF) against what is used: invoices issued, part-paid or paid, plus billable time and expenses not yet invoiced, with a bar, "Nearly used" from 80% and "Over budget" from 100%. The lead lawyer (or anyone who can edit the matter) sets, changes or removes it; people with billing read access can look. Nothing is blocked. Once an hour the system tells the lead lawyer and the managing partners, once at 80% and once at 100% (a notice sent again only if the budget is raised and the level is reached again). Credit notes are not subtracted from what is invoiced. Also fixed a wrong badge class on the sign-ins list (it showed unstyled).

- New official logo: the navy-and-gold shield with the scales of justice replaces the old column-and-scales picture everywhere in the web app. A `lx-logo` component draws it with the name LEXORA, the descriptor "Law Firm Management System" and, where wanted, the line "Manage with clarity. Practice with confidence." as real text (sharp at any size, one label for screen readers). Sign-in screens: compact logo, large beside the headline, medium on phones. Menu header: compact logo, or the shield alone when the menu is collapsed. The browser tab shows the shield (favicon.ico with 16, 32 and 48 px, favicon.png), phones use a white-background home-screen icon, and the page title, theme colour and description were updated. The supplied wordmark picture was cut off at the left edge and low resolution, so the words are set as text instead of using that picture; the stray semi-transparent specks around the supplied shield were removed. The old logo pictures were deleted. Not changed: the mobile app, PDFs and emails (they do not carry a logo yet).
- Calendar on my phone (V60): under Account & security, a person can make a private calendar link and add it to the calendar on their phone or in Outlook. It carries their hearings, deadlines, appointments and meetings (those they created, attend, or that belong to a matter they work on, not cancelled ones) and their open tasks that have a due date, from 30 days back to a year ahead; titles, places and the matter reference only, no descriptions. The link holds a long random secret, shown once; only a hash is stored. It can be replaced (the old one stops at once) or turned off, and the card shows when it was made and last used. The link is open without signing in (a calendar app cannot sign in), so anyone holding it can read that calendar: it is described that way on the card. It stops working if the person is disabled. Calendar apps refresh on their own schedule, so changes can lag.

- Matter checklists (V59): an administrator (settings permission) builds standard step lists under Admin > Matter checklists: a name and ordered steps, each with a title, "due after N days" (optional, 0 to 730) and a priority; a checklist can be switched off. On a matter's Overview tab, anyone who can write tasks and edit the matter sees a Checklists card: "Apply a checklist" shows the steps and, on confirm, creates one ordinary task per step for the lead lawyer (or a chosen assignee through the API), due dates counted from that day (Kigali time), described "From the checklist: NAME". Because they are normal tasks, all task rules, notices and reminders apply. Applying the same checklist to the same matter again is refused (409, ALREADY_APPLIED) until confirmed; what was applied, when and by whom is listed on the card and audited (CHECKLIST_APPLIED). All steps are made or none. Screen text is English only for now.

## Logo on every PDF
- The LEXORA shield now sits beside the firm name and address lines at the top of invoices, receipts, account statements, letters made from a template and every report or list exported as PDF (`common/api/PdfBrand`; picture in `backend/src/main/resources/brand/`).
- If the picture cannot be loaded the header falls back to text only, so a PDF is never blocked by it.
- Emails stay plain text (no picture) so they read the same in every mail app; this is deliberate.
- Test change: `TablePdfTest.manyRowsSpanPages` now counts pages instead of comparing file sizes, because the picture makes even a one-row PDF large.
