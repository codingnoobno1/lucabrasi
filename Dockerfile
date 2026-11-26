# syntax=docker/dockerfile:1.7
# Luca Brasi International — Production Spring Boot Backend + Native Thymeleaf Admin UI
# Tuned for 4 GiB Azure VM (container limit 1024m, JVM heap 128m..512m, metaspace 192m).

FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache wget ca-certificates \
    && addgroup -g 10001 lucabrasi \
    && adduser -u 10001 -G lucabrasi -D lucabrasi \
    && mkdir -p /var/lib/lucabrasi/uploads \
    && chown -R 10001:10001 /var/lib/lucabrasi

WORKDIR /app
COPY --from=builder --chown=10001:10001 /build/target/lucabrasi-backend-*.jar /app/app.jar

USER 10001:10001
EXPOSE 8080

ENV SPRING_PROFILES_ACTIVE="prod"
ENV JAVA_TOOL_OPTIONS="-Xms128m -Xmx512m -XX:+UseSerialGC -XX:MaxMetaspaceSize=192m -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"
ENV APP_MEDIA_STORAGE_DIR="/var/lib/lucabrasi/uploads"

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health/readiness || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
