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
	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

type Runner struct {
	c       config.Config
	jobs    string // Directory with one folder per running job.
	first   sync.Once
	docker  *client.Client
	ssh     *sshIdentity
	pull    chan struct{}
	usage   Usage
	gradle  *gradle.Cache
	cleanMu sync.Mutex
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

func New(ctx context.Context, c config.Config) (*Runner, error) {
	r := &Runner{c: c, jobs: filepath.Join(c.Git.Path, c.Name), pull: make(chan struct{}, 1)}
	if err := os.MkdirAll(r.jobs, 0700); err != nil {
		return nil, err
	}
	if c.Git.SSH {
		id, err := makeIdentity(ctx, c.Git)
		if err != nil {
			return nil, err
		}
		r.ssh = id
	}
	docker, err := client.New(client.WithHost(c.Docker.URI), client.WithTLSClientConfigFromEnv())
	if err != nil {
		return nil, err
	}
	r.docker = docker
	r.gradle = gradle.New(r.gradleSettings())
	return r, nil
}

func (r *Runner) Close() error {
	r.gradle.Close()
	return r.docker.Close()
}

func (r *Runner) PublicKey() *string {
	if r.ssh == nil {
		return nil
	}
	return &r.ssh.public
}

func (r *Runner) Version(ctx context.Context) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 10*time.Second)
	defer cancel()
	v, err := r.docker.ServerVersion(ctx, client.ServerVersionOptions{})
	return v.Version, err
}

// OperatingSystem asks the Docker daemon for the system of its host. Unlike the
// files of the agent, this is also correct if the agent runs in a container.
// The result is empty if the daemon does not name a system.
func (r *Runner) OperatingSystem(ctx context.Context) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	info, err := r.docker.Info(ctx, client.InfoOptions{})
	if err != nil || info.Info.OperatingSystem == "" {
		return "", err
	}
	return info.Info.OperatingSystem + " (Linux " + info.Info.KernelVersion + ")", nil
}

func (r *Runner) ObservedAddress(ctx context.Context) (string, error) {
	var data struct{ Address string }
	uri := r.c.Git.URL.ResolveReference(&url.URL{Path: "/api/localvc/public/observed-client-address"})
	if err := getPublic(ctx, uri, &data); err != nil {
		return "", err
	}
	if net.ParseIP(data.Address) == nil {
		return "", errors.New("invalid observed address")
	}
	return data.Address, nil
}

func (r *Runner) Active(ctx context.Context, progress *Progress) bool {
	if progress.Fetching.Load() {
		return true
	}
	id := progress.Container.Load()
	if id == nil {
		return false
	}
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	info, err := r.docker.ContainerInspect(ctx, *id, client.ContainerInspectOptions{})
	if err != nil {
		// A Docker outage is not evidence that the container vanished.
		return !errdefs.IsNotFound(err)
	}
	return info.Container.State != nil && info.Container.State.Running
}

func (r *Runner) Run(ctx context.Context, j model.Job, progress *Progress) (out Outcome) {
	logs := &buildLogs{limit: r.c.LogLines, width: r.c.LogChars}
	start := time.Now()
	logs.stage("Start Build Job %s using Docker", j.ID)
	out.Result, out.Err = r.run(ctx, j, progress, logs)
	if out.Err == nil {
		logs.line("Building and testing submission for repository %s and commit hash %s took %s for build job %s", j.RepositoryInfo.RepositoryName,
			model.Value(out.Result.AssignmentRepoCommitHash), time.Since(start).Round(time.Millisecond), j.ID)
	} else if ctx.Err() == nil {
		logs.line("Error while executing build job %s: %v", j.ID, out.Err)
	}
	out.Logs = logs.entries
	out.Result.BuildLogEntries = out.Logs
	out.Result.HasLogs = len(out.Logs) > 0
	return out
}

func (r *Runner) run(ctx context.Context, j model.Job, progress *Progress, logs *buildLogs) (model.BuildResult, error) {
	var result model.BuildResult
	repos, err := repositories(r.c.Git.URL, j)
	if err != nil {
		return result, err
	}
	opts, err := containerOptions(r.c.Docker, j)
	if err != nil {
		return result, err
	}
	r.first.Do(func() {
		// A killed process leaves its checkouts behind. The agent has
		// registered its name before the first job, so they belong to no other
		// process that still runs.
		if err := errors.Join(os.RemoveAll(r.jobs), os.MkdirAll(r.jobs, 0700)); err != nil {
			slog.Warn("old checkouts not removed", "directory", r.jobs, "error", err)
		}
	})
	root, err := os.MkdirTemp(r.jobs, "job-"+j.ID+"-")
	if err != nil {
		return result, err
	}
	defer func() {
		if err := os.RemoveAll(root); err != nil {
			slog.Warn("job directory removal failed", "job", j.ID, "error", err)
		}
	}()
	root, err = filepath.Abs(root)
	if err != nil {
		return result, err
	}
	assignment, tests, err := r.checkout(ctx, root, j, repos, logs)
	if err != nil {
		return result, err
	}
	progress.Fetching.Store(true)
	err = r.ensureImage(ctx, opts.Config.Image, logs)
	progress.Fetching.Store(false)
	if err != nil {
		return result, fmt.Errorf("%w: %s (%v)", ErrImage, opts.Config.Image, err)
	}

	created, err := r.createPrepared(ctx, opts, j, repos, logs)
	if err != nil {
		return result, err
	}
	id := created.ID
	complete := false
	defer func() {
		if complete && ctx.Err() == nil {
			r.stop(id)
		} else {
			r.remove(id)
		}
		progress.Container.Store(nil)
	}()
	if _, err = r.docker.ContainerStart(ctx, id, client.ContainerStartOptions{}); err != nil {
		return result, err
	}
	progress.Container.Store(&id)
	logs.stage("Started Docker execution")
	logs.stage("Populating build environment with repositories and build script")
	if err = r.populate(ctx, id, repos, logs); err != nil {
		return result, err
	}
	logs.stage("Executing build script for build job %s", j.ID)
	code, err := r.exec(ctx, id, logs, "bash", "/var/tmp/script.sh")
	if err != nil {
		return result, err
	}
	completed := time.Now().UTC()
	logs.stage("Finished executing build script for build job %s", j.ID)
	result = model.BuildResult{
		AssignmentRepoBranchName: j.BuildConfig.Branch, AssignmentRepoCommitHash: assignment, TestsRepoCommitHash: tests,
		BuildRunDate: completed, BuildScriptExitCode: &code, Jobs: []model.Tests{{FailedTests: []model.Test{}, SuccessfulTests: []model.Test{}}},
		StaticCodeAnalysisReports: []model.Report{},
	}
	if err = r.collect(ctx, id, j.BuildConfig.ResultPaths, &result, logs); err != nil {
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

func (l *buildLogs) stage(format string, args ...any) {
	l.line("~~~~~~~~~~~~~~~~~~~~ "+format+" ~~~~~~~~~~~~~~~~~~~~", args...)
}
func (l *buildLogs) line(format string, args ...any) {
	l.append(time.Now().UTC(), fmt.Sprintf(format, args...)+"\n")
}
func (l *buildLogs) append(now time.Time, s string) {
	if len(l.entries) >= l.limit {
		return
	}
	if clipped := truncate(s, l.width); len(clipped) < len(s) {
		s = clipped + "\n"
	}
	l.entries = append(l.entries, model.Log{Time: now, Log: s})
}

// Docker frames may hold multiple lines or just a fraction of a line.
// Match BuildJobContainerService.splitBehindNewLines and retain delimiters.
func (l *buildLogs) Write(frame []byte) (int, error) {
	now := time.Now().UTC()
	if len(l.entries) >= l.limit {
		return len(frame), nil
	}
	s := strings.ToValidUTF8(string(frame), "�")
	for len(s) > 0 && len(l.entries) < l.limit {
		end := strings.IndexAny(s, "\n\r\v\f\u0085\u2028\u2029")
		if end < 0 {
			l.append(now, s)
			break
		}
		_, width := utf8.DecodeRuneInString(s[end:])
		end += width
		l.append(now, s[:end])
		s = s[end:]
	}
	return len(frame), nil
}

// Java limits are expressed in UTF-16 code units.
func truncate(s string, limit int) string {
	if len(s) <= limit {
		return s
	}
	for i, r := range s {
		limit--
		if r > 0xffff {
			limit--
		}
		if limit < 0 {
			return s[:i]
		}
	}
	return s
}
