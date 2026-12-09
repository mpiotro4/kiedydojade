#!/bin/sh
# Downloads the GTFS feed on first start (the directory is a volume, so it survives restarts).
set -eu
export KIEDY_GTFS_DIR=${KIEDY_GTFS_DIR:-/app/data/gtfs}
if [ ! -f "$KIEDY_GTFS_DIR/trips.txt" ]; then
  mkdir -p "$KIEDY_GTFS_DIR"
  curl -fsSL https://mkuran.pl/gtfs/warsaw.zip -o /tmp/warsaw.zip
  unzip -qo /tmp/warsaw.zip -d "$KIEDY_GTFS_DIR"
  rm /tmp/warsaw.zip
fi
exec java -XX:MaxRAMPercentage=75 -jar app.jar
