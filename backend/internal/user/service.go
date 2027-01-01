package user

import (
	"context"
	"strings"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
)

type UserRepository interface {
	CreateUser(context.Context, User) (User, error)
	GetUserById(ctx context.Context, userId uint32) (User, error)
	GetUserByUsername(ctx context.Context, username string) (User, error)
	UpdateNames(ctx context.Context, userId uint32, firstName string, lastName string) (User, error)
	UpdatePasswordHash(ctx context.Context, userId uint32, passwordHash string) error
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

// ModifyUser changes the user's first and last name, and returns the user.
func (s *UserServiceImpl) ModifyUser(ctx context.Context, userId uint32, firstName string, lastName string) (User, error) {
	if err := validateNames(firstName, lastName); err != nil {
		return User{}, err
	}
	return s.repo.UpdateNames(ctx, userId, firstName, lastName)
}
