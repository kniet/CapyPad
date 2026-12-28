# syntax=docker/dockerfile:1

FROM maven:3.9.16-eclipse-temurin-21 AS builder
WORKDIR /build
COPY . .
# Tests and SpotBugs run in the verify job of .github/workflows/backend.yml, not here:
# `docker build` has no Docker socket, so Testcontainers cannot start Postgres.
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp clean package -DskipTests
RUN mv target/capypad-*.jar /build/app.jar

FROM eclipse-temurin:21-jre AS runtime
RUN apt-get update && apt-get install -y --no-install-recommends curl \
	&& rm -rf /var/lib/apt/lists/*
RUN useradd --system --create-home --shell /usr/sbin/nologin capypad
USER capypad
WORKDIR /app
COPY --from=builder --chown=capypad:capypad /build/app.jar /app/app.jar
ENV JAVA_OPTS="-Xmx512m"
# Overridden by the healthcheck in compose.yaml — keep both identical.
HEALTHCHECK --interval=10s --timeout=5s --retries=6 --start-period=60s \
	CMD curl -f http://127.0.0.1:8080/actuator/health || exit 1
# Out of memory ends the process, so the restart policy brings the app back instead of leaving it half alive. Here and
# not in JAVA_OPTS, so that overriding those cannot drop it.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -XX:+ExitOnOutOfMemoryError -jar /app/app.jar"]
