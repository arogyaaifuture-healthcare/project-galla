# Load tests

## 1. Ten thousand requests, one command (`burst.mjs`)
Needs Node 18 or newer and nothing else (no install, no k6). It only **reads**: it never creates, changes or deletes data.

**Check the tool first** (starts a fake server on your own machine, takes about 3 seconds):

    node tools/loadtest/burst.mjs --selftest

**Real run against a staging copy** (signed-in counter screens: open orders, billed orders, kitchen board, tables, daily sales, menu):

    BASE=https://staging.example/api/v1 EMAIL=owner@example.com PASSWORD='...' OUTLET=<outlet-id> ALLOW_REMOTE=1 \
      node tools/loadtest/burst.mjs

**The public front door only** (no sign-in; tests the proxy, rate limits and the server's basic speed):

    BASE=https://staging.example/api/v1 MODE=public ALLOW_REMOTE=1 node tools/loadtest/burst.mjs

Settings: `TOTAL` (default 10000), `CONCURRENCY` (100 requests at a time), `TIMEOUT_MS` (15000), `MAX_ERROR_RATE` (0.01), `MAX_P95_MS` (800), `ROLE` (OWNER), `OUT` (result file, default `loadtest-result.json`). Each can also be written `--total=5000`.

Start small and go up: `TOTAL=1000 CONCURRENCY=20`, then `TOTAL=10000 CONCURRENCY=100`, then `CONCURRENCY=300`.

### Reading the answer
- **Requests/second** is how much the server carried. One open counter screen asks for about 0.3 to 0.5 requests a second (see `docs/PERFORMANCE.md`), so 300 requests/second is roughly 600 to 1000 counters.
- **95%** is the time that 19 of 20 requests beat. The target is under 800 ms.
- **Rate limited 429** means the server (or Cloudflare) refused some requests to protect itself. That is correct behaviour for a flood from one address, but it also means the test is measuring the limiter, not the app. Run from more than one machine, or ask Cloudflare to allow your address during the test.
- **Server/network** errors (5xx, timeouts) are the real failures. If they appear, send me the result file and, from the same minutes, the server's CPU and the database connections in use (`/actuator/prometheus`, search for `hikaricp_connections_active`). The usual first limit is the database pool (`DB_POOL`, default 10).

### Safety
- Use a **staging copy**, never a live restaurant during service hours. The script refuses any address except your own machine unless you set `ALLOW_REMOTE=1`.
- 10,000 requests from one computer can look like an attack to Cloudflare and AWS. It is your own system, but do not be surprised by blocks.
- The sign-in is done once; a wrong password or too many attempts can lock the account for a while.

## 2. Counter simulation over minutes (`k6-counter.js`)
For a longer, slower test that behaves like real counters (each simulated counter asks every 15 seconds). Needs k6. See the first lines of the file and `docs/PERFORMANCE.md`.
