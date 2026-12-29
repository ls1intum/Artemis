package agent

import (
	"os"
	"regexp"
	"strings"

	"golang.org/x/sys/unix"
)

// This file finds the operating system that the agent publishes until the
// Docker daemon has named the system of its host.

// escapedCharacter matches the backslash escapes of a shell inside double quotes.
var escapedCharacter = regexp.MustCompile("\\\\([\"'$`\\\\])")

// readOperatingSystem follows BuildAgentInformationService. It returns the
// distribution and the kernel this process sees, for example
// "Alpine Linux v3.25 (Linux 7.0.0-56-generic)", or only the kernel if the file
// does not name a distribution.
func readOperatingSystem(osRelease string) string {
	var system unix.Utsname
	_ = unix.Uname(&system) // It only fails for an invalid pointer.
	kernel := unix.ByteSliceToString(system.Sysname[:]) + " " + unix.ByteSliceToString(system.Release[:])
	data, err := os.ReadFile(osRelease)
	if err != nil {
		return kernel
	}
	for line := range strings.Lines(string(data)) {
		value, ok := strings.CutPrefix(strings.TrimRight(line, "\r\n"), "PRETTY_NAME=")
		if !ok {
			continue
		}
		quote := byte(0)
		if text := strings.TrimRight(value, " \t"); len(text) > 1 && (text[0] == '"' || text[0] == '\'') && text[0] == text[len(text)-1] {
			quote, value = text[0], text[1:len(text)-1]
		}
		if quote != '\'' {
			// As in a shell, single quotes keep the backslashes.
			value = escapedCharacter.ReplaceAllString(value, "$1")
		}
		if strings.TrimSpace(value) != "" {
			return value + " (" + kernel + ")"
		}
	}
	return kernel
}
