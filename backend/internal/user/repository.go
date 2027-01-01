package user

import (
	"context"
	"errors"
	"fmt"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/database"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

type PostgresUserRepository struct {
	db *pgxpool.Pool
}

func NewPostgresUserRepository(db *pgxpool.Pool) *PostgresUserRepository {
	return &PostgresUserRepository{db: db}
}

func (r *PostgresUserRepository) GetUserByUsername(ctx context.Context, username string) (User, error) {
	query := `
		SELECT user_id, username, password_hash, first_name, last_name
		FROM users
		WHERE username = $1
	`
	return scanUser(r.db.QueryRow(ctx, query, username))
}

func (r *PostgresUserRepository) GetUserById(ctx context.Context, userId uint32) (User, error) {
	query := `
		SELECT user_id, username, password_hash, first_name, last_name
		FROM users
		WHERE user_id = $1
	`
	return scanUser(r.db.QueryRow(ctx, query, userId))
}

// UpdateNames changes the user's first and last name, and returns the user.
func (r *PostgresUserRepository) UpdateNames(ctx context.Context, userId uint32, firstName string, lastName string) (User, error) {
	query := `
		UPDATE users
		SET first_name = $2, last_name = $3, updated_at = CURRENT_TIMESTAMP
		WHERE user_id = $1
		RETURNING user_id, username, password_hash, first_name, last_name
	`
	return scanUser(r.db.QueryRow(ctx, query, userId, firstName, lastName))
}

// scanUser returns the user in row, or ErrUserNotFound if there is none.
func scanUser(row pgx.Row) (User, error) {
	var user User
	err := row.Scan(&user.UserId, &user.UserName, &user.PasswordHash, &user.FirstName, &user.LastName)
	if errors.Is(err, pgx.ErrNoRows) {
		return User{}, ErrUserNotFound
	}
	if err != nil {
		return User{}, fmt.Errorf("Scan user failed: %w", err)
	}
	return user, nil
}

// UpdatePasswordHash replaces the user's password and ends their sessions,
// except the one whose id has the hash keptSessionIdHash. All of them end if
// it's nil.
func (r *PostgresUserRepository) UpdatePasswordHash(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error {
	query := `
		WITH ended_sessions AS (
			DELETE FROM sessions
			WHERE user_id = $1 AND session_id_hash IS DISTINCT FROM $3
		)
		UPDATE users
		SET password_hash = $2, updated_at = CURRENT_TIMESTAMP
		WHERE user_id = $1
	`
	tag, err := r.db.Exec(ctx, query, userId, passwordHash, keptSessionIdHash)
	if err != nil {
		return fmt.Errorf("Update password failed: %w", err)
	}
	if tag.RowsAffected() == 0 {
		return ErrUserNotFound
	}
	return nil
}

func (r *PostgresUserRepository) CreateUser(ctx context.Context, user User) (User, error) {
	query := `
		INSERT INTO users (username, password_hash, first_name, last_name)
		VALUES ($1, $2, $3, $4)
		RETURNING user_id
	`
	err := r.db.QueryRow(ctx, query, user.UserName, user.PasswordHash, user.FirstName, user.LastName).Scan(&user.UserId)
	if err != nil {
		if database.IsUniqueViolation(err) {
			return User{}, ErrUsernameTaken
		}
		return User{}, fmt.Errorf("Create user failed: %w", err)
	}

	return user, nil
}

// CountLogged returns how many workouts and measurements the user has logged.
func (r *PostgresUserRepository) CountLogged(ctx context.Context, userId uint32) (workouts int, measurements int, err error) {
	query := `
		SELECT
			(SELECT COUNT(*) FROM workouts JOIN templates USING (template_id) WHERE user_id = $1),
			(SELECT COUNT(*) FROM measurements WHERE user_id = $1)
	`
	if err := r.db.QueryRow(ctx, query, userId).Scan(&workouts, &measurements); err != nil {
		return 0, 0, fmt.Errorf("Count workouts and measurements failed: %w", err)
	}
	return workouts, measurements, nil
}

// DeleteUser deletes the user with their sessions, friendships and everything
// they've logged, in one transaction.
func (r *PostgresUserRepository) DeleteUser(ctx context.Context, userId uint32) error {
	tx, err := r.db.Begin(ctx)
	if err != nil {
		return fmt.Errorf("Begin transaction failed: %w", err)
	}
	defer tx.Rollback(ctx)

	// Locking the user keeps concurrent requests from adding something that refers to them.
	query := `SELECT user_id FROM users WHERE user_id = $1 FOR UPDATE`
	err = tx.QueryRow(ctx, query, userId).Scan(&userId)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrUserNotFound
	}
	if err != nil {
		return fmt.Errorf("Lock user failed: %w", err)
	}

	// What refers to something goes before it. The sessions go with the user.
	for _, query := range []string{
		`DELETE FROM sets USING workouts, templates
			WHERE sets.workout_id = workouts.workout_id AND workouts.template_id = templates.template_id AND templates.user_id = $1`,
		`DELETE FROM workouts USING templates WHERE workouts.template_id = templates.template_id AND templates.user_id = $1`,
		`DELETE FROM templates WHERE user_id = $1`,
		`DELETE FROM exercises WHERE user_id = $1`,
		`DELETE FROM measurements WHERE user_id = $1`,
		`DELETE FROM friendships WHERE requester_id = $1 OR addressee_id = $1`,
		`DELETE FROM users WHERE user_id = $1`,
	} {
		if _, err := tx.Exec(ctx, query, userId); err != nil {
			return fmt.Errorf("Delete user failed: %w", err)
		}
	}

	if err := tx.Commit(ctx); err != nil {
		return fmt.Errorf("Commit transaction failed: %w", err)
	}
	return nil
}
