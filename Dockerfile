# syntax=docker/dockerfile:1

# ---- Build stage ----
# Pinned Maven + Java 17 image (no floating "latest" tag).
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /build

# Copy only the POM first so dependency resolution is cached across builds
# when only source files change.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
# Tests are validated separately via `mvn clean verify` in CI/local workflow;
# skipped here to keep image builds fast and focused on packaging.
RUN mvn -B -q clean package -DskipTests

# ---- Runtime stage ----
# Pinned, minimal Java 17 JRE-only image (no floating "latest" tag).
FROM eclipse-temurin:17-jre-alpine AS runtime

# curl is required for the container HEALTHCHECK below; this is the only
# package added to keep the runtime image minimal.
RUN apk add --no-cache curl

# Run as a non-root user.
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app

COPY --from=build /build/target/url-shortener-*.jar app.jar

USER app

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
    CMD curl -f http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
