#!/bin/sh

set -eu

echo "===== Deployment Precheck ====="

test -r "$DEPLOY_ENV_FILE"
test -w "$BACKUP_DIR"
test -w "$DEPLOY_STATE_DIR"

echo "===== Compose Validation ====="

docker compose \
    -p "$COMPOSE_PROJECT" \
    --env-file "$DEPLOY_ENV_FILE" \
    config --quiet

docker compose \
    -p "$COMPOSE_PROJECT" \
    --env-file "$DEPLOY_ENV_FILE" \
    config --images

echo "===== Image Validation ====="

docker image inspect \
    "${BACKEND_IMAGE}:${IMAGE_TAG}" \
    --format '{{.Id}}'

docker image inspect \
    "${FRONTEND_IMAGE}:${IMAGE_TAG}" \
    --format '{{.Id}}'

echo "===== PostgreSQL Validation ====="

test "$(docker inspect \
    --format '{{.State.Health.Status}}' \
    dev-flow-postgres-1)" = "healthy"

echo "Deployment Precheck: SUCCESS"
