# Backend on Oracle Cloud (Always Free) — step by step

Fill the blanks as you go. Nothing here is tested on a real Oracle account yet.

## A. Oracle VM
1. cloud.oracle.com → sign up (needs a card; the Always Free shape costs nothing) → **Compute → Instances → Create**.
2. Image: **Ubuntu 22.04/24.04**. Shape: **Ampere (VM.Standard.A1.Flex), 2 OCPU / 12 GB**. If "out of capacity", retry later or change the availability domain.
3. Add your SSH public key (or let Oracle generate one and **download the private key**). No firewall/port changes are needed: the API is reached through a Cloudflare tunnel.
4. When it is running, copy its **Public IP**: `SERVER_HOST = ____________` (Instances → your instance → *Public IP address*). The login user for Ubuntu is `ubuntu`: `SERVER_USER = ubuntu`.

## B. Cloudflare tunnel (gives the API a safe public address)
1. Cloudflare → Zero Trust → Networks → Tunnels → **Create tunnel** (Cloudflared), name `galla-dev`. Copy the **token** (long text starting `eyJ`).
2. Public hostname: `api-dev.galla.org.in` → Service `HTTP` / `api:8080`. Add the path `^/api/`.
3. Repeat later for prod (`galla-prod`, `api.galla.org.in`).

## C. Prepare the VM (once)
```
ssh -i <your-private-key> ubuntu@<SERVER_HOST>
curl -fsSL https://raw.githubusercontent.com/arogyaaifuture-healthcare/project-galla/main/deploy/setup-server.sh -o setup-server.sh
bash setup-server.sh dev "<TUNNEL TOKEN>" "<your super admin email, or leave empty>"
```
(If the repo is private the curl fails: instead copy the file with `scp -i <key> deploy/setup-server.sh ubuntu@<SERVER_HOST>:`.) The first run installs Docker and asks you to log out and in; run it again. Then run `ssh-keyscan <SERVER_HOST>` on your computer and keep the output.

## D. GitHub (repo → Settings → Environments → **dev**)
Secrets: `SERVER_HOST` (the IP), `SERVER_USER` (`ubuntu`), `SERVER_SSH_KEY` (full private key text), `SERVER_HOST_KEY` (the ssh-keyscan output). Variable: `API_PORT` = `18080`.
Repo → Settings → Variables → `DEPLOY_ENABLED` = `true`.

## E. Deploy
Actions → **deploy** → Run workflow → target `dev`. Wait for "healthy".

## F. Connect the website
Cloudflare → your `galla` Worker → Settings → Variables and Secrets → add `API_ORIGIN` = `https://api-dev.galla.org.in` → Deploy. Open the site: the login page should now work.
Sign-in codes (until SMTP is set) are in the log: `cd /opt/galla/dev && docker compose logs api | grep -i code`.
When you have them, add `GALLA_SUPER_ADMIN_EMAIL` and the `SPRING_MAIL_*` lines to `/opt/galla/dev/api.env`, then `docker compose up -d`.
