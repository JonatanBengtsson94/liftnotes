package user

import (
	"cmp"
	"context"
	"strings"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
)

type UserRepository interface {
	CreateUser(context.Context, User) (User, error)
	GetUserById(ctx context.Context, userId uint32) (User, error)
	GetUserByUsername(ctx context.Context, username string) (User, error)
	UpdateNames(ctx context.Context, userId uint32, firstName string, lastName string) (User, error)
	UpdatePasswordHash(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error
	CountLogged(ctx context.Context, userId uint32) (workouts int, measurements int, err error)
	DeleteUser(ctx context.Context, userId uint32) error
}

type UserServiceImpl struct {
	repo UserRepository
}

func NewUserService(repo UserRepository) *UserServiceImpl {
	return &UserServiceImpl{repo: repo}
}

// CreateUser hashes plainPassword and stores the user. The plain text
// password is never passed on to the repository.
func (s *UserServiceImpl) CreateUser(ctx context.Context, username string, plainPassword string, firstName string, lastName string) (User, error) {
	if strings.TrimSpace(username) == "" || strings.TrimSpace(firstName) == "" || strings.TrimSpace(lastName) == "" {
		return User{}, ErrUserFieldsRequired
	}

	hash, err := password.Hash(plainPassword)
	if err != nil {
		return User{}, err
	}

	return s.repo.CreateUser(ctx, User{
		UserName:     username,
		PasswordHash: hash,
		FirstName:    firstName,
		LastName:     lastName,
	})
}

func (s *UserServiceImpl) GetUser(ctx context.Context, userId uint32) (User, error) {
	return s.repo.GetUserById(ctx, userId)
}

func (s *UserServiceImpl) GetUserByUsername(ctx context.Context, username string) (User, error) {
	return s.repo.GetUserByUsername(ctx, username)
}

// CountLogged returns how many workouts and measurements the user has logged.
func (s *UserServiceImpl) CountLogged(ctx context.Context, userId uint32) (workouts int, measurements int, err error) {
	return s.repo.CountLogged(ctx, userId)
}

// DeleteUser deletes the user and everything they've logged.
func (s *UserServiceImpl) DeleteUser(ctx context.Context, userId uint32) error {
	return s.repo.DeleteUser(ctx, userId)
}

// ModifyUser changes the user's first and last name, and returns the user.
func (s *UserServiceImpl) ModifyUser(ctx context.Context, userId uint32, firstName string, lastName string) (User, error) {
	if err := validateNames(firstName, lastName); err != nil {
		return User{}, err
	}
	return s.repo.UpdateNames(ctx, userId, firstName, lastName)
}

// SetNames changes the first and last name of the user named username, and
// returns the user. A name that is empty is left as it is.
func (s *UserServiceImpl) SetNames(ctx context.Context, username string, firstName string, lastName string) (User, error) {
	user, err := s.repo.GetUserByUsername(ctx, username)
	if err != nil {
		return User{}, err
	}
	return s.ModifyUser(ctx, user.UserId, cmp.Or(firstName, user.FirstName), cmp.Or(lastName, user.LastName))
}

// SetPassword replaces the password of the user named username, without
// knowing the one they have, and ends all their sessions.
func (s *UserServiceImpl) SetPassword(ctx context.Context, username string, plainPassword string) error {
	user, err := s.repo.GetUserByUsername(ctx, username)
	if err != nil {
		return err
	}

	hash, err := password.Hash(plainPassword)
	if err != nil {
		return err
	}

	return s.repo.UpdatePasswordHash(ctx, user.UserId, hash, nil)
}
