
pipeline {
    agent any

    options {
        disableConcurrentBuilds()
        timestamps()
        skipDefaultCheckout(true)
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }

    parameters {
        booleanParam(
            name: 'FORCE_DEPLOY_FAILURE',
            defaultValue: false,
            description: 'Force deployment failure to test automatic rollback.'
        )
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
                script {
                    env.DEPLOY_STARTED = 'false'
                    env.DEPLOY_COMPLETED = 'false'
                    env.ROLLBACK_ALLOWED = 'false'
                    env.ROLLBACK_STATUS = 'NOT_REQUIRED'
                }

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
                    env.GIT_SHA = sh(
                        script: 'git rev-parse --short=12 HEAD',
                        returnStdout: true
                    ).trim()

                    env.IMAGE_TAG = "${env.GIT_SHA}-${env.BUILD_NUMBER}"
                }

                echo "Git Commit: ${env.GIT_SHA}"
                echo "Build Number: ${env.BUILD_NUMBER}"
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

        CURRENT_FILE="$DEPLOY_STATE_DIR/current.env"
       PREVIOUS_CURRENT_FILE="$DEPLOY_STATE_DIR/previous-current-${BUILD_NUMBER}.env"
       test -s "$CURRENT_FILE"
       cp "$CURRENT_FILE" "${PREVIOUS_CURRENT_FILE}.tmp"
       chmod 600 "${PREVIOUS_CURRENT_FILE}.tmp"
       mv "${PREVIOUS_CURRENT_FILE}.tmp" "$PREVIOUS_CURRENT_FILE"
       echo "Previous Deployment Record Saved: SUCCESS"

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

            stage('Rollback Compatibility Check') {
            steps {
                script {
                    int result = sh(
                        returnStatus: true,
                        script: '''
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

                            echo "===== Flyway Migration Check ====="

                            if ! git diff --quiet "$PREVIOUS_SHA" HEAD -- \
                                backend/src/main/resources/db/migration/; then

                                echo "Flyway migration changed."
                                exit 1
                            fi

                            echo "Flyway Migration Check: SUCCESS"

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
                        '''
                    )

                    if (result == 0) {
                        env.ROLLBACK_ALLOWED = 'true'
                        echo 'Rollback compatibility checks passed.'
                    } else {
                        env.ROLLBACK_ALLOWED = 'false'
                        error('Rollback compatibility could not be verified.')
                    }
                }
            }
        }

    stage('Deploy') {
    steps {
        script {
            if (env.ROLLBACK_ALLOWED != 'true') {
                error('Deployment blocked: rollback compatibility not verified.')
            }

            env.DEPLOY_STARTED = 'true'

            echo "DEPLOY_STARTED: ${env.DEPLOY_STARTED}"
            echo "ROLLBACK_ALLOWED: ${env.ROLLBACK_ALLOWED}"
        }

        sh '''
            set -eu

            echo "===== DevFlow Deployment ====="
            echo "Deploying Version: $IMAGE_TAG"

	    echo "===== Environment File Recheck ====="

		set +x

		EXPECTED_ENV_HASH=$(sed -n 's/^ENV_FILE_HASH=//p' "$DEPLOY_STATE_DIR/previous-current-${BUILD_NUMBER}.env")
		ACTUAL_ENV_HASH=$(sha256sum "$DEPLOY_ENV_FILE")
		ACTUAL_ENV_HASH=${ACTUAL_ENV_HASH%% *}

		if [ -z "$EXPECTED_ENV_HASH" ] || [ "$EXPECTED_ENV_HASH" != "$ACTUAL_ENV_HASH" ]; then
		echo "Environment file changed before deployment."
		exit 1
		fi

	        set -x

	    echo "Environment File Recheck: SUCCESS"

	    docker compose \
                -p "$COMPOSE_PROJECT" \
                --env-file "$DEPLOY_ENV_FILE" \
                up -d --no-build --no-deps --pull never --force-recreate \
                backend frontend

            echo "===== Container Status ====="

            docker compose \
                -p "$COMPOSE_PROJECT" \
                --env-file "$DEPLOY_ENV_FILE" \
                ps

            echo "Deployment Command: SUCCESS"
        '''
    }
    }

        stage('Rollback Failure Simulation') {
            when {
                expression {
                    return params.FORCE_DEPLOY_FAILURE
                }
            }

            steps {
                echo '===== Rollback Failure Simulation ====='

                error('Intentional deployment failure for rollback testing.')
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

			printf '%s\\n' \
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

                '''
               script {
                    env.DEPLOY_COMPLETED = 'true'
                    echo "DEPLOY_COMPLETED: ${env.DEPLOY_COMPLETED}"
                }

        }
        }

    }

    post {
        success {
            echo 'DevFlow CI pipeline succeeded.'
            echo "Image Version: ${env.IMAGE_TAG}"
        }

    failure {
    echo 'DevFlow CI/CD pipeline failed.'

    script {
        if (
            env.DEPLOY_STARTED == 'true' &&
            env.DEPLOY_COMPLETED == 'false' &&
            env.ROLLBACK_ALLOWED == 'true'
        ) {
            env.ROLLBACK_STATUS = 'IN_PROGRESS'

            echo 'Automatic rollback started.'

            int rollbackResult = sh(
                returnStatus: true,
                script: '''
                    set -eu

                    echo "===== Automatic Rollback ====="

                    STATE_FILE="$DEPLOY_STATE_DIR/previous-${BUILD_NUMBER}.env"

                    test -s "$STATE_FILE"

                    EXPECTED_BACKEND_ID=$(sed -n 's/^PREVIOUS_BACKEND_ID=//p' "$STATE_FILE")
                    EXPECTED_FRONTEND_ID=$(sed -n 's/^PREVIOUS_FRONTEND_ID=//p' "$STATE_FILE")
                    EXPECTED_POSTGRES_ID=$(sed -n 's/^POSTGRES_ID=//p' "$STATE_FILE")

                    ROLLBACK_TAG="rollback-${BUILD_NUMBER}"

                    echo "Rollback Tag: $ROLLBACK_TAG"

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

                    echo "===== PostgreSQL Verification ====="

                    CURRENT_POSTGRES_ID=$(docker inspect \
                        --format '{{.Id}}' \
                        dev-flow-postgres-1)

                    test "$EXPECTED_POSTGRES_ID" = "$CURRENT_POSTGRES_ID"

                    echo "PostgreSQL Verification: SUCCESS"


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



                    echo "===== Restore Previous Containers ====="

                    IMAGE_TAG="$ROLLBACK_TAG" docker compose \
                        -p "$COMPOSE_PROJECT" \
                        --env-file "$DEPLOY_ENV_FILE" \
                        up -d --no-build --no-deps --pull never --force-recreate \
                        backend frontend

                    echo "Rollback Deployment Command: SUCCESS"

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


                '''
            )

            if (rollbackResult == 0) {
                env.ROLLBACK_STATUS = 'SUCCESS'

                echo 'Automatic rollback completed successfully.'
                echo 'Previous application version restored.'
                echo 'Original deployment failure remains recorded.'
            } else {
                env.ROLLBACK_STATUS = 'FAILED'

                echo 'Automatic rollback failed.'
                echo 'Manual recovery required.'
            }
        } else {
            env.ROLLBACK_STATUS = 'SKIPPED'

            echo 'Automatic rollback skipped.'
            echo "DEPLOY_STARTED: ${env.DEPLOY_STARTED}"
            echo "DEPLOY_COMPLETED: ${env.DEPLOY_COMPLETED}"
            echo "ROLLBACK_ALLOWED: ${env.ROLLBACK_ALLOWED}"
        }


    }
}

aborted {
    echo 'DevFlow CI/CD pipeline aborted.'

    script {
        if (env.DEPLOY_STARTED == 'true' &&
            env.DEPLOY_COMPLETED != 'true') {

            env.ROLLBACK_STATUS = 'MANUAL_RECOVERY_REQUIRED'

            echo 'Deployment was interrupted.'
            echo 'Container and deployment state verification required.'
            echo 'Manual recovery required.'

        } else {
            env.ROLLBACK_STATUS = 'NOT_REQUIRED'

            echo 'No incomplete deployment detected.'
        }
    }
}


cleanup {
    echo '===== Pipeline Final Status ====='

        echo "Build Result: ${currentBuild.currentResult}"
        echo "Image Version: ${env.IMAGE_TAG}"
        echo "DEPLOY_STARTED: ${env.DEPLOY_STARTED}"
        echo "DEPLOY_COMPLETED: ${env.DEPLOY_COMPLETED}"
        echo "ROLLBACK_ALLOWED: ${env.ROLLBACK_ALLOWED}"
        echo "ROLLBACK_STATUS: ${env.ROLLBACK_STATUS}"

        echo 'DevFlow CI/CD pipeline finished.'
    }
    }
}
