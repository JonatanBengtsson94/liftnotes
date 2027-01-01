package main

import (
	"strings"
	"testing"
)

func TestReadLine(t *testing.T) {
	cases := []struct {
		name  string
		input string
		want  string
	}{
		{"newline terminated", "secret\nignored\n", "secret"},
		{"crlf terminated", "secret\r\n", "secret"},
		{"no trailing newline", "secret", "secret"},
		{"keeps surrounding spaces", " secret \n", " secret "},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			got, err := readLine(strings.NewReader(tc.input))
			if err != nil {
				t.Fatalf("readLine returned error: %v", err)
			}
			if got != tc.want {
				t.Errorf("readLine() = %q, want %q", got, tc.want)
			}
		})
	}
}

func TestReadLine_EmptyInput(t *testing.T) {
	if _, err := readLine(strings.NewReader("")); err == nil {
		t.Fatal("expected an error for empty input")
	}
}
