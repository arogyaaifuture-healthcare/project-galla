# Pending work and checks (kept up to date)

## Phase 0 / Phase 1 — done in code and tests
Every acceptance item in `TECHNICAL_PLAN.md` for Phase 0 and Phase 1 has a passing test in CI (backend, e2e, frontend, database, compose, python reference). SpotBugs + Checkstyle gates are on.

## Phase 0 / Phase 1 — needs a person (not testable in CI)
- Live smoke test on the deployed site: super admin emailed-code sign-in (proves SMTP), restaurant registers → super admin approves → approval email, plan selection, QR payment, super admin confirms → restaurant unlocked.
- Enter the platform UPI ID and payee name in the super admin console (Settings), then one small real UPI payment.
- Real receipt printer (browser print dialog today): model and paper width, check the layout.
- WhatsApp bill sending (Phase 2W, not built).
- Slow tab switching on the live site: measure `/api/v1/...` time in the browser Network tab and note the AWS region (Mumbai `ap-south-1` is closest to India).
- Deployment docs still describe Oracle; production runs on AWS + Cloudflare (docs untouched on purpose).

## Decisions taken
- Yearly plan price ₹4,999 is a placeholder; edit under Plans in the console.
- Landing page marks not-yet-built features (offline, WhatsApp, inventory, reports) as "Soon".
- Phase 2 is delivered in slices, one PR each, never touching workflow/deploy files.

## Phase 2 (plan section "Phase 2 — Printing, UPI, reports, day close")
Order of the plan's task list, with status:
1. `PrintDocument` + HTML renderer + ESC/POS encoder (golden tests) — not started
2. printers/agents settings, print agent app, KOT auto-print — not started (needs real hardware to accept)
3. payment accounts (own UPI ID / QR upload) + UPI manual QR — partly there (platform QR for subscriptions); restaurant guest UPI returns `UPI_NOT_ENABLED`
4. reports (daily, items, payments, discounts, voids, hourly, CSV) — **next**
5. day close wizard + `day_closings` + reopen — after reports
6. notification outbox + EOD email — outbox exists; EOD email after day close
7. kitchen view S8 — not started
8. Stream D: legal & invoice fields, HSN, `inrGroup`, `en`/`hi` — not started
Also in the plan but outside Phase 2: Phase 1B (everyday billing, BX01–BX91, E2E 34–44), 2R registers, 2O offline, 2W WhatsApp.
