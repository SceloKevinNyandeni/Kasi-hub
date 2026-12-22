#!/usr/bin/env bash
# Kasi Hub — Verified PostgreSQL + PostGIS Restore Script
#
# Usage:
#   DB_HOST=localhost DB_USERNAME=postgres PGPASSWORD=... TARGET_DB_NAME=kasi_hub_restore \
#     ./ops/scripts/restore-postgres.sh ./backups/kasihub_kasi_hub_20261217T140000Z.dump

set -euo pipefail

DUMP_FILE="${1:?Usage: restore-postgres.sh <path-to-dump-file>}"
DB_HOST="${DB_HOST:?DB_HOST is required}"
DB_PORT="${DB_PORT:-5432}"
DB_USERNAME="${DB_USERNAME:?DB_USERNAME is required}"
TARGET_DB_NAME="${TARGET_DB_NAME:?TARGET_DB_NAME is required}"
CONFIRM_OVERWRITE="${CONFIRM_OVERWRITE:-false}"

if [[ ! -f "$DUMP_FILE" ]]; then
  echo "[restore] ERROR: Dump file not found: $DUMP_FILE" >&2
  exit 1
fi

CHECKSUM_FILE="${DUMP_FILE}.sha256"
if [[ -f "$CHECKSUM_FILE" ]]; then
  echo "[restore] Verifying SHA-256 checksum from ${CHECKSUM_FILE}"
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum -c "$CHECKSUM_FILE"
  else
    shasum -a 256 -c "$CHECKSUM_FILE"
  fi
fi

DB_EXISTS="$(psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='${TARGET_DB_NAME}'" || true)"

if [[ "$DB_EXISTS" == "1" ]]; then
  if [[ "$CONFIRM_OVERWRITE" != "true" ]]; then
    echo "[restore] ERROR: Target database '${TARGET_DB_NAME}' already exists. Set CONFIRM_OVERWRITE=true to restore into it." >&2
    exit 1
  fi
else
  echo "[restore] Creating target database '${TARGET_DB_NAME}'"
  createdb -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" "$TARGET_DB_NAME"
fi

echo "[restore] Ensuring PostGIS extension is enabled on '${TARGET_DB_NAME}'"
psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" -d "$TARGET_DB_NAME" -v ON_ERROR_STOP=1 \
  -c "CREATE EXTENSION IF NOT EXISTS postgis;"

echo "[restore] Running pg_restore into '${TARGET_DB_NAME}'"
pg_restore \
  --host="$DB_HOST" \
  --port="$DB_PORT" \
  --username="$DB_USERNAME" \
  --dbname="$TARGET_DB_NAME" \
  --no-owner \
  --clean \
  --if-exists \
  --exit-on-error \
  "$DUMP_FILE"

echo "[restore] Running post-restore schema and PostGIS integrity verification"
psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" -d "$TARGET_DB_NAME" -v ON_ERROR_STOP=1 <<'SQL'
SELECT PostGIS_Version() AS postgis_version;
SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT
  (SELECT COUNT(*) FROM users) AS users_count,
  (SELECT COUNT(*) FROM listings) AS listings_count,
  (SELECT COUNT(*) FROM admin_accounts) AS admin_accounts_count,
  (SELECT COUNT(*) FROM password_reset_requests) AS password_reset_count;
SQL

echo "[restore] Restore and verification completed successfully."
