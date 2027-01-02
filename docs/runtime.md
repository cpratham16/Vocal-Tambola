# WordBingo runtime contract

This document describes the recovery implementation. The March PRD and draft implementation plan remain historical references.

## Identity

Create and join return a bearer token, roomCode, playerId and isHost. A token identifies a player by subject in one room. Use it in the Authorization header on protected HTTP requests and the STOMP CONNECT frame. Do not put credentials in URLs. Server membership overrides cached flags. Tokens live for two hours by default. A presence request near expiry can return a replacement token.

With one application owner, active presence reads may use a committed set of player IDs and a shared snapshot of the status, session ID, revision and player count. The filter still verifies the token on each call. The service publishes only after commit, evicts the entire room under the lock on removal, and clears it at game end. Missing entries and token renewal go to PostgreSQL. Private answers and review permissions are checked in the database. Any future out-of-process moderation or second owner must invalidate these entries or disable this optimization.

## Room operations

| Request | Result |
|---|---|
| POST /api/rooms | 201. Send hostDisplayName, difficulty, maxPlayers, questionCount, timePerQuestion and questionType. Optional vocabulary is a [lesson](classroom.md) of up to 24,000 characters. Invalid content returns 400. |
| POST /api/rooms/{code}/join | 200. Send displayName. Names have 2–20 trimmed characters. |
| GET /api/rooms/{code} | Settings, customVocabulary flag, LOBBY/PREPARING/ACTIVE/FINISHED status, members with isHost, sessionId and optional failure. |
| POST /api/rooms/{code}/start | Host only, minimum two members. 202 with attemptId. Preparation failure returns the room to the lobby. |
| POST /api/rooms/{code}/presence | Check membership and update last seen in the lobby. Returns status, sessionId, revision, playerCount and an optional replacement token. In an active match the client compares these values with its local state before requesting a full snapshot. |
| POST /api/rooms/{code}/leave | Leave the lobby. Transfer the host role to the oldest present member. |
| DELETE /api/rooms/{code}/players/{id} | Host removes another member from this lobby or match. |
| GET /api/game/{code}/state | Session, phase, revision, serverTime and deadline in epoch ms, currentRound, totalRounds, totalSec, grid, currentQuestion and optional private myCell. |
| GET /api/game/{code}/results | After completion only. Returns scores, grid, questions with definitions and examples, and the caller's attempts. |
| GET /api/game/{code}/insights | Current host, finished games only. Returns sessionId and suppressed. With at least three ranked non-host learners, includes learners and rounds containing round, correct and skipped. Wrong picks equal learners minus correct minus skipped. |
| GET /health | Database and ownership readiness. Returns ready or draining, or an error when unavailable. |
| GET /live | Process liveness independent of database and ownership. |

The public invite route `/?join=CODE` pre-fills a name-free join form. Normal join limits, authorization and room expiry still apply. The validated custom bank is internal to the room. Only a boolean flag is included in the lobby DTO. The host report checks current ownership in PostgreSQL. Guests receive 403 and the host receives 409 before completion. Practice, level suggestions and speech operate on the device.

## Messaging

Connect through SockJS at `/ws`. Subscribe to `/topic/room/{code}` and `/topic/game/{code}`. Membership changes and reconnection trigger authenticated reads. GAME_STARTING carries sessionId, revision 1, the shared grid, countdown deadline, serverTime, totalSec, totalRounds and currentRound 0. An online member can use this directly after validating its shape. GAME_END triggers a private review read if the last revision matches. Any gap falls back to authenticated reads. ROUND_ACTIVE and ROUND_END carry the current clue, currentRound, deadline, serverTime, revision and sessionId. The client applies only consecutive revisions for its session, ignores older ones and fetches a snapshot on missing or malformed updates. Only a matching private receipt can confirm a pending selection. A late snapshot cannot erase an acknowledged selection. The browser serializes reads and checks healthy games at staggered 12–20 second intervals. It checks more often during a connection problem, a missed deadline or a pending answer. Subscribe to `/user/queue/receipts` for command outcomes.

Send `{sessionId,round,cellIndex,commandId}` to `/app/game/{code}/answer`. The index is zero-based in row-major order. Rounds start at one. Both IDs are UUIDs. Retry an unconfirmed selection with its original commandId while the same round remains open. A private receipt contains commandId, accepted and reason. No correct answers or rankings appear in public progress events.

## Rules

Use EASY, MEDIUM or HARD vocabulary with SYNONYM, ANTONYM or MIXED clues. Choose 20, 30 or 40 seats, and 10, 15, 20 or 25 seconds. Ten or fifteen rounds use 4×5 cells, twenty use 5×6 and twenty-five or thirty use 6×6. Every board has a possible full line.

After five seconds of COUNTDOWN, each ROUND_ACTIVE accepts the first valid selection before its deadline. A ROUND_END gap lasts two seconds. A miss or wrong pick resets the streak. Correct answers earn 100, up to 50 for speed and 10 per consecutive correct answer up to 50. The earliest accepted completion of a row, column or full square diagonal earns 200 once. Equal totals share competition rank. GAME_END follows the transaction saving the last round.

## Operational assumptions

Run one Spring instance. PostgreSQL is authoritative for room, session, command, response and score state. The server aborts interrupted active games on restart and reopens their rooms. A browser refresh can resume an active session. Finished games are retrievable until room expiry. Expiry blocks access. In production an hourly retention setting of 24 enables deletion of expired rooms and related history. A task runs every minute and purges up to 100 rooms per pass. Outside production, `app.retention-hours` defaults to zero and disables deletion. See the [production runbook](production.md) for limits, startup ownership, backup handling and restart behavior.
