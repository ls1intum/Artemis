//go:build integration

package runner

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
	"strings"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// Exercise the actual Git transport, Docker Engine and result archive with
// a local fixture. No Artemis instance or production exercise is required.
func TestDockerBuild(t *testing.T) {
	ctx, cancel := context.WithTimeout(t.Context(), 2*time.Minute)
	defer cancel()
	root := t.TempDir()
	run := func(name string, args ...string) string {
		cmd := exec.CommandContext(ctx, name, args...)
		cmd.Dir = root
		cmd.Env = append(os.Environ(), "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1", "GIT_AUTHOR_NAME=Fixture", "GIT_AUTHOR_EMAIL=test@example.org", "GIT_COMMITTER_NAME=Fixture", "GIT_COMMITTER_EMAIL=test@example.org")
		out, err := cmd.CombinedOutput()
		if err != nil {
			t.Fatalf("%s: %v: %s", name, err, out)
		}
		return strings.TrimSpace(string(out))
	}
	write := func(name, s string) {
		if err := os.WriteFile(filepath.Join(root, "work", name), []byte(s), 0644); err != nil {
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

	handler := &cgi.Handler{Path: filepath.Join(run("git", "--exec-path"), "git-http-backend"), Root: "/git",
		Env: []string{"GIT_PROJECT_ROOT=" + filepath.Join(root, "git"), "GIT_HTTP_EXPORT_ALL=1"}}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		user, pass, ok := r.BasicAuth()
		if !ok || user != "agent" || pass != "synthetic" {
			http.Error(w, "unauthorized", 401)
			return
		}
		handler.ServeHTTP(w, r)
	}))
	defer server.Close()
	origin, _ := url.Parse(server.URL)
	cfg := config.Config{Name: "agent", Git: config.Git{URL: origin, Path: filepath.Join(root, "jobs"), Timeout: 10 * time.Second},
		Docker: config.Docker{URI: run("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"),
			Prefix: "artemis-it-", Architecture: runtime.GOARCH, AllowedNetworks: []string{"none"}, PullTimeout: time.Minute, StallTimeout: 30 * time.Second},
		LogLines: 10000, LogChars: 1024, FeedbackChars: 20000}
	// Checkouts of a killed process, and those of another agent.
	for _, dir := range []string{"agent/job-old-1", "agent-2/job-1"} {
		if err := os.MkdirAll(filepath.Join(cfg.Git.Path, dir), 0700); err != nil {
			t.Fatal(err)
		}
	}
	r, err := New(ctx, cfg)
	if err != nil {
		t.Fatal(err)
	}
	defer r.Close()
	job := exampleJob()
	job.ID = fmt.Sprintf("fixture-%d", time.Now().UnixNano())
	job.RepositoryInfo.AssignmentRepositoryURI = server.URL + "/git/P/p-sub.git"
	job.RepositoryInfo.TestRepositoryURI = new(server.URL + "/git/P/p-test.git")
	job.RepositoryInfo.AuxiliaryRepositoryURIs = []string{server.URL + "/git/P/p-aux.git", server.URL + "/git/P/p-empty.git"}
	job.RepositoryInfo.AuxiliaryRepositoryCheckoutDirectories = []string{"aux", "empty"}
	job.BuildConfig.AssignmentCommitHash = &first
	job.BuildConfig.DockerImage = "bash:5.3"
	job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("none"), Env: []string{"FOO=bar"}}
	job.BuildConfig.ResultPaths = []string{testingDir + "/**/*.xml"}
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
	out := r.Run(ctx, job, &Progress{})
	if out.Err != nil {
		t.Fatalf("build: %v, logs: %v", out.Err, out.Logs)
	}
	if model.Value(out.Result.TestsRepoCommitHash) != second || model.Value(out.Result.AssignmentRepoCommitHash) != first ||
		out.Result.BuildScriptExitCode == nil || *out.Result.BuildScriptExitCode != 0 {
		t.Fatalf("incorrect checkout or exit code: %+v", out.Logs)
	}
	passed := out.Result.Jobs[0].SuccessfulTests
	if len(passed) != 1 || passed[0].Name != "works" {
		t.Fatalf("unexpected test reports: %+v", passed)
	}

	// A push to the tests also builds the recorded commits. The branches of both
	// repositories have moved on since the trigger.
	job.ID = fmt.Sprintf("fixture-%d", time.Now().UnixNano())
	job.RepositoryInfo.TriggeredByPushTo = "TESTS"
	job.BuildConfig.TestCommitHash = &first
	job.BuildConfig.BuildScript = strings.Replace(job.BuildConfig.BuildScript, `"$(cat version)" = second`, `"$(cat version)" = first`, 1)
	out = r.Run(ctx, job, &Progress{})
	if out.Err != nil || model.Value(out.Result.BuildScriptExitCode) != 0 || model.Value(out.Result.TestsRepoCommitHash) != first || model.Value(out.Result.AssignmentRepoCommitHash) != first {
		t.Fatalf("recorded commits were not built: %v, logs: %+v", out.Err, out.Logs)
	}

	// A container that does not list the tests must not receive them.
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
	out = r.Run(ctx, job, &Progress{})
	if out.Err != nil || model.Value(out.Result.BuildScriptExitCode) != 0 || out.Result.TestsRepoCommitHash != nil {
		t.Fatalf("container without tests: %v, logs: %+v", out.Err, out.Logs)
	}
	if passed = out.Result.Jobs[0].SuccessfulTests; len(passed) != 1 || passed[0].Name != "student" {
		t.Fatalf("unexpected test reports: %+v", passed)
	}
	for dir, want := range map[string]int{"agent": 0, "agent-2": 1} {
		if entries, err := os.ReadDir(filepath.Join(cfg.Git.Path, dir)); err != nil || len(entries) != want {
			t.Fatalf("repository cleanup left %d checkouts of %s: %v", len(entries), dir, err)
		}
	}
}

// The SSH port is closed while the core restarts. The job has to wait for it.
func TestIsolationCheck(t *testing.T) {
	ctx := t.Context()
	docker := func(args ...string) string {
		// Docker reports the download of an image on stderr.
		cmd := exec.CommandContext(ctx, "docker", args...)
		cmd.Stderr = os.Stderr
		out, err := cmd.Output()
		if err != nil {
			t.Fatalf("docker %v: %v", args, err)
		}
		return strings.TrimSpace(string(out))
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
	r, err := New(ctx, config.Config{Git: config.Git{Path: t.TempDir()}, Docker: config.Docker{URI: docker("context", "inspect", "--format", "{{.Endpoints.docker.Host}}"), ProbeImage: image}})
	if err != nil {
		t.Fatal(err)
	}
	defer r.Close()
	for _, c := range []struct {
		name, host       string
		reached, refused bool
	}{
		{"address with a listener", listening, true, false},
		{"address without a listener", silent, false, true},
		{"name with a second address that listens", "service", true, false},
		{"name that only the build network knows", "closed", false, false},
		{"unknown name", "unknown.invalid", false, false},
	} {
		if reached, refused := r.checkTarget(ctx, network, c.host, "6379"); reached != c.reached || refused != c.refused {
			t.Errorf("%s: reached %v, refused %v", c.name, reached, refused)
		}
	}
	if reached, refused := r.checkTarget(ctx, "missing-network", listening, "6379"); reached || refused {
		t.Errorf("missing network: reached %v, refused %v", reached, refused)
	}
}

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
	settings := config.Git{URL: origin, Timeout: 5 * time.Second, SSH: true, KeyDir: t.TempDir(), Template: "ssh://git@" + address + "/"}
	identity, err := makeIdentity(t.Context(), settings)
	if err != nil {
		t.Fatal(err)
	}
	r := &Runner{c: config.Config{Git: settings}, ssh: identity}
	repos, err := repositories(origin, exampleJob())
	if err != nil {
		t.Fatal(err)
	}
	logs := &buildLogs{limit: 10, width: 200}
	if _, _, err = r.checkout(t.Context(), t.TempDir(), exampleJob(), repos, logs); err == nil || len(logs.entries) != 2 || !strings.Contains(logs.entries[1].Log, "Attempt 2 to clone repository p-sub failed") {
		t.Fatalf("expected two retries, got %v and %+v", err, logs.entries)
	}
}

// The limit is about silence. A slow clone may take longer in total.
func TestCloneStall(t *testing.T) {
	release := make(chan struct{})
	server := httptest.NewServer(http.HandlerFunc(func(_ http.ResponseWriter, r *http.Request) {
		select {
		case <-release:
		case <-r.Context().Done():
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
