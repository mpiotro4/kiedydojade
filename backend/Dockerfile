# Build context is the repository root (the jar also packs frontend/ and db/migration/):
#   docker compose build app
# The frontend is built on the official Node image: the Node binary that frontend-maven-plugin downloads needs
# libatomic, which the Maven image does not have (npm ci then fails with exit code 127).
FROM node:26-slim AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY backend/pom.xml backend/pom.xml
RUN mvn -B -q -f backend/pom.xml dependency:go-offline
COPY backend/src backend/src
COPY frontend frontend
COPY --from=web /web/dist frontend/dist
COPY db db
RUN mvn -B -q -f backend/pom.xml -Dmaven.test.skip=true -Dskip.installnodenpm -Dskip.npm package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/backend/target/kiedy-*.jar app.jar
ENV KIEDY_GTFS_DIR=/data/gtfs
EXPOSE 8134
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
