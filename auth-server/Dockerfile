# syntax=docker/dockerfile:1
# Multi-stage build; context is the repo root. Copy the whole tree and build just this
# module with a cached local Maven repo — so adding a new module never edits this file.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -pl auth-server -am -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre AS run
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
COPY --from=build /workspace/auth-server/target/*.jar app.jar
EXPOSE 9000
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=10 \
  CMD curl -fsS http://localhost:9000/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
