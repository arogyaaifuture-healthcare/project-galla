# Galla
Restaurant billing: billing, KOT, UPI QR, offline mode, WhatsApp bills, inventory, GST registers, reports, loyalty.
- `docs/TECHNICAL_PLAN.md` — the full plan (v1.4); build phase by phase (Section 16, Section 30.10)
- `backend/` — Spring Boot API + Flyway migrations V001–V017 (**compiled and tested only by CI; not yet run by the author**)
- `frontend/` — React + TypeScript PWA (3D only on login/landing, with a low-power fallback)
- `tools/` — database test suites and Python/JS reference specs
- Run all: `docker compose up --build`
## Status
Status (PR #2): identity, sessions, staff, restaurant details, menu, activity log, 30-day trial and UPI-QR subscriptions, platform console (incl. 2FA, support access, team), email reminders. Billing core (tax profiles, ordering/KOT, BillCalculator, payments) is not built yet. CI: backend tests + ArchUnit + 94% coverage (gate 85%), frontend tests, 848 DB cases, OpenAPI drift check, real-browser e2e.
