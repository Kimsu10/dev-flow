#!/bin/sh

set -eu

. "$(dirname "$0")/common.sh"

echo "===== DevFlow Deployment ====="
echo "Deploying Version: $IMAGE_TAG"

echo "===== Environment File Recheck ====="

verify_env_hash \
    "$DEPLOY_STATE_DIR/previous-current-${BUILD_NUMBER}.env"

deploy_containers "$IMAGE_TAG"

echo "===== Container Status ====="

docker compose \
    -p "$COMPOSE_PROJECT" \
    --env-file "$DEPLOY_ENV_FILE" \
    ps

echo "Deployment Command: SUCCESS"
