# Deploy

The DNS `A` records of the domain (`DOMAIN` in `.env`) and of its `www.` point at the server; `www.` redirects to the bare domain.

Branches: feature branches merge into `develop`, a version is prepared on `release/x.y.z`, `main` holds what was
released.

| When | Workflow | Result |
|---|---|---|
| push to `develop` | `deploy-dev.yml` | image `:dev`, dev server |
| release published | `deploy-prod.yml` | image `:prod`, production, then the release is merged into `main` |

Both build the image on GitHub and tell the server over SSH to run `deploy/deploy.sh`, which pulls it and restarts.
The servers never build (a Maven build next to the running app froze one with 1.7 GB RAM).

To merge into `develop` without a deploy, tick "Nie wdrażaj na dev" in the pull request's description (the line from
`.github/pull_request_template.md`). The changes still go to dev with the next deploy.

To ship a version:

1. Create `release/x.y.z` from `develop`; fixes for this version go to it.
2. GitHub -> Releases -> "Draft a new release": new tag `vx.y.z`, target `release/x.y.z`, "Publish release".
3. Afterwards merge `main` back into `develop` (pull request), so fixes made on the release branch are not lost.

While the app restarts (or is down), Caddy answers 503 with `deploy/maintenance.html`, which reloads itself.

To roll back: Actions -> "Deploy prod" -> "Run workflow" with the older tag. The database is not rolled back.
The `prod` branch is the server's copy of what runs there; the workflow moves it, nobody commits to it.

One-time setup of the production server:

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

## Dev server

The older, smaller VPS (1.7 GB RAM), with its own database, domain and deploy key. `deploy/compose.dev.yml` lowers
the memory limits and runs the `:dev` image. It needs the repository already containing that file on `develop`.

The whole dev site asks for a password (`AUTH_USER` / `AUTH_HASH` in its `.env`, see "Password" below).

1. DNS: `A` records for e.g. `dev.kiedydojedzie.pl` and `www.dev.kiedydojedzie.pl` pointing at this server.
2. If it was production before: `rm -f /etc/cron.d/kiedy-archive` and `cd ~/kiedydojade && docker compose down`.
   The old database stays in its volume and becomes the dev data (`docker compose down -v` deletes it instead).
3. `cd ~/kiedydojade && git fetch origin && git checkout -f develop && git reset --hard origin/develop`
4. In `.env`: `AUTH_USER` and `AUTH_HASH` of its own, `DOMAIN=dev.kiedydojedzie.pl`, `COMPOSE_FILE=docker-compose.yml:deploy/compose.dev.yml`, remove
   `ARCHIVE_PING_URL`, preferably a `ZTM_API_KEY` of its own.
5. `install -m 755 deploy/deploy.sh /usr/local/bin/kiedy-deploy`
6. A new key, as in steps 3-4 above, with `command="/usr/local/bin/kiedy-deploy develop",...` in
   `~/.ssh/authorized_keys`; delete the old `github-deploy` line there.
7. GitHub repo secrets: `DEV_HOST`, `DEV_SSH_KEY`, `DEV_KNOWN_HOSTS`.
8. Actions -> "Deploy dev" runs on the next push to `develop` (or "Run workflow", once the file is on `main`).

The dev database cleans itself (service `cleanup` in `compose.dev.yml`): positions and forecasts stay 1 day,
everything else 30 (the forecast reads 28), deleted without an archive. No cron and no `ARCHIVE_REMOTE` are needed there.

## Password

Public: the live map (`/`), the trip planner (`/planer`), the timetable (`/rozklad`), the heatmap (`/heatmapa`), a bus's whole day (`/autobus`), the page about the project (`/o-projekcie`), the privacy policy (`/polityka-prywatnosci`),
and what they ask for (`/api/live`, `/api/map`, `/api/sources`, `/api/routes`, `/api/vehicle/{id}`, `/api/vehicle/{id}/day`,
`/api/line/{line}/day`, `/api/vehicles`, `/api/at`, `/api/frames`, `/api/trip`, `/api/schedule`, `/api/schedule/options`, `/api/segments`,
`/api/segments/heat`, `/api/plan`, `/api/plan/stops`, `/api/plan/usual`, `/api/retention`, `/static/`), plus `/robots.txt`, `/sitemap.xml` and `/health` for monitoring. Everything else, including the app under `/app` and its other pages and endpoints, sits behind basic
auth in Caddy. The expensive endpoints are also limited in the app (`kiedy.web` in `application.yml`: requests served
at once, per client, a separate database pool with a statement timeout). On the server:

1. `docker run --rm caddy:2 caddy hash-password` (type the password, copy the `$2a$...` line)
2. In `.env`: `AUTH_USER=<login>` and `AUTH_HASH='<hash>'` (single quotes)
3. `docker compose up -d` (a deploy does this as well)

`deploy/check-access.sh https://<domain> <user> <password>` checks what is public and what is not; CI runs it on every PR.

## Archive

`deploy/archive.sh`, run by cron every night, writes each finished day (up to the day before yesterday)
as gzipped CSV to `ARCHIVE_REMOTE`, then deletes old rows from the database. Positions stay `ARCHIVE_KEEP_DAYS_POSITIONS` days (default
3), forecasts `ARCHIVE_KEEP_DAYS_FORECASTS` (3), everything else `ARCHIVE_KEEP_DAYS` (30): sized for a 30 GB disk.
Rows are deleted only when their file in the archive matches its checksum (or `pull.sh` took it), in one transaction, and only if the database
holds exactly as many rows as were sent. If writing it fails, nothing is deleted and the next run tries again.

Archived: `positions`, `stop_passages`, `forecasts`, `timetable_trips`, `timetable_stop_times`, `parking_readings`,
plus copies of the day's `timetable_shapes` and of `parking_lots`. `segment_crossings` (heatmap) is deleted with the
passages without a copy: it is computed from the tables above. The pages show only what is still in the database, and
say how far back that is (`/api/retention`, from the same settings; `docker compose up -d` after changing `.env`).

One-time setup on the server, keeping the files on the server:

1. `apt install rclone`
2. In `~/kiedydojade/.env`: `ARCHIVE_REMOTE=/root/kiedy-archive`, then `docker compose up -d`.
3. Run it once by hand: `~/kiedydojade/deploy/archive.sh`.
4. Cron, every night after the 3:30 GTFS refresh:
   `echo '30 4 * * * root /root/kiedydojade/deploy/archive.sh >> /var/log/kiedy-archive.log 2>&1' > /etc/cron.d/kiedy-archive`

Every week or two, on your own computer (needs SSH access to the server): `deploy/pull.sh root@<server> ~/kiedy-dane`.
It downloads the new files, checks them and removes them from the server. Until then they are the only copy of the
deleted rows, and they take disk space.

Instead of a folder, `ARCHIVE_REMOTE` can be any rclone remote (object storage such as Cloudflare R2, Google Drive):
`rclone config`, then e.g. `ARCHIVE_REMOTE=r2:kiedydojade`; `pull.sh` is not needed then.

A run that fails exits non-zero and says why in `/var/log/kiedy-archive.log`. To be told when runs stop succeeding,
put the address of a heartbeat check (e.g. healthchecks.io, daily) in `ARCHIVE_PING_URL`.

Deleting rows does not shrink the database files; Postgres reuses the space. After the first run, give the space back
to the disk once (needs free space for what remains of each table):
`docker compose stop app && docker compose exec -T db psql -U kiedy -d kiedy -c "VACUUM FULL positions" -c "VACUUM FULL forecasts" && docker compose start app`. 

To read the data for training, open the `.csv.gz` files directly (pandas reads them; times are UTC, a day is the
Warsaw calendar day). To load a day back into a database: `deploy/restore.sh <folder of the day>`.

## Monitoring

`https://<domain>/health` answers 200 `ok` while new bus readings arrive and 503 once there was none for 10 minutes
(API down or repeating old positions, database not writing, timetable not loaded). An outside uptime monitor (e.g.
UptimeRobot, HTTP monitor every 5 minutes) checks it, so an alert comes even when the whole server is down.

If deploy.sh changed, reinstall it on the server (`install -m 755 deploy/deploy.sh /usr/local/bin/kiedy-deploy`);
the installed copy is not updated by a deploy.
