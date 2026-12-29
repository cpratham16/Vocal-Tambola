-- Refuse ambiguous legacy records instead of arbitrarily deleting a session.
ALTER TABLE players ADD CONSTRAINT player_room_identity UNIQUE (id, room_id);
ALTER TABLE rooms ADD CONSTRAINT host_in_room FOREIGN KEY (host_player_id,id)
    REFERENCES players(id,room_id) DEFERRABLE INITIALLY DEFERRED;
CREATE UNIQUE INDEX single_open_game ON game_sessions(room_id) WHERE ended_at IS NULL;
ALTER TABLE rooms ADD CONSTRAINT room_choices CHECK (
    max_players IN (20,30,40) AND question_count IN (10,15,20,25,30)
    AND time_per_question IN (10,15,20,25) AND difficulty IN ('EASY','MEDIUM','HARD')
    AND question_type IN ('SYNONYM','ANTONYM','MIXED')
) NOT VALID;
