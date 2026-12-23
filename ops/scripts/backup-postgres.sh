#!/usr/bin/env bash
# Kasi Hub — PostgreSQL + PostGIS Logical Backup Script (Google Cloud Storage ready)
#
# Required env vars:
#   DB_HOST, DB_NAME, DB_USERNAME
#   Authentication: PGPASSWORD or ~/.pgpass (never printed or logged)
# Optional env vars:
#   DB_PORT        (default: 5432)
#   BACKUP_DIR     (default: ./backups)
#   RETENTION_DAYS (default: 14; set 0 to disable local pruning)
#   BACKUP_GCS_URI (e.g. gs://kasihub-db-backups/prod — uploads via gcloud storage using ADC/Workload Identity)
#
# Notes:
#   - Uses pg_dump --format=custom --no-owner --no-privileges for Cloud SQL portability.
#   - Writes atomically to a temporary file, verifies dump TOC with pg_restore --list,
#     computes SHA-256 and metadata before moving into place or uploading to GCS.
#   - Never overwrites an existing backup file unintentionally.

set -euo pipefail

DB_HOST="${DB_HOST:?DB_HOST is required}"
DB_PORT="${DB_PORT:-5432}"
DB_NAME="${DB_NAME:?DB_NAME is required}"
DB_USERNAME="${DB_USERNAME:?DB_USERNAME is required}"
BACKUP_DIR="${BACKUP_DIR:-./backups}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
BACKUP_GCS_URI="${BACKUP_GCS_URI:-}"

for cmd in pg_dump pg_restore psql; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "[backup] ERROR: Required PostgreSQL client tool not found in PATH: ${cmd}" >&2
    exit 1
  fi
done

if [[ -n "$BACKUP_GCS_URI" ]]; then
  if [[ "$BACKUP_GCS_URI" != gs://* ]]; then
    echo "[backup] ERROR: BACKUP_GCS_URI must start with gs:// (got invalid URI scheme)." >&2
    exit 1
  fi
  if ! command -v gcloud >/dev/null 2>&1; then
    echo "[backup] ERROR: BACKUP_GCS_URI is set, but gcloud CLI is not installed." >&2
    exit 1
  fi
fi

mkdir -p "$BACKUP_DIR"

PG_DUMP_VERSION="$(pg_dump --version | head -n 1)"
PG_SERVER_VERSION="$(psql --host="$DB_HOST" --port="$DB_PORT" --username="$DB_USERNAME" --dbname="$DB_NAME" --no-password -tAc "SHOW server_version;" 2>/dev/null || echo "unknown")"
PG_SERVER_MAJOR="$(echo "$PG_SERVER_VERSION" | sed -E 's/^([0-9]+).*/\1/' | grep -E '^[0-9]+$' || echo "unknown")"

TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
BASE_NAME="kasihub_${DB_NAME}_pg${PG_SERVER_MAJOR}_${TIMESTAMP}"
BACKUP_FILE="${BACKUP_DIR}/${BASE_NAME}.dump"
CHECKSUM_FILE="${BACKUP_FILE}.sha256"
META_FILE="${BACKUP_FILE}.meta"
TMP_FILE="${BACKUP_FILE}.tmp.$$"

cleanup() {
  rm -f "$TMP_FILE"
}
trap cleanup EXIT

if [[ -e "$BACKUP_FILE" || -e "$CHECKSUM_FILE" || -e "$META_FILE" ]]; then
  echo "[backup] ERROR: Refusing to overwrite existing backup artifact: ${BACKUP_FILE}" >&2
  exit 1
fi

sha256_file() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1"
  else
    shasum -a 256 "$1"
  fi
}

echo "[backup] Starting logical backup of database '${DB_NAME}' (PostgreSQL ${PG_SERVER_VERSION}) -> ${BACKUP_FILE}"
pg_dump \
  --host="$DB_HOST" \
  --port="$DB_PORT" \
  --username="$DB_USERNAME" \
  --format=custom \
  --compress=9 \
  --no-owner \
  --no-privileges \
  --no-password \
  --file="$TMP_FILE" \
  "$DB_NAME"

if [[ ! -s "$TMP_FILE" ]]; then
  echo "[backup] ERROR: Backup file is empty; aborting before publish/upload." >&2
  exit 1
fi

echo "[backup] Verifying archive integrity with pg_restore --list"
pg_restore --list "$TMP_FILE" >/dev/null

mv "$TMP_FILE" "$BACKUP_FILE"
sha256_file "$BACKUP_FILE" > "$CHECKSUM_FILE"

cat > "$META_FILE" <<EOF
timestamp_utc=${TIMESTAMP}
database_name=${DB_NAME}
pg_server_version=${PG_SERVER_VERSION}
pg_server_major=${PG_SERVER_MAJOR}
pg_dump_version=${PG_DUMP_VERSION}
archive_format=custom
flags=--no-owner --no-privileges
EOF

echo "[backup] Backup verified ($(du -h "$BACKUP_FILE" | awk '{print $1}')). Checksum: ${CHECKSUM_FILE}, Metadata: ${META_FILE}"

if [[ -n "$BACKUP_GCS_URI" ]]; then
  GCS_DEST="${BACKUP_GCS_URI%/}"
  echo "[backup] Uploading verified backup, checksum, and metadata to ${GCS_DEST}/ via gcloud storage"
  gcloud storage cp --no-clobber "$BACKUP_FILE" "${GCS_DEST}/$(basename "$BACKUP_FILE")"
  gcloud storage cp --no-clobber "$CHECKSUM_FILE" "${GCS_DEST}/$(basename "$CHECKSUM_FILE")"
  gcloud storage cp --no-clobber "$META_FILE" "${GCS_DEST}/$(basename "$META_FILE")"
fi

if [[ "$RETENTION_DAYS" =~ ^[0-9]+$ ]] && [[ "$RETENTION_DAYS" -gt 0 ]]; then
  echo "[backup] Pruning local backups older than ${RETENTION_DAYS} days in ${BACKUP_DIR}"
  find "$BACKUP_DIR" -type f \( -name 'kasihub_*.dump' -o -name 'kasihub_*.dump.sha256' -o -name 'kasihub_*.dump.meta' \) -mtime +"$RETENTION_DAYS" -delete
fi

echo "$BACKUP_FILE"
