ALTER TABLE rooms ADD COLUMN attempt_id UUID, ADD COLUMN failure VARCHAR(40);
ALTER TABLE game_sessions ADD COLUMN phase VARCHAR(20) NOT NULL DEFAULT 'ABORTED',
    ADD COLUMN deadline_ms BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN revision BIGINT NOT NULL DEFAULT 1;
CREATE INDEX game_deadlines ON game_sessions(deadline_ms) WHERE ended_at IS NULL;
ALTER TABLE player_responses ADD COLUMN command_id UUID,
    ADD COLUMN cell_index SMALLINT,
    ADD COLUMN received_ms BIGINT,
    ADD COLUMN receipt_order BIGSERIAL;
CREATE UNIQUE INDEX unique_command ON player_responses(session_id,player_id,command_id);
ALTER TABLE player_scores ADD COLUMN current_streak SMALLINT NOT NULL DEFAULT 0;
CREATE UNIQUE INDEX one_bingo ON player_scores(session_id) WHERE bingo_achieved;
