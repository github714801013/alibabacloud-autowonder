#!/bin/sh
# Create docs/community/.env from application.env.example with fresh secrets.
# An existing .env keeps every value it has: AUTOWONDER_SECRET_MASTER_KEY must
# stay the same for as long as the database is used, and SPRING_DATASOURCE_PASSWORD
# must match the password MySQL was first initialized with. Only variables that
# application.env.example has and the file lacks are appended.
set -eu
cd "$(dirname "$0")"

have_openssl() { openssl rand -hex 4 >/dev/null 2>&1; }

secret_for() {
  case $1 in
    AUTOWONDER_SECRET_MASTER_KEY) openssl rand -base64 32 ;;
    AUTOWONDER_JWT_SECRET) openssl rand -base64 48 ;;
    SPRING_DATASOURCE_PASSWORD) openssl rand -hex 24 ;;
    *) return 1 ;;
  esac
}

if [ -e .env ]; then
  added=""
  skipped=""
  for key in $(awk '
      NR == FNR { if ($0 ~ /^[A-Za-z_][A-Za-z0-9_]*=/) sub("=.*", ""); seen[$0] = 1; next }
      /^[A-Za-z_][A-Za-z0-9_]*=/ { sub("=.*", ""); if (!seen[$0]) print }
    ' .env application.env.example); do
    if value=$(secret_for "$key" 2>/dev/null); then
      line="$key=$value"
    elif grep -q "^$key=.\+" application.env.example; then
      line=$(grep -m1 "^$key=" application.env.example)
    elif grep -q "^$key=" application.env.example; then
      skipped="$skipped $key"
      continue
    else
      line="# $key has no default in application.env.example; set it from the release notes."
    fi
    printf '%s\n' "$line" >> .env
    added="$added $key"
  done
  if [ -n "$added" ]; then
    echo "Added to $(pwd)/.env (new in application.env.example):$added" >&2
  else
    echo ".env already exists; keeping it." >&2
  fi
  [ -z "$skipped" ] || echo "Add these yourself before starting the new version (no default value):$skipped" >&2
  exit 0
fi

umask 077
if have_openssl; then
  awk -v master="$(openssl rand -base64 32)" -v jwt="$(openssl rand -base64 48)" -v db="$(openssl rand -hex 24)" '
    /^AUTOWONDER_SECRET_MASTER_KEY=/ { print "AUTOWONDER_SECRET_MASTER_KEY=" master; next }
    /^AUTOWONDER_JWT_SECRET=/ { print "AUTOWONDER_JWT_SECRET=" jwt; next }
    /^SPRING_DATASOURCE_PASSWORD=/ { print "SPRING_DATASOURCE_PASSWORD=" db; next }
    { print }
  ' application.env.example > .env
else
  echo "openssl not found: generate AUTOWONDER_SECRET_MASTER_KEY, AUTOWONDER_JWT_SECRET and SPRING_DATASOURCE_PASSWORD yourself." >&2
  cp application.env.example .env
fi

echo "Created $(pwd)/.env"
echo "Next: fill in OSS_ENDPOINT, OSS_PUBLIC_ENDPOINT, OSS_BUCKET, OSS_ACCESS_KEY_ID and OSS_ACCESS_KEY_SECRET,"
echo "then: docker compose -f docs/community/docker-compose.yml up -d --build --wait"
