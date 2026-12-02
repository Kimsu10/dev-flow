#!/bin/sh

# Container ID
get_container_id() {
    docker inspect --format '{{.Id}}' "$1"
}

# Running container image ID
get_container_image_id() {
    docker inspect --format '{{.Image}}' "$1"
}

# Docker image ID
get_image_id() {
    docker image inspect --format '{{.Id}}' "$1"
}

# Deployment state value
read_state_value() {
    sed -n "s/^${2}=//p" "$1"
}

# Environment file verification
verify_env_hash() (
    set +x

    EXPECTED_HASH=$(read_state_value "$1" ENV_FILE_HASH) || exit 1
    ACTUAL_HASH=$(sha256sum "$DEPLOY_ENV_FILE") || exit 1
    ACTUAL_HASH=${ACTUAL_HASH%% *}

    if [ -z "$EXPECTED_HASH" ] || [ "$EXPECTED_HASH" != "$ACTUAL_HASH" ]; then
        echo "Environment file changed or hash is missing."
        exit 1
    fi

    echo "Environment File Verification: SUCCESS"
)

# Application health check
wait_for_health() {
    for attempt in $(seq 1 30); do

        echo "Health Check Attempt: $attempt / 30"

        RESPONSE=$(docker exec dev-flow-frontend-1 \
            wget -q -T 3 -O - \
            http://127.0.0.1/api/health \
            2>/dev/null || true)

        if echo "$RESPONSE" | grep -Eq '"status"[[:space:]]*:[[:space:]]*"UP"' \
            && echo "$RESPONSE" | grep -Eq '"database"[[:space:]]*:[[:space:]]*"UP"'; then

            echo "$RESPONSE"
            echo "Application Health Check: SUCCESS"
            return 0
        fi

        sleep 5
    done

    echo "Application Health Check: FAILED"
    return 1
}

# Deploy application containers
deploy_containers() {
    IMAGE_TAG="$1" docker compose \
        -p "$COMPOSE_PROJECT" \
        --env-file "$DEPLOY_ENV_FILE" \
        up -d --no-build --no-deps --pull never --force-recreate \
        backend frontend
}
