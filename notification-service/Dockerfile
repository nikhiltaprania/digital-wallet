# syntax=docker/dockerfile:1
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -pl notification-service -am -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre AS run
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
COPY --from=build /workspace/notification-service/target/*.jar app.jar
EXPOSE 8085
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=10 \
  CMD curl -fsS http://localhost:8085/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
