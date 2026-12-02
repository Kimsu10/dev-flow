#!/bin/sh

set -eu

echo "===== Preserve Rollback Images ====="

PREVIOUS_BACKEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-backend-1)

PREVIOUS_FRONTEND_ID=$(docker inspect \
    --format '{{.Image}}' \
    dev-flow-frontend-1)

docker tag \
    "$PREVIOUS_BACKEND_ID" \
    "${BACKEND_IMAGE}:rollback-${BUILD_NUMBER}"

docker tag \
    "$PREVIOUS_FRONTEND_ID" \
    "${FRONTEND_IMAGE}:rollback-${BUILD_NUMBER}"

echo "Rollback Images Preserved: SUCCESS"
