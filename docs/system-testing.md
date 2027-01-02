# System tests and classroom acceptance

## Scope

A test run uses synthetic names in a fresh, isolated installation. The browser suite uses the built Vite assets served by Caddy, the Spring server and PostgreSQL. Chromium trusts a pin obtained from a hostname-verified handshake against the installation's temporary CA. Playwright's HTTP client receives the same CA. No machine-wide trust settings change. In development, `npm run e2e` still uses Vite and a local backend.

The [load report](load-testing.md) separates protocol-level HTTPS/WSS traffic from actual browser journeys. The load generator uses one WSS connection per player and pooled HTTPS requests. It does not render a page per player.

## Reproduce

Use Node 26, Docker Compose and the checked-out release. Leave localhost ports 18080 and 18443 free. The commands below use disposable databases. Run each Docker test separately. Avoid concurrent benchmarks on the same host.

```sh
(cd client && npm ci && npx playwright install --with-deps chromium)
node scripts/rehearse-release.mjs
node scripts/browser-release.mjs
node scripts/load-rooms.mjs 10 40 3000 --lessons --poll
node --test scripts/latency.test.mjs
```

Use [Verify](../.github/workflows/verify.yml) for the complete Java, JavaScript, adapter, security scan, 1,000-player, release and browser checks. The browser suite takes about five minutes once services are ready. The [HTTPS scale workflow](../.github/workflows/https-scale.yml) runs the larger trials. Each one creates a new database, application, proxy, test CA and driver. Keep the latency samples for each trial separate.

## Automated release evidence

The [classroom release rehearsal](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53341297754/job/165194237124) exercised V7 with a validated teacher lesson, rejected malformed input, checked report access and pre-game privacy, interrupted an active game, restored the stored bank from backup and removed the expired lesson and its session. The [custom classroom job](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53341297754/job/165194237043) verified all 4,000 answers and ten aggregate dashboards with no discrepancies. Its latency measurements are recorded in the [load report](load-testing.md#classroom-feature-checks).

### Earlier release

On 3c51741 the [verification job](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374709/job/164953520770) passed 27 Java tests including 16 database integration cases, 10 client tests, four word-bank adapter tests, three benchmark checker tests and four Chromium journeys against the HTTPS release. This includes retrying after a full room frees a seat, confirming host handover and checking the error screen with axe. The first run of this new check failed because the accessibility tool required an explicit browser context. The fixed test retained the accessibility assertion and passed on both 88ff574 and 3c51741. The workflow also passed lint, frontend build, package audit thresholds, tracked-file inspection and history scanning.

The [3c51741 release rehearsal](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374709/job/164953520780) passed trusted HTTPS and WSS discovery, private metrics, database privileges, membership, input validation, host-only start, pre-game privacy, capacity, drain, interruption recovery, PostgreSQL restore, 24-hour retention and restart with single ownership. The [1,000-player burst](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374709/job/164953520445) reconciled 10,000 accepted commands and 1,000 reviews. See the [full latency measurements](load-testing.md#https-scale-test) before setting admission limits.

## Populated schema upgrade

A local PostgreSQL 17 rehearsal applied the original V1 schema, seeded 500 synthetic finished rooms with 40 players and ten responses each, then executed V2 through V6 sequentially with `psql -1 -v ON_ERROR_STOP=1` per file. After each step the checks found 500 valid host links, 20,000 players, 500 sessions, 20,000 ranked score rows and 200,000 responses. The sum of scores and response points both remained 2,000,000. Attempts to duplicate a room code or a player’s round response failed on the uniqueness constraints after V6. The temporary cluster was removed.

This checks schema compatibility and preservation of counts and totals. The fixture uses placeholder boards and questions. It does not exercise review rendering for arbitrary legacy games or simulate Flyway history on a customer backup. The release rehearsal separately checks a fresh Flyway installation and a restore with the current game format.

### Lobby write comparison

On the same disposable PostgreSQL 17 setup, each schema received 100,000 updates to `last_seen_at` over 20,000 players. Each of five passes used 40 statements of 500 rows. Before each sample the local test repacked the table with `VACUUM FULL` and refreshed statistics to compare newly packed pages. The application migration itself does not repack existing pages.

| Schema | Updates | Heap-only updates | Write-ahead log bytes |
|---|---:|---:|---:|
| V5 | 100,000 | 0 | 52,160,968 |
| V6 | 100,000 | 75,689 | 18,423,952 |

Measured log volume fell by 64.7% in this test. The figures use PostgreSQL update counters and the difference between the starting and ending insert positions in the write-ahead log. This isolated measurement excludes network traffic, authentication and single-row HTTP transaction overhead. It cannot predict the change in p99 response time.

## Coverage and acceptance criteria

| Area | Actions exercised | Required outcome |
|---|---|---|
| Configuration | Exercise difficulty, round count and clue type combinations. Try malformed settings and blank names. | The board is solvable, settings match the contract, invalid requests are rejected and the lobby remains usable. |
| Identity | Use no membership, another room, a non-host and a removed member. Check subscriptions, sending, snapshots, private reviews and presence. | No foreign data, commands, host actions or private attempts cross the boundary. Revocation closes the transport. |
| Capacity | Race for the last seat and start twice. Fill 40 seats, try one more, free a seat and retry from the same form. Exercise a drained and a full server. | Capacity stays bounded, only one start wins, full rooms return 409, the form retains the learner’s input without granting membership, retry succeeds once a seat opens, and admission is refused during drain. Existing play stays available. |
| Concurrent presence | Send 100 overlapping same-room, foreign-room and renewal requests across 16 workers. Roll back a countdown, advance a revision and remove a player. | Only eligible callers receive a replacement token. A rolled-back, superseded or revoked roster cannot grant a stale response. |
| Timers and retries | Submit one millisecond before close and at close, retry a command, change its cell, and hold a transition in another room. | Only the first valid selection persists. A retry confirms the stored selection. A slow transition does not block or duplicate another room's work. |
| Scoring | Miss a round, tie, complete a line simultaneously and finish silently. | Streaks reset, a single Bingo bonus is awarded, ties share rank and silent players remain in the results. |
| Interruption | Interrupt an active session, restart the database and attempt duplicate ownership. | Old game aborts, lobby is recoverable, results stay durable, only one owner runs. |
| Storage | Dump, restore and compare row counts. Exercise records aged 23 and 25 hours past expiry. | Restored counts agree. Only eligible expired data is purged. The database role has no superuser rights. |
| Edge routing | Check SPA deep links, HTTPS headers, WSS discovery, private metrics and blocked file paths. | The built app loads, browser sockets use WSS, operational data stays private and the TLS chain is verified. |
| Recovery and learning | Reload a saved pick, disconnect and reconnect, remove a visitor, finish, compare each review, play again. | The saved choice returns, offline controls disable, private picks stay distinct, and a new game starts clean. |
| Accessibility | Keyboard navigation, form descriptions, 320 and 375 pixel views, landscape, simulated 200% zoom, clipboard fallback and axe. | No critical or serious automated violations on checked screens. No page-wide horizontal overflow. Manual assistive-technology testing remains necessary. |

## Classroom acceptance

The [classroom guide](classroom.md) explains the six features. The new controls use the same application and identity boundaries as the main game.

| Area | Automated acceptance |
|---|---|
| QR invite | Render the actual SVG to a canvas, decode it with an independent QR library, check that its payload is exactly the origin and join code, then open it in a separate browser context. Verify an invalid code never grants membership and a closed room rejects the invite. |
| Dashboard | Test no authorization, wrong classroom, non-host, active game, small group, removal, expiry and a finished class with correct, incorrect and skipped picks. Verify values against all learner selections. |
| Custom lessons | Check all 45 combinations of size, difficulty and mode. Exercise invalid rows, mixed order, host transfer, file import, restart, database restore and deletion. Check for answer leakage before review. |
| Speech | Simulate a local English voice in one Chromium page and no speech service in another. Check opt-in, the exact spoken clue, replay, the next round, disable and review pronunciation. No actual acoustic measurement is implied. |
| Private practice | Shuffle only missed and skipped words, retain a challenge for perfect scores, score a full deck independently and verify the original leaderboard. |
| Adaptive difficulty | Verify initial bands, two consecutive correct answers, demotion, minimum and maximum, fixed mode, individual and aggregate next-game setup and manual overrides. |

The `lessons` workflow job uses ten full classrooms, each with a different rotation of the same vocabulary. It compares each live clue and each post-game answer, definition and example against the source lesson. It independently computes the expected report from the selected board cells and excludes the host. It then verifies the report for every room and checks that a learner and another host cannot read it. This protocol test runs separately from the standard latency gate.

## Human UAT checklist

**Status — awaiting participant feedback.** Automated acceptance can check workflow outcomes. It cannot establish whether a teacher can run a lesson unaided, a learner understands the vocabulary or a screen reader announces a round in time.

Run a supervised pilot on the intended HTTPS domain. Use a teacher, three learners on separate devices and an observer. Use aliases and no real student records. For each task record pass, fail or blocked, device/browser, observation and an issue reference. Omit room codes, tokens, names and identifiable screenshots.

1. **Teacher** — Create a hard synonym game with ten rounds, import the sample list, show the QR code, admit all three learners and explain what they must do. Confirm that the start control is unavailable until a learner joins.
2. **Learners** — Scan a QR code on one physical phone and join by code on another. Try the local voice and replay on a device with speech installed. Confirm the answer is never spoken before review. One learner uses only the keyboard or their normal assistive tools. All identify the current clue and remaining time and select a cell. Confirm they can tell when a choice is saved.
3. **Recovery** — Disconnect one device briefly. Confirm that the other player can continue. Reconnect, reload and verify the right room, phase and selection return without submitting twice.
4. **Moderation** — Remove an extra test participant. Confirm the removed device cannot re-enter with the old link. In a separate lobby, leave as host and confirm the next member can start.
5. **Learning** — Finish the game. Each learner explains one missed word using its definition and example, distinguishes a skipped turn from a wrong answer and checks that only their own choices appear. Try a practice deck and check how the choices change after a miss and two successes. The teacher checks the aggregate report. Use its suggested level, override it, then start a new game with a fresh list and confirm no previous choices carry over.
6. **Pilot decision** — Ask what was confusing, which words were ambiguous, and whether ten seconds was enough with the device used. Record the teacher's decision and outstanding issues. Block rollout on incorrect scores, cross-room disclosure, missing answers, inaccessible essential controls or an unrecoverable room.

| Build and date | Role | Device and browser | Task | Outcome | Evidence or issue | Retest |
|---|---|---|---|---|---|---|
| | | | | | | |
