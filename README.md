# Galla

Restaurant billing for India: billing, KOT, UPI QR, offline mode, WhatsApp bills, inventory, GST registers, reports, loyalty.
Built phase by phase from [`docs/TECHNICAL_PLAN.md`](docs/TECHNICAL_PLAN.md).

| Folder | What it is |
|---|---|
| `backend/` | Spring Boot 3.5 / Java 21 API, Flyway migrations, JDBC (no JPA) |
| `frontend/` | React + TypeScript web app (3D only on the login page, with a reduced-motion fallback) |
| `e2e/` | Playwright end-to-end run against the real API and a real database |
| `tools/` | Database test suites, reference calculators, OpenAPI → TypeScript generator |
| `docs/` | The plan, and the committed API contract `openapi.json` |

---

## Run it on your computer

You need **one** of the two paths below. Path A is the shortest.

### Path A — Docker (recommended, about 5 minutes the first time)

Needs: **Docker Desktop** (or Docker Engine + the Compose plugin). Nothing else.

```bash
git clone https://github.com/arogyaaifuture-healthcare/project-galla.git
cd project-galla
docker compose up --build
```

The first build downloads Maven and npm packages, so give it a few minutes. When the log shows the API healthy, open:

| What | Where |
|---|---|
| The app | <http://localhost:5173> |
| API health | <http://localhost:8080/actuator/health> (should say `UP`) |

**Sign in with the demo restaurant** (created automatically in this local setup only):

| Who | Email | Password |
|---|---|---|
| Restaurant owner (30-day free trial) | `owner@demo.galla.local` | `demo-password-1` |
| Galla super admin (platform console) | `admin@galla.local` | `local-admin-password-1` |

For the super admin, use the link **"Galla owner? Platform sign-in"** under the normal sign-in form.

Stop with `Ctrl+C`; remove everything including the database with `docker compose down -v`.

> The secrets in `docker-compose.yml` are for local use only. Never reuse them anywhere real.

### Path B — run the pieces yourself (for working on the code)

Needs: **Java 21**, **Maven 3.9+**, **Node 22**, and **PostgreSQL 16** (the quickest way is the one-liner below, which needs Docker).

1. **Database**

   ```bash
   docker run -d --name galla-db -p 5432:5432 \
     -e POSTGRES_DB=galla -e POSTGRES_USER=galla -e POSTGRES_PASSWORD=galla postgres:16
   ```

   (Already have Postgres? Create a database `galla` and a user `galla` / password `galla`, or set `DB_URL`, `DB_USER`, `DB_PASSWORD`.)

2. **API** — in one terminal (tables are created automatically on start):

   ```bash
   cd backend
   export SPRING_PROFILES_ACTIVE=dev          # adds the demo restaurant
   export GALLA_JWT_SECRET=local-dev-tenant-secret-local-dev-tenant-secret
   export GALLA_PLATFORM_JWT_SECRET=local-dev-platform-secret-local-dev-platform-secret
   export GALLA_TOTP_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=
   export GALLA_COOKIE_SECURE=false           # required on http://localhost
   export GALLA_BOOTSTRAP_ADMIN_EMAIL=admin@galla.local
   export GALLA_BOOTSTRAP_ADMIN_PASSWORD=local-admin-password-1
   mvn spring-boot:run
   ```

   Windows PowerShell: use `$env:NAME="value"` instead of `export NAME=value`.

3. **Web app** — in a second terminal:

   ```bash
   cd frontend
   npm ci
   npm run dev
   ```

   Open <http://localhost:5173>. The dev server forwards `/api` to the API on port 8080.

Sign in with the same demo accounts as in Path A.

---

## Try these things

1. Sign in as the demo owner. Add a menu category and item (Menu), add staff (Staff), edit restaurant details (Settings).
2. **Subscription** → choose Monthly or Yearly → *Pay now*. A QR code and a UPI link are shown for the amount. Do step 3 first, otherwise the page says payments are not set up yet.
3. Sign in as the super admin → **Settings** → enter your UPI ID (e.g. `yourname@okbank`) and payee name, then **Plans** → set the monthly and yearly price (a price of 0 means “not set”). The restaurant's QR now pays you.
4. As the restaurant, enter any 12-digit reference after "paying", then as the super admin open **Payments** and *Confirm*. The restaurant's plan becomes active.
5. Super admin → **Restaurants** → *Onboard restaurant*. You get a temporary password once; the owner must change it at first sign-in. *Manage* on a restaurant opens its staff, plan and subscription actions.
   Money received outside UPI: super admin → **Invoices** → *Record payment*.
6. Restaurant → **Help** → raise a ticket; super admin → **Tickets** → reply (internal notes stay hidden from the restaurant). **Feedback** shows ratings. (**Support** is the separate, view-only look into a restaurant that allowed access under Settings.)
7. Super admin → **Security** → turn on two-factor sign-in (any authenticator app) and save the recovery codes.

**Emails** (trial reminders, welcome, payment confirmations): with no mail server configured they are written to the API log instead of being sent. To send real mail set `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, and `GALLA_MAIL_FROM`.

---

## Run the tests

| What | Command | Needs |
|---|---|---|
| Frontend unit tests + coverage gate | `cd frontend && npm ci && npm run coverage` | Node 22 |
| Frontend type check and lint | `cd frontend && npx tsc -b && npm run lint` | Node 22 |
| Backend tests (API, database, architecture rules, 85 % coverage gate) | `cd backend && mvn verify` | Java 21, Maven, **Docker running** (tests start a throw-away PostgreSQL) |
| Regenerate the API contract after changing endpoints | `cd backend && mvn test -Dtest=OpenApiContractTest -Dgalla.openapi.write=true`, then `cd tools/gen-api && npm ci && npm run gen` | Java, Node |
| End-to-end in a real browser | see `.github/workflows/ci.yml`, job `e2e` (builds the API jar, starts it with Postgres, runs `node e2e/run.mjs`) | Java, Node, Postgres, Playwright |

All of the above run automatically on every pull request (`.github/workflows/ci.yml`).

## Troubleshooting

| Symptom | Fix |
|---|---|
| `docker compose up` fails with `429` or a download error during the build | The package registry rate-limited you. The build already retries; run the command again after a minute. |
| Port `5432`, `8080` or `5173` already in use | Stop the other program, or change the left-hand port in `docker-compose.yml`. |
| Signing in works but you are logged out on refresh | `GALLA_COOKIE_SECURE` must be `false` on plain `http://localhost` (it is, in the compose file). |
| API refuses to start: missing secret | Set `GALLA_JWT_SECRET`, `GALLA_PLATFORM_JWT_SECRET` (32+ characters) and `GALLA_TOTP_KEY` (base64 of 32 bytes). |
| Backend tests fail to start a database | Docker must be running; the tests use Testcontainers. |
| Want a clean slate | `docker compose down -v` (Docker path) or drop and recreate the `galla` database (Path B). |

## Status

See the pull-request history for what has landed. Phase 0 (foundations) and Phase 1S (accounts, subscription, platform console, support) are covered by automated tests; the Phase 1 billing core (tax, orders/KOT, bill calculation, payments, POS screens) is being built next.

Not verifiable in automated tests, and so checked by hand: scanning the UPI QR with a real UPI app, the 3D hero on a real GPU, sending through a real SMTP provider.
