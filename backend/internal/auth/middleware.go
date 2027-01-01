package auth

import (
	"context"
	"errors"
	"net/http"
	"strings"
	"uuid"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/httpx"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/identity"
)

type SessionValidator interface {
	ValidateSession(ctx context.Context, sessionId uuid.UUID) (uint32, error)
}

type AuthMiddleware struct {
	service SessionValidator
}

func NewAuthMiddleware(service SessionValidator) *AuthMiddleware {
	return &AuthMiddleware{service: service}
}

// RequireAuth passes requests with a valid session on to next, with the id of
// its user in the context. Clients log out when they get 401 Unauthorized, so
// that is only for a missing or ended session, and not for a failed lookup.
func (m *AuthMiddleware) RequireAuth(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		sessionId, err := sessionIdFromRequest(r)
		if err != nil {
			http.Error(w, "Unauthorized", http.StatusUnauthorized)
			return
		}

		userId, err := m.service.ValidateSession(r.Context(), sessionId)
		if errors.Is(err, ErrSessionNotFound) {
			http.Error(w, "Unauthorized", http.StatusUnauthorized)
			return
		}
		if err != nil {
			httpx.InternalError(w, err)
			return
		}

		next.ServeHTTP(w, r.WithContext(identity.ContextWithUserId(r.Context(), userId)))
	})
}

// sessionIdFromRequest returns the session id that r has as its bearer token.
func sessionIdFromRequest(r *http.Request) (uuid.UUID, error) {
	return uuid.Parse(strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer "))
}
