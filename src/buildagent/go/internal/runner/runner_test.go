package runner

import (
	"archive/tar"
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/base64"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// exampleJob returns a valid job that the tests change.
func exampleJob() model.Job {
	return model.Job{
		ID: "sample-42", BuildAgent: model.NewAgent("agent", "member", "agent"), CloneToken: new("synthetic"),
		RepositoryInfo: model.RepositoryInfo{AssignmentRepositoryURI: "https://core/git/P/p-sub.git", TestRepositoryURI: new("https://core/git/P/p-test.git"), TriggeredByPushTo: "USER"},
		BuildConfig:    model.BuildConfig{Branch: new("main"), ProgrammingLanguage: "JAVA", DockerImage: "example:1", BuildScript: "echo hi", ResultPaths: []string{"/var/tmp/testing-dir/**/TEST-*.xml"}},
	}
}

// The language decides where the tests go if the exercise does not name a directory.
func TestCheckoutLayout(t *testing.T) {
	origin, _ := url.Parse("https://core")
	job := exampleJob()
	job.RepositoryInfo.AuxiliaryRepositoryURIs = []string{"https://core/git/P/p-aux.git"}
	job.RepositoryInfo.AuxiliaryRepositoryCheckoutDirectories = []string{"deps/aux"}
	for _, test := range []struct {
		language model.Language
		test     string
	}{{"JAVA", ""}, {"GO", "/tests"}, {"C", "/tests"}, {"PYTHON", ""}} {
		job.BuildConfig.ProgrammingLanguage = test.language
		repos, err := repositories(origin, job)
		if err != nil {
			t.Fatal(err)
		}
		if repos[0].checkout != testingDirectory+"/assignment" || repos[1].checkout != testingDirectory+test.test || repos[2].checkout != testingDirectory+"/deps/aux" {
			t.Fatal("bad checkout layout")
		}
	}
	job.RepositoryInfo.TestRepositoryURI = nil
	repos, err := repositories(origin, job)
	if err != nil || len(repos) != 2 || repos[0].role != assignmentRole || repos[1].role != auxiliaryRole || repos[1].checkout != testingDirectory+"/deps/aux" {
		t.Fatal("container without tests has the wrong repositories")
	}
	job.BuildConfig.AssignmentCheckoutPath = new("/student/src")
	repos, err = repositories(origin, job)
	if err != nil || repos[0].checkout != testingDirectory+"/student/src" {
		t.Fatal("custom path not respected")
	}
}

// The slug of a repository starts with its project key, but its case can differ.
func TestLocalVCProjectKey(t *testing.T) {
	origin, _ := url.Parse("https://core/artemis")
	for _, repo := range []struct {
		path string
		ok   bool
	}{
		{"P42/p42-student_1.git", true},
		{"P42/p421-practice-user.git", true},
		{"P42/q42-tests.git", false},
		{"P-42/p-42-sub.git", false},
	} {
		_, err := parseRepository(origin, "https://core/artemis/git/"+repo.path, "assignment")
		if (err == nil) != repo.ok {
			t.Errorf("unexpected LocalVC project validation for %s: %v", repo.path, err)
		}
	}
}

// Core and agent can reach LocalVC under different addresses. The credentials
// only ever go to the address the agent is configured with.
func TestCloneFromConfiguredOrigin(t *testing.T) {
	origin, _ := url.Parse("https://core:8443/artemis")
	for _, uri := range []string{
		"https://core:8443/artemis/git/X/x-r.git",
		"http://localhost:8080/git/X/x-r.git",
		"https://user@other/path/git/X/x-r.git?query=1",
		"file:///tmp/git/X/x-r.git",
	} {
		repo, err := parseRepository(origin, uri, "assignment")
		if err != nil || repo.uri.String() != "https://core:8443/artemis/git/X/x-r.git" {
			t.Errorf("%s is cloned from %v: %v", uri, repo.uri, err)
		}
	}
}

// Each function makes one value of a valid job unsafe.
func TestRejectUnsafePathsBeforeClone(t *testing.T) {
	origin, _ := url.Parse("https://core")
	for _, change := range []func(*model.Job){
		func(job *model.Job) { job.ID = "../root" },
		func(job *model.Job) { job.RepositoryInfo.TestRepositoryURI = new("https://core/git/X/x-r%2fother.git") },
		func(job *model.Job) { job.RepositoryInfo.TestRepositoryURI = new("https://core/X/x-r.git") },
		func(job *model.Job) { job.RepositoryInfo.TestRepositoryURI = new("https://core/git/X/x-r.git/other") },
		func(job *model.Job) { job.RepositoryInfo.TestRepositoryURI = new("https://core/git/../r.git") },
		func(job *model.Job) { job.BuildConfig.AssignmentCheckoutPath = new("folder/../other") },
		func(job *model.Job) { job.BuildConfig.AssignmentCheckoutPath = new("folder\\..\\other") },
		func(job *model.Job) { job.BuildConfig.AssignmentCommitHash = new("--option") },
		func(job *model.Job) { job.BuildConfig.TestCommitHash = new("--option") },
		func(job *model.Job) {
			job.RepositoryInfo.AuxiliaryRepositoryURIs = []string{"https://core/git/X/x-r.git"}
		},
		func(job *model.Job) { job.BuildConfig.ResultPaths = []string{"foo;echo"} },
		func(job *model.Job) { job.BuildConfig.ResultPaths = []string{"../test.xml"} },
	} {
		job := exampleJob()
		change(&job)
		if _, err := repositories(origin, job); err == nil {
			t.Error("accepted invalid job")
		}
	}
}

// An exercise must not get the network of the host, more rights or more resources than the
// administrator allows.
func TestDockerRestrictions(t *testing.T) {
	settings := config.Docker{Prefix: "test-", AllowedNetworks: []string{"custom", "host", "container:x"}, MaxCPU: 4, MaxMemory: 4000, MaxSwap: 4500, StorageLimit: "1024"}
	job := exampleJob()
	for _, network := range []string{"host", " hOSt ", "container:x", "CoNtAiner:X", "unlisted", "bridge", ""} {
		job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: &network}
		if _, err := containerOptions(settings, job); !errors.Is(err, ErrNetwork) {
			t.Errorf("accepted network %q", network)
		}
	}
	job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("custom"), CPUCount: 12, Memory: 5000, MemorySwap: 20000, Env: []string{"VAR=1"}}
	options, err := containerOptions(settings, job)
	if err != nil {
		t.Fatal(err)
	}
	hostConfig := options.HostConfig
	if hostConfig.Privileged || !hostConfig.AutoRemove || len(hostConfig.Binds) != 0 || len(hostConfig.Mounts) != 0 || !slices.Contains(hostConfig.SecurityOpt, "no-new-privileges") || !slices.Equal(hostConfig.CapDrop, []string{"MKNOD", "SYS_CHROOT", "SETFCAP", "AUDIT_WRITE"}) {
		t.Fatal("privileges or mounts changed")
	}
	if hostConfig.NetworkMode != "custom" || hostConfig.CPUQuota != 400000 || hostConfig.CPUPeriod != 100000 || hostConfig.Memory != 4000<<20 || hostConfig.MemorySwap != 4500<<20 || *hostConfig.PidsLimit != 1000 || hostConfig.StorageOpt["size"] != "1024" {
		t.Fatal("resource limit not applied")
	}
	if !slices.Equal(options.Config.Env, []string{"SCRIPT=echo hi", "VAR=1"}) || options.Config.User != "" {
		t.Fatal("unexpected build environment")
	}
	job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("none")}
	settings.AllowEscalation = true
	options, err = containerOptions(settings, job)
	if err != nil || options.HostConfig.Memory != 2<<30 || options.HostConfig.CPUQuota != 200000 || len(options.HostConfig.CapDrop) != 3 || len(options.HostConfig.SecurityOpt) != 0 {
		t.Fatal("wrong defaults")
	}
}

// Docker refuses a container whose total of memory and swap is below its memory.
func TestSwapBelowMemory(t *testing.T) {
	for _, test := range []struct {
		name                     string
		maxMemory, maxSwap       int
		memory, swap             int
		wantMemoryMB, wantSwapMB int64
	}{
		{"only memory is set", 0, 0, 4096, 0, 4096, 4096},
		{"swap is set below memory", 0, 0, 4096, 1024, 4096, 4096},
		{"maximum total allows the memory", 8192, 6144, 4096, 1024, 4096, 4096},
		{"maximum total is below the memory", 8192, 3072, 4096, 0, 3072, 3072},
		{"swap above memory stays", 0, 0, 1024, 3072, 1024, 3072},
	} {
		job := exampleJob()
		job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("none"), Memory: test.memory, MemorySwap: test.swap}
		options, err := containerOptions(config.Docker{MaxMemory: test.maxMemory, MaxSwap: test.maxSwap}, job)
		if err != nil {
			t.Fatal(err)
		}
		if hostConfig := options.HostConfig; hostConfig.Memory != test.wantMemoryMB<<20 || hostConfig.MemorySwap != test.wantSwapMB<<20 {
			t.Errorf("%s: got %d MB memory and %d MB total", test.name, hostConfig.Memory>>20, hostConfig.MemorySwap>>20)
		}
	}
}

// The directory of a job contains secrets next to the repositories. Neither the archive nor
// a link in a repository may expose them.
func TestArchiveDoesNotIncludeParentOrLinks(t *testing.T) {
	dir := t.TempDir()
	stage := filepath.Join(dir, "repo")
	if err := os.Mkdir(stage, 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(dir, "identity"), []byte("private"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(stage, "gradlew"), []byte("exec"), 0755); err != nil {
		t.Fatal(err)
	}
	repos := []repository{{slug: "slug", directory: stage}}
	var archive bytes.Buffer
	if err := writeRepositories(t.Context(), &archive, repos); err != nil {
		t.Fatal(err)
	}
	reader := tar.NewReader(&archive)
	for _, name := range []string{"slug", "slug/gradlew"} {
		header, err := reader.Next()
		if err != nil || header.Name != name {
			t.Fatalf("expected %s: %v", name, err)
		}
		if !header.FileInfo().IsDir() && header.Mode != 0644 {
			t.Fatal("expected Java archive permissions")
		}
	}
	if _, err := reader.Next(); err != io.EOF {
		t.Fatal("unexpected archive entry")
	}
	if err := os.Symlink("../identity", filepath.Join(stage, "link")); err != nil {
		t.Fatal(err)
	}
	if err := writeRepositories(t.Context(), &archive, repos); err == nil || bytes.Contains(archive.Bytes(), []byte("private")) {
		t.Fatal("followed symlink")
	}
}

// The fingerprints are set in the test. The time of the last failure prevents a request.
func TestSSHHostVerification(t *testing.T) {
	origin, _ := url.Parse("https://core")
	key := []byte("fixture")
	scan := "core ssh-ed25519 " + base64.StdEncoding.EncodeToString(key)
	hash := sha256.Sum256(key)
	identity := sshIdentity{settings: config.Git{URL: origin, HostKeyVerification: "required"}, knownKeys: map[string]bool{"SHA256:" + base64.RawStdEncoding.EncodeToString(hash[:]): true}, refreshed: time.Now(), failed: time.Now()}
	if text, err := identity.verify(t.Context(), scan); err != nil || !strings.Contains(text, "ssh-ed25519") {
		t.Fatal("pinned key rejected")
	}
	if _, err := identity.verify(t.Context(), scan+"AAAA"); err == nil {
		t.Fatal("accepted changed host key")
	}
	identity.knownKeys = nil
	if _, err := identity.verify(t.Context(), scan); err == nil {
		t.Fatal("missing host key accepted in required mode")
	}
	identity.settings.HostKeyVerification = "if-available"
	if _, err := identity.verify(t.Context(), scan); err != nil {
		t.Fatal(err)
	}
	ctx, cancel := context.WithCancel(t.Context())
	cancel()
	if _, err := identity.verify(ctx, scan); err == nil {
		t.Fatal("interrupted check must not allow the key")
	}
}

// A small HTTP server plays the Docker daemon.
func TestOperatingSystemOfDockerHost(t *testing.T) {
	status, answer := http.StatusOK, ""
	server := httptest.NewServer(http.HandlerFunc(func(response http.ResponseWriter, request *http.Request) {
		if strings.HasSuffix(request.URL.Path, "/info") {
			response.Header().Set("Content-Type", "application/json")
			response.WriteHeader(status)
			fmt.Fprint(response, answer)
		}
	}))
	defer server.Close()
	runner, err := New(t.Context(), config.Config{Git: config.Git{CheckoutPath: t.TempDir()}, Docker: config.Docker{URI: "tcp://" + server.Listener.Addr().String()}})
	if err != nil {
		t.Fatal(err)
	}
	defer runner.Close()
	for _, test := range []struct {
		status       int
		answer, want string
	}{
		{200, `{"OperatingSystem":"Ubuntu 26.04.1 LTS","KernelVersion":"7.0.0-56-generic"}`, "Ubuntu 26.04.1 LTS (Linux 7.0.0-56-generic)"},
		{200, `{"KernelVersion":"7.0.0-56-generic"}`, ""},
		{500, `{"message":"info failed"}`, ""},
	} {
		status, answer = test.status, test.answer
		got, err := runner.OperatingSystem(t.Context())
		if got != test.want || (err != nil) != (test.status != 200) {
			t.Errorf("%s: got %q, %v", test.answer, got, err)
		}
	}
}
