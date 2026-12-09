FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,id=logired-maven,target=/root/.m2,sharing=locked \
    mvn -B -ntp -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/target/legado.jar app.jar
COPY --from=build /src/target/lib ./lib
RUN useradd -r -u 10001 legado
USER 10001
EXPOSE 8090
ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "com.example.legado.LegadoApplication"]
