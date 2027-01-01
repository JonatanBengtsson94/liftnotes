package auth

import (
	"context"
	"errors"
	"net/http"
	"uuid"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/httpx"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
)

type AuthService interface {
	Login(context.Context, string, string) (Session, error)
	ChangePassword(ctx context.Context, userId uint32, sessionId uuid.UUID, currentPassword string, newPassword string) error
}

type AuthHandler struct {
	service AuthService
}

func NewAuthHandler(service AuthService) *AuthHandler {
	return &AuthHandler{service: service}
}

type loginRequest struct {
	Username string `json:"username"`
	Password string `json:"password"`
}

type LoginResponse struct {
	SessionId string `json:"session_id"`
	UserId    uint32 `json:"user_id"`
}

// Login starts a session for the user with the username and password in the body, and responds with its
// session_id, which other requests send as a bearer token, and the user's user_id. Wrong credentials are
// 401 Unauthorized, whether or not the username exists.
func (h *AuthHandler) Login(w http.ResponseWriter, r *http.Request) {
	var req loginRequest
	if !httpx.DecodeJSONBody(w, r, &req) {
		return
	}

	session, err := h.service.Login(r.Context(), req.Username, req.Password)
	if errors.Is(err, ErrInvalidCredentials) {
		http.Error(w, "Invalid credentials", http.StatusUnauthorized)
		return
	}

	if err != nil {
		httpx.InternalError(w, err)
		return
	}

	httpx.WriteJSON(w, http.StatusOK, LoginResponse{SessionId: session.SessionId.String(), UserId: session.UserId})
}

type changePasswordRequest struct {
	CurrentPassword string `json:"current_password"`
	NewPassword     string `json:"new_password"`
}

// ChangePassword replaces the password of the user with the user_id in the path, ends their sessions
// except the one the request was sent with, and responds 204 No Content. A wrong current_password is
// 403 Forbidden, as is any other than the authenticated user, whether or not they exist. A new_password
// that is empty or too long is 400 Bad Request.
func (h *AuthHandler) ChangePassword(w http.ResponseWriter, r *http.Request) {
	userId, ok := user.RequireOwnUserId(w, r)
	if !ok {
		return
	}

	sessionId, err := sessionIdFromRequest(r)
	if err != nil {
		http.Error(w, "Unauthorized", http.StatusUnauthorized)
		return
	}

	var req changePasswordRequest
	if !httpx.DecodeJSONBody(w, r, &req) {
		return
	}

	err = h.service.ChangePassword(r.Context(), userId, sessionId, req.CurrentPassword, req.NewPassword)
	switch {
	case errors.Is(err, ErrWrongPassword):
		http.Error(w, "current_password is wrong", http.StatusForbidden)
		return
	case errors.Is(err, password.ErrPasswordRequired):
		http.Error(w, "new_password is required", http.StatusBadRequest)
		return
	case errors.Is(err, password.ErrPasswordTooLong):
		http.Error(w, "new_password is too long", http.StatusBadRequest)
		return
	case err != nil:
		httpx.InternalError(w, err)
		return
	}

	w.WriteHeader(http.StatusNoContent)
}
