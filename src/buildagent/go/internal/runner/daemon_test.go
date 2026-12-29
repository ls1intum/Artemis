package runner

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime/debug"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// These tests check how the agent reacts to answers that a real Docker daemon rarely gives.

// fakeDaemon plays the Docker daemon and LocalVC. The answers of a test have the method and
// the path without the API version as their key. All other requests get an empty object.
type fakeDaemon struct {
	answers  map[string]http.HandlerFunc
	files    http.Handler // the repositories
	mutex    sync.Mutex
	requests []string // the keys of all requests so far
}

// apiVersion is the start of the path of most requests.
var apiVersion = regexp.MustCompile(`^/v[0-9.]+/`)

// ServeHTTP records the request and answers it.
func (daemon *fakeDaemon) ServeHTTP(response http.ResponseWriter, request *http.Request) {
	if strings.HasPrefix(request.URL.Path, "/git/") {
		daemon.files.ServeHTTP(response, request)
		return
	}
	key := request.Method + " " + apiVersion.ReplaceAllString(request.URL.Path, "/")
	daemon.mutex.Lock()
	daemon.requests = append(daemon.requests, key)
	daemon.mutex.Unlock()
	if answer := daemon.answers[key]; answer != nil {
		answer(response, request)
		return
	}
	reply(http.StatusOK, "{}")(response, request)
}

// count returns how often the agent has sent a request.
func (daemon *fakeDaemon) count(key string) int {
	daemon.mutex.Lock()
	defer daemon.mutex.Unlock()
	number := 0
	for _, request := range daemon.requests {
		if request == key {
			number++
		}
	}
	return number
}

// reply reads the whole request and always gives the same answer.
func reply(status int, body string) http.HandlerFunc {
	return func(response http.ResponseWriter, request *http.Request) {
		io.Copy(io.Discard, request.Body)
		response.Header().Set("Content-Type", "application/json")
		response.WriteHeader(status)
		io.WriteString(response, body)
	}
}

// startDaemon returns a daemon with the given answers, a runner that uses it and a job whose
// repository the runner can clone.
func startDaemon(t *testing.T, answers map[string]http.HandlerFunc) (*fakeDaemon, *Runner, model.Job) {
	t.Helper()
	root := t.TempDir()
	// Git can also clone static files if update-server-info has listed them.
	for _, args := range [][]string{
		{"init", "--quiet", "-b", "main", "work"},
		{"-C", "work", "commit", "--quiet", "--allow-empty", "-m", "first"},
		{"clone", "--quiet", "--bare", "work", "git/P/p-sub.git"},
		{"-C", "git/P/p-sub.git", "update-server-info"},
	} {
		command := exec.Command("git", args...)
		command.Dir = root
		command.Env = append(os.Environ(), "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1", "GIT_AUTHOR_NAME=Fixture", "GIT_AUTHOR_EMAIL=test@example.org", "GIT_COMMITTER_NAME=Fixture", "GIT_COMMITTER_EMAIL=test@example.org")
		if output, err := command.CombinedOutput(); err != nil {
			t.Fatalf("git %v: %v: %s", args, err, output)
		}
	}
	daemon := &fakeDaemon{answers: answers, files: http.FileServer(http.Dir(root))}
	server := httptest.NewServer(daemon)
	t.Cleanup(server.Close)
	origin, _ := url.Parse(server.URL)
	runner, err := New(t.Context(), config.Config{Name: "agent", LogLines: 100, LogChars: 1024,
		Git:    config.Git{URL: origin, CheckoutPath: filepath.Join(root, "jobs"), Timeout: 10 * time.Second},
		Docker: config.Docker{URI: "tcp://" + origin.Host, Prefix: "test-", Architecture: "amd64", PullTimeout: time.Minute, StallTimeout: time.Minute}})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { runner.Close() })
	job := exampleJob()
	job.RepositoryInfo.TestRepositoryURI = nil
	return daemon, runner, job
}

// The requests of a build that several tests look at.
const (
	createRequest = "POST /containers/create"
	copyRequest   = "PUT /containers/created/archive"
	removeRequest = "DELETE /containers/created"
)

// panicContext panics as soon as the given function asks whether the build has to stop.
type panicContext struct {
	context.Context
	function string
}

// Err looks for the function in the stack, because other code also calls it.
func (ctx panicContext) Err() error {
	if strings.Contains(string(debug.Stack()), "/runner."+ctx.function+"(") {
		panic("bug in " + ctx.function)
	}
	return ctx.Context.Err()
}

// A panic must neither end the process nor leave the container or the checkouts behind. The
// first function runs in the goroutine that writes the repositories. The second one runs in
// the goroutine of the build, where the agent recovers as this test does.
func TestCleanupAfterPanic(t *testing.T) {
	for _, function := range []string{"writeRepositories", "retryCopy"} {
		daemon, runner, job := startDaemon(t, map[string]http.HandlerFunc{
			createRequest: reply(http.StatusCreated, `{"Id":"created"}`),
			copyRequest:   reply(http.StatusInternalServerError, `{"message":"copy failed"}`),
		})
		var outcome Outcome
		var reason any
		func() {
			defer func() { reason = recover() }()
			outcome = runner.Run(panicContext{t.Context(), function}, job, &Progress{})
		}()
		if function == "writeRepositories" && (reason != nil || outcome.Err == nil || !strings.Contains(outcome.Err.Error(), "panic: bug in writeRepositories")) {
			t.Errorf("the panic did not become an error: %v, %v", reason, outcome.Err)
		}
		if function == "retryCopy" && reason == nil {
			t.Error("the build did not panic")
		}
		if daemon.count(removeRequest) != 1 {
			t.Errorf("%s: the container is left behind", function)
		}
		if checkouts, err := os.ReadDir(runner.jobsDirectory); err != nil || len(checkouts) != 0 {
			t.Errorf("%s: %d checkouts are left behind: %v", function, len(checkouts), err)
		}
	}
}

// The build log must tell students that they can simply try again, without the technical
// reason. The agent gets the reason for its own log.
func TestMessageAfterFailedCopy(t *testing.T) {
	daemon, runner, job := startDaemon(t, map[string]http.HandlerFunc{
		createRequest: reply(http.StatusCreated, `{"Id":"created"}`),
		copyRequest:   reply(http.StatusInternalServerError, `{"message":"no space left on device"}`),
	})
	outcome := runner.Run(t.Context(), job, &Progress{})
	if daemon.count(copyRequest) != 3 || daemon.count(removeRequest) != 1 {
		t.Fatalf("unexpected requests: %v", daemon.requests)
	}
	if outcome.Err == nil || !strings.Contains(outcome.Err.Error(), "no space left on device") {
		t.Fatalf("the reason is lost: %v", outcome.Err)
	}
	var lines strings.Builder
	for _, entry := range outcome.Logs {
		lines.WriteString(entry.Log)
	}
	const message = "Build failed due to a temporary infrastructure issue while preparing the build environment. This is not caused by your code. Please try rerunning your build.\n"
	if text := lines.String(); !strings.HasSuffix(text, message) || strings.Contains(text, "no space left") || strings.Contains(text, "Error while executing") {
		t.Fatalf("wrong build log:\n%s", text)
	}
}
