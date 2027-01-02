package runner

import (
	"context"
	"encoding/json"
	"errors"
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
	"sync/atomic"
	"testing"
	"testing/synctest"
	"time"

	"github.com/containerd/errdefs"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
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
	// The runner would use the certificates of a remote Docker for the fake daemon as well.
	t.Setenv("DOCKER_CERT_PATH", "")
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
	runner, err := New(t.Context(), config.Config{Name: "agent", Member: "artemis-new", LogLines: 100, LogChars: 1024,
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

// A download may take long as long as it moves on. It ends after some time without progress,
// and in any case after the total time. The agent stops the clock of the build meanwhile,
// which it knows from the progress of the build.
func TestImagePullLimits(t *testing.T) {
	for _, test := range []struct {
		name         string
		stall, total time.Duration
		interval     time.Duration // between two messages of the daemon
		want         string
	}{
		{"no progress", time.Second, time.Hour, time.Hour, "Docker image pull stalled"},
		{"steady progress", 2 * time.Second, 4 * time.Second, 10 * time.Millisecond, "context deadline exceeded"},
	} {
		var progress Progress
		var fetching atomic.Bool
		daemon, runner, job := startDaemon(t, map[string]http.HandlerFunc{
			"GET /images/example:1/json": reply(http.StatusNotFound, `{"message":"No such image"}`),
			"POST /images/create": func(response http.ResponseWriter, request *http.Request) {
				fetching.Store(progress.Fetching.Load())
				for {
					io.WriteString(response, `{"status":"Downloading"}`+"\n")
					response.(http.Flusher).Flush()
					select {
					case <-request.Context().Done():
						return
					case <-time.After(test.interval):
					}
				}
			},
		})
		runner.config.Docker.StallTimeout, runner.config.Docker.PullTimeout = test.stall, test.total
		// Without a working limit the test ends the download itself.
		ctx, cancel := context.WithTimeout(t.Context(), time.Minute)
		outcome := runner.Run(ctx, job, &progress)
		if ctx.Err() != nil || !errors.Is(outcome.Err, ErrImage) || !strings.Contains(outcome.Err.Error(), test.want) || daemon.count(createRequest) != 0 {
			t.Errorf("%s: ended with %v, stopped by the test: %v", test.name, outcome.Err, ctx.Err())
		}
		cancel()
		if !fetching.Load() || progress.Fetching.Load() {
			t.Errorf("%s: fetching was %v during the download and is %v after it", test.name, fetching.Load(), progress.Fetching.Load())
		}
	}
}

// An interrupted attempt can leave its container behind, and the next one needs the same name.
// The container of another agent or program must stay.
func TestLeftoverWithSameNameIsReplaced(t *testing.T) {
	for _, test := range []struct {
		name    string
		labels  map[string]string
		removed int
	}{
		{"container of this agent", map[string]string{agentLabel: "agent"}, 1},
		{"container of another agent", map[string]string{agentLabel: "agent-2"}, 0},
		{"container without the label", nil, 0},
	} {
		existing, err := json.Marshal(map[string]any{"Id": "old", "Name": "/test-sample-42", "Config": map[string]any{"Cmd": []string{"sh", "-c", waitScript}, "Labels": test.labels}})
		if err != nil {
			t.Fatal(err)
		}
		var removed atomic.Bool
		daemon, runner, job := startDaemon(t, map[string]http.HandlerFunc{
			createRequest: func(response http.ResponseWriter, request *http.Request) {
				if removed.Load() {
					reply(http.StatusCreated, `{"Id":"created"}`)(response, request)
				} else {
					reply(http.StatusConflict, `{"message":"name already in use"}`)(response, request)
				}
			},
			"GET /containers/test-sample-42/json": reply(http.StatusOK, string(existing)),
			"DELETE /containers/old": func(http.ResponseWriter, *http.Request) {
				removed.Store(true)
			},
		})
		options, err := containerOptions(runner.config.Docker, job)
		if err != nil {
			t.Fatal(err)
		}
		created, err := runner.create(t.Context(), options)
		if daemon.count("DELETE /containers/old") != test.removed {
			t.Errorf("%s: unexpected requests: %v", test.name, daemon.requests)
		}
		if replaced := test.removed == 1; replaced && (err != nil || created.ID != "created") || !replaced && !errdefs.IsConflict(err) {
			t.Errorf("%s: created %q, %v", test.name, created.ID, err)
		}
	}
}

// Only a test container shows whether Docker or the job is the reason of an error. The fake
// daemon recognizes it by its image.
func TestBrokenDockerIsRecognized(t *testing.T) {
	full := reply(http.StatusInternalServerError, `{"message":"no space left on device"}`)
	created := reply(http.StatusCreated, `{"Id":"created"}`)
	hang := func(_ http.ResponseWriter, request *http.Request) {
		io.Copy(io.Discard, request.Body) // the server only notices a closed connection after that
		<-request.Context().Done()
	}
	for _, test := range []struct {
		name             string
		job, check       http.HandlerFunc // the answers to the creation of both containers
		start, image     http.HandlerFunc // the answers for the start and the test image
		broken, isTested bool
	}{
		{"Docker creates no container", full, full, nil, nil, true, true},
		{"Docker starts no container", created, created, full, nil, true, true},
		{"only this job fails", full, created, nil, nil, false, true},
		{"wrong setting of the exercise", reply(http.StatusBadRequest, `{"message":"minimum memory limit allowed is 6MB"}`), full, nil, nil, false, false},
		{"missing test image", full, full, nil, reply(http.StatusNotFound, `{"message":"no such image"}`), false, false},
	} {
		var checked atomic.Bool
		var progress Progress
		answers := map[string]http.HandlerFunc{
			createRequest: func(response http.ResponseWriter, request *http.Request) {
				body, _ := io.ReadAll(request.Body)
				if strings.Contains(string(body), "probe-image") {
					checked.Store(true)
					if !progress.Fetching.Load() {
						t.Errorf("%s: the check uses up the time of the build", test.name)
					}
					if strings.Contains(string(body), "exercise-network") {
						t.Errorf("%s: the test container uses the network of the job", test.name)
					}
					test.check(response, request)
				} else {
					test.job(response, request)
				}
			},
			"GET /images/probe-image/json": test.image,
			"POST /images/create":          reply(http.StatusInternalServerError, `{"message":"registry does not answer"}`),
		}
		if test.start != nil {
			answers["POST /containers/created/start"] = test.start
		}
		_, runner, job := startDaemon(t, answers)
		runner.config.Docker.ProbeImage = "probe-image"
		job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("exercise-network")}
		outcome := runner.Run(t.Context(), job, &progress)
		if outcome.Err == nil || errors.Is(outcome.Err, ErrDocker) != test.broken || checked.Load() != test.isTested || progress.Fetching.Load() {
			t.Errorf("%s: error %v, test container %v", test.name, outcome.Err, checked.Load())
		}
	}

	_, runner, job := startDaemon(t, map[string]http.HandlerFunc{createRequest: hang})
	runner.config.Docker.ProbeImage = "probe-image"
	ctx, cancel := context.WithTimeout(t.Context(), time.Second)
	defer cancel()
	if err := runner.CheckDocker(ctx); !errors.Is(err, context.DeadlineExceeded) {
		t.Errorf("Docker that does not answer: %v", err)
	}
	ctx, cancel = context.WithCancel(t.Context())
	cancel()
	if err := runner.CheckDocker(ctx); !errors.Is(err, errInconclusive) {
		t.Errorf("canceled check: %v", err)
	}
	// Without the test image nobody knows whether Docker works again.
	_, runner, _ = startDaemon(t, map[string]http.HandlerFunc{
		"GET /images/probe-image/json": reply(http.StatusNotFound, `{"message":"no such image"}`),
		"POST /images/create":          reply(http.StatusInternalServerError, `{"message":"registry does not answer"}`),
	})
	runner.config.Docker.ProbeImage = "probe-image"
	if err := runner.CheckDocker(t.Context()); !errors.Is(err, errInconclusive) {
		t.Errorf("check without the test image: %v", err)
	}
	runner.config.Docker.URI = "tcp://127.0.0.1:1"
	unreachable, err := New(t.Context(), runner.config)
	if err != nil {
		t.Fatal(err)
	}
	defer unreachable.Close()
	if outcome := unreachable.Run(t.Context(), job, &Progress{}); !errors.Is(outcome.Err, ErrDocker) {
		t.Errorf("Docker is down: %v", outcome.Err)
	}
}

// fakeUsage plays the core, which knows the jobs that still run.
type fakeUsage map[string]model.Job

// Processing returns the running jobs.
func (usage fakeUsage) Processing(context.Context) (map[string]model.Job, error) { return usage, nil }

// AnnounceGradlePool has no subscribers in these tests.
func (fakeUsage) AnnounceGradlePool(context.Context, string) error { return nil }

// ImageUsage is not needed to clean up containers.
func (fakeUsage) ImageUsage(context.Context) (map[string]time.Time, error) { return nil, nil }

// The agent may only remove its own containers, and only those whose job has ended. A job of an
// earlier process counts as ended in the first cleanup, even if it is still registered. The fake
// daemon ignores the filter of the request, so the agent has to check the label itself too. The
// container of a Gradle preparation belongs to no job, so even the first cleanup keeps a young one.
func TestContainerCleanup(t *testing.T) {
	old, now := time.Now().Add(-time.Hour).Unix(), time.Now().Unix()
	container := func(name string, created int64, labels map[string]string) map[string]any {
		return map[string]any{"Id": name, "Names": []string{"/test-" + name}, "Created": created, "Labels": labels}
	}
	own := map[string]string{agentLabel: "agent"}
	list, err := json.Marshal([]any{
		container("finished", old, own), container("young", now, own), container("running", old, own), container("crashed", old, own),
		container("foreign", old, map[string]string{agentLabel: "agent-2"}), container("unlabeled", old, nil),
		container(gradle.ContainerName+"young", now, own), container(gradle.ContainerName+"old", old, own),
	})
	if err != nil {
		t.Fatal(err)
	}
	daemon, runner, _ := startDaemon(t, map[string]http.HandlerFunc{
		"GET /containers/json": func(response http.ResponseWriter, request *http.Request) {
			if filters := request.FormValue("filters"); request.FormValue("all") != "1" || !strings.Contains(filters, `"`+agentLabel+`=agent"`) {
				t.Errorf("asked for the wrong containers: %s", request.URL.RawQuery)
			}
			reply(http.StatusOK, string(list))(response, request)
		},
	})
	runner.config.Docker.ContainerExpiry = 5 * time.Minute
	runner.usage = fakeUsage{
		"running": {BuildAgent: model.NewAgent("agent", "artemis-new", "")},
		"crashed": {BuildAgent: model.NewAgent("agent", "artemis-old", "")},
	}
	for _, first := range []bool{false, true} {
		if err := runner.cleanupContainers(t.Context(), first); err != nil {
			t.Fatal(err)
		}
		for name, want := range map[string]bool{"finished": true, "young": first, "running": false, "crashed": first, "foreign": false, "unlabeled": false, gradle.ContainerName + "young": false, gradle.ContainerName + "old": true} {
			if removed := daemon.count("DELETE /containers/"+name) > 0; removed != want {
				t.Errorf("first cleanup %v: removed %s: %v", first, name, removed)
			}
		}
	}
}

type reportingUsage struct {
	fakeUsage
	reports atomic.Int32
}

func (usage *reportingUsage) AnnounceGradlePool(context.Context, string) error {
	usage.reports.Add(1)
	return nil
}

func TestGradleAnnouncementsOutliveStalledDockerCleanup(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		docker := &hangingDocker{path: "/containers/json"}
		connection, err := client.New(client.WithHTTPClient(&http.Client{Transport: docker}))
		if err != nil {
			t.Fatal(err)
		}
		runner := &Runner{docker: connection, config: config.Config{Name: "local", Slots: 1, Docker: config.Docker{ContainerCleanup: time.Hour, PrewarmSize: 1, PrewarmImages: []string{"grader:25"}}}}
		usage := &reportingUsage{}
		stop, err := runner.StartMaintenance(t.Context(), usage, func() bool { return true })
		if err != nil {
			t.Fatal(err)
		}
		defer stop()
		time.Sleep(11 * time.Second)
		if docker.count.Load() != 1 {
			t.Fatal("cleanup has not started")
		}
		before := usage.reports.Load()
		time.Sleep(21 * time.Second)
		if got := usage.reports.Load() - before; got < 4 {
			t.Fatalf("only %d announcements during blocked cleanup", got)
		}
	})
}

// Until the agent has registered, another process with its name can still run. The first cleanup
// would remove the containers of its builds.
func TestFirstCleanupWaitsForRegistration(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		docker := &hangingDocker{path: "/containers/json"}
		connection, err := client.New(client.WithHTTPClient(&http.Client{Transport: docker}))
		if err != nil {
			t.Fatal(err)
		}
		runner := &Runner{docker: connection, config: config.Config{Docker: config.Docker{ContainerCleanup: time.Hour}}}
		var registered atomic.Bool
		stop, err := runner.StartMaintenance(t.Context(), fakeUsage{}, registered.Load)
		if err != nil {
			t.Fatal(err)
		}
		time.Sleep(time.Minute)
		if docker.count.Load() != 0 {
			t.Error("cleanup before the registration")
		}
		registered.Store(true)
		time.Sleep(11 * time.Second)
		if docker.count.Load() != 1 {
			t.Error("no cleanup after the registration")
		}
		stop()
	})
}

// Docker can stop answering during a cleanup of the images. A job that waits for the end of this
// cleanup must still react to its cancellation.
func TestCancelDuringHangingImageCleanup(t *testing.T) {
	hanging := make(chan struct{}, 1)
	daemon, runner, job := startDaemon(t, map[string]http.HandlerFunc{
		"GET /images/example:1/json": reply(http.StatusNotFound, `{"message":"No such image"}`),
		"GET /info": func(_ http.ResponseWriter, request *http.Request) {
			hanging <- struct{}{}
			<-request.Context().Done()
		},
	})
	runner.config.Docker.ImageCleanup = true
	runner.usage = fakeUsage{}
	cleanup, stopCleanup := context.WithCancel(t.Context())
	defer stopCleanup()
	go runner.cleanupImages(cleanup, true)
	<-hanging
	build, cancel := context.WithCancel(t.Context())
	defer cancel()
	ended := make(chan Outcome, 1)
	go func() { ended <- runner.Run(build, job, &Progress{}) }()
	// The job looks for its image a second time right before it waits for the cleanup. The
	// short sleep gives it the time to get there.
	for daemon.count("GET /images/example:1/json") < 2 {
		time.Sleep(10 * time.Millisecond)
	}
	time.Sleep(100 * time.Millisecond)
	cancel()
	select {
	case outcome := <-ended:
		if outcome.Err == nil || daemon.count("GET /info") != 1 {
			t.Fatalf("the job did not wait for the cleanup: %v", outcome.Err)
		}
	case <-time.After(10 * time.Second):
		t.Fatal("the canceled job still waits")
	}
}

// hangingDocker answers all requests except those for one path, which never end by themselves.
type hangingDocker struct {
	path  string
	count atomic.Int32 // the requests for this path
}

// RoundTrip replaces the connection to Docker. Without a network a synctest can skip the time.
func (docker *hangingDocker) RoundTrip(request *http.Request) (*http.Response, error) {
	if strings.HasSuffix(request.URL.Path, docker.path) {
		docker.count.Add(1)
		<-request.Context().Done()
		return nil, request.Context().Err()
	}
	return &http.Response{StatusCode: http.StatusOK, Header: http.Header{"Content-Type": {"application/json"}}, Body: io.NopCloser(strings.NewReader("[]")), Request: request}, nil
}

// Without a limit the first hanging request would be the last one of the maintenance. The checks
// of the disk space and the scheduled cleanups use different requests.
func TestHangingImageCleanupEnds(t *testing.T) {
	for _, settings := range []struct {
		path      string
		diskCheck time.Duration
		schedule  string
	}{
		{"/info", time.Minute, "0 0 0 1 1 *"},
		{"/images/json", 1000 * time.Hour, "0 * * * * *"},
	} {
		synctest.Test(t, func(t *testing.T) {
			docker := &hangingDocker{path: settings.path}
			connection, err := client.New(client.WithHTTPClient(&http.Client{Transport: docker}))
			if err != nil {
				t.Fatal(err)
			}
			runner := &Runner{docker: connection, cleanupSlot: make(chan struct{}, 1), config: config.Config{Docker: config.Docker{ImageCleanup: true, DiskCheck: settings.diskCheck, CleanupSchedule: settings.schedule, ContainerCleanup: time.Hour}}}
			stop, err := runner.StartMaintenance(t.Context(), fakeUsage{}, func() bool { return true })
			if err != nil {
				t.Fatal(err)
			}
			time.Sleep(time.Hour)
			if attempts := docker.count.Load(); attempts < 5 {
				t.Errorf("only %d requests for %s in one hour", attempts, settings.path)
			}
			stop()
		})
	}
}

// Git must not look for an identity on the machine of the agent. It writes the one it uses into
// the log of the clone.
func TestCheckoutUsesFixedIdentity(t *testing.T) {
	_, runner, job := startDaemon(t, nil)
	repos, err := repositories(runner.config.Git.URL, job)
	if err != nil {
		t.Fatal(err)
	}
	root := t.TempDir()
	if _, _, err = runner.checkout(t.Context(), root, job, repos, &buildLogs{limit: 10, width: 200}); err != nil {
		t.Fatal(err)
	}
	history, err := os.ReadFile(filepath.Join(root, "repo-0", ".git", "logs", "HEAD"))
	if err != nil || !strings.Contains(string(history), " Artemis <artemis@localhost> ") {
		t.Fatalf("unexpected identity: %q, %v", history, err)
	}
}
