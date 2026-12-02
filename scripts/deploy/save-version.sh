#!/bin/sh

set -eu
umask 077

echo "===== Deployment Verification ====="

STATE_FILE="$DEPLOY_STATE_DIR/previous-${BUILD_NUMBER}.env"

PREVIOUS_POSTGRES_ID=$(sed -n 's/^POSTGRES_ID=//p' "$STATE_FILE")

CURRENT_POSTGRES_ID=$(docker inspect \
    --format '{{.Id}}' \
    dev-flow-postgres-1)

test "$PREVIOUS_POSTGRES_ID" = "$CURRENT_POSTGRES_ID"

EXPECTED_BACKEND_ID=$(docker image inspect \
    --format '{{.Id}}' \
    "${BACKEND_IMAGE}:${IMAGE_TAG}")

EXPECTED_FRONTEND_ID=$(docker image inspect \
    --format '{{.Id}}' \
    "${FRONTEND_IMAGE}:${IMAGE_TAG}")

CURRENT_BACKEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-backend-1)

CURRENT_FRONTEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-frontend-1)

test "$EXPECTED_BACKEND_ID" = "$CURRENT_BACKEND_ID"
test "$EXPECTED_FRONTEND_ID" = "$CURRENT_FRONTEND_ID"

echo "===== Deployment Environment Verification ====="

set +x

EXPECTED_ENV_HASH=$(sed -n 's/^ENV_FILE_HASH=//p' "$DEPLOY_STATE_DIR/previous-current-${BUILD_NUMBER}.env")
ACTUAL_ENV_HASH=$(sha256sum "$DEPLOY_ENV_FILE")
ACTUAL_ENV_HASH=${ACTUAL_ENV_HASH%% *}

if [ -z "$EXPECTED_ENV_HASH" ] || [ "$EXPECTED_ENV_HASH" != "$ACTUAL_ENV_HASH" ]; then
    echo "Environment file changed during deployment."
    exit 1
fi

echo "Deployment Environment Verification: SUCCESS"

CURRENT_FILE="$DEPLOY_STATE_DIR/current.env"

printf '%s\n' \
    "IMAGE_TAG=$IMAGE_TAG" \
    "GIT_SHA=$GIT_SHA" \
    "BUILD_NUMBER=$BUILD_NUMBER" \
    "DEPLOYED_AT=$(date -Iseconds)" \
    "BACKEND_ID=$CURRENT_BACKEND_ID" \
    "FRONTEND_ID=$CURRENT_FRONTEND_ID" \
    "POSTGRES_ID=$CURRENT_POSTGRES_ID" \
    "ENV_FILE_HASH=$EXPECTED_ENV_HASH" \
    > "${CURRENT_FILE}.tmp"

chmod 600 "${CURRENT_FILE}.tmp"

mv "${CURRENT_FILE}.tmp" "$CURRENT_FILE"

set -x

sed '/^ENV_FILE_HASH=/d' "$CURRENT_FILE"

echo "Deployment Version Saved: SUCCESS"
