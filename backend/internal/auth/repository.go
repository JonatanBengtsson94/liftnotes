package auth

import (
	"context"
	"crypto/sha256"
	"errors"
	"fmt"
	"time"
	"uuid"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

// PostgresSessionRepository keeps the sessions in the database. A session
// expires once it has gone unused for the session duration.
type PostgresSessionRepository struct {
	db              *pgxpool.Pool
	sessionDuration time.Duration
	now             func() time.Time
}

func NewPostgresSessionRepository(db *pgxpool.Pool, sessionDuration time.Duration) *PostgresSessionRepository {
	return &PostgresSessionRepository{
		db:              db,
		sessionDuration: sessionDuration,
		now:             time.Now,
	}
}

// RenewSession returns the session and moves its expiry a full session
// duration ahead. If it has expired, or there is none, it is
// ErrSessionNotFound.
func (r *PostgresSessionRepository) RenewSession(ctx context.Context, sessionId uuid.UUID) (Session, error) {
	now := r.now()
	session := Session{SessionId: sessionId, ExpiresAt: now.Add(r.sessionDuration)}

	query := `
		UPDATE sessions
		SET expires_at = $2
		WHERE session_id_hash = $1 AND expires_at >= $3
		RETURNING user_id
	`
	err := r.db.QueryRow(ctx, query, hashSessionId(sessionId), session.ExpiresAt, now).Scan(&session.UserId)
	if errors.Is(err, pgx.ErrNoRows) {
		return Session{}, ErrSessionNotFound
	}
	if err != nil {
		return Session{}, fmt.Errorf("Renew session failed: %w", err)
	}

	return session, nil
}

// CreateSession starts a session for the user and removes the expired ones.
func (r *PostgresSessionRepository) CreateSession(ctx context.Context, userId uint32) (Session, error) {
	now := r.now()
	if _, err := r.db.Exec(ctx, `DELETE FROM sessions WHERE expires_at < $1`, now); err != nil {
		return Session{}, fmt.Errorf("Delete expired sessions failed: %w", err)
	}

	session := Session{
		UserId:    userId,
		SessionId: uuid.New(),
		ExpiresAt: now.Add(r.sessionDuration),
	}
	query := `INSERT INTO sessions (session_id_hash, user_id, expires_at) VALUES ($1, $2, $3)`
	if _, err := r.db.Exec(ctx, query, hashSessionId(session.SessionId), session.UserId, session.ExpiresAt); err != nil {
		return Session{}, fmt.Errorf("Create session failed: %w", err)
	}

	return session, nil
}

// hashSessionId returns what a session id is stored as. Session ids are
// random, so unlike passwords they don't need a slow hash.
func hashSessionId(sessionId uuid.UUID) []byte {
	hash := sha256.Sum256(sessionId[:])
	return hash[:]
}
