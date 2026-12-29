CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- Rooms
CREATE TABLE rooms (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code              CHAR(6) UNIQUE NOT NULL,
    host_player_id    UUID,
    status            VARCHAR(10) NOT NULL DEFAULT 'LOBBY',
    max_players       SMALLINT NOT NULL DEFAULT 30,
    difficulty        VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
    question_count    SMALLINT NOT NULL DEFAULT 20,
    time_per_question SMALLINT NOT NULL DEFAULT 20,
    question_type     VARCHAR(10) NOT NULL DEFAULT 'MIXED',
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at        TIMESTAMPTZ NOT NULL,
    started_at        TIMESTAMPTZ,
    ended_at          TIMESTAMPTZ
);

CREATE INDEX idx_rooms_code ON rooms(code);
CREATE INDEX idx_rooms_status ON rooms(status);

-- Players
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

-- Game Sessions
CREATE TABLE game_sessions (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id       UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
    grid          JSONB NOT NULL,
    questions     JSONB NOT NULL,
    grid_rows     SMALLINT NOT NULL,
    grid_cols     SMALLINT NOT NULL,
    current_round SMALLINT NOT NULL DEFAULT 0,
    started_at    TIMESTAMPTZ,
    ended_at      TIMESTAMPTZ
);

CREATE INDEX idx_sessions_room_id ON game_sessions(room_id);

-- Player Responses (per round)
CREATE TABLE player_responses (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id     UUID NOT NULL REFERENCES game_sessions(id) ON DELETE CASCADE,
    player_id      UUID NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    round_index    SMALLINT NOT NULL,
    selected_word  VARCHAR(50),
    is_correct     BOOLEAN NOT NULL DEFAULT FALSE,
    score_earned   SMALLINT NOT NULL DEFAULT 0,
    streak_at_time SMALLINT NOT NULL DEFAULT 0,
    remaining_sec  SMALLINT,
    answered_at    TIMESTAMPTZ,
    UNIQUE (session_id, player_id, round_index)
);

CREATE INDEX idx_responses_session_player ON player_responses(session_id, player_id);

-- Player Scores (final, per session)
CREATE TABLE player_scores (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id     UUID NOT NULL REFERENCES game_sessions(id) ON DELETE CASCADE,
    player_id      UUID NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    total_score    INT NOT NULL DEFAULT 0,
    correct_count  SMALLINT NOT NULL DEFAULT 0,
    max_streak     SMALLINT NOT NULL DEFAULT 0,
    bingo_achieved BOOLEAN NOT NULL DEFAULT FALSE,
    bingo_bonus    SMALLINT NOT NULL DEFAULT 0,
    rank           SMALLINT,
    UNIQUE (session_id, player_id)
);

CREATE INDEX idx_scores_session ON player_scores(session_id);
