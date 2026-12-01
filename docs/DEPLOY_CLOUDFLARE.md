# Deploying Galla on galla.co.in with Cloudflare

**What goes where.** Cloudflare Pages serves the web app and forwards `/api/*` to the API (a small function, `frontend/functions/api/[[path]].ts`). The API is a Java program and needs PostgreSQL, so it runs on a container host, not on Cloudflare Pages/Workers. Because the browser only ever talks to `galla.co.in`, sign-in cookies work and no CORS settings are needed.

```
browser ──https──> galla.co.in (Cloudflare Pages) ──/api/*──> your API host (Docker) ──> PostgreSQL 16
```

> Not verified from here: I cannot reach your Cloudflare account, so none of the steps below has been run against the real domain. The code is tested in CI; the deployment itself is yours to confirm with the checklist at the bottom.

## 1. Database and API host
Pick any host that runs a Docker image and gives you a managed PostgreSQL 16 (for example Fly.io, Render, Railway, or your own server). Build the image from `backend/Dockerfile`. Set these on the API:

| Setting | Value |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | your database (`jdbc:postgresql://…`) |
| `GALLA_PUBLIC_URL` | `https://galla.co.in` |
| `GALLA_JWT_SECRET`, `GALLA_PLATFORM_JWT_SECRET` | 32+ random characters each (`openssl rand -base64 48`) |
| `GALLA_TOTP_KEY` | `openssl rand -base64 32` |
| `GALLA_SUPER_ADMIN_EMAIL` | the email that receives the super-admin sign-in code |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `GALLA_MAIL_FROM` | your SMTP provider (without mail nobody can sign in as super admin) |

Migrations run on start. Put the API behind HTTPS (every host above does). Note its public address, e.g. `https://galla-api.example.com`; you do **not** need to point a domain name at it.

## 2. Cloudflare Pages
1. Add `galla.co.in` to Cloudflare (Websites → Add a domain) and change the nameservers at your registrar to the two Cloudflare gives you. Wait until it shows *Active*.
2. Workers & Pages → Create → Pages → Connect to Git → `project-galla`. Settings: root directory `frontend`, build command `npm ci && npm run build`, output `dist`, Node 22.
3. Project → Settings → Variables and Secrets → add `API_ORIGIN` = your API address from step 1 (production).
4. Project → Custom domains → add `galla.co.in` and `www.galla.co.in`. Cloudflare creates the DNS records and the HTTPS certificate.
5. SSL/TLS → Overview → mode **Full (strict)**; turn on *Always Use HTTPS*.

Alternative to the dashboard Git connection: add repository variable `CLOUDFLARE_DEPLOY=true` and secrets `CLOUDFLARE_API_TOKEN` (permission *Cloudflare Pages: Edit*) and `CLOUDFLARE_ACCOUNT_ID`; `.github/workflows/deploy-pages.yml` then publishes on every merge to `main`. Use one method, not both.

## 3. Checklist after deploying
1. `https://galla.co.in` shows the landing page; opening `https://galla.co.in/api/v1/outlets` shows a JSON error saying you are not signed in (401), which proves the forwarding works; your API host's own `/actuator/health` should say `UP`.
2. Create an account, sign in, reload: you stay signed in.
3. Super admin sign-in sends the emailed code (confirms SMTP).
4. In Subscription → Pay now, the UPI QR shows your UPI ID (set under the super admin's Settings).
5. Look for `API_NOT_CONFIGURED` in the browser's network tab: it means `API_ORIGIN` is missing on Pages.

## Things to know
- Cloudflare Containers could in principle run the API too, but it is a newer product and I have not verified it with this app, so this guide does not depend on it.
- The API sees Cloudflare's address, not the visitor's. Sign-in lockouts are per account, so nothing breaks; per-IP features would need the forwarded address.
- Keep `GALLA_COOKIE_SECURE` unset (true) in production; it is only `false` for plain-http local runs.
