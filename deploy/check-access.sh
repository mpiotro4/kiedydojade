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
for p in / /api/live /api/map '/api/routes?lines=134' /static/favicon.png /health; do expect 200 "$p"; done
expect 404 /api/vehicle/0     # public; no such bus
for p in /app /dev /rozklad /diagnostyka /autobus /api/diag /api/diag/logs /api/plan/stops /api/vehicles \
         /api/vehicle/0/day '/api/diag;x' '/api/diag/logs;x' '/static/..;/api/diag' /static/../api/diag \
         /static/%2e%2e/api/diag '/api/live/..;/diag' '/health;x' /health/..%2fapi/diag; do
    expect 401 "$p"
done
expect 200 /api/diag -u "$auth"
expect 200 /app -u "$auth"
expect 404 '/api/diag;x' -u "$auth"
exit $failed
