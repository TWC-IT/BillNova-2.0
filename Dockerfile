# syntax=docker/dockerfile:1

# ───────────── Stage 1: build the Spring Boot jar ─────────────
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# Cache dependencies first (re-runs only when pom.xml changes)
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline

COPY src ./src
# Tests are skipped: BillnovaApplicationTests needs a live PostgreSQL + env vars
RUN --mount=type=cache,target=/root/.m2 mvn -B -q clean package -DskipTests \
 && cp target/Billnova-*.jar app.jar

# ───────────── Stage 2: slim runtime image ─────────────
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# fontconfig + DejaVu: safety net for PDF (OpenHTMLToPDF) invoice rendering
RUN apk add --no-cache fontconfig ttf-dejavu tzdata \
 && addgroup -S billnova && adduser -S billnova -G billnova \
 && mkdir -p /app/logs && chown -R billnova:billnova /app

COPY --from=build --chown=billnova:billnova /build/app.jar app.jar

USER billnova

# application.yaml has no default for the profile, so set one here.
# Prod profile reads PROD_DB_HOST / PROD_DB_PORT / PROD_DB_NAME / PROD_DB_USERNAME / PROD_DB_PASSWORD
ENV SPRING_PROFILES_ACTIVE=prod \
    SERVER_PORT=8080 \
    TZ=Asia/Kolkata \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD wget -qO- http://localhost:${SERVER_PORT}/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
