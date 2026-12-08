#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
. docs/community/compose.sh

local_env=docs/community/.env.local-s3

init_local_env() (
  [ ! -f "$local_env" ] || exit 0
  command -v openssl >/dev/null || { echo 'OpenSSL is required to generate local credentials.' >&2; exit 1; }

  umask 077
  temp_env=$(mktemp "$local_env.XXXXXX")
  trap 'rm -f "$temp_env"' EXIT
  access_key=$(openssl rand -hex 10)
  secret_key=$(openssl rand -hex 24)
  mysql_root_password=$(openssl rand -hex 24)
  database_password=$(openssl rand -hex 24)
  master_key=$(openssl rand -base64 32)
  jwt_secret=$(openssl rand -base64 48)
  {
    printf 'AUTOWONDER_LOCAL_S3_ACCESS_KEY_ID=%s\n' "$access_key"
    printf 'AUTOWONDER_LOCAL_S3_ACCESS_KEY_SECRET=%s\n' "$secret_key"
    printf 'AUTOWONDER_LOCAL_MYSQL_ROOT_PASSWORD=%s\n' "$mysql_root_password"
    printf 'SPRING_DATASOURCE_PASSWORD=%s\n' "$database_password"
    printf 'AUTOWONDER_SECRET_MASTER_KEY=%s\n' "$master_key"
    printf 'AUTOWONDER_JWT_SECRET=%s\n' "$jwt_secret"
    printf 'AUTOWONDER_APP_PORT=7001\nAUTOWONDER_S3_PORT=9000\n'
  } > "$temp_env"
  ln "$temp_env" "$local_env" || [ -f "$local_env" ]
  printf 'Local S3 configuration is in %s\n' "$local_env"
)

case "${1:-deploy}" in
  init) init_local_env; exit ;;
  deploy) init_local_env ;;
esac

if [ ! -f "$local_env" ]; then
  echo 'Run docs/community/local-s3.sh init or deploy first.' >&2
  exit 1
fi

DOCKER_DEFAULT_PLATFORM=$(docker version --format '{{.Server.Os}}/{{.Server.Arch}}')
case "$DOCKER_DEFAULT_PLATFORM" in
  linux/amd64|linux/arm64) ;;
  *) printf 'Local S3 deployment supports linux/amd64 and linux/arm64. Docker reported %s.\n' \
       "$DOCKER_DEFAULT_PLATFORM" >&2; exit 1 ;;
esac
AUTOWONDER_VERSION=$(cat VERSION)
AUTOWONDER_DEPLOYMENT=local-s3
AUTOWONDER_IMAGE_TAG=${AUTOWONDER_IMAGE_TAG:-local-s3}
export DOCKER_DEFAULT_PLATFORM AUTOWONDER_VERSION AUTOWONDER_DEPLOYMENT AUTOWONDER_IMAGE_TAG
unset SPRING_DATASOURCE_PASSWORD

case "${1:-deploy}" in
  deploy) exec docs/community/build.sh ;;
  *) compose "$@" ;;
esac
