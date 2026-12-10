# UI/UX Guidelines
Palette: Midnight Navy `#142C43`, Slate Blue `#244C65`, Warm Gold `#C3A36A` (use `#8F7338` for gold text on white to keep AA contrast), Soft Gray `#F5F6F8`, White.
Typography: serif display (Source Serif 4) for headlines, Inter for UI.
Tokens live in `frontend/src/styles.css` (`@theme`). Primitives: `lx-card`, `lx-btn(-primary|-accent|-ghost)`, `lx-input`, `lx-label`, `lx-badge(-ok|-bad|-neutral)`.
Principles: clear hierarchy, consistent spacing, visible focus ring (gold), WCAG 2.2 AA, skeleton loading, helpful empty states, confirm destructive actions. Tables, modals, dropdowns and navigation components are added as the first screens need them (Phase 2).
## Logo
The supplied logo (`frontend/public/brand/lexora-logo.png`: scales of justice and column mark, LEXORA wordmark, tagline "Manage with clarity. Practice with confidence.") is shown on the sign-in screens. Rules: keep clear space around it, never recolor or stretch it, keep it on its own dark panel. **Known issue:** the supplied file has a black background and dark-navy lettering, so contrast is low; a transparent PNG/SVG in a light and a dark variant is needed before the shell header, favicon and print/email templates can use it.
Phase 3 screens follow the same primitives; confidentiality badges and access states (read-only, no access) must always be visible, not hidden.
