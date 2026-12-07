# Heroku container build (heroku.yml). Locally: docker build -t kiedy . && docker run -p 8134:8134 ... kiedy
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
# pom.xml pulls in ../frontend and ../db/migration, so the monorepo layout is kept
COPY backend/ backend/
COPY frontend/ frontend/
COPY db/ db/
WORKDIR /src/backend
RUN ./mvnw -B -q -DskipTests package \
    && cp target/kiedy-*-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:25-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl unzip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /app.jar app.jar
COPY deploy/entrypoint.sh entrypoint.sh
RUN chmod +x entrypoint.sh
ENTRYPOINT ["./entrypoint.sh"]
