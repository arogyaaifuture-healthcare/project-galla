# Performance and load: what is known, what is not

**Honest status:** the app has never been load-tested. The numbers "100, 1000, 5000 users at a time" are targets, not measurements. This page says what was done, what to measure, and which settings the owner of the servers controls (they were left alone on purpose, because deployment is handled by your own CI/CD).

## Done in code
- Screens that refresh themselves (orders, kitchen board, ready counts, delivery board, bill-pending bar, day-close banner) no longer ask the server while the browser tab is hidden, refresh straight away when the person returns, and spread their calls by +/-10% so counters do not all call in the same second. (`frontend/src/lib/poll.ts`)
- Pages load on first use instead of in one large file (PR #105).
- The new-orders bell, the kitchen board and the online-orders inbox keep their own timers on purpose: they must keep working in a background tab.

## One counter's load (from the code)
A counter screen polls about 4 requests every 15 s (open orders, bills waiting, kitchen board, tables) plus ready/online counts and sales about once a minute: roughly 0.3 to 0.5 requests per second per open counter. So 100 counters is about 30-50 requests/s, 1000 about 300-500/s, 5000 about 1500-2500/s.

## What decides the real limit (not measured)
1. **Database connections:** the pool default is 10 (`DB_POOL`). With hundreds of requests per second each holding a connection for some milliseconds, 10 can be too few. Raise `DB_POOL` (for example 30) and make sure Postgres `max_connections` allows it. This is a server setting, not code.
2. **Server size:** one small EC2 instance will not carry 5000 counters. Measure, then size up or run two copies behind the load balancer (the app keeps no sign-in state in memory; check the 3-second rider-location limit and other in-memory limits if you add copies).
3. **Postgres size and indexes:** the main tables have indexes for the polled queries (orders by outlet/status, bills by outlet/date, kitchen items). Reports over long periods have not been tested with millions of rows.
4. **Cloudflare:** static pages are cached there; `/api` calls are not.

## How to measure (do this on a staging copy)
Quickest: `node tools/loadtest/burst.mjs` sends 10,000 requests with no install; see `tools/loadtest/README.md`. The k6 route below is for a longer, counter-like test.


`k6 run -e BASE=... -e EMAIL=... -e PASSWORD=... -e OUTLET=... -e VUS=100 tools/loadtest/k6-counter.js`, then 1000, then 5000. Watch error rate, p95 latency, DB connections in use (`/actuator/prometheus` shows Hikari), CPU. Send me the numbers and I will fix the first bottleneck found.

## Not done
- No server-side cache for the polled lists, no push (WebSocket/SSE) to replace polling. Push is the real answer for 5000 counters; it is a design change, not a quick fix.

## Backend round 1 (2026-12-17)

What was checked by reading the code (the backend cannot be load-tested from the build environment, so none of this is a measured result):
- **Indexes (V032):** the orders list and reports filter by outlet + date/created time, opening an order reads KOTs by `order_id`, the kitchen board reads SENT KOTs per outlet, and the activity log reads the newest rows per restaurant. None had an index. Added five; applied and checked on a local Postgres 16.
- **Two lookups before every signed-in request:** "is this user still active" and "is the subscription valid" each hit the database, and mutating calls checked the subscription a third time. `RequestAccessCache` can reuse those answers for a few seconds.
  - **Off by default**, so behaviour is unchanged. To switch on, set the server environment variable `GALLA_ACCESS_CACHE_SECONDS` (for example `5`; capped at 60). Cost: a user you disable, or a subscription that just ended, is noticed within that many seconds instead of at once. Not applied by this PR; it is your decision and your server setting.
- **Looked at and found fine:** background jobs claim rows with `FOR UPDATE SKIP LOCKED` (safe with more than one server); no HTTP call is made inside a database transaction; the public-endpoint rate limiters evict old entries and read the real client IP from `CF-Connecting-IP`; quantities and amounts are validated (422); updates by id are preceded by tenant-scoped lookups.
- **Not done:** push updates (SSE/WebSocket) instead of polling, caching `/catalog/pos` server-side, `pg_trgm` index for customer/ingredient search (needs an extension), and any measurement. `DB_POOL` (default 10) and the instance size remain the real ceiling; raise `DB_POOL` together with Postgres `max_connections`.
