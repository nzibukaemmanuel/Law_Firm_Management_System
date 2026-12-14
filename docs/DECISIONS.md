# Decisions

Decisions made by the product owner. Each one lists what it changes in the system.
Items under "Still open" need an answer from the firm before work starts.

## Decided on 14 December 2026

| Area | Decision | Effect on the system |
|---|---|---|
| Messaging | Email through SMTP; SMS through Africa's Talking | Replace the development logging sender with real senders chosen by configuration. Credentials only in `.env`. |
| MFA | Enforced for privileged roles (administrator, managing partner); optional for other staff | Authenticator-app (TOTP) enrolment and login step; recovery codes. |
| Conflict check | Mandatory before a matter opens; a partner may override with a reason | Matter creation requires a recorded check; overrides are audited. |
| Mobile app | Staff app first, built with Ionic/Capacitor | Calendar, tasks, matters, time entry. Client mobile access stays on the portal. |
| Invoice tax | 18% VAT per invoice, rate configurable; EBM receipt integration deferred | Number format changes from `INV-YYYY-NNNNN` to `LEX-YYYY-NNNN`. Already-issued invoices keep their number. |
| Data requests | 30-day response period stays a configurable placeholder | No change. No automatic deletion until the firm sets retention periods. |
| Client portal | Clients may upload documents, request appointments and use optional MFA | Uploads go to a staff review queue; appointment requests are confirmed by staff; portal MFA uses the same TOTP mechanism. |

## Still open

- Production object-storage provider and region
- Withholding tax, refund and credit-note policy, client trust-money handling, Mobile Money provider
- Retention periods for each record type (counsel to confirm)
- Reminder lead times and whether the calendar is visible firm-wide
- Scope of approval workflows, leave management and report scheduling
- Transparent or light-background logo
- Penetration test, TLS and domain, monitoring accounts

Added later: virus scanning with ClamAV (not a firm decision, a security control; see AUTHENTICATION_AND_SECURITY.md).

## Implementation order

1. Invoice number format (done)
2. Mandatory conflict check with partner override (done)
3. Real email and SMS senders (done; needs the firm's SMTP and Africa's Talking accounts)
4. TOTP MFA (done for staff roles that must use it; portal users can opt in)
5. Portal uploads and appointment requests (done; portal MFA is the opt-in from step 4)
6. Staff mobile app (first version built in Phase 11; see IMPLEMENTATION_PROGRESS)

## Leave management (Phase 15) - assumptions to confirm
- Working days are Monday to Friday; **public holidays are not subtracted yet**.
- Starting allowances (editable by an administrator via the API): annual 18, maternity 70, paternity 4, compassionate 5 working days per year; sick and unpaid not limited. These figures are placeholders and must be confirmed against Rwandan labour law and the firm's policy.
- Approvers are Administrator and Managing Partner. A request stays inside one calendar year. No carry-over of unused days.
