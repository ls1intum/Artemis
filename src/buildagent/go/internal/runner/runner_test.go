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

func exampleJob() model.Job {
	return model.Job{
		ID: "sample-42", BuildAgent: model.NewAgent("agent", "member", "agent"), CloneToken: new("synthetic"),
		RepositoryInfo: model.RepositoryInfo{AssignmentRepositoryURI: "https://core/git/P/p-sub.git", TestRepositoryURI: new("https://core/git/P/p-test.git"), TriggeredByPushTo: "USER"},
		BuildConfig:    model.BuildConfig{Branch: new("main"), ProgrammingLanguage: "JAVA", DockerImage: "example:1", BuildScript: "echo hi", ResultPaths: []string{"/var/tmp/testing-dir/**/TEST-*.xml"}},
	}
}

func TestCheckoutLayout(t *testing.T) {
	origin, _ := url.Parse("https://core")
	j := exampleJob()
	j.RepositoryInfo.AuxiliaryRepositoryURIs = []string{"https://core/git/P/p-aux.git"}
	j.RepositoryInfo.AuxiliaryRepositoryCheckoutDirectories = []string{"deps/aux"}
	for _, tc := range []struct {
		lang model.Language
		test string
	}{{"JAVA", ""}, {"GO", "/tests"}, {"C", "/tests"}, {"PYTHON", ""}} {
		j.BuildConfig.ProgrammingLanguage = tc.lang
		repos, err := repositories(origin, j)
		if err != nil {
			t.Fatal(err)
		}
		if repos[0].checkout != testingDir+"/assignment" || repos[1].checkout != testingDir+tc.test || repos[2].checkout != testingDir+"/deps/aux" {
			t.Fatal("bad checkout layout")
		}
	}
	j.RepositoryInfo.TestRepositoryURI = nil
	repos, err := repositories(origin, j)
	if err != nil || len(repos) != 2 || repos[0].role != assignmentRole || repos[1].role != auxiliaryRole || repos[1].checkout != testingDir+"/deps/aux" {
		t.Fatal("container without tests has the wrong repositories")
	}
	j.BuildConfig.AssignmentCheckoutPath = new("/student/src")
	repos, err = repositories(origin, j)
	if err != nil || repos[0].checkout != testingDir+"/student/src" {
		t.Fatal("custom path not respected")
	}
}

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

func TestRejectUnsafePathsBeforeClone(t *testing.T) {
	origin, _ := url.Parse("https://core")
	for _, change := range []func(*model.Job){
		func(j *model.Job) { j.ID = "../root" },
		func(j *model.Job) { j.RepositoryInfo.TestRepositoryURI = new("https://core/git/X/x-r%2fother.git") },
		func(j *model.Job) { j.RepositoryInfo.TestRepositoryURI = new("https://core/X/x-r.git") },
		func(j *model.Job) { j.RepositoryInfo.TestRepositoryURI = new("https://core/git/X/x-r.git/other") },
		func(j *model.Job) { j.RepositoryInfo.TestRepositoryURI = new("https://core/git/../r.git") },
		func(j *model.Job) { j.BuildConfig.AssignmentCheckoutPath = new("folder/../other") },
		func(j *model.Job) { j.BuildConfig.AssignmentCheckoutPath = new("folder\\..\\other") },
		func(j *model.Job) { j.BuildConfig.AssignmentCommitHash = new("--option") },
		func(j *model.Job) { j.BuildConfig.TestCommitHash = new("--option") },
		func(j *model.Job) { j.RepositoryInfo.AuxiliaryRepositoryURIs = []string{"https://core/git/X/x-r.git"} },
		func(j *model.Job) { j.BuildConfig.ResultPaths = []string{"foo;echo"} },
		func(j *model.Job) { j.BuildConfig.ResultPaths = []string{"../test.xml"} },
	} {
		j := exampleJob()
		change(&j)
		if _, err := repositories(origin, j); err == nil {
			t.Error("accepted invalid job")
		}
	}
}

func TestDockerRestrictions(t *testing.T) {
	c := config.Docker{Prefix: "test-", AllowedNetworks: []string{"custom", "host", "container:x"}, MaxCPU: 4, MaxMemory: 4000, MaxSwap: 4500, StorageLimit: "1024"}
	j := exampleJob()
	for _, n := range []string{"host", " hOSt ", "container:x", "CoNtAiner:X", "unlisted", "bridge", ""} {
		j.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: &n}
		if _, err := containerOptions(c, j); !errors.Is(err, ErrNetwork) {
			t.Errorf("accepted network %q", n)
		}
	}
	j.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("custom"), CPUCount: 12, Memory: 5000, MemorySwap: 20000, Env: []string{"VAR=1"}}
	opts, err := containerOptions(c, j)
	if err != nil {
		t.Fatal(err)
	}
	h := opts.HostConfig
	if h.Privileged || !h.AutoRemove || len(h.Binds) != 0 || len(h.Mounts) != 0 || !slices.Contains(h.SecurityOpt, "no-new-privileges") || !slices.Equal(h.CapDrop, []string{"MKNOD", "SYS_CHROOT", "SETFCAP", "AUDIT_WRITE"}) {
		t.Fatal("privileges or mounts changed")
	}
	if h.NetworkMode != "custom" || h.CPUQuota != 400000 || h.CPUPeriod != 100000 || h.Memory != 4000<<20 || h.MemorySwap != 4500<<20 || *h.PidsLimit != 1000 || h.StorageOpt["size"] != "1024" {
		t.Fatal("resource limit not applied")
	}
	if !slices.Equal(opts.Config.Env, []string{"SCRIPT=echo hi", "VAR=1"}) || opts.Config.User != "" {
		t.Fatal("unexpected build environment")
	}
	j.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("none")}
	c.AllowEscalation = true
	opts, err = containerOptions(c, j)
	if err != nil || opts.HostConfig.Memory != 2<<30 || opts.HostConfig.CPUQuota != 200000 || len(opts.HostConfig.CapDrop) != 3 || len(opts.HostConfig.SecurityOpt) != 0 {
		t.Fatal("wrong defaults")
	}
}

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
		j := exampleJob()
		j.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("none"), Memory: test.memory, MemorySwap: test.swap}
		opts, err := containerOptions(config.Docker{MaxMemory: test.maxMemory, MaxSwap: test.maxSwap}, j)
		if err != nil {
			t.Fatal(err)
		}
		if h := opts.HostConfig; h.Memory != test.wantMemoryMB<<20 || h.MemorySwap != test.wantSwapMB<<20 {
			t.Errorf("%s: got %d MB memory and %d MB total", test.name, h.Memory>>20, h.MemorySwap>>20)
		}
	}
}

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
	repos := []repository{{slug: "slug", dir: stage}}
	var b bytes.Buffer
	if err := writeRepositories(t.Context(), &b, repos); err != nil {
		t.Fatal(err)
	}
	tr := tar.NewReader(&b)
	for _, name := range []string{"slug", "slug/gradlew"} {
		h, err := tr.Next()
		if err != nil || h.Name != name {
			t.Fatalf("expected %s: %v", name, err)
		}
		if !h.FileInfo().IsDir() && h.Mode != 0644 {
			t.Fatal("expected Java archive permissions")
		}
	}
	if _, err := tr.Next(); err != io.EOF {
		t.Fatal("unexpected archive entry")
	}
	if err := os.Symlink("../identity", filepath.Join(stage, "link")); err != nil {
		t.Fatal(err)
	}
	if err := writeRepositories(t.Context(), &b, repos); err == nil || bytes.Contains(b.Bytes(), []byte("private")) {
		t.Fatal("followed symlink")
	}
}

func TestSSHHostVerification(t *testing.T) {
	origin, _ := url.Parse("https://core")
	key := []byte("fixture")
	scan := "core ssh-ed25519 " + base64.StdEncoding.EncodeToString(key)
	hash := sha256.Sum256(key)
	s := sshIdentity{cfg: config.Git{URL: origin, Verification: "required"}, keys: map[string]bool{"SHA256:" + base64.RawStdEncoding.EncodeToString(hash[:]): true}, refreshed: time.Now(), failed: time.Now()}
	if text, err := s.verify(t.Context(), scan); err != nil || !strings.Contains(text, "ssh-ed25519") {
		t.Fatal("pinned key rejected")
	}
	if _, err := s.verify(t.Context(), scan+"AAAA"); err == nil {
		t.Fatal("accepted changed host key")
	}
	s.keys = nil
	if _, err := s.verify(t.Context(), scan); err == nil {
		t.Fatal("missing host key accepted in required mode")
	}
	s.cfg.Verification = "if-available"
	if _, err := s.verify(t.Context(), scan); err != nil {
		t.Fatal(err)
	}
	ctx, cancel := context.WithCancel(t.Context())
	cancel()
	if _, err := s.verify(ctx, scan); err == nil {
		t.Fatal("interrupted check must not allow the key")
	}
}

func TestOperatingSystemOfDockerHost(t *testing.T) {
	status, answer := http.StatusOK, ""
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasSuffix(r.URL.Path, "/info") {
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(status)
			fmt.Fprint(w, answer)
		}
	}))
	defer server.Close()
	r, err := New(t.Context(), config.Config{Git: config.Git{Path: t.TempDir()}, Docker: config.Docker{URI: "tcp://" + server.Listener.Addr().String()}})
	if err != nil {
		t.Fatal(err)
	}
	defer r.Close()
	for _, c := range []struct {
		status       int
		answer, want string
	}{
		{200, `{"OperatingSystem":"Ubuntu 26.04.1 LTS","KernelVersion":"7.0.0-56-generic"}`, "Ubuntu 26.04.1 LTS (Linux 7.0.0-56-generic)"},
		{200, `{"KernelVersion":"7.0.0-56-generic"}`, ""},
		{500, `{"message":"info failed"}`, ""},
	} {
		status, answer = c.status, c.answer
		got, err := r.OperatingSystem(t.Context())
		if got != c.want || (err != nil) != (c.status != 200) {
			t.Errorf("%s: got %q, %v", c.answer, got, err)
		}
	}
}
