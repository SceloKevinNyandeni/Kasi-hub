#!/usr/bin/env bash
# Kasi Hub — Automated PostgreSQL + PostGIS Logical Backup Script
#
# Required env vars:
#   DB_HOST, DB_NAME, DB_USERNAME, PGPASSWORD (or ~/.pgpass)
# Optional env vars:
#   DB_PORT (default: 5432)
#   BACKUP_DIR (default: ./backups)
#   RETENTION_DAYS (default: 14)
#   BACKUP_S3_URI (e.g. s3://kasihub-db-backups/prod — enables off-site SSE-AES256 copy)

set -euo pipefail

DB_HOST="${DB_HOST:?DB_HOST is required}"
DB_PORT="${DB_PORT:-5432}"
DB_NAME="${DB_NAME:?DB_NAME is required}"
DB_USERNAME="${DB_USERNAME:?DB_USERNAME is required}"
BACKUP_DIR="${BACKUP_DIR:-./backups}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
BACKUP_S3_URI="${BACKUP_S3_URI:-}"

mkdir -p "$BACKUP_DIR"

TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
BACKUP_FILE="${BACKUP_DIR}/kasihub_${DB_NAME}_${TIMESTAMP}.dump"
CHECKSUM_FILE="${BACKUP_FILE}.sha256"

sha256_file() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1"
  else
    shasum -a 256 "$1"
  fi
}

echo "[backup] Starting logical backup of ${DB_NAME}@${DB_HOST}:${DB_PORT} -> ${BACKUP_FILE}"
pg_dump \
  --host="$DB_HOST" \
  --port="$DB_PORT" \
  --username="$DB_USERNAME" \
  --format=custom \
  --compress=9 \
  --no-password \
  --file="$BACKUP_FILE" \
  "$DB_NAME"

sha256_file "$BACKUP_FILE" > "$CHECKSUM_FILE"
echo "[backup] Backup complete ($(du -h "$BACKUP_FILE" | awk '{print $1}')). Checksum written to ${CHECKSUM_FILE}"

if [[ -n "$BACKUP_S3_URI" ]]; then
  echo "[backup] Uploading backup & checksum to ${BACKUP_S3_URI} (AES256 server-side encryption)"
  aws s3 cp "$BACKUP_FILE" "${BACKUP_S3_URI%/}/$(basename "$BACKUP_FILE")" --sse AES256
  aws s3 cp "$CHECKSUM_FILE" "${BACKUP_S3_URI%/}/$(basename "$CHECKSUM_FILE")" --sse AES256
fi

if [[ "$RETENTION_DAYS" =~ ^[0-9]+$ ]] && [[ "$RETENTION_DAYS" -gt 0 ]]; then
  echo "[backup] Pruning local backups older than ${RETENTION_DAYS} days in ${BACKUP_DIR}"
  find "$BACKUP_DIR" -type f \( -name 'kasihub_*.dump' -o -name 'kasihub_*.dump.sha256' \) -mtime +"$RETENTION_DAYS" -delete
fi

echo "$BACKUP_FILE"
