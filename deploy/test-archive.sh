#!/bin/bash
# Checks archive.sh and restore.sh end to end against a real database, with a local folder as the rclone remote:
# nothing is lost, old days are deleted only when their files are on the remote. Used by CI.
# It EMPTIES the tables it uses, so never run it on the server.
#   docker compose up -d db && (apply db/migration) && deploy/test-archive.sh
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
[ "${ARCHIVE_TEST:-}" = empties-the-database ] || { echo "set ARCHIVE_TEST=empties-the-database" >&2; exit 2; }
export ARCHIVE_PSQL=${ARCHIVE_PSQL:-docker compose exec -T db psql -U kiedy -d kiedy}
read -ra PSQL <<<"$ARCHIVE_PSQL"
query() { "${PSQL[@]}" -X -q -At -v ON_ERROR_STOP=1 "$@" </dev/null; }
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export TMPDIR=$tmp ARCHIVE_REMOTE=$tmp/remote ARCHIVE_KEEP_DAYS=60 ARCHIVE_KEEP_DAYS_POSITIONS=60 ARCHIVE_KEEP_DAYS_FORECASTS=60 ARCHIVE_TODAY=2026-12-20 ARCHIVE_PING_URL=""

TABLES="positions stop_passages forecasts timetable_stop_times timetable_trips parking_readings"
query -c "TRUNCATE $(tr ' ' , <<<"$TABLES"), timetable_shapes, parking_lots, segment_crossings, segment_crossing_days"
# three days: two older than 60 days, one recent; awkward text and a stale gps_time included
for day in 2026-10-01 2026-10-02 2026-12-10; do
    query -c "
    INSERT INTO positions (fetched_at, vehicle, line, brigade, gps_time, geom, filter_status, our_trip_id,
                           match_status, match_reason, matcher_version)
    VALUES (timestamp '$day 00:30' AT TIME ZONE 'Europe/Warsaw', 'V1', '134', '1', '$day 00:29:59.5+02', ST_SetSRID(ST_MakePoint(21.012345678, 52.23), 4326),
            'ok', 't', 'confirmed', NULL, 5),
           (timestamp '$day 23:30' AT TIME ZONE 'Europe/Warsaw', 'V2', '134', '2', timestamptz '$day 12:00+02' - interval '9 days',
            ST_SetSRID(ST_MakePoint(21, 52), 4326), 'stale', NULL, 'unmatched', E'a, \"b\"\\n\\\\.', 5);
    INSERT INTO timetable_shapes (shape_id, points) VALUES ('s$day', '[[52.2, 21.0, 0]]');
    INSERT INTO timetable_trips (service_date, trip_id, service_id, line, brigade, direction_id, headsign, variant, shape_id)
    VALUES ('$day', 't', 'x:PcS', '134', '1', '0', 'Żerań, \"FSO\"', '', 's$day');
    INSERT INTO timetable_stop_times VALUES ('$day', 't', 1, 'a', 'A 01', 52.2, 21.0, '$day 08:00+02', '$day 08:00+02', 0, false);
    INSERT INTO stop_passages (service_date, trip_id, seq, line, direction_id, brigade, vehicle, stop_id, scheduled,
                               actual, delay_min, method, matcher_version, match_status)
    VALUES ('$day', 't', 1, '134', '0', '1', 'V1', 'a', '$day 08:00+02', '$day 08:01:10+02', 1.1666666666666667, 'dwell', 5, 'confirmed');
    INSERT INTO forecasts (issued_at, service_date, trip_id, seq, model_version, predicted, p10, p90)
    VALUES ('$day 07:50+02', '$day', 't', 1, 'm', '$day 08:01+02', NULL, NULL);
    INSERT INTO parking_readings VALUES ('P1', '$day 10:00+02', 7);
    INSERT INTO segment_crossing_days (service_date, complete) VALUES ('$day', true);"
done

snapshot() {
    local t
    for t in $TABLES timetable_shapes; do
        echo "== $t"
        query -c "SELECT * FROM $t x ORDER BY x::text"
    done
}
rows() { query -c "SELECT count(*) FROM $1"; }
check() { [ "$1" = "$2" ] || { echo "FAIL: $3: expected '$2', got '$1'" >&2; exit 1; }; }
snapshot >"$tmp/before"

# a remote that cannot be written: nothing may be deleted
touch "$tmp/not-a-folder"
if ARCHIVE_REMOTE=$tmp/not-a-folder deploy/archive.sh >/dev/null 2>&1; then echo "FAIL: broken remote accepted" >&2; exit 1; fi
check "$(rows positions)" 6 "rows after a failed upload"

deploy/archive.sh
check "$(rows positions)" 2 "positions kept"
check "$(rows stop_passages)" 1 "passages kept"
check "$(rows timetable_stop_times)" 1 "stop times kept"
check "$(rows segment_crossing_days)" 1 "crossing days kept"
check "$(rows timetable_shapes)" 3 "shapes kept"
check "$(find "$tmp/remote" -name '*.sent' | wc -l)" 18 "files of three days on the remote"

deploy/archive.sh   # again: nothing to send, nothing lost
[ ! -e "$tmp/remote/_previous" ] || { echo "FAIL: unchanged days were sent again" >&2; exit 1; }

deploy/restore.sh "$tmp/remote/2026-10/2026-10-01"
deploy/restore.sh "$tmp/remote/2026-10/2026-10-02"
snapshot >"$tmp/after"
diff "$tmp/before" "$tmp/after" || { echo "FAIL: restored data differs" >&2; exit 1; }

# a file damaged on the remote: noticed before deleting, sent again, the damaged one kept aside
echo damaged >"$tmp/remote/2026-10/2026-10-01/stop_passages.csv.gz"
deploy/archive.sh
check "$(rows stop_passages)" 1 "passages after sending a damaged day again"
gzip -t "$tmp/remote/2026-10/2026-10-01/stop_passages.csv.gz"
check "$(find "$tmp/remote/_previous" -name stop_passages.csv.gz | wc -l)" 1 "damaged file kept aside"

# positions and forecasts kept for a shorter time than the rest; their files stay as they were afterwards
export ARCHIVE_KEEP_DAYS_POSITIONS=3 ARCHIVE_KEEP_DAYS_FORECASTS=3
deploy/archive.sh
check "$(rows positions)" 0 "positions after their shorter retention"
check "$(rows forecasts)" 0 "forecasts after their shorter retention"
check "$(rows stop_passages)" 1 "passages, kept longer"
sum=$(md5sum <"$tmp/remote/2026-12/2026-12-10/positions.csv.gz")
ARCHIVE_TODAY=2027-03-01 deploy/archive.sh
check "$(rows stop_passages)" 0 "passages once old"
check "$(rows timetable_trips)" 0 "trips once old"
check "$(md5sum <"$tmp/remote/2026-12/2026-12-10/positions.csv.gz")" "$sum" "archived positions left alone"
deploy/restore.sh "$tmp/remote/2026-12/2026-12-10"
check "$(rows positions)" 2 "positions restored"

# files taken away by pull.sh (stand-ins for ssh and rsync): not made again, and their rows still get deleted
mkdir "$tmp/bin"
printf '#!/bin/sh\nshift; exec sh -c "$1"\n' >"$tmp/bin/ssh"
printf '#!/bin/sh\nmkdir -p "$3"; cp -R "${2#*:}." "$3"\n' >"$tmp/bin/rsync"
chmod +x "$tmp/bin"/*
PATH=$tmp/bin:$PATH deploy/pull.sh here "$tmp/pulled" "$tmp/remote"
check "$(find "$tmp/remote"/2026-* -name '*.csv.gz' -path '*/2026-12-10/positions*' | wc -l)" 0 "pulled file left on the server"
deploy/restore.sh "$tmp/pulled/2026-10/2026-10-01"
ARCHIVE_TODAY=2027-03-01 deploy/archive.sh
check "$(rows positions)" 0 "rows of pulled files deleted"
check "$(find "$tmp/remote"/2026-* -name positions.csv.gz | wc -l)" 0 "pulled files not made again"
echo "archive test passed"
