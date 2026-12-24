#!/bin/bash
# Nightly archive, run by cron on the server (deploy/README.md, "Archive"). Every finished day goes to
# $ARCHIVE_REMOTE (a folder, or an rclone remote) as gzipped CSV; rows older than their table's retention are
# then deleted from the database, each file only after it is confirmed on the remote. Safe to run again at any time.
#
#   <remote>/2026-12/2026-12-21/<table>.csv.gz   the day's rows (restore with deploy/restore.sh)
#                              /<table>.sent     rows and checksum of that file; written last, so it marks it complete
#   <remote>/_previous/...                       earlier versions of files that were uploaded again
#
# Settings come from the environment or from .env:
#   ARCHIVE_REMOTE                required, e.g. /root/kiedy-archive (then pull.sh) or r2:kiedydojade
#   ARCHIVE_KEEP_DAYS             days that stay in the database (default 30; the forecast reads 28)
#   ARCHIVE_KEEP_DAYS_POSITIONS   the same for positions, the largest table (default 3)
#   ARCHIVE_KEEP_DAYS_FORECASTS   the same for the recorded forecasts (default 3)
#   ARCHIVE_PING_URL              optional, called after a run with no errors (e.g. a healthchecks.io check)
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
KEEP_DAYS=$(setting ARCHIVE_KEEP_DAYS 30)
KEEP_POSITIONS=$(setting ARCHIVE_KEEP_DAYS_POSITIONS 3)
KEEP_FORECASTS=$(setting ARCHIVE_KEEP_DAYS_FORECASTS 3)
PING_URL=$(setting ARCHIVE_PING_URL)
DB_USER=$(setting KIEDY_DB_USER kiedy)
[ -n "$REMOTE" ] || { echo "ARCHIVE_REMOTE is not set (.env)" >&2; exit 2; }
REMOTE=${REMOTE%/}
at_least() {   # <setting> <value> <minimum>
    if ! [[ $2 =~ ^[0-9]+$ ]] || [ "$2" -lt "$3" ]; then
        echo "$1 must be a number, at least $3; got '$2'" >&2
        exit 2
    fi
}
at_least ARCHIVE_KEEP_DAYS "$KEEP_DAYS" 30   # the forecast reads 28 days
at_least ARCHIVE_KEEP_DAYS_POSITIONS "$KEEP_POSITIONS" 3
at_least ARCHIVE_KEEP_DAYS_FORECASTS "$KEEP_FORECASTS" 3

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
# archived and then deleted; stop times before their trips, which would take them along
TABLES="positions forecasts stop_passages timetable_stop_times timetable_trips parking_readings"
keep_days() {
    case $1 in
        positions) echo "$KEEP_POSITIONS" ;;
        forecasts) echo "$KEEP_FORECASTS" ;;
        *) echo "$KEEP_DAYS" ;;
    esac
}

# "<rows>" of a table's day; positions also say how many are matched, which a backfill of old ones changes
count() {   # <table> <day>
    local matched=""
    [ "$1" != positions ] || matched=", count(our_trip_id)"
    query -c "SELECT count(*)$matched FROM $1 WHERE $(where "$1" "$2")"
}

# export_csv <file> <select>
export_csv() {
    query -c "SET TIME ZONE 'UTC'" -c "COPY ($2) TO STDOUT WITH (FORMAT csv, HEADER)" | nice gzip -n >"$1"
}

select_day() {   # <table> <day>
    local columns
    if [ "$1" = positions ]; then
        # every column but geom, which goes as plain lat and lon
        columns=$(query -c "SELECT string_agg(quote_ident(column_name), ', ' ORDER BY ordinal_position)
            FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'positions' AND column_name <> 'geom'")
        echo "SELECT $columns, ST_Y(geom) AS lat, ST_X(geom) AS lon FROM positions WHERE $(where positions "$2") ORDER BY id"
    else
        echo "SELECT * FROM $1 WHERE $(where "$1" "$2")"
    fi
}

# send <file name> <select> <remote directory>: the file it replaces is kept under _previous; prints the checksum
send() {
    local file=$work/$1.csv.gz sum previous
    previous="$REMOTE/_previous/$(date -u +%Y%m%dT%H%M%S)/${3##*/}"
    export_csv "$file" "$2"
    sum=$(md5sum <"$file" | cut -d' ' -f1)
    # --checksum: compare contents, not times
    rclone copy "$file" "$3" --checksum --backup-dir "$previous"
    [ "$(remote_sum "$3" "$1")" = "$sum" ] || { echo "$3/$1.csv.gz did not arrive intact" >&2; return 1; }
    rm "$file"
    echo "$sum"
}
remote_sum() { rclone md5sum "$1" --include "/$2.csv.gz" | cut -d' ' -f1; }   # <remote directory> <name>

upload() {   # <table> <day> <remote directory> <count>
    local sum
    # the old marker goes first, so a half-sent file never looks complete
    rclone deletefile "$3/$1.sent" 2>/dev/null || true
    rclone deletefile "$3/$1.taken" 2>/dev/null || true
    # not deleted with the day, but overwritten or renamed over time: keep what they said then
    case $1 in
        timetable_trips) send timetable_shapes "SELECT * FROM timetable_shapes WHERE shape_id IN
            (SELECT shape_id FROM timetable_trips WHERE service_date = '$2')" "$3" >/dev/null ;;
        parking_readings) send parking_lots "SELECT * FROM parking_lots" "$3" >/dev/null ;;
    esac
    sum=$(send "$1" "$(select_day "$1" "$2")" "$3")
    printf '%s %s\n' "$4" "$sum" >"$work/$1.sent"
    rclone copyto "$work/$1.sent" "$3/$1.sent"
    log "$2 $1: uploaded ${4%%,*} rows"
}

# one transaction; if the table does not hold exactly as many rows as were archived, nothing is deleted
delete_day() {   # <table> <day> <rows>
    local sql=""
    case $1 in
        # deleting a trip takes its stop times along: only once they were archived and deleted themselves
        timetable_trips) sql="IF EXISTS (SELECT 1 FROM timetable_stop_times WHERE service_date = '$2') THEN
            RAISE EXCEPTION 'stop times of $2 are still there'; END IF; " ;;
        # computed from the passages and the timetable, so not archived
        stop_passages) sql="DELETE FROM segment_crossings WHERE service_date = '$2';
            DELETE FROM segment_crossing_days WHERE service_date = '$2'; " ;;
    esac
    sql+="DELETE FROM $1 WHERE $(where "$1" "$2"); GET DIAGNOSTICS n = ROW_COUNT;
        IF n <> $3 THEN RAISE EXCEPTION '$1: % rows, $3 archived', n; END IF; "
    query -c "DO \$\$ DECLARE n bigint; BEGIN $sql END \$\$"
}

today=${ARCHIVE_TODAY:-$(TZ=Europe/Warsaw date +%F)}
last=$(date -u -d "$today -2 days" +%F)   # yesterday's trips may still have been running past midnight
first=$(query -c "SELECT least(
    (SELECT (fetched_at AT TIME ZONE 'Europe/Warsaw')::date FROM positions ORDER BY id LIMIT 1),
    (SELECT min(service_date) FROM stop_passages),
    (SELECT min(service_date) FROM timetable_trips),
    (SELECT min(service_date) FROM forecasts),
    (SELECT (min(observed_at) AT TIME ZONE 'Europe/Warsaw')::date FROM parking_readings))")

rclone mkdir "$REMOTE"
sent=$(rclone lsf "$REMOTE" -R --files-only --include '/*/*/*.{sent,taken}')

failed=0
day=$first
while [ -n "$day" ] && ! [[ $day > $last ]]; do
    month=${day:0:7}
    target=$REMOTE/$month/$day
    for table in $TABLES; do
        due=""
        [[ $day < $(date -u -d "$today -$(keep_days "$table") days" +%F) ]] && due=yes
        marked=""
        grep -qxF "$month/$day/$table.sent" <<<"$sent" && marked=yes
        # a file already sent is not looked at again until its rows are due for deletion: counting a day of
        # positions is not free, and whatever changed in it since (a backfill) is noticed then
        [ -z "$marked" ] || [ -n "$due" ] || continue
        now=$(count "$table" "$day")
        [ "${now%%,*}" != 0 ] || continue
        # in a subshell of its own, so that one failure does not stop the others (and nothing is deleted)
        set +e
        (
            set -e
            old=""
            [ -z "$marked" ] || old=$(rclone cat "$target/$table.sent")
            # taken: pull.sh downloaded the file, checked it and removed it
            taken=""
            grep -qxF "$month/$day/$table.taken" <<<"$sent" && taken=yes
            if [ "${old% *}" != "$now" ] ||
                    { [ -n "$due" ] && [ -z "$taken" ] && [ "$(remote_sum "$target" "$table")" != "${old##* }" ]; }; then
                upload "$table" "$day" "$target" "$now"
            fi
            if [ -n "$due" ]; then
                delete_day "$table" "$day" "${now%%,*}"
                log "$day $table: deleted from the database"
            fi
        )
        status=$?
        set -e
        if [ $status -ne 0 ]; then
            failed=1
            log "$day $table: FAILED" >&2
            rm -f "${work:?}"/*
        fi
    done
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
