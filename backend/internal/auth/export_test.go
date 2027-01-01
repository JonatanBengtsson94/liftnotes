package auth

import "time"

// SetClock makes the repository read the current time from now.
func SetClock(r *PostgresSessionRepository, now func() time.Time) {
	r.now = now
}

var HashSessionId = hashSessionId
