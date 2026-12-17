# syntax=docker/dockerfile:1.7
# ---------------------------------------------------------------------------
# DA2Back - imagen de produccion/demo (multi-stage)
#   Etapa 1: compila con Maven + JDK 17 (se omiten tests: los corre el pipeline de CI)
#   Etapa 2: JRE 17 minimo, usuario no-root
# ---------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
# Mirror oficial de Google de Maven Central (evita HTTP 429 en runners de GitHub Actions).
RUN printf '%s\n' \
    '<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.0.0 https://maven.apache.org/xsd/settings-1.0.0.xsd">' \
    '  <mirrors>' \
    '    <mirror>' \
    '      <id>google-maven-central</id>' \
    '      <name>GCS Maven Central mirror</name>' \
    '      <url>https://maven-central.storage-download.googleapis.com/maven2</url>' \
    '      <mirrorOf>central</mirrorOf>' \
    '    </mirror>' \
    '  </mirrors>' \
    '</settings>' > /tmp/maven-settings.xml
COPY pom.xml ./
COPY src ./src
# Cache de ~/.m2 entre builds (BuildKit). -Djacoco.skip: no hace falta cobertura en la imagen.
RUN --mount=type=cache,id=logired-maven,target=/root/.m2,sharing=locked \
    mvn -B -ntp -s /tmp/maven-settings.xml \
      -Daether.connector.http.retryHandler.count=6 \
      -Daether.connector.http.retryHandler.serviceUnavailable=429,503 \
      -DskipTests -Djacoco.skip=true clean package \
    && cp target/*.jar /build/app.jar

FROM eclipse-temurin:17-jre-alpine AS runtime
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build --chown=app:app /build/app.jar /app/app.jar
USER app
EXPOSE 8081
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
# /actuator/health exige rol ADMIN en SecurityConfig: se chequea que el puerto responda.
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=12 \
    CMD nc -z 127.0.0.1 8081 || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
