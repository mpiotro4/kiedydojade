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

Public: the live map (`/`), the timetable (`/rozklad`), the heatmap (`/heatmapa`), a bus's whole day (`/autobus`), the page about the project (`/o-projekcie`),
and what they ask for (`/api/live`, `/api/map`, `/api/sources`, `/api/routes`, `/api/vehicle/{id}`, `/api/vehicle/{id}/day`,
`/api/vehicles`, `/api/at`, `/api/frames`, `/api/trip`, `/api/schedule`, `/api/schedule/options`, `/api/segments`,
`/api/segments/heat`, `/api/retention`, `/static/`), plus `/health` for monitoring. Everything else, including the app under `/app` and its other pages and endpoints, sits behind basic
auth in Caddy. The expensive endpoints are also limited in the app (`kiedy.web` in `application.yml`: requests served
at once, per client, a separate database pool with a statement timeout). On the server:

1. `docker run --rm caddy:2 caddy hash-password` (type the password, copy the `$2a$...` line)
2. In `.env`: `AUTH_USER=<login>` and `AUTH_HASH='<hash>'` (single quotes)
3. `docker compose up -d` (a deploy does this as well)

`deploy/check-access.sh https://<domain> <user> <password>` checks what is public and what is not; CI runs it on every PR.

## Archive (Google Drive)

`deploy/archive.sh`, run by cron every night, sends each finished day (up to the day before yesterday) to Google Drive
as gzipped CSV, then deletes old rows from the database. Positions stay `ARCHIVE_KEEP_DAYS_POSITIONS` days (default
3), forecasts `ARCHIVE_KEEP_DAYS_FORECASTS` (3), everything else `ARCHIVE_KEEP_DAYS` (30): sized for a 30 GB disk.
Rows are deleted only when their file on the Drive matches its checksum, in one transaction, and only if the database
holds exactly as many rows as were sent. If the upload fails, nothing is deleted and the next run tries again.

Archived: `positions`, `stop_passages`, `forecasts`, `timetable_trips`, `timetable_stop_times`, `parking_readings`,
plus copies of the day's `timetable_shapes` and of `parking_lots`. `segment_crossings` (heatmap) is deleted with the
passages without a copy: it is computed from the tables above. The pages show only what is still in the database, and
say how far back that is (`/api/retention`, from the same settings; `docker compose up -d` after changing `.env`).

One-time setup on the server:

1. `apt install rclone` (or see https://rclone.org/install/ for a newer one).
2. Make your own Google API client ID, as in https://rclone.org/drive/#making-your-own-client-id (rclone's shared
   one is being retired). Set the OAuth app to "In production": in "Testing" the access expires after 7 days.
3. `rclone config` -> new remote named `gdrive`, type `drive`, your client ID and secret, scope `drive.file`
   (rclone sees only the files it made). The server has no browser: answer "no" to the auto config question and run
   the `rclone authorize ...` command it prints on your own computer.
4. In `~/kiedydojade/.env`: `ARCHIVE_REMOTE=gdrive:kiedydojade`
5. Run it once by hand: `~/kiedydojade/deploy/archive.sh`, and look at the folder on the Drive.
6. Cron, every night after the 3:30 GTFS refresh:
   `echo '30 4 * * * root /root/kiedydojade/deploy/archive.sh >> /var/log/kiedy-archive.log 2>&1' > /etc/cron.d/kiedy-archive`

A run that fails exits non-zero and says why in `/var/log/kiedy-archive.log`. To be told when runs stop succeeding,
put the address of a heartbeat check (e.g. healthchecks.io, daily) in `ARCHIVE_PING_URL`.

Deleting rows does not shrink the database files; Postgres reuses the space. After the first run, give the space back
to the disk once (needs free space for what remains of each table):
`docker compose stop app && docker compose exec -T db psql -U kiedy -d kiedy -c "VACUUM FULL positions" -c "VACUUM FULL forecasts" && docker compose start app`. The Drive keeps growing: check its free space now and then.

To read the data for training, download the folders (`rclone copy gdrive:kiedydojade ./dane`) and open the
`.csv.gz` files directly (pandas reads them; times are UTC, a day is the Warsaw calendar day). To load a day back into
a database: `deploy/restore.sh ./dane/2026-12/2026-12-21`.

## Monitoring

`https://<domain>/health` answers 200 `ok` while new bus readings arrive and 503 once there was none for 10 minutes
(API down or repeating old positions, database not writing, timetable not loaded). An outside uptime monitor (e.g.
UptimeRobot, HTTP monitor every 5 minutes) checks it, so an alert comes even when the whole server is down.

If deploy.sh changed, reinstall it on the server (`install -m 755 deploy/deploy.sh /usr/local/bin/kiedy-deploy`);
the installed copy is not updated by a deploy.
