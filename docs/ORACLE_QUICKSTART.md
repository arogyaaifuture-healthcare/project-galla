# Backend on Oracle Cloud (Always Free) — everything to fill in

Not yet run on a real Oracle account; if a screen differs, follow the same intent. `____` = fill in. Never paste secrets into chat or commit them.

## If your VM is the 1 GB shape (VM.Standard.E2.1.Micro, AMD)
It works for **dev only**: `setup-server.sh` adds 2 GB swap and shrinks Java/Postgres automatically, and `vm-deploy.sh` downloads a jar built by GitHub (nothing is compiled on the VM). It will be slow under load; for production create an **Ampere A1.Flex (up to 4 OCPU / 24 GB, also free)** instance when capacity is available.
**No Public IP?** Instance → *Attached VNICs* → click the VNIC → *IPv4 addresses* → ⋮ → *Edit* → **Ephemeral public IP** → Update. (If the option is missing, the subnet is private: create the VM again in a *public* subnet.) SSH needs port 22 open in the subnet's security list (the default public subnet already allows it).
The jar must exist first: after merging, wait for the GitHub *ci* workflow on `main` to finish, then *release-jar* creates the `dev-latest` release (Actions tab; or run *release-jar* manually).

## A. Create the VM (Oracle Console → Compute → Instances → Create instance)

| Field | Value |
|---|---|
| Name | `galla-server` |
| Compartment | your default (root) |
| Placement / availability domain | any; if you later get "Out of capacity" try another AD or retry in a few hours |
| Image | **Canonical Ubuntu 24.04** (or 22.04) — *Change image* |
| Shape | *Change shape* → **Ampere** → **VM.Standard.A1.Flex**, **2 OCPU, 12 GB RAM** (Always Free allows up to 4 OCPU / 24 GB) |
| Networking | *Create new virtual cloud network* (defaults) → *Create new public subnet* (defaults) → **Assign a public IPv4 address: ON** |
| SSH keys | *Generate a key pair* → **Save private key** (and public key). Keep the private key file safe |
| Boot volume | default (47 GB) is fine |
| Advanced options → Management → Cloud-init script | paste the contents of `deploy/cloud-init.yaml` (installs Docker) |

**No firewall / security-list changes are needed.** The API is never opened to the internet; it is reached through a Cloudflare Tunnel (the VM only makes outbound connections).

Create → wait for *Running* → copy the **Public IP**: `____________`.
Wait 3–4 minutes (cloud-init installs Docker), then from your computer:
`ssh -i <private-key-file> ubuntu@<Public IP>` (on Mac/Linux first `chmod 600 <private-key-file>`).

## B. Cloudflare tunnel (Zero Trust → Networks → Tunnels → Create tunnel → Cloudflared)
1. Name `galla-dev`. On the install screen copy only the **token** (the long text after `--token`): `____________` (keep private).
2. Public hostname: Subdomain `api-dev`, Domain `galla.org.in`, Path `^/api/`, Service Type **HTTP**, URL `api:8080`. Save.
3. Later for prod: tunnel `galla-prod`, hostname `api.galla.org.in`, same path/URL.

## C. On the VM (copy-paste)
```
curl -fsSL https://raw.githubusercontent.com/arogyaaifuture-healthcare/project-galla/main/deploy/setup-server.sh -o setup-server.sh
curl -fsSL https://raw.githubusercontent.com/arogyaaifuture-healthcare/project-galla/main/deploy/vm-deploy.sh -o vm-deploy.sh
bash setup-server.sh dev "<TUNNEL TOKEN>" "<your super admin email>"
bash vm-deploy.sh dev
```
(If `setup-server.sh` says Docker was just installed, log out, log in again and re-run it.) It downloads the jar and starts everything; the last line should say `healthy` (first start can take 1–3 minutes).
After the GitHub automatic-deploy setup in `docs/DEPLOYMENT.md`, merges to `main` deploy the API to prod after CI passes. For a manual dev deploy run `bash vm-deploy.sh dev`; for a manual production release `bash vm-deploy.sh prod v1.0.0` (after `setup-server.sh prod "<prod token>" "<email>"`).

## D. Connect the website
Cloudflare → Workers & Pages → `galla` → Settings → **Variables and Secrets** → add text variable `API_ORIGIN` = `https://api-dev.galla.org.in` → Deploy. Then open the site and sign in.
Test the API address in a browser: `https://api-dev.galla.org.in/api/v1/public/config` should return JSON.

## E. Email / super admin (do when you have them)
`nano /opt/galla/dev/api.env`, add:
```
GALLA_SUPER_ADMIN_EMAIL=____
GALLA_MAIL_FROM=Galla <no-reply@galla.org.in>
SPRING_MAIL_HOST=____          # e.g. smtp-relay.brevo.com
SPRING_MAIL_PORT=587           # Oracle blocks port 25
SPRING_MAIL_USERNAME=____
SPRING_MAIL_PASSWORD=____
SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH=true
SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE=true
```
then `cd /opt/galla/dev && docker compose up -d`. Until then, dev prints sign-in codes: `cd /opt/galla/dev && docker compose logs api | grep -i code`.

## F. Optional: auto-deploy from GitHub
To deploy automatically on merge, add the AWS and Cloudflare GitHub environment secrets and variables in `docs/DEPLOYMENT.md` step 6, then set the repository variable `DEPLOY_ENABLED=true`. GitHub Actions deploys the production Worker (`project-galla`) after CI passes; a separate Cloudflare Git build connection is not required.
