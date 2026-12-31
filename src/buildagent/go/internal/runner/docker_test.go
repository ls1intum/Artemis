//go:build integration

package runner

// These tests need Docker. They check whole builds, the network check and the clone.

import (
	"context"
	"fmt"
	"net"
	"net/http"
	"net/http/cgi"
	"net/http/httptest"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// A container receives a file of 2 MB from another one on the same network. The real daemon has
// to report the bytes and the file that was added.
func TestDockerDownloads(t *testing.T) {
	docker := func(args ...string) string {
		output, err := exec.CommandContext(t.Context(), "docker", args...).Output()
		if err != nil {
			t.Fatalf("docker %s: %v", args[0], err)
		}
		return strings.TrimSpace(string(output))
	}
	start := func(script string) string {
		id := docker("run", "-d", "--rm", "busybox:1.37.0", "sh", "-c", script)
		t.Cleanup(func() { exec.Command("docker", "rm", "-f", id).Run() })
		return id
	}
	source := start("mkdir /www && dd if=/dev/zero of=/www/file bs=1M count=2 && exec httpd -f -h /www")
	address := docker("inspect", "--format", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", source)
	build := start("sleep 60")
	docker("exec", build, "sh", "-c", "mkdir -p /var/lib/dpkg/info && for i in 1 2 3 4 5 6 7 8 9; do wget -q -O /var/lib/dpkg/info/cowsay.list http://"+address+"/file && exit 0; sleep 1; done; exit 1")
	runner, err := New(t.Context(), config.Config{Name: "agent", Git: config.Git{CheckoutPath: t.TempDir()},
		Docker: config.Docker{URI: docker("context", "inspect", "--format", "{{.Endpoints.docker.Host}}")}})
	if err != nil {
		t.Fatal(err)
	}
	defer runner.Close()
	downloads := runner.measureDownloads(t.Context(), build, "SOLUTION")
	if downloads == nil || downloads.ReceivedBytes < 2<<20 || len(downloads.Groups) != 1 || !slices.Equal(downloads.Groups[0].Examples, []string{"cowsay"}) {
		t.Fatalf("got %+v", downloads)
	}
}

// Exercise the actual Git transport, Docker Engine and result archive with
// a local fixture. No Artemis instance or production exercise is required.
func TestDockerBuild(t *testing.T) {
	ctx, cancel := context.WithTimeout(t.Context(), 2*time.Minute)
	defer cancel()
	root := t.TempDir()
	run := func(name string, args ...string) string {
		command := exec.CommandContext(ctx, name, args...)
		command.Dir = root
		command.Env = append(os.Environ(), "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1", "GIT_AUTHOR_NAME=Fixture", "GIT_AUTHOR_EMAIL=test@example.org", "GIT_COMMITTER_NAME=Fixture", "GIT_COMMITTER_EMAIL=test@example.org")
		output, err := command.CombinedOutput()
		if err != nil {
			t.Fatalf("%s: %v: %s", name, err, output)
		}
		return strings.TrimSpace(string(output))
	}
	write := func(name, content string) {
		if err := os.WriteFile(filepath.Join(root, "work", name), []byte(content), 0644); err != nil {
			t.Fatal(err)
		}
	}
	run("git", "init", "-b", "main", "work")
	write("version", "first")
	write("stale.xml", "<testsuite><testcase name='stale'/></testsuite>")
	if err := os.Symlink("version", filepath.Join(root, "work", "link")); err != nil {
		t.Fatal(err)
	}
	run("git", "-C", "work", "add", "version", "stale.xml", "link")
	run("git", "-C", "work", "commit", "-m", "first")
	first := run("git", "-C", "work", "rev-parse", "HEAD")
	write("version", "second")
	run("git", "-C", "work", "commit", "-am", "second")
	second := run("git", "-C", "work", "rev-parse", "HEAD")
	for _, name := range []string{"sub", "test", "aux"} {
		run("git", "clone", "--bare", "work", "git/P/p-"+name+".git")
	}
	run("git", "init", "--bare", "-b", "main", "git/P/p-empty.git")

	// Serve the repositories with the HTTP server of Git behind a password.
	handler := &cgi.Handler{Path: filepath.Join(run("git", "--exec-path"), "git-http-backend"), Root: "/git",
		Env: []string{"GIT_PROJECT_ROOT=" + filepath.Join(root, "git"), "GIT_HTTP_EXPORT_ALL=1"}}
	server := httptest.NewServer(http.HandlerFunc(func(response http.ResponseWriter, request *http.Request) {
		user, password, ok := request.BasicAuth()
		if !ok || user != "agent" || password != "synthetic" {
			http.Error(response, "unauthorized", 401)
			return
		}
		handler.ServeHTTP(response, request)
	}))
	defer server.Close()
	origin, _ := url.Parse(server.URL)
	settings := config.Config{Name: "agent", Git: config.Git{URL: origin, CheckoutPath: filepath.Join(root, "jobs"), Timeout: 10 * time.Second},
		Docker: config.Docker{URI: run("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"),
			Prefix: "artemis-it-", Architecture: runtime.GOARCH, AllowedNetworks: []string{"none", "bridge"}, PullTimeout: time.Minute, StallTimeout: 30 * time.Second},
		LogLines: 10000, LogChars: 1024, FeedbackChars: 20000}
	// Checkouts of a killed process, and those of another agent.
	for _, dir := range []string{"agent/job-old-1", "agent-2/job-1"} {
		if err := os.MkdirAll(filepath.Join(settings.Git.CheckoutPath, dir), 0700); err != nil {
			t.Fatal(err)
		}
	}
	runner, err := New(ctx, settings)
	if err != nil {
		t.Fatal(err)
	}
	defer runner.Close()
	job := exampleJob()
	job.ID = fmt.Sprintf("fixture-%d", time.Now().UnixNano())
	job.RepositoryInfo.AssignmentRepositoryURI = server.URL + "/git/P/p-sub.git"
	job.RepositoryInfo.TestRepositoryURI = new(server.URL + "/git/P/p-test.git")
	job.RepositoryInfo.AuxiliaryRepositoryURIs = []string{server.URL + "/git/P/p-aux.git", server.URL + "/git/P/p-empty.git"}
	job.RepositoryInfo.AuxiliaryRepositoryCheckoutDirectories = []string{"aux", "empty"}
	job.BuildConfig.AssignmentCommitHash = &first
	job.BuildConfig.DockerImage = "bash:5.3"
	job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("none"), Env: []string{"FOO=bar"}}
	job.BuildConfig.ResultPaths = []string{testingDirectory + "/**/*.xml"}
	job.BuildConfig.BuildScript = `set -eu
cd /var/tmp/testing-dir
test "$FOO" = bar
test "$(cat version)" = second
test "$(cat assignment/version)" = first
test "$(cat aux/version)" = second
test "$(ls -A empty)" = .git
test ! -L assignment/link
test ! -e /var/run/docker.sock
test -r assignment/.git/config
if grep -qiE 'synthetic|authorization|extraheader' assignment/.git/config; then exit 1; fi
echo 'script ran'
echo '<testsuite><testcase classname="Fixture" name="works"/></testsuite>' > result.xml
`
	outcome := runner.Run(ctx, job, &Progress{})
	if outcome.Err != nil {
		t.Fatalf("build: %v, logs: %v", outcome.Err, outcome.Logs)
	}
	if model.Value(outcome.Result.TestsRepoCommitHash) != second || model.Value(outcome.Result.AssignmentRepoCommitHash) != first ||
		outcome.Result.BuildScriptExitCode == nil || *outcome.Result.BuildScriptExitCode != 0 {
		t.Fatalf("incorrect checkout or exit code: %+v", outcome.Logs)
	}
	passed := outcome.Result.Jobs[0].SuccessfulTests
	if len(passed) != 1 || passed[0].Name != "works" {
		t.Fatalf("unexpected test reports: %+v", passed)
	}

	// A push to the tests also builds the recorded commits. The branches of both
	// repositories have moved on since the trigger.
	job.ID = fmt.Sprintf("fixture-%d", time.Now().UnixNano())
	job.RepositoryInfo.TriggeredByPushTo = "TESTS"
	job.BuildConfig.TestCommitHash = &first
	job.BuildConfig.BuildScript = strings.Replace(job.BuildConfig.BuildScript, `"$(cat version)" = second`, `"$(cat version)" = first`, 1)
	outcome = runner.Run(ctx, job, &Progress{})
	if outcome.Err != nil || model.Value(outcome.Result.BuildScriptExitCode) != 0 || model.Value(outcome.Result.TestsRepoCommitHash) != first || model.Value(outcome.Result.AssignmentRepoCommitHash) != first {
		t.Fatalf("recorded commits were not built: %v, logs: %+v", outcome.Err, outcome.Logs)
	}

	// A container that does not list the tests must not receive them. As a template build with a
	// network it is also measured.
	job.RepositoryInfo.RepositoryType = "TEMPLATE"
	job.BuildConfig.DockerRunConfig.Network = new("bridge")
	job.ID = fmt.Sprintf("fixture-%d", time.Now().UnixNano())
	job.RepositoryInfo.TestRepositoryURI, job.BuildConfig.TestCommitHash = nil, nil
	job.BuildConfig.BuildScript = `set -eu
cd /var/tmp/testing-dir
test ! -e version
test ! -e /var/tmp/p-test
test "$(cat assignment/version)" = first
test "$(cat aux/version)" = second
echo '<testsuite><testcase classname="Fixture" name="student"/></testsuite>' > result.xml
`
	outcome = runner.Run(ctx, job, &Progress{})
	if outcome.Err != nil || model.Value(outcome.Result.BuildScriptExitCode) != 0 || outcome.Result.TestsRepoCommitHash != nil {
		t.Fatalf("container without tests: %v, logs: %+v", outcome.Err, outcome.Logs)
	}
	if outcome.Downloads == nil {
		t.Fatal("template build was not measured")
	}
	if passed = outcome.Result.Jobs[0].SuccessfulTests; len(passed) != 1 || passed[0].Name != "student" {
		t.Fatalf("unexpected test reports: %+v", passed)
	}
	for dir, want := range map[string]int{"agent": 0, "agent-2": 1} {
		if entries, err := os.ReadDir(filepath.Join(settings.Git.CheckoutPath, dir)); err != nil || len(entries) != want {
			t.Fatalf("repository cleanup left %d checkouts of %s: %v", len(entries), dir, err)
		}
	}
}

// The check must neither miss an open service nor call a failed check a refusal.
func TestIsolationCheck(t *testing.T) {
	ctx := t.Context()
	docker := func(args ...string) string {
		// Docker reports the download of an image on stderr.
		command := exec.CommandContext(ctx, "docker", args...)
		command.Stderr = os.Stderr
		output, err := command.Output()
		if err != nil {
			t.Fatalf("docker %v: %v", args, err)
		}
		return strings.TrimSpace(string(output))
	}
	network := fmt.Sprintf("artemis-go-isolation-%d", time.Now().UnixNano())
	docker("network", "create", network)
	t.Cleanup(func() { exec.Command("docker", "network", "rm", network).Run() })
	const image = "busybox:1.37.0"
	start := func(alias, script string) string {
		id := docker("run", "-d", "--network", network, "--network-alias", alias, image, "sh", "-c", script)
		t.Cleanup(func() { exec.Command("docker", "rm", "-f", id).Run() })
		return docker("inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", id)
	}
	silent := start("service", "sleep 300")
	listening := start("service", "nc -lk -p 6379 -e true")
	start("closed", "sleep 300")
	runner, err := New(ctx, config.Config{Git: config.Git{CheckoutPath: t.TempDir()}, Docker: config.Docker{URI: docker("context", "inspect", "--format", "{{.Endpoints.docker.Host}}"), ProbeImage: image}})
	if err != nil {
		t.Fatal(err)
	}
	defer runner.Close()
	for _, test := range []struct {
		name, host       string
		reached, refused bool
	}{
		{"address with a listener", listening, true, false},
		{"address without a listener", silent, false, true},
		{"name with a second address that listens", "service", true, false},
		{"name that only the build network knows", "closed", false, false},
		{"unknown name", "unknown.invalid", false, false},
	} {
		if reached, refused := runner.checkTarget(ctx, network, test.host, "6379"); reached != test.reached || refused != test.refused {
			t.Errorf("%s: reached %v, refused %v", test.name, reached, refused)
		}
	}
	if reached, refused := runner.checkTarget(ctx, "missing-network", listening, "6379"); reached || refused {
		t.Errorf("missing network: reached %v, refused %v", reached, refused)
	}
}

// The SSH port is closed while the core restarts. The job has to wait for it.
func TestSSHPreparationIsRetried(t *testing.T) {
	delays := cloneDelays
	cloneDelays = []time.Duration{0, time.Millisecond, time.Millisecond}
	defer func() { cloneDelays = delays }()
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	address := listener.Addr().String()
	listener.Close()
	origin, _ := url.Parse("http://" + address)
	settings := config.Git{URL: origin, Timeout: 5 * time.Second, SSH: true, KeyDirectory: t.TempDir(), CloneURLTemplate: "ssh://git@" + address + "/"}
	identity, err := makeIdentity(t.Context(), settings)
	if err != nil {
		t.Fatal(err)
	}
	runner := &Runner{config: config.Config{Git: settings}, ssh: identity}
	repos, err := repositories(origin, exampleJob())
	if err != nil {
		t.Fatal(err)
	}
	logs := &buildLogs{limit: 10, width: 200}
	if _, _, err = runner.checkout(t.Context(), t.TempDir(), exampleJob(), repos, logs); err == nil || len(logs.entries) != 2 || !strings.Contains(logs.entries[1].Log, "Attempt 2 to clone repository p-sub failed") {
		t.Fatalf("expected two retries, got %v and %+v", err, logs.entries)
	}
}

// The limit is about silence. A slow clone may take longer in total.
func TestCloneStall(t *testing.T) {
	release := make(chan struct{})
	server := httptest.NewServer(http.HandlerFunc(func(_ http.ResponseWriter, request *http.Request) {
		select {
		case <-release:
		case <-request.Context().Done():
		}
	}))
	defer server.Close()
	defer close(release)
	dir := t.TempDir()
	start := time.Now()
	err := clone(t.Context(), time.Second, dir, nil, server.URL+"/git/P/p-sub.git", filepath.Join(dir, "repo"))
	if err == nil || !strings.Contains(err.Error(), "no progress for 1s") || time.Since(start) > 10*time.Second {
		t.Fatalf("hanging clone ended after %s with %v", time.Since(start), err)
	}
}
