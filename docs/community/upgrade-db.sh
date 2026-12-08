#!/bin/sh
# Apply the migration scripts in docs/migration/ that the database has not
# recorded in autowonder_schema_history. The server is stopped first and a
# backup is written to docs/community/backups/ before the first script runs.
#
# build.sh runs this before it starts the new image. Options:
#   --baseline <tag|commit>   the database predates this script and has no
#                             history: record the scripts of that version as
#                             applied, because its schema file contains them
#   --allow-destructive       also apply scripts with DROP, TRUNCATE or RENAME
#   --restore <backup file>   put the database back to a backup
set -eu

die() { echo "upgrade-db.sh: $*" >&2; exit 1; }

baseline_ref=
allow_destructive=
restore=
while [ $# -gt 0 ]; do
  case $1 in
    --baseline) [ $# -ge 2 ] || die '--baseline needs a tag or commit'; baseline_ref=$2; shift 2 ;;
    --allow-destructive) allow_destructive=1; shift ;;
    --restore) [ $# -ge 2 ] || die '--restore needs a backup file'; restore=$2; shift 2 ;;
    *) die "unknown option: $1" ;;
  esac
done
[ -z "$restore" ] || [ -f "$restore" ] || die "backup not found: $restore"

cd "$(dirname "$0")/../.."
. docs/community/compose.sh
start_server='docker compose -f docs/community/docker-compose.yml up -d --wait'
if [ "${AUTOWONDER_DEPLOYMENT:-}" = local-s3 ]; then
  start_server='docs/community/local-s3.sh up -d --wait'
fi
tmp_dir=$(mktemp -d)
trap 'rm -rf "$tmp_dir"' EXIT
plan="$tmp_dir/plan"
# The autowonder user is autowonder@% and cannot connect through the socket.
db() {
  compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysql --default-character-set=utf8mb4 --protocol=tcp -h127.0.0.1 --batch --skip-column-names -uautowonder autowonder'
}
sha() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d ' ' -f1
  else openssl dgst -sha256 "$1" | awk '{print $NF}'; fi
}
ensure_history() {
  db <<'SQL'
CREATE TABLE IF NOT EXISTS autowonder_schema_history (
  migration_version BIGINT NOT NULL PRIMARY KEY,
  filename VARCHAR(255) NOT NULL,
  checksum CHAR(64) NOT NULL,
  source_commit CHAR(40) NOT NULL,
  installed_on TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  execution_ms BIGINT NULL,
  success TINYINT(1) NOT NULL,
  error_message VARCHAR(512) NULL
);
SQL
}
# --no-recreate keeps the container an older checkout created, so a running
# server keeps its database. Such a container still has the socket healthcheck,
# which passes while the socket-only server of a first start imports the schema,
# so wait for TCP as well.
start_mysql() {
  compose up -d --no-recreate --wait --wait-timeout 180 mysql >/dev/null
  tries=0
  until printf 'SELECT 1\n' | db >/dev/null 2>&1; do
    tries=$((tries + 1))
    [ "$tries" -lt 60 ] || die 'MySQL is running but does not accept connections.'
    sleep 2
  done
}
# Tables that a schema file defines and the database lacks, one per line.
schema_tables() {
  sed -nE 's/^CREATE TABLE( IF NOT EXISTS)? `?([A-Za-z0-9_]+)`? .*/\2/p' "$1" |
    tr '[:upper:]' '[:lower:]' | LC_ALL=C sort -u >"$tmp_dir/schema-tables"
}
db_tables() {
  db >"$tmp_dir/actual-tables" <<'SQL'
SELECT table_name FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE';
SQL
  tr '[:upper:]' '[:lower:]' <"$tmp_dir/actual-tables" | LC_ALL=C sort -u >"$tmp_dir/db-tables"
}
# Tables that a schema file defines and the database lacks, one per line.
missing_tables() {
  schema_tables "$1"
  db_tables
  comm -23 "$tmp_dir/schema-tables" "$tmp_dir/db-tables"
}
report_missing_tables() {
  missing=$(paste -sd, -)
  [ -z "$missing" ] || die "the database lacks tables that $1 defines: $missing. $2"
}
# Same rule as scripts/migration_policy.py of the deployment Skill: comments
# and DROP INDEX/KEY do not count. plan-upgrade.sh of the same Skill is
# stricter and counts both as destructive.
destructive() {
  sed -E -e 's/--.*$//' -e 's/#.*$//' -e 's/[Dd][Rr][Oo][Pp][[:space:]]+(INDEX|KEY)[[:space:]]*[`[:alnum:]_]+//g' "$1" |
    grep -Eiq '(^|[^A-Za-z0-9_])(DROP|TRUNCATE|RENAME)([^A-Za-z0-9_]|$)'
}

if [ -n "$restore" ]; then
  start_mysql
  compose stop autowonder 2>/dev/null || true
  # Dropping the tables below is safe only when the backup is complete.
  grep -q '^-- Dump completed' "$restore" || die "not a complete mysqldump file: $restore"
  # The dump replaces only the tables it contains, so tables that a failed
  # migration created would otherwise survive next to the restored history.
  db >"$tmp_dir/drop-tables.sql" <<'SQL'
SELECT CONCAT('DROP TABLE IF EXISTS `', table_name, '`;')
FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE';
SQL
  { echo 'SET foreign_key_checks = 0;'; cat "$tmp_dir/drop-tables.sql"; } | db
  db < "$(cd "$(dirname "$restore")" && pwd)/$(basename "$restore")"
  schema_tables "$restore"
  db_tables
  [ -z "$(comm -3 "$tmp_dir/schema-tables" "$tmp_dir/db-tables")" ] ||
    die "the restored database does not match the tables of $restore"
  echo "Restored $restore. Start the image that matches it with AUTOWONDER_IMAGE_TAG=<tag> $start_server"
  exit 0
fi

start_mysql
has_history=$(db <<'SQL'
SELECT COUNT(*) FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_name = 'autowonder_schema_history';
SQL
)
if [ "$has_history" = 0 ]; then
  [ -n "$baseline_ref" ] || die "this database has no migration history, so it was created before upgrade-db.sh existed. Run again with --baseline <tag or commit> naming the version whose checkout created it, for example --baseline 1.4.1"
  commit=$(git rev-parse --verify --quiet "$baseline_ref^{commit}") || die "not a tag or commit: $baseline_ref"
  git show "$commit:docs/autowonder-schema.sql" >"$tmp_dir/baseline-schema.sql" 2>/dev/null
  [ -s "$tmp_dir/baseline-schema.sql" ] || die "cannot read the schema of $baseline_ref"
  # A baseline that is newer than the version which created the database
  # would record scripts as applied that never ran.
  missing_tables "$tmp_dir/baseline-schema.sql" |
    report_missing_tables "$baseline_ref" "Name the version whose checkout created the database."
  ensure_history
  for path in $(git ls-tree --name-only "$commit" docs/migration/ | grep '/V.*\.sql$'); do
    name=${path##*/}
    version=$(printf '%s' "${name#V}" | sed 's/__.*$//; s/^0*//')
    db <<SQL
INSERT INTO autowonder_schema_history (migration_version, filename, checksum, source_commit, execution_ms, success)
VALUES ($version, '$name', '$(git show "$commit:$path" | sha /dev/stdin)', '', 0, 1);
SQL
  done
  echo "Recorded the migrations of $baseline_ref as applied. Continue only if the database was created from that version."
fi

history=$(db <<'SQL'
SELECT migration_version, checksum, success FROM autowonder_schema_history;
SQL
)
commit=$(git rev-parse HEAD 2>/dev/null || true)
[ ${#commit} = 40 ] || commit=
: >"$plan"
for file in docs/migration/V*.sql; do
  name=${file##*/}
  echo "$name" | grep -Eq '^V[0-9]+__[a-z0-9]+(_[a-z0-9]+)*\.sql$' || die "not a migration file name: $name"
  version=$(printf '%s' "${name#V}" | sed 's/__.*$//; s/^0*//')
  checksum=$(sha "$file")
  row=$(printf '%s\n' "$history" | awk -v v="$version" '$1 == v { print $2, $3 }')
  if [ -n "$row" ]; then
    [ "${row%% *}" = "$checksum" ] || die "$name differs from the recorded checksum. Published migrations must not change."
    [ "${row##* }" = 1 ] || die "$name failed on an earlier run. Restore a backup with --restore, or drop its row from autowonder_schema_history once the database has been repaired."
    continue
  fi
  flag=
  case $name in V075__unify_status_kanban.sql) die "$name has manual steps in its header and cannot be applied here. Apply it by hand as its header describes, then record it in autowonder_schema_history." ;; esac
  destructive "$file" && flag=d
  echo "$version $name $checksum $flag" >> "$plan"
done
sort -n "$plan" -o "$plan"

count=$(wc -l < "$plan" | tr -d ' ')
if [ "$count" -gt 0 ]; then
  echo "Migrations to apply, in this order:"
  while read -r version name checksum flag; do
    echo "  $version  $name$( [ "$flag" = d ] && echo '  (destructive)')"
  done < "$plan"
  if grep -q ' d$' "$plan" && [ -z "$allow_destructive" ]; then
    die "a migration with DROP, TRUNCATE or RENAME statements needs --allow-destructive."
  fi

  compose stop autowonder 2>/dev/null || true
  mkdir -p docs/community/backups
  backup=docs/community/backups/autowonder-$(date +%Y%m%d-%H%M%S).sql
  if ! compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysqldump --default-character-set=utf8mb4 --single-transaction --quick --no-tablespaces --set-gtid-purged=OFF --hex-blob -uautowonder autowonder' > "$backup.partial"; then
    rm -f "$backup.partial"
    die "the database backup failed; no migration was applied."
  fi
  mv "$backup.partial" "$backup"
  for old in $(ls -t docs/community/backups/autowonder-*.sql | tail -n +6); do rm -f "$old"; done

  while read -r version name checksum flag; do
    started=$(date +%s)
    if db < "docs/migration/$name"; then
      db <<SQL
INSERT INTO autowonder_schema_history (migration_version, filename, checksum, source_commit, execution_ms, success)
VALUES ($version, '$name', '$checksum', '$commit', $(( ($(date +%s) - started) * 1000 )), 1);
SQL
      echo "applied $name"
    else
      db <<SQL || true
INSERT INTO autowonder_schema_history (migration_version, filename, checksum, source_commit, execution_ms, success, error_message)
VALUES ($version, '$name', '$checksum', '$commit', $(( ($(date +%s) - started) * 1000 )), 0, 'migration command failed')
ON DUPLICATE KEY UPDATE success = 0, error_message = 'migration command failed';
SQL
      die "$name failed and stopped the upgrade. MySQL cannot roll back DDL, so to go back run docs/community/upgrade-db.sh --restore $backup and start the previous image. To retry instead, repair the database and delete the row of $name from autowonder_schema_history."
    fi
  done < "$plan"
else
  echo "No new migration scripts."
fi

db < docs/autowonder-community-templates.sql
echo "System squad templates are in place."
hint="Report this database before upgrading it again."
[ "$count" -eq 0 ] || hint="Restore the backup taken before this run and report the failed upgrade."
missing_tables docs/autowonder-schema.sql | report_missing_tables docs/autowonder-schema.sql "$hint"
[ "$count" -gt 0 ] || exit 0
echo "Migrations applied. Start the server with $start_server."
