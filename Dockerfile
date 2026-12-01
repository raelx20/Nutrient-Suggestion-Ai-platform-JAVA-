# Build stage
# Build context is the repository root (see .dockerignore).
# The Maven module lives in vitaledge/, so all COPY paths are prefixed accordingly.
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY vitaledge/pom.xml .
RUN mvn -B -ntp dependency:go-offline
COPY vitaledge/src ./src
RUN mvn -B -ntp clean package -DskipTests

# Runtime stage
FROM eclipse-temurin:25-jre
WORKDIR /app
# curl is used only by the container HEALTHCHECK (real HTTP probe, not a port check).
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --home /app --shell /usr/sbin/nologin app
COPY --from=build /build/target/vitaledge-api-1.0.0.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
