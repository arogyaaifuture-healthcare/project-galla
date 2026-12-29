# Scaling to 10,000+ restaurants: what was checked, what was changed, what is still needed

**Honest status:** nothing here was load-tested on a real server (the build environment cannot reach one). The database part was measured on a local Postgres 16 with all 46 migrations applied. The server part is arithmetic from the code and has to be confirmed with `tools/loadtest`.

## What was checked
- Every foreign key without an index was listed (317). Most are audit columns (`created_by`) that nothing searches by; they were left alone, because every extra index slows writes.
- For the rest, the code was searched for lookups by that column. 39 were real. **Migration V046** (43 indexes in all) adds them, plus four time indexes for the background jobs that look at "the last few minutes" across all restaurants (owner alerts run every minute and read bills by void time and by creation time).
- Measured example (local Postgres, 1.5 million rows in `item_variants`, roughly 10,000 restaurants of 150 sizes each): loading one dish's sizes took **69 ms without the index and 0.03 ms with it**. The same shape applies to modifiers, bill-line taxes, order modifiers and the others.
- The polled screens (open orders, kitchen board, bills waiting, tables) already had indexes keyed by outlet, which is what makes a 10,000-restaurant table behave like a small one for each restaurant. Unchanged.
- A rough scan (not a full review) found no query without a limit or date bound on the large tables (orders, bills, payments, stock movements, customers) apart from the delivery board (active deliveries only).

## What decides whether 10,000 restaurants work: request rate, not data size
A counter screen makes about 0.3 to 0.5 requests a second (see PERFORMANCE.md). With around 1.5 screens per restaurant, 10,000 restaurants is roughly **4,500 to 7,500 requests a second at the busiest hour**, and 50,000 restaurants is five times that. A single small server cannot do this whatever the code does. The free-tier VM (908 MB RAM, no swap) is for a pilot, not for this.

## What to do, in this order (all on the server side; none needs a code change)
1. **Turn on the access cache:** `GALLA_ACCESS_CACHE_SECONDS=5`. Every signed-in request currently asks the database twice (is the user active, is the subscription valid) before doing its work. With the cache on, most requests ask zero times. Cost: a user you disable or a subscription that just ended is noticed within 5 seconds instead of at once.
2. **Database connections:** `DB_POOL` defaults to 10. Raise it to 20 to 30 on a bigger machine, and make sure Postgres `max_connections` allows (pool size x number of app copies). With more than a few app copies put PgBouncer (transaction mode) in front of Postgres.
3. **More than one app copy behind a load balancer.** The app keeps no sign-in state in memory, so this works. Known in-memory counters that become per-copy (each copy counts separately, so limits are looser, never stricter): the public rate limiters (guest orders, pairing, coupons, bill link, own-link ordering, webhook), and the live-kitchen waiting cap (60 per copy).
4. **Size:** RDS/managed Postgres with at least 2 vCPU and 8 GB RAM for 10,000 restaurants, app servers with 2 vCPU and 2 GB each. These are starting points to be checked by the load test, not measured figures.
5. **Optional, test on staging first:** `SPRING_THREADS_VIRTUAL_ENABLED=true` lets held live-kitchen requests stop using up the 200 web threads. Not recommended without a staging run.
6. **Measure:** `tools/loadtest/burst.mjs`, then `k6-counter.js` at 100, 1,000 and 5,000 virtual counters. Send me the error rate, p95 latency and `hikaricp_connections_active` and I will fix the first bottleneck it shows.

## Still not done (design changes, not quick fixes)
- Push (SSE/WebSocket) to replace polling is the real answer above a few thousand restaurants. Only the kitchen board is live today.
- No server-side cache for `/catalog/pos` and the other polled lists.
- Reports over many months for a very large restaurant were not tested; old bills and orders are never archived.
- `pg_trgm` search indexes for customers and ingredients (needs a Postgres extension).
- I did not check which tables (notification outbox, print jobs, audit log) are cleaned up over time; a retention review is still to do.
