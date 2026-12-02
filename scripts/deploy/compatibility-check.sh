#!/bin/sh

set -eu

echo "===== Rollback Compatibility Check ====="

CURRENT_FILE="$DEPLOY_STATE_DIR/current.env"

test -r "$CURRENT_FILE"

PREVIOUS_SHA=$(sed -n 's/^GIT_SHA=//p' "$CURRENT_FILE")

if [ -z "$PREVIOUS_SHA" ]; then
    PREVIOUS_SHA=$(sed -n 's/^IMAGE_TAG=//p' "$CURRENT_FILE")
fi

echo "Previous Git SHA: $PREVIOUS_SHA"
echo "Current Git SHA: $GIT_SHA"

test -n "$PREVIOUS_SHA"

git rev-parse --verify "${PREVIOUS_SHA}^{commit}" > /dev/null

# Container Identity Check

EXPECTED_BACKEND_ID=$(sed -n 's/^BACKEND_ID=//p' "$CURRENT_FILE")
EXPECTED_FRONTEND_ID=$(sed -n 's/^FRONTEND_ID=//p' "$CURRENT_FILE")
EXPECTED_POSTGRES_ID=$(sed -n 's/^POSTGRES_ID=//p' "$CURRENT_FILE")

ACTUAL_BACKEND_ID=$(docker inspect --format '{{.Image}}' dev-flow-backend-1)
ACTUAL_FRONTEND_ID=$(docker inspect --format '{{.Image}}' dev-flow-frontend-1)
ACTUAL_POSTGRES_ID=$(docker inspect --format '{{.Id}}' dev-flow-postgres-1)

echo "===== Container Identity Check ====="

test "$EXPECTED_BACKEND_ID" = "$ACTUAL_BACKEND_ID"
test "$EXPECTED_FRONTEND_ID" = "$ACTUAL_FRONTEND_ID"
test "$EXPECTED_POSTGRES_ID" = "$ACTUAL_POSTGRES_ID"

echo "Container Identity Check: SUCCESS"

# Flyway Migration Check

echo "===== Flyway Migration Check ====="

if ! git diff --quiet "$PREVIOUS_SHA" HEAD -- \
    backend/src/main/resources/db/migration/; then

    echo "Flyway migration changed."
    exit 1
fi

echo "Flyway Migration Check: SUCCESS"

# Deployment Configuration Check

echo "===== Deployment Configuration Check ====="

if ! git diff --quiet "$PREVIOUS_SHA" HEAD -- \
    compose.yaml \
    backend/src/main/resources/application.yml \
    backend/Dockerfile \
    frontend/Dockerfile \
    frontend/nginx.conf; then

    echo "Deployment configuration changed."
    exit 1
fi

echo "Deployment Configuration Check: SUCCESS"

# Environment File Check

echo "===== Environment File Check ====="

set +x

EXPECTED_ENV_HASH=$(sed -n 's/^ENV_FILE_HASH=//p' "$CURRENT_FILE")
ACTUAL_ENV_HASH=$(sha256sum "$DEPLOY_ENV_FILE")
ACTUAL_ENV_HASH=${ACTUAL_ENV_HASH%% *}

if [ -z "$EXPECTED_ENV_HASH" ] || [ "$EXPECTED_ENV_HASH" != "$ACTUAL_ENV_HASH" ]; then
    echo "Environment file changed or hash is missing."
    exit 1
fi

set -x

echo "Environment File Check: SUCCESS"
echo "Rollback Compatibility Check: SUCCESS"
