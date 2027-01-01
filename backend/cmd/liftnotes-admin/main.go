// Command liftnotes-admin manages the users in the database. It's installed as
// lna in the backend's Docker image.
//
//	lna createuser -username alice -first-name Alice -last-name Anderson
//	lna setname -username alice -first-name Alicia
//	lna setpassword -username alice
//	lna deleteuser -username alice
//
// A password is read from stdin: prompted for twice without echo when stdin
// is a terminal, otherwise read from the first line of input. Only its hash
// is stored.
package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"io"
	"log/slog"
	"os"
	"time"

	"github.com/JonatanBengtsson94/liftnotes/backend/internal/config"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/database"
	"github.com/JonatanBengtsson94/liftnotes/backend/internal/user"
)

const usage = `Usage: lna <command> [flags]

Commands:
  createuser   add a user
  setname      change a user's first name, last name or both
  setpassword  give a user a new password and log out their devices
  deleteuser   delete a user and everything they have logged

"lna <command> -h" lists the command's flags.
`

type userService interface {
	GetUserByUsername(ctx context.Context, username string) (user.User, error)
	CountLogged(ctx context.Context, userId uint32) (workouts int, measurements int, err error)
	CreateUser(ctx context.Context, username string, plainPassword string, firstName string, lastName string) (user.User, error)
	SetNames(ctx context.Context, username string, firstName string, lastName string) (user.User, error)
	SetPassword(ctx context.Context, username string, plainPassword string) error
	DeleteUser(ctx context.Context, userId uint32) error
}

// prompts ask whoever runs the command for something, and return what they
// typed.
type prompts struct {
	password func() (string, error)
	answer   func(question string) (string, error)
}

// command is what the arguments ask for, ready to run.
type command func(ctx context.Context, ask prompts, stdout io.Writer, service userService) error

func main() {
	run, err := parse(os.Args[1:], os.Stderr)
	if errors.Is(err, flag.ErrHelp) {
		return
	}
	if err != nil {
		fail(err)
	}

	cfg, err := config.LoadPostgresConfig()
	if err != nil {
		slog.Error("Failed to load config", "error", err)
		os.Exit(1)
	}

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Minute)
	defer cancel()

	pool, err := database.NewPool(ctx, cfg)
	if err != nil {
		slog.Error("Failed to setup database", "error", err)
		os.Exit(1)
	}
	defer pool.Close()

	service := user.NewUserService(user.NewPostgresUserRepository(pool))

	if err := run(ctx, prompts{password: readPassword, answer: readAnswer}, os.Stdout, service); err != nil {
		fail(err)
	}
}

func fail(err error) {
	fmt.Fprintln(os.Stderr, "lna:", err)
	os.Exit(1)
}

// parse returns the command that args ask for. If they ask for help it is
// flag.ErrHelp. Help, and how to correct args that are wrong, is written to
// stderr.
func parse(args []string, stderr io.Writer) (command, error) {
	if len(args) == 0 {
		fmt.Fprint(stderr, usage)
		return nil, errors.New("a command is required")
	}

	switch name := args[0]; name {
	case "createuser":
		return parseCreateUser(args[1:], stderr)
	case "setname":
		return parseSetName(args[1:], stderr)
	case "setpassword":
		return parseSetPassword(args[1:], stderr)
	case "deleteuser":
		return parseDeleteUser(args[1:], stderr)
	case "help", "-h", "-help", "--help":
		fmt.Fprint(stderr, usage)
		return nil, flag.ErrHelp
	default:
		fmt.Fprint(stderr, usage)
		return nil, fmt.Errorf("unknown command %q", name)
	}
}

func newFlagSet(name string, stderr io.Writer) *flag.FlagSet {
	flags := flag.NewFlagSet("lna "+name, flag.ContinueOnError)
	flags.SetOutput(stderr)
	return flags
}

// parseCreateUser returns the command that adds a user. There is
// intentionally no registration endpoint, so this is the way to create
// accounts.
func parseCreateUser(args []string, stderr io.Writer) (command, error) {
	flags := newFlagSet("createuser", stderr)
	username := flags.String("username", "", "username used to log in (required)")
	firstName := flags.String("first-name", "", "first name (required)")
	lastName := flags.String("last-name", "", "last name (required)")
	if err := flags.Parse(args); err != nil {
		return nil, err
	}

	if *username == "" || *firstName == "" || *lastName == "" {
		flags.Usage()
		return nil, errors.New("-username, -first-name and -last-name are required")
	}

	return func(ctx context.Context, ask prompts, stdout io.Writer, service userService) error {
		plainPassword, err := ask.password()
		if err != nil {
			return fmt.Errorf("failed to read password: %w", err)
		}

		created, err := service.CreateUser(ctx, *username, plainPassword, *firstName, *lastName)
		if err != nil {
			return err
		}

		fmt.Fprintf(stdout, "Created user %q with id %d\n", created.UserName, created.UserId)
		return nil
	}, nil
}

// parseSetName returns the command that changes a user's first name, last
// name or both.
func parseSetName(args []string, stderr io.Writer) (command, error) {
	flags := newFlagSet("setname", stderr)
	username := flags.String("username", "", "username of the user to change the name of (required)")
	firstName := flags.String("first-name", "", "new first name, if it is to change")
	lastName := flags.String("last-name", "", "new last name, if it is to change")
	if err := flags.Parse(args); err != nil {
		return nil, err
	}

	if *username == "" || (*firstName == "" && *lastName == "") {
		flags.Usage()
		return nil, errors.New("-username and at least one of -first-name and -last-name are required")
	}

	return func(ctx context.Context, _ prompts, stdout io.Writer, service userService) error {
		changed, err := service.SetNames(ctx, *username, *firstName, *lastName)
		if err != nil {
			return err
		}

		fmt.Fprintf(stdout, "User %q is now named %s %s\n", changed.UserName, changed.FirstName, changed.LastName)
		return nil
	}, nil
}

// parseSetPassword returns the command that replaces a user's password and
// logs out their devices.
func parseSetPassword(args []string, stderr io.Writer) (command, error) {
	flags := newFlagSet("setpassword", stderr)
	username := flags.String("username", "", "username of the user to set the password of (required)")
	if err := flags.Parse(args); err != nil {
		return nil, err
	}

	if *username == "" {
		flags.Usage()
		return nil, errors.New("-username is required")
	}

	return func(ctx context.Context, ask prompts, stdout io.Writer, service userService) error {
		plainPassword, err := ask.password()
		if err != nil {
			return fmt.Errorf("failed to read password: %w", err)
		}

		if err := service.SetPassword(ctx, *username, plainPassword); err != nil {
			return err
		}

		fmt.Fprintf(stdout, "Set the password of user %q and logged out their devices\n", *username)
		return nil
	}, nil
}

// parseDeleteUser returns the command that deletes a user and everything
// they've logged, once their username has been typed again.
func parseDeleteUser(args []string, stderr io.Writer) (command, error) {
	flags := newFlagSet("deleteuser", stderr)
	username := flags.String("username", "", "username of the user to delete (required)")
	if err := flags.Parse(args); err != nil {
		return nil, err
	}

	if *username == "" {
		flags.Usage()
		return nil, errors.New("-username is required")
	}

	return func(ctx context.Context, ask prompts, stdout io.Writer, service userService) error {
		u, err := service.GetUserByUsername(ctx, *username)
		if err != nil {
			return err
		}
		workouts, measurements, err := service.CountLogged(ctx, u.UserId)
		if err != nil {
			return err
		}

		answer, err := ask.answer(fmt.Sprintf(
			"This permanently deletes %s (%s %s) and everything they have logged (workouts: %d, measurements: %d).\nType the username to confirm: ",
			u.UserName, u.FirstName, u.LastName, workouts, measurements,
		))
		if err != nil {
			return fmt.Errorf("failed to read confirmation: %w", err)
		}
		if answer != u.UserName {
			return errors.New("that isn't the username, so nothing was deleted")
		}

		if err := service.DeleteUser(ctx, u.UserId); err != nil {
			return err
		}

		fmt.Fprintf(stdout, "Deleted user %q\n", u.UserName)
		return nil
	}, nil
}
