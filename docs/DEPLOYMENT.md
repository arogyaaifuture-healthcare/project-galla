# Deploying Galla (dev + prod on galla.org.in)
See also the fill-in-the-blanks guide (VM form values, tunnel, no GitHub secrets needed): [ORACLE_QUICKSTART.md](ORACLE_QUICKSTART.md).

**Status: written but not yet run against a real server.** Everything below is checked for syntax; the first real deploy is the real test. Steps that need your accounts are marked **You**.

## How it works

| | dev | prod |
|---|---|---|
| Web address | `dev.galla.org.in` | `galla.org.in` |
| Triggered by | every merge to `main`, **after** the `ci` workflow passed on that commit | pushing a tag like `v1.0.0` (the commit must be on `main` and `ci` must have passed) |
| Spring profile | `stage` (no demo data, secrets required) | `prod` |
| Web app | Cloudflare Worker `galla-dev` (serves the web app) | Cloudflare Worker `galla-prod` |
| API + database | Docker on one Oracle VM, `/opt/galla/dev` | same VM, `/opt/galla/prod` (own database, own secrets) |

The browser only talks to the Cloudflare site. A small Worker (`frontend/worker/index.ts`) serves the built app and forwards `/api/*` to the API through a Cloudflare Tunnel, so the VM opens **no** public ports and the sign-in cookie is same-origin. Java cannot run on Cloudflare Pages/Workers, which is why the API sits on the VM.

Cost: Cloudflare Pages, Tunnel and DNS are free; Oracle Always Free ARM VM (up to 4 cores / 24 GB) is free but you must add a card to sign up, and free capacity in some regions is sometimes unavailable (retry or pick another region). Email: a free SMTP tier (Brevo ≈300 mails/day) is enough at the start. Oracle blocks outbound port 25; use 587. Prod and dev on one free VM is fine for testing; move prod to its own VM before you rely on it.

## One-time setup

1. **You — Cloudflare:** add `galla.org.in` to Cloudflare (free plan) and change the nameservers at your registrar to the two Cloudflare gives you. Wait until it shows Active.
2. **You — Web app on Cloudflare:** Workers & Pages → Create → connect your Git repo (twice: names `galla-dev` and `galla-prod`; for now `galla` works for a first test). Settings: **Root directory** `frontend`, **Build command** `npm ci && npm run build`, **Deploy command** `npx wrangler deploy --name galla-dev` (or `galla-prod`), variable `NODE_VERSION`=`22`. Then Settings → Domains → add `dev.galla.org.in` / `galla.org.in`. (If you use the GitHub deploy workflow instead, turn off Cloudflare's own Git builds so it deploys once.)
3. **You — Tunnels:** Zero Trust → Networks → Tunnels → Create (Cloudflared) twice: `galla-dev`, `galla-prod`. Copy each *token* (used in step 5). Add a public hostname to each: `api-dev.galla.org.in` / `api.galla.org.in` → service `http://api:8080`, and under *Path* restrict to `^/api/` so `/actuator` and everything else is not public.
4. **You — API address:** in each Worker → Settings → Variables and Secrets, add text variable `API_ORIGIN` = `https://api-dev.galla.org.in` (dev) / `https://api.galla.org.in` (prod).
5. **You — Oracle VM:** create an Always Free Ubuntu ARM instance with your SSH key. Copy `deploy/setup-server.sh` to it and run, once per environment:
   `bash setup-server.sh dev "<dev tunnel token>" "<your email or leave empty>"` and `bash setup-server.sh prod "<prod tunnel token>" "<your email>"`.
   (The first run installs Docker and asks you to log in again; run it again.) It generates all secrets, writes `/opt/galla/<env>/.env` and `api.env`, and schedules a daily database backup (7 days kept in `/opt/galla/backups`; copy these off the server regularly).
6. **You — GitHub:** Settings → Environments → create `dev` and `prod` (add *required reviewers* on `prod` if you want an approval click). In **each** environment add:
   - Secrets: `SERVER_HOST`, `SERVER_USER`, `SERVER_SSH_KEY` (a private key whose public half is on the VM), `SERVER_HOST_KEY` (output of `ssh-keyscan <host>`), `CLOUDFLARE_API_TOKEN` (template *Edit Cloudflare Workers*), `CLOUDFLARE_ACCOUNT_ID`.
   - Variables: `PAGES_PROJECT` (`galla-dev` / `galla-prod`), `API_PORT` (`18080` / `18081`).
   Then, repository-level variable `DEPLOY_ENABLED` = `true`. Until it is `true` the deploy workflow does nothing, so nothing breaks while you set up.
7. **When you have them:** edit `/opt/galla/<env>/api.env` on the VM and add `GALLA_SUPER_ADMIN_EMAIL` and the `SPRING_MAIL_*` lines (see `deploy/env.example`), then `cd /opt/galla/<env> && docker compose up -d`. Dev prints sign-in codes in the API log (`docker compose logs api`) until SMTP works; prod never does.

## Releasing

- **Dev:** merge a PR to `main`. `ci` runs, then `deploy` ships it to dev.
- **Web app:** built by Cloudflare itself from `main`; the deploy workflow ships only the API.
- **Prod:** `git tag v1.0.0 && git push origin v1.0.0` (or run the *deploy* workflow manually and pick `prod`). Test on dev first.
- **Roll back:** a failed health check restores the previous jar automatically. To go back later, re-run the deploy workflow on the older tag, or on the server copy `app.jar.prev` over `app.jar` and run `docker compose up -d --build`.
- Database changes are Flyway migrations and only move forward; take a backup (`/opt/galla/backup.sh`) before a release that adds one.

## What is not verified

The workflow, compose file and scripts have not been run on a real Oracle VM or Cloudflare account. Expect to fix small things on the first deploy (usually a secret name or the tunnel path rule). Oracle free-tier idle policies and capacity can change; check Oracle's current terms.
