package auth

import (
	"net/http"
	"strings"
	"uuid"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/identity"
)

type SessionValidator interface {
	ValidateSession(uuid.UUID) (uint32, error)
}

type AuthMiddleware struct {
	service SessionValidator
}

func NewAuthMiddleware(service SessionValidator) *AuthMiddleware {
	return &AuthMiddleware{service: service}
}

func (m *AuthMiddleware) RequireAuth(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		sessionId, err := sessionIdFromRequest(r)
		if err != nil {
			http.Error(w, "Unauthorized", http.StatusUnauthorized)
			return
		}

		userId, err := m.service.ValidateSession(sessionId)
		if err != nil {
			http.Error(w, "Unauthorized", http.StatusUnauthorized)
			return
		}

		next.ServeHTTP(w, r.WithContext(identity.ContextWithUserId(r.Context(), userId)))
	})
}

// sessionIdFromRequest returns the session id that r has as its bearer token.
func sessionIdFromRequest(r *http.Request) (uuid.UUID, error) {
	return uuid.Parse(strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer "))
}
