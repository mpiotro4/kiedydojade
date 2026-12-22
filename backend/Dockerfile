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

FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /build
# Maven Central sometimes answers 429 Too Many Requests to the shared CI runners: wait and retry longer than the
# default (3 tries, 5 s apart) instead of failing the build
ENV MAVEN_OPTS="-Daether.connector.http.retryHandler.count=8 -Daether.connector.http.retryHandler.interval=15000 -Daether.connector.http.retryHandler.intervalMax=120000"
COPY backend/pom.xml backend/pom.xml
COPY backend/domain/pom.xml backend/domain/pom.xml
COPY backend/core/pom.xml backend/core/pom.xml
COPY backend/adapter/pom.xml backend/adapter/pom.xml
COPY backend/app/pom.xml backend/app/pom.xml
# the modules' own artifacts are built below, not downloaded
RUN mvn -B -q -f backend/pom.xml dependency:go-offline -DexcludeReactor=true
COPY backend/domain/src backend/domain/src
COPY backend/core/src backend/core/src
COPY backend/adapter/src backend/adapter/src
COPY backend/app/src backend/app/src
COPY frontend frontend
COPY --from=web /web/dist frontend/dist
COPY db db
# -DskipTests, not -Dmaven.test.skip: the adapter tests depend on kiedy-core's test-jar, which is only built when
# test sources are compiled (the tests themselves still do not run)
RUN mvn -B -q -f backend/pom.xml -DskipTests -Dskip.installnodenpm -Dskip.npm package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/backend/app/target/kiedy-*.jar app.jar
ENV KIEDY_GTFS_DIR=/data/gtfs
EXPOSE 8134
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
