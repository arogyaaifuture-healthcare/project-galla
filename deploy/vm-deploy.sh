#!/usr/bin/env bash
# Run ON THE VM. Downloads the jar that GitHub already built and tested (no build on the VM, so a 1 GB server is enough), then starts it.
#   bash vm-deploy.sh dev            # newest main that passed CI
#   bash vm-deploy.sh prod v1.0.0    # a release tag
# Needs setup-server.sh to have been run for that environment. Keeps the previous jar and rolls back if the API does not become healthy.
set -euo pipefail
ENV_NAME="${1:?usage: vm-deploy.sh dev|prod [release-tag]}"; REPO=arogyaaifuture-healthcare/project-galla
if [ "$ENV_NAME" = dev ]; then TAG="${2:-dev-latest}"; RAW=main; else TAG="${2:?prod needs a release tag, e.g. v1.0.0}"; RAW="$TAG"; fi
D=/opt/galla/$ENV_NAME; [ -f "$D/.env" ] || { echo "$D/.env missing: run setup-server.sh $ENV_NAME first."; exit 1; }
PORT=$(grep '^API_PORT=' "$D/.env" | cut -d= -f2); cd "$D"
echo "Downloading $TAG ..."
curl -fL --retry 3 -o app.jar.new "https://github.com/$REPO/releases/download/$TAG/app.jar"
for f in Dockerfile.runtime compose.yml; do curl -fsSL --retry 3 -o "$f.new" "https://raw.githubusercontent.com/$REPO/$RAW/deploy/$f"; done
[ -f app.jar ] && cp app.jar app.jar.prev || true
mv app.jar.new app.jar; mv Dockerfile.runtime.new Dockerfile.runtime; mv compose.yml.new compose.yml
GALLA_TAG=$TAG docker compose up -d --build
for i in $(seq 1 90); do curl -sf "localhost:${PORT:-18080}/actuator/health" | grep -q UP && { echo "healthy ($TAG)"; exit 0; }; sleep 3; done
echo "NOT healthy: rolling back"; docker compose logs --tail 40 api
[ -f app.jar.prev ] && { cp app.jar.prev app.jar; docker compose up -d --build; }; exit 1
