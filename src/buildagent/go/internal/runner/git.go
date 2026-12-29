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

// This file checks where a job wants to clone from and to, and runs Git.

// The allowed values of a job. They end up in commands and file names, so everything
// else is refused.
var (
	safeJobID      = regexp.MustCompile("^[A-Za-z0-9_-]{1,100}$")
	projectKey     = regexp.MustCompile("^[A-Za-z0-9]+$")
	safeCommit     = regexp.MustCompile("^[a-fA-F0-9]{40}$")
	safeResultPath = regexp.MustCompile("^[a-zA-Z0-9_*./-]+$")
)

// repositoryRole tells what a repository is used for in a build.
type repositoryRole int

const (
	assignmentRole repositoryRole = iota
	testRole
	solutionRole
	auxiliaryRole
)

// repository is one repository of a job.
type repository struct {
	role      repositoryRole
	uri       *url.URL
	slug      string // the name without .git
	checkout  string // the target directory in the container
	directory string // the directory of the clone on the agent
}

// parseRepository checks the address of a repository and its target directory.
//
// Core may know LocalVC under another address than this agent. Like
// LocalVCRepositoryUri, read the project and the slug behind the first git
// segment. The credentials of the job only go to the configured origin.
func parseRepository(origin *url.URL, raw, destination string) (repository, error) {
	parsed, err := url.Parse(raw)
	if err != nil || parsed.RawPath != "" {
		return repository{}, errors.New("invalid LocalVC repository URI")
	}
	_, relative, ok := strings.Cut(parsed.Path, "/git/")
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
	return repository{uri: origin.JoinPath("git", project, file), slug: slug, checkout: path.Join(testingDirectory, destination)}, nil
}

// repositories checks the job and lists what it has to clone. The assignment is always
// the first entry. If the exercise sets no checkout directory for the tests, the
// programming language decides about it, as in the Java agent.
func repositories(origin *url.URL, job model.Job) ([]repository, error) {
	if !safeJobID.MatchString(job.ID) {
		return nil, errors.New("invalid build job ID")
	}
	buildConfig, repositoryInfo := job.BuildConfig, job.RepositoryInfo
	if len(repositoryInfo.AuxiliaryRepositoryURIs) != len(repositoryInfo.AuxiliaryRepositoryCheckoutDirectories) {
		return nil, errors.New("missing auxiliary checkout path")
	}
	for _, resultPath := range buildConfig.ResultPaths {
		if !safeResultPath.MatchString(resultPath) || strings.Contains(resultPath, "..") || strings.HasPrefix(resultPath, "-") {
			return nil, errors.New("invalid result path")
		}
	}
	for _, hash := range []*string{buildConfig.AssignmentCommitHash, buildConfig.TestCommitHash} {
		if hash != nil && !safeCommit.MatchString(*hash) {
			return nil, errors.New("invalid commit hash")
		}
	}
	assignment, tests := model.Value(buildConfig.AssignmentCheckoutPath), model.Value(buildConfig.TestCheckoutPath)
	if strings.TrimSpace(assignment) == "" {
		assignment = "assignment"
	}
	if strings.TrimSpace(tests) == "" {
		tests = ""
		switch buildConfig.ProgrammingLanguage {
		case "C", "VHDL", "ASSEMBLER", "OCAML", "C_SHARP", "GO", "BASH", "MATLAB", "RUBY", "DART":
			tests = "tests"
		case "SQL", "POWERSHELL", "ADA", "PHP":
			return nil, errors.New("unsupported checkout language")
		}
	}
	var result []repository
	add := func(role repositoryRole, uri, directory string) error {
		repo, err := parseRepository(origin, uri, directory)
		repo.role = role
		result = append(result, repo)
		return err
	}
	if err := add(assignmentRole, repositoryInfo.AssignmentRepositoryURI, assignment); err != nil {
		return nil, err
	}
	// A container without the test repository gets no URI, so the tests of the
	// instructor never reach it.
	if repositoryInfo.TestRepositoryURI != nil {
		if err := add(testRole, *repositoryInfo.TestRepositoryURI, tests); err != nil {
			return nil, err
		}
	}
	if repositoryInfo.SolutionRepositoryURI != nil {
		directory := model.Value(buildConfig.SolutionCheckoutPath)
		if strings.TrimSpace(directory) == "" {
			if buildConfig.ProgrammingLanguage != "HASKELL" && buildConfig.ProgrammingLanguage != "OCAML" {
				return nil, errors.New("missing solution checkout path")
			}
			directory = "solution"
		}
		if err := add(solutionRole, *repositoryInfo.SolutionRepositoryURI, directory); err != nil {
			return nil, err
		}
	}
	for i, uri := range repositoryInfo.AuxiliaryRepositoryURIs {
		if err := add(auxiliaryRole, uri, repositoryInfo.AuxiliaryRepositoryCheckoutDirectories[i]); err != nil {
			return nil, err
		}
	}
	return result, nil
}

// git runs a Git command and returns its output. If messages is not nil, it receives
// what Git writes to stderr.
//
// Use an explicit environment. In particular no server credentials, user
// credential helpers, hooks, global includes or SSH agent reach the clone.
// Git records an identity with every checkout. Without a given one it looks up
// the host name, which can take seconds if DNS does not answer.
func git(ctx context.Context, directory string, environment []string, messages *gitMessages, args ...string) (string, error) {
	if messages == nil {
		messages = &gitMessages{}
	}
	command := exec.CommandContext(ctx, "git", append([]string{"-c", "core.hooksPath=/dev/null", "-c", "credential.helper=", "-c", "http.followRedirects=false", "-c", "core.symlinks=false"}, args...)...)
	command.Dir = directory
	command.Env = append([]string{"PATH=" + os.Getenv("PATH"), "LC_ALL=C", "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1", "GIT_TERMINAL_PROMPT=0", "GIT_ALLOW_PROTOCOL=http:https:ssh",
		"GIT_COMMITTER_NAME=Artemis", "GIT_COMMITTER_EMAIL=artemis@localhost"}, environment...)
	// A clone can leave a remote helper running after git itself is killed. So Git gets
	// its own process group, and the negative ID below kills the whole group.
	command.SysProcAttr = &syscall.SysProcAttr{Setpgid: true}
	command.Cancel = func() error { return syscall.Kill(-command.Process.Pid, syscall.SIGKILL) }
	command.WaitDelay = time.Second
	command.Stderr = messages
	output, err := command.Output()
	if err != nil {
		// Git's stderr may include server responses. Students read the build
		// logs, so only the log of the agent shows it.
		if len(messages.tail) > 0 {
			slog.Warn("git failed", "command", args[0], "error", err, "messages", messages.String())
		}
		return "", fmt.Errorf("git %s: %w", args[0], err)
	}
	return strings.TrimSpace(string(output)), nil
}

// gitMessages keeps the end of what Git writes to stderr.
type gitMessages struct {
	tail     []byte
	received func() // called for every message, or nil
}

// Write receives what Git has written to stderr while it is still running.
func (messages *gitMessages) Write(chunk []byte) (int, error) {
	if messages.received != nil {
		messages.received()
	}
	messages.tail = append(messages.tail, chunk...)
	messages.tail = messages.tail[max(0, len(messages.tail)-2048):]
	return len(chunk), nil
}

// String leaves out progress that a later update replaced.
func (messages *gitMessages) String() string {
	var lines []string
	for line := range strings.Lines(string(messages.tail)) {
		line = strings.TrimSpace(line)
		lines = append(lines, line[strings.LastIndex(line, "\r")+1:])
	}
	return strings.Join(lines, "\n")
}

// clone stops when Git reports no progress for the given time. A large
// repository may take longer than that as long as it moves on. Two other limits
// remain: the timeout of the job, and checkStale in the package agent. The latter
// interrupts a build that has no container about 150 seconds after its start, also
// if the clone still moves on.
func clone(parent context.Context, stall time.Duration, directory string, environment []string, uri, destination string) error {
	ctx, cancel := context.WithCancelCause(parent)
	defer cancel(nil)
	timer := time.AfterFunc(stall, func() { cancel(fmt.Errorf("no progress for %s", stall)) })
	defer timer.Stop()
	messages := &gitMessages{received: func() { timer.Reset(stall) }}
	_, err := git(ctx, directory, environment, messages, "clone", "--progress", "--no-checkout", "--config", "core.symlinks=false", "--", uri, destination)
	if err != nil && ctx.Err() != nil {
		return context.Cause(ctx)
	}
	return err
}

// cloneEnvironment returns the environment variables with the credentials for a clone
// over HTTP. The token of the job has priority over the configured password. This way
// the password is neither on the command line nor in the configuration of the clone,
// which the build container gets.
func cloneEnvironment(settings config.Git, job model.Job) []string {
	username, password := settings.Username, settings.Password
	if job.CloneToken != nil {
		username, password = model.Value(job.BuildAgent.Name), *job.CloneToken
	}
	if username == "" || password == "" {
		return nil
	}
	credential := base64.StdEncoding.EncodeToString([]byte(username + ":" + password))
	return []string{"GIT_CONFIG_COUNT=1", "GIT_CONFIG_KEY_0=http.extraHeader", "GIT_CONFIG_VALUE_0=Authorization: Basic " + credential}
}

// wait waits for the given time, or returns an error as soon as ctx is canceled.
func wait(ctx context.Context, delay time.Duration) error {
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-time.After(delay):
		return nil
	}
}

// The delays before each attempt, as in the Java agent. A job survives a restart of the
// core that way. The tests shorten them.
var cloneDelays = []time.Duration{0, 5 * time.Second, 15 * time.Second, 30 * time.Second}

// retryClone calls the operation until it works, but at most once per entry of
// cloneDelays. It writes the retries to the build log.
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
func (runner *Runner) checkout(ctx context.Context, root string, job model.Job, repos []repository, logs *buildLogs) (assignment, tests *string, err error) {
	settings := runner.config.Git
	environment := cloneEnvironment(settings, job)
	if settings.SSH {
		err = retryClone(ctx, logs, repos[0].slug, func() error {
			environment, err = runner.ssh.prepare(ctx, root, repos)
			return err
		})
		if err != nil {
			return nil, nil, err
		}
	}
	assignment, tests = job.BuildConfig.AssignmentCommitHash, job.BuildConfig.TestCommitHash
	for i, repo := range repos {
		// repo is a copy of the entry, so changes have to go to repos[i]. A solution
		// that is the assignment itself needs no second clone.
		if repo.role == solutionRole && repo.slug == repos[0].slug {
			repos[i].directory = repos[0].directory
			continue
		}
		directory := filepath.Join(root, fmt.Sprintf("repo-%d", i))
		repos[i].directory = directory
		err = retryClone(ctx, logs, repo.slug, func() error {
			// A failed attempt may leave a part of the repository.
			if err := os.RemoveAll(directory); err != nil {
				return err
			}
			return clone(ctx, settings.Timeout, root, environment, repo.uri.String(), directory)
		})
		if err != nil {
			return nil, nil, fmt.Errorf("could not clone %s: %w", repo.slug, err)
		}
		// commit points to the variable for the hash of this repository, which is a
		// pointer itself. It stays nil if the core does not need the hash.
		var commit **string
		switch repo.role {
		case assignmentRole:
			commit = &assignment
		case testRole:
			commit = &tests
		}
		if commit != nil && *commit != nil {
			if _, err = git(ctx, directory, nil, nil, "checkout", "--quiet", "--detach", **commit); err != nil {
				return nil, nil, err
			}
			continue
		}
		head, err := git(ctx, directory, nil, nil, "rev-parse", "--verify", "--quiet", "HEAD")
		if exitErr, ok := errors.AsType[*exec.ExitError](err); ok && exitErr.ExitCode() == 1 {
			// An empty repository, for example a new auxiliary one, has no
			// commit. The build runs without its files.
			continue
		}
		if err != nil {
			return nil, nil, err
		}
		if _, err = git(ctx, directory, nil, nil, "reset", "--quiet", "--hard", "HEAD"); err != nil {
			return nil, nil, err
		}
		if commit != nil {
			*commit = &head
		}
	}
	return assignment, tests, nil
}
