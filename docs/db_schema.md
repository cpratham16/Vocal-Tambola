# WordBingo — Database Schema

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.

> **Database:** PostgreSQL 15 | **Last Updated:** 2026-03-18

---

## Entity Relationship Overview

```
Room ──────< Player (many players per room)
Room ──────< GameSession (one active session per room)
GameSession ──< PlayerResponse (one per player per round)
GameSession ──< PlayerScore   (one per player per session)
Player ─────< PlayerResponse
Player ─────< PlayerScore
```

---

## Tables

### `rooms`

Stores room configuration and lifecycle state.

```sql
CREATE TABLE rooms (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code            CHAR(6) UNIQUE NOT NULL,          -- e.g. "AX7K2P"
    host_player_id  UUID,                             -- FK to players (set after host created)
    status          VARCHAR(10) NOT NULL DEFAULT 'LOBBY',
                    -- LOBBY | ACTIVE | FINISHED | EXPIRED
    max_players     SMALLINT NOT NULL DEFAULT 30,     -- 20 | 30 | 40
    difficulty      VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
                    -- EASY | MEDIUM | HARD
    question_count  SMALLINT NOT NULL DEFAULT 20,     -- 10|15|20|25|30
    time_per_question SMALLINT NOT NULL DEFAULT 20,   -- seconds: 10|15|20|25
    question_type   VARCHAR(10) NOT NULL DEFAULT 'MIXED',
                    -- SYNONYM | ANTONYM | MIXED
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ NOT NULL,             -- created_at + 2 hours
    started_at      TIMESTAMPTZ,
    ended_at        TIMESTAMPTZ
);

CREATE INDEX idx_rooms_code ON rooms(code);
CREATE INDEX idx_rooms_status ON rooms(status);
```

---

### `players`

One row per player per room session. No persistent accounts.

```sql
CREATE TABLE players (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id         UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    display_name    VARCHAR(30) NOT NULL,
    is_host         BOOLEAN NOT NULL DEFAULT FALSE,
    connected_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    disconnected_at TIMESTAMPTZ,
    is_kicked       BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX idx_players_room_id ON players(room_id);
```

---

### `game_sessions`

One per room per game. Stores the immutable grid and question list.

```sql
CREATE TABLE game_sessions (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id         UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    grid            JSONB NOT NULL,
    -- [["Jovial","Sullen",...], ["Morose",...], ...]  -- N×M array
    questions       JSONB NOT NULL,
    -- [{ round, clue_type, clue_word, answer, definition, example }, ...]
    grid_rows       SMALLINT NOT NULL,
    grid_cols       SMALLINT NOT NULL,
    current_round   SMALLINT NOT NULL DEFAULT 0,
    started_at      TIMESTAMPTZ,
    ended_at        TIMESTAMPTZ
);

CREATE INDEX idx_sessions_room_id ON game_sessions(room_id);
```

---

### `player_responses`

One row per player per round. Inserted at the end of each round.

```sql
CREATE TABLE player_responses (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id      UUID NOT NULL REFERENCES game_sessions(id) ON DELETE CASCADE,
    player_id       UUID NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    round_index     SMALLINT NOT NULL,
    selected_word   VARCHAR(50),          -- NULL if no answer submitted
    is_correct      BOOLEAN NOT NULL DEFAULT FALSE,
    score_earned    SMALLINT NOT NULL DEFAULT 0,
    streak_at_time  SMALLINT NOT NULL DEFAULT 0,
    remaining_sec   SMALLINT,             -- seconds remaining when answered
    answered_at     TIMESTAMPTZ,

    UNIQUE (session_id, player_id, round_index)
);

CREATE INDEX idx_responses_session_player ON player_responses(session_id, player_id);
```

---

### `player_scores`

Final aggregated score per player per session. Written at game end.

```sql
CREATE TABLE player_scores (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id      UUID NOT NULL REFERENCES game_sessions(id) ON DELETE CASCADE,
    player_id       UUID NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    total_score     INT NOT NULL DEFAULT 0,
    correct_count   SMALLINT NOT NULL DEFAULT 0,
    max_streak      SMALLINT NOT NULL DEFAULT 0,
    bingo_achieved  BOOLEAN NOT NULL DEFAULT FALSE,
    bingo_bonus     SMALLINT NOT NULL DEFAULT 0,   -- 200 if bingo, else 0
    rank            SMALLINT,                       -- computed and stored at game end

    UNIQUE (session_id, player_id)
);

CREATE INDEX idx_scores_session ON player_scores(session_id);
CREATE INDEX idx_scores_total ON player_scores(session_id, total_score DESC);
```

---

## Redis Key Schema

| Key Pattern | Type | Value | TTL |
|---|---|---|---|
| `room:{code}` | Hash | `{ status, hostId, maxPlayers, ... }` | 2 hours |
| `room:{code}:players` | Set | `{ playerId, ... }` | 2 hours |
| `game:{code}:state` | Hash | `{ phase, currentRound, gridJson, questionsJson }` | Until game ends |
| `game:{code}:timer` | String | `expiry_epoch_ms` | = question timer |
| `game:{code}:responses` | Hash | `{ playerId → selectedWord }` | Per round (reset) |
| `game:{code}:scores` | Sorted Set | `playerId → totalScore` | Until game ends |
| `game:{code}:marks:{playerId}` | Set | `{ gridIndex, ... }` (correct marks) | Until game ends |
| `game:{code}:streak:{playerId}` | String | streak count | Until game ends |
| `wbank:{difficulty}:{count}:{typeHash}` | String | Serialized word bank JSON | 1 hour |

---

## Migration Files

All migrations use **Flyway** under `server/src/main/resources/db/migration/`.

| File | Contents |
|---|---|
| `V1__init_schema.sql` | Create all 5 tables above |
| `V2__seed_word_banks.sql` | Insert fallback word bank metadata (optional) |

---

*End of DB Schema Document*
