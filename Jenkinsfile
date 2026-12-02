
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
                sh 'sh -x scripts/deploy/precheck.sh'
            }
        }

        stage('Database Backup') {
            steps {
                sh 'sh -x scripts/deploy/backup.sh'
            }
        }

        stage('Save Previous Version') {
            steps {
                sh 'sh -x scripts/deploy/save-previous.sh'
            }
        }

        stage('Preserve Rollback Images') {
            steps {
                sh 'sh -x scripts/deploy/preserve-images.sh'
            }
        }

        stage('Rollback Compatibility Check') {
            steps {
                script {
                    int result = sh(
                        returnStatus: true,
                        script: 'sh -x scripts/deploy/compatibility-check.sh'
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

                sh 'sh -x scripts/deploy/deploy.sh'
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
                sh 'sh -x scripts/deploy/health-check.sh'
            }
        }

        stage('Save Deployment Version') {
            steps {
                sh 'sh -x scripts/deploy/save-version.sh'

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
                        script: 'sh -x scripts/deploy/rollback.sh'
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
