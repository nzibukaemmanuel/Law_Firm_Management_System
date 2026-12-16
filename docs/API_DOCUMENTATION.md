# API Documentation
Base path `/api/v1`. Interactive docs: Swagger UI `/api/v1/swagger-ui.html`, OpenAPI JSON `/api/v1/docs`.

## Conventions
- Envelope: `{ "success": true, "data": {...}, "timestamp": "..." }` or `{ "success": false, "error": { "code", "message", "fields": [...], "correlationId" } }`.
- Auth: `Authorization: Bearer <access token>`; the refresh token travels only in the `lexora_rt` HttpOnly cookie.
- Pagination (`PageResponse`): `items, page, size, totalElements, totalPages` (`page` is 0-based, `size` capped at 100).
- Every response carries `X-Correlation-Id`. Financial writes (Phase 5) require an `Idempotency-Key` header.
- Error codes you will meet: `VALIDATION_FAILED` (400), `INVALID_CREDENTIALS`/`INVALID_SESSION`/`MFA_REQUIRED`/`INVALID_MFA_CODE` (401), `FORBIDDEN` (403), `NOT_FOUND` (404), `CONFLICT` (409), `ACCOUNT_LOCKED` (423), `RATE_LIMITED` (429), `FILE_INFECTED` (400, upload blocked by the virus scanner), `SCAN_UNAVAILABLE` (503, scanner unreachable; retry later), plus `WEAK_PASSWORD`, `INVALID_TOKEN`, `PROTECTED_ROLE`, `SELF_LOCKOUT`, `UNKNOWN_ROLE`, `UNKNOWN_PERMISSION` (400).

## Public
| Method | Path | Purpose |
|---|---|---|
| GET | /system/info | Product/API info |
| GET | /actuator/health | Liveness/readiness |
| POST | /auth/login | `{email,password,mfaCode?}` (`mfaCode` is the 6-digit code or a recovery code) -> `{accessToken,expiresIn,user}` + refresh cookie. `user.mfaSetupRequired` is true for a privileged user who has not enrolled |
| POST | /auth/refresh | Rotate refresh cookie -> new access token. With header `X-Lexora-Client: mobile` the token is read from the body `{refreshToken}` instead and the new one is returned in the body |
| POST | /auth/logout | Revoke the session, clear cookie (204). Mobile: body `{refreshToken}` |
| POST | /auth/forgot-password | `{email}` -> always 202 |
| POST | /auth/reset-password | `{token,newPassword}` (also activates invited accounts) (204) |

## Authenticated (any signed-in user)
| Method | Path | Purpose |
|---|---|---|
| GET | /auth/me | Profile, roles, effective permissions |
| POST | /auth/logout-all | Revoke all sessions (204) |
| POST | /auth/change-password | `{currentPassword,newPassword}`; revokes all sessions (204) |
| POST | /auth/mfa/setup | Generate TOTP secret -> `{secret,otpauthUri}` |
| POST | /auth/mfa/enable | `{code}` confirms enrolment -> `{recoveryCodes:[8 codes]}`, shown once |

## Administration
| Method | Path | Permission | Purpose |
|---|---|---|---|
| GET | /users?q=&status=&page=&size= | USER_READ | Search/list **staff** users. Client portal accounts (role CLIENT) are not listed |
| GET | /users/{id} | USER_READ | User detail |
| POST | /users | USER_MANAGE | Create user (status PENDING) and email an invite |
| PUT | /users/{id} | USER_MANAGE | Update name/phone |
| PUT | /users/{id}/roles | USER_MANAGE | Replace role set |
| POST | /users/{id}/status | USER_MANAGE | `{status: ACTIVE|DISABLED}` |
| POST | /users/{id}/mfa/reset | USER_MANAGE | Clear MFA (204) |
| POST | /users/{id}/invite | USER_MANAGE | Re-send invite (202) |

The `/users` endpoints are for staff only: for a client portal account every `/users/{id}...` call answers 404, and `POST /users` or `PUT /users/{id}/roles` with the `CLIENT` role answers 400 `CLIENT_ROLE_NOT_ALLOWED`. Portal accounts are managed under `/clients/{id}/portal-users`.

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
| POST | /clients/{id}/delete | CLIENT_DELETE | Body `{reason}`. Permanently deletes an ARCHIVED client that nothing refers to (409 `NOT_ARCHIVED`, or 409 `CLIENT_HAS_RECORDS` naming what is in the way). Needs a second person's approval (action `CLIENT_DELETE`): 202 with the approval while pending, 200 when approvals are off. The audit entry keeps the reference and reason, not the name |
| GET | /clients/{id}/history | CLIENT_READ | Audit history |

## Matters (Phase 3)
Record-level rule: read = `MATTER_READ_ALL`, or `MATTER_READ` and assigned; write = `MATTER_WRITE` and assigned; assign = `MATTER_ASSIGN` or lead lawyer. Matters the caller may not see return **404**.
| Method | Path | Permission | Purpose |
|---|---|---|---|
| GET | /matters?q=&status=&category=&priority=&client=&lead= | MATTER_READ / READ_ALL | Search, filtered by assignment |
| GET | /matters/{id} | same + assignment | Detail with parties, lawyers, conflict check, access flags |
| POST | /matters | MATTER_WRITE | Create; creator becomes lead unless `leadUserId` is given (needs MATTER_ASSIGN for others). A cleared `conflictCheckId` is required (400 `CONFLICT_CHECK_REQUIRED`; 409 `CONFLICT_NOT_CLEARED` if not cleared). A user with CONFLICT_REVIEW may instead send `conflictOverrideReason`; it is stored on the matter and audited as `MATTER_CONFLICT_OVERRIDDEN` |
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
| GET | /documents/preview-options | DOCUMENT_READ | `{officeConversion}`: whether Word, Excel and PowerPoint files can be previewed |
| GET | /documents/{id}/preview?version= | DOCUMENT_READ + access | Inline for PDF, PNG, JPEG, plain text and CSV. Word, Excel and PowerPoint are converted to a PDF on request by the converter service (nothing is stored); 415 `PREVIEW_NOT_SUPPORTED` when no converter is set up, 413 `PREVIEW_TOO_LARGE` over 20 MB, 502 `PREVIEW_FAILED` when the converter cannot read the file. The app shows it in a pop-up viewer; text is shown as plain text, never as HTML. Logged as VIEW in the access log |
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

## Calendar (Phase 4)
Visibility: creator, attendees, anyone who can read the linked matter, or `MATTER_READ_ALL`. Not visible = 404. Hearings and deadlines require a matter; every attendee must be an active staff user who can see that matter (`INVALID_ATTENDEE`). Only `SCHEDULED` events can be changed (`INVALID_TRANSITION` otherwise).
| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | /calendar/events?from=&to=&type=&matterId= | CALENDAR_READ | Default next 30 days; range limited to one year (`INVALID_RANGE`); max 500 |
| GET | /calendar/events/{id} | CALENDAR_READ + visible | `canEdit` tells the UI whether to show actions |
| POST | /calendar/events | CALENDAR_WRITE (+ matter write when linked) | `eventType` APPOINTMENT, HEARING, DEADLINE, MEETING; notifies attendees |
| PUT | /calendar/events/{id} | creator or matter writer | Title, notes, location, court, attendees |
| POST | /calendar/events/{id}/reschedule | same | `{startsAt, endsAt?, reason}`; reason required; counts reschedules; resets the reminder |
| POST | /calendar/events/{id}/cancel | same | `{reason}` required |
| POST | /calendar/events/{id}/complete | same | |

## Tasks (Phase 4)
Visibility: assignee, creator, or anyone who can read the linked matter (needs `TASK_READ`). The assignee must hold `TASK_READ` and, for matter tasks, be assigned to the matter or hold `MATTER_READ_ALL` (`INVALID_ASSIGNEE`). A task cannot be moved to another matter.
| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | /tasks?scope=mine\|created\|all&status=&matterId=&overdue= | TASK_READ | `overdue` uses the firm time zone (Africa/Kigali) |
| GET | /tasks/{id} | TASK_READ + visible | Task with comments |
| POST | /tasks | TASK_WRITE (+ matter write when linked) | Notifies the assignee |
| PUT | /tasks/{id} | creator or matter writer | Re-assigning notifies the new assignee |
| POST | /tasks/{id}/status | assignee, creator or matter writer | OPEN, IN_PROGRESS, DONE, CANCELLED; DONE stamps `completedAt`; creator is notified |
| POST | /tasks/{id}/comments | anyone who can see the task | |

## Notifications (Phase 4)
Only the caller's own notifications are ever returned; marking someone else's is a silent no-op.
| Method | Path | Notes |
|---|---|---|
| GET | /notifications?unreadOnly= | `{unread, items[]}` (latest 50) |
| POST | /notifications/{id}/read | |
| POST | /notifications/read-all | |

Dashboard additions: `myTasks {open, overdue, dueThisWeek}` (needs `TASK_READ`) and `upcoming[]` (next 7 days, needs `CALENDAR_READ`, same visibility as the calendar).

## Billing (Phase 5)
Money is whole Rwandan francs (integers). Invoice totals and tax are computed on the server; the client never sends a total. Invoices belong to one matter. Visibility: `BILLING_READ` and either an accounting role (BILLING_WRITE / EXPENSE_WRITE / PAYMENT_RECORD) or access to the matter; drafts are visible only to `BILLING_WRITE`. Otherwise 404.
| Method | Path | Permission | Notes |
|---|---|---|---|
| POST | /billing/time-entries | MATTER_WRITE + assigned | Own time only; hours 0.01-24 |
| GET | /billing/time-entries?matterId=&unbilled= | MATTER_WRITE or BILLING_READ | Own entries, or the matter's entries for assigned staff; accountants see all |
| POST | /billing/expenses | EXPENSE_WRITE | Matter optional |
| GET | /billing/expenses?matterId=&unbilled= | BILLING_READ | |
| GET | /billing/invoices?status=&matterId= | BILLING_READ | |
| GET | /billing/invoices/{id} | BILLING_READ + visible | Items, payments, balance, `canIssue/canVoid/canRecordPayment` |
| POST | /billing/invoices | BILLING_WRITE | From unbilled time/expense ids and/or manual lines; `taxRate` per invoice; creates a DRAFT |
| POST | /billing/invoices/{id}/issue | BILLING_WRITE | Assigns `LEX-YYYY-NNNN`, freezes it |
| POST | /billing/invoices/{id}/void | BILLING_WRITE | `{reason}`; not allowed once a payment exists; releases time and expenses |
| POST | /billing/invoices/{id}/payments | PAYMENT_RECORD | `{amount, method, reference, paidOn, idempotencyKey}` |
| GET | /billing/summary | REPORT_FINANCE or BILLING_WRITE | Outstanding, overdue, collected this month |

Payment rules: methods CASH, BANK_TRANSFER, MOBILE_MONEY, CARD, CHEQUE; the invoice row is locked while applying, so concurrent requests cannot overpay; amount above the balance returns `OVERPAYMENT` (409); the same `idempotencyKey` with the same invoice and amount returns the existing result without recording again; the same key for anything else returns `IDEMPOTENCY_KEY_REUSED`. Payments cannot be edited or deleted (a database trigger blocks it). Error codes added: `ENTRY_NOT_BILLABLE`, `NO_ITEMS`, `ZERO_TOTAL`, `INVALID_METHOD`, `OVERPAYMENT`, `IDEMPOTENCY_KEY_REUSED`.

## Client communications (Phase 6, staff)
| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | /clients/{id}/portal-users | PORTAL_MANAGE | Portal accounts of this client |
| POST | /clients/{id}/portal-users | PORTAL_MANAGE | `{email, fullName}`; creates a CLIENT-role user (PENDING) and sends the standard invite. 409 says who holds the email if it is taken (a staff account, this client, or another client) |
| POST | /clients/{id}/portal-users/{userId}/invite | PORTAL_MANAGE | Re-send the invite to a portal user who has not activated yet (202); 404 if the user is not this client's, 409 if already active |
| DELETE | /clients/{id}/portal-users/{userId} | PORTAL_MANAGE | Disables the account and revokes its sessions |
| DELETE | /clients/{id}/portal-users/{userId}?permanent=true | PORTAL_MANAGE | Deletes a portal login that was never activated (frees its email); 409 `PORTAL_USER_ACTIVE` once it has been used, 404 if not this client's |
| POST | /clients/{id}/portal-users/{userId}/erase | PORTAL_ERASE | Body `{reason}`. For a PENDING or DISABLED login that cannot be removed because records refer to it (409 `PORTAL_USER_IN_USE` for an active one: revoke first). Anonymises it (name "Erased user", email freed, sessions and links removed), unlinks it from the client and keeps the row for history. Needs a second person's approval (action `PORTAL_ERASE`): 202 while pending, 200 when approvals are off. Audit `PORTAL_LOGIN_ERASED` keeps the user id and reason, never the old name or email |
| GET | /clients/{id}/messages | CLIENT_READ | Thread; messages on matters the caller cannot read are hidden; marks client messages as seen |
| POST | /clients/{id}/messages | COMMUNICATION_SEND | `{body, matterId?}`; the matter must belong to the client and be readable by the sender; notifies the client |
| POST | /clients/{id}/messages/{messageId}/delete | MESSAGE_DELETE | Body `{reason}` (required). Deletes the message for good (Administrator, Managing Partner). The audit entry `CLIENT_MESSAGE_DELETED` keeps who deleted it, when, why, the message id, sender kind and user, sent time and matter, never the text. Messages no longer block deleting an archived client once removed |
| GET / POST | /clients/{id}/communications | CLIENT_READ / COMMUNICATION_SEND | Log of calls, meetings, emails, letters, SMS, other (`channel`, `direction`, `summary`, `occurredAt`) |

## Client portal (Phase 6, client)
Requires `PORTAL_ACCESS` (the CLIENT role only). The client is taken from the login (`client_users`), never from a parameter. Staff roles get 403 here, and portal users get 403 on every staff endpoint.
| Method | Path | Notes |
|---|---|---|
| GET | /portal/help | The firm's contact card and the lead lawyer (name, email, matter) on each of the client's open matters |
| GET / PUT | /portal-requests/contact-card | PORTAL_MANAGE. Read and edit the contact card (phone, email, address, hours, urgent note) |
| GET | /portal/signature-requests | Documents the firm asked the client to accept online (newest pending first) |
| GET | /portal/signature-requests/{id}/document | The exact version that was sent, whatever the document says today |
| POST | /portal/signature-requests/{id}/sign | `{typedName (3+ chars), confirm: true}`. Records name, time, IP, user agent and the version checksum; 409 `DOCUMENT_CHANGED` if the stored version no longer matches. A simple online acceptance, not a qualified electronic signature |
| POST | /portal/signature-requests/{id}/decline | `{reason}` |
| GET / POST | /clients/{clientId}/signature-requests | Staff: list (CLIENT_READ) and ask (PORTAL_MANAGE; the document must already be shared with the client and the matter writable). 409 if one is pending for that document |
| GET | /clients/{clientId}/signature-requests/candidates | Documents that can be sent for acceptance |
| POST | /clients/{clientId}/signature-requests/{id}/cancel | Withdraw a pending request |
| GET | /portal/feedback/pending | Closed matters the client has not yet answered the survey for |
| POST | /portal/matters/{id}/feedback, /portal/matters/{id}/feedback/skip | `{rating 1-5, comment?}` or skip; once per matter (409 afterwards); only the client's own closed matters |
| GET | /portal-requests/feedback | PORTAL_MANAGE. Average rating, answered/skipped counts and recent comments, limited to matters the caller may read |
| GET | /portal/funds | Money the firm holds for the client: `{balance, entries[{date, label, amount (negative = paid out), balanceAfter, reference}]}`, newest first. Labels are the system's own wording; the description staff typed on the entry is never sent to the client |
| GET | /portal/slots | Open appointment times (at least 2 hours ahead). The lawyer is named only when they work on one of the client's matters |
| POST | /portal/slots/{id}/book | `{topic, note?, matterId?}`. Books the time at once: a confirmed appointment on the portal and on the lawyer's calendar. 409 `SLOT_TAKEN` if someone else got it first, 429 `TOO_MANY_UPCOMING` after 5 upcoming appointments |
| POST | /portal/appointments/{id}/cancel | The client gives a booked appointment back, at least 24 hours before (409 `TOO_LATE` otherwise); the time opens again |
| GET / POST | /portal-requests/slots | PORTAL_MANAGE. Publish back-to-back times for one day `{date, from, to, minutes (15/30/45/60/90), location?}` (Kigali time, at most 16 at once, 409 `SLOT_OVERLAP`); list the upcoming ones (`mine=false` for everyone's) |
| POST | /portal-requests/slots/{id}/cancel | The owner (or an administrator) takes a time away. A booked one needs `{reason}`: the visit is cancelled and the client is told |
| GET | /portal/me | Client name and reference |
| GET | /portal/matters | Reference, title, status, category, opened date, lead lawyer only (no notes, parties, timeline) |
| GET | /portal/matters/{id}/progress | What the firm has told the client about their own matter: published updates plus plain status events ("Your matter is now: Active"), newest first. No internal timeline, notes or status reasons. 404 for a matter that is not theirs |
| GET / POST | /matters/{id}/client-updates | Staff (MATTER_READ / MATTER_WRITE with access to the matter). `{title, body?}` is what the client will read |
| POST | /matters/{id}/client-updates/{updateId}/retract | Takes an update out of the client's view; the row is kept. Audited as CLIENT_UPDATE_PUBLISHED / CLIENT_UPDATE_RETRACTED without the text |
| GET | /portal/documents | Only `shared_with_client`, ACTIVE, not HIGHLY_CONFIDENTIAL, belonging to the client or the client's matters |
| GET | /portal/documents/{id}/download | Same filter, else 404; logged in the document access log |
| GET | /portal/invoices/{id}/pdf | The client's own issued invoice as a PDF (404 for a draft or anyone else's). Audited as PORTAL_INVOICE_DOWNLOADED |
| GET | /portal/statement.pdf?from=&to= | Account statement PDF: invoices issued in the period (default last 12 months, at most 10 years), what was paid and what is owed. Audited as PORTAL_STATEMENT_DOWNLOADED |
| GET | /portal/invoices | ISSUED, PARTIALLY_PAID and PAID invoices only, with lines and balance (no drafts, no void) |
| POST | /portal/uploads | Multipart `file`, optional `matterId` (must be the client's), optional `note`. Same file checks as staff uploads. Held for review, not yet a document. At most 20 pending (429 `TOO_MANY_PENDING`) |
| GET | /portal/document-requests | Documents the firm asked this client for that are still open or waiting for review. Send a file for one with `requestId` on POST /portal/uploads (404 for someone else's request, 409 `NOT_OPEN` if a file is already waiting) |
| GET / POST | /clients/{id}/document-requests | PORTAL_MANAGE. `{title, description?, dueDate?, matterId?}`. Status OPEN, then SUBMITTED when the client uploads, FULFILLED when staff accept the file, back to OPEN if staff reject it |
| POST | /clients/{id}/document-requests/{requestId}/cancel | Closes a request that is open or submitted (409 `NOT_OPEN` otherwise) |
| GET | /portal/uploads | The client's own uploads with status PENDING, ACCEPTED or REJECTED and the reviewer's reason |
| POST / GET | /portal/appointments | `{preferredStart (future), durationMinutes 15-240, topic, note?, matterId?}`; lists the client's own requests. At most 10 pending |
| GET / POST | /portal/contact | The client's current details and pending change; POST sends new phone, email, address or city for review (one pending at a time, 409 otherwise) |
| POST | /portal/contact/withdraw | Withdraws the pending change |
| GET | /portal-requests/contact-changes | Staff queue of pending changes (PORTAL_MANAGE) |
| POST | /portal-requests/contact-changes/{id}/accept, /reject | Accept updates the client record; reject needs a reason the client sees. Audit stores field names only |
| GET / POST | /portal/messages | The client's thread; posting to a matter requires it to be theirs; notifies the matter's lawyers |
| POST | /portal/messages/{id}/attachments | Multipart `file` on a message the client wrote (max 5 per message; same type, size and virus checks as any upload) |
| GET | /portal/messages/attachments/{id} | Downloads a file on a message in the client's own thread |
| POST / GET | /clients/{clientId}/messages/{id}/attachments, /clients/{clientId}/messages/attachments/{id} | Staff side: attach to a message you wrote (COMMUNICATION_SEND, matter writable); download (CLIENT_READ, matter readable). Message lists include `attachments` |

Other change: malformed JSON, missing parameters/parts and wrongly typed values now return 400 `BAD_REQUEST` instead of 500.

## Reports (Phase 7)
Firm-wide, read-only aggregates from live data; never returns notes, documents or message text. Each report also has a `.csv` form (attachment, formula-safe: cells starting with `= + - @` are prefixed with a quote); exports are audit-logged.
| Method | Path | Permission | Content |
|---|---|---|---|
| GET | /reports/operations (.csv) | REPORT_OPERATIONS | Opened/closed per month (12), by status, open matters by age, open workload per lawyer |
| GET | /reports/finance (.csv) | REPORT_FINANCE | Invoiced vs collected per month, receivables ageing, top outstanding clients, unbilled work (RWF) |
| GET | /reports/staff (.csv) | REPORT_STAFF | Billable and non-billable hours per person, last 3 months (hours x 100) |

## Consent and data-subject requests (Phase 7)
| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | /clients/{id}/consent | CLIENT_READ | `current` position per purpose (latest entry) and full `history` |
| POST | /clients/{id}/consent | CLIENT_WRITE | `{purpose, granted, method, notes?}`; purposes SERVICE_DELIVERY, MARKETING, THIRD_PARTY_SHARING, CROSS_BORDER_TRANSFER, PORTAL_COMMUNICATION. Append-only: withdrawing is a new entry |
| GET / POST | /clients/{id}/data-requests | CLIENT_READ / CLIENT_WRITE | Types ACCESS, CORRECTION, ERASURE, OBJECTION, PORTABILITY; due date is 30 days after opening (confirm the legal period with counsel) |
| GET | /privacy/data-requests?status= | PRIVACY_MANAGE | Queue, oldest due first, with `overdue` |
| POST | /privacy/data-requests/{id}/decision | PRIVACY_MANAGE | `{fulfilled, notes}`; decided once; recording a decision does not itself delete or export data |

## Client requests (Phase 9, staff)
Requires `PORTAL_MANAGE`. Requests tied to a matter are visible only to staff who can read that matter; accepting or confirming needs write access to it. A decision is final (409 afterwards).

| Method | Path | Notes |
|---|---|---|
| GET | /portal-requests/uploads?status= | Default PENDING |
| POST | /portal-requests/uploads/{id}/accept | `{title?, matterId?, categoryId?, confidentiality?, sharedWithClient?}`. Creates a normal document (default GENERAL, shared with the client) |
| POST | /portal-requests/uploads/{id}/reject | `{reason}`. The stored file is deleted |
| GET | /portal-requests/appointments?status= | Default PENDING |
| POST | /portal-requests/appointments/{id}/confirm | `{startsAt?, durationMinutes?, location?, responseNote?, attendeeIds?}`. Creates an APPOINTMENT calendar event |
| POST | /portal-requests/appointments/{id}/decline | `{reason}` |

## Quarantine (SETTINGS_MANAGE)
| Method | Path | Notes |
|---|---|---|
| GET | /document-quarantine | Quarantined versions: versionId, documentId, title, versionNo, filename, signature, quarantinedAt |
| POST | /document-quarantine/rescan | Scan the next batch now -> `{scanned,quarantined,failed}` |
| GET | /admin/status | SETTINGS_MANAGE | `{overall, checks[{key, name, state, detail}]}`. State is OK, WARN, DOWN or OFF (not in use). Checks: database, virus scanner, document disk space, email, Office preview converter (OFF when not set up, WARN when it does not answer), quarantined files. No client data |
| GET | /admin/email | SETTINGS_MANAGE | How email is set up: `{mode: SMTP|DEV_LOG|OFF, detail}`. Names the server and sender, never the password |
| POST | /admin/email/test | SETTINGS_MANAGE | `{to}`. Sends one test message now -> `{delivered, detail}`; on failure `detail` is the mail server's reason with a hint (for example a Gmail App Password is needed). Audited as `EMAIL_TEST_SENT` without the address |
| POST | /document-quarantine/{versionId}/release | Body `{reason}` (required) |

Downloading or previewing a quarantined version returns 423 `FILE_QUARANTINED`.

## Leave
| Method | Path | Permission | Notes |
|---|---|---|---|
| GET | /leave/types | LEAVE_REQUEST | Leave types with yearly working-day allowances |
| PUT | /leave/types/{code} | SETTINGS_MANAGE | `{annualDays,active}`; null days = not limited |
| GET | /leave/balance?year= | LEAVE_REQUEST | Per type: entitlement, used, pending, remaining |
| GET | /leave/requests/mine | LEAVE_REQUEST | |
| POST | /leave/requests | LEAVE_REQUEST | `{type,startDate,endDate,reason?}` -> 201. 400 INSUFFICIENT_BALANCE / SPANS_YEARS / NO_WORKING_DAYS; 409 LEAVE_OVERLAP |
| POST | /leave/requests/{id}/cancel | LEAVE_REQUEST | Own pending request, or approved leave not yet started |
| GET | /leave/requests?status= | LEAVE_APPROVE | Everyone's requests |
| POST | /leave/requests/{id}/approve \| reject | LEAVE_APPROVE | Body `{note}`; a note is required to reject. Nobody decides their own request (403 OWN_REQUEST) |
