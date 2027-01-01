# Multi-room load tests

## Validated runs on 5f73770

The recorded output from both workflows passed the 200 ms p99 check and the stricter maximum check. The two workloads ran on separate hosted Linux runners. Times are milliseconds. Earlier failed runs and changes in configuration are recorded below.

### 20,000 concurrent players on the private backend

[Scale job and raw results](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53156751396/job/164607964751) · [tested commit](https://github.com/cpratham16/Vocal-Tambola/commit/5f737707dd087bdb5f3483c08777e96e32ee5043)

The driver connected 20,000 clients before starting 500 rooms of 40. All 500 rooms overlapped. Over ten rounds the driver received all 400,000 phase events and 200,000 accepted command receipts. It issued 222,376 presence requests. All 20,000 personal reviews, selections, totals and ranks reconciled. PostgreSQL confirmed the finished rooms, response counts and rankings. The database recorded 29,530 calls to answer statements. Grouped writes preserved the deadline and uniqueness checks.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 6 | 17 | 38 | 64 |
| Scheduler | 9 | 16 | 23 | 45 |
| Round signal | 10 | 17 | 26 | 50 |
| Clue | 1 | 3 | 8 | 34 |
| Receipt | 7 | 17 | 35 | 112 |
| Results | 8 | 16 | 29 | 56 |

The runner reported four CPUs and 15,700 MiB of RAM. Sampled peak memory was 2.94 GiB for Spring, 219 MiB for PostgreSQL and 673 MiB for the driver. Sampled CPU peaked at 278%, 84% and 72% respectively, with 100% equal to one core. This is a one-match test on the private Docker network. It does **not** establish capacity through the public HTTPS endpoint.

### 1,000 concurrent players through Caddy

The [HTTPS and WSS job](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53156751157/job/164607964199) used the smaller 1 GiB application container and ten-room bursts. All 50 starts were accepted on the first request. All 50 rooms overlapped with 20 players in each. The run confirmed 20,000 events, 10,000 commands, 7,393 periodic checks, two recovery reads and 1,000 reviews. There were zero errors or discrepancies. Memory samples peaked at 770 MiB for Spring, 89 MiB for PostgreSQL and 258 MiB for Caddy.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 46 | 153 | 164 | 169 |
| Scheduler | 12 | 17 | 22 | 27 |
| Round signal | 15 | 27 | 57 | 68 |
| Clue | 4 | 13 | 42 | 54 |
| Receipt | 1 | 2 | 10 | 156 |
| Results | 21 | 133 | 180 | 192 |

For deployment, keep the conservative defaults until repeated tests on the intended host include real TLS traffic, network delays, coordinated reconnects and a sustained soak. Earlier runners varied considerably. A single passing stage is insufficient evidence of a service-level guarantee.

## Reproduce locally

Use Node 26 and Docker Compose with loopback ports 18080 and 18443 free. Run from the repository root. Each command builds its own release with fresh credentials, PostgreSQL, Caddy and one Spring process. The driver does not accept a remote URL. It removes its own stack and volumes when it exits normally or encounters a test failure. Do not run two tests on these ports at once.

```sh
node scripts/load-rooms.mjs 1 20 3000 --poll
node scripts/load-rooms.mjs 10 20 3000
node scripts/load-rooms.mjs 10 40 3000 --poll
```

Arguments are concurrent rooms, players per room (20 or 40) and the maximum delay between receiving a clue and sending an answer in milliseconds. The default deterministic spread is three seconds. Zero creates a simultaneous burst. The optional `--poll` sends active presence checks at staggered 12–20 second intervals. If the server is ahead, the test fetches a snapshot. Add `--batch=10` for larger stages to create and start ten rooms at a time. The test fails unless all rooms overlap. Omit `--poll` to isolate round traffic. All users share an IP address. The disposable Compose override sizes room and socket limits for that run and increases IP quotas just for synthetic setup. Production still limits one IP to 30 creates and 180 joins per minute. Verify shared school connections separately.

The load driver obtains room-scoped identities using the public create and join endpoints. It connects each member over WSS, starts rooms close together, plays all ten 10-second rounds, then retrieves each player's results over HTTPS. Each command has its own ID. The test checks revision continuity, matching accepted receipts, recorded cells, correctness, summed point totals including Bingo, rank and database counts. The scoring tests separately check time bonuses and ties. CI runs 50 rooms of 20 with polling in batches of ten, plus a separate browser suite. The burst test requires a 202 on each start without retry. Linux clients may need `ulimit -n 8192` before starting the Node process.

The test covers raw STOMP, HTTP and database operations. It excludes rendering, remote network latency, lobby browsing and real user think times. It does not model continuous arrivals or a long soak. A failure stops the stage. Outstanding counts after an early stop include future rounds.

## Check the 200 ms target

Capture standard output from one successful command per file. For example, on Linux run the following.

```sh
ulimit -n 8192
node scripts/load-rooms.mjs 50 20 3000 --poll --batch=10 > /tmp/rooms.log &&
  node scripts/check-latency.mjs /tmp/rooms.log
node scripts/check-latency.mjs /tmp/rooms.log --all-samples
```

The checker accepts raw stdout from either benchmark. It requires a completed game run, six complete timing series and p99 strictly below 200 ms for each. Use `--all-samples` to check every maximum instead. A failed command or incomplete log blocks a release decision. The regular HTTPS job gates correctness. The high-density workflow also gates p99. Validate capacity on the intended host before increasing admission.

## Timing definitions

- **Start** measures start request to the client's countdown snapshot, including preparation.
- **Round signal** measures the prior deadline to the next active-round notification. It includes scheduler delay.
- **Clue** measures the server's actual round opening to when the client has a usable clue. On the old path this included two HTTP reads. It overlaps with the signal measurement.
- **Receipt** measures submitting a selection to receiving its matching private acknowledgement.
- **Results** measures the completion notification to the personal review response.
- **Scheduler** uses the server timestamps for the interval from the prior deadline to publication. Measurements crossing the host and Docker VM clocks are sensitive to skew. All reported percentiles use nearest ranks and milliseconds.

## R7 burst and high-density validation

### What changed

The original 50 × 20 ten-room burst failed on the start endpoint with 18 rooms active. Reproduction with safe error reporting identified HTTP 503 `BUSY`, the executor rejection path. Preparation now has four dedicated workers and a bounded queue of 512. The queue test blocks all workers and submits 500 jobs before releasing them. Real overload, draining, capacity limits and startup readiness can still return 503. A rejected preparation rolls the attempt back to the lobby. The 45-second preparation timeout still applies.

The first successful burst after isolating starts delivered 20,000 events and 10,000 matching receipts to 1,000 clients. It still had a 1,379 ms start p99, 285 ms round signal p99 and 309 ms receipt p99. Later changes include the following.

- Publish the shared board in the countdown. Recover missed revisions through authenticated reads. Never broadcast answers, selections or scores during play.
- Resolve exact room and private subscriptions by destination. Index session IDs for disconnect cleanup. This avoids a global subscription scan on the first receipt for each player. Wildcard subscriptions remain forbidden.
- Poll deadlines every 15 ms. Keep at most 64 room transitions outstanding and one per room. Check membership, lock the player and round, validate the deadline and insert the selection in a single PostgreSQL statement. Use the unique indexes to resolve competing commands. Skip score updates when an incorrect answer changes neither points nor streak.
- Verify signed presence calls against current membership in their own query. Only the lobby needs durable last-seen timestamps. Interrupted games get a fresh reconnect window on recovery.
- Fetch each player's own attempts on every review. Coalesce simultaneous reads of immutable standings, board and vocabulary by completed session ID. Clear shared results every 15 seconds and bypass new cache entries at 256 sessions.

### HTTPS burst regression on Ubuntu

[GitHub Actions job for a0213ec](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53123037322/job/164502387640) ran `node scripts/load-rooms.mjs 50 20 3000 --poll --batch=10`. All 50 rooms overlapped. The 1,000 clients received 20,000 phase events and 10,000 matching receipts. All reviews and database counts passed. There were 7,396 presence checks, no recovery reads, no discrepancies and no failed requests. All 50 starts succeeded on the first request.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 46 | 118 | 120 | 122 |
| Scheduler | 8 | 24 | 42 | 63 |
| Round signal | 11 | 30 | 58 | 85 |
| Clue | 4 | 11 | 28 | 40 |
| Receipt | 1 | 2 | 14 | 81 |
| Results | 13 | 43 | 57 | 70 |

Sampled peak memory was 795 MiB for Spring, 89 MiB for PostgreSQL and 253 MiB for Caddy. Sampled CPU peaks were 129%, 24% and 21% respectively. All six p99s and maxima were below 200 ms in this sample. This was a fresh Linux runner. Do not interpret the difference from the older Docker Desktop results as a controlled measurement of the code change alone.

A [second run](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53125160382/job/164509044854) had p99 values of 189 ms for starts, 43 ms for scheduling, 75 ms for signals, 38 ms for clues, 43 ms for receipts and 135 ms for reviews. The highest maximum was 193 ms. Again there were no failed starts or discrepancies.

A [third run](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53125675849/job/164510670097) confirmed 10,000 receipts. All six p99s were below 200 ms. The maximum results time reached 216 ms. Maximum signal and clue delays were 98 and 33 ms.

A [fourth run](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53126451567/job/164513031071) had no failed requests, lost events or scoring discrepancies but exceeded the latency target. Start, signal, clue, receipt and results p99s were 238, 298, 284, 59 and 277 ms respectively. This variability matters when interpreting a pass on shared hardware.

### Private backend benchmark

Use the same Node and Docker setup. The [Backend scale workflow](../.github/workflows/scale.yml) runs the 500-room scenario on demand and on pushes to main changing that workflow. The driver is compiled in Docker from the pinned Go module. It has no host target option. Run one stage at a time.

```sh
node scripts/load-direct.mjs 50 40
node scripts/load-direct.mjs 100 40
node scripts/load-direct.mjs 500 40
```

Each client joins through the HTTP API and authenticates one STOMP connection. A maximum of 96 handshakes run concurrently. Once all clients connect, the driver starts a room every 300 ms or spreads starts across one minute for more than 200 rooms. It verifies all rooms overlap. Players submit one cell per round with a deterministic 0–3 second spread, send presence requests about every 12–20 seconds and retrieve individual reviews. The first pulse occurs 5–20 seconds after connection. Every accepted command, phase sequence, cell, correctness flag, total and rank is checked. PostgreSQL must confirm all completed rooms, ranked players and recorded commands. The driver stops at the first failure or after 15 minutes.

This path uses HTTP and WebSockets inside the private Docker network. It bypasses Caddy, TLS and browser rendering. Presence requests check response status only, with missed game revisions treated as errors. Lobby roster subscriptions, live providers, churn and long soaks are outside this test. Each run starts with an empty database and the bundled question bank.

The driver has a 1,100 MiB cap and two Go processors. Spring uses four JVM processors and G1 with a 50 ms pause goal. Its test limit is 2,800 MiB with a 1,440 MiB heap up to 10,000 players, then 3,600 MiB with a 2,560 MiB heap. The direct test raises file descriptors to 65,536, Tomcat connections to 20,512, socket capacity to players plus 16 and the rate-limit key budget to at least five per player plus 100. The production Compose file retains its conservative limits. Resource samples are taken every 15 seconds and may miss brief spikes.

### Intermediate results

These stages used earlier builds in this tuning pass. The 2,000-player run preceded countdown delivery and the single-statement answer path. The 4,000-player run preceded shared results, indexed subscriptions and the presence change. Both used a 900 MiB driver cap.

| Players | Phase events | Receipts | Reviews | Start p99 | Signal p99 | Clue p99 | Receipt p99 | Results p99 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 2,000 | 40,000 | 20,000 | 2,000 | 280 | 40 | 16 | 24 | 65 |
| 4,000 | 80,000 | 40,000 | 4,000 | 101 | 51 | 21 | 40 | 645 |

At 20,000 players the first run timed out during registration with 15,239 sockets connected. A second attempt with more heap and bounded handshakes connected all 20,000 but stopped with an unexpected or rejected receipt at 140 rooms. This exposed a failure under load. The earlier diagnostic did not distinguish the cause. The driver now reports command mismatches separately from allowlisted rejection reasons. A third local attempt stopped with an HTTP transport error after a long interruption at 16,822 connections. No partial stage counts as a pass.

### 500 rooms on a hosted Linux runner

The first [hosted attempt](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53125160341/job/164509044752) connected every player. An answer was rejected as ROUND_CLOSED after 7,076 ms at 277 started rooms. At the last sample before failure 41 tasks were waiting for JDBC connections. Garbage collection overhead was about 1.4%.

The [first complete run](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53125675882/job/164510670504) enabled prepared queries on first use, generic plans, SSD-oriented PostgreSQL settings and shorter statistics refresh intervals. The test kept durable commits. All 500 rooms overlapped. The driver checked 400,000 events, 200,000 private acknowledgements, 219,332 presence calls and 20,000 reviews. There were no missing commands or review discrepancies. Spring reached 2.95 GiB and the driver 681 MiB. This run used the original 16-connection application pool.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 8 | 36 | 130 | 197 |
| Scheduler | 16 | 50 | 104 | 218 |
| Round signal | 17 | 54 | 107 | 220 |
| Clue | 2 | 8 | 18 | 168 |
| Receipt | 1 | 85 | **544** | 655 |
| Results | 8 | 29 | 56 | 145 |

The maximum measured execution time for the answer statement was 22 ms. That excludes commit, worker queues, socket delivery and client scheduling. The 544 ms end-to-end p99 missed the target. The next trial used 24 inbound workers and 36 database connections. Round closure now inserts only missing attempts instead of trying to insert duplicates for players who answered.

[Increasing the pools](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53126451711/job/164513031513) preserved correctness for all 200,000 answers but missed the latency gate. Receipt p99 was 479 ms, signal 345 ms and results 207 ms. The next run used 12 inbound workers and 20 database connections, disabled query planning statistics, adjusted autovacuum to wake every ten seconds and reserved a worker task per due room without waiting for unrelated rooms to complete. Answer writes still lock the session and player against closing and removal.

The [12-worker attempt](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53127175239/job/164515309990) stopped at 393 rooms after a third-round receipt came back ROUND_CLOSED. The preceding database samples showed 37 and 25 queued connection requests. At the same revision, [the HTTPS check](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53127175177/job/164515309816) reconciled 10,000 answers. Signal, clue and receipt p99s were 75, 23 and 56 ms, but starts and results took 229 and 258 ms at p99.

The [JDBC batch trial](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53127869864/job/164517489999) reached 500 overlapping rooms but stopped after 160,357 confirmations on a rejected command. The driver had classified the reason as "other". It now recognizes BUSY explicitly. The [corresponding HTTPS run](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53127869869/job/164517489815) passed with p99 of 123 ms for starts, 62 ms for signals, 42 ms for clues, 13 ms for receipts and 163 ms for reviews.

The high-density profile now uses eight inbound workers and five scheduled writers with a combined 2,048-entry queue. Each writer takes up to 64 commands at a time and inserts valid answers with a single PostgreSQL statement. This reduces independent commits while keeping PostgreSQL durability enabled. A command keeps its server arrival timestamp. Each statement still checks that its round is open when the write runs. A retry or invalid selection goes through the normal outcome check. The standard profile retains the single-command path.

## Earlier local observations

Docker Desktop reported eight CPUs and about 7.7 GiB for the VM. The Java container used the release limit of 768 MiB and four active processors. The driver shared the host. The cold comparison used ten rooms with 20 players each, a three-second spread and no periodic polling.

Before optimization, the comparator's first 200 players all answered. Round signal p95 was 1,239 ms, usable clue p95 was 2,753 ms and receipt p95 was 1,176 ms. The driver stopped as some HTTP reads of the first round's closing phase returned a newer revision. These numbers cover just the first round. They cannot establish a sustained percentage improvement.

After optimization, each client receives a clue over its authenticated game subscription and accepts only consecutive revisions. HTTP repairs gaps. The server checks session, player and cell in a single locking query, reads the selected word and fetches a prior receipt only on conflict or invalid input. Four workers process bounded batches of due sessions. A round still closes exclusively against answer writes.

### Ten rooms of 20

All 200 clients finished. The driver verified 4,000 phase events and 2,000 private receipts with zero score discrepancies. Recorded peaks at five-second sampling intervals were 410 MiB and 351% CPU for Spring, 83 MiB and 58% for PostgreSQL, and 59 MiB and 72% for Caddy. Docker reports 100% for one fully used core.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 1,397 | 1,603 | 1,623 | 1,626 |
| Round signal | 46 | 96 | 139 | 145 |
| Clue | 15 | 42 | 70 | 72 |
| Receipt | 13 | 77 | 212 | 486 |
| Results | 841 | 1,285 | 1,322 | 1,405 |

### Ten rooms of 40

The first polling run used the full roster and board reads plus a separate presence write. It confirmed 4,000 answers, but a roster request returned HTTP 500 before the results checks completed. Receipt p95 rose to 1,994 ms. The truncated server diagnostic did not establish the exact exception. This run failed the release gate.

The revised client staggers presence checks and compares the session, revision and roster count. It still refreshes immediately on a roster event, a sequence gap, reconnect or completion. The release limits Tomcat to 48 HTTP workers. The JWT parser and verification key are initialized once per process.

In the repeat, all 400 players finished with 8,000 expected events, 4,000 accepted submissions and no score discrepancies. Only eight of 2,974 periodic checks needed a state read. Sampled peaks were 510 MiB and 380% CPU for Spring, 88 MiB and 69% for PostgreSQL, and 126 MiB and 46% for Caddy. The comparator used full reads. The repeat used the revised synchronization protocol and timing. The measurements include both client and server changes.

The game assertions passed. The first cleanup attempt returned a nonzero exit after Docker removed the project because a temporary directory was already absent. Cleanup now accepts absent directories and still reports other errors.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 1,813 | 2,172 | 2,199 | 2,207 |
| Scheduler | 29 | 61 | 89 | 91 |
| Round signal | 42 | 108 | 118 | 119 |
| Clue | 18 | 41 | 63 | 72 |
| Receipt | 7 | 13 | 37 | 290 |
| Results | 977 | 1,230 | 1,291 | 1,334 |

### Fifty rooms of 20

Run `node scripts/load-rooms.mjs 50 20 3000 --poll --batch=5` only after smaller stages pass. The first attempt with batches of ten stopped on a 503 from the start endpoint with 18 rooms active. The driver did not record the rejection reason. The driver now reports a short allowlist of rejection codes. The five-room ramp below changed the workload. The ten-room burst was retested separately.

With five rooms starting per batch, all 50 rooms overlapped. All 1,000 players finished, with 20,000 phase events, 10,000 confirmed answers, 7,395 periodic checks, three recovery reads and no observed disconnects or score discrepancies. Sampled peak CPU and memory were 328% and 765 MiB for Spring, 88% and 102 MiB for PostgreSQL, and 54% and 260 MiB for Caddy. The Spring peak left almost no margin under the 768 MiB container cap.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 270 | 757 | 933 | 962 |
| Scheduler | 25 | 54 | 132 | 215 |
| Round signal | 33 | 144 | 563 | 675 |
| Clue | 8 | 85 | 503 | 627 |
| Receipt | 6 | 106 | 368 | 770 |
| Results | 45 | 108 | 192 | 219 |

### Memory and latency follow-up

The same 50 × 20 scenario ran again with G1, a 352 MiB maximum Java heap and a 75 ms pause target. All 50 rooms overlapped. All 10,000 commands were confirmed and all 20,000 expected events arrived. All 1,000 reviews reconciled with zero score discrepancies. The test made 7,391 presence checks and 14 state reads to catch up. The round-signal and receipt p95s improved in this sample. Results p95 increased from 108 to 225 ms. This is a single repeat on a shared host, so the measurements cannot isolate the effect of garbage collection.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 253 | 713 | 853 | 886 |
| Scheduler | 27 | 60 | 130 | 158 |
| Round signal | 35 | 88 | 184 | 341 |
| Clue | 9 | 31 | 109 | 312 |
| Receipt | 6 | 87 | 323 | 464 |
| Results | 37 | 225 | 281 | 307 |

Spring reached 402% CPU and 767 MiB, PostgreSQL 92% and 99 MiB, and Caddy 48% and 265 MiB. A smaller Java heap did not reduce peak container use. The release therefore keeps the 352 MiB heap and gives Spring a **1 GiB container limit** for additional non-heap headroom. Both tables above used the former 768 MiB limit. Budget separately for PostgreSQL, Caddy, the operating system and backups.

### Earlier 1 GiB release (2bcaed9)

The 1 GiB configuration was rerun with the same five-room batches, 20 players per room and periodic reconciliation. All 50 rooms overlapped and all 1,000 players finished. The driver counted 20,000 expected phase events, 10,000 matching accepted submissions, 7,399 presence checks and four recovery reads. No player disconnected and no rank, score or answer discrepancy was detected. The Docker project and temporary files were removed successfully.

Sampled Spring memory peaked at 802 MiB out of 1,024 MiB, leaving 222 MiB in this run. PostgreSQL and Caddy separately peaked at 99 and 265 MiB. Sampled peak CPU was 473%, 80% and 58% respectively. The JVM processor-count setting sizes internal pools and does not enforce a CPU quota.

| Operation | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Start | 268 | 762 | 960 | 983 |
| Scheduler | 27 | 54 | 84 | 146 |
| Round signal | 34 | 138 | 446 | 567 |
| Clue | 8 | 91 | 439 | 520 |
| Receipt | 6 | 83 | 355 | 547 |
| Results | 48 | 195 | 279 | 313 |

The round-signal and receipt p95s were below 200 ms, but p99s were above it. These figures measure a single-host synthetic run. In particular, the faster starts in smaller batches cannot be used to predict the impact of starting all 50 rooms together.

## Deployment decision

- Keep the default admission limit at one room. To pilot three rooms on a measured host, set `MAX_ROOMS=3` and `MAX_SOCKETS=160` before recreating the app. Check shared-IP admission and leave capacity for reconnects. A single person with multiple tabs can use more than one socket.
- These runs exercised one short match per room. The PRD asks for all question broadcasts below 200 ms. Compare both the p99 and maximum with that requirement. Measure round signals and private receipts separately. A passing correctness run does not certify production capacity.
- Before expanding, repeat burst and staggered starts on the deployment host, run a sustained soak with real browsers and reconnects, and collect memory, GC, CPU, scheduler delay, database lock waits and missed receipts. Pause expansion on lost events, overloaded admission, score divergence or insufficient headroom. Increases to per-address quotas for the test are confined to the isolated Compose project.
- The client entry chunk decreased from 507.71 to 398.26 kB (163.66 to 127.87 kB gzip) after moving small animations to CSS. The clock updates the board at visible second boundaries and recalculates after background throttling.
