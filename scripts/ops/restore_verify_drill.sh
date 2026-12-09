#!/usr/bin/env bash
set -euo pipefail

# Automated non-destructive restore verification drill:
# 1. Verifies backup SHA-256 checksum.
# 2. Creates an isolated scratch database.
# 3. Restores the custom-format pg_dump artifact cleanly.
# 4. Verifies Flyway version and representative table row parity, then drops the scratch DB.

if [ "$#" -lt 1 ]; then
  echo "Usage: $0 <path-to-backup.dump>" >&2
  exit 1
fi

BACKUP_FILE="$1"
SHA_FILE="${BACKUP_FILE}.sha256"
PGHOST="${PGHOST:-127.0.0.1}"
PGPORT="${PGPORT:-5432}"
PGUSER="${PGUSER:-tutorflow}"
ADMIN_USER="${ADMIN_USER:-$PGUSER}"
SOURCE_DB="${SOURCE_DB:-tutorflow}"
DRILL_DB="tutorflow_restore_drill_$(date -u +%Y%m%d%H%M%S)"

if [ ! -f "$BACKUP_FILE" ]; then
  echo "ERROR: Backup file not found: $BACKUP_FILE" >&2
  exit 1
fi

if [ -f "$SHA_FILE" ]; then
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum -c "$SHA_FILE" >/dev/null
  else
    shasum -a 256 -c "$SHA_FILE" >/dev/null
  fi
fi

cleanup() {
  psql -h "$PGHOST" -p "$PGPORT" -U "$ADMIN_USER" -d postgres \
    -c "DROP DATABASE IF EXISTS ${DRILL_DB};" >/dev/null 2>&1 || true
}
trap cleanup EXIT

psql -h "$PGHOST" -p "$PGPORT" -U "$ADMIN_USER" -d postgres \
  -c "CREATE DATABASE ${DRILL_DB} OWNER ${PGUSER};" >/dev/null

pg_restore -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$DRILL_DB" \
  --no-owner --no-privileges --exit-on-error "$BACKUP_FILE"

SRC_TENANTS="$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$SOURCE_DB" -tAc "SELECT COUNT(*) FROM tenants;")"
DRILL_TENANTS="$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$DRILL_DB" -tAc "SELECT COUNT(*) FROM tenants;")"
SRC_STUDENTS="$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$SOURCE_DB" -tAc "SELECT COUNT(*) FROM students;")"
DRILL_STUDENTS="$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$DRILL_DB" -tAc "SELECT COUNT(*) FROM students;")"
FLYWAY_VER="$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$DRILL_DB" -tAc "SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank DESC LIMIT 1;")"

if [ "$SRC_TENANTS" != "$DRILL_TENANTS" ] || [ "$SRC_STUDENTS" != "$DRILL_STUDENTS" ]; then
  echo "RESTORE_DRILL_MISMATCH src_tenants=${SRC_TENANTS} drill_tenants=${DRILL_TENANTS} src_students=${SRC_STUDENTS} drill_students=${DRILL_STUDENTS}" >&2
  exit 1
fi

echo "RESTORE_DRILL_OK flyway_version=${FLYWAY_VER} tenants=${DRILL_TENANTS} students=${DRILL_STUDENTS}"
