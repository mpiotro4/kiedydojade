#!/bin/bash
# Server side of the deploy. Installed as /usr/local/bin/kiedy-deploy and bound to the GitHub deploy key
# with a forced command in ~/.ssh/authorized_keys, so that key can run nothing else.
set -euo pipefail
# The branch comes from the forced command: none on prod, "develop" on the dev server
branch=${1:-prod}
cd /root/kiedydojade
git fetch origin "$branch"
git reset --hard "origin/$branch"
# the image is built by GitHub Actions: the server only pulls it (building here ran out of memory)
docker compose pull app
docker compose up -d
# pick up a changed Caddyfile without recreating the container
docker compose exec -T caddy caddy reload --config /etc/caddy/Caddyfile
docker image prune -f
docker compose ps
