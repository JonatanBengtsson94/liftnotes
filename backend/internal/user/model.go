package user

import (
	"errors"
	"strconv"
	"strings"
	"unicode/utf8"
)

var ErrUserNotFound = errors.New("user not found")
var ErrUsernameTaken = errors.New("username is already taken")
var ErrUserFieldsRequired = errors.New("username, first name and last name are required")
var ErrNameRequired = errors.New("first name and last name are required")
var ErrNameTooLong = errors.New("first name or last name is too long")

// MaxNameLength is the most characters a first or last name can have, as the
// users table stores each in a VARCHAR(100).
const MaxNameLength = 100

type User struct {
	UserId       uint32
	UserName     string
	PasswordHash string
	FirstName    string
	LastName     string
}

// validateNames is ErrNameRequired when either name is blank and
// ErrNameTooLong when either has more than MaxNameLength characters.
func validateNames(firstName string, lastName string) error {
	for _, name := range []string{firstName, lastName} {
		if strings.TrimSpace(name) == "" {
			return ErrNameRequired
		}
		if utf8.RuneCountInString(name) > MaxNameLength {
			return ErrNameTooLong
		}
	}
	return nil
}

// ParseUserId parses a user id from a request.
func ParseUserId(value string) (uint32, error) {
	// Ids are stored in an int4 column, so 31 bits is the most they can take.
	userId, err := strconv.ParseUint(value, 10, 31)
	return uint32(userId), err
}
