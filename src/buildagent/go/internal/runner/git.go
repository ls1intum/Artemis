package runner

import (
	"context"
	"encoding/base64"
	"errors"
	"fmt"
	"log/slog"
	"net/url"
	"os"
	"os/exec"
	"path"
	"path/filepath"
	"regexp"
	"strings"
	"syscall"
	"time"
	"unicode"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

var (
	safeJobID      = regexp.MustCompile("^[A-Za-z0-9_-]{1,100}$")
	projectKey     = regexp.MustCompile("^[A-Za-z0-9]+$")
	safeCommit     = regexp.MustCompile("^[a-fA-F0-9]{40}$")
	safeResultPath = regexp.MustCompile("^[a-zA-Z0-9_*./-]+$")
)

type role int

const (
	assignmentRole role = iota
	testRole
	solutionRole
	auxiliaryRole
)

type repository struct {
	role                role
	uri                 *url.URL
	slug, checkout, dir string
}

// Core may know LocalVC under another address than this agent. Like
// LocalVCRepositoryUri, read the project and the slug behind the first git
// segment. The credentials of the job only go to the configured origin.
func parseRepository(origin *url.URL, raw, destination string) (repository, error) {
	u, err := url.Parse(raw)
	if err != nil || u.RawPath != "" {
		return repository{}, errors.New("invalid LocalVC repository URI")
	}
	_, relative, ok := strings.Cut(u.Path, "/git/")
	project, file, found := strings.Cut(relative, "/")
	slug, suffix := strings.CutSuffix(file, ".git")
	// Match LocalVCRepositoryUri.validateProjectKeyAndRepositorySlug.
	if !ok || !found || !suffix || !projectKey.MatchString(project) ||
		!strings.HasPrefix(strings.ToLower(slug), strings.ToLower(project)) ||
		strings.ContainsAny(slug, "/\\") || strings.IndexFunc(slug, unicode.IsControl) >= 0 {
		return repository{}, errors.New("invalid LocalVC project or repository slug")
	}
	if strings.IndexFunc(destination, unicode.IsControl) >= 0 || strings.Contains(destination, "\\") {
		return repository{}, errors.New("invalid checkout path")
	}
	for part := range strings.SplitSeq(destination, "/") {
		if part == ".." {
			return repository{}, errors.New("invalid checkout path")
		}
	}
	return repository{uri: origin.JoinPath("git", project, file), slug: slug, checkout: path.Join(testingDir, destination)}, nil
}

func repositories(origin *url.URL, j model.Job) ([]repository, error) {
	if !safeJobID.MatchString(j.ID) {
		return nil, errors.New("invalid build job ID")
	}
	b, r := j.BuildConfig, j.RepositoryInfo
	if len(r.AuxiliaryRepositoryURIs) != len(r.AuxiliaryRepositoryCheckoutDirectories) {
		return nil, errors.New("missing auxiliary checkout path")
	}
	for _, p := range b.ResultPaths {
		if !safeResultPath.MatchString(p) || strings.Contains(p, "..") || strings.HasPrefix(p, "-") {
			return nil, errors.New("invalid result path")
		}
	}
	for _, hash := range []*string{b.AssignmentCommitHash, b.TestCommitHash} {
		if hash != nil && !safeCommit.MatchString(*hash) {
			return nil, errors.New("invalid commit hash")
		}
	}
	assignment, tests := model.Value(b.AssignmentCheckoutPath), model.Value(b.TestCheckoutPath)
	if strings.TrimSpace(assignment) == "" {
		assignment = "assignment"
	}
	if strings.TrimSpace(tests) == "" {
		tests = ""
		switch b.ProgrammingLanguage {
		case "C", "VHDL", "ASSEMBLER", "OCAML", "C_SHARP", "GO", "BASH", "MATLAB", "RUBY", "DART":
			tests = "tests"
		case "SQL", "POWERSHELL", "ADA", "PHP":
			return nil, errors.New("unsupported checkout language")
		}
	}
	var out []repository
	add := func(role role, uri, dir string) error {
		repo, err := parseRepository(origin, uri, dir)
		repo.role = role
		out = append(out, repo)
		return err
	}
	if err := add(assignmentRole, r.AssignmentRepositoryURI, assignment); err != nil {
		return nil, err
	}
	// A container without the test repository gets no URI, so the tests of the
	// instructor never reach it.
	if r.TestRepositoryURI != nil {
		if err := add(testRole, *r.TestRepositoryURI, tests); err != nil {
			return nil, err
		}
	}
	if r.SolutionRepositoryURI != nil {
		dir := model.Value(b.SolutionCheckoutPath)
		if strings.TrimSpace(dir) == "" {
			if b.ProgrammingLanguage != "HASKELL" && b.ProgrammingLanguage != "OCAML" {
				return nil, errors.New("missing solution checkout path")
			}
			dir = "solution"
		}
		if err := add(solutionRole, *r.SolutionRepositoryURI, dir); err != nil {
			return nil, err
		}
	}
	for i, uri := range r.AuxiliaryRepositoryURIs {
		if err := add(auxiliaryRole, uri, r.AuxiliaryRepositoryCheckoutDirectories[i]); err != nil {
			return nil, err
		}
	}
	return out, nil
}

// Use an explicit environment. In particular no server credentials, user
// credential helpers, hooks, global includes or SSH agent reach the clone.
func git(ctx context.Context, dir string, env []string, messages *gitMessages, args ...string) (string, error) {
	if messages == nil {
		messages = &gitMessages{}
	}
	cmd := exec.CommandContext(ctx, "git", append([]string{"-c", "core.hooksPath=/dev/null", "-c", "credential.helper=", "-c", "http.followRedirects=false", "-c", "core.symlinks=false"}, args...)...)
	cmd.Dir = dir
	cmd.Env = append([]string{"PATH=" + os.Getenv("PATH"), "LC_ALL=C", "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1", "GIT_TERMINAL_PROMPT=0", "GIT_ALLOW_PROTOCOL=http:https:ssh"}, env...)
	// A clone can leave a remote helper running after git itself is killed.
	cmd.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
	cmd.Cancel = func() error { return syscall.Kill(-cmd.Process.Pid, syscall.SIGKILL) }
	cmd.WaitDelay = time.Second
	cmd.Stderr = messages
	b, err := cmd.Output()
	if err != nil {
		// Git's stderr may include server responses. Students read the build
		// logs, so only the log of the agent shows it.
		if len(messages.tail) > 0 {
			slog.Warn("git failed", "command", args[0], "error", err, "messages", messages.String())
		}
		return "", fmt.Errorf("git %s: %w", args[0], err)
	}
	return strings.TrimSpace(string(b)), nil
}

// gitMessages keeps the end of what Git writes to stderr.
type gitMessages struct {
	tail     []byte
	received func()
}

func (m *gitMessages) Write(b []byte) (int, error) {
	if m.received != nil {
		m.received()
	}
	m.tail = append(m.tail, b...)
	m.tail = m.tail[max(0, len(m.tail)-2048):]
	return len(b), nil
}

// String leaves out progress that a later update replaced.
func (m *gitMessages) String() string {
	var lines []string
	for line := range strings.Lines(string(m.tail)) {
		line = strings.TrimSpace(line)
		lines = append(lines, line[strings.LastIndex(line, "\r")+1:])
	}
	return strings.Join(lines, "\n")
}

// clone stops when Git reports no progress for the given time. A large
// repository may take longer than that as long as it moves on. The timeout of
// the job still limits it.
func clone(parent context.Context, stall time.Duration, dir string, env []string, uri, destination string) error {
	ctx, cancel := context.WithCancelCause(parent)
	defer cancel(nil)
	timer := time.AfterFunc(stall, func() { cancel(fmt.Errorf("no progress for %s", stall)) })
	defer timer.Stop()
	messages := &gitMessages{received: func() { timer.Reset(stall) }}
	_, err := git(ctx, dir, env, messages, "clone", "--progress", "--no-checkout", "--config", "core.symlinks=false", "--", uri, destination)
	if err != nil && ctx.Err() != nil {
		return context.Cause(ctx)
	}
	return err
}

func cloneEnv(c config.Git, j model.Job) []string {
	user, pass := c.Username, c.Password
	if j.CloneToken != nil {
		user, pass = model.Value(j.BuildAgent.Name), *j.CloneToken
	}
	if user == "" || pass == "" {
		return nil
	}
	credential := base64.StdEncoding.EncodeToString([]byte(user + ":" + pass))
	return []string{"GIT_CONFIG_COUNT=1", "GIT_CONFIG_KEY_0=http.extraHeader", "GIT_CONFIG_VALUE_0=Authorization: Basic " + credential}
}

func wait(ctx context.Context, delay time.Duration) error {
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-time.After(delay):
		return nil
	}
}

// The delays of the Java agent. A job survives a restart of the core that way.
var cloneDelays = []time.Duration{0, 5 * time.Second, 15 * time.Second, 30 * time.Second}

func retryClone(ctx context.Context, logs *buildLogs, slug string, operation func() error) error {
	var err error
	for attempt, delay := range cloneDelays {
		if attempt > 0 {
			logs.line("Attempt %d to clone repository %s failed. Retrying in %d seconds...", attempt, slug, int(delay.Seconds()))
			if err := wait(ctx, delay); err != nil {
				return err
			}
		}
		if err = operation(); err == nil || ctx.Err() != nil {
			return err
		}
	}
	return err
}

// checkout clones the repositories and returns the commits of the assignment
// and the tests. Both are checked out at the commits the build was triggered
// with, for every kind of push: the containers of one build are graded together
// and must not run a revision that a branch moved to in between.
func (r *Runner) checkout(ctx context.Context, root string, j model.Job, repos []repository, logs *buildLogs) (assignment, tests *string, err error) {
	settings := r.c.Git
	env := cloneEnv(settings, j)
	if settings.SSH {
		err = retryClone(ctx, logs, repos[0].slug, func() error {
			env, err = r.ssh.prepare(ctx, root, repos)
			return err
		})
		if err != nil {
			return nil, nil, err
		}
	}
	assignment, tests = j.BuildConfig.AssignmentCommitHash, j.BuildConfig.TestCommitHash
	for i, repo := range repos {
		if repo.role == solutionRole && repo.slug == repos[0].slug {
			repos[i].dir = repos[0].dir
			continue
		}
		dir := filepath.Join(root, fmt.Sprintf("repo-%d", i))
		repos[i].dir = dir
		err = retryClone(ctx, logs, repo.slug, func() error {
			// A failed attempt may leave a part of the repository.
			if err := os.RemoveAll(dir); err != nil {
				return err
			}
			return clone(ctx, settings.Timeout, root, env, repo.uri.String(), dir)
		})
		if err != nil {
			return nil, nil, fmt.Errorf("could not clone %s: %w", repo.slug, err)
		}
		var commit **string
		switch repo.role {
		case assignmentRole:
			commit = &assignment
		case testRole:
			commit = &tests
		}
		if commit != nil && *commit != nil {
			if _, err = git(ctx, dir, nil, nil, "checkout", "--quiet", "--detach", **commit); err != nil {
				return nil, nil, err
			}
			continue
		}
		head, err := git(ctx, dir, nil, nil, "rev-parse", "--verify", "--quiet", "HEAD")
		if exit, ok := errors.AsType[*exec.ExitError](err); ok && exit.ExitCode() == 1 {
			// An empty repository, for example a new auxiliary one, has no
			// commit. The build runs without its files.
			continue
		}
		if err != nil {
			return nil, nil, err
		}
		if _, err = git(ctx, dir, nil, nil, "reset", "--quiet", "--hard", "HEAD"); err != nil {
			return nil, nil, err
		}
		if commit != nil {
			*commit = &head
		}
	}
	return assignment, tests, nil
}
