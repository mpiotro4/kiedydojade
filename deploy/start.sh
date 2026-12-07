#!/bin/sh
# Adapts the Heroku environment to what application.yml reads, then starts the app.
set -eu

# Heroku Postgres: DATABASE_URL=postgres://user:pass@host:port/db  ->  JDBC settings
if [ -n "${DATABASE_URL:-}" ]; then
  rest=${DATABASE_URL#*://}
  creds=${rest%%@*}
  hostpart=${rest#*@}
  export KIEDY_DB_USER=${creds%%:*}
  export KIEDY_DB_PASSWORD=${creds#*:}
  export KIEDY_DB_URL="jdbc:postgresql://${hostpart}?sslmode=require"
fi

# Heroku assigns the port at runtime
export SERVER_PORT=${PORT:-8134}

# The filesystem is ephemeral and dynos restart daily, so this also refreshes the nightly feed
export KIEDY_GTFS_DIR=${KIEDY_GTFS_DIR:-${HOME:-/app}/data/gtfs}
if [ ! -d "$KIEDY_GTFS_DIR" ]; then
  mkdir -p "$KIEDY_GTFS_DIR"
  curl -fsSL https://mkuran.pl/gtfs/warsaw.zip -o /tmp/warsaw.zip
  if command -v unzip >/dev/null; then unzip -q /tmp/warsaw.zip -d "$KIEDY_GTFS_DIR"; else (cd "$KIEDY_GTFS_DIR" && jar xf /tmp/warsaw.zip); fi
  rm /tmp/warsaw.zip
fi

exec java -XX:MaxRAMPercentage=75 -jar backend/target/kiedy-*.jar
