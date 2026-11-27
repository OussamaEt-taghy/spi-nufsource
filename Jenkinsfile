pipeline {
    agent any
    options {
        buildDiscarder(logRotator(numToKeepStr: '20'))
        disableConcurrentBuilds()
        timeout(time: 30, unit: 'MINUTES')
    }
    environment {
        IMAGE = 'oussamaettaghy/nufsource-keycloak'
        BUILD_TAG_NUMBERED = "dev-${env.BUILD_NUMBER}"
        DOCKER_BUILDKIT = '1'
    }
    stages {
        stage('Checkout') {
            steps {
                checkout scm
            }
        }
        stage('Build image') {
            steps {
                // Le Dockerfile compile le jar (Maven) puis l'installe dans Keycloak.
                sh 'docker build --pull -t "$IMAGE:$BUILD_TAG_NUMBERED" -t "$IMAGE:dev" .'
            }
        }

        // TODO: stages de tests / analyse (tests unitaires, Trivy, ...) ici, avant le push.

        stage('Push image') {
            when {
                branch 'develop'
            }
            steps {
                withCredentials([usernamePassword(credentialsId: 'dockerhub-credentials',
                        usernameVariable: 'DOCKERHUB_USER', passwordVariable: 'DOCKERHUB_TOKEN')]) {
                    sh '''
                        echo "$DOCKERHUB_TOKEN" | docker login -u "$DOCKERHUB_USER" --password-stdin
                        docker push "$IMAGE:$BUILD_TAG_NUMBERED"
                        docker push "$IMAGE:dev"
                    '''
                }
            }
        }
    }
    post {
        always {
            sh 'docker logout || true'
            // Retire seulement le tag numerote ; "dev" reste utilise par le compose local.
            sh 'docker image rm "$IMAGE:$BUILD_TAG_NUMBERED" || true'
        }
    }
}
