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

FROM eclipse-temurin:25-jre AS run
# Ubuntu's security fixes that the base image does not carry yet. pebble is a service manager that comes with the base
# image; nothing here uses it, and its old Go libraries have known holes.
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/* /usr/bin/pebble
WORKDIR /app
COPY --from=build /build/backend/app/target/kiedy-*.jar app.jar
ENV KIEDY_GTFS_DIR=/data/gtfs
# Runs as an unprivileged user. /data is the only place it writes to; a volume mounted there has to belong to this uid
# (docker-compose.yml: the data-owner service sees to it).
RUN useradd --system --uid 10001 --user-group --no-create-home kiedy && mkdir /data && chown kiedy:kiedy /data
USER 10001:10001
EXPOSE 8134
# the planner page is a static file: it answers as soon as the web server is up, without touching the database.
# Plain bash, because the JRE image ships without curl.
HEALTHCHECK --interval=30s --timeout=5s --start-period=3m --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/localhost/8134 && printf 'GET / HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && head -n1 <&3 | grep -q ' 200'"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
