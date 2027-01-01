package auth_test

import (
	"context"
	"errors"
	"log"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"
	"uuid"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/auth"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/testutil"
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

// fakeClock is a time that only moves when a test advances it.
type fakeClock struct{ now time.Time }

func (c *fakeClock) Now() time.Time { return c.now }

func (c *fakeClock) Advance(d time.Duration) { c.now = c.now.Add(d) }

// newRepo returns a repository without sessions, whose sessions last an hour.
func newRepo(t *testing.T) (*auth.PostgresSessionRepository, *fakeClock) {
	t.Helper()
	if _, err := testPool.Exec(t.Context(), "DELETE FROM sessions"); err != nil {
		t.Fatalf("failed to delete sessions: %v", err)
	}
	repo := auth.NewPostgresSessionRepository(testPool, time.Hour)
	clock := &fakeClock{now: time.Date(2026, 12, 21, 12, 0, 0, 0, time.UTC)}
	auth.SetClock(repo, clock.Now)
	return repo, clock
}

func mustCreateSession(t *testing.T, repo *auth.PostgresSessionRepository, userId uint32) auth.Session {
	t.Helper()
	session, err := repo.CreateSession(t.Context(), userId)
	if err != nil {
		t.Fatalf("CreateSession returned error: %v", err)
	}
	return session
}

func TestSessionRepository_CreateAndRenewSession(t *testing.T) {
	repo, _ := newRepo(t)
	mustCreateSession(t, repo, 2)

	created := mustCreateSession(t, repo, 1)

	got, err := repo.RenewSession(t.Context(), created.SessionId)
	if err != nil {
		t.Fatalf("RenewSession returned error: %v", err)
	}
	if got != created {
		t.Errorf("RenewSession() = %+v, want %+v", got, created)
	}
}

func TestSessionRepository_RenewSession_MovesExpiryAhead(t *testing.T) {
	repo, clock := newRepo(t)
	created := mustCreateSession(t, repo, 1)

	clock.Advance(45 * time.Minute)
	if _, err := repo.RenewSession(t.Context(), created.SessionId); err != nil {
		t.Fatalf("RenewSession returned error: %v", err)
	}
	clock.Advance(45 * time.Minute)

	got, err := repo.RenewSession(t.Context(), created.SessionId)
	if err != nil {
		t.Fatalf("Expected a session used within the session duration to be kept, got %v", err)
	}
	if want := clock.Now().Add(time.Hour); !got.ExpiresAt.Equal(want) {
		t.Errorf("ExpiresAt = %v, want %v", got.ExpiresAt, want)
	}
}

func TestSessionRepository_RenewSession_ExpiredAfterGoingUnused(t *testing.T) {
	repo, clock := newRepo(t)
	created := mustCreateSession(t, repo, 1)

	clock.Advance(time.Hour + time.Second)

	_, err := repo.RenewSession(t.Context(), created.SessionId)
	if !errors.Is(err, auth.ErrSessionNotFound) {
		t.Fatalf("Expected ErrSessionNotFound for a session unused for longer than the session duration, got %v", err)
	}
}

func TestSessionRepository_RenewSession_NotFound(t *testing.T) {
	repo, _ := newRepo(t)
	mustCreateSession(t, repo, 1)

	_, err := repo.RenewSession(t.Context(), uuid.New())
	if !errors.Is(err, auth.ErrSessionNotFound) {
		t.Fatalf("Expected ErrSessionNotFound, got %v", err)
	}
}

func TestSessionRepository_DatabaseErrorIsNotSessionNotFound(t *testing.T) {
	repo, _ := newRepo(t)
	created := mustCreateSession(t, repo, 1)
	ctx, cancel := context.WithCancel(t.Context())
	cancel()

	if _, err := repo.RenewSession(ctx, created.SessionId); err == nil || errors.Is(err, auth.ErrSessionNotFound) {
		t.Errorf("RenewSession: expected an error other than ErrSessionNotFound, got %v", err)
	}
	if _, err := repo.CreateSession(ctx, 1); err == nil {
		t.Error("CreateSession: expected an error")
	}
}

func TestSessionRepository_CreateSession_RemovesExpiredSessions(t *testing.T) {
	repo, clock := newRepo(t)
	mustCreateSession(t, repo, 1)
	clock.Advance(30 * time.Minute)
	kept := mustCreateSession(t, repo, 2)
	clock.Advance(45 * time.Minute)

	mustCreateSession(t, repo, 3)

	var count int
	if err := testPool.QueryRow(t.Context(), "SELECT COUNT(*) FROM sessions").Scan(&count); err != nil {
		t.Fatalf("failed to count sessions: %v", err)
	}
	if count != 2 {
		t.Errorf("expected 2 sessions to be stored, got %d", count)
	}
	if _, err := repo.RenewSession(t.Context(), kept.SessionId); err != nil {
		t.Errorf("Expected the unexpired session to be kept, got %v", err)
	}
}

func TestSessionRepository_StoresOnlyHashOfSessionId(t *testing.T) {
	repo, _ := newRepo(t)
	created := mustCreateSession(t, repo, 1)

	var hash []byte
	var row string
	if err := testPool.QueryRow(t.Context(), "SELECT session_id_hash, sessions::text FROM sessions").Scan(&hash, &row); err != nil {
		t.Fatalf("failed to read stored session: %v", err)
	}
	if string(hash) != string(auth.HashSessionId(created.SessionId)) {
		t.Errorf("expected the hash of the session id to be stored, got %x", hash)
	}
	if id := created.SessionId.String(); strings.Contains(row, id) || strings.Contains(row, strings.ReplaceAll(id, "-", "")) {
		t.Errorf("expected the session id not to be stored, got %s", row)
	}
}

func TestSessionRepository_ConcurrentAccess(t *testing.T) {
	repo, _ := newRepo(t)

	var wg sync.WaitGroup
	for i := range 20 {
		wg.Go(func() {
			session, err := repo.CreateSession(t.Context(), uint32(i%3+1))
			if err != nil {
				t.Errorf("CreateSession returned error: %v", err)
				return
			}
			if _, err := repo.RenewSession(t.Context(), session.SessionId); err != nil {
				t.Errorf("RenewSession returned error: %v", err)
			}
		})
	}
	wg.Wait()
}
