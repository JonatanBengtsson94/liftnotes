package user

import (
	"context"
	"errors"
	"fmt"
	"net/http"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/httpx"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/identity"
)

type UserService interface {
	GetUser(ctx context.Context, userId uint32) (User, error)
	ModifyUser(ctx context.Context, userId uint32, firstName string, lastName string) (User, error)
	DeleteUser(ctx context.Context, userId uint32) error
}

type UserHandler struct {
	service UserService
}

func NewUserHandler(service UserService) *UserHandler {
	return &UserHandler{service: service}
}

// GetUser responds with the user with the user_id in the path. Any other than the authenticated user is
// 403 Forbidden, whether or not they exist.
func (h *UserHandler) GetUser(w http.ResponseWriter, r *http.Request) {
	userId, ok := RequireOwnUserId(w, r)
	if !ok {
		return
	}

	user, err := h.service.GetUser(r.Context(), userId)
	if err != nil {
		httpx.InternalError(w, err)
		return
	}

	httpx.WriteJSON(w, http.StatusOK, ToUserResponse(user))
}

type modifyUserRequest struct {
	FirstName string `json:"first_name"`
	LastName  string `json:"last_name"`
}

// ModifyUser changes the first_name and last_name of the user with the user_id in the path, and responds
// with the user. Any other than the authenticated user is 403 Forbidden, whether or not they exist. A
// blank name, or one longer than MaxNameLength characters, is 400 Bad Request.
func (h *UserHandler) ModifyUser(w http.ResponseWriter, r *http.Request) {
	userId, ok := RequireOwnUserId(w, r)
	if !ok {
		return
	}

	var req modifyUserRequest
	if !httpx.DecodeJSONBody(w, r, &req) {
		return
	}

	user, err := h.service.ModifyUser(r.Context(), userId, req.FirstName, req.LastName)
	switch {
	case errors.Is(err, ErrNameRequired):
		http.Error(w, "first_name and last_name are required", http.StatusBadRequest)
		return
	case errors.Is(err, ErrNameTooLong):
		http.Error(w, fmt.Sprintf("first_name and last_name must be at most %d characters", MaxNameLength), http.StatusBadRequest)
		return
	case err != nil:
		httpx.InternalError(w, err)
		return
	}

	httpx.WriteJSON(w, http.StatusOK, ToUserResponse(user))
}

// DeleteUser deletes the user with the user_id in the path and everything they've logged, and responds
// 204 No Content. Any other than the authenticated user is 403 Forbidden, whether or not they exist.
func (h *UserHandler) DeleteUser(w http.ResponseWriter, r *http.Request) {
	userId, ok := RequireOwnUserId(w, r)
	if !ok {
		return
	}

	// If another request has just deleted the user, this one has nothing left to do.
	if err := h.service.DeleteUser(r.Context(), userId); err != nil && !errors.Is(err, ErrUserNotFound) {
		httpx.InternalError(w, err)
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

// RequireOwnUserId returns the authenticated user's id if it is the user_id in the path. Otherwise it
// writes the error response and returns ok=false; callers should return immediately in that case.
func RequireOwnUserId(w http.ResponseWriter, r *http.Request) (userId uint32, ok bool) {
	userId, ok = identity.RequireUserId(w, r)
	if !ok {
		return 0, false
	}
	pathUserId, err := ParseUserId(r.PathValue("userId"))
	if err != nil {
		http.Error(w, "Invalid user_id", http.StatusBadRequest)
		return 0, false
	}
	if pathUserId != userId {
		http.Error(w, "Not your user_id", http.StatusForbidden)
		return 0, false
	}
	return userId, true
}
