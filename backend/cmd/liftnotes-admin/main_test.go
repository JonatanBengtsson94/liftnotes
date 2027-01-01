package main

import (
	"bytes"
	"context"
	"errors"
	"flag"
	"log"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/auth"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/password"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/testutil"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
	"github.com/jackc/pgx/v5/pgxpool"
)

var testPool *pgxpool.Pool

func TestMain(m *testing.M) {
	ctx := context.Background()

	pool, teardown, err := testutil.StartPostgres(
		ctx,
		"",
	)
	if err != nil {
		log.Fatalf("failed to set up test database: %v", err)
	}
	testPool = pool

	code := m.Run()

	teardown()
	os.Exit(code)
}

func staticPassword(p string) prompts {
	return prompts{password: func() (string, error) { return p, nil }}
}

// runCommand runs the command that args ask for on the test database, and returns what it prints.
func runCommand(t *testing.T, ask prompts, args ...string) (string, error) {
	t.Helper()
	run, err := parse(args, &bytes.Buffer{})
	if err != nil {
		t.Fatalf("parse returned error: %v", err)
	}
	service := user.NewUserService(user.NewPostgresUserRepository(testPool))
	var stdout bytes.Buffer
	err = run(t.Context(), ask, &stdout, service)
	return stdout.String(), err
}

// storedHash returns the user's password hash, or "" if there is no such user.
func storedHash(t *testing.T, username string) string {
	t.Helper()
	var hash string
	query := "SELECT COALESCE((SELECT password_hash FROM users WHERE username = $1), '')"
	if err := testPool.QueryRow(t.Context(), query, username).Scan(&hash); err != nil {
		t.Fatalf("failed to read stored password: %v", err)
	}
	return hash
}

func TestParse_InvalidArguments(t *testing.T) {
	for _, tt := range []struct {
		name       string
		args       []string
		wantStderr string
	}{
		{"no command", nil, "Commands:"},
		{"unknown command", []string{"renameuser"}, "Commands:"},
		{"createuser without names", []string{"createuser", "-username", "alice"}, "-first-name"},
		{"setname without username", []string{"setname", "-first-name", "Alice"}, "-username"},
		{"setname without names", []string{"setname", "-username", "alice"}, "-first-name"},
		{"setpassword without username", []string{"setpassword"}, "-username"},
		{"deleteuser without username", []string{"deleteuser"}, "-username"},
		{"unknown flag", []string{"setpassword", "-user", "alice"}, "-username"},
	} {
		t.Run(tt.name, func(t *testing.T) {
			var stderr bytes.Buffer

			_, err := parse(tt.args, &stderr)
			if err == nil || errors.Is(err, flag.ErrHelp) {
				t.Errorf("expected an error, got %v", err)
			}
			if !strings.Contains(stderr.String(), tt.wantStderr) {
				t.Errorf("expected stderr to have %q, got %q", tt.wantStderr, stderr.String())
			}
		})
	}
}

func TestParse_Help(t *testing.T) {
	for _, tt := range []struct {
		args       []string
		wantStderr string
	}{
		{[]string{"help"}, "Commands:"},
		{[]string{"-h"}, "Commands:"},
		{[]string{"--help"}, "Commands:"},
		{[]string{"createuser", "-h"}, "-first-name"},
		{[]string{"setname", "-h"}, "-first-name"},
		{[]string{"setpassword", "-h"}, "-username"},
		{[]string{"deleteuser", "-h"}, "-username"},
	} {
		t.Run(strings.Join(tt.args, " "), func(t *testing.T) {
			var stderr bytes.Buffer

			if _, err := parse(tt.args, &stderr); !errors.Is(err, flag.ErrHelp) {
				t.Errorf("expected flag.ErrHelp, got %v", err)
			}
			if !strings.Contains(stderr.String(), tt.wantStderr) {
				t.Errorf("expected stderr to have %q, got %q", tt.wantStderr, stderr.String())
			}
		})
	}
}

func TestCreateUser_StoresOnlyPasswordHash(t *testing.T) {
	stdout, err := runCommand(t, staticPassword("secret"), "createuser", "-username", "carol", "-first-name", "Carol", "-last-name", "Clark")
	if err != nil {
		t.Fatalf("createuser returned error: %v", err)
	}

	if want := "Created user \"carol\" with id "; !strings.HasPrefix(stdout, want) {
		t.Errorf("stdout = %q, want it to start with %q", stdout, want)
	}
	hash := storedHash(t, "carol")
	if strings.Contains(hash, "secret") {
		t.Errorf("expected only a hash to be stored, got %q", hash)
	}
	if !password.Matches(hash, "secret") {
		t.Error("expected the stored hash to match the password")
	}
	var firstName, lastName string
	if err := testPool.QueryRow(t.Context(), "SELECT first_name, last_name FROM users WHERE username = 'carol'").Scan(&firstName, &lastName); err != nil {
		t.Fatalf("failed to read stored names: %v", err)
	}
	if firstName != "Carol" || lastName != "Clark" {
		t.Errorf("expected Carol Clark to be stored, got %s %s", firstName, lastName)
	}
}

func TestCreateUser_UsernameTaken(t *testing.T) {
	args := []string{"createuser", "-username", "dave", "-first-name", "Dave", "-last-name", "Davis"}
	if _, err := runCommand(t, staticPassword("secret"), args...); err != nil {
		t.Fatalf("createuser returned error: %v", err)
	}

	stdout, err := runCommand(t, staticPassword("other"), args...)
	if !errors.Is(err, user.ErrUsernameTaken) {
		t.Errorf("expected ErrUsernameTaken, got %v", err)
	}
	if stdout != "" {
		t.Errorf("expected nothing on stdout, got %q", stdout)
	}
}

func TestSetName(t *testing.T) {
	if _, err := runCommand(t, staticPassword("secret"), "createuser", "-username", "grace", "-first-name", "Grace", "-last-name", "Green"); err != nil {
		t.Fatalf("createuser returned error: %v", err)
	}

	for _, tt := range []struct {
		args []string
		want string
	}{
		{[]string{"-last-name", "Gray"}, "User \"grace\" is now named Grace Gray\n"},
		{[]string{"-first-name", "Gracie"}, "User \"grace\" is now named Gracie Gray\n"},
		{[]string{"-first-name", "Anna Maria", "-last-name", "von Essen"}, "User \"grace\" is now named Anna Maria von Essen\n"},
	} {
		stdout, err := runCommand(t, prompts{}, append([]string{"setname", "-username", "grace"}, tt.args...)...)
		if err != nil {
			t.Fatalf("setname %v returned error: %v", tt.args, err)
		}
		if stdout != tt.want {
			t.Errorf("setname %v: stdout = %q, want %q", tt.args, stdout, tt.want)
		}
	}

	if _, err := runCommand(t, prompts{}, "setname", "-username", "nobody", "-first-name", "Anna"); !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("expected ErrUserNotFound, got %v", err)
	}
	if !password.Matches(storedHash(t, "grace"), "secret") {
		t.Error("expected the password to be left as it was")
	}
}

func TestSetPassword_ReplacesThePasswordAndEndsTheSessions(t *testing.T) {
	sessions := auth.NewPostgresSessionRepository(testPool, time.Hour)
	authService := auth.NewAuthService(user.NewPostgresUserRepository(testPool), sessions)
	loggedIn := map[string]auth.Session{}
	for _, username := range []string{"alice", "bob"} {
		if _, err := runCommand(t, staticPassword("forgotten"), "createuser", "-username", username, "-first-name", "First", "-last-name", "Last"); err != nil {
			t.Fatalf("createuser returned error: %v", err)
		}
		session, err := authService.Login(t.Context(), username, "forgotten")
		if err != nil {
			t.Fatalf("Login returned error: %v", err)
		}
		loggedIn[username] = session
	}

	stdout, err := runCommand(t, staticPassword("secret"), "setpassword", "-username", "alice")
	if err != nil {
		t.Fatalf("setpassword returned error: %v", err)
	}

	if want := "Set the password of user \"alice\" and logged out their devices\n"; stdout != want {
		t.Errorf("stdout = %q, want %q", stdout, want)
	}
	if hash := storedHash(t, "alice"); !password.Matches(hash, "secret") || password.Matches(hash, "forgotten") {
		t.Error("expected only the new password to match the stored hash")
	}
	if !password.Matches(storedHash(t, "bob"), "forgotten") {
		t.Error("expected another user's password to be left as it was")
	}
	if _, err := sessions.RenewSession(t.Context(), loggedIn["alice"].SessionId); !errors.Is(err, auth.ErrSessionNotFound) {
		t.Errorf("expected the user's session to have ended, got %v", err)
	}
	if _, err := sessions.RenewSession(t.Context(), loggedIn["bob"].SessionId); err != nil {
		t.Errorf("expected another user's session to be kept, got %v", err)
	}
}

func TestSetPassword_UnknownUser(t *testing.T) {
	stdout, err := runCommand(t, staticPassword("secret"), "setpassword", "-username", "nobody")
	if !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("expected ErrUserNotFound, got %v", err)
	}
	if stdout != "" {
		t.Errorf("expected nothing on stdout, got %q", stdout)
	}
}

func TestPasswordReadError_ChangesNothing(t *testing.T) {
	if _, err := runCommand(t, staticPassword("secret"), "createuser", "-username", "erin", "-first-name", "Erin", "-last-name", "Evans"); err != nil {
		t.Fatalf("createuser returned error: %v", err)
	}
	wantErr := errors.New("passwords do not match")
	failing := prompts{password: func() (string, error) { return "", wantErr }}

	if _, err := runCommand(t, failing, "createuser", "-username", "frank", "-first-name", "Frank", "-last-name", "Foster"); !errors.Is(err, wantErr) {
		t.Errorf("createuser: expected error to wrap %v, got %v", wantErr, err)
	}
	if _, err := runCommand(t, failing, "setpassword", "-username", "erin"); !errors.Is(err, wantErr) {
		t.Errorf("setpassword: expected error to wrap %v, got %v", wantErr, err)
	}

	if hash := storedHash(t, "frank"); hash != "" {
		t.Error("expected no user to be created")
	}
	if !password.Matches(storedHash(t, "erin"), "secret") {
		t.Error("expected the password to be left as it was")
	}
}

func TestDeleteUser(t *testing.T) {
	for _, username := range []string{"heidi", "ivan"} {
		if _, err := runCommand(t, staticPassword("secret"), "createuser", "-username", username, "-first-name", "First", "-last-name", "Last"); err != nil {
			t.Fatalf("createuser returned error: %v", err)
		}
	}
	query := `INSERT INTO measurements (user_id, measured_at, weight_grams) SELECT user_id, now(), 82500 FROM users WHERE username = 'heidi'`
	if _, err := testPool.Exec(t.Context(), query); err != nil {
		t.Fatalf("failed to log a measurement: %v", err)
	}
	var question string
	answering := func(answer string, err error) prompts {
		return prompts{answer: func(q string) (string, error) {
			question = q
			return answer, err
		}}
	}

	readErr := errors.New("no input")
	if _, err := runCommand(t, answering("", readErr), "deleteuser", "-username", "heidi"); !errors.Is(err, readErr) {
		t.Errorf("expected error to wrap %v, got %v", readErr, err)
	}
	for _, answer := range []string{"", "y", "ivan"} {
		if stdout, err := runCommand(t, answering(answer, nil), "deleteuser", "-username", "heidi"); err == nil || stdout != "" {
			t.Errorf("answering %q: expected only an error, got %v and stdout %q", answer, err, stdout)
		}
	}
	if want := "heidi (First Last) and everything they have logged (workouts: 0, measurements: 1)"; !strings.Contains(question, want) {
		t.Errorf("question = %q, want it to have %q", question, want)
	}
	if storedHash(t, "heidi") == "" {
		t.Fatal("expected the user to be kept until the deletion is confirmed")
	}

	stdout, err := runCommand(t, answering("heidi", nil), "deleteuser", "-username", "heidi")
	if err != nil {
		t.Fatalf("deleteuser returned error: %v", err)
	}
	if want := "Deleted user \"heidi\"\n"; stdout != want {
		t.Errorf("stdout = %q, want %q", stdout, want)
	}
	if storedHash(t, "heidi") != "" {
		t.Error("expected the user to be deleted")
	}
	if storedHash(t, "ivan") == "" {
		t.Error("expected another user to be kept")
	}
}

func TestDeleteUser_UnknownUserIsNotAskedAbout(t *testing.T) {
	if _, err := runCommand(t, prompts{}, "deleteuser", "-username", "nobody"); !errors.Is(err, user.ErrUserNotFound) {
		t.Errorf("expected ErrUserNotFound, got %v", err)
	}
}
