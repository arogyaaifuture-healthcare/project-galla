#!/usr/bin/env bash
# Run ONCE on the server (Ubuntu), as a user that can use sudo:   bash setup-server.sh dev|prod "<cloudflare tunnel token>" "<super admin email or empty>"
# Creates /opt/galla/<env> with fresh random secrets. Safe to re-run: it never overwrites an existing .env / api.env.
set -euo pipefail
ENV_NAME="${1:?usage: setup-server.sh dev|prod <tunnel-token> [super-admin-email]}"; TOKEN="${2:?missing tunnel token}"; ADMIN="${3:-}"
case "$ENV_NAME" in
  dev)  PROFILE=stage; PORT=18080; URL=https://dev.galla.org.in ;;
  prod) PROFILE=prod;  PORT=18081; URL=https://galla.org.in ;;
  *) echo "environment must be dev or prod"; exit 1 ;;
esac
command -v docker >/dev/null || { curl -fsSL https://get.docker.com | sudo sh; sudo usermod -aG docker "$USER"; echo "Docker installed. Log out and in once, then run this script again."; exit 0; }
MEM_MB=$(awk '/MemTotal/{print int($2/1024)}' /proc/meminfo)
if [ "$MEM_MB" -lt 3000 ] && ! swapon --show | grep -q .; then   # small VM (e.g. the 1 GB Always Free AMD shape): add 2 GB swap
  sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile >/dev/null && sudo swapon /swapfile && echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab >/dev/null
fi
DIR=/opt/galla/$ENV_NAME; sudo mkdir -p "$DIR" /opt/galla/backups; sudo chown -R "$USER" /opt/galla
if [ ! -f "$DIR/.env" ]; then
  umask 077
  printf 'GALLA_ENV=%s\nGALLA_PROFILE=%s\nAPI_PORT=%s\nDB_PASSWORD=%s\nTUNNEL_TOKEN=%s\n' "$ENV_NAME" "$PROFILE" "$PORT" "$(openssl rand -hex 24)" "$TOKEN" > "$DIR/.env"
  [ "$MEM_MB" -lt 3000 ] && printf 'API_MEM=640m\nPG_SHARED=48MB\nPG_CONN=40\n' >> "$DIR/.env"
  {
    echo "GALLA_PUBLIC_URL=$URL"
    echo "GALLA_JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')"
    echo "GALLA_PLATFORM_JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')"
    echo "GALLA_TOTP_KEY=$(openssl rand -base64 32 | tr -d '\n')"
    [ -n "$ADMIN" ] && echo "GALLA_SUPER_ADMIN_EMAIL=$ADMIN"
    [ "$ENV_NAME" = dev ] && echo "GALLA_MAIL_LOG_BODY=true"
  } > "$DIR/api.env"
  echo "Created $DIR/.env and $DIR/api.env. Add GALLA_SUPER_ADMIN_EMAIL and the SPRING_MAIL_* lines to api.env when you have them (see env.example)."
else echo "$DIR/.env already exists; left unchanged."; fi
# Daily database backup, kept for 7 days. Copy /opt/galla/backups off the server too (see docs/DEPLOYMENT.md).
cat > /opt/galla/backup.sh <<'BK'
#!/usr/bin/env bash
set -euo pipefail
for e in dev prod; do d=/opt/galla/$e; [ -f "$d/.env" ] || continue
  docker compose --project-directory "$d" exec -T db pg_dump -U galla galla | gzip > "/opt/galla/backups/galla-$e-$(date +%F).sql.gz" || true
done
find /opt/galla/backups -name 'galla-*.sql.gz' -mtime +7 -delete
BK
chmod +x /opt/galla/backup.sh
( crontab -l 2>/dev/null | grep -v '/opt/galla/backup.sh'; echo '30 2 * * * /opt/galla/backup.sh' ) | crontab -
echo "Done. The first deploy from GitHub will start the stack."
