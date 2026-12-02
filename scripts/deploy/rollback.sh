#!/bin/sh

set -eu

echo "===== Automatic Rollback ====="

STATE_FILE="$DEPLOY_STATE_DIR/previous-${BUILD_NUMBER}.env"

test -s "$STATE_FILE"

EXPECTED_BACKEND_ID=$(sed -n 's/^PREVIOUS_BACKEND_ID=//p' "$STATE_FILE")
EXPECTED_FRONTEND_ID=$(sed -n 's/^PREVIOUS_FRONTEND_ID=//p' "$STATE_FILE")
EXPECTED_POSTGRES_ID=$(sed -n 's/^POSTGRES_ID=//p' "$STATE_FILE")

ROLLBACK_TAG="rollback-${BUILD_NUMBER}"

echo "Rollback Tag: $ROLLBACK_TAG"

# Rollback Image Verification

echo "===== Rollback Image Verification ====="

ACTUAL_BACKEND_ID=$(docker image inspect \
    --format '{{.Id}}' \
    "${BACKEND_IMAGE}:${ROLLBACK_TAG}")

ACTUAL_FRONTEND_ID=$(docker image inspect \
    --format '{{.Id}}' \
    "${FRONTEND_IMAGE}:${ROLLBACK_TAG}")

test "$EXPECTED_BACKEND_ID" = "$ACTUAL_BACKEND_ID"
test "$EXPECTED_FRONTEND_ID" = "$ACTUAL_FRONTEND_ID"

echo "Rollback Image Verification: SUCCESS"

# PostgreSQL Verification

echo "===== PostgreSQL Verification ====="

CURRENT_POSTGRES_ID=$(docker inspect \
    --format '{{.Id}}' \
    dev-flow-postgres-1)

test "$EXPECTED_POSTGRES_ID" = "$CURRENT_POSTGRES_ID"

echo "PostgreSQL Verification: SUCCESS"

# Environment File Verification

echo "===== Rollback Environment File Check ====="

set +x

EXPECTED_ENV_HASH=$(sed -n 's/^ENV_FILE_HASH=//p' "$DEPLOY_STATE_DIR/previous-current-${BUILD_NUMBER}.env")
ACTUAL_ENV_HASH=$(sha256sum "$DEPLOY_ENV_FILE")
ACTUAL_ENV_HASH=${ACTUAL_ENV_HASH%% *}

if [ -z "$EXPECTED_ENV_HASH" ] || [ "$EXPECTED_ENV_HASH" != "$ACTUAL_ENV_HASH" ]; then
    echo "Environment file changed. Automatic rollback blocked."
    exit 1
fi

set -x

echo "Rollback Environment File Check: SUCCESS"

# Restore Previous Containers

echo "===== Restore Previous Containers ====="

IMAGE_TAG="$ROLLBACK_TAG" docker compose \
    -p "$COMPOSE_PROJECT" \
    --env-file "$DEPLOY_ENV_FILE" \
    up -d --no-build --no-deps --pull never --force-recreate \
    backend frontend

echo "Rollback Deployment Command: SUCCESS"

# Rollback Health Check

echo "===== Rollback Health Check ====="

HEALTHY=false

for attempt in $(seq 1 30); do

    echo "Rollback Health Check: $attempt / 30"

    RESPONSE=$(docker exec dev-flow-frontend-1 \
        wget -q -T 3 -O - \
        http://127.0.0.1/api/health \
        2>/dev/null || true)

    if echo "$RESPONSE" | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"' \
        && echo "$RESPONSE" | grep -Eq '"database"[[:space:]]*:[[:space:]]*"UP"'; then

        echo "$RESPONSE"
        HEALTHY=true
        break
    fi

    sleep 5
done

if [ "$HEALTHY" != "true" ]; then
    echo "Rollback Health Check: FAILED"
    exit 1
fi

echo "Rollback Health Check: SUCCESS"

# Rollback Container Verification

echo "===== Rollback Container Verification ====="

RESTORED_BACKEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-backend-1)

RESTORED_FRONTEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-frontend-1)

RESTORED_POSTGRES_ID=$(docker inspect \
    --format '{{.Id}}' \
    dev-flow-postgres-1)

test "$EXPECTED_BACKEND_ID" = "$RESTORED_BACKEND_ID"
test "$EXPECTED_FRONTEND_ID" = "$RESTORED_FRONTEND_ID"
test "$EXPECTED_POSTGRES_ID" = "$RESTORED_POSTGRES_ID"

echo "Rollback Container Verification: SUCCESS"

# Restore Previous Deployment Record

echo "===== Restore Previous Deployment Record ====="

CURRENT_FILE="$DEPLOY_STATE_DIR/current.env"
PREVIOUS_CURRENT_FILE="$DEPLOY_STATE_DIR/previous-current-${BUILD_NUMBER}.env"

test -s "$PREVIOUS_CURRENT_FILE"

umask 077

cp "$PREVIOUS_CURRENT_FILE" "${CURRENT_FILE}.tmp"

chmod 600 "${CURRENT_FILE}.tmp"

mv "${CURRENT_FILE}.tmp" "$CURRENT_FILE"

echo "Previous Deployment Record Restored: SUCCESS"

echo "===== Automatic Rollback: SUCCESS ====="
