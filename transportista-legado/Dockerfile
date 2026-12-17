FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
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
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,id=logired-maven,target=/root/.m2,sharing=locked \
    mvn -B -ntp -s /tmp/maven-settings.xml \
      -Daether.connector.http.retryHandler.count=6 \
      -Daether.connector.http.retryHandler.serviceUnavailable=429,503 \
      -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/target/legado.jar app.jar
COPY --from=build /src/target/lib ./lib
RUN useradd -r -u 10001 legado
USER 10001
EXPOSE 8090
ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "com.example.legado.LegadoApplication"]
