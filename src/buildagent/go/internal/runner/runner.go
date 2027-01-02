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

// Runner executes jobs with Docker and cleans up old containers and images. Several
// builds use the same Runner at the same time.
type Runner struct {
	pool          gradlePool
	config        config.Config
	jobsDirectory string    // Directory with one folder per running job.
	firstJob      sync.Once // removes the folders of an earlier process
	docker        *client.Client
	ssh           *sshIdentity  // nil if the agent clones over HTTP
	pullSlot      chan struct{} // holds one value while an image is pulled, see ensureImage
	cleanupSlot   chan struct{} // holds one value while images are removed, see cleanupImages
	usage         Usage         // set by StartMaintenance
	gradle        *gradle.Cache // the prepared Gradle states of the exercises
}

// These errors do not count as failures of the agent, because an exercise with a wrong
// setting usually causes them.
var (
	ErrNetwork = errors.New("container network is not allowed")
	ErrImage   = errors.New("could not pull Docker image")
)

// ErrDocker means that Docker could not start the container of a job, and no test container
// either. The build script has not run, so another agent can still build the job.
var ErrDocker = errors.New("Docker cannot start containers")

// errInconclusive means that a check could not find out whether Docker works.
var errInconclusive = errors.New("Docker check is inconclusive")

// Progress tells the agent what a build does. The build writes it while the agent
// reads it, so the values are atomic.
type Progress struct {
	Fetching  atomic.Bool            // the image is being checked or pulled, or a test container checks Docker
	Container atomic.Pointer[string] // the ID of the running container, or nil
}

// Outcome is the end of a build. Err is nil if the build script ran and its reports
// were read. Failed tests and a script with an error code are no error.
type Outcome struct {
	Result model.BuildResult
	Logs   []model.Log
	Err    error
}

// New creates the directory for the jobs, the SSH key if it is needed, and the client
// for Docker. It does not check whether Docker answers.
func New(ctx context.Context, settings config.Config) (*Runner, error) {
	runner := &Runner{config: settings, jobsDirectory: filepath.Join(settings.Git.CheckoutPath, settings.Name), pullSlot: make(chan struct{}, 1), cleanupSlot: make(chan struct{}, 1)}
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
	runner.gradle = gradle.New(runner.gradleSettings())
	return runner, nil
}

// Close discards idle containers and stops preparation before disconnecting Docker.
func (runner *Runner) Close() error {
	runner.DrainGradle()
	runner.pool.tasks.Wait()
	runner.gradle.Close()
	return runner.docker.Close()
}

// PublicKey returns the SSH key that LocalVC has to accept, or nil without SSH.
func (runner *Runner) PublicKey() *string {
	if runner.ssh == nil {
		return nil
	}
	return &runner.ssh.publicKey
}

// Version returns the version of the Docker daemon, or an error if it does not answer.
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

// ObservedAddress asks the core for the address from which this agent reaches it. That
// can be the address of a proxy or gateway, which the agent does not know.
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

// Active tells whether a build still makes progress: it is fetching its image, or its
// container is running.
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

// Run executes a job and adds the build log to its result. The outcome is a named
// result, so the function fills it and returns it at the end.
func (runner *Runner) Run(ctx context.Context, job model.Job, progress *Progress) (outcome Outcome) {
	if runner.config.Docker.PrewarmSize > 0 {
		runner.pool.mutex.Lock()
		if runner.pool.cancel != nil {
			runner.pool.cancel()
		}
		runner.pool.mutex.Unlock()
	}
	logs := &buildLogs{limit: runner.config.LogLines, width: runner.config.LogChars}
	start := time.Now()
	logs.stage("Start Build Job %s using Docker", job.ID)
	outcome.Result, outcome.Err = runner.run(ctx, job, progress, logs)
	if outcome.Err == nil {
		logs.line("Building and testing submission for repository %s and commit hash %s took %s for build job %s", job.RepositoryInfo.RepositoryName,
			model.Value(outcome.Result.AssignmentRepoCommitHash), time.Since(start).Round(time.Millisecond), job.ID)
	} else if ctx.Err() == nil && errors.Is(outcome.Err, errCopy) {
		// The sentence of the Java agent. The technical reason is in the log of the agent.
		logs.line("Build failed due to a temporary infrastructure issue while preparing the build environment. This is not caused by your code. Please try rerunning your build.")
	} else if ctx.Err() == nil {
		logs.line("Error while executing build job %s: %v", job.ID, outcome.Err)
	}
	outcome.Logs = logs.entries
	outcome.Result.BuildLogEntries = outcome.Logs
	outcome.Result.HasLogs = len(outcome.Logs) > 0
	return outcome
}

// run checks the job, clones its repositories, starts a container, runs the build
// script in it and reads the reports. The deferred functions remove the checkouts and
// the container however the build ends.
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
	if client.IsErrConnectionFailed(err) {
		return result, runner.diagnose(ctx, progress, err)
	}
	if err != nil {
		return result, fmt.Errorf("%w: %s (%v)", ErrImage, options.Config.Image, err)
	}

	key := runner.gradleKey(ctx, options, job, repos, logs)
	var id string
	var claimed spare
	if runner.config.Docker.PrewarmSize > 0 {
		claimed = runner.claimGradle(job, options, repos, key)
		id = claimed.id
		defer runner.pool.release(id)
		if id != "" {
			if err = runner.adopt(ctx, id, options); err != nil {
				runner.remove(id)
				if ctx.Err() != nil {
					return result, ctx.Err()
				}
				slog.Warn("Gradle spare unavailable, starting a fresh container", "job", job.ID, "error", err)
				id = ""
			}
		}
	}
	warm := id != ""
	var scriptEnv []string
	if warm {
		// A spare starts without a job. Supply the same SCRIPT as a cold
		// container to both the setup command and the grading process.
		scriptEnv = []string{"SCRIPT=" + job.BuildConfig.BuildScript}
		logs.line("Using a prewarmed Gradle container")
		if claimed.target.key != "" {
			logs.line("Gradle preparation restored %s", key[:16])
		}
	} else {
		created, err := runner.gradle.CreateContainer(ctx, key, options, runner.create, logs.line)
		if err != nil {
			return result, runner.diagnose(ctx, progress, err)
		}
		id = created.ID
	}
	complete := false
	defer func() {
		if complete && ctx.Err() == nil {
			runner.stop(id)
		} else {
			runner.remove(id)
		}
		progress.Container.Store(nil)
	}()
	if !warm {
		if _, err = runner.docker.ContainerStart(ctx, id, client.ContainerStartOptions{}); err != nil {
			return result, runner.diagnose(ctx, progress, err)
		}
	}
	progress.Container.Store(&id)
	logs.stage("Started Docker execution")
	logs.stage("Populating build environment with repositories and build script")
	if err = runner.populate(ctx, id, job.ID, repos, key != "", logs, scriptEnv); err != nil {
		return result, err
	}
	logs.stage("Executing build script for build job %s", job.ID)
	if warm && tuneLegacyScript(job.BuildConfig) {
		scriptEnv = append(scriptEnv, "JAVA_TOOL_OPTIONS="+tunedJVMOptions)
	}
	exitCode, err := runner.exec(ctx, id, logs, scriptEnv, "bash", "/var/tmp/script.sh")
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

// diagnose finds out whether Docker or the job is the reason that a container did not start.
// Docker also reports an internal error for some wrong settings of an exercise, for example a
// far too low memory limit. Only a test container shows the difference. The check does not use
// up the time of the build.
func (runner *Runner) diagnose(ctx context.Context, progress *Progress, err error) error {
	if ctx.Err() != nil || !dockerFault(err) {
		return err
	}
	progress.Fetching.Store(true)
	defer progress.Fetching.Store(false)
	check := runner.CheckDocker(ctx)
	if errors.Is(check, errInconclusive) {
		slog.Warn("cannot tell whether Docker or the job is broken", "error", check)
	} else if check != nil {
		return fmt.Errorf("%w: %w", ErrDocker, err)
	}
	return err
}

// dockerFault tells whether an error can come from a broken Docker. Docker reports wrong
// requests, missing objects and taken names with other errors.
func dockerFault(err error) bool {
	return client.IsErrConnectionFailed(err) || errdefs.IsInternal(err) || errdefs.IsUnavailable(err)
}

// buildLogs collects the build log that users see. It is an io.Writer, so the output of
// a container can be copied to it.
type buildLogs struct {
	entries []model.Log
	limit   int // the most entries, later ones are dropped
	width   int // the most characters of an entry
}

// stage adds a line that marks a step of the build. The format of the marks is the one
// of the Java agent.
func (logs *buildLogs) stage(format string, args ...any) {
	logs.line("~~~~~~~~~~~~~~~~~~~~ "+format+" ~~~~~~~~~~~~~~~~~~~~", args...)
}

// line adds a formatted line. The placeholders are the ones of fmt.Printf.
func (logs *buildLogs) line(format string, args ...any) {
	logs.append(time.Now().UTC(), fmt.Sprintf(format, args...)+"\n")
}

// append adds an entry and shortens it if it is too long.
func (logs *buildLogs) append(now time.Time, text string) {
	if len(logs.entries) >= logs.limit {
		return
	}
	if clipped := truncate(text, logs.width); len(clipped) < len(text) {
		text = clipped + "\n"
	}
	logs.entries = append(logs.entries, model.Log{Time: now, Log: text})
}

// Write adds the output of the build script, one entry per line. It reports the whole
// frame as written even if lines are dropped, because the copy would stop otherwise.
//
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

// truncate returns the start of a text that has at most limit characters.
//
// Java limits are expressed in UTF-16 code units. A character above 0xffff takes two of
// them. The first check is enough for most texts: a text never has more code units than
// bytes, which len counts.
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
