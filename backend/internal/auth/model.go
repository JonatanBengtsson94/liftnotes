package auth

import (
	"errors"
	"time"
	"uuid"
)

var ErrSessionNotFound = errors.New("session not found")
var ErrInvalidCredentials = errors.New("invalid credentials")
var ErrWrongPassword = errors.New("wrong password")

type Session struct {
	UserId    uint32
	SessionId uuid.UUID
	ExpiresAt time.Time
}
