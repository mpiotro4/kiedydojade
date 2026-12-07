# Build context is the repository root (the jar also packs frontend/ and db/migration/):
#   docker compose build app
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY backend/pom.xml backend/pom.xml
RUN mvn -B -q -f backend/pom.xml dependency:go-offline
COPY backend/src backend/src
COPY frontend frontend
COPY db db
RUN mvn -B -q -f backend/pom.xml -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/backend/target/kiedy-*.jar app.jar
ENV KIEDY_GTFS_DIR=/data/gtfs
EXPOSE 8134
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
