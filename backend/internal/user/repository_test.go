package user_test

import (
	"context"
	"errors"
	"log"
	"os"
	"path/filepath"
	"testing"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/testutil"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
	"github.com/jackc/pgx/v5/pgxpool"
)

var testPool *pgxpool.Pool

func TestMain(m *testing.M) {
	ctx := context.Background()

	pool, teardown, err := testutil.StartPostgres(
		ctx,
		filepath.Join("testdata", "seed.sql"),
	)
	if err != nil {
		log.Fatalf("failed to set up test database: %v", err)
	}
	testPool = pool

	code := m.Run()

	teardown()
	os.Exit(code)
}

func TestUserRepository_GetUser_Success(t *testing.T) {
	ctx := t.Context()
	repo := user.NewPostgresUserRepository(testPool)

	got, err := repo.GetUserByUsername(ctx, "Test User")
	if err != nil {
		t.Fatalf("GetUser returned error: %v", err)
	}

	want := user.User{
		UserId:       1,
		UserName:     "Test User",
		PasswordHash: "hashed-password",
		FirstName:    "Test",
		LastName:     "User",
	}

	if got != want {
		t.Errorf("GetUser() = %+v, want %+v", got, want)
	}
}

func TestUserRepository_GetUser_NotFound(t *testing.T) {
	ctx := t.Context()
	repo := user.NewPostgresUserRepository(testPool)

	_, err := repo.GetUserByUsername(ctx, "Nonexistent User")
	if !errors.Is(err, user.ErrUserNotFound) {
		t.Fatalf("Expected ErrUserNotFound, got %v", err)
	}
}

func TestUserRepository_CreateUser_Success(t *testing.T) {
	ctx := t.Context()
	repo := user.NewPostgresUserRepository(testPool)

	created, err := repo.CreateUser(ctx, user.User{
		UserName:     "New User",
		PasswordHash: "new-hash",
		FirstName:    "New",
		LastName:     "User",
	})
	if err != nil {
		t.Fatalf("CreateUser returned error: %v", err)
	}
	if created.UserId == 0 {
		t.Fatal("expected CreateUser to return the generated user id")
	}

	got, err := repo.GetUserByUsername(ctx, "New User")
	if err != nil {
		t.Fatalf("GetUserByUsername returned error: %v", err)
	}

	want := user.User{UserId: created.UserId, UserName: "New User", PasswordHash: "new-hash", FirstName: "New", LastName: "User"}
	if got != want {
		t.Errorf("GetUserByUsername() = %+v, want %+v", got, want)
	}
}

func TestUserRepository_CreateUser_UsernameTaken(t *testing.T) {
	ctx := t.Context()
	repo := user.NewPostgresUserRepository(testPool)

	_, err := repo.CreateUser(ctx, user.User{
		UserName:     "Test User",
		PasswordHash: "another-hash",
		FirstName:    "Test",
		LastName:     "User",
	})
	if !errors.Is(err, user.ErrUsernameTaken) {
		t.Fatalf("Expected ErrUsernameTaken, got %v", err)
	}
}

func createTestUser(t *testing.T, username string) user.User {
	t.Helper()
	created, err := user.NewPostgresUserRepository(testPool).CreateUser(t.Context(), user.User{
		UserName:     username,
		PasswordHash: "old-hash",
		FirstName:    "Old",
		LastName:     "Name",
	})
	if err != nil {
		t.Fatalf("CreateUser returned error: %v", err)
	}
	return created
}

func assertStoredUser(t *testing.T, want user.User) {
	t.Helper()
	got, err := user.NewPostgresUserRepository(testPool).GetUserById(t.Context(), want.UserId)
	if err != nil {
		t.Fatalf("GetUserById returned error: %v", err)
	}
	if got != want {
		t.Errorf("GetUserById() = %+v, want %+v", got, want)
	}
}

func TestUserRepository_UpdateNames(t *testing.T) {
	repo := user.NewPostgresUserRepository(testPool)
	changed, other := createTestUser(t, "Renamed User"), createTestUser(t, "Kept User")

	got, err := repo.UpdateNames(t.Context(), changed.UserId, "New", "Names")
	if err != nil {
		t.Fatalf("UpdateNames returned error: %v", err)
	}

	changed.FirstName, changed.LastName = "New", "Names"
	if got != changed {
		t.Errorf("UpdateNames() = %+v, want %+v", got, changed)
	}
	assertStoredUser(t, changed)
	assertStoredUser(t, other)
}

func TestUserRepository_UpdatePasswordHash(t *testing.T) {
	for _, tc := range []struct {
		name         string
		kept         []byte
		wantSessions string
	}{
		{"keeping a session", []byte("phone"), "other user's, phone"},
		{"keeping no session", nil, "other user's"},
		{"keeping a session that has ended", []byte("ended"), "other user's"},
	} {
		t.Run(tc.name, func(t *testing.T) {
			repo := user.NewPostgresUserRepository(testPool)
			changed, other := createTestUser(t, "Changed "+tc.name), createTestUser(t, "Unchanged "+tc.name)
			createSession(t, changed, "phone")
			createSession(t, changed, "tablet")
			createSession(t, other, "other user's")

			if err := repo.UpdatePasswordHash(t.Context(), changed.UserId, "new-hash", tc.kept); err != nil {
				t.Fatalf("UpdatePasswordHash returned error: %v", err)
			}

			changed.PasswordHash = "new-hash"
			assertStoredUser(t, changed)
			assertStoredUser(t, other)
			var sessions string
			query := `SELECT string_agg(convert_from(session_id_hash, 'UTF8'), ', ' ORDER BY session_id_hash) FROM sessions`
			if err := testPool.QueryRow(t.Context(), query).Scan(&sessions); err != nil {
				t.Fatalf("failed to read sessions: %v", err)
			}
			if sessions != tc.wantSessions {
				t.Errorf("sessions left = %q, want %q", sessions, tc.wantSessions)
			}
		})
	}
}

// createSession stores a session of u for the rest of the test. It's stored as name instead of a hash.
func createSession(t *testing.T, u user.User, name string) {
	t.Helper()
	query := `INSERT INTO sessions (session_id_hash, user_id, expires_at) VALUES ($1, $2, CURRENT_TIMESTAMP + INTERVAL '1 hour')`
	if _, err := testPool.Exec(t.Context(), query, []byte(name), u.UserId); err != nil {
		t.Fatalf("failed to create session: %v", err)
	}
	t.Cleanup(func() {
		if _, err := testPool.Exec(context.Background(), `DELETE FROM sessions WHERE session_id_hash = $1`, []byte(name)); err != nil {
			t.Errorf("failed to delete session: %v", err)
		}
	})
}

func TestUserRepository_UnknownUserId(t *testing.T) {
	ctx := t.Context()
	repo := user.NewPostgresUserRepository(testPool)

	if _, err := repo.GetUserById(ctx, 999); !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("GetUserById: expected ErrUserNotFound, got %v", err)
	}
	if _, err := repo.UpdateNames(ctx, 999, "New", "Names"); !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("UpdateNames: expected ErrUserNotFound, got %v", err)
	}
	if err := repo.UpdatePasswordHash(ctx, 999, "new-hash", nil); !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("UpdatePasswordHash: expected ErrUserNotFound, got %v", err)
	}
}
