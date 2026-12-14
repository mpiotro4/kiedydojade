# pom.xml pulls in ../frontend and ../db/migration, so the monorepo layout is kept
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY backend/ backend/
COPY frontend/ frontend/
COPY db/ db/
WORKDIR /src/backend
RUN ./mvnw -B -q -DskipTests package && cp adapter/target/kiedy-*-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:25-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl unzip \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /app.jar app.jar
COPY docker/entrypoint.sh entrypoint.sh
RUN chmod +x entrypoint.sh
EXPOSE 8134
ENTRYPOINT ["./entrypoint.sh"]
