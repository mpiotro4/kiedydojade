#!/bin/bash
# Nightly archive, run by cron on the server (deploy/README.md, "Archive"). Every finished day goes to
# $ARCHIVE_REMOTE (an rclone remote, e.g. Google Drive) as gzipped CSV; days older than $ARCHIVE_KEEP_DAYS are then
# deleted from the database, each one only after its files are confirmed on the remote. Safe to run again at any time.
#
#   <remote>/2026-12/2026-12-21/<table>.csv.gz   the day's rows (restore with deploy/restore.sh)
#                              /MD5SUMS          checksums of those files
#                              /counts.csv       row counts; written last, so it marks a complete day
#   <remote>/_previous/...                       earlier versions of files that were uploaded again
#
# Settings come from the environment or from .env:
#   ARCHIVE_REMOTE      required, e.g. gdrive:kiedydojade
#   ARCHIVE_KEEP_DAYS   days that stay in the database (default 60; the forecast reads 28)
#   ARCHIVE_PING_URL    optional, called after a run with no errors (e.g. a healthchecks.io check)
set -euo pipefail
export LC_ALL=C
cd "$(dirname "$(readlink -f "$0")")/.."

# .env is not sourced: AUTH_HASH and other values in it are not valid shell
setting() {
    local value=${!1:-}
    if [ -z "$value" ] && [ -f .env ]; then
        value=$(sed -n "s/^$1=//p" .env | tail -1 | tr -d "\"'\r")
    fi
    printf '%s' "${value:-${2:-}}"
}
REMOTE=$(setting ARCHIVE_REMOTE)
KEEP_DAYS=$(setting ARCHIVE_KEEP_DAYS 60)
PING_URL=$(setting ARCHIVE_PING_URL)
DB_USER=$(setting KIEDY_DB_USER kiedy)
[ -n "$REMOTE" ] || { echo "ARCHIVE_REMOTE is not set (.env)" >&2; exit 2; }
REMOTE=${REMOTE%/}
if ! [[ $KEEP_DAYS =~ ^[0-9]+$ ]] || [ "$KEEP_DAYS" -lt 30 ]; then
    echo "ARCHIVE_KEEP_DAYS must be a number, at least 30 (the forecast reads 28 days); got '$KEEP_DAYS'" >&2
    exit 2
fi

exec 9>"${TMPDIR:-/tmp}/kiedy-archive.lock"
flock -n 9 || { echo "another run is in progress" >&2; exit 1; }
work=$(mktemp -d "${TMPDIR:-/var/tmp}/kiedy-archive.XXXXXX")
trap 'rm -rf "$work"' EXIT

# ARCHIVE_PSQL: another way to reach the database (tests)
read -ra PSQL <<<"${ARCHIVE_PSQL:-docker compose exec -T db psql -U $DB_USER -d kiedy}"
query() { "${PSQL[@]}" -X -q -At -F, -v ON_ERROR_STOP=1 "$@" </dev/null; }
log() { echo "$(date -u '+%F %T')Z $*"; }

# a day is the Warsaw calendar day; positions and parking by the time we fetched them, the rest by service day
between() { echo "$1 >= '$2'::timestamp AT TIME ZONE 'Europe/Warsaw' AND $1 < ('$2'::date + 1)::timestamp AT TIME ZONE 'Europe/Warsaw'"; }
where() {
    case $1 in
        positions) between fetched_at "$2" ;;
        parking_readings) between observed_at "$2" ;;
        *) echo "service_date = '$2'" ;;
    esac
}
# archived and then deleted; stop times before their trips, so their deletion is counted
TABLES="positions stop_passages forecasts timetable_stop_times timetable_trips parking_readings"

# what a day holds now; positions_matched changes when a backfill matches old positions, so the day is sent again
counts() {
    local sql="" t
    for t in $TABLES; do
        sql+="SELECT '$t', count(*) FROM $t WHERE $(where "$t" "$1") UNION ALL "
    done
    query -c "$sql SELECT 'positions_matched', count(our_trip_id) FROM positions WHERE $(where positions "$1")"
}

# export_csv <file> <select>
export_csv() {
    query -c "SET TIME ZONE 'UTC'" -c "COPY ($2) TO STDOUT WITH (FORMAT csv, HEADER)" | nice gzip -n >"$1"
}

upload_day() {   # <day> <remote directory> <counts>
    local day=$1 target=$2 dir=$work/$1 t columns
    mkdir "$dir"
    # every column but geom, which goes as plain lat and lon
    columns=$(query -c "SELECT string_agg(quote_ident(column_name), ', ' ORDER BY ordinal_position)
        FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'positions' AND column_name <> 'geom'")
    export_csv "$dir/positions.csv.gz" "SELECT $columns, ST_Y(geom) AS lat, ST_X(geom) AS lon
        FROM positions WHERE $(where positions "$day") ORDER BY id"
    for t in $TABLES; do
        [ "$t" = positions ] || export_csv "$dir/$t.csv.gz" "SELECT * FROM $t WHERE $(where "$t" "$day")"
    done
    # not deleted with the day, but overwritten or renamed over time: keep what they said then
    export_csv "$dir/timetable_shapes.csv.gz" "SELECT * FROM timetable_shapes WHERE shape_id IN
        (SELECT shape_id FROM timetable_trips WHERE service_date = '$day')"
    export_csv "$dir/parking_lots.csv.gz" "SELECT * FROM parking_lots"
    (cd "$dir" && md5sum -- *.csv.gz >MD5SUMS)
    printf '%s\n' "$3" >"$dir/counts.csv"

    local previous
    previous="$REMOTE/_previous/$(date -u +%Y%m%dT%H%M%S)/$day"
    # --checksum: compare contents, not times. The old marker goes first, so a half-sent day never looks complete.
    rclone deletefile "$target/counts.csv" 2>/dev/null || true
    rclone copy "$dir" "$target" --checksum --backup-dir "$previous" --exclude counts.csv
    rclone check "$dir" "$target" --one-way --exclude counts.csv
    rclone copyto "$dir/counts.csv" "$target/counts.csv"
    log "$day: uploaded, $(du -sh "$dir" | cut -f1)"
    rm -rf "$dir"
}

# do the files on the remote still match the checksums written when they were sent?
on_remote() {   # <remote directory>
    local expected actual
    expected=$(rclone cat "$1/MD5SUMS" | sort) || return 1
    actual=$(rclone md5sum "$1" --include '*.csv.gz' | sort) || return 1
    [ -n "$expected" ] && [ "$expected" = "$actual" ]
}

# one transaction; if any table does not hold exactly as many rows as were archived, nothing is deleted
delete_day() {   # <day> <counts>
    local day=$1 sql="" t n
    for t in $TABLES; do
        n=$(sed -n "s/^$t,//p" <<<"$2")
        sql+="DELETE FROM $t WHERE $(where "$t" "$day"); GET DIAGNOSTICS n = ROW_COUNT;
            IF n <> $n THEN RAISE EXCEPTION '$t: % rows, $n archived', n; END IF; "
    done
    # computed from the above, so not archived
    sql+="DELETE FROM segment_crossings WHERE service_date = '$day';
          DELETE FROM segment_crossing_days WHERE service_date = '$day';"
    query -c "DO \$\$ DECLARE n bigint; BEGIN $sql END \$\$"
}

today=${ARCHIVE_TODAY:-$(TZ=Europe/Warsaw date +%F)}
last=$(date -u -d "$today -2 days" +%F)   # yesterday's trips may still have been running past midnight
oldest_kept=$(date -u -d "$today -$KEEP_DAYS days" +%F)
first=$(query -c "SELECT least(
    (SELECT (fetched_at AT TIME ZONE 'Europe/Warsaw')::date FROM positions ORDER BY id LIMIT 1),
    (SELECT min(service_date) FROM stop_passages),
    (SELECT min(service_date) FROM timetable_trips),
    (SELECT min(service_date) FROM forecasts),
    (SELECT (min(observed_at) AT TIME ZONE 'Europe/Warsaw')::date FROM parking_readings))")

rclone mkdir "$REMOTE"
sent=$(rclone lsf "$REMOTE" -R --files-only --include '/*/*/counts.csv')

failed=0
day=$first
while [ -n "$day" ] && ! [[ $day > $last ]]; do
    month=${day:0:7}
    target=$REMOTE/$month/$day
    # a day already sent is not read again until it is due for deletion: counting a day of positions is not free,
    # and whatever changed in it since (a backfill) is noticed then
    if [[ $day < $oldest_kept ]] || ! grep -qxF "$month/$day/counts.csv" <<<"$sent"; then
        now=$(counts "$day")
    else
        now=""
    fi
    if grep -qv -e ',0$' -e '^$' <<<"$now"; then
        # in a subshell of its own, so that one failing day does not stop the others (and is not deleted)
        set +e
        (
            set -e
            if ! grep -qxF "$month/$day/counts.csv" <<<"$sent" || [ "$(rclone cat "$target/counts.csv")" != "$now" ] \
                    || { [[ $day < $oldest_kept ]] && ! on_remote "$target"; }; then
                upload_day "$day" "$target" "$now"
            fi
            if [[ $day < $oldest_kept ]]; then
                on_remote "$target" || { log "$day: files on the remote do not match, not deleting" >&2; exit 1; }
                delete_day "$day" "$now"
                log "$day: deleted from the database"
            fi
        )
        status=$?
        set -e
        if [ $status -ne 0 ]; then
            failed=1
            log "$day: FAILED" >&2
            rm -rf "${work:?}/$day"
        fi
    fi
    day=$(date -u -d "$day +1 day" +%F)
done

log "database size: $(query -c "SELECT pg_size_pretty(pg_database_size(current_database()))")"
if [ $failed -ne 0 ]; then
    exit 1
fi
if [ -n "$PING_URL" ]; then
    curl -fsS -m 30 -o /dev/null "$PING_URL" || log "ping failed" >&2
fi
log "done"
