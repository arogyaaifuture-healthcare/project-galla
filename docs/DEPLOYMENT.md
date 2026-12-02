# Deploying Galla (dev + prod on galla.org.in)
See also the fill-in-the-blanks guide (VM form values, tunnel, no GitHub secrets needed): [ORACLE_QUICKSTART.md](ORACLE_QUICKSTART.md).

**Status:** Production is running on EC2 and the web app is served by Cloudflare. GitHub automatic deployment still needs the one-time GitHub configuration in step 6.

## How it works

| | dev | prod |
|---|---|---|
| Web address | `dev.galla.org.in` | `galla.org.in` |
| Triggered by | manual workflow dispatch | every merge to `main` after `ci` passes; also a tag like `v1.0.0` or manual dispatch |
| Spring profile | `stage` (no demo data, secrets required) | `prod` |
| Web app | Cloudflare Worker `galla-dev` (serves the web app) | Cloudflare Worker `galla-prod` |
| API + database | Docker on one Oracle VM, `/opt/galla/dev` | same VM, `/opt/galla/prod` (own database, own secrets) |

The browser only talks to the Cloudflare site. A small Worker (`frontend/worker/index.ts`) serves the built app and forwards `/api/*` to the API through a Cloudflare Tunnel, so the VM opens **no** public ports and the sign-in cookie is same-origin. Java cannot run on Cloudflare Pages/Workers, which is why the API sits on the VM.

Cost: Cloudflare Pages, Tunnel and DNS are free; Oracle Always Free ARM VM (up to 4 cores / 24 GB) is free but you must add a card to sign up, and free capacity in some regions is sometimes unavailable (retry or pick another region). Email: a free SMTP tier (Brevo ≈300 mails/day) is enough at the start. Oracle blocks outbound port 25; use 587. Prod and dev on one free VM is fine for testing; move prod to its own VM before you rely on it.

## One-time setup

1. **You — Cloudflare:** add `galla.org.in` to Cloudflare (free plan) and change the nameservers at your registrar to the two Cloudflare gives you. Wait until it shows Active.
2. **You — Web app on Cloudflare:** connect the Git repo to the Cloudflare Worker, use `frontend` as the root directory, `npm ci && npm run build` as the build command, and `npx wrangler deploy` as the deploy command. Set the production branch to `main`, `NODE_VERSION` to `22`, and add `galla.org.in` as a domain. Cloudflare builds the web app on pushes to `main`; GitHub Actions deploys the API.
3. **You — Tunnels:** Zero Trust → Networks → Tunnels → Create (Cloudflared) twice: `galla-dev`, `galla-prod`. Copy each *token* (used in step 5). Add a public hostname to each: `api-dev.galla.org.in` / `api.galla.org.in` → service `http://api:8080`, and under *Path* restrict to `^/api/` so `/actuator` and everything else is not public.
4. **You — API address:** in each Worker → Settings → Variables and Secrets, add text variable `API_ORIGIN` = `https://api-dev.galla.org.in` (dev) / `https://api.galla.org.in` (prod).
5. **You — Oracle VM:** create an Always Free Ubuntu ARM instance with your SSH key. Copy `deploy/setup-server.sh` to it and run, once per environment:
   `bash setup-server.sh dev "<dev tunnel token>" "<your email or leave empty>"` and `bash setup-server.sh prod "<prod tunnel token>" "<your email>"`.
   (The first run installs Docker and asks you to log in again; run it again.) It generates all secrets, writes `/opt/galla/<env>/.env` and `api.env`, and schedules a daily database backup (7 days kept in `/opt/galla/backups`; copy these off the server regularly).
6. **You — GitHub:** Settings → Environments → create `prod`. Add these environment secrets: `SERVER_HOST`, `SERVER_USER`, `SERVER_SSH_KEY` (a private key whose public half is on the VM), and `SERVER_HOST_KEY` (the VM's SSH host key). Add environment variable `API_PORT` = `18081`. Then add repository variable `DEPLOY_ENABLED` = `true`. Until this variable is enabled, the API deployment workflow deliberately skips deployment. Do not paste private keys into chat.
7. **When you have them:** edit `/opt/galla/<env>/api.env` on the VM and add `GALLA_SUPER_ADMIN_EMAIL` and the `SPRING_MAIL_*` lines (see `deploy/env.example`), then `cd /opt/galla/<env> && docker compose up -d`. Dev prints sign-in codes in the API log (`docker compose logs api`) until SMTP works; prod never does.

## Releasing

- **Prod API:** merge a PR to `main`. `ci` runs, then `deploy` ships that exact commit to prod. This remains disabled until `DEPLOY_ENABLED` and the `prod` environment secrets are configured.
- **Web app:** Cloudflare builds the connected Worker from `main`; confirm the production branch is set to `main`.
- **Dev:** use the *deploy* workflow manually and pick `dev`.
- **Prod release tag:** `git tag v1.0.0 && git push origin v1.0.0` also deploys the tagged commit after CI passes.
- **Roll back:** a failed health check restores the previous jar automatically. To go back later, re-run the deploy workflow on the older tag, or on the server copy `app.jar.prev` over `app.jar` and run `docker compose up -d --build`.
- Database changes are Flyway migrations and only move forward; take a backup (`/opt/galla/backup.sh`) before a release that adds one.

## What is not verified

The workflow, compose file and scripts have not been run on a real Oracle VM or Cloudflare account. Expect to fix small things on the first deploy (usually a secret name or the tunnel path rule). Oracle free-tier idle policies and capacity can change; check Oracle's current terms.
