#!/usr/bin/env bash
set -euo pipefail

# Automated PostgreSQL compressed custom-format backup with SHA-256 integrity manifest and retention pruning.

PGHOST="${PGHOST:-127.0.0.1}"
PGPORT="${PGPORT:-5432}"
PGUSER="${PGUSER:-tutorflow}"
PGDATABASE="${PGDATABASE:-tutorflow}"
BACKUP_DIR="${BACKUP_DIR:-./backups}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"

mkdir -p "$BACKUP_DIR"

TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
BACKUP_FILE="${BACKUP_DIR}/tutorflow_${PGDATABASE}_${TIMESTAMP}.dump"
SHA_FILE="${BACKUP_FILE}.sha256"

pg_dump -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" \
  --format=custom --compress=6 --no-owner --no-privileges \
  -f "$BACKUP_FILE" "$PGDATABASE"

if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$BACKUP_FILE" > "$SHA_FILE"
else
  shasum -a 256 "$BACKUP_FILE" > "$SHA_FILE"
fi

# Prune backups older than retention window
find "$BACKUP_DIR" -type f -name "tutorflow_${PGDATABASE}_*.dump*" -mtime +"$RETENTION_DAYS" -delete 2>/dev/null || true

echo "BACKUP_OK file=${BACKUP_FILE} sha=$(cut -d ' ' -f1 "$SHA_FILE")"
