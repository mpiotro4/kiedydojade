#!/bin/bash
# Server side of the deploy. Installed as /usr/local/bin/kiedy-deploy and bound to the GitHub deploy key
# with a forced command in ~/.ssh/authorized_keys, so that key can run nothing else.
set -euo pipefail
cd /root/kiedydojade
git fetch origin prod
git reset --hard origin/prod
docker compose up -d --build
# pick up a changed Caddyfile without recreating the container
docker compose exec -T caddy caddy reload --config /etc/caddy/Caddyfile
docker image prune -f
docker compose ps
