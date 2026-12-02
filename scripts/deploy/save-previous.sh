#!/bin/sh

set -eu
umask 077

echo "===== Save Previous Version ====="

PREVIOUS_BACKEND=$(docker inspect \
    --format '{{.Config.Image}}' \
    dev-flow-backend-1)

PREVIOUS_FRONTEND=$(docker inspect \
    --format '{{.Config.Image}}' \
    dev-flow-frontend-1)

PREVIOUS_BACKEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-backend-1)

PREVIOUS_FRONTEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-frontend-1)

POSTGRES_ID=$(docker inspect \
    --format '{{.Id}}' \
    dev-flow-postgres-1)

STATE_FILE="$DEPLOY_STATE_DIR/previous-${BUILD_NUMBER}.env"

printf '%s\n' \
    "PREVIOUS_BACKEND=$PREVIOUS_BACKEND" \
    "PREVIOUS_FRONTEND=$PREVIOUS_FRONTEND" \
    "PREVIOUS_BACKEND_ID=$PREVIOUS_BACKEND_ID" \
    "PREVIOUS_FRONTEND_ID=$PREVIOUS_FRONTEND_ID" \
    "POSTGRES_ID=$POSTGRES_ID" \
    > "${STATE_FILE}.tmp"

mv "${STATE_FILE}.tmp" "$STATE_FILE"

cat "$STATE_FILE"

CURRENT_FILE="$DEPLOY_STATE_DIR/current.env"
PREVIOUS_CURRENT_FILE="$DEPLOY_STATE_DIR/previous-current-${BUILD_NUMBER}.env"

test -s "$CURRENT_FILE"

cp "$CURRENT_FILE" "${PREVIOUS_CURRENT_FILE}.tmp"

chmod 600 "${PREVIOUS_CURRENT_FILE}.tmp"

mv "${PREVIOUS_CURRENT_FILE}.tmp" "$PREVIOUS_CURRENT_FILE"

echo "Previous Deployment Record Saved: SUCCESS"

echo "Previous Version Saved: SUCCESS"
