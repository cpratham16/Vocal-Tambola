# Multi-room load tests

## Reproduce locally

Use Node 26 and Docker Compose with loopback ports 18080 and 18443 free. Run from the repository root. Each command builds its own release with fresh credentials, PostgreSQL, Caddy and one Spring process. The driver does not accept a remote URL. It removes its own stack and volumes when it exits normally or encounters a test failure. Do not run two tests on these ports at once.

```sh
node scripts/load-rooms.mjs 1 20 3000 --poll
node scripts/load-rooms.mjs 10 20 3000
node scripts/load-rooms.mjs 10 40 3000 --poll
```

Arguments are concurrent rooms, players per room (20 or 40) and the maximum delay between receiving a clue and sending an answer in milliseconds. The default deterministic spread is three seconds. Zero creates a simultaneous burst. The optional `--poll` sends active presence checks at staggered 12–20 second intervals. If the server is ahead, the test fetches a snapshot. Add `--batch=10` for larger stages to create and start ten rooms at a time. The test fails unless all rooms overlap. Omit `--poll` to isolate round traffic. All users share an IP address. The disposable Compose override sizes room and socket limits for that run and increases IP quotas just for synthetic setup. Production still limits one IP to 30 creates and 180 joins per minute. Verify shared school connections separately.

The load driver obtains room-scoped identities using the public create and join endpoints. It connects each member over WSS, starts rooms close together, plays all ten 10-second rounds, then retrieves each player's results over HTTPS. Each command has its own ID. The test checks revision continuity, matching accepted receipts, recorded cells, correctness, summed point totals including Bingo, rank and database counts. The scoring tests separately check time bonuses and ties. CI also runs three rooms of 40 players with polling, plus a real-browser suite.

The test covers raw STOMP, HTTP and database operations. It excludes rendering, remote network latency, lobby browsing and real user think times. It does not model continuous arrivals or a long soak. A failure stops the stage. Outstanding counts after an early stop include future rounds.

## Timing definitions

- **Start** measures start request to the client's countdown snapshot, including preparation.
- **Round signal** measures the prior deadline to the next active-round notification. It includes scheduler delay.
- **Clue** measures the server's actual round opening to when the client has a usable clue. On the old path this included two HTTP reads. It overlaps with the signal measurement.
- **Receipt** measures submitting a selection to receiving its matching private acknowledgement.
- **Results** measures the completion notification to the personal review response.
- **Scheduler** uses the server timestamps for the interval from the prior deadline to publication. Measurements crossing the host and Docker VM clocks are sensitive to skew. All reported percentiles use nearest ranks and milliseconds.

## Local observations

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

Run `node scripts/load-rooms.mjs 50 20 3000 --poll --batch=5` only after smaller stages pass. The first attempt with batches of ten stopped on a 503 from the start endpoint with 18 rooms active. The driver did not record the rejection reason. The driver now reports a short allowlist of rejection codes. A slower ramp changes the workload, so the ten-room burst remains unverified at this scale.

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

### Final release configuration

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
- These runs exercised one short match per room under synthetic conditions. The 200 ms target is not met for every sample. Tail latency, the startup 503 and the memory ceiling rule out treating 1,000 concurrent players as certified capacity. With the slowest 1% above the target and limited memory headroom, stages of 50 × 40, 100 and 500 rooms remain unverified.
- Before expanding, repeat burst and staggered starts on the deployment host, run a sustained soak with real browsers and reconnects, and collect memory, GC, CPU, scheduler delay, database lock waits and missed receipts. Pause expansion on lost events, overloaded admission, score divergence or insufficient headroom. Increases to per-address quotas for the test are confined to the isolated Compose project.
- The client entry chunk decreased from 507.71 to 398.26 kB (163.66 to 127.87 kB gzip) after moving small animations to CSS. The clock updates the board at visible second boundaries and recalculates after background throttling.
