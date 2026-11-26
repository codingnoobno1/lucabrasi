# syntax=docker/dockerfile:1.7
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -g 10001 lucabrasi && adduser -u 10001 -G lucabrasi -D lucabrasi \
    && mkdir -p /var/lib/lucabrasi/uploads \
    && chown -R 10001:10001 /var/lib/lucabrasi
WORKDIR /app
COPY --from=builder /build/target/lucabrasi-backend-*.jar /app/app.jar
USER 10001:10001
EXPOSE 8080

# Tuned for cheapest Azure Linux VMs (Standard_B1ms 2 GiB / Standard_B1s 1 GiB + swap)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=62.0 -XX:+UseSerialGC -Djava.security.egd=file:/dev/./urandom"
ENV APP_MEDIA_STORAGE_DIR="/var/lib/lucabrasi/uploads"

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
