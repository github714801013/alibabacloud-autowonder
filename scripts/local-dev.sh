#!/usr/bin/env bash
# Persistent development service. Stop never removes containers, volumes or credentials.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export AW_E2E_TEST_STATE_BASE="${AW_LOCAL_STATE_DIR:-$HOME/workspace/auto-wonder-local-data}"
export AW_E2E_LOCAL_S3=1
export PATH="/Applications/Docker.app/Contents/Resources/bin:$PATH"
action="${1:-status}"
if [[ "$action" == init ]]; then
  exec bash "$root/e2e-tests/verify.sh" --start --project-root "$root" --keep-on-failure --startup-timeout 600
fi
source "$root/e2e-tests/lib/lifecycle.sh"
aw_lifecycle_load "$root" ""
set -a
source "$AW_RUN_DIR/lifecycle.env"
set +a
export REPO_ROOT="$root"
source "$root/e2e-tests/lib/common.sh"
aw_e2e_init_runtime
# Replay the port resolution init persisted. Without it common.sh re-resolves,
# picks free ports that disagree with the containers already running, and
# overwrites the persisted resolution.
set -a
aw_e2e_load_resolved
set +a
case "$action" in
  start)
    aw_e2e_compose up -d --wait mysql redis minio
    aw_e2e_compose up -d app
    printf 'Local URL: http://127.0.0.1:%s\nData: %s\n' "$RESOLVED_APP_PORT" "$AW_RUN_DIR"
    ;;
  stop) aw_e2e_compose stop app minio mysql redis ;;
  status) aw_e2e_compose ps; printf 'Local URL: http://127.0.0.1:%s\n' "$RESOLVED_APP_PORT" ;;
  rebuild|backend)
    skip_frontend=false
    [[ "$action" != backend ]] || skip_frontend=true
    env -u NODE_OPTIONS mvn -B -DskipTests -DskipFrontend="$skip_frontend" -DskipGitCommitId=true -f "$root/pom.xml" package
    "$DOCKER" build --platform linux/amd64 --load \
      -f "$root/APP-META/docker-config/Dockerfile" -t "$AW_E2E_APP_IMAGE" "$root"
    aw_e2e_compose up -d --force-recreate --no-deps app
    ;;
  ui)
    cd "$root/frontend"
    export AW_LOCAL_API_URL="http://127.0.0.1:$RESOLVED_APP_PORT"
    exec npm run dev -- --host 127.0.0.1
    ;;
  *) printf 'Usage: bash scripts/local-dev.sh {init|start|stop|status|rebuild|backend|ui}\n' >&2; exit 2 ;;
esac
