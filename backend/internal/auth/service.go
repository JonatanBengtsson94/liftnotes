package auth

import (
	"context"
	"errors"
	"sync"
	"uuid"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
)

// dummyPasswordHash is compared against when the username does not exist, so
// that a login for an unknown user takes as long as one with a wrong password
// and response times don't reveal which usernames exist.
var dummyPasswordHash = sync.OnceValue(func() string {
	hash, err := password.Hash("dummy-password")
	if err != nil {
		panic(err)
	}
	return hash
})

type UserRepository interface {
	GetUserByUsername(context.Context, string) (user.User, error)
	GetUserById(ctx context.Context, userId uint32) (user.User, error)
	UpdatePasswordHash(ctx context.Context, userId uint32, passwordHash string) error
}

type SessionRepository interface {
	RenewSession(uuid.UUID) (Session, error)
	CreateSession(uint32) Session
	EndOtherSessions(userId uint32, keptSessionId uuid.UUID)
}

type AuthServiceImpl struct {
	userRepo    UserRepository
	sessionRepo SessionRepository
}

func NewAuthService(userRepo UserRepository, sessionRepo SessionRepository) *AuthServiceImpl {
	return &AuthServiceImpl{userRepo: userRepo, sessionRepo: sessionRepo}
}

func (s *AuthServiceImpl) Login(ctx context.Context, username string, plainPassword string) (Session, error) {
	u, err := s.userRepo.GetUserByUsername(ctx, username)
	if errors.Is(err, user.ErrUserNotFound) {
		password.Matches(dummyPasswordHash(), plainPassword)
		return Session{}, ErrInvalidCredentials
	}
	if err != nil {
		return Session{}, err
	}

	if !password.Matches(u.PasswordHash, plainPassword) {
		return Session{}, ErrInvalidCredentials
	}

	session := s.sessionRepo.CreateSession(u.UserId)

	return session, nil
}

// ChangePassword replaces the user's password, if currentPassword is the one
// they have, and ends their sessions except the one with the id sessionId.
func (s *AuthServiceImpl) ChangePassword(ctx context.Context, userId uint32, sessionId uuid.UUID, currentPassword string, newPassword string) error {
	u, err := s.userRepo.GetUserById(ctx, userId)
	if err != nil {
		return err
	}
	if !password.Matches(u.PasswordHash, currentPassword) {
		return ErrWrongPassword
	}

	hash, err := password.Hash(newPassword)
	if err != nil {
		return err
	}
	if err := s.userRepo.UpdatePasswordHash(ctx, userId, hash); err != nil {
		return err
	}

	s.sessionRepo.EndOtherSessions(userId, sessionId)

	return nil
}

// ValidateSession returns the user the session belongs to and keeps the
// session from expiring for another session duration.
func (s *AuthServiceImpl) ValidateSession(sessionId uuid.UUID) (uint32, error) {
	session, err := s.sessionRepo.RenewSession(sessionId)
	if err != nil {
		return 0, err
	}

	return session.UserId, nil
}
