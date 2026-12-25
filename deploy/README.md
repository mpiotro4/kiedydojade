# Deploy

Push to the `prod` branch -> GitHub Actions (`.github/workflows/deploy.yml`) builds the image and pushes it to
GHCR (`ghcr.io/mpiotro4/kiedydojade:prod`) -> SSH to the VPS -> `deploy/deploy.sh` pulls the image and restarts.
The server never builds (1.7 GB RAM, no swap: a Maven build next to the running app froze it).

To ship main: Actions -> "Promote main to prod" -> Run workflow. It merges main into prod, pushes prod and runs the deploy.

One-time setup:

1. Server: `git fetch origin && git checkout prod` in `~/kiedydojade` (the branch must exist on GitHub).
2. Server: `install -m 755 deploy/deploy.sh /usr/local/bin/kiedy-deploy`
3. Your computer: `ssh-keygen -t ed25519 -f gh-deploy -N "" -C github-deploy`
4. Server: append to `~/.ssh/authorized_keys` (one line, with the contents of `gh-deploy.pub`):
   `command="/usr/local/bin/kiedy-deploy",no-port-forwarding,no-agent-forwarding,no-X11-forwarding,no-pty ssh-ed25519 AAAA... github-deploy`
5. GitHub repo secrets: `DEPLOY_HOST`, `DEPLOY_SSH_KEY` (contents of `gh-deploy`), `DEPLOY_KNOWN_HOSTS` (output of `ssh-keyscan -t ed25519 <host>`).
6. Delete the local `gh-deploy` files afterwards.
7. The server must be able to pull the image. Either make the package public (GitHub -> your profile -> Packages ->
   kiedydojade -> Package settings -> Change visibility; appears after the first deploy has pushed it), or log in once
   on the server: `echo <PAT with read:packages> | docker login ghcr.io -u mpiotro4 --password-stdin`.

## Password

Public: the live map (`/`), the timetable (`/rozklad`), the heatmap (`/heatmapa`), a bus's whole day (`/autobus`), the page about the project (`/o-projekcie`), the privacy policy (`/polityka-prywatnosci`),
and what they ask for (`/api/live`, `/api/map`, `/api/sources`, `/api/routes`, `/api/vehicle/{id}`, `/api/vehicle/{id}/day`,
`/api/vehicles`, `/api/at`, `/api/frames`, `/api/trip`, `/api/schedule`, `/api/schedule/options`, `/api/segments`,
`/api/segments/heat`, `/static/`), plus `/health` for monitoring. Everything else, including the app under `/app` and its other pages and endpoints, sits behind basic
auth in Caddy. The expensive endpoints are also limited in the app (`kiedy.web` in `application.yml`: requests served
at once, per client, a separate database pool with a statement timeout). On the server:

1. `docker run --rm caddy:2 caddy hash-password` (type the password, copy the `$2a$...` line)
2. In `.env`: `AUTH_USER=<login>` and `AUTH_HASH='<hash>'` (single quotes)
3. `docker compose up -d` (a deploy does this as well)

`deploy/check-access.sh https://<domain> <user> <password>` checks what is public and what is not; CI runs it on every PR.

## Monitoring

`https://<domain>/health` answers 200 `ok` while new bus readings arrive and 503 once there was none for 10 minutes
(API down or repeating old positions, database not writing, timetable not loaded). An outside uptime monitor (e.g.
UptimeRobot, HTTP monitor every 5 minutes) checks it, so an alert comes even when the whole server is down.

If deploy.sh changed, reinstall it on the server (`install -m 755 deploy/deploy.sh /usr/local/bin/kiedy-deploy`);
the installed copy is not updated by a deploy.
