#!/usr/bin/env bash
# Kasi Hub — Safe PostgreSQL + PostGIS Restore Script (Cloud SQL compatible)
#
# Usage:
#   # Dry-run / inspection mode (no changes made to target DB):
#   DRY_RUN=true DB_HOST=<HOST> DB_USERNAME=postgres TARGET_DB_NAME=kasi_hub \
#     ./ops/scripts/restore-postgres.sh ./backups/<file>.dump
#
#   # Restore into a fresh empty database (safe default; does NOT pass --clean):
#   DB_HOST=<HOST> DB_USERNAME=postgres TARGET_DB_NAME=kasi_hub \
#     ./ops/scripts/restore-postgres.sh ./backups/<file>.dump
#
# Safety guarantees:
#   - Never defaults to --clean or --if-exists.
#   - Filters PostGIS extension/system objects out of the restore TOC so Cloud SQL
#     cloudsqlsuperuser does not fail attempting to DROP/CREATE PostGIS or spatial_ref_sys.
#   - Refuses to restore into a non-empty database unless CONFIRM_NON_EMPTY_TARGET=YES_I_UNDERSTAND.
#   - Verifies file integrity, SHA-256 checksum (when present), and reports client/server PG versions.
#   - Never prints passwords or connection strings containing credentials.

set -euo pipefail

DRY_RUN="${DRY_RUN:-false}"
if [[ "${1:-}" == "--dry-run" ]]; then
  DRY_RUN="true"
  shift
fi

DUMP_FILE="${1:?Usage: restore-postgres.sh [--dry-run] <path-to-dump-file>}"
DB_HOST="${DB_HOST:?DB_HOST is required}"
DB_PORT="${DB_PORT:-5432}"
DB_USERNAME="${DB_USERNAME:?DB_USERNAME is required}"
TARGET_DB_NAME="${TARGET_DB_NAME:?TARGET_DB_NAME is required}"
CONFIRM_NON_EMPTY_TARGET="${CONFIRM_NON_EMPTY_TARGET:-}"
CREATE_TARGET_DB="${CREATE_TARGET_DB:-false}"

for cmd in pg_restore psql; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "[restore] ERROR: Required PostgreSQL client tool not found in PATH: ${cmd}" >&2
    exit 1
  fi
done

if [[ ! -f "$DUMP_FILE" || ! -s "$DUMP_FILE" ]]; then
  echo "[restore] ERROR: Dump file not found or empty: ${DUMP_FILE}" >&2
  exit 1
fi

if [[ "$TARGET_DB_NAME" == "postgres" || "$TARGET_DB_NAME" == "template0" || "$TARGET_DB_NAME" == "template1" ]]; then
  echo "[restore] ERROR: Refusing to restore into PostgreSQL system database '${TARGET_DB_NAME}'." >&2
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
else
  echo "[restore] WARNING: No companion checksum file (${CHECKSUM_FILE}) found; proceeding with archive TOC verification."
fi

RAW_TOC="$(mktemp)"
FILTERED_TOC="$(mktemp)"
cleanup() {
  rm -f "$RAW_TOC" "$FILTERED_TOC"
}
trap cleanup EXIT

echo "[restore] Inspecting archive TOC with pg_restore --list"
pg_restore --list "$DUMP_FILE" > "$RAW_TOC"

# Exclude PostGIS/plpgsql extension DDL and spatial_ref_sys rows so Cloud SQL
# cloudsqlsuperuser does not fail on extension ownership/permission checks.
grep -Ev '(EXTENSION[[:space:]]+-[[:space:]]+(postgis|plpgsql)\b|COMMENT[[:space:]]+-[[:space:]]+EXTENSION[[:space:]]+(postgis|plpgsql)\b|TABLE DATA[[:space:]]+public[[:space:]]+spatial_ref_sys\b)' "$RAW_TOC" > "$FILTERED_TOC"

TOTAL_ITEMS="$(grep -cvE '^[[:space:]]*(;|$)' "$RAW_TOC" || true)"
KEPT_ITEMS="$(grep -cvE '^[[:space:]]*(;|$)' "$FILTERED_TOC" || true)"
SKIPPED_ITEMS="$((TOTAL_ITEMS - KEPT_ITEMS))"

PG_RESTORE_VERSION="$(pg_restore --version | head -n 1)"
echo "[restore] Local client: ${PG_RESTORE_VERSION}"
echo "[restore] Archive TOC items: total=${TOTAL_ITEMS}, restoring=${KEPT_ITEMS}, skipped_extension_items=${SKIPPED_ITEMS}"

META_FILE="${DUMP_FILE}.meta"
if [[ -f "$META_FILE" ]]; then
  echo "[restore] Backup metadata (${META_FILE}):"
  sed 's/^/  /' "$META_FILE"
fi

if [[ "$DRY_RUN" == "true" ]]; then
  echo "[restore] DRY RUN complete. Target database '${TARGET_DB_NAME}' was NOT modified."
  echo "[restore] Ensure target PostgreSQL major version is >= source dump major version and PostGIS is pre-enabled."
  exit 0
fi

TARGET_SERVER_VERSION="$(psql --host="$DB_HOST" --port="$DB_PORT" --username="$DB_USERNAME" --dbname=postgres --no-password -tAc "SHOW server_version;")"
echo "[restore] Target PostgreSQL server version: ${TARGET_SERVER_VERSION}"

if [[ -f "$META_FILE" ]]; then
  SRC_MAJOR="$(grep -E '^pg_server_major=' "$META_FILE" | cut -d= -f2 || true)"
  TGT_MAJOR="$(echo "$TARGET_SERVER_VERSION" | sed -E 's/^([0-9]+).*/\1/' || true)"
  if [[ "$SRC_MAJOR" =~ ^[0-9]+$ && "$TGT_MAJOR" =~ ^[0-9]+$ && "$SRC_MAJOR" -gt "$TGT_MAJOR" ]]; then
    echo "[restore] WARNING: Source dump major version (${SRC_MAJOR}) is newer than target server (${TGT_MAJOR})." >&2
    echo "[restore] WARNING: Cross-major downgrade restores can fail; prefer matching target PostgreSQL major version." >&2
  fi
fi

DB_EXISTS="$(psql --host="$DB_HOST" --port="$DB_PORT" --username="$DB_USERNAME" --dbname=postgres --no-password -tAc "SELECT 1 FROM pg_database WHERE datname='${TARGET_DB_NAME}'" || true)"

if [[ "$DB_EXISTS" != "1" ]]; then
  if [[ "$CREATE_TARGET_DB" != "true" ]]; then
    echo "[restore] ERROR: Target database '${TARGET_DB_NAME}' does not exist. Create it first (or pass CREATE_TARGET_DB=true)." >&2
    exit 1
  fi
  echo "[restore] Creating fresh target database '${TARGET_DB_NAME}'"
  createdb --host="$DB_HOST" --port="$DB_PORT" --username="$DB_USERNAME" --no-password "$TARGET_DB_NAME"
fi

EXISTING_TABLES="$(psql --host="$DB_HOST" --port="$DB_PORT" --username="$DB_USERNAME" --dbname="$TARGET_DB_NAME" --no-password -tAc "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' AND table_name <> 'spatial_ref_sys';")"

if [[ "${EXISTING_TABLES:-0}" -gt 0 ]]; then
  if [[ "$CONFIRM_NON_EMPTY_TARGET" != "YES_I_UNDERSTAND" ]]; then
    echo "[restore] ERROR: Target database '${TARGET_DB_NAME}' already contains ${EXISTING_TABLES} application table(s)." >&2
    echo "[restore] Refusing to restore into a non-empty database. Restore into a fresh database, or explicitly set CONFIRM_NON_EMPTY_TARGET=YES_I_UNDERSTAND." >&2
    exit 1
  fi
fi

echo "[restore] Ensuring PostGIS extension is enabled on '${TARGET_DB_NAME}' (requires cloudsqlsuperuser/superuser)"
psql --host="$DB_HOST" --port="$DB_PORT" --username="$DB_USERNAME" --dbname="$TARGET_DB_NAME" --no-password -v ON_ERROR_STOP=1 \
  -c "CREATE EXTENSION IF NOT EXISTS postgis;"

echo "[restore] Running pg_restore (--no-owner --no-privileges, filtered TOC, no --clean) into '${TARGET_DB_NAME}'"
pg_restore \
  --host="$DB_HOST" \
  --port="$DB_PORT" \
  --username="$DB_USERNAME" \
  --dbname="$TARGET_DB_NAME" \
  --no-owner \
  --no-privileges \
  --no-password \
  --exit-on-error \
  --use-list="$FILTERED_TOC" \
  "$DUMP_FILE"

echo "[restore] Running post-restore read-only schema and PostGIS verification"
psql --host="$DB_HOST" --port="$DB_PORT" --username="$DB_USERNAME" --dbname="$TARGET_DB_NAME" --no-password -v ON_ERROR_STOP=1 <<'SQL'
SELECT PostGIS_Version() AS postgis_version;
SELECT version, description, checksum, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT table_name FROM information_schema.tables
 WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
 ORDER BY table_name;
SQL

echo "[restore] Restore complete. Remember to apply least-privilege role GRANTs for kasihub_app / kasihub_migrator (see docs/PRODUCTION_DEPLOYMENT.md)."
