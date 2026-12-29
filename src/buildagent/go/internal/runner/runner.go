// Package runner prepares a job, executes its script in a fresh Docker
// container, and decodes the reports. Student code never runs in the agent.
package runner

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"time"
	"unicode/utf8"

	"github.com/containerd/errdefs"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

type Runner struct {
	config        config.Config
	jobsDirectory string // Directory with one folder per running job.
	firstJob      sync.Once
	docker        *client.Client
	ssh           *sshIdentity
	pullSlot      chan struct{}
	usage         Usage
	cleanupMutex  sync.Mutex
}

var (
	ErrNetwork = errors.New("container network is not allowed")
	ErrImage   = errors.New("could not pull Docker image")
)

type Progress struct {
	Fetching  atomic.Bool
	Container atomic.Pointer[string]
}

type Outcome struct {
	Result model.BuildResult
	Logs   []model.Log
	Err    error
}

func New(ctx context.Context, settings config.Config) (*Runner, error) {
	runner := &Runner{config: settings, jobsDirectory: filepath.Join(settings.Git.CheckoutPath, settings.Name), pullSlot: make(chan struct{}, 1)}
	if err := os.MkdirAll(runner.jobsDirectory, 0700); err != nil {
		return nil, err
	}
	if settings.Git.SSH {
		identity, err := makeIdentity(ctx, settings.Git)
		if err != nil {
			return nil, err
		}
		runner.ssh = identity
	}
	docker, err := client.New(client.WithHost(settings.Docker.URI), client.WithTLSClientConfigFromEnv())
	if err != nil {
		return nil, err
	}
	runner.docker = docker
	return runner, nil
}

func (runner *Runner) Close() error { return runner.docker.Close() }

func (runner *Runner) PublicKey() *string {
	if runner.ssh == nil {
		return nil
	}
	return &runner.ssh.publicKey
}

func (runner *Runner) Version(ctx context.Context) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 10*time.Second)
	defer cancel()
	version, err := runner.docker.ServerVersion(ctx, client.ServerVersionOptions{})
	return version.Version, err
}

// OperatingSystem asks the Docker daemon for the system of its host. Unlike the
// files of the agent, this is also correct if the agent runs in a container.
// The result is empty if the daemon does not name a system.
func (runner *Runner) OperatingSystem(ctx context.Context) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	info, err := runner.docker.Info(ctx, client.InfoOptions{})
	if err != nil || info.Info.OperatingSystem == "" {
		return "", err
	}
	return info.Info.OperatingSystem + " (Linux " + info.Info.KernelVersion + ")", nil
}

func (runner *Runner) ObservedAddress(ctx context.Context) (string, error) {
	var reply struct{ Address string }
	uri := runner.config.Git.URL.ResolveReference(&url.URL{Path: "/api/localvc/public/observed-client-address"})
	if err := getPublic(ctx, uri, &reply); err != nil {
		return "", err
	}
	if net.ParseIP(reply.Address) == nil {
		return "", errors.New("invalid observed address")
	}
	return reply.Address, nil
}

func (runner *Runner) Active(ctx context.Context, progress *Progress) bool {
	if progress.Fetching.Load() {
		return true
	}
	id := progress.Container.Load()
	if id == nil {
		return false
	}
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	info, err := runner.docker.ContainerInspect(ctx, *id, client.ContainerInspectOptions{})
	if err != nil {
		// A Docker outage is not evidence that the container vanished.
		return !errdefs.IsNotFound(err)
	}
	return info.Container.State != nil && info.Container.State.Running
}

func (runner *Runner) Run(ctx context.Context, job model.Job, progress *Progress) (outcome Outcome) {
	logs := &buildLogs{limit: runner.config.LogLines, width: runner.config.LogChars}
	start := time.Now()
	logs.stage("Start Build Job %s using Docker", job.ID)
	outcome.Result, outcome.Err = runner.run(ctx, job, progress, logs)
	if outcome.Err == nil {
		logs.line("Building and testing submission for repository %s and commit hash %s took %s for build job %s", job.RepositoryInfo.RepositoryName,
			model.Value(outcome.Result.AssignmentRepoCommitHash), time.Since(start).Round(time.Millisecond), job.ID)
	} else if ctx.Err() == nil {
		logs.line("Error while executing build job %s: %v", job.ID, outcome.Err)
	}
	outcome.Logs = logs.entries
	outcome.Result.BuildLogEntries = outcome.Logs
	outcome.Result.HasLogs = len(outcome.Logs) > 0
	return outcome
}

func (runner *Runner) run(ctx context.Context, job model.Job, progress *Progress, logs *buildLogs) (model.BuildResult, error) {
	var result model.BuildResult
	repos, err := repositories(runner.config.Git.URL, job)
	if err != nil {
		return result, err
	}
	options, err := containerOptions(runner.config.Docker, job)
	if err != nil {
		return result, err
	}
	runner.firstJob.Do(func() {
		// A killed process leaves its checkouts behind. The agent has
		// registered its name before the first job, so they belong to no other
		// process that still runs.
		if err := errors.Join(os.RemoveAll(runner.jobsDirectory), os.MkdirAll(runner.jobsDirectory, 0700)); err != nil {
			slog.Warn("old checkouts not removed", "directory", runner.jobsDirectory, "error", err)
		}
	})
	root, err := os.MkdirTemp(runner.jobsDirectory, "job-"+job.ID+"-")
	if err != nil {
		return result, err
	}
	defer func() {
		if err := os.RemoveAll(root); err != nil {
			slog.Warn("job directory removal failed", "job", job.ID, "error", err)
		}
	}()
	root, err = filepath.Abs(root)
	if err != nil {
		return result, err
	}
	assignment, tests, err := runner.checkout(ctx, root, job, repos, logs)
	if err != nil {
		return result, err
	}
	progress.Fetching.Store(true)
	err = runner.ensureImage(ctx, options.Config.Image, logs)
	progress.Fetching.Store(false)
	if err != nil {
		return result, fmt.Errorf("%w: %s (%v)", ErrImage, options.Config.Image, err)
	}

	created, err := runner.create(ctx, options, job)
	if err != nil {
		return result, err
	}
	id := created.ID
	complete := false
	defer func() {
		if complete && ctx.Err() == nil {
			runner.stop(id)
		} else {
			runner.remove(id)
		}
		progress.Container.Store(nil)
	}()
	if _, err = runner.docker.ContainerStart(ctx, id, client.ContainerStartOptions{}); err != nil {
		return result, err
	}
	progress.Container.Store(&id)
	logs.stage("Started Docker execution")
	logs.stage("Populating build environment with repositories and build script")
	if err = runner.populate(ctx, id, repos, logs); err != nil {
		return result, err
	}
	logs.stage("Executing build script for build job %s", job.ID)
	exitCode, err := runner.exec(ctx, id, logs, "bash", "/var/tmp/script.sh")
	if err != nil {
		return result, err
	}
	completed := time.Now().UTC()
	logs.stage("Finished executing build script for build job %s", job.ID)
	result = model.BuildResult{
		AssignmentRepoBranchName: job.BuildConfig.Branch, AssignmentRepoCommitHash: assignment, TestsRepoCommitHash: tests,
		BuildRunDate: completed, BuildScriptExitCode: &exitCode, Jobs: []model.Tests{{FailedTests: []model.Test{}, SuccessfulTests: []model.Test{}}},
		StaticCodeAnalysisReports: []model.Report{},
	}
	if err = runner.collect(ctx, id, job.BuildConfig.ResultPaths, &result, logs); err != nil {
		return result, err
	}
	// The Java agent sends this historical flag when failures were found.
	// Core calculates the score and buildFailed from the actual reports.
	complete = true
	result.IsBuildSuccessful = len(result.Jobs[0].FailedTests) > 0
	return result, nil
}

type buildLogs struct {
	entries      []model.Log
	limit, width int
}

func (logs *buildLogs) stage(format string, args ...any) {
	logs.line("~~~~~~~~~~~~~~~~~~~~ "+format+" ~~~~~~~~~~~~~~~~~~~~", args...)
}
func (logs *buildLogs) line(format string, args ...any) {
	logs.append(time.Now().UTC(), fmt.Sprintf(format, args...)+"\n")
}
func (logs *buildLogs) append(now time.Time, text string) {
	if len(logs.entries) >= logs.limit {
		return
	}
	if clipped := truncate(text, logs.width); len(clipped) < len(text) {
		text = clipped + "\n"
	}
	logs.entries = append(logs.entries, model.Log{Time: now, Log: text})
}

// Docker frames may hold multiple lines or just a fraction of a line.
// Match BuildJobContainerService.splitBehindNewLines and retain delimiters.
func (logs *buildLogs) Write(frame []byte) (int, error) {
	now := time.Now().UTC()
	if len(logs.entries) >= logs.limit {
		return len(frame), nil
	}
	text := strings.ToValidUTF8(string(frame), "�")
	for len(text) > 0 && len(logs.entries) < logs.limit {
		end := strings.IndexAny(text, "\n\r\v\f\u0085\u2028\u2029")
		if end < 0 {
			logs.append(now, text)
			break
		}
		_, width := utf8.DecodeRuneInString(text[end:])
		end += width
		logs.append(now, text[:end])
		text = text[end:]
	}
	return len(frame), nil
}

// Java limits are expressed in UTF-16 code units.
func truncate(text string, limit int) string {
	if len(text) <= limit {
		return text
	}
	for i, character := range text {
		limit--
		if character > 0xffff {
			limit--
		}
		if limit < 0 {
			return text[:i]
		}
	}
	return text
}
