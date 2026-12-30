# Local release verification and rollout limits

For the single-host HTTPS release, see the [production runbook](production.md). The stack described here is for local HTTP staging. Do not point a second instance at the same database. Startup reconciliation aborts interrupted games.

## Run an isolated stack

Set DB_PASS and JWT_SECRET as described in the README, then run from the root.

```sh
docker compose -f compose.stack.yml -p wordbingo-local config -q
docker compose -f compose.stack.yml -p wordbingo-local up --build --wait
```

Open http://localhost:8181. Caddy serves the SPA and forwards the API, health and WebSocket paths. PostgreSQL and the backend have no published ports. To stop it, use `docker compose -f compose.stack.yml -p wordbingo-local down`. Keep the named volume and database credentials together.

For the optional model provider, supply an independent random BANK_TOKEN and a GROQ_API_KEY through the process environment, then add `--profile ai` before `up`. Only the adapter receives the model key. Offline is the default. An unavailable provider falls back to the bundled bank. No Redis is required.

Use this localhost configuration only for local evaluation. The production Compose file supplies HTTPS, same-origin WSS, a restricted database account and the agreed retention period. Avoid logging secrets, raw provider responses and rosters. Keep backups private.

## Migration and rollback

1. Drain active rooms. Record the release ID and Flyway history. Before applying V2 check for multiple open sessions per room and mismatched host references. Resolve ambiguous records explicitly.
2. Back up PostgreSQL with `pg_dump -Fc` into access-controlled storage. Restore to a fresh database with `pg_restore --exit-on-error` and compare table counts and representative finished results. Confirm that host membership and open-session constraints apply successfully. Do not modify applied migration files.
3. Bring up a single service with the matching web build. Confirm `/health`, `/ws/info`, direct SPA routes, two participants and persisted results. Check removal, replay and optional provider outages.
4. If results disagree, pause admissions, preserve diagnostics, drain games and roll back to a schema-compatible image pair. Otherwise restore a verified backup to a new database and validate it before switching traffic. Never reset a live volume to clear a migration error.

## Pilot gates

- Record preparation duration, accepted/rejected commands, scheduler delay, end-to-end event latency, reconnects, cache hit rate, provider cost and completed vs started games. Use synthetic rooms and anonymous aggregates.
- With an authorized staging environment, start with one room, then 10, 50, 100 and 500. Measure 20 and 40 players per room separately. Watch CPU, memory, connection pools and database lock waits. Report p50, p95, p99, maximum event delay, delivery errors and score discrepancies. The 200 ms goal is unverified. Stop at the first sustained error or capacity limit.
- Rehearse backup restore and interruption handling. Validate expiry and actual deletion separately. Verify assistive technology support manually. Do not infer uptime, learning gains or returning-player rates from smoke tests.
- See the [multi-room load report](load-testing.md). The scheduler handles up to 32 due games per batch using four workers. Monitor deadline lag, HTTP and database contention, and answer acknowledgements before changing the admission limit. Distributed ownership and crash-safe resume are future work.
