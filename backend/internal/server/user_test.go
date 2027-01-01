package server_test

import (
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/friend"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
)

const davePath = "/users/4"

// createDave adds a user with the password "secret" for the test to change, and deletes them after it.
func createDave(t *testing.T) user.UserResponse {
	t.Helper()
	hash, err := password.Hash("secret")
	if err != nil {
		t.Fatalf("failed to hash password: %v", err)
	}
	dave := user.UserResponse{UserId: 4, UserName: "dave", FirstName: "Dave", LastName: "Davis"}
	query := `INSERT INTO users(user_id, username, password_hash, first_name, last_name) VALUES ($1, $2, $3, $4, $5)`
	if _, err := testPool.Exec(t.Context(), query, dave.UserId, dave.UserName, hash, dave.FirstName, dave.LastName); err != nil {
		t.Fatalf("failed to create dave: %v", err)
	}
	t.Cleanup(func() {
		if _, err := testPool.Exec(context.Background(), `DELETE FROM users WHERE user_id = $1`, dave.UserId); err != nil {
			t.Errorf("failed to delete dave: %v", err)
		}
	})
	return dave
}

func login(router http.Handler, username, password string) *httptest.ResponseRecorder {
	return post(router, "", "/login", fmt.Sprintf(`{"username":%q,"password":%q}`, username, password))
}

func TestIntegration_ModifyUserAndGetItBack(t *testing.T) {
	clearFriendships(t)
	dave := createDave(t)
	router := newTestRouter(t)
	token := mustLogin(t, router, "dave", "secret")

	rec := send(router, http.MethodGet, token, davePath)
	assertStatus(t, rec, http.StatusOK)
	if got := decodeBody[user.UserResponse](t, rec); got != dave {
		t.Errorf("GET %s = %+v, want %+v", davePath, got, dave)
	}

	want := user.UserResponse{UserId: 4, UserName: "dave", FirstName: "David", LastName: "Dahl"}
	rec = sendBody(router, http.MethodPut, token, davePath, `{"first_name":"David","last_name":"Dahl"}`)
	assertStatus(t, rec, http.StatusOK)
	if got := decodeBody[user.UserResponse](t, rec); got != want {
		t.Errorf("PUT %s = %+v, want %+v", davePath, got, want)
	}

	rec = send(router, http.MethodGet, token, davePath)
	assertStatus(t, rec, http.StatusOK)
	if got := decodeBody[user.UserResponse](t, rec); got != want {
		t.Errorf("GET %s = %+v, want %+v", davePath, got, want)
	}

	// Others see the new name too, and nobody else's has changed.
	assertStatus(t, post(router, token, "/friend-requests", `{"user_name":"alice"}`), http.StatusNoContent)
	t.Cleanup(func() { send(router, http.MethodDelete, token, "/friends/1") })
	alice := mustLogin(t, router, "alice", "secret")
	none := []user.UserResponse{}
	assertFriendsResponse(t, router, alice, friend.FriendsResponse{Friends: none, IncomingRequests: []user.UserResponse{want}, SentRequests: none})
	assertFriendsResponse(t, router, token, friend.FriendsResponse{Friends: none, IncomingRequests: none, SentRequests: []user.UserResponse{aliceResponse}})
}

func TestIntegration_ModifyUser_RejectsInvalidNames(t *testing.T) {
	dave := createDave(t)
	router := newTestRouter(t)
	token := mustLogin(t, router, "dave", "secret")
	longest := strings.Repeat("ö", user.MaxNameLength)

	for _, body := range []string{
		`{"first_name":"David"}`,
		`{"last_name":"Dahl"}`,
		`{"first_name":" ","last_name":"Dahl"}`,
		`{"first_name":"David","last_name":""}`,
		fmt.Sprintf(`{"first_name":%q,"last_name":"Dahl"}`, longest+"a"),
		fmt.Sprintf(`{"first_name":"David","last_name":%q}`, longest+"a"),
		`not json`,
	} {
		assertStatus(t, sendBody(router, http.MethodPut, token, davePath, body), http.StatusBadRequest)
	}
	rec := send(router, http.MethodGet, token, davePath)
	assertStatus(t, rec, http.StatusOK)
	if got := decodeBody[user.UserResponse](t, rec); got != dave {
		t.Errorf("expected the names to be left as they were, got %+v", got)
	}

	assertStatus(t, sendBody(router, http.MethodPut, token, davePath, fmt.Sprintf(`{"first_name":%q,"last_name":%q}`, longest, longest)), http.StatusOK)
}

func TestIntegration_ChangePassword(t *testing.T) {
	createDave(t)
	router := newTestRouter(t)
	token := mustLogin(t, router, "dave", "secret")
	otherDevice := mustLogin(t, router, "dave", "secret")
	alice := mustLogin(t, router, "alice", "secret")

	body := `{"current_password":"secret","new_password":"new-secret"}`
	assertStatus(t, sendBody(router, http.MethodPut, token, davePath+"/password", body), http.StatusNoContent)

	assertStatus(t, send(router, http.MethodGet, token, davePath), http.StatusOK)
	assertStatus(t, send(router, http.MethodGet, otherDevice, davePath), http.StatusUnauthorized)
	assertStatus(t, send(router, http.MethodGet, alice, "/users/1"), http.StatusOK)

	assertStatus(t, login(router, "dave", "secret"), http.StatusUnauthorized)
	assertStatus(t, login(router, "dave", "new-secret"), http.StatusOK)
	assertStatus(t, login(router, "alice", "secret"), http.StatusOK)
}

func TestIntegration_ChangePassword_Errors(t *testing.T) {
	createDave(t)
	router := newTestRouter(t)
	token := mustLogin(t, router, "dave", "secret")
	otherDevice := mustLogin(t, router, "dave", "secret")

	for _, tt := range []struct {
		body string
		want int
	}{
		{`{"current_password":"wrong","new_password":"new-secret"}`, http.StatusForbidden},
		{`{"new_password":"new-secret"}`, http.StatusForbidden},
		{`{"current_password":"secret"}`, http.StatusBadRequest},
		{`{"current_password":"secret","new_password":""}`, http.StatusBadRequest},
		{fmt.Sprintf(`{"current_password":"secret","new_password":%q}`, strings.Repeat("a", 73)), http.StatusBadRequest},
		{`not json`, http.StatusBadRequest},
	} {
		assertStatus(t, sendBody(router, http.MethodPut, token, davePath+"/password", tt.body), tt.want)
	}

	assertStatus(t, login(router, "dave", "secret"), http.StatusOK)
	assertStatus(t, send(router, http.MethodGet, otherDevice, davePath), http.StatusOK)
}

func TestIntegration_DeleteUser(t *testing.T) {
	clearFriendships(t)
	createDave(t)
	router := newTestRouter(t)
	token := mustLogin(t, router, "dave", "secret")
	otherDevice := mustLogin(t, router, "dave", "secret")
	alice := mustLogin(t, router, "alice", "secret")
	own := mustCreateExercise(t, router, token, "Dave's Exercise")
	mustCreateWorkout(t, router, token, fmt.Sprintf(`{
		"template_name": "Dave's Day",
		"started_at": "2026-12-30T09:00:00Z",
		"completed_at": "2026-12-30T10:00:00Z",
		"is_private": false,
		"exercises": [{"exercise_id": %q, "sets": [{"reps": 5, "weight_grams": 60000}]}]
	}`, own.ExerciseId))
	assertStatus(t, post(router, token, "/friend-requests", `{"user_name":"alice"}`), http.StatusNoContent)
	assertStatus(t, sendBody(router, http.MethodPut, alice, "/friends/4", ""), http.StatusNoContent)

	assertStatus(t, send(router, http.MethodDelete, alice, davePath), http.StatusForbidden)
	assertStatus(t, send(router, http.MethodGet, otherDevice, davePath), http.StatusOK)

	assertStatus(t, send(router, http.MethodDelete, token, davePath), http.StatusNoContent)

	assertStatus(t, send(router, http.MethodGet, token, davePath), http.StatusUnauthorized)
	assertStatus(t, send(router, http.MethodGet, otherDevice, davePath), http.StatusUnauthorized)
	assertStatus(t, login(router, "dave", "secret"), http.StatusUnauthorized)
	none := []user.UserResponse{}
	assertFriendsResponse(t, router, alice, friend.FriendsResponse{Friends: none, IncomingRequests: none, SentRequests: none})
	assertStatus(t, send(router, http.MethodGet, alice, "/workouts?user_id=4"), http.StatusForbidden)
}

func TestIntegration_SessionOutlivesTheServer(t *testing.T) {
	token := mustLogin(t, newTestRouter(t), "alice", "secret")

	restarted := newTestRouter(t)

	assertStatus(t, send(restarted, http.MethodGet, token, "/users/1"), http.StatusOK)
}

func TestIntegration_Users_OnlyYourself(t *testing.T) {
	router := newTestRouter(t)
	alice := mustLogin(t, router, "alice", "secret")
	const names, passwords = `{"first_name":"Mallory","last_name":"Moore"}`, `{"current_password":"secret","new_password":"new-secret"}`

	// Bob exists, user 999 doesn't.
	for userId, want := range map[string]int{"2": http.StatusForbidden, "999": http.StatusForbidden, "abc": http.StatusBadRequest} {
		assertStatus(t, send(router, http.MethodGet, alice, "/users/"+userId), want)
		assertStatus(t, sendBody(router, http.MethodPut, alice, "/users/"+userId, names), want)
		assertStatus(t, sendBody(router, http.MethodPut, alice, "/users/"+userId+"/password", passwords), want)
		assertStatus(t, send(router, http.MethodDelete, alice, "/users/"+userId), want)
	}

	bob := mustLogin(t, router, "bob", "secret")
	rec := send(router, http.MethodGet, bob, "/users/2")
	assertStatus(t, rec, http.StatusOK)
	if got := decodeBody[user.UserResponse](t, rec); got != bobResponse {
		t.Errorf("expected bob to be left as they were, got %+v", got)
	}
}
