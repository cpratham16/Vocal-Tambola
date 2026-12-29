# WordBingo repository audit

**29 December 2026 · Vocal-Tambola · Decision — keep the prototype local until the release blockers below are fixed.**

[Implementation plan](./recovery_plan.md) · [Evidence](#what-ran) · [Findings](#findings) · [Rules to settle](#rules-to-settle)

A host and guest can reach a timed game on the same board. They cannot rely on the board containing every answer, the standings including everyone, or a refresh restoring play. The fastest useful milestone is a complete, fair two-player match with a working review screen and no paid dependencies.

## Where development stopped

The linked public repository had no refs when checked. The local `vocab-tambola` workspace has source and eight planning documents but no Git history. This is a reconstruction from that snapshot, with no known last commit. File references below name the local inputs. This publication contains the review and plan only. The app calls itself **WordBingo**.

| Original phases in `docs/implementation_plan.md` | Evidence in the snapshot | Remaining work |
|---|---|---|
| 0–1 · Setup and storage | Vite, Spring Boot 3.3.0, Compose for Postgres and Redis, five entities, Flyway V1 | Reproducible bootstrap, CI, database invariants and write paths |
| 2 · Rooms | Five REST operations, JWT issuance, host checks, join and removal events | Membership enforcement, concurrent changes, presence and expiry |
| 3 · Content | Express HTTP adapter to Groq, one-hour Redis bank cache, two fallback paths | Real offline content, validated boundaries and consistent grid sizing |
| 4–5 · Engine and transport | In-process round loop, STOMP topics and answer handling | Server deadlines, identity, atomic transitions and recovery |
| **6 · Scoring** | Base, time and streak arithmetic for respondents | **First major unfinished feature.** Complete roster, Bingo, durable history, rankings and reveal |
| 7 · Gateway | Vite proxies development traffic. No separate gateway | Enforce policies in Spring now. Revisit gateway after load evidence |
| 8–10 · UI | Four React routes, forms, lobby, timer, interactive board, podium and definition card | Lifecycle, personal results, accessibility and failure states |
| 11–12 · Verification and release | Test dependency and two infrastructure containers | Automated suites, packaging, observability, deployment and recovery drills |

The original roadmap was implemented out of order. Preserve the existing UI, migration and room flow. Resume across phases 2–6 and 8–10, with tests from the first change.

## What ran

| Check | Observed result |
|---|---|
| `client` · `npm run build` | Passed with Vite 5.4.21. Main JS 540.56 kB minified, 168.81 kB gzip. Chunk-size and stale browser-data warnings. |
| `client` · `npm run lint` | Failed before linting. ESLint 8.57.1 found no configuration and traversed `dist`. |
| `server` · `mvn -B -ntp test` | Java 17, Maven 3.9.12. Recompiled 21 sources, 18 Lombok builder warnings, no test sources. The build passed with zero tests. |
| Both Node packages | `npm ls --depth=0` succeeded with installed dependencies (Node 26.7.0, npm 10.9.2). Neither defines a test script. `node --check mcp-server/src/index.js` passed. |
| Generator alone, no API key | Local `POST /call` for Medium, 20 mixed rounds, 30 cells returned HTTP 200, 20 questions and 10 distractors. First clue was “Clue 1”, with a placeholder definition and example. |
| Client store in isolation | Selected a wrong word, applied round end and opened the next round. The wrong choice remained in `usedWords`. The store's `myPlayerId` was undefined. |
| `docker compose config -q` | Parsed with obsolete `version` warning. Docker engine unavailable. Used a disposable PostgreSQL 17 cluster on loopback instead of the Compose Postgres 15 image. Flyway applied V1 and Spring started. |

### Two-player smoke test

Used two scripted STOMP clients over the local WebSocket transport and ordinary authenticated room operations. Redis and the generator were deliberately offline to exercise Java fallback. No real accounts or model calls were involved.

1. Create a Hard, 10-question, 10-second, synonyms-only room with a 20-person limit. Join one guest and fetch the roster. Player records contain `host` where the client expects `isHost`. Start returned only a message.
2. Subscribe both clients before start. Both received the same 36 cells, including **16 copies of `---`**. Round 2 was an antonym despite the selected mode.
3. Have the host answer rounds 1 and 3 correctly, skip round 2, and have the guest abstain throughout. Inspect round messages, final results and database rows.

| At the end of round 10 | Observed | Required for a complete game |
|---|---|---|
| Scoreboard on both clients | One row named “Player”, 330 points, zero correct, best streak two. Silent guest absent. | Two named rows. Host has two correct and best streak one. Guest has zero points. |
| Round history | Host received 160 in round 1, no entry in round 2 and 170 in round 3. | A miss resets the streak. With the same maximum time bonuses the host would earn 320. |
| Reveal | Zero entries | Ten explained answers with personal marks and distractor states |
| PostgreSQL after both clients received `GAME_END` | Room ACTIVE, current round 0, both end timestamps null, zero response and score rows | FINISHED, round 10, both end timestamps set, 20 round records including misses, two scores under the proposed persistence policy |

The app and disposable database were stopped after the check.

**Limits.** This was a scripted integration check with existing dependencies. Browser interactions, production hosting, load, assistive technologies, live Groq, a live Redis cache and clean installations remain unverified. Findings below are code inspection unless supported by the checks above. No penetration test or dependency advisory assessment was performed.

## Findings

**P0** blocks a trustworthy shared match. **P1** should land before a wider pilot. **P2** addresses maintainability, cost or measured scale. IDs link to the delivery sequence in the [plan](./recovery_plan.md). Java locations are relative to `server/src/main/java/com/wordbingo`, React locations to `client/src`. Line numbers refer to the reviewed snapshot.

### Identity, player privacy and rooms

| ID | Evidence and consequence | Recommended change |
|---|---|---|
| A1 · P0 | `config/SecurityConfig.java:36` permits the whole room subtree. Room reads lack a member check. Start and kick dereference authentication before the service's real host checks. Missing credentials can produce an application error. | Make create and join public by method. Require a verified, current room member for reads and an active host for mutations. Specify 401 and 403 behavior. |
| A2 · P0 | `WebSocketConfig.java` allows all origins and has no inbound authorization. `wsService.js` supplies a CONNECT header, yet `GameController.java:26` takes identity from the answer body. Room isolation does not carry over to STOMP. | Authenticate CONNECT, authorize every subscription and send against current membership, deny client writes to broadcast destinations, and use the authenticated principal. |
| A3 · P0 | `RoomService.java:126` looks up a kick target by ID alone. Removal emits `PLAYER_LEFT`, while the client expects `PLAYER_KICKED` for eviction. No active-game removal UI or subscription revocation. | Scope the target to the room, invalidate access and close the removed player's sessions. Support moderation during play with a defined scoring policy. |
| A4 · P0 | `application.properties` has a built-in JWT signing default. REST and WebSocket origins are unrestricted. Compose publishes development services on host ports. No rate controls for room operations, answers or generation. | Require deployment secrets, allowlist origins, bind local infrastructure to loopback, keep the generator internal and apply operation-specific limits. |
| A5 · P1 | `RoomService.java:75,140` checks count and status before separate writes. Concurrent joins or starts can conflict. Join and kick notify before commit. Code generation uses `Random` and a check before insert. | Serialize changes per room, enforce uniqueness in PostgreSQL, retry code collisions with `SecureRandom` and emit events only after commit. |
| A6 · P1 | `RoomService.java:49` sets creation-based expiry once. Leave clears only local auth. No disconnect tracking, inactivity check, host handover or cleanup. Stale seats count toward capacity and minimum players. | Separate presence from membership, give reconnects a grace period and enforce inactivity, host departure and data deletion policies. |
| A7 · P1 | `CreateRoomRequest` accepts any nonblank difficulty or type. `HomePage.jsx` accepts any six characters as code. Name lengths differ across contract, DTO and schema. Error handling relies on unguaranteed `message` fields. | Normalize and bound input at all entry points. Return stable error codes and field errors. Align names, code alphabet, enums and host flag serialization. |

### Board, vocabulary and scoring

| ID | Evidence and consequence | Recommended change |
|---|---|---|
| B1 · P0 | `HomePage.jsx` offers Easy with 30 questions. `GameOrchestrator.java:45–56` fits only 20 cells, shuffles answers with distractors and truncates. At least ten unique answers cannot appear. Even valid counts can lose answers with excess distractors. | Use one capacity policy, preserve every answer, fill exactly with unique distractors and verify the shuffled board before start. |
| B2 · P0 | `mcp-server/src/index.js` creates dummy clues without a key. `LlmService.java` alternates types regardless of mode and always supplies ten distractors. Difficulty has no effect on fallback content. | Share one reviewed offline bank across paths. Require usable clues, correct relation, difficulty, definitions and examples. |
| B3 · P0 | Node only normalizes model JSON. Java deserializes fresh and cached banks with no semantic checks. `LlmService.java:52` handles a cache-write failure like a provider failure and discards good content. | Validate all sources, including cache hits. Bound provider time and retry cost. Isolate cache errors and reject incomplete, duplicate or ambiguous content. |
| B4 · P0 | `GameController` uses server receipt time but commands lack session and round IDs. `GameOrchestrator.java:110,156,201` clears and mutates shared responses without a phase, grid or deadline check. Changed selections keep the earliest timestamp. | Serialize submissions and closing per room. Bind a selection to a cell, session, round and deadline. Acknowledge it privately and make retries idempotent. |
| B5 · P0 | `ScoringEngine.java:24–66` reconstructs start from evaluation time and iterates only responses. Skipping preserves a streak, and silent players disappear. `buildGameEnd` hardcodes “Player” and zero correct, substitutes current for best streak and leaves ties to iteration order. | Score the frozen roster against actual timestamps, including misses, and compute deterministic standings from durable round facts. |
| B6 · P0 | `getCorrectMarks`, `bingoWinner` and `computeBingoBonus` have no award path. Random distractors can block every winning line even for a perfect player. | Guarantee a reachable line, track correct cell indices and award the first qualifying player exactly 200 once. |
| B7 · P0 | `ROUND_END` broadcasts correct answers, player choices and totals. `GamePage.jsx` displays a live score. This conflicts with PRD GL-07. `useGameStore.js:56–59` crosses out even wrong guesses, preventing later correct picks. | Keep shared progress neutral, remove live score leakage and allow a previously guessed cell in another round. |
| B8 · P0 | `ScoringEngine.java:92` sends an empty reveal. `ResultsPage.jsx:153` would mark every answer missed even with definitions. Cell state is keyed by text and ignores personal history. | Return per-round personal selections alongside common definitions, examples and rankings. Render correct, wrong, missed and unused cells with text cues. |

### Persistence, recovery and operational readiness

| ID | Evidence and consequence | Recommended change |
|---|---|---|
| C1 · P0 | V1 defines response and score tables but there are no corresponding repositories or writes. `GameOrchestrator.java:68,149` inserts a session and eventually drops in-memory state without updating progress, closing the session or finishing the room. | Commit round history, progress and final totals transactionally. Publish completion after commit. Support replay-safe finalization and result reads. |
| C2 · P0 | `RoomController` marks a room ACTIVE before async initialization. Exceptions only log. A failed session can strand the room or leave stale in-memory state. | Claim preparation once, bound it, report failures, cancel timers and allow a safe retry. Recover interrupted work on boot. |
| C3 · P0 | The state and results endpoints in `docs/api_contracts.md` are absent. `LobbyPage.jsx:21–23` alone opens sockets and restores the host flag from volatile room state. Refresh can hide host controls or leave game/results blank. | Bootstrap all routes from authenticated snapshots. Subscribe, reconcile event versions and restore only the caller's private state. |
| C4 · P1 | `wsService.js:11,53` checks active rather than connected and keeps one global client. `ResultsPage.jsx:42–45` resets only room state. Replay can stay subscribed to the old room. Client selection precedes any confirmation. | Scope transport to token and room. Tear down old subscriptions and stores, surface offline/pending states and retry only the same live command. |
| C5 · P1 | V1 has no same-room host foreign key or single-open-session constraint. `GameSessionRepository` assumes at most one session per room. Entity builders ignore initializers in 18 places. | Add a forward migration after checking existing data. Align queries to current vs historical sessions, constrain values and make defaults explicit. |
| C6 · P1 | `GameOrchestrator` holds an async worker through sleeps and sends per-second ticks. The scheduler field is unused. Simple broker and game maps are process-local. Redis only caches banks. | Use scheduled transitions and absolute deadlines. Bound workers, monitor lag and establish one room owner. Benchmark a single instance before distributing it. |
| C7 · P1 | `mcp-server/src/index.js` accepts loosely converted counts, logs and returns raw invalid output, and exposes `/call` without service authentication. `useAuthStore.js` persists credentials across tabs. No retention policy for names or answers. | Restrict the adapter, validate request sizes and shapes, redact logs, minimize browser storage and expire player data on an explicit schedule. |

### Usability, accessibility and delivery

| ID | Evidence and consequence | Recommended change |
|---|---|---|
| D1 · P1 | `HomePage.jsx:132–210` labels lack control associations. The lobby copy icon has no accessible name and reports success before the clipboard promise settles. `Button.jsx:31` and `GridCell.jsx:20` remove handlers without native disabled state. Loading forms can still submit. | Connect labels and errors, name actions, honor disabled and pressed states, handle copy errors and guard duplicate submission. |
| D2 · P1 | White text on configured coral is about 3.34:1 and on teal 2.31:1. Both fall below the 4.5:1 normal-text target. Six columns at 320 px leave about 43 px per cell after padding and gaps, before long words. Results use 40 px minimum height. | Use contrast-tested text, readable wrapping and visible focus. Check the project's 44 px target, keyboard, reduced motion, zoom and screen-reader announcements. [W3C contrast guidance](https://www.w3.org/WAI/WCAG21/Understanding/contrast-minimum.html) |
| D3 · P1 | `LobbyPage` swallows fetch failures and has no pending start state. Game countdown displays a zero timer before play. No explicit recovery for expired access, a dropped connection or preparation failure. | Give each state a message and next action. Show time from the server deadline, disable actions until ready and allow safe re-entry. |
| D4 · P0 | No automated suites or CI workflows. README calls missing Maven wrappers and implies Spring loads `server/.env` without a configured loader. Separate dev/prod profiles are only comments. | Add reproducible commands, documented environment injection, CI checks with real test counts and isolated service fixtures. |
| D5 · P1 | Architecture describes shared Redis state, API gateway and authenticated sockets. Event docs promise duplicate rejection and private recovery. Start docs promise a session ID. Source implements a custom HTTP adapter despite the MCP name. | Version the actual request, response and event contracts. Separate current behavior from proposals. Document the provider and adapter precisely. |
| D6 · P1 | Compose omits app services. `vite.config.js` provides local proxying only. No release images, production WebSocket routing, readiness checks, release workflows, restore procedure or service metrics. | Build a staging deployment with TLS, WebSocket upgrade support, SPA rewrites, health checks, safe migrations, backups and rollback drills. |
| D7 · P2 | Large single JS chunk, missing `/favicon.svg`, duplicated grid-size logic, map-shaped events, unused dependencies and placeholder code add maintenance work. No evidence for PRD engagement, learning or scale targets. | Remove unused imports and packages after checking usage, split routes if measurement supports it, share typed contracts and define privacy-conscious metrics. |

## Rules to settle

These are proposed decisions for the next implementation, subject to product review. They resolve inconsistencies across the PRD, event reference and current behavior.

| Decision | Proposed behavior and rationale |
|---|---|
| Difficulty vs question count | Keep all 15 combinations. Let difficulty control vocabulary. Use 20 cells for 10/15 questions, 30 for 20, 36 for 25/30. Every game retains distractors. This revises the PRD's difficulty table. |
| Commitment and feedback | First valid selection locks for that round, with a private receipt. Keep cells available in later rounds. Reveal correctness, Bingo and standings at the end per GL-07. Use the PRD's two-second gap instead of the current five. |
| Bingo on rectangles | Count full rows and columns, plus the two full diagonals on square boards only. Require a possible line at generation. Resolve simultaneous completions by server acceptance order. |
| Streak and ties | First correct earns +10, capped at +50. Miss or wrong resets. Show best streak. Equal scores share competition rank (1, 1, 3), with stable display order. |
| Recovery and scale | Start with one Spring instance and durable PostgreSQL history. Treat Redis as an optional bank cache. Resume clients from a snapshot. Explicitly abort interrupted games until crash recovery is proven. |

**Next step.** Start with the [first change and acceptance tests](./recovery_plan.md#r0--capture-the-baseline) before changing gameplay. Each finding above has a delivery owner by component and a verification gate in that plan.
