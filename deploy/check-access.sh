#!/bin/bash
# Checks deploy/Caddyfile against a running stack: what is public and what asks for the password. CI runs it.
#   deploy/check-access.sh https://localhost <user> <password>
set -euo pipefail
base=$1 auth=$2:$3 failed=0
expect() {   # expect <status> <path> [curl options]
    local want=$1 path=$2 got
    shift 2
    got=$(curl -sk --path-as-is -o /dev/null -w '%{http_code}' "$@" "$base$path")
    if [ "$got" != "$want" ]; then echo "FAIL $path: $got, expected $want"; failed=1; else echo "ok   $path: $got"; fi
}
for p in / /api/live /api/map /api/sources /api/retention '/api/routes?lines=134' '/api/at?time=2026-12-22T12:00' '/api/frames?time=2026-12-22T12:00&count=2' /static/favicon.png /health \
         /rozklad /api/schedule/options /heatmapa /api/segments /api/segments/heat /autobus /api/vehicles /api/vehicle/0/day /o-projekcie /polityka-prywatnosci /robots.txt /sitemap.xml; do expect 200 "$p"; done
expect 404 /nie-ma-takiej-strony -H 'Accept: text/html'   # no such page: "not found", not a password prompt
expect 404 /api/vehicle/0     # public; no such bus
expect 404 '/api/trip?trip_id=0&time=2026-12-22T12:00'   # public; no such trip
for p in /app /dev /dev/rozklad /dev/heatmapa /dev/autobus /dev/o-projekcie /dev/polityka-prywatnosci /parkingi /diagnostyka /agreement /api/diag /api/diag/logs /api/plan/stops /api/parking \
         /api/dev/schedule '/rozklad;x' '/api/schedule/options;x' /api/schedule/other /api/dev/trip '/api/diag;x' '/api/diag/logs;x' '/static/..;/api/diag' /static/../api/diag \
         /static/%2e%2e/api/diag '/api/live/..;/diag' \
         '/health;x' /health/..%2fapi/diag; do
    expect 401 "$p"
done
expect 200 /api/diag -u "$auth"
expect 200 /app -u "$auth"
expect 404 '/api/diag;x' -u "$auth"
exit $failed
