FROM eclipse-temurin:25-jdk-noble AS build

WORKDIR /workspace

COPY services/commerce-api/.mvn services/commerce-api/.mvn
COPY services/commerce-api/mvnw services/commerce-api/mvnw
COPY services/commerce-api/pom.xml services/commerce-api/pom.xml

RUN chmod +x services/commerce-api/mvnw \
    && services/commerce-api/mvnw -B -f services/commerce-api/pom.xml -DskipTests dependency:go-offline

COPY services/commerce-api/src services/commerce-api/src

RUN services/commerce-api/mvnw -B -f services/commerce-api/pom.xml -DskipTests package

FROM eclipse-temurin:25-jre-noble AS runtime

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg curl \
    && rm -rf /var/lib/apt/lists/*

COPY --from=build /workspace/services/commerce-api/target/commerce-api-0.0.1-SNAPSHOT.jar /app/commerce-api.jar

EXPOSE 8081

# curl is installed above. Liveness only: it must not flap when Redis/mail/Elasticsearch are down.
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
    CMD curl -fsS "http://127.0.0.1:${API_PORT:-${PORT:-8081}}/actuator/health/liveness" || exit 1

ENTRYPOINT ["java", "-jar", "/app/commerce-api.jar"]
