#!/bin/sh
# MySQL entrypoint init script. 001-autowonder-schema.sql already contains the
# result of every migration in this checkout, so each one is recorded as applied
# and upgrade-db.sh only ever applies what a newer checkout adds.
(
  set -eu
  export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"
  # The client defaults to latin1 here.
  charset=--default-character-set=utf8mb4
  mysql $charset -uroot "$MYSQL_DATABASE" <<'SQL'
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
  for file in /autowonder-migration/V*.sql; do
    name=${file##*/}
    version=$(printf '%s' "${name#V}" | sed 's/__.*$//; s/^0*//')
    mysql $charset -uroot "$MYSQL_DATABASE" -e "INSERT INTO autowonder_schema_history (migration_version, filename, checksum, source_commit, execution_ms, success)
VALUES ($version, '$name', '$(sha256sum "$file" | cut -d ' ' -f1)', '', 0, 1)"
  done
)
