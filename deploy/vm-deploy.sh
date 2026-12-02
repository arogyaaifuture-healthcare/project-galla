#!/usr/bin/env bash
# Run ON THE VM to build and (re)start one environment from the public GitHub repo. No GitHub secrets or SSH keys needed.
#   bash vm-deploy.sh dev            # latest main
#   bash vm-deploy.sh prod v1.0.0    # a release tag
# Needs: setup-server.sh was run for that environment. Keeps the previous jar and rolls back if the API does not become healthy.
set -euo pipefail
ENV_NAME="${1:?usage: vm-deploy.sh dev|prod [git-ref]}"; REF="${2:-main}"
D=/opt/galla/$ENV_NAME; SRC=/opt/galla/src
[ -f "$D/.env" ] || { echo "$D/.env missing: run setup-server.sh $ENV_NAME first."; exit 1; }
PORT=$(grep '^API_PORT=' "$D/.env" | cut -d= -f2)
if [ -d "$SRC/.git" ]; then git -C "$SRC" fetch -q --tags origin; else git clone -q https://github.com/arogyaaifuture-healthcare/project-galla.git "$SRC"; fi
git -C "$SRC" checkout -q --force "$REF"; [ "$REF" = main ] && git -C "$SRC" reset -q --hard origin/main
SHA=$(git -C "$SRC" rev-parse --short HEAD); echo "Building $ENV_NAME from $REF ($SHA) ..."
docker run --rm -v "$SRC/backend":/b -v galla-m2:/root/.m2 -w /b maven:3-eclipse-temurin-21 mvn -B -q -DskipTests package
cd "$D"; [ -f app.jar ] && cp app.jar app.jar.prev || true
cp "$(ls "$SRC"/backend/target/galla-api-*.jar | grep -v original | head -1)" app.jar
cp "$SRC/deploy/Dockerfile.runtime" "$SRC/deploy/compose.yml" .
GALLA_TAG=$SHA docker compose up -d --build
for i in $(seq 1 60); do curl -sf "localhost:${PORT:-18080}/actuator/health" | grep -q UP && { echo "healthy ($SHA)"; exit 0; }; sleep 3; done
echo "NOT healthy: rolling back"; docker compose logs --tail 40 api
[ -f app.jar.prev ] && { cp app.jar.prev app.jar; docker compose up -d --build; }; exit 1
