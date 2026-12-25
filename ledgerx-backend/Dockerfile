# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk AS builder
WORKDIR /workspace

# Cache Maven wrapper and dependencies first for faster rebuilds.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -DskipTests dependency:go-offline

COPY src/ src/
RUN ./mvnw -B -DskipTests package

FROM eclipse-temurin:25-jre AS runtime
WORKDIR /app

# Run as non-root user for container hardening.
RUN groupadd --system ledgerx && useradd --system --gid ledgerx --create-home ledgerx

COPY --from=builder /workspace/target/*.jar /app/ledgerx-backend.jar
RUN chown ledgerx:ledgerx /app/ledgerx-backend.jar

USER ledgerx
EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0"

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=5 \
  CMD curl -fsS http://localhost:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-jar", "/app/ledgerx-backend.jar"]
