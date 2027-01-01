package auth_test

import (
	"bytes"
	"context"
	"errors"
	"strings"
	"testing"
	"uuid"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/auth"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
)

func mustHash(t *testing.T, plain string) string {
	t.Helper()
	hash, err := password.Hash(plain)
	if err != nil {
		t.Fatalf("failed to hash password: %v", err)
	}
	return hash
}

type mockUserRepository struct {
	getUserFunc            func(ctx context.Context, username string) (user.User, error)
	getUserByIdFunc        func(ctx context.Context, userId uint32) (user.User, error)
	updatePasswordHashFunc func(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error
}

func (m *mockUserRepository) GetUserById(ctx context.Context, userId uint32) (user.User, error) {
	return m.getUserByIdFunc(ctx, userId)
}

func (m *mockUserRepository) UpdatePasswordHash(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error {
	return m.updatePasswordHashFunc(ctx, userId, passwordHash, keptSessionIdHash)
}

func (m *mockUserRepository) GetUserByUsername(ctx context.Context, username string) (user.User, error) {
	return m.getUserFunc(ctx, username)
}

type mockSessionRepository struct {
	renewSessionFunc  func(sessionId uuid.UUID) (auth.Session, error)
	createSessionFunc func(userId uint32) (auth.Session, error)
}

func (m *mockSessionRepository) RenewSession(ctx context.Context, sessionId uuid.UUID) (auth.Session, error) {
	return m.renewSessionFunc(sessionId)
}

func (m *mockSessionRepository) CreateSession(ctx context.Context, userId uint32) (auth.Session, error) {
	return m.createSessionFunc(userId)
}

func TestAuthService_Login_Success(t *testing.T) {
	wantUser := user.User{UserId: 1, UserName: "alice", PasswordHash: mustHash(t, "secret")}
	wantSession := auth.Session{UserId: 1, SessionId: uuid.New()}

	var gotUserId uint32
	userRepo := &mockUserRepository{
		getUserFunc: func(ctx context.Context, username string) (user.User, error) {
			if username != "alice" {
				t.Errorf("expected username %q, got %q", "alice", username)
			}
			return wantUser, nil
		},
	}
	sessionRepo := &mockSessionRepository{
		createSessionFunc: func(userId uint32) (auth.Session, error) {
			gotUserId = userId
			return wantSession, nil
		},
	}

	service := auth.NewAuthService(userRepo, sessionRepo)

	got, err := service.Login(context.Background(), "alice", "secret")
	if err != nil {
		t.Fatalf("Login returned error: %v", err)
	}
	if gotUserId != wantUser.UserId {
		t.Errorf("expected CreateSession to be called with userId %d, got %d", wantUser.UserId, gotUserId)
	}
	if got != wantSession {
		t.Errorf("Login() = %+v, want %+v", got, wantSession)
	}
}

func TestAuthService_Login_UnknownUser(t *testing.T) {
	userRepo := &mockUserRepository{
		getUserFunc: func(ctx context.Context, username string) (user.User, error) {
			return user.User{}, user.ErrUserNotFound
		},
	}
	sessionRepo := &mockSessionRepository{
		createSessionFunc: func(userId uint32) (auth.Session, error) {
			t.Fatal("CreateSession should not be called for an unknown user")
			return auth.Session{}, nil
		},
	}

	service := auth.NewAuthService(userRepo, sessionRepo)

	_, err := service.Login(context.Background(), "ghost", "whatever")
	if !errors.Is(err, auth.ErrInvalidCredentials) {
		t.Fatalf("expected ErrInvalidCredentials, got %v", err)
	}
}

func TestAuthService_Login_WrongPassword(t *testing.T) {
	userRepo := &mockUserRepository{
		getUserFunc: func(ctx context.Context, username string) (user.User, error) {
			return user.User{UserId: 1, UserName: "alice", PasswordHash: mustHash(t, "secret")}, nil
		},
	}
	sessionRepo := &mockSessionRepository{
		createSessionFunc: func(userId uint32) (auth.Session, error) {
			t.Fatal("CreateSession should not be called for a wrong password")
			return auth.Session{}, nil
		},
	}

	service := auth.NewAuthService(userRepo, sessionRepo)

	_, err := service.Login(context.Background(), "alice", "wrong-password")
	if !errors.Is(err, auth.ErrInvalidCredentials) {
		t.Fatalf("expected ErrInvalidCredentials, got %v", err)
	}
}

func TestAuthService_Login_PlainTextStoredPassword(t *testing.T) {
	userRepo := &mockUserRepository{
		getUserFunc: func(ctx context.Context, username string) (user.User, error) {
			return user.User{UserId: 1, UserName: "alice", PasswordHash: "secret"}, nil
		},
	}
	sessionRepo := &mockSessionRepository{
		createSessionFunc: func(userId uint32) (auth.Session, error) {
			t.Fatal("CreateSession should not be called when the stored password is not a hash")
			return auth.Session{}, nil
		},
	}

	service := auth.NewAuthService(userRepo, sessionRepo)

	_, err := service.Login(context.Background(), "alice", "secret")
	if !errors.Is(err, auth.ErrInvalidCredentials) {
		t.Fatalf("expected ErrInvalidCredentials, got %v", err)
	}
}

func TestAuthService_Login_RepositoryError(t *testing.T) {
	wantErr := errors.New("db exploded")
	userRepo := &mockUserRepository{
		getUserFunc: func(ctx context.Context, username string) (user.User, error) {
			return user.User{}, wantErr
		},
	}
	sessionRepo := &mockSessionRepository{
		createSessionFunc: func(userId uint32) (auth.Session, error) {
			t.Fatal("CreateSession should not be called when the repository errors")
			return auth.Session{}, nil
		},
	}

	service := auth.NewAuthService(userRepo, sessionRepo)

	_, err := service.Login(context.Background(), "alice", "secret")
	if !errors.Is(err, wantErr) {
		t.Fatalf("expected error to wrap %v, got %v", wantErr, err)
	}
	if errors.Is(err, auth.ErrInvalidCredentials) {
		t.Fatal("a repository error should not be collapsed into ErrInvalidCredentials")
	}
}

func TestAuthService_ValidateSession_Success(t *testing.T) {
	wantSessionId := uuid.New()
	wantUserId := uint32(7)

	sessionRepo := &mockSessionRepository{
		renewSessionFunc: func(sessionId uuid.UUID) (auth.Session, error) {
			if sessionId != wantSessionId {
				t.Errorf("expected sessionId %v, got %v", wantSessionId, sessionId)
			}
			return auth.Session{UserId: wantUserId, SessionId: sessionId}, nil
		},
	}

	service := auth.NewAuthService(&mockUserRepository{}, sessionRepo)

	gotUserId, err := service.ValidateSession(t.Context(), wantSessionId)
	if err != nil {
		t.Fatalf("ValidateSession returned error: %v", err)
	}
	if gotUserId != wantUserId {
		t.Errorf("expected userId %d, got %d", wantUserId, gotUserId)
	}
}

func TestAuthService_ValidateSession_NotFound(t *testing.T) {
	sessionRepo := &mockSessionRepository{
		renewSessionFunc: func(sessionId uuid.UUID) (auth.Session, error) {
			return auth.Session{}, auth.ErrSessionNotFound
		},
	}

	service := auth.NewAuthService(&mockUserRepository{}, sessionRepo)

	_, err := service.ValidateSession(t.Context(), uuid.New())
	if !errors.Is(err, auth.ErrSessionNotFound) {
		t.Fatalf("expected ErrSessionNotFound, got %v", err)
	}
}

func TestAuthService_Login_SessionError(t *testing.T) {
	wantErr := errors.New("db exploded")
	userRepo := &mockUserRepository{
		getUserFunc: func(ctx context.Context, username string) (user.User, error) {
			return user.User{UserId: 1, UserName: "alice", PasswordHash: mustHash(t, "secret")}, nil
		},
	}
	sessionRepo := &mockSessionRepository{
		createSessionFunc: func(userId uint32) (auth.Session, error) { return auth.Session{}, wantErr },
	}

	_, err := auth.NewAuthService(userRepo, sessionRepo).Login(t.Context(), "alice", "secret")
	if !errors.Is(err, wantErr) {
		t.Fatalf("expected error to wrap %v, got %v", wantErr, err)
	}
}

func TestAuthService_ChangePassword_Success(t *testing.T) {
	sessionId := uuid.New()
	var gotHash string
	userRepo := &mockUserRepository{
		getUserByIdFunc: func(ctx context.Context, userId uint32) (user.User, error) {
			return user.User{UserId: userId, PasswordHash: mustHash(t, "secret")}, nil
		},
		updatePasswordHashFunc: func(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error {
			if userId != 7 {
				t.Errorf("expected the password of user 7 to be updated, got user %d", userId)
			}
			if !bytes.Equal(keptSessionIdHash, auth.HashSessionId(sessionId)) {
				t.Errorf("expected the session the password is changed in to be kept, got %x", keptSessionIdHash)
			}
			gotHash = passwordHash
			return nil
		},
	}

	err := auth.NewAuthService(userRepo, &mockSessionRepository{}).ChangePassword(t.Context(), 7, sessionId, "secret", "new-secret")
	if err != nil {
		t.Fatalf("ChangePassword returned error: %v", err)
	}

	if !password.Matches(gotHash, "new-secret") {
		t.Error("expected the stored hash to match the new password")
	}
}

func TestAuthService_ChangePassword_Errors(t *testing.T) {
	dbErr := errors.New("db exploded")

	for _, tc := range []struct {
		name            string
		currentPassword string
		newPassword     string
		updateErr       error
		want            error
	}{
		{"wrong password", "wrong", "new-secret", nil, auth.ErrWrongPassword},
		{"empty new password", "secret", "", nil, password.ErrPasswordRequired},
		{"long new password", "secret", strings.Repeat("a", 73), nil, password.ErrPasswordTooLong},
		{"repository error", "secret", "new-secret", dbErr, dbErr},
	} {
		t.Run(tc.name, func(t *testing.T) {
			userRepo := &mockUserRepository{
				getUserByIdFunc: func(ctx context.Context, userId uint32) (user.User, error) {
					return user.User{UserId: userId, PasswordHash: mustHash(t, "secret")}, nil
				},
				updatePasswordHashFunc: func(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error {
					if tc.updateErr == nil {
						t.Error("UpdatePasswordHash should not be called")
					}
					return tc.updateErr
				},
			}

			err := auth.NewAuthService(userRepo, &mockSessionRepository{}).ChangePassword(t.Context(), 7, uuid.New(), tc.currentPassword, tc.newPassword)
			if !errors.Is(err, tc.want) {
				t.Errorf("expected %v, got %v", tc.want, err)
			}
		})
	}
}
