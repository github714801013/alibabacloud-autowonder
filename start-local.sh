#!/usr/bin/env bash
# Start both frontend dev server and Java backend locally (for development).
# Usage: ./start-local.sh
# Requires: Java 21, Maven, Node.js 18+
# Prerequisites from src/main/resources/application-local.yml:
#   MySQL (127.0.0.1:3306, db autowonder), Redis (6379), and an object store
#   configured through the OSS_* keys. The backend refuses to start unless
#   AUTOWONDER_JWT_SECRET and AUTOWONDER_SECRET_MASTER_KEY are exported. The
#   community dependencies compose file publishes other ports and credentials,
#   so export SPRING_DATASOURCE_URL, SPRING_DATASOURCE_PASSWORD and REDIS_PORT
#   to match.
set -euo pipefail

PROJECT_ROOT="$(cd "$(dirname "$0")" && pwd)"
BACKEND_PID=""
FRONTEND_PID=""

cleanup() {
  echo ""
  echo "==> Stopping services..."
  for pid in "$BACKEND_PID" "$FRONTEND_PID"; do
    [[ -n "$pid" ]] && kill "$pid" 2>/dev/null || true
  done
  for pid in "$BACKEND_PID" "$FRONTEND_PID"; do
    [[ -n "$pid" ]] && wait "$pid" 2>/dev/null || true
  done
  echo "==> All stopped."
}
trap cleanup EXIT INT TERM

echo "==> Starting Java backend (port 7001)..."
cd "$PROJECT_ROOT"
# The frontend side below installs frontend/ itself; a concurrent npm run here
# would rewrite package-lock.json and fail `npm ci`. The git-commit-id plugin
# cannot read Git metadata in a linked worktree, so it is skipped as in
# verify.sh and the Dockerfile.
mvn spring-boot:run -Dspring-boot.run.profiles=local -DskipFrontend=true -DskipGitCommitId=true &
BACKEND_PID=$!

echo "==> Starting frontend dev server (port 3000, proxy → localhost:7001)..."
cd "$PROJECT_ROOT/frontend"
npm ci
# --strictPort: without it Vite silently moves to 3001 when 3000 is busy, while
# the banner and the readiness check below still talk about 3000.
npx vite --port 3000 --strictPort &
FRONTEND_PID=$!

# mvn compiles before Spring starts and Vite needs a moment to bind, so do not
# advertise URLs until both really answer. Each process's own error output is
# interleaved with the others'; if one of them exits, say so instead of waiting.
echo "==> Waiting for the backend (7001) and Vite (3000) ..."
deadline=$((SECONDS + 180))
backend_ready=""
frontend_ready=""
until [[ -n "$backend_ready" && -n "$frontend_ready" ]]; do
  for pid in "$BACKEND_PID" "$FRONTEND_PID"; do
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "A dev process exited before becoming ready; see its output above." >&2
      exit 1
    fi
  done
  if (( SECONDS >= deadline )); then
    echo "Backend or Vite did not answer within 180 seconds." >&2
    exit 1
  fi
  if [[ -z "$backend_ready" ]] && curl -sf -o /dev/null http://localhost:7001/checkpreload.htm; then
    backend_ready=1
  fi
  # /@vite/client only exists on a Vite dev server; whatever else holds port 3000
  # would answer `/` with 200 before Vite has even failed on the busy port.
  if [[ -z "$frontend_ready" ]] && curl -sf -o /dev/null http://localhost:3000/@vite/client; then
    frontend_ready=1
  fi
  sleep 1
done

echo ""
echo "============================================"
echo "  Backend:  http://localhost:7001"
echo "  Frontend: http://localhost:3000"
echo "  (Ctrl+C to stop both)"
echo "============================================"
echo ""

wait "$BACKEND_PID"
