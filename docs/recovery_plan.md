# WordBingo implementation plan

**29 December 2026 · [Original audit](./repository_audit.md) · [Runtime contract](./runtime.md) · [Release guide](./operations.md)**

## Delivery record

The checklist below is the original acceptance plan. This table records the implementation pass and distinguishes working features from remaining validation.

| Phase | Implemented and exercised | Remaining work |
|---|---|---|
| R0 | Sanitized source, locked installs, Spring Boot 4, shared room contract, CI, full history and local secret checks | Expand executable fixtures beyond the room contract |
| R1 | Room-specific authorization, cross-room and invalid frame tests, immediate socket revocation, shared-IP limits, serialized last seat and double start | Verify limits with the pilot network topology |
| R2 | Offline vocabulary, 45 configurations × 20 seeds, optional adapter with HTTP provider and cache fault tests | Human editorial review and optional live provider cost validation |
| R3 | Single-owner PostgreSQL guard, fenced starts, timed phases, parallel answers with idempotent retries, interruption recovery | Distributed failover and crash-safe active game resume remain outside this single-host release |
| R4 | Rankings, Bingo, committed review, expiry and scheduled deletion. A PostgreSQL 17 restore preserved two games, four scores and 40 turns. The Docker rehearsal restores a PostgreSQL 15 copy including 40 simultaneous answers. A populated [V1–V6 upgrade rehearsal](system-testing.md#populated-schema-upgrade) preserved counts and point totals. | Confirm restore time and data integrity on the actual host |
| R5 | Reconciliation, reload, offline recovery, removal during play, handover and replay through two real ten-round matches | Monitor reconnects during a hosted pilot |
| R6 | Local fonts, form errors, keyboard, axe, 320/375 px views, landscape, simulated 200% zoom, clipboard fallback and a 40-person lobby | Manual assistive technology and physical device pass |
| R7 | [Single-host release](production.md), local TLS and WSS, private metrics, admission, drain, restart, restore and 24-hour production retention after expiry | Public domain and certificate, monitored pilot, rollback on the target host and higher concurrency gates in the [load report](load-testing.md) |

### Classroom features

[Classroom guide](classroom.md) · [Acceptance and system tests](system-testing.md)

| Priority | Delivered | Follow-up |
|---|---|---|
| P1 | Private missed-word practice, locally generated QR invites and aggregate post-game reporting for the current host | Observe a teacher running a debrief and learners joining by phone |
| P2 | Opt-in local clue speech, review pronunciation, pasted and imported custom lists, V7 storage | Listen on pilot devices and review lesson meaning |
| P3 | Adaptive private practice, fixed-choice alternative and editable next-game suggestions for individuals and classes | Validate thresholds with teachers before drawing learning conclusions |

### Multi-room follow-up

A dedicated game start queue resolved the reproduced HTTP 503 BUSY burst. The [load report](load-testing.md) now includes repeated end-to-end HTTPS and WSS trials with up to 500 overlapping rooms of 40, plus separate 1,000-player burst and direct backend tests. All three paced HTTPS trials on 3c51741 verified 200,000 answers each and passed the ten p99 checks. The highest p99 was 79 ms. The report preserves earlier failed trials. Keep the production cap conservative until the intended host passes repeated HTTPS, soak and reconnect tests.

The [system and acceptance guide](system-testing.md) lists the automated release checks and the outstanding human pilot. The browser workflow exercises the built client through Caddy. The next release decision needs teacher and learner feedback, manual assistive technology checks and measurements on the intended deployment.

### Earlier single-room measurement

One local Docker Desktop run used 40 synthetic clients in one room with the built-in bank. The answer path now takes shared round locks and serializes only competing submissions by the same player. The preceding run with exclusive round locks had a 390 ms p95 acknowledgement time. These are single bursts with cold application paths. They are not a sustained capacity estimate.

| Operation (ms) | p50 | p95 | p99 | Maximum |
|---|---:|---:|---:|---:|
| Parallel HTTPS snapshots | 136 | 157 | 158 | 158 |
| Countdown deadline to WSS round signal | 93 | 95 | 95 | 95 |
| Send answer to private WSS receipt | 225 | 236 | 238 | 238 |

All 40 receipts matched their commands and 40 responses were persisted. The signal does not include the browser's subsequent snapshot fetch or rendering. The 200 ms goal remains open. Run `node scripts/rehearse-release.mjs` on the intended host before raising the default one-room cap. Public release and the PRD's scale goals require separate validation.

## First milestone

Run a complete game with a host and guest, without Redis or a model key. Both clients get the same solvable grid. A missed turn resets a streak, a silent player stays on the scoreboard, and a reload restores the correct screen. The game ends with saved results and a personal vocabulary review. A second game starts with clean state.

This plan continues the local WordBingo prototype. The original 13-phase draft remains useful for intent. Its phase 6 scoring work is the largest unfinished feature, but identity, board construction and round boundaries determine whether any score can be trusted.

## Delivery sequence

Each row is a reviewable work package. The estimates are engineering days for one developer familiar with the stack, including tests and excluding infrastructure procurement and vocabulary editorial review. Re-estimate after R0.

| Order | Work and primary owner | Requires | Days | Audit IDs |
|---|---|---|---:|---|
| R0 | Source baseline, contracts and CI · project tooling | Local source | 1–2 | D4, D5 |
| R1 | Identity, membership and atomic rooms · Spring | R0 | 3–5 | A1–A5, A7, C5, C7 |
| R2 | Playable board and offline bank · game engine and generator | R0 | 2–4 | B1–B3, C7 |
| R3 | Round state and answer acceptance · engine and STOMP | R1, R2 | 3–5 | B4, B7, C2, C6 |
| R4 | Scoring, Bingo, persistence and review API · Spring and PostgreSQL | R3 | 4–6 | B5, B6, B8, C1, C5 |
| R5 | Reconnect, results, moderation and replay · React and Spring | R4 | 3–5 | A3, A6, B7, B8, C3, C4, D3 |
| R6 | Accessible classroom pilot · UI and QA | R5 | 2–4 | D1–D3, D5, D7 |
| R7 | Staging, capacity and operations · delivery and platform | R6 | 3–6 | A4, C6, C7, D6, D7 |

**Planning range** — 16–27 engineering days through the first milestone (R0–R5), 21–37 through the staging evaluation. R1 and R2 can proceed independently. Large-scale infrastructure changes depend on measured bottlenecks and are outside these estimates.

## R0 — Capture the baseline

**First change.** Record the current source safely and automate the [two-player smoke test](./repository_audit.md#two-player-smoke-test). Preserve its observed behavior as review evidence. Write regression assertions for the intended outcomes, then enable each as its fix lands.

- [ ] Establish a versioned working copy from the local snapshot. The public repository initially contains only this review and plan. Before any source publication, review the intended file list, remove embedded deployment defaults, scan for secrets and confirm source publication scope. Preserve existing remote history. Exclude real environment files, IDE state, dependency trees and build output.
- [ ] Add the Maven wrapper or use installed Maven consistently. Correct the local README. Document process environment injection for Spring and separate Node dotenv handling. Use locked `npm ci` installs. Pin a tested Node version and Java 17. Add ESLint configuration scoped to source and ignore `dist`.
- [ ] Create Spring unit tests, a PostgreSQL 15 integration job with Flyway, Node tests for the generator and Vitest tests for the stores. Wire `mvn verify` to actually execute integration tests. Add CI build, lint and test jobs, including dependency and secret checks. Require a nonzero test count per suite.
- [ ] Agree on the [proposed rules](./repository_audit.md#rules-to-settle). Update local PRD, API, event and architecture documents together. Use request/response fixtures shared by server and client tests. Call the current Node service an HTTP word-bank adapter. Require a separate use case before implementing full MCP tooling.

**Exit check** — A clean copy can start locally with no model key. CI verifies room creation, joining, Flyway V1 and a real STOMP subscription. The README commands match package scripts.

## R1 — Enforce room boundaries

- [ ] Replace the broad REST matcher in `SecurityConfig`. Allow anonymous creation and join, keep transport negotiation compatible with SockJS, and require a valid room principal on protected routes. Centralize membership and host checks across controllers and services. Bind the principal to token subject, room and current non-kicked membership. Parse the token once.
- [ ] In `WebSocketConfig` authenticate STOMP CONNECT headers and set the user before authorizing messages. Restrict SEND and SUBSCRIBE by destination and membership. Deny direct client publication to broker topics. Recheck expiry, disconnect revoked sessions and protect private receipts. Follow [Spring token authentication](https://docs.spring.io/spring-framework/reference/web/websocket/stomp/authentication-token-based.html) and [Spring message authorization](https://docs.spring.io/spring-security/reference/servlet/integrations/websocket.html).
- [ ] Require secrets outside local tests. Configure trusted origins, connection limits and per-operation rate limits. Test the classroom case where many players share an IP. Keep the generator private. Avoid logging tokens, roster contents or raw generation output.
- [ ] Normalize names to 2–20 trimmed characters, validate code, numeric options and enums. Emit explicit `isHost` and stable error codes. Scope target lookup by ID and room. Enforce host protection in a transaction. Notify subscribers after commit.
- [ ] Lock the room row for join, kick and start. In a new migration, enforce at most one open session per room and host membership integrity. Inspect existing unfinished records before applying constraints. Resolve code collisions by retrying the create transaction.

**Exit check** — Protected requests without credentials return 401. Wrong-room, revoked and non-host operations are denied consistently. A kicked player loses reads, messages and answer access. Two simultaneous joins for one seat admit exactly one player. Double start creates one preparation attempt. Contract tests verify `isHost`.

## R2 — Guarantee a playable board

- [ ] Extract a single Java grid policy. Let the UI display server-provided settings. Send explicit cell count to the adapter. Use 4×5 for 10/15 rounds, 5×6 for 20, and 6×6 for 25/30. Difficulty controls vocabulary. This preserves all options in the current form.
- [ ] Make the Spring service own one versioned offline bank. Have Node explicitly report unavailable generation when unconfigured. Curate at least 30 distinct usable answers per difficulty and single-type mode, enough extra distractors for every size, and mixed sets without overlaps. Review meaning, ambiguity, examples and difficulty with a human.
- [ ] Validate adapter inputs with the existing Zod dependency. Require normalized, nonempty, unique cells, requested relation types, exact counts, sequential rounds, definitions and examples on the Java side too. Bound lengths to UI and database limits. Reject duplicate or ambiguous answers. Validate cache entries against the same schema.
- [ ] Reserve answer positions for at least one randomly selected complete winning line. Fill remaining cells by sampling without replacement. Shuffle answer assignments so the winning line is not tied to clue order. Save the final layout once. Use seeded randomness in tests.
- [ ] Set a total generation deadline, at most one retry within it, then validated offline content. Cache verified generated results by policy version and settings. A failed cache write must preserve a good response. If every bank fails, return a retryable preparation error.

**Exit check** — Exercise all 45 difficulty × count × type combinations over multiple seeds. Each has the requested question count, every answer exactly once, no blanks or padding and at least one achievable Bingo. Cover malformed JSON, duplicate/case variants, no key, provider timeout, cache corruption and cache write failure.

## R3 — Make the server authoritative for each turn

- [ ] Replace the sleeping loop in `GameOrchestrator` with scheduled transitions and a serialized per-room command handler. Inject a clock and scheduler. Separate slow generation and database work from timing tasks. Track room and round phases explicitly.
- [ ] Claim `LOBBY → PREPARING` in one transaction and return an attempt ID with HTTP 202. On success commit the session and frozen roster before `ACTIVE`. On failure return to lobby, emit a safe error and cancel work. Fence stale callbacks by attempt, session and round.
- [ ] Run a five-second countdown, a half-open interval `[opensAt, closesAt)` for each question, then a two-second gap. Close exactly once. Send server time and deadlines so clients can render remaining time locally. Do not reveal scores or correctness during play.
- [ ] Replace the raw payload map with `{sessionId, round, cellIndex, commandId}`. Resolve player identity from the connection. Verify eligibility, phase, range and deadline. Persist the accepted selection and server timestamp before returning a private receipt. Repeating a command returns the same outcome. Another selection cannot replace it.
- [ ] On restart reconcile unfinished sessions. Initially mark interrupted active games aborted, clear leases and offer a fresh session. Keep completed results immutable. Document the lost-game tradeoff until durable live resumption is tested.

**Exit check** — With a fake clock, a valid selection 1 ms before close counts. One at close does not. Delayed prior-round frames, duplicate commands, concurrent closing, failed initialization and outdated timers never create additional awards or strand a room. Public payload fixtures contain no answer keys or player choices.

## R4 — Finish scoring and save results

- [ ] Add response and score repositories. Preserve V1 and add a migration with roster snapshots, command identifiers, cell positions, timing and close state as needed. Keep existing composite uniqueness. Reuse an accepted response row when scoring and insert explicit miss rows for eligible nonrespondents.
- [ ] On close, process the full eligible roster. For correct answers compute `100 + floor(50 × remainingMs / durationMs) + min(10 × currentStreak, 50)` after incrementing the streak. Clamp remaining time. Misses and wrong answers earn zero and reset the current streak. Track best streak and correct count separately.
- [ ] Keep per-player correct cell indices. Check complete rows and columns, plus both diagonals for square boards. Among new winners use server receipt order, with a durable sequence for equal timestamps. Store one winner per session and apply +200 once. A player completing two lines earns one bonus.
- [ ] Transactionally finalize round records and advance progress. On the final round persist named scores, competition ranks, winner, room FINISHED and both end timestamps. Publish `GAME_END` only after commit. On retry, return committed results without applying points a second time.
- [ ] Implement the documented member-only state and results reads. Results include common rankings and vocabulary plus only the caller's own attempts. Render results from the same persisted projection after refresh. Keep selection history by round so a wrong guess and later correct answer on the same word both survive.

**Exit check** — Run the deterministic score fixture below, a simultaneous Bingo, a tie, a player with no answers and a retry after final commit. A two-player, ten-round match with both eligible throughout leaves 20 response rows, two scores, the last round and two end timestamps. Restarting the app preserves the result.

## R5 — Restore sessions and complete the player flow

- [ ] Move connection ownership out of `LobbyPage` into a room-level route wrapper. Key it by room and authenticated player. Subscribe before requesting the snapshot, buffer events during loading and apply only newer versions for that session. On a sequence gap or reconnect, fetch again. Resolve host controls from server membership.
- [ ] Show connecting, preparing, retrying, pending selection, accepted, expired, removed and aborted states. Use the connected signal for sends. Retry an unconfirmed command only if the same round is still open. Keep previously chosen cells selectable in later rounds. Remove the live score.
- [ ] Add explicit leave and active host moderation. Proposed policy gives disconnected players 60 seconds to reconnect, then releases abandoned lobby seats. Transfer a departing host's role to the earliest remaining connected member. Close an empty lobby. A disconnected active player receives misses. Kicked players keep prior history for reconciliation but leave the ranking and lose access immediately. Keep a departed winner’s Bingo in the audit history and never award it twice.
- [ ] Enforce the PRD's two-hour inactivity expiry using meaningful activity and a cleanup task. Align token renewal with active sessions. Use room-scoped, short-lived identity and clear stale state on sign-out, removal and replay.
- [ ] Make `ResultsPage` use server rank, real names, correct count, best streak and Bingo. Pair a labeled reveal grid with a round-by-round review showing clue, selection, answer, definition and example. On Play Again disconnect, reset stores and return to the room form.

**Exit check** — Two isolated browser contexts complete the milestone. Refresh during lobby, countdown, question, gap and results. Drop and restore a connection, remove a third participant, skip a round, then play a second room. No old events or personal history appear in the next game.

## R6 — Prepare a classroom pilot

- [ ] Fix form labels, errors, disabled controls, keyboard focus, selection semantics and clipboard failure handling. Announce clues and major timer milestones without reading each tick. Respect reduced motion and add non-color status labels. Check normal text contrast against [WCAG 2.1 guidance](https://www.w3.org/WAI/WCAG21/Understanding/contrast-minimum.html).
- [ ] Test 320 px and 375 px phones, landscape, desktop and 200% zoom with long words and 40 players. Preserve board coordinates. Use a readable compact mode or an explicitly scrollable board with accessible navigation when 44 px cells cannot fit.
- [ ] Add Playwright and accessibility checks to CI alongside manual keyboard and screen-reader review. Exercise invalid codes, room full, slow start, preparation retry, denied clipboard, disconnection and missed events. Run at least one real-duration game outside the fake-clock suite.
- [ ] Update setup, architecture and contract references to match the tested release. Review unused dependencies, route loading, browser data, favicon and first-load performance. Record a baseline before optimizing.

**Exit check** — Both players can join, finish and learn from mistakes on small screens and with keyboard navigation. No outstanding P0 findings. Attach test evidence and document remaining accessibility limitations before a supervised pilot.

## R7 — Validate release and scale

- [ ] Package the frontend, Spring and optional generator. Configure production secrets, TLS, same-origin API and SockJS routing, SPA fallback and private data services. Add readiness and liveness checks. Test a clean install, a V1 upgrade and a backup restore on staging.
- [ ] Measure preparation time, provider cost and fallback rate, cache errors, active rooms, dropped connections, timer drift, rejected answers by reason, committed results and end-to-end event latency. Use anonymous aggregates. Agree on a deletion period for names, sessions and responses before collecting pilot data.
- [ ] Run controlled staging load in steps of 1, 10, 50, 100 and 500 rooms, first at 20 players and then at 40. The original 500 × 20 test covers only half the PRD's 20,000-user target. Record p50, p95, p99 and maximum delivery times, resource use, missed events and score discrepancies. Compare with the PRD's under-200 ms goal. Publish only measured capacity.
- [ ] Define the uptime observation window and error budget for the 99.5% goal. Track completed games divided by starts against 80%. The seven-day return and three-session learning goals require a privacy-reviewed longitudinal study or opt-in cohort. Anonymous games alone cannot establish them.
- [ ] If one process is insufficient, test single ownership per session, durable snapshots, failover fencing and broker routing across instances. Reassess a gateway, distributed state or an event bus only when there is a demonstrated need.

**Exit check** — Document tested capacity and enforce an admission limit. Run a rolling-deploy rehearsal, provider outage, process interruption and restore drill. Hold public rollout on inconsistent scores, missing results, unauthorized access or performance outside the agreed capacity.

## Regression fixtures

| Case | Expected evidence |
|---|---|
| Original failure | Hard, 10 rounds, synonyms only, offline. Under the proposed count policy both clients see 20 unique cells, ten real synonym clues and zero placeholders. |
| Miss resets streak | Fake clock, 10 s rounds. Host correct at opening, misses, then correct at opening. Other rounds missed, no Bingo. Points 160 + 0 + 160 = 320. Two correct, best streak one. Guest appears with zero. |
| Half-time and cap | First correct at 5 s earns 135. Sixth consecutive correct at opening earns 200 before any Bingo. |
| Cell reuse | Wrong choice in round 1 is the correct word in round 4. Round 4 accepts it. Review retains both facts without revealing them early. |
| Single award | Two players complete a line in the same round. Earliest qualifying receipt gets +200. Repeat finalization and verify identical totals and one award. |
| Recovery | Reload after the last answer but before completion, then after server restart. The same final ranking and caller-specific history are available. |
| Fault isolation | A Redis write failure preserves a validated bank. A malformed provider response uses offline content. If that fails validation too, the host gets a recoverable lobby. |

## Release and rollback checklist

1. Apply additive Flyway migrations to a restored copy first. Reconcile duplicated or stranded records before adding unique constraints. Verify migration compatibility with the prior release.
2. Deploy the server and matching client together in staging. Version event payloads, drain old games before switching incompatible contracts and keep the previous artifacts available.
3. Start with a capped private cohort. If rounds diverge or results fail to persist, pause new starts, retain diagnostic records and drain or explicitly abort affected sessions. Roll back application versions only against a compatible schema.
4. Verify a new two-person game, a previous result and the database totals after every rollout or rollback. Expand only after the measured gates pass.

**Deferred** — Public scoreboard sharing, confetti, accounts, native clients and speculative infrastructure changes remain outside this recovery effort. Revisit them after players can reliably finish a match and review what they learned.
