ALTER TABLE players ADD COLUMN last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE INDEX lobby_activity ON players(last_seen_at) WHERE NOT is_kicked;
