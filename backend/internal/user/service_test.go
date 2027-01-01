package user_test

import (
	"context"
	"errors"
	"strings"
	"testing"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
)

type mockUserRepository struct {
	createUserFunc         func(ctx context.Context, u user.User) (user.User, error)
	getUserByIdFunc        func(ctx context.Context, userId uint32) (user.User, error)
	getUserByUsernameFunc  func(ctx context.Context, username string) (user.User, error)
	updateNamesFunc        func(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error)
	updatePasswordHashFunc func(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error
}

func (m *mockUserRepository) GetUserById(ctx context.Context, userId uint32) (user.User, error) {
	return m.getUserByIdFunc(ctx, userId)
}

func (m *mockUserRepository) GetUserByUsername(ctx context.Context, username string) (user.User, error) {
	return m.getUserByUsernameFunc(ctx, username)
}

func (m *mockUserRepository) UpdateNames(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error) {
	return m.updateNamesFunc(ctx, userId, firstName, lastName)
}

func (m *mockUserRepository) UpdatePasswordHash(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error {
	return m.updatePasswordHashFunc(ctx, userId, passwordHash, keptSessionIdHash)
}

func (m *mockUserRepository) CountLogged(ctx context.Context, userId uint32) (int, int, error) {
	panic("CountLogged should not be called")
}

func (m *mockUserRepository) DeleteUser(ctx context.Context, userId uint32) error {
	panic("DeleteUser should not be called")
}

func (m *mockUserRepository) CreateUser(ctx context.Context, u user.User) (user.User, error) {
	return m.createUserFunc(ctx, u)
}

func TestUserService_CreateUser_StoresHashedPassword(t *testing.T) {
	ctx := t.Context()

	var stored user.User
	repo := &mockUserRepository{
		createUserFunc: func(ctx context.Context, u user.User) (user.User, error) {
			stored = u
			u.UserId = 7
			return u, nil
		},
	}

	service := user.NewUserService(repo)

	created, err := service.CreateUser(ctx, "alice", "secret", "Alice", "Anderson")
	if err != nil {
		t.Fatalf("CreateUser returned error: %v", err)
	}

	if stored.PasswordHash == "secret" {
		t.Fatal("expected the plain text password not to reach the repository")
	}
	if !password.Matches(stored.PasswordHash, "secret") {
		t.Error("expected the stored hash to match the password")
	}
	if stored.UserName != "alice" || stored.FirstName != "Alice" || stored.LastName != "Anderson" {
		t.Errorf("unexpected user passed to repository: %+v", stored)
	}
	if created.UserId != 7 {
		t.Errorf("expected created user id 7, got %d", created.UserId)
	}
}

func TestUserService_CreateUser_MissingFields(t *testing.T) {
	ctx := t.Context()

	repo := &mockUserRepository{
		createUserFunc: func(ctx context.Context, u user.User) (user.User, error) {
			t.Fatal("CreateUser should not reach the repository with missing fields")
			return user.User{}, nil
		},
	}

	service := user.NewUserService(repo)

	cases := []struct {
		name                          string
		username, firstName, lastName string
	}{
		{"missing username", " ", "Alice", "Anderson"},
		{"missing first name", "alice", "", "Anderson"},
		{"missing last name", "alice", "Alice", ""},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			_, err := service.CreateUser(ctx, tc.username, "secret", tc.firstName, tc.lastName)
			if !errors.Is(err, user.ErrUserFieldsRequired) {
				t.Fatalf("expected ErrUserFieldsRequired, got %v", err)
			}
		})
	}
}

func TestUserService_CreateUser_EmptyPassword(t *testing.T) {
	ctx := t.Context()

	repo := &mockUserRepository{
		createUserFunc: func(ctx context.Context, u user.User) (user.User, error) {
			t.Fatal("CreateUser should not reach the repository with an empty password")
			return user.User{}, nil
		},
	}

	service := user.NewUserService(repo)

	_, err := service.CreateUser(ctx, "alice", "", "Alice", "Anderson")
	if !errors.Is(err, password.ErrPasswordRequired) {
		t.Fatalf("expected ErrPasswordRequired, got %v", err)
	}
}

func TestUserService_CreateUser_UsernameTaken(t *testing.T) {
	ctx := t.Context()

	repo := &mockUserRepository{
		createUserFunc: func(ctx context.Context, u user.User) (user.User, error) {
			return user.User{}, user.ErrUsernameTaken
		},
	}

	service := user.NewUserService(repo)

	_, err := service.CreateUser(ctx, "alice", "secret", "Alice", "Anderson")
	if !errors.Is(err, user.ErrUsernameTaken) {
		t.Fatalf("expected ErrUsernameTaken, got %v", err)
	}
}

func TestUserService_ModifyUser_InvalidNames(t *testing.T) {
	repo := &mockUserRepository{
		updateNamesFunc: func(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error) {
			t.Fatal("UpdateNames should not be called with invalid names")
			return user.User{}, nil
		},
	}
	service := user.NewUserService(repo)
	tooLong := strings.Repeat("ö", user.MaxNameLength+1)

	for _, tc := range []struct {
		name                string
		firstName, lastName string
		want                error
	}{
		{"blank first name", " ", "Anderson", user.ErrNameRequired},
		{"missing last name", "Alice", "", user.ErrNameRequired},
		{"long first name", tooLong, "Anderson", user.ErrNameTooLong},
		{"long last name", "Alice", tooLong, user.ErrNameTooLong},
	} {
		t.Run(tc.name, func(t *testing.T) {
			if _, err := service.ModifyUser(t.Context(), 1, tc.firstName, tc.lastName); !errors.Is(err, tc.want) {
				t.Errorf("expected %v, got %v", tc.want, err)
			}
		})
	}
}

func TestUserService_SetPassword_StoresHashedPassword(t *testing.T) {
	var gotUserId uint32
	var gotHash string
	repo := &mockUserRepository{
		getUserByUsernameFunc: func(ctx context.Context, username string) (user.User, error) {
			if username != "alice" {
				t.Errorf("expected username alice, got %q", username)
			}
			return user.User{UserId: 7, UserName: username}, nil
		},
		updatePasswordHashFunc: func(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error {
			gotUserId, gotHash = userId, passwordHash
			if keptSessionIdHash != nil {
				t.Errorf("expected no session to be kept, got %x", keptSessionIdHash)
			}
			return nil
		},
	}

	if err := user.NewUserService(repo).SetPassword(t.Context(), "alice", "secret"); err != nil {
		t.Fatalf("SetPassword returned error: %v", err)
	}

	if gotUserId != 7 {
		t.Errorf("expected the password of user 7 to be updated, got user %d", gotUserId)
	}
	if !password.Matches(gotHash, "secret") {
		t.Error("expected the stored hash to match the password")
	}
}

func TestUserService_SetPassword_Errors(t *testing.T) {
	for _, tc := range []struct {
		name          string
		userErr       error
		plainPassword string
		want          error
	}{
		{"unknown user", user.ErrUserNotFound, "secret", user.ErrUserNotFound},
		{"empty password", nil, "", password.ErrPasswordRequired},
		{"long password", nil, strings.Repeat("a", 73), password.ErrPasswordTooLong},
	} {
		t.Run(tc.name, func(t *testing.T) {
			repo := &mockUserRepository{
				getUserByUsernameFunc: func(ctx context.Context, username string) (user.User, error) {
					return user.User{UserId: 7}, tc.userErr
				},
				updatePasswordHashFunc: func(ctx context.Context, userId uint32, passwordHash string, keptSessionIdHash []byte) error {
					t.Fatal("UpdatePasswordHash should not be called")
					return nil
				},
			}

			if err := user.NewUserService(repo).SetPassword(t.Context(), "alice", tc.plainPassword); !errors.Is(err, tc.want) {
				t.Errorf("expected %v, got %v", tc.want, err)
			}
		})
	}
}

func TestUserService_SetNames(t *testing.T) {
	for _, tc := range []struct {
		name                        string
		firstName, lastName         string
		wantFirstName, wantLastName string
		wantErr                     error
	}{
		{"both names", "Alicia", "Andersson", "Alicia", "Andersson", nil},
		{"only the first name", "Alicia", "", "Alicia", "Anderson", nil},
		{"only the last name", "", "Andersson", "Alice", "Andersson", nil},
		{"blank name", " ", "Andersson", "", "", user.ErrNameRequired},
		{"long name", "Alicia", strings.Repeat("a", user.MaxNameLength+1), "", "", user.ErrNameTooLong},
	} {
		t.Run(tc.name, func(t *testing.T) {
			var gotFirstName, gotLastName string
			repo := &mockUserRepository{
				getUserByUsernameFunc: func(ctx context.Context, username string) (user.User, error) { return alice, nil },
				updateNamesFunc: func(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error) {
					if userId != alice.UserId {
						t.Errorf("expected user %d to be updated, got %d", alice.UserId, userId)
					}
					gotFirstName, gotLastName = firstName, lastName
					return user.User{}, nil
				},
			}

			_, err := user.NewUserService(repo).SetNames(t.Context(), "alice", tc.firstName, tc.lastName)
			if !errors.Is(err, tc.wantErr) {
				t.Errorf("expected error %v, got %v", tc.wantErr, err)
			}
			if gotFirstName != tc.wantFirstName || gotLastName != tc.wantLastName {
				t.Errorf("stored names = %q %q, want %q %q", gotFirstName, gotLastName, tc.wantFirstName, tc.wantLastName)
			}
		})
	}
}
