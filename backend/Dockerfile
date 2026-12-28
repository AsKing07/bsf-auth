# Image de bsf-auth (BSF-96) : elle sert en local, sans installer Java, et servira au déploiement (ADR-006).
# Aucun secret ici : toute la configuration arrive au démarrage, par des variables d'environnement.
#
# Images de base épinglées par empreinte. Pour changer de version de Java : changer l'étiquette ET l'empreinte.

# 1. Construire. Les tests ne tournent pas ici : c'est le rôle de la CI.
FROM eclipse-temurin:25.0.5.1_2-jdk-noble@sha256:4b8048a40721206a8880e8cd3a6a699fb3d94be4afb5c8ff587bbd8b303149a1 AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src/main src/main
# Le cache garde les dépendances d'une construction à l'autre, sans les mettre dans l'image.
RUN --mount=type=cache,target=/root/.m2 sh mvnw -B -ntp package -Dmaven.test.skip=true
# Sépare les bibliothèques, qui changent peu, de notre code : une nouvelle version n'envoie que ce qui a changé.
RUN java -Djarmode=tools -jar target/bsf-auth-*.jar extract --layers --launcher --destination layers

# 2. Exécuter : Java sans ses outils de développement, et ni les sources ni Maven.
FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
WORKDIR /app
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/spring-boot-loader/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
# Le service n'est pas administrateur du conteneur, et ne peut pas modifier ses propres fichiers.
RUN useradd --uid 10001 --no-create-home bsf-auth
USER 10001
# Dans un conteneur, 127.0.0.1 ne serait joignable par personne : c'est la publication du port qui limite l'accès.
ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 9000
# La moitié de la mémoire du conteneur pour les données de Java : le reste sert à Java lui-même.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+ExitOnOutOfMemoryError", "org.springframework.boot.loader.launch.JarLauncher"]
