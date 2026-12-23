#!/bin/bash
# Loads one archived day back into a database that has the schema (db/migration). Rows already there are left alone.
#   rclone copy gdrive:kiedydojade/2026-12/2026-12-21 ./2026-12-21 && deploy/restore.sh ./2026-12-21
set -euo pipefail
dir=$(readlink -f "${1:?usage: restore.sh <directory with the .csv.gz files of one day>}")
cd "$(dirname "$(readlink -f "$0")")/.."
read -ra PSQL <<<"${ARCHIVE_PSQL:-docker compose exec -T db psql -U ${KIEDY_DB_USER:-kiedy} -d kiedy}"

(cd "$dir" && md5sum -c --quiet MD5SUMS)

load() {   # <table>
    local file=$dir/$1.csv.gz columns insert select
    columns=$(gzip -dc "$file" | sed -n 1p)
    insert=$columns
    select=$columns
    echo "CREATE TEMP TABLE incoming (LIKE $1);"
    if [ "$1" = positions ]; then
        echo "ALTER TABLE incoming DROP COLUMN geom, ADD COLUMN lat float8, ADD COLUMN lon float8;"
        insert="${columns%,lat,lon},geom"
        select="${columns%,lat,lon},ST_SetSRID(ST_MakePoint(lon, lat), 4326)"
    fi
    echo "COPY incoming ($columns) FROM STDIN WITH (FORMAT csv, HEADER);"
    gzip -dc "$file"
    echo '\.'
    echo "INSERT INTO $1 ($insert) OVERRIDING SYSTEM VALUE SELECT $select FROM incoming ON CONFLICT DO NOTHING;"
    echo "DROP TABLE incoming;"
}

{
    for table in parking_lots timetable_shapes timetable_trips timetable_stop_times stop_passages forecasts \
                 positions parking_readings; do
        load "$table"
    done
} | "${PSQL[@]}" -X -q -v ON_ERROR_STOP=1 --single-transaction
echo "restored $dir"
