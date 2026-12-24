# All outlets, getting started

## All outlets (Insights → All outlets, owner only)
- Shown only when the restaurant has more than one outlet. Today, Yesterday, Last 7 / 30 days or any dates.
- Per outlet: sales (live bills, voided left out), share of the chain total, money collected, orders, unpaid bills, cancelled orders. Chain totals on top. CSV download. "Open" switches the whole app to that outlet.
- `GET /api/v1/reports/outlets-overview?from&to` (OWNER only). Uses the same summary as the daily report for each outlet, with that outlet's own business day.

## Getting started (top of Setup)
- Five steps for a new restaurant: add the menu, set tax, add tables, add staff, take a first order. Each tick comes from what is really saved. It disappears when all are done or when hidden. It shows nothing if it cannot check.

## Decisions
- **Payment on the own link** stays cash or UPI at pickup or delivery. No online payment gateway is added.
- **Staff limited to one outlet is not built.** The `user_outlets` table exists but nothing reads it, so every outlet-scoped endpoint would have to enforce it. A restriction applied only in the screens would look safe and not be. It needs its own change with a check in one central place and tests for every role.
- Not built yet: combined menu/item reports across outlets, per-outlet staff rosters.
