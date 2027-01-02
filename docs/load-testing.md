# Multi-room load tests

## HTTPS scale test

**Result on 3c51741 — three of three independent 20,000-player trials passed.** The largest p99 across all ten operations in each trial was 44, 49 and 79 ms respectively. The largest individual samples were 169, 156 and 190 ms. Each trial verified 500 overlapping rooms of 40 through Caddy. The default production limit stays at one classroom pending validation on the actual host.

### Classroom feature checks

The updated HTTPS scale workflow checks all ten original p99 operations and an eleventh series, `insights`. Each host opens a dashboard after their review. The client reconstructs learner selections from the deterministic pick sequence and verifies the session, number of learners, per-round correctness and skips. An HTTPS run now includes one additional verified request per room. Use `--classrooms` to require these results when checking a log. The historical tables below predate this extension.

An additional [400-player lesson run](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53341297754/job/165194237043) used ten full classrooms starting together, with a different rotation of the example vocabulary in each. It verified 8,000 phase events, 4,000 answer receipts, 400 private reviews, ten host reports and rejection of unauthorized readers. There were zero discrepancies. This is a separate correctness test with concurrent starts and completions. Start and review p99 reached 201 and 277 ms, above the latency target. Scheduler, signal, clue and receipt p99 were 33, 57, 45 and 7 ms.

The 1,000-player regression retained its original ten-room batches and p99 gate. On [P1](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53340050639/job/165190213786), starts reached 225 ms. The [P2](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53340685320/job/165192261148) and [P3](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53341012591/job/165193308190) runs passed all six p99 limits, peaking at 193 and 152 ms. All three verified the full 10,000 selections. Repeat on the deployment hardware before raising admission.

### Reproduction

Run the [HTTPS scale workflow](../.github/workflows/https-scale.yml) on demand. Each trial has its own Linux runner, Docker network, PostgreSQL database, Caddy CA and application. To reproduce a single trial, run the following on a host sized for the app, proxy, database **and** load generator. The full-scale workload is too large for a 7.7 GiB Docker VM.

```sh
node scripts/load-direct.mjs 500 40 --https > /tmp/wordbingo-https.log &&
  node scripts/check-latency.mjs /tmp/wordbingo-https.log --classrooms
```

The `--https` flag is essential. Without it the same tool measures the backend directly. With it, the load client is attached only to the front network. Its fixed destination is Caddy. Each socket verifies the localhost certificate against the temporary CA. Each HTTP request verifies the chain and HSTS header. Connections go through Caddy, Spring and PostgreSQL. Credentials are generated per run. Only the public CA is passed to the driver on stdin.

Each of 20,000 simulated players authenticates a separate WSS connection. REST traffic shares a bounded keepalive pool. The test includes creation, joining, subscribing, presence, all ten rounds, private receipts and individual results. Starting with 704d594, HTTPS registration is paced at one admission every 6 ms with up to four rooms enrolling and 32 concurrent upgrades. It waits for all sockets before starting one room every 180 ms over roughly 90 seconds. The prior profile enrolled up to 12 rooms without a pacing interval and used a 60-second start spread. The profile change reduces arrival pressure, so the results are specific to that ramp. No samples are discarded. Each match still has ten 10-second rounds, a three-second answer spread, and presence checks every 12–20 seconds. All 500 rooms must overlap. It validates every phase revision, command, recorded selection, correctness flag, total and rank, then checks database counts. Times include waiting for an HTTP connection. WSS handshake time covers the TLS connection and HTTP upgrade. It excludes STOMP authentication.

Use p99 for each operation in each independent run. Do not average away a slow trial. The maximum is a separate measure. An interrupted or incorrect game is always a failure. The 20,000-player clients do not render the UI. Real Chromium tests exercise the deployed web build separately. These measurements exclude the public internet, DNS propagation, WAN loss, live model providers and a reconnect storm.

### 3c51741 · [three HTTPS trials](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374667)

Times are in milliseconds. Each cell gives p50 / p95 / **p99** / maximum. The gate applies to p99 for every operation in each trial.

| Operation | [Trial 1](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374667/job/164953520427) | [Trial 2](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374667/job/164953520291) | [Trial 3](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374667/job/164953520493) |
|---|---:|---:|---:|
| Start | 6 / 18 / **28** / 51 | 6 / 16 / **37** / 61 | 9 / 25 / **54** / 119 |
| Scheduler | 9 / 15 / **24** / 59 | 9 / 16 / **27** / 60 | 9 / 18 / **37** / 108 |
| Round signal | 10 / 17 / **29** / 84 | 11 / 19 / **32** / 75 | 11 / 23 / **46** / 116 |
| Clue | 1 / 4 / **10** / 39 | 2 / 5 / **11** / 35 | 2 / 8 / **25** / 95 |
| Receipt | 15 / 29 / **44** / 113 | 15 / 31 / **49** / 131 | 17 / 42 / **79** / 166 |
| Review | 13 / 24 / **38** / 70 | 14 / 24 / **36** / 103 | 16 / 32 / **55** / 111 |
| Create | 2 / 7 / **34** / 169 | 2 / 8 / **21** / 156 | 2 / 12 / **37** / 166 |
| Join | 1 / 5 / **14** / 51 | 1 / 5 / **13** / 50 | 2 / 9 / **19** / 87 |
| WSS upgrade | 2 / 7 / **15** / 70 | 2 / 8 / **17** / 89 | 3 / 14 / **29** / 104 |
| Presence | 1 / 5 / **16** / 85 | 1 / 6 / **18** / 78 | 1 / 12 / **30** / 190 |

Each completed run verified all 20,000 sockets, 400,000 phase events, 200,000 private answer receipts and 20,000 reviews. HTTPS request totals were 328,128, 328,117, 328,349 in table order.

Across the completed trials, sampled memory peaked at 3,014 MiB for Spring, 3,181 MiB for Caddy, 214 MiB for PostgreSQL, 1,181 MiB for the client driver. Samples were taken every 15 seconds. The driver competed with the stack for the same host resources.

The optional scale profile on this revision combines overlapping lobby pulses by player and room, while token renewal remains private to each request. The two preceding revisions used the same ramp. Across the three latest runs the driver verified 984,594 HTTPS requests, 60,000 WSS connections, 1.2 million phase events, 600,000 commands and 60,000 reviews. Peak concurrency was 20,000 per run. The runners reported four CPUs and 15,700–15,982 MiB RAM each.

The workflow enforced p99. Rechecking the three recorded summaries with `--all-samples` also passed. This is a short, synthetic end-to-end protocol test on isolated hosts. Earlier trials had high variance on shared hardware. The tests cannot separate machine differences from the effect of each optimization. Before advertising this capacity, repeat the workload on the deployment host with external load generation, longer sessions, real browser traffic and reconnect bursts.

### 95cb183 · [three HTTPS trials](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53264175214)

Times are in milliseconds. Each cell gives p50 / p95 / **p99** / maximum. The gate applies to p99 for every operation in each trial.

| Operation | [Trial 1](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53264175214/job/164949745571) | [Trial 2](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53264175214/job/164949745973) | [Trial 3](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53264175214/job/164949745803) |
|---|---:|---:|---:|
| Start | 26 / 621 / **878** / 1027 | 6 / 21 / **40** / 134 | 9 / 24 / **62** / 159 |
| Scheduler | 14 / 162 / **301** / 616 | 9 / 16 / **26** / 83 | 9 / 19 / **39** / 248 |
| Round signal | 18 / 171 / **317** / 650 | 10 / 19 / **34** / 108 | 11 / 24 / **53** / 251 |
| Clue | 5 / 53 / **156** / 465 | 2 / 5 / **14** / 55 | 2 / 9 / **23** / 99 |
| Receipt | 27 / 237 / **432** / 736 | 15 / 31 / **50** / 162 | 17 / 39 / **82** / 295 |
| Review | 21 / 88 / **136** / 248 | 13 / 24 / **40** / 97 | 14 / 31 / **53** / 116 |
| Create | 5 / 96 / **202** / 291 | 2 / 10 / **61** / 158 | 3 / 19 / **51** / 152 |
| Join | 5 / 88 / **213** / 2336 | 1 / 6 / **16** / 77 | 2 / 17 / **41** / 134 |
| WSS upgrade | 6 / 40 / **76** / 227 | 2 / 9 / **23** / 114 | 3 / 24 / **58** / 178 |
| Presence | 4 / 553 / **2147** / 2547 | 1 / 6 / **21** / 139 | 1 / 13 / **40** / 234 |

Each completed run verified all 20,000 sockets, 400,000 phase events, 200,000 private answer receipts and 20,000 reviews. HTTPS request totals were 373,620, 328,377, 331,093 in table order.

Across the completed trials, sampled memory peaked at 3,016 MiB for Spring, 3,327 MiB for Caddy, 220 MiB for PostgreSQL, 1,171 MiB for the client driver. Samples were taken every 15 seconds. The driver competed with the stack for the same host resources.

The V6 migration, three answer writers on a 24 ms cycle and startup preflight used the same arrival and gameplay workload as 704d594. Trials 2 and 3 passed all ten p99 thresholds. Trial 1 reached 2,147 ms p99 on presence and 878 ms on starts. At one sample, 14 requests were waiting for a JDBC connection. No trial lost a game. The [database comparison](system-testing.md#lobby-write-comparison) isolates the effect on log volume.

### 704d594 · [three HTTPS trials](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53263089603)

Times are in milliseconds. Each cell gives p50 / p95 / **p99** / maximum. The gate applies to p99 for every operation in each trial.

| Operation | [Trial 1](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53263089603/job/164946333535) | [Trial 2](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53263089603/job/164946333495) | [Trial 3](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53263089603/job/164946333355) |
|---|---:|---:|---:|
| Start | 15 / 102 / **142** / 195 | 45 / 346 / **493** / 675 | 31 / 182 / **237** / 351 |
| Scheduler | 11 / 34 / **71** / 229 | 28 / 254 / **427** / 605 | 15 / 61 / **131** / 297 |
| Round signal | 14 / 46 / **85** / 233 | 36 / 264 / **442** / 652 | 20 / 93 / **203** / 407 |
| Clue | 3 / 20 / **41** / 126 | 11 / 89 / **223** / 376 | 7 / 47 / **98** / 357 |
| Receipt | 11 / 69 / **128** / 283 | 43 / 258 / **365** / 596 | 22 / 147 / **243** / 557 |
| Review | 18 / 53 / **98** / 251 | 26 / 92 / **170** / 277 | 26 / 601 / **977** / 1170 |
| Create | 5 / 40 / **119** / 237 | 7 / 83 / **318** / 958 | 6 / 44 / **83** / 232 |
| Join | 3 / 30 / **62** / 173 | 5 / 69 / **298** / 1375 | 5 / 35 / **68** / 240 |
| WSS upgrade | 5 / 41 / **81** / 201 | 6 / 30 / **53** / 313 | 7 / 46 / **80** / 209 |
| Presence | 2 / 36 / **78** / 208 | 6 / 453 / **899** / 1467 | 5 / 376 / **722** / 1212 |

Each completed run verified all 20,000 sockets, 400,000 phase events, 200,000 private answer receipts and 20,000 reviews. HTTPS request totals were 335,804, 386,427, 338,956 in table order.

Across the completed trials, sampled memory peaked at 3,034 MiB for Spring, 3,291 MiB for Caddy, 228 MiB for PostgreSQL, 1,180 MiB for the client driver. Samples were taken every 15 seconds. The driver competed with the stack for the same host resources.

Only trial 1 passed the full p99 gate. Trials 2 and 3 verified all results but missed the latency target. In trial 2, PostgreSQL recorded 187,458 presence statements and 20,433 grouped writes. Their cumulative execution times were 84.7 and 83.8 seconds. These sums include concurrent work.

### 1,000-player start bursts

Three consecutive runs after startup preflight passed the six p99 checks. Each completed 50 overlapping rooms in batches of ten with 20,000 phase events, 10,000 accepted answers and 1,000 reviews. The runs needed one, seven and three state reads respectively during polling. All used the smaller default application container with one command per write and ungrouped presence. The six operation columns are p99 in milliseconds. The maximum covers all six operations. In the second run one receipt reached 213 ms.

| Burst | Start | Scheduler | Signal | Clue | Receipt | Review | Maximum | Errors / discrepancies |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| [Run 53264175248](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53264175248/job/164949745941) | 124 | 20 | 27 | 12 | 12 | 114 | 152 | 0 / 0 |
| [Run 53264346934](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53264346934/job/164950299385) | 142 | 28 | 103 | 80 | 37 | 165 | 213 | 0 / 0 |
| [Run 53265374709](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53265374709/job/164953520445) | 184 | 35 | 78 | 65 | 46 | 163 | 195 | 0 / 0 |

#### Earlier burst trials

The [5a026e3 burst](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53262034571/job/164943032172) returned p99 values of 127 ms for starts, 23 for scheduler delay, 36 for signals, 22 for clues, 9 for receipts and 83 for reviews. The [704d594 burst](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53263089612/job/164946333589) completed all 10,000 commands and 1,000 reviews with zero discrepancies. Its start p99 rose to 414 ms. The other five p99 values were 115, 127, 121, 160 and 130 ms respectively. On [f37b07d](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53263486061/job/164947560254), the same six p99 values were 196, 61, 79, 56, 67 and 126 ms. These bursts use the smaller default container and ten simultaneous starts per batch.

### Earlier HTTPS trials

The [first completed HTTPS run](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53160369462/job/164619334782) recorded 301,977 verified HTTPS requests, 20,000 WSS connections, 400,000 phase events, 200,000 accepted commands and 20,000 reconciled reviews. Results took 4,275 ms at p99 and presence took 4,187 ms. Gameplay was faster with p99 of 106 ms for signals, 51 ms for clues and 137 ms for receipts. All games completed, but the latency gate failed. The [next three trials](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53261523496) stopped on a WSS handshake failure and two HTTP 502s.

The subsequent tuning shortened the proxy's idle connection lifetime, reduced compression work, cut round trips for room starts and admissions and consolidated review authorization and private selections into one indexed read. The driver now consumes the entire response before returning a connection to its pool. Changes to the server and client were tested together. Differences between runs cannot establish the contribution of a single change.

On [5a026e3](https://github.com/cpratham16/Vocal-Tambola/actions/runs/53262034406), two of three trials completed 200,000 commands and 20,000 reviews. Their review p99s were 1,372 and 41 ms. Even the faster run missed the room creation target at 251 ms. The third enrolled 20,000 players and then encountered a BUSY answer rejection. These runs used the 60-second start spread. The next revision serves routine active heartbeats from committed rosters to reduce database contention. See the [invalidation rules](runtime.md).

## Earlier backend validation on 5f73770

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

The checker accepts raw stdout from one benchmark. It requires a completed game run, all six gameplay timing series and p99 strictly below 200 ms for each. The large HTTPS scenario also requires complete room creation, join, WSS handshake and presence timings, an exact TLS request count, one host report per room for current logs and all game counters. Use `--all-samples` to check every maximum instead. A failed command or incomplete log blocks a release decision. The 1,000-player and both high-density jobs gate correctness and p99. The checker writes a percentile table to the Actions summary, including misses. Validate capacity on the intended host before increasing admission.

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

The driver has a 1,100 MiB cap and two Go processors. Spring uses four JVM processors and G1 with a 50 ms pause goal. Its test limit is 2,800 MiB with a 1,440 MiB heap up to 10,000 players, then 3,600 MiB with a 2,560 MiB heap. The direct test raises file descriptors to 65,536, Tomcat connections to 22,048, socket capacity to players plus 16 and the rate-limit key budget to at least five per player plus 100. The production Compose file retains its conservative limits. Resource samples are taken every 15 seconds and may miss brief spikes.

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

This earlier high-density profile used eight inbound workers and five scheduled writers with a combined 2,048-entry queue. Each writer takes up to 64 commands at a time and inserts valid answers with a single PostgreSQL statement. This reduces independent commits while keeping PostgreSQL durability enabled. A command keeps its server arrival timestamp. Each statement still checks that its round is open when the write runs. A retry or invalid selection goes through the normal outcome check. The standard profile retains the single-command path.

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
