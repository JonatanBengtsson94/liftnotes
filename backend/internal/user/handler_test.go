package user_test

import (
	"bytes"
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/identity"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/testutil"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
)

var alice = user.User{UserId: 1, UserName: "alice", PasswordHash: "hash", FirstName: "Alice", LastName: "Anderson"}

type mockUserService struct {
	getUserFunc    func(ctx context.Context, userId uint32) (user.User, error)
	modifyUserFunc func(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error)
	deleteUserFunc func(ctx context.Context, userId uint32) error
}

func (m *mockUserService) DeleteUser(ctx context.Context, userId uint32) error {
	return m.deleteUserFunc(ctx, userId)
}

func (m *mockUserService) GetUser(ctx context.Context, userId uint32) (user.User, error) {
	return m.getUserFunc(ctx, userId)
}

func (m *mockUserService) ModifyUser(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error) {
	return m.modifyUserFunc(ctx, userId, firstName, lastName)
}

// newUserRequest is a request from user 1 about themselves.
func newUserRequest(method string, body []byte) *http.Request {
	req := httptest.NewRequest(method, "/users/1", bytes.NewReader(body))
	req.SetPathValue("userId", "1")
	return req.WithContext(identity.ContextWithUserId(req.Context(), 1))
}

func TestUserContract_GetUser(t *testing.T) {
	service := &mockUserService{
		getUserFunc: func(ctx context.Context, userId uint32) (user.User, error) { return alice, nil },
	}

	rec := httptest.NewRecorder()
	user.NewUserHandler(service).GetUser(rec, newUserRequest(http.MethodGet, nil))

	testutil.AssertJSONEqual(t, rec.Body.Bytes(), testutil.ContractFile(t, "user.response.json"))
}

func TestUserContract_ModifyUser(t *testing.T) {
	var gotUserId uint32
	var gotFirstName, gotLastName string
	service := &mockUserService{
		modifyUserFunc: func(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error) {
			gotUserId, gotFirstName, gotLastName = userId, firstName, lastName
			return alice, nil
		},
	}

	rec := httptest.NewRecorder()
	user.NewUserHandler(service).ModifyUser(rec, newUserRequest(http.MethodPut, testutil.ContractFile(t, "put_user.request.json")))

	if gotUserId != 1 || gotFirstName != "Alice" || gotLastName != "Anderson" {
		t.Errorf("expected ModifyUser called with (1, Alice, Anderson), got (%d, %s, %s)", gotUserId, gotFirstName, gotLastName)
	}
	testutil.AssertJSONEqual(t, rec.Body.Bytes(), testutil.ContractFile(t, "user.response.json"))
}

func TestUserHandler_ServiceErrors(t *testing.T) {
	for _, tt := range []struct {
		name string
		err  error
		want int
	}{
		{"blank name", user.ErrNameRequired, http.StatusBadRequest},
		{"long name", user.ErrNameTooLong, http.StatusBadRequest},
		{"other error", errors.New("db exploded"), http.StatusInternalServerError},
	} {
		t.Run(tt.name, func(t *testing.T) {
			service := &mockUserService{
				modifyUserFunc: func(ctx context.Context, userId uint32, firstName string, lastName string) (user.User, error) {
					return user.User{}, tt.err
				},
			}

			rec := httptest.NewRecorder()
			user.NewUserHandler(service).ModifyUser(rec, newUserRequest(http.MethodPut, []byte(`{}`)))

			if rec.Code != tt.want {
				t.Errorf("expected status %d, got %d", tt.want, rec.Code)
			}
		})
	}

	t.Run("getting the user", func(t *testing.T) {
		service := &mockUserService{
			getUserFunc: func(ctx context.Context, userId uint32) (user.User, error) {
				return user.User{}, errors.New("db exploded")
			},
		}

		rec := httptest.NewRecorder()
		user.NewUserHandler(service).GetUser(rec, newUserRequest(http.MethodGet, nil))

		if rec.Code != http.StatusInternalServerError || strings.Contains(rec.Body.String(), "db exploded") {
			t.Errorf("expected a generic 500, got %d: %s", rec.Code, rec.Body)
		}
	})
}

func TestUserHandler_DeleteUser(t *testing.T) {
	for _, tt := range []struct {
		name string
		err  error
		want int
	}{
		{"deleted", nil, http.StatusNoContent},
		{"already deleted", user.ErrUserNotFound, http.StatusNoContent},
		{"other error", errors.New("db exploded"), http.StatusInternalServerError},
	} {
		t.Run(tt.name, func(t *testing.T) {
			var gotUserId uint32
			service := &mockUserService{
				deleteUserFunc: func(ctx context.Context, userId uint32) error {
					gotUserId = userId
					return tt.err
				},
			}

			rec := httptest.NewRecorder()
			user.NewUserHandler(service).DeleteUser(rec, newUserRequest(http.MethodDelete, nil))

			if gotUserId != 1 {
				t.Errorf("expected DeleteUser called with 1, got %d", gotUserId)
			}
			if rec.Code != tt.want {
				t.Errorf("expected status %d, got %d", tt.want, rec.Code)
			}
		})
	}
}
