# UI/UX Guidelines
Palette: Midnight Navy `#142C43`, Slate Blue `#244C65`, Warm Gold `#C3A36A` (use `#8F7338` for gold text on white to keep AA contrast), Soft Gray `#F5F6F8`, White.
Typography: serif display (Source Serif 4) for headlines, Inter for UI.
Tokens live in `frontend/src/styles.css` (`@theme`). Primitives: `lx-card`, `lx-btn(-primary|-accent|-ghost)`, `lx-input`, `lx-label`, `lx-badge(-ok|-bad|-neutral)`.
Principles: clear hierarchy, consistent spacing, visible focus ring (gold), WCAG 2.2 AA, skeleton loading, helpful empty states, confirm destructive actions. Tables, modals, dropdowns and navigation components are added as the first screens need them (Phase 2).
## Logo
The official mark is the navy-and-gold shield with the scales of justice (`frontend/public/brand/lexora-shield.png`), shown with the name LEXORA, the descriptor "Law Firm Management System" and the line "Manage with clarity. Practice with confidence.". It is drawn by the `lx-logo` component (`core/ui/logo.ts`), which sets the words as real text so they stay sharp at every size and are read by screen readers as one label. Use the component, not a picture of the words.
- `full`: shield, name, descriptor and tagline. Use it where there is room and the tagline is not already on the page.
- `compact`: shield, name and descriptor. Sign-in screens (large beside the headline, medium on phones) and the menu header (small).
- `icon`: the shield alone. The collapsed menu, favicon (`favicon.ico`, `favicon.png`) and home-screen icon (`brand/apple-touch-icon.png`, white background).
Rules: keep clear space around it, never recolour or stretch it, and put it on white or the soft grey, not on the navy panel (the navy half of the shield disappears there).

Phase 3 screens follow the same primitives; confidentiality badges and access states (read-only, no access) must always be visible, not hidden.

## Dashboard charts (Phase 3)
Charts are horizontal SVG bars in a single brand hue (Slate Blue), one chart per question, with the value written at the end of every bar, a gold highlight on hover/focus and a "View as table" toggle so no information depends on colour or sight. No dual axes and no multi-colour series. Sections a role may not see are removed, not greyed out.

## Screens (Phase 3)
Dashboard, Clients (list, detail, create/edit, Excel import), Conflict checks, Matters (list, create, detail with overview, parties, lawyers, timeline, documents, activity tabs) and Documents. Duplicate warnings list the matching clients and require an explicit "Save anyway".

## Calendar, tasks and notifications (Phase 4)
Calendar is a month list grouped by day (accessible, works on small screens) with type filter and an event dialog for rescheduling, cancelling and completing; reasons are mandatory for reschedule/cancel. Tasks are a filterable table (assigned to me, created by me, everything visible, overdue only) with a detail dialog for status and comments. The header bell shows the unread count, refreshes every minute and marks items read on click. The dashboard shows "My tasks" and "Next 7 days".

## Billing (Phase 5)
One Billing page: summary cards (finance roles), invoice table filtered by status, and dialogs for invoice detail (issue, void with reason, record payment), new invoice (pick unbilled time and expenses or add a manual line), log time and add expense. Amounts use tabular figures and the "RWF 118,000" format. A payment form keeps one idempotency key per attempt, so retrying after a network failure cannot double-record.

## Client portal and communications (Phase 6)
Clients sign in with the same login and are taken straight to a simple portal: My matters (plain status and lawyer), Documents (download), Invoices (lines and balance, payment instructions), Messages (a short thread with a phone-for-urgent note). Staff see portal access, messages and a communication log on the client page, with a reminder that messages are client-visible.
Clients also have **Send a document** (a file, optional matter and note, with a status of Waiting for review, Accepted or Rejected plus the firm's reason) and **Appointments** (preferred time, length, a short topic, with a warning not to put confidential details in it). Staff handle both under **Client requests** (Practice menu): accept or reject a document, confirm or decline an appointment; rejecting and declining require a reason the client will see.

## Reports and privacy (Phase 7)
Reports show every figure as a table (readable by screen readers, no colour dependence) with a CSV download; finance values use the "RWF 118,000" format. The client page shows each consent purpose as Granted, Withdrawn or Not recorded, with history, and a form to log data-subject requests; privacy managers get a Data requests queue with overdue items highlighted.
