package user_test

import (
	"context"
	"errors"
	"log"
	"maps"
	"os"
	"path/filepath"
	"testing"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/testutil"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
	"github.com/jackc/pgx/v5"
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
	if err := repo.DeleteUser(ctx, 999); !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("DeleteUser: expected ErrUserNotFound, got %v", err)
	}
}

func exec(t *testing.T, query string, args ...any) {
	t.Helper()
	if _, err := testPool.Exec(t.Context(), query, args...); err != nil {
		t.Fatalf("failed to run %q: %v", query, err)
	}
}

// logSomething gives u a template with a workout and a set, an exercise of their own and a measurement.
func logSomething(t *testing.T, u user.User) {
	t.Helper()
	exec(t, `
		WITH t AS (INSERT INTO templates (user_id, template_name) VALUES ($1, 'Push Day') RETURNING template_id),
			w AS (INSERT INTO workouts (template_id, started_at, completed_at) SELECT template_id, now(), now() FROM t RETURNING workout_id),
			e AS (INSERT INTO exercises (user_id, exercise_name) VALUES ($1, 'Own Exercise') RETURNING exercise_id)
		INSERT INTO sets (workout_id, exercise_id, reps, weight_grams) SELECT workout_id, exercise_id, 5, 60000 FROM w, e
	`, u.UserId)
	exec(t, `INSERT INTO measurements (user_id, measured_at, weight_grams) VALUES ($1, now(), 82500)`, u.UserId)
}

// rowsOf counts the rows that belong to u: those in each column that refers to users, and their workouts and sets.
func rowsOf(t *testing.T, u user.User) map[string]int {
	t.Helper()
	queries := map[string]string{
		"workouts": `SELECT COUNT(*) FROM workouts JOIN templates USING (template_id) WHERE user_id = $1`,
		"sets":     `SELECT COUNT(*) FROM sets JOIN workouts USING (workout_id) JOIN templates USING (template_id) WHERE user_id = $1`,
	}
	references, err := testPool.Query(t.Context(), `
		SELECT conrelid::regclass::text, attname
		FROM pg_constraint
		JOIN pg_attribute ON attrelid = conrelid AND attnum = ANY(conkey)
		WHERE contype = 'f' AND confrelid = 'users'::regclass
	`)
	if err != nil {
		t.Fatalf("failed to find what refers to users: %v", err)
	}
	var table, column string
	if _, err := pgx.ForEachRow(references, []any{&table, &column}, func() error {
		queries[table+"."+column] = "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = $1"
		return nil
	}); err != nil {
		t.Fatalf("failed to read what refers to users: %v", err)
	}

	counts := map[string]int{}
	for name, query := range queries {
		var count int
		if err := testPool.QueryRow(t.Context(), query, u.UserId).Scan(&count); err != nil {
			t.Fatalf("failed to count %s: %v", name, err)
		}
		counts[name] = count
	}
	return counts
}

func TestUserRepository_DeleteUser(t *testing.T) {
	repo := user.NewPostgresUserRepository(testPool)
	deleted, friend, third := createTestUser(t, "Deleted User"), createTestUser(t, "Friend"), createTestUser(t, "Third User")
	befriend := `INSERT INTO friendships (requester_id, addressee_id) VALUES ($1, $2)`
	exec(t, befriend, deleted.UserId, friend.UserId)
	exec(t, befriend, third.UserId, deleted.UserId)
	exec(t, befriend, friend.UserId, third.UserId)
	for _, u := range []user.User{deleted, friend} {
		logSomething(t, u)
		createSession(t, u, u.UserName)
	}
	wantFriend := rowsOf(t, friend)
	wantFriend["friendships.addressee_id"] = 0
	for name, count := range rowsOf(t, deleted) {
		if count == 0 {
			t.Errorf("the test should add to %s, to see that it's deleted", name)
		}
	}

	if err := repo.DeleteUser(t.Context(), deleted.UserId); err != nil {
		t.Fatalf("DeleteUser returned error: %v", err)
	}

	if _, err := repo.GetUserById(t.Context(), deleted.UserId); !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("expected the user to be gone, got %v", err)
	}
	for name, count := range rowsOf(t, deleted) {
		if count != 0 {
			t.Errorf("expected nothing to be left in %s, got %d", name, count)
		}
	}
	assertStoredUser(t, friend)
	if got := rowsOf(t, friend); !maps.Equal(got, wantFriend) {
		t.Errorf("rows of another user = %v, want %v", got, wantFriend)
	}
}

func TestUserRepository_CountLogged(t *testing.T) {
	repo := user.NewPostgresUserRepository(testPool)
	active, idle := createTestUser(t, "Active User"), createTestUser(t, "Idle User")
	logSomething(t, active)
	exec(t, `INSERT INTO measurements (user_id, measured_at, weight_grams) VALUES ($1, now(), 82000)`, active.UserId)

	for _, tc := range []struct {
		u                          user.User
		wantWorkouts, wantMeasured int
	}{{active, 1, 2}, {idle, 0, 0}} {
		workouts, measurements, err := repo.CountLogged(t.Context(), tc.u.UserId)
		if err != nil {
			t.Fatalf("CountLogged returned error: %v", err)
		}
		if workouts != tc.wantWorkouts || measurements != tc.wantMeasured {
			t.Errorf("CountLogged(%s) = %d, %d, want %d, %d", tc.u.UserName, workouts, measurements, tc.wantWorkouts, tc.wantMeasured)
		}
	}
}
