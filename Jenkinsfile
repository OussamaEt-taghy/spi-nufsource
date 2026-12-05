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
        // Builder BuildKit isole (driver docker-container) : l'image n'entre jamais dans le Docker local,
        // donc l'image des conteneurs en marche n'est pas remplacee et Watchtower peut les recreer.
        BUILDER = 'nufsource-ci'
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
                // Construit seulement (verification de chaque branche) ; le resultat reste dans le cache du builder.
                sh '''
                    docker buildx inspect "$BUILDER" >/dev/null 2>&1 || docker buildx create --name "$BUILDER" --driver docker-container
                    docker buildx build --builder "$BUILDER" --pull .
                '''
            }
        }

        // TODO: stages de tests / analyse (tests unitaires, Trivy, ...) ici, avant le push.

        stage('Push image') {
            when {
                branch 'develop'
            }
            steps {
                // Reconstruit depuis le cache du builder et pousse directement sur Docker Hub.
                withCredentials([usernamePassword(credentialsId: 'dockerhub-credentials',
                        usernameVariable: 'DOCKERHUB_USER', passwordVariable: 'DOCKERHUB_TOKEN')]) {
                    sh '''
                        echo "$DOCKERHUB_TOKEN" | docker login -u "$DOCKERHUB_USER" --password-stdin
                        docker buildx build --builder "$BUILDER" --push -t "$IMAGE" .
                    '''
                }
            }
        }
    }
    post {
        always {
            sh 'docker logout || true'
            // Pas de "docker image prune" : Watchtower nettoie les anciennes images (WATCHTOWER_CLEANUP).
        }
    }
}
