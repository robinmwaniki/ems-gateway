# syntax=docker/dockerfile:1

# ---- Build stage ----
FROM maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e AS build
WORKDIR /workspace
COPY pom.xml .

RUN --mount=type=cache,target=/root/.m2 \
    for attempt in 1 2 3; do \
      mvn --batch-mode --no-transfer-progress -q dependency:go-offline > /tmp/maven-dependency.log 2>&1; status=$?; \
      cat /tmp/maven-dependency.log; \
      if [ "$status" -eq 0 ]; then exit 0; fi; \
      if ! grep -Eqi 'status code: 429|Too Many Requests' /tmp/maven-dependency.log; then exit "$status"; fi; \
      if [ "$attempt" -eq 3 ]; then exit "$status"; fi; \
      sleep "$((attempt * 20))"; \
    done

COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    for attempt in 1 2 3; do \
      mvn --batch-mode --no-transfer-progress -q package -DskipTests > /tmp/maven-package.log 2>&1; status=$?; \
      cat /tmp/maven-package.log; \
      if [ "$status" -eq 0 ]; then exit 0; fi; \
      if ! grep -Eqi 'status code: 429|Too Many Requests' /tmp/maven-package.log; then exit "$status"; fi; \
      if [ "$attempt" -eq 3 ]; then exit "$status"; fi; \
      sleep "$((attempt * 20))"; \
    done

# ---- Runtime stage ----
FROM eclipse-temurin:21-jre@sha256:deee19a121792ea973a52def16ed7c845f981a594df0d6a2720023b0d1ea256b
RUN apt-get update \
    && apt-get install --yes --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app \
    && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build --chown=app:app /workspace/target/*.jar app.jar

USER app
EXPOSE 9000

ENV SPRING_PROFILES_ACTIVE=prod \
    GATEWAY_PORT=9000 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Duser.timezone=Africa/Nairobi"

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
    CMD curl --fail --silent --show-error http://127.0.0.1:9000/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
