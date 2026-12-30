CREATE INDEX rooms_pending_expiry ON rooms(expires_at) WHERE status IN ('LOBBY','FINISHED');
CREATE INDEX rooms_purge ON rooms(expires_at) WHERE status='EXPIRED';
CREATE UNIQUE INDEX rooms_attempt ON rooms(attempt_id) WHERE attempt_id IS NOT NULL;
