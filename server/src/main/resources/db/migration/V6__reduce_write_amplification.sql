-- A lobby pulse changes only last_seen_at. Keep room for same-page updates
-- and find stale players through open rooms and idx_players_room_id instead.
ALTER TABLE players SET (fillfactor = 75);
DROP INDEX lobby_activity;

-- Existing unique constraints already index rooms(code) and the leading
-- (session_id, player_id) columns of each per-round response. Keep all constraints.
DROP INDEX idx_rooms_code;
DROP INDEX idx_responses_session_player;
