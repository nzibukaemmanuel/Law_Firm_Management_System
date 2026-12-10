# UI/UX Guidelines
Palette: Midnight Navy `#142C43`, Slate Blue `#244C65`, Warm Gold `#C3A36A` (use `#8F7338` for gold text on white to keep AA contrast), Soft Gray `#F5F6F8`, White.
Typography: serif display (Source Serif 4) for headlines, Inter for UI.
Tokens live in `frontend/src/styles.css` (`@theme`). Primitives: `lx-card`, `lx-btn(-primary|-accent|-ghost)`, `lx-input`, `lx-label`, `lx-badge(-ok|-bad|-neutral)`.
Principles: clear hierarchy, consistent spacing, visible focus ring (gold), WCAG 2.2 AA, skeleton loading, helpful empty states, confirm destructive actions. Tables, modals, dropdowns and navigation components are added as the first screens need them (Phase 2).