
pipeline {
    agent any

    options {
        disableConcurrentBuilds()
        timestamps()
        skipDefaultCheckout(true)
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '10'))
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

        stage('Docker Check') {
            steps {
                sh '''
                    docker ps
                    docker images
                '''
            }
        }
    }

    post {
        success {
            echo 'DevFlow pipeline succeeded.'
        }

        failure {
            echo 'DevFlow pipeline failed.'
        }

        always {
            echo 'DevFlow pipeline finished.'
        }
    }
}
