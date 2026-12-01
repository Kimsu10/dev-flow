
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
