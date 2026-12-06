#!/usr/bin/env bash
# README screenshots of the admin panel (docs/images/admin/*.png).
# Starts a preview-renderer container and the server in admin mode with a copy of examples/demo,
# takes the screenshots with Playwright (:server-admin:adminScreenshots), then stops both.
#   ./scripts/admin-screenshots.sh [renderer-image]   default: ghcr.io/ljarka/compose-cast-preview-renderer:main
# Needs Docker (the renderer image is linux/amd64; emulated on Apple silicon) and the Playwright
# Chromium (./gradlew :server-admin:playwrightInstall once). Look at the PNGs before committing.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ -z "${JAVA_HOME:-}" && -d /opt/homebrew/opt/openjdk@21 ]] && export JAVA_HOME=/opt/homebrew/opt/openjdk@21

IMAGE="${1:-ghcr.io/ljarka/compose-cast-preview-renderer:main}"
RENDERER_PORT=8191 SERVER_PORT=8190 PASSWORD="screenshots-$RANDOM-$RANDOM"
DATA=$(mktemp -d) LOG=$(mktemp)
cleanup() {
  [[ -n "${SERVER_PID:-}" ]] && kill "$SERVER_PID" 2>/dev/null || true
  docker rm -f composecast-screenshots-renderer >/dev/null 2>&1 || true
  rm -rf "$DATA"
}
trap cleanup EXIT

cp -R examples/demo/. "$DATA"
docker rm -f composecast-screenshots-renderer >/dev/null 2>&1 || true
docker run -d --name composecast-screenshots-renderer --platform linux/amd64 \
  -p "127.0.0.1:$RENDERER_PORT:8090" "$IMAGE" >/dev/null

./gradlew -q :server-app:installDist
PORT=$SERVER_PORT COMPOSECAST_MODE=admin COMPOSECAST_DATA_DIR="$DATA" \
  COMPOSECAST_ADMIN_EMAIL=admin@example.com COMPOSECAST_ADMIN_PASSWORD="$PASSWORD" \
  COMPOSECAST_ADMIN_ALLOW_HTTP=true COMPOSECAST_PREVIEW_RENDERER_URL="http://127.0.0.1:$RENDERER_PORT" \
  server-app/build/install/server-app/bin/server-app >"$LOG" 2>&1 &
SERVER_PID=$!

wait_for() { for _ in $(seq 1 60); do curl -fs "$1" >/dev/null && return 0; sleep 2; done; echo "timeout: $1"; cat "$LOG"; exit 1; }
wait_for "http://127.0.0.1:$SERVER_PORT/health"
wait_for "http://127.0.0.1:$RENDERER_PORT/health"

./gradlew -q :server-admin:adminScreenshots -PadminBaseUrl="http://127.0.0.1:$SERVER_PORT" \
  -PadminPassword="$PASSWORD"
ls -1 docs/images/admin
