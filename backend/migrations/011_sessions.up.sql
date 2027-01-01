-- SESSIONS

-- Where a user is logged in. The session id works as a password, so only its SHA-256 hash is stored.
CREATE TABLE sessions (
  session_id_hash BYTEA PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
  expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_sessions_user_id
  ON sessions(user_id);
