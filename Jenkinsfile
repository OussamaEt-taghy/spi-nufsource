pipeline {
    agent any
    options {
        buildDiscarder(logRotator(numToKeepStr: '20'))
        disableConcurrentBuilds()
        timeout(time: 30, unit: 'MINUTES')
    }
    environment {
        // Tag statique : chaque build remplace "dev" sur Docker Hub (surveille par Watchtower).
        IMAGE = 'oussamaettaghy/nufsource-keycloak:dev'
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
                sh 'docker build --pull -t "$IMAGE" .'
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
                        docker push "$IMAGE"
                    '''
                }
            }
        }
    }
    post {
        always {
            sh 'docker logout || true'
            // Pas de "docker image prune" ici : il supprimerait l'image des conteneurs en marche
            // et Watchtower ne pourrait plus les recreer. Watchtower nettoie lui-meme (WATCHTOWER_CLEANUP).
        }
    }
}
