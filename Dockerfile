# Multi-stage production Dockerfile for Kasi Hub Spring Boot backend (Google Cloud Run ready)
FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /app

COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

COPY src src
RUN ./mvnw -B clean package -DskipTests \
    && cp /app/target/kasiHub-*.jar /app/app.jar \
    && java -Djarmode=tools -jar /app/app.jar extract --destination /app/extracted

FROM eclipse-temurin:25-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S appgroup && adduser -S appuser -G appgroup
COPY --from=build /app/extracted /app

# Build AppCDS archive (matched to Render Free's SerialGC runtime) for faster cold starts on 0.1 CPU.
# Cloud Run keeps its default JAVA_OPTS without referencing app.jsa, leaving Cloud Run behaviour unchanged.
RUN java -XX:+UseSerialGC -XX:ArchiveClassesAtExit=/app/app.jsa \
      -Dspring.context.exit=onRefresh \
      -Dspring.flyway.enabled=false \
      -Dspring.jpa.hibernate.ddl-auto=none \
      -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
      -Dspring.datasource.url=jdbc:postgresql://127.0.0.1:5432/kasi_hub \
      -Dspring.datasource.username=cds_training \
      -Dspring.datasource.password=cds_training \
      -Dspring.datasource.hikari.initialization-fail-timeout=-1 \
      -Dspring.datasource.hikari.minimum-idle=0 \
      -jar /app/app.jar || true \
    && test -s /app/app.jsa \
    && chown -R appuser:appgroup /app

USER appuser
ENV PORT=8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
EXPOSE 8080

# Local/Compose container healthcheck (Cloud Run & Render use their own configured HTTP probes on $PORT)
HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT:-8080}/actuator/health/liveness" || exit 1

ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS} -Djava.security.egd=file:/dev/./urandom -jar /app/app.jar"]
