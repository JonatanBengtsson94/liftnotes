-- Something private is only shown to the user who logged it, not to their friends.
ALTER TABLE workouts ADD COLUMN is_private BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE measurements ADD COLUMN is_private BOOLEAN NOT NULL DEFAULT FALSE;
