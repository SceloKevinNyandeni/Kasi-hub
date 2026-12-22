#!/usr/bin/env bash
# Kasi Hub — Non-Destructive Disaster Recovery (DR) Restore Drill
#
# Performs a full logical backup of DB_NAME, restores it into an isolated temporary
# database, verifies Flyway + PostGIS spatial queries, cleans up the temporary DB,
# and reports elapsed RTO seconds.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DB_HOST="${DB_HOST:?DB_HOST is required}"
DB_PORT="${DB_PORT:-5432}"
DB_NAME="${DB_NAME:?DB_NAME is required}"
DB_USERNAME="${DB_USERNAME:?DB_USERNAME is required}"
DRILL_DB="${DB_NAME}_dr_drill_$(date -u +%Y%m%d%H%M%S)"
TMP_BACKUP_DIR="$(mktemp -d)"

cleanup() {
  echo "[dr-drill] Cleaning up temporary drill database '${DRILL_DB}' and temp backup dir"
  dropdb --if-exists -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" "$DRILL_DB" >/dev/null 2>&1 || true
  rm -rf "$TMP_BACKUP_DIR"
}
trap cleanup EXIT

START_EPOCH="$(date +%s)"

echo "[dr-drill] Step 1/3: Executing backup..."
DUMP_FILE="$(BACKUP_DIR="$TMP_BACKUP_DIR" RETENTION_DAYS=0 BACKUP_S3_URI="" "${SCRIPT_DIR}/backup-postgres.sh" | tail -n 1)"

echo "[dr-drill] Step 2/3: Restoring backup into isolated drill DB '${DRILL_DB}'..."
TARGET_DB_NAME="$DRILL_DB" CONFIRM_OVERWRITE=true "${SCRIPT_DIR}/restore-postgres.sh" "$DUMP_FILE"

echo "[dr-drill] Step 3/3: Verifying PostGIS ST_DWithin spatial query on restored data..."
psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" -d "$DRILL_DB" -v ON_ERROR_STOP=1 -c "
  SELECT COUNT(*) AS soweto_5km_active_listings
  FROM listings
  WHERE is_active = true
    AND ST_DWithin(
      location::geography,
      ST_SetSRID(ST_MakePoint(27.9345, -26.2361), 4326)::geography,
      5000
    );
"

END_EPOCH="$(date +%s)"
ELAPSED=$((END_EPOCH - START_EPOCH))
echo "[dr-drill] PASS — End-to-end backup + restore + PostGIS verification completed in ${ELAPSED}s."
