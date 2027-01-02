# Single-host Docker release

Use one Linux host with Docker Compose, Git, OpenSSL and persistent storage. The release runs Caddy, one Spring process and PostgreSQL 15. The built-in vocabulary bank is the default. No paid service, Redis, external font host or model key is needed. For local HTTP and the optional generation adapter see [operations](operations.md).

## Rehearse first

From a clean checkout with Node 26 and Docker running, use `node scripts/rehearse-release.mjs`. Reserve loopback ports 18080 and 18443. The script creates a unique project with temporary credentials, images and volumes. It trusts only the test Caddy CA for local HTTPS and WSS. It creates a full synthetic classroom, tests capacity and draining, interrupts the process, restores a database copy, checks deletion on both sides of the retention boundary and restarts PostgreSQL. Cleanup targets only that temporary project. A failed build or forced interruption may require inspection of the named `wbcheck-` project.

## Install on a fresh host

Point the chosen DNS name at the host. Allow inbound TCP 80 and 443 to Caddy. Restrict host administration separately. Use a single hostname without protocol, port, wildcard or path. Caddy manages [automatic HTTPS](https://caddyserver.com/docs/automatic-https). Keep the certificate and configuration volumes. The HTTPS site sets one year of HSTS, so use a dedicated domain that will keep serving HTTPS.

In a clean checkout at the intended commit, replace the example domain and choose a new directory under an access-controlled parent outside the repository. Run as the deployment account with permission to use Docker. Do not run the initialization script again during upgrades.

```sh
export COMPOSE_DISABLE_ENV_FILE=1
export SITE_DOMAIN=game.example.org
export RUNTIME_DIR="$HOME/wordbingo-runtime"
export RELEASE_ID="$(git rev-parse --short=12 HEAD)"
sh deployment/init-runtime.sh
docker compose -f compose.production.yml config -q
docker compose -f compose.production.yml build
docker compose -f compose.production.yml up -d --no-build --wait --wait-timeout 180
curl --fail "https://$SITE_DOMAIN/health"
curl --fail "https://$SITE_DOMAIN/ws/info"
```

Re-export those nonsecret settings in each operator shell. Keep the Compose project name stable. The runtime directory has mode 0700. It holds three random file-backed secrets and the control directory. The files must remain readable by the container users. Keep their parent private and back up the credentials separately in an approved secret manager. The application receives only the signing key and application database password. PostgreSQL initializes the non-superuser application role once on a fresh volume. Editing files alone will not change existing PostgreSQL credentials. Rotate database passwords in PostgreSQL and the secret store during a drain, then recreate the dependent containers. Rotating the signing key invalidates sessions.

Both images are tagged locally with `RELEASE_ID`. Retain the previous pair and its checkout for rollback. Pin any external image mirror to your reviewed base images for repeatable rebuilds. PostgreSQL, Spring and metrics publish no host ports. HTTPS and WSS share the same origin. Do not attach untrusted containers to these networks. Only use `HTTP_BIND` and `HTTPS_BIND` for controlled testing or an equivalent port mapping.

## Optional high-density configuration

[compose.scale.yml](../compose.scale.yml) is an override for a single SSD-backed host. It keeps the production domain, HTTPS routing, database volume, retention, IP quotas and room admission defaults. Review the [benchmark and its limits](load-testing.md) first. The HTTPS scale workflow includes Caddy. The separate backend-only workflow bypasses it. Allow extra memory and file descriptors for the TLS proxy, monitoring, backups and reconnect bursts. Confirm available disk space for Docker, database growth and WAL.

Use both files in all Compose commands for this configuration. For example, validate before deploying with the normal backup and drain procedure below.

```sh
docker compose -f compose.production.yml -f compose.scale.yml config -q
```

The override changes PostgreSQL startup settings and enables grouped answer commits and grouped lobby presence updates on the application. When requests overlap, two groups of up to 64 waiting presence requests each share database calls. A response is returned only after the database operation completes. The default configuration handles each presence update separately. The default deployment writes commands individually. Enabling or removing it recreates the database container, so schedule maintenance. Reverting to the base file during a drained maintenance window restores the original resource settings without removing the volume.

- Caddy has a 5,200 MiB container cap, a 4,200 MiB Go memory target, two Go processors and 65,536 descriptors. Caddy expires idle upstream sockets after ten seconds. The scale profile gives Tomcat a longer 30-second keepalive window. Each proxied WSS session occupies both a client socket and an upstream socket. Leave headroom for HTTP traffic, reconnections and ephemeral ports.
- Spring gets 3,600 MiB with a 2,560 MiB heap, eight inbound workers, three grouped answer writers and a pool of 20 JDBC connections. One connection stays dedicated to the ownership lock. The transport ceiling is 22,048 Tomcat connections and 65,536 descriptors. Set room and socket admission independently and keep space for HTTP and reconnects.
- PostgreSQL gets 256 MiB shared buffers, a five-second autovacuum wake-up interval and a lower random page cost. It uses generic prepared plans without JIT or parallel gathers. Check database waits and review plans against a restored, representative database. These settings can affect other query shapes. The profile preloads pg_stat_statements. The benchmark creates the extension only in its disposable database and prints aggregate counters.
- Leave the default admission settings in place until a staged test through Caddy passes the latency and correctness gates. The synthetic clients' increased per-IP quotas belong only in the isolated test.

### Database upgrade

Flyway V6 reserves page space for player updates and removes three non-unique indexes. PostgreSQL still enforces the room code and response uniqueness constraints. Lobby cleanup uses the room ID index. Plan a drained maintenance window for the table locks. Check plans and backup restoration on a copy first. The fill factor applies as pages are written. Keep the migration in the release history if reverting application settings.

Flyway V7 adds the nullable `rooms.custom_bank` text column. Existing rooms continue with the standard bank. Roll out the server and client together. An older server cannot honor a custom list. Drain open custom lessons before reverting and protect backups containing the new column. The [classroom guide](classroom.md) describes import limits and local voices.

## Admission, retention and health

- Reserve 1 GiB for Spring in addition to the database, proxy and host. The application uses a 352 MiB Java heap. The initial limit is **one open classroom**, with up to 40 players and 64 transport connections. This leaves room for reconnects. Set `MAX_ROOMS` and `MAX_SOCKETS` before recreating the app only after measuring the intended host. A full room returns 409. Server capacity and draining return 503. Shared IP limits also apply.
- `/live` checks the process. `/health` reports `ready` or `draining` when the database is usable. Treat an error or timeout as unavailable. Losing the dedicated PostgreSQL ownership connection stops the process so Compose can restart it. Before readiness the application checks the bundled vocabulary for all three difficulty levels and verifies it can serialize a countdown. This runs locally without a provider call or a published game. Startup aborts incomplete games and reopens their rooms. Ask the host to restart play. Keep a single instance even during upgrades.
- Completed rooms expire after two hours. Empty lobbies can expire sooner. Production removes expired rooms, names, sessions, attempts and scores **24 hours after expiry**. The worker processes up to 100 eligible rooms per minute. Backlogs and downtime delay removal. The first production startup can purge already eligible rows. Verify the policy on a restored copy before migrating existing installations.
- The policy governs the live database. Protect backups, volume snapshots and any exported logs separately. Use encrypted storage with a short automatic lifetime, document the recovery window and avoid keeping expired player data in exports. After a restore, keep traffic closed until cleanup catches up.

Check private [Actuator metrics](https://docs.spring.io/spring-boot/reference/actuator/endpoints.html) from the app container.

```sh
docker compose -f compose.production.yml exec -T app wget -qO- http://127.0.0.1:9090/actuator/prometheus
```

Monitor `game_rooms_active`, `game_rooms_open`, game starts and completions, preparation failures and latency, scheduler lag, bank outcomes, socket churn, rejected commands and purge counts. Capture counters externally across restarts. Alert on unavailable health, persistent scheduler lag, failed writes, abnormal admission failures, disk exhaustion and missing backups. For a 30-day observation window the proposed 99.5% availability budget is 216 minutes. Measure successful starts that reach persisted results against the 80% goal. Synthetic traffic is not evidence of student learning or retention.

## Back up, upgrade and roll back

1. Export the current settings. Run `touch "$RUNTIME_DIR/control/drain"`. Verify `/health` reports `draining`. Creation, joining and starting stop. Existing players can finish. Wait until `game_rooms_active` is zero for two samples at least five seconds apart. Check for active or preparing sessions in the database before stopping the app.
2. Set `BACKUP_DIR` to an existing private directory outside the checkout on encrypted storage. Run `sh deployment/backup.sh`. The script verifies the archive index. Schedule equivalent snapshots and verify restores independently. The dump does not contain cluster roles or TLS keys.
3. Restore the archive to a new, isolated database with the bootstrap and application roles provisioned. For example, on a separate staging installation stop the application and use the commands below. Never restore over a live database.
4. Compare counts, ranks and sample completed results. Check Flyway history and run pending migrations on the restored copy first. Resolve ambiguous host or session records before advancing an older installation. For an existing volume, verify role ownership and credentials before switching Compose files.
5. On the production host build the new pair from a clean commit with a new `RELEASE_ID`. Use the install commands without initialization. Keep the drain marker during startup. Verify prior results, asset loading, TLS, health and socket discovery. Remove the drain with `rm "$RUNTIME_DIR/control/drain"` and play a two-person match before opening general access.
6. For rollback, drain again. Use the prior checkout and image tag with `up -d --no-build --wait` only when the schema is compatible. Otherwise recover into a fresh isolated database, test it, and account for writes since the backup before cutting over. Never run `down --volumes` on a live project. This single-host deployment has an interruption during upgrades.

```sh
# Isolated restore test only. Set ARCHIVE to the protected dump path.
docker compose -f compose.production.yml exec -T db createdb -U bootstrap restore_check
docker compose -f compose.production.yml exec -T db pg_restore -U bootstrap --exit-on-error -d restore_check < "$ARCHIVE"
docker compose -f compose.production.yml exec -T db psql -U bootstrap -d restore_check -c 'select count(*) from game_sessions'
```

## Rollout gates

Run the classroom rehearsal and the [multi-room tests](load-testing.md) repeatedly on the intended host. Record phase delivery and acknowledgement percentiles separately, including host clock skew and resource use. Browsers also fetch state on revision gaps or reconnects. Watch `game.start.queued`, `game.start.busy`, `game.start.wait` and `game.start.rejected` alongside scheduler lag. A sustained queue or a `BUSY` response calls for checking provider latency and available resources before admitting more rooms. Measure through the HTTPS driver with the optional scale configuration as well as through the default release. Check mobile and assistive technology behavior, provider costs if enabled, monitoring and actual certificate renewal. Stop expansion if latency exceeds the agreed target, results differ or access controls fail. A local load run cannot establish sustained capacity, uptime or high availability on the deployment host.
