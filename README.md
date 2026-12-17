# Galla

Restaurant billing for India: billing, KOT, UPI QR and daily reports. Offline mode, WhatsApp bills, inventory, GST registers and loyalty are planned features.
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

**Sign in**

| Who | How |
|---|---|
| Demo restaurant owner (30-day free trial; local only) | `owner@demo.galla.local` / `demo-password-1` on the normal sign-in form |
| Galla super admin | **"Galla owner? Platform sign-in"** → enter the super admin email → **Email me a code** → type the 6-digit code |

There is no fixed super admin password. The super admin is the email you configure (`GALLA_SUPER_ADMIN_EMAIL`, default `admin@galla.local`) and signs in with a one-time code.
With no mail server set up the code is **printed in the API log**: run `docker compose logs api | grep "sign-in code"` and read the line `Your Galla sign-in code is 123456`.
To get it in a real inbox, use your own email and your SMTP details (see *Receive real emails* below).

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

2. **API** — in one terminal. With no settings at all it starts in the **local** environment (tables are created automatically, demo restaurant added, no secrets needed):

   ```bash
   cd backend
   export GALLA_SUPER_ADMIN_EMAIL=you@example.com   # optional; default admin@galla.local
   mvn spring-boot:run
   ```

   Windows PowerShell: use `$env:NAME="value"` instead of `export NAME=value`.
   The sign-in code appears in this terminal as `Your Galla sign-in code is …`.

3. **Web app** — in a second terminal:

   ```bash
   cd frontend
   npm ci
   npm run dev
   ```

   Open <http://localhost:5173>. The dev server forwards `/api` to the API on port 8080.

Sign in as described above.

### Receive real emails (sign-in codes, trial reminders, payment notices)

Give the API your mail account. Example for Gmail (turn on 2-step verification, then create an *App password*):

```bash
export SPRING_MAIL_HOST=smtp.gmail.com SPRING_MAIL_PORT=587 \
       SPRING_MAIL_USERNAME=you@gmail.com SPRING_MAIL_PASSWORD=your-app-password \
       SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE=true \
       GALLA_MAIL_FROM="Galla <you@gmail.com>" GALLA_SUPER_ADMIN_EMAIL=you@gmail.com
```

With Docker, uncomment the `SPRING_MAIL_*` lines in `docker-compose.yml` instead. Any SMTP provider works (Brevo, Amazon SES, Zoho …).
If you change the super admin email later, the new address is **added** as another super admin; remove the old one in the console (**Team**).

## Environments

Hosted environments are **dev** (`dev.galla.org.in`, deployed from every merge to `main`) and **prod** (`galla.org.in`, deployed from a `v*` tag). Setup and release steps: [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

| | `local` (default) | `stage` | `prod` |
|---|---|---|---|
| Choose with | nothing (or `SPRING_PROFILES_ACTIVE=local`) | `SPRING_PROFILES_ACTIVE=stage` | `SPRING_PROFILES_ACTIVE=prod` |
| Demo restaurant | yes | no | no |
| Secrets | built-in throw-away values | **you must set them** | **you must set them** |
| Sign-in codes without SMTP | printed in the log | not printed | not printed |
| Screen badge | `LOCAL environment` | `STAGE environment` | none |

Set these for stage and prod: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `GALLA_PUBLIC_URL`, `GALLA_SUPER_ADMIN_EMAIL` and the `SPRING_MAIL_*` settings (without mail nobody can receive a sign-in code). The API **refuses to start** without `GALLA_JWT_SECRET` and `GALLA_PLATFORM_JWT_SECRET` (32+ random characters each) and `GALLA_TOTP_KEY` (base64 of 32 random bytes). Generate secrets with `openssl rand -base64 48` and, for the key, `openssl rand -base64 32`.

---

## Try these things

1. Sign in as the demo owner. Add a menu category and item (Menu), add staff (Staff), edit restaurant details (Settings).
2. **Subscription** → choose Monthly, Quarterly (when priced), or Yearly → *Pay now*. A QR code and a UPI link are shown for the amount. Do step 3 first; if payment details are added later, use *Refresh payment details*. Changing the period or plan on an existing invoice requires confirmation and voids the old invoice; a pending payment claim blocks the change. If you have already paid it, contact support instead.
3. Sign in as the super admin (emailed code) → **Settings** → enter your UPI ID (e.g. `yourname@okbank`) and payee name, then **Plans** → set the monthly and yearly price (a price of 0 means “not set”). These platform settings are separate from a restaurant's customer-payment accounts. The subscription QR pays the platform account. To change a restaurant's plan from the platform console, first resolve any unpaid invoice and review any payment claim.
4. As the restaurant, enter any 12-digit reference after "paying", then as the super admin open **Payments** and *Confirm*. The restaurant's plan becomes active.
5. Super admin → **Restaurants** → *Onboard restaurant*. You get a temporary password once; the owner must change it at first sign-in. *Manage* on a restaurant opens its staff, plan and subscription actions.
   Money received outside UPI: super admin → **Invoices** → *Record payment*.
6. Restaurant → **Help** → raise a ticket; super admin → **Tickets** → reply (internal notes stay hidden from the restaurant). **Feedback** shows ratings. (**Support** is the separate, view-only look into a restaurant that allowed access under Settings.)
7. Super admin → **Security** → turn on two-factor sign-in (any authenticator app) and save the recovery codes.

   Restaurant users can change a known password from the profile icon → **Change password**. The current password is required; changing it ends existing refresh sessions, so other devices may need to sign in again.

8. **Billing core (POS)** — sign in as the owner and do this once:
   1. **Setup** → add a tax profile (e.g. *GST 5%*), a kitchen station (e.g. *Tandoor*), an area (*Hall*) and a table (*T1*). Under **Billing settings** choose whether menu prices include tax, the round-off mode, an optional service charge, and the **cashier discount limit** (a cashier needs a manager's approval above it).
   2. **Menu tools** → give each item a tax profile and a station; add sizes (variants) and modifier groups; or import many items from CSV (a dry run shows per-row errors, and a file with any bad row is rejected whole).
   3. **Settings** → *Approval PIN* → set a 4–6 digit PIN. A manager's PIN approves discounts, cancelling an item already sent to the kitchen, and voiding. Five wrong PINs lock it for 30 seconds.
   4. **Tables** → open a table → pick items → **Send to kitchen** (one KOT per station) → **Bill** → *Generate* → enter cash or split between modes → *Record payment*. Change due is shown for cash. The table is free again once the bill is paid.
   5. A bill can be **voided** with a reason (manager before any payment, owner after). Bill numbers are gapless and a voided number is never reused. An unsent order can be cancelled; orders can be transferred to another table or merged.
   6. The bill sheet supports browser printing and configured printers. Real printer and UPI payment testing requires the restaurant's own equipment and account; WhatsApp bills are not built yet.
   7. Use **Sound off** in the header to enable short confirmation sounds in the current tab. The sounds play after an order is created, sent to the kitchen, or a payment is recorded. UPI is still confirmed manually after checking the bank; a sound does not prove a bank credit. The kitchen board has its own sound control.
   8. While enabled, other-device order alerts check the first outlet's latest 300 orders every 15 seconds. The first check establishes a baseline; alerts can be delayed or missed while the tab is inactive or offline. **Activity** searches and paginates the latest 100 audit events, not the complete history.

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

## Put it on the internet

See [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md): web app on Cloudflare Pages, the API runs on AWS EC2 (deployed by CI/CD on `main`); the Oracle VM plan in that document is historical. Dev deploys from `main`, prod from a `v*` tag.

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

See the pull-request history for what has landed. Phase 0 (foundations) and Phase 1S (accounts, subscription, platform console, support) are covered by automated tests; the Phase 1 billing core (tax profiles, stations, tables, orders and KOT, bill calculation, split and cash payments, override PIN, void, CSV menu import, POS screens) is built and covered by backend, frontend and browser tests. Phase 2 has not been started.

Known limits: UPI collection for a restaurant's own customers is not enabled yet (the API answers `UPI_NOT_ENABLED`); sign-in codes are written to the API log only in the `local` profile.

Not verifiable in automated tests, and so checked by hand: printing on a real printer, scanning the UPI QR with a real UPI app, the 3D hero on a real GPU, sending through a real SMTP provider.
