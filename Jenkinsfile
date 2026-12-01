
pipeline {
    agent any

    options {
        disableConcurrentBuilds()
        timestamps()
        skipDefaultCheckout(true)
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }

    environment {
	BACKEND_IMAGE = 'devflow-backend'
	FRONTEND_IMAGE = 'devflow-frontend'	
    
	COMPOSE_PROJECT = 'dev-flow'
	DEPLOY_ENV_FILE = '/etc/devflow/.env'
	BACKUP_DIR = '/var/backups/devflow'
        DEPLOY_STATE_DIR = '/var/lib/devflow'
    }

    stages {
        stage('Environment Check') {
            steps {
                sh '''
                    echo "===== Jenkins Environment ====="
                    whoami
                    pwd

                    git --version
                    docker --version
                    docker compose version
                '''
            }
        }

        stage('Checkout') {
            steps {
                checkout scm

                sh 'git log -1 --oneline'
            }
        }

        stage('Source Check') {
            steps {
                sh '''
                    echo "===== Deployment Files ====="

                    ls -l compose.yaml
                    ls -l backend/Dockerfile
                    ls -l backend/.dockerignore
                    ls -l frontend/Dockerfile
                    ls -l frontend/.dockerignore
                    ls -l frontend/nginx.conf
                '''
            }
        }

        stage('Prepare Version') {
            steps {
                script {
                    env.IMAGE_TAG = sh(
                        script: 'git rev-parse --short=12 HEAD',
                        returnStdout: true
                    ).trim()
                }

                echo "Image Version: ${env.IMAGE_TAG}"
            }
        }

        stage('Backend Test & Build') {
            steps {
                sh '''
                    docker build \
                        --progress=plain \
                        --no-cache-filter build \
                        -t "${BACKEND_IMAGE}:${IMAGE_TAG}" \
                        ./backend
                '''
            }
        }

        stage('Frontend Test & Build') {
            steps {
                sh '''
                    docker build \
                        --progress=plain \
                        --no-cache-filter build \
                        -t "${FRONTEND_IMAGE}:${IMAGE_TAG}" \
                        ./frontend
                '''
            }
        }

        stage('Image Verification') {
            steps {
                sh '''
                    echo "===== Backend Image ====="
                    docker image inspect \
                        "${BACKEND_IMAGE}:${IMAGE_TAG}" \
                        --format '{{.Id}}'

                    echo "===== Frontend Image ====="
                    docker image inspect \
                        "${FRONTEND_IMAGE}:${IMAGE_TAG}" \
                        --format '{{.Id}}'

                    echo "===== Docker Images ====="
                    docker images
                '''
            }
        }
    

    stage('Deployment Precheck') {
    steps {
        sh '''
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
        '''
        }
    }

    stage('Database Backup') {
    steps {
        sh '''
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
        '''
        }
    }

    stage('Save Previous Version') {
    steps {
        sh '''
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

            printf '%s\\n' \
                "PREVIOUS_BACKEND=$PREVIOUS_BACKEND" \
                "PREVIOUS_FRONTEND=$PREVIOUS_FRONTEND" \
                "PREVIOUS_BACKEND_ID=$PREVIOUS_BACKEND_ID" \
                "PREVIOUS_FRONTEND_ID=$PREVIOUS_FRONTEND_ID" \
                "POSTGRES_ID=$POSTGRES_ID" \
                > "${STATE_FILE}.tmp"

            mv "${STATE_FILE}.tmp" "$STATE_FILE"

            cat "$STATE_FILE"

            echo "Previous Version Saved: SUCCESS"
        '''
        }
    }

	stage('Preserve Rollback Images') {
            steps {
                sh '''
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
                '''
            }
        }

        stage('Deploy') {
            steps {
                sh '''
                    set -eu

                    echo "===== DevFlow Deployment ====="
                    echo "Deploying Version: $IMAGE_TAG"

                    docker compose \
                        -p "$COMPOSE_PROJECT" \
                        --env-file "$DEPLOY_ENV_FILE" \
                        up -d \
                        --no-build \
                        --no-deps \
                        --pull never \
                        --force-recreate \
                        backend frontend

                    echo "===== Container Status ====="

                    docker compose \
                        -p "$COMPOSE_PROJECT" \
                        --env-file "$DEPLOY_ENV_FILE" \
                        ps

                    echo "Deployment: SUCCESS"
                '''
            }
        }

        stage('Health Check') {
            steps {
                sh '''
                    set -eu

                    echo "===== DevFlow Health Check ====="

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
                            exit 0
                        fi

                        sleep 5

                    done

                    echo "Application Health Check: FAILED"
                    exit 1
                '''
            }
        }

        stage('Save Deployment Version') {
            steps {
                sh '''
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

                    CURRENT_FILE="$DEPLOY_STATE_DIR/current.env"

                    printf '%s\\n' \
                        "IMAGE_TAG=$IMAGE_TAG" \
                        "BUILD_NUMBER=$BUILD_NUMBER" \
                        "DEPLOYED_AT=$(date -Iseconds)" \
                        "BACKEND_ID=$CURRENT_BACKEND_ID" \
                        "FRONTEND_ID=$CURRENT_FRONTEND_ID" \
                        "POSTGRES_ID=$CURRENT_POSTGRES_ID" \
                        > "${CURRENT_FILE}.tmp"

                    mv "${CURRENT_FILE}.tmp" "$CURRENT_FILE"

                    cat "$CURRENT_FILE"

                    echo "Deployment Version Saved: SUCCESS"
                '''
            }
        }

    }

    post {
        success {
            echo 'DevFlow CI pipeline succeeded.'
            echo "Image Version: ${env.IMAGE_TAG}"
        }

        failure {
            echo 'DevFlow CI pipeline failed.'
        }

        always {
            echo 'DevFlow CI pipeline finished.'
        }
    }
}
