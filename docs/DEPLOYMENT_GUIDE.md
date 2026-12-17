# Deployment Guide

## What runs
`docker-compose.prod.yml` starts four containers on a private network: PostgreSQL 17, Redis 7, the Spring Boot API (`backend/Dockerfile`, non-root, Java 21, `prod` profile) and the web container (`frontend/Dockerfile`: nginx serving the Angular build and proxying `/api/` to the API). Only the web container publishes a port (`WEB_PORT`, default 8080). Documents live in the `documents` volume and the database in `pgdata`.

TLS is **not** terminated by this stack. Put a load balancer or reverse proxy with a valid certificate in front of the web container. HTTPS is required: the `prod` profile makes the refresh cookie `Secure`-only.

## First deployment
1. Install Docker with the Compose plugin on the server.
2. Copy `.env.prod.example` to `.env.prod` and fill in every value. Generate secrets with `openssl rand -base64 48` (JWT_SECRET) and `openssl rand -base64 32` (ENCRYPTION_KEY). Never commit `.env.prod` (it is git-ignored). Store a copy of the secrets in the firm's password manager: losing ENCRYPTION_KEY makes stored MFA seeds unreadable.
3. `docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build`
4. Wait until `docker compose ... ps` shows the backend as healthy, then run `scripts/verify-stack.sh https://your-address` (checks health, anonymous access denied, API schema hidden, security headers).
5. Sign in with `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD`, enable MFA on that account, create the real administrator accounts, then remove the bootstrap values from `.env.prod`.
6. Database migrations (Flyway) run automatically at start-up.

## Updating
Pull the new code, then `docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build`. Take a backup first (below). Migrations are forward-only; to roll back an application version after a migration ran, restore the backup taken before the update.

## Backup and restore
- `scripts/backup.sh [dir]` writes a PostgreSQL custom-format dump, a tar of the document store and a SHA-256 checksum file. Schedule it (for example nightly with cron), copy the files **off the server** and encrypt them at rest. Keep at least 30 days; the firm sets the real retention.
- `scripts/restore.sh <db-dump> <documents-tar>` checks the files are readable and match their checksums, asks you to type `RESTORE`, stops the API, recreates the database from the dump, replaces the documents and restarts.
- A backup is only proven when it has been restored. Restore into a spare environment at least quarterly and run `scripts/verify-stack.sh`. The round trip (back up, change data, restore, confirm the change is gone) was run against this stack during Phase 8.
- Not covered: point-in-time recovery. For a recovery-point target tighter than the backup interval, enable PostgreSQL WAL archiving or use a managed database with PITR.

## Health, logs and monitoring
- `GET /actuator/health/liveness` and `/readiness` (no details are shown). The containers have health checks.
- Logs go to stdout (`docker compose logs backend`). Every request carries an `X-Correlation-Id` that also appears in error responses and logs. Security events and data changes are in the `audit_log` table, readable by users with `AUDIT_READ`.
- **Inside the application:** Administration > System status shows whether the database, virus scanner, document disk space, email, the Office preview converter and quarantine are fine. Every 5 minutes the application runs the same checks and emails every administrator (anyone with the settings permission) when one goes wrong, once when it is fixed, and again every 6 hours while a problem stays. Alerts say what is wrong and where to look, never client or matter details. They need email to be set up (Administration > Email delivery), and are recorded in the audit log as `SYSTEM_ALERT` and `SYSTEM_RECOVERED`. Turn them off with `lexora.monitor.enabled=false`.
- **From outside:** an application that is down cannot email anyone, so also run `scripts/monitor.sh` every 5 minutes from cron on the server. It checks that the web page and API answer, that every container of the stack is running and that the disk is under 85% used, and tells you once when something breaks and once when it is fixed. Set `ALERT_WEBHOOK_URL` to a chat webhook (Slack, Teams, Mattermost style) to be messaged; without it the result is printed and cron mails it. Example: `*/5 * * * * cd /opt/lexora && LEXORA_URL=https://lexora.example.rw ALERT_WEBHOOK_URL=... ./scripts/monitor.sh`.
- Also watch an uptime service against `/healthz` from a different network if you can, since the server itself may be what is down. Database volume space is not visible to the application: `monitor.sh` covers the disk the server runs on.

## Go-live checklist
- [ ] HTTPS in front of the web container, certificate renewal automated
- [ ] `.env.prod` secrets generated, stored safely, not in git
- [ ] Bootstrap admin replaced, MFA on for Administrator and Managing Partner (decision pending)
- [ ] Production email provider configured (decision pending; until then reminders and invitations are not emailed)
- [ ] Object storage provider chosen or local volume backed up (decision pending)
- [ ] Backup scheduled, copied off-site, restore tested
- [ ] Retention periods and privacy notice agreed with counsel (Law 058/2021)
- [ ] Data migration dry run signed off (see DATA_MIGRATION.md)
- [ ] Penetration test or independent security review done
- [ ] Staff trained, roles and permissions reviewed

## Environment variables
See `.env.prod.example`. The API also reads `STORAGE_LOCAL_PATH`, `COOKIE_SECURE`, `CORS_ALLOWED_ORIGINS` and `FRONTEND_URL`, set by the compose file from `PUBLIC_URL`.

## Document storage
By default uploaded files live in a private folder on the server (`STORAGE_LOCAL_PATH`, a Docker volume in production). To keep them in an S3-compatible object store instead (AWS S3, MinIO, Cloudflare R2), set `STORAGE_TYPE=s3` with `S3_BUCKET`, `S3_REGION` and, for non-AWS stores, `S3_ENDPOINT` (and `S3_PATH_STYLE=true` for MinIO). Use a **private** bucket with no public access; files are served only through the API's access checks and are written with server-side encryption. Credentials come from `S3_ACCESS_KEY` / `S3_SECRET_KEY` or, if left empty, the server's IAM role. The API refuses to start when the bucket cannot be reached.

Switching does **not** copy existing files by itself. Use the built-in one-time copy (`STORAGE_MIGRATE=true`), which verifies every file by size and checksum and never deletes anything, then keep the old folder until the new store has been checked. The full steps, the bucket access policy, backups and a restore test are in [CLOUD_STORAGE.md](CLOUD_STORAGE.md).

## Local development
`docker-compose.yml` starts only PostgreSQL (host port 5433) and Redis (6380). Run the API with `./mvnw spring-boot:run` (profile `dev`) and the web app with `npx ng serve`.

Spring does not read `.env`. For a local run, create the git-ignored file `backend/config/application.yml` (Spring loads it when the API is started from the `backend` folder) with at least:

```yaml
lexora:
  security:
    jwt-secret: "<at least 32 random bytes>"
    encryption-key: "<base64 of 32 random bytes>"
  bootstrap:            # first administrator, created only when the database has no users
    admin-email: "..."
    admin-password: "..."
  dev-seed:             # optional, development only: one test account per role, random passwords
    enabled: true
    credentials-file: ../dev-credentials-local.txt
```

Without the two security values the API refuses to start ("JWT_SECRET must be set"). Never enable `dev-seed` in production; it refuses to run under the `prod` profile. Database settings can be overridden with `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`; do not hard-code passwords in `application.yml`.

## Email and SMS

Both are optional and switched on by configuration in `.env.prod`:

| Setting | Purpose |
|---|---|
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `LEXORA_MAIL_FROM` | SMTP server and the sender address. All of host and from address are needed. |
| `SMS_USERNAME`, `SMS_API_KEY`, `SMS_SENDER_ID` | Africa's Talking account. Use username `sandbox` and `SMS_BASE_URL=https://api.sandbox.africastalking.com` to test without sending real messages. |

Without `SPRING_MAIL_HOST` no email is sent, so invitations and password resets will not arrive. When it is set, every message is stored in the `email_outbox` table first. If the mail server is down or refuses it, it is retried after 1, 5, 15 and 60 minutes, then every few hours, for about a day, then marked failed. The text of a message is erased from the table as soon as it is sent or given up on. Administration > Email delivery lists messages that are retrying or failed (recipient and subject only), and the System status page turns amber when one is stuck for over an hour or has failed. A delivery failure is logged without the address or text.

### Choosing and setting up an email provider

Use an address on the firm's own domain as the sender (for example `no-reply@yourfirm.rw`), never a personal Gmail. Any SMTP service works; the usual choices are:

| Provider | `SPRING_MAIL_HOST` | Port | Username / password |
|---|---|---|---|
| Microsoft 365 | `smtp.office365.com` | 587 | the mailbox, with SMTP AUTH enabled for it by the Microsoft admin |
| Google Workspace | `smtp.gmail.com` | 587 | the mailbox, with an App Password (needs 2-step verification) |
| Amazon SES | `email-smtp.<region>.amazonaws.com` | 587 | SMTP credentials created in SES (not the AWS keys); verify the domain first |
| Brevo, Mailgun, SendGrid | the host shown in the provider's SMTP page | 587 | the SMTP login the provider gives |

Then, on the sending domain's DNS (the provider shows the exact records; without them mail lands in spam):
1. **SPF**: a TXT record that lists the provider as an allowed sender.
2. **DKIM**: the CNAME or TXT records the provider gives you, so each message is signed.
3. **DMARC**: a TXT record at `_dmarc` such as `v=DMARC1; p=none; rua=mailto:postmaster@yourfirm.rw`. Start with `p=none`, read the reports for two weeks, then move to `quarantine`.

Finally open Administration > Email delivery and send a test to an outside address (Gmail or Outlook), and check it arrives in the inbox, not in spam. SMS to staff goes only to those with a phone number, in Rwandan format, and carries no case detail.

**Texts to portal clients** are off until `SMS_CLIENT_ALERTS=true`. A client can only receive them after confirming their own phone with a code (portal > My details > Text messages) and switching a group on; staff cannot do that for them. Texts go out 07:00-20:00 Kigali time only (night alerts are held until morning, one text per group), at most `SMS_CLIENT_DAILY_CAP` per client and `SMS_DAILY_CAP` in total per day, and say only that something is waiting. Set `SMS_INBOUND_SECRET` and register `https://YOUR-API/api/v1/sms/inbound?key=THE-SECRET` as the incoming-message callback in Africa's Talking so a reply of STOP, ARRET or HAGARARA switches a client's texts off. Reminder texts (a hearing in the next 24 hours, an invoice due within 3 days, an invoice overdue up to 14 days) follow the same rules, go once per person, and need the client to have switched on Appointments or Invoices texts. Administration counts: `GET /api/v1/admin/sms`. The sender name (`SMS_SENDER_ID`) must be registered with the operators in Rwanda; until it is, messages may show a generic sender. Sender-ID registration with the network operators is the firm's task.

## Sign-in limits

Sign-in, token refresh and password-reset requests are limited per caller address (`LOGIN_LIMIT_PER_MINUTE`, default 20 a minute) and, for sign-in, per account name (`LOGIN_LIMIT_PER_ACCOUNT_PER_MINUTE`, default 10), so an attacker spreading attempts over many addresses against one account is still slowed. Counts are kept in Redis, so they are shared by every backend server and survive a restart; if Redis is unreachable they fall back to each server's memory, and System status shows "Sign-in limits" in amber.

In production every request reaches the backend through the web container, so the backend reads the caller's real address from `X-Forwarded-For`, and only when the request comes from a trusted proxy (`TRUSTED_PROXIES`, default: loopback and the private ranges, which covers the Docker network). A header sent by anyone else is ignored. **If a TLS proxy or load balancer sits in front of the web container:** add its address range to `TRUSTED_PROXIES`, and change `frontend/nginx.conf` to `proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;` and set `set_real_ip_from <that range>;` with `real_ip_header X-Forwarded-For;`, otherwise every user still looks like the proxy. Test after a change: sign in from two machines at once and see that neither is blocked by the other.

## Virus scanning

The production stack runs ClamAV (`clamav` service, internal network only) and the backend refuses to start without it (`ANTIVIRUS_HOST=clamav` is set in `docker-compose.prod.yml`). Plan for about 1.5 GB of memory for the scanner. The first start downloads the signature database and the backend waits until the scanner is healthy; signatures are kept in the `clamav-db` volume and refreshed automatically, which needs outbound internet access from that container. If the scanner is down, uploads fail with 503 until it is back.

Word, Excel and PowerPoint previews use a `converter` service (Gotenberg, which runs LibreOffice). It sits on a private network with no internet access and only the backend can reach it; it keeps nothing (the PDF is made when someone opens the preview and is not stored). Plan for about 1 GB of memory. Files over 20 MB are not previewed. If the converter is stopped, the preview shows a short message and the file can still be downloaded. To switch the preview off, set `PREVIEW_CONVERTER_URL=` (empty) in `.env.prod`. To check it by hand, upload the standard EICAR test file: it must be refused with `FILE_INFECTED`. Do not keep the EICAR file on a machine with desktop antivirus, which will quarantine it.

## Staff mobile app
1. Set `CORS_ALLOWED_ORIGINS` in `.env.prod` to include the web URL plus `https://localhost,capacitor://localhost`, then recreate the backend.
2. In `mobile/src/environments/environment.prod.ts` set `apiBase` to the firm's HTTPS API URL (plain HTTP is not supported).
3. `cd mobile && npm ci && npm run build && npx cap add android` (and/or `ios`), then `npx cap sync` and build with Android Studio / Xcode.
4. Not yet done: store signing, push notifications and an installable build have not been produced or tested on a device. See `mobile/README.md`.

## Scheduled reports

Staff can schedule the Operations, Finance or Staff report (Reports > Scheduled reports). The server produces the file at 06:00 firm time on the chosen weekday or day of the month and keeps it in the app for download; nothing is emailed. The latest 12 files of each schedule are kept. Files go to the same document storage as client documents (see "Document storage"), so back that up too. With several servers, each due run is claimed once, so a report is not produced twice.

## Sign-in recovery

While `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` are set, every start makes sure that account exists, is Active, is unlocked and holds the Administrator role. A password the person chose is kept. If it was forgotten, set `BOOTSTRAP_ADMIN_SYNC_PASSWORD=true`, restart once, sign in, then set it back to `false`. The log line "Accounts are read from the database ..." on start shows which database the backend uses; if sign-in fails for a known account, check that line first.

## One owner account

Set `BOOTSTRAP_SOLE_ADMINISTRATOR=true` (with `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD`) to make that account the only Administrator. On every start the Administrator role is removed from any other account (the removal is written to the audit log), and the Users screen refuses to give the role to anyone else. The owner still creates users and gives them any other role (Managing Partner, Lawyer, Receptionist, Accountant, and so on).

## Backup monitoring

Every successful `scripts/backup.sh` run records itself in the database. Administration > System status then shows a "Backups" row: green when the last backup is under 36 hours old, a warning after 36 hours or when none was ever recorded, and red after 72 hours. The existing status alerts apply. This only proves a backup ran on this server; copying it off the server and testing a restore are still yours to do (see the go-live checklist).
