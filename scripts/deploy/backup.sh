#!/bin/sh

set -eu
umask 077

echo "===== PostgreSQL Backup ====="

BACKUP_FILE="$BACKUP_DIR/devflow_$(date +%Y%m%d_%H%M%S)_${BUILD_NUMBER}_${IMAGE_TAG}.dump"

TEMP_FILE="${BACKUP_FILE}.tmp"

trap 'rm -f "$TEMP_FILE"' EXIT

docker exec dev-flow-postgres-1 \
    pg_dump -U devflow -d devflow -Fc \
    > "$TEMP_FILE"

test -s "$TEMP_FILE"

echo "===== Backup Validation ====="

docker exec -i dev-flow-postgres-1 \
    pg_restore -l < "$TEMP_FILE" > /dev/null

mv "$TEMP_FILE" "$BACKUP_FILE"

ls -lh "$BACKUP_FILE"

echo "Database Backup: SUCCESS"
