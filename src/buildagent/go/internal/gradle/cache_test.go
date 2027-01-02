package gradle

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"syscall"
	"testing"
	"time"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// createdContainer records a request to create a container.
type createdContainer struct {
	container.Config
	HostConfig container.HostConfig
	name       string
	uploads    [][]byte
	started    bool
}

// lab is a cache with a fake Docker API. Tests replace the functions before they use the
// cache.
type lab struct {
	*Cache
	t                *testing.T
	job              model.Job
	options          client.ContainerCreateOptions
	tests            string
	assignment       string
	dockerRoot       string
	logs             []string
	configureReports bool

	mutex      sync.Mutex
	containers []*createdContainer
	removed    []string
	commands   [][]string
	imageEnv   string
	execute    func(ctx context.Context, id string) error
	onCreate   func(name string) error // before the answer
	onUpload   func(id string) error
	state      []byte
}

// newLab creates a cache for a prepared test repository and a successful Docker. The
// function can change the settings.
func newLab(t *testing.T, change func(*Settings)) *lab {
	t.Helper()
	lab := &lab{t: t, tests: filepath.Join(t.TempDir(), "tests"), imageEnv: "PATH=/bin", state: validState(t, currentGradleVersion(t))}
	lab.assignment = t.TempDir()
	lab.dockerRoot = t.TempDir()
	if err := os.Mkdir(filepath.Join(lab.assignment, "src"), 0700); err != nil {
		t.Fatal(err)
	}
	lab.execute = func(context.Context, string) error { return nil }
	lab.onCreate = func(string) error { return nil }
	lab.onUpload = func(string) error { return nil }
	lab.job, lab.options = exampleJob(t, "standard")
	CopyTestTemplate(t, lab.tests, false)
	server := httptest.NewServer(http.HandlerFunc(lab.serve))
	t.Cleanup(server.Close)
	docker, err := client.New(client.WithHost("tcp://" + server.Listener.Addr().String()))
	if err != nil {
		t.Fatal(err)
	}
	settings := Settings{Enabled: true, Docker: docker, Directory: t.TempDir(), ContainerExpiry: 5 * time.Minute,
		Execute: func(ctx context.Context, id string, command ...string) error {
			lab.mutex.Lock()
			lab.commands = append(lab.commands, command)
			lab.mutex.Unlock()
			return lab.execute(ctx, id)
		},
		Remove: func(id string) {
			lab.mutex.Lock()
			defer lab.mutex.Unlock()
			lab.removed = append(lab.removed, id)
		}}
	if change != nil {
		change(&settings)
	}
	lab.Cache = New(settings)
	t.Cleanup(lab.Close)
	return lab
}

// serve answers the requests of the Docker client. The ID of a container is its number.
func (lab *lab) serve(writer http.ResponseWriter, request *http.Request) {
	parts := strings.Split(request.URL.Path, "/")
	fail := func(err error) bool {
		if err != nil {
			writer.WriteHeader(http.StatusInternalServerError)
			json.NewEncoder(writer).Encode(map[string]string{"message": err.Error()})
		}
		return err != nil
	}
	find := func() *createdContainer {
		lab.mutex.Lock()
		defer lab.mutex.Unlock()
		var number int
		fmt.Sscan(parts[len(parts)-2], &number)
		return lab.containers[number]
	}
	switch action := parts[len(parts)-1]; {
	case strings.Contains(request.URL.Path, "/images/"):
		json.NewEncoder(writer).Encode(map[string]any{"Id": "sha256:base", "Config": map[string]any{"Env": []string{lab.imageEnv}}})
	case action == "info":
		json.NewEncoder(writer).Encode(map[string]string{"DockerRootDir": lab.dockerRoot})
	case action == "create":
		created := &createdContainer{name: request.URL.Query().Get("name")}
		if err := json.NewDecoder(request.Body).Decode(created); err != nil {
			lab.t.Error(err)
		}
		lab.mutex.Lock()
		id := len(lab.containers)
		lab.containers = append(lab.containers, created)
		lab.mutex.Unlock()
		if !fail(lab.onCreate(created.name)) {
			writer.WriteHeader(http.StatusCreated)
			fmt.Fprintf(writer, `{"Id":"%d"}`, id)
		}
	case action == "start":
		find().started = true
		writer.WriteHeader(http.StatusNoContent)
	case action == "archive" && request.Method == http.MethodPut:
		content, _ := io.ReadAll(request.Body)
		created := find()
		created.uploads = append(created.uploads, content)
		fail(lab.onUpload(parts[len(parts)-2]))
	case action == "archive":
		writer.Header().Set("X-Docker-Container-Path-Stat", "e30=")
		writer.Write(lab.state)
	}
}

// build creates the container of a job like the runner and returns its ID.
func (lab *lab) build(ctx context.Context) (string, error) {
	lab.logs = nil
	log := func(format string, values ...any) { lab.logs = append(lab.logs, fmt.Sprintf(format, values...)) }
	key := lab.Key(ctx, lab.job, lab.options, lab.assignment, lab.tests, log)
	created, err := lab.CreateContainer(ctx, key, lab.options, lab.settings.Docker.ContainerCreate, log)
	lab.configureReports = key != ""
	return created.ID, err
}

// expectNormalBuild checks that a job gets an unchanged container without any upload.
func (lab *lab) expectNormalBuild(logs ...string) {
	lab.t.Helper()
	if _, err := lab.build(lab.t.Context()); err != nil {
		lab.t.Fatal(err)
	}
	created := lab.containers[len(lab.containers)-1]
	if created.Image != lab.options.Config.Image || !slices.Equal(created.Env, lab.options.Config.Env) ||
		len(created.uploads) != 0 || created.name != lab.options.Name {
		lab.t.Fatalf("not a normal container: %+v", created)
	}
	if len(lab.logs) != len(logs) {
		lab.t.Fatalf("unexpected build log %q", lab.logs)
	}
	for i, log := range logs {
		if !strings.HasPrefix(lab.logs[i], log) {
			lab.t.Fatalf("unexpected build log %q", lab.logs)
		}
	}
}

// wait returns when the running preparation has ended.
func (lab *lab) wait() {
	lab.t.Helper()
	select {
	case <-lab.finished:
	case <-time.After(10 * time.Second):
		lab.t.Fatal("the preparation did not end")
	}
}

// prepare builds once and runs the preparation that this build has scheduled.
func (lab *lab) prepare() {
	lab.t.Helper()
	lab.expectNormalBuild("Gradle preparation scheduled ")
	lab.PrepareNext()
	lab.wait()
}

// archives counts the files that are on the disk.
func (lab *lab) archives() int {
	entries, err := os.ReadDir(lab.settings.Directory)
	if err != nil {
		lab.t.Fatal(err)
	}
	return len(entries)
}

// The first build is normal, a free slot leads to two disposable containers, and the
// next build starts with the state.
func TestPreparationExpiryForWarmSpare(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.prepare()
	if lab.PrepareNext() {
		t.Fatal("idle slot should be available for prewarming")
	}
	for key, state := range lab.states {
		if !lab.Expiry(key).Equal(state.expires) || !lab.Expiry("different").IsZero() {
			t.Fatal("wrong exercise expiry")
		}
		state.expires = time.Now().Add(-time.Minute)
		if prepared, err := lab.CreatePrepared(t.Context(), key, lab.options, lab.settings.Docker.ContainerCreate); err != nil || prepared.ID != "" || !lab.Expiry(key).IsZero() {
			t.Fatal("restored a stale configuration")
		}
	}
}

func TestPreparedBuild(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.expectNormalBuild("Gradle preparation scheduled ")
	lab.expectNormalBuild() // the exercise already waits
	if len(lab.containers) != 2 || lab.archives() != 0 {
		t.Fatal("prepared without a free slot")
	}
	lab.PrepareNext()
	lab.PrepareNext()
	lab.wait()
	if len(lab.containers) != 4 || !slices.Equal(lab.removed, []string{"2", "3"}) || lab.archives() != 1 {
		t.Fatalf("expected two disposable containers, removed %v", lab.removed)
	}
	for i, probe := range lab.containers[2:] {
		network := []container.NetworkMode{"builds", "none"}[i]
		if !strings.HasPrefix(probe.name, "agent-gradle-") || probe.Image != "sha256:base" ||
			!probe.started || probe.HostConfig.NetworkMode != network || probe.HostConfig.Memory != 2<<30 ||
			!probe.HostConfig.AutoRemove || probe.Labels["agent"] != "one" ||
			!slices.Equal(probe.Cmd, []string{"sleep", "235"}) || len(probe.Env) != 1 || !strings.HasPrefix(probe.Env[0], "GRADLE_OPTS=") {
			t.Errorf("unexpected container for the preparation: %+v", probe)
		}
		arguments := lab.commands[i][4:]
		if !slices.Equal(arguments, []string{currentGradleVersion(t), []string{"seed", "verify"}[i],
			"clean compileJava compileTestJava", "test"}) {
			t.Errorf("unexpected command %q", arguments)
		}
	}
	if len(lab.containers[2].uploads) != 1 || len(lab.containers[3].uploads) != 2 {
		t.Error("only the second container gets the archive")
	}

	id, err := lab.build(t.Context())
	if err != nil || id != "4" || len(lab.logs) != 1 || !strings.HasPrefix(lab.logs[0], "Gradle preparation restored ") {
		t.Fatalf("not prepared: %v, %v", lab.logs, err)
	}
	graded := lab.containers[4]
	if graded.started || len(graded.uploads) != 1 || graded.Image != "sha256:base" ||
		graded.name != "agent-job-1" || graded.HostConfig.NetworkMode != "builds" || !slices.Equal(graded.Cmd, []string{"wait"}) ||
		len(graded.Env) != 2 || graded.Env[0] != lab.options.Config.Env[0] || !strings.Contains(graded.Env[1], "read-only=true") {
		t.Errorf("unexpected container for the build: %+v", graded)
	}
	if headers, _ := readArchive(t, graded.uploads[0]); len(headers) != 2 || headers[0].Name != configurationEntry {
		t.Errorf("unexpected files in the container: %v", headers)
	}
	if len(lab.options.Config.Env) != 1 || lab.options.HostConfig.NetworkMode != "builds" || lab.options.Config.Image == "sha256:base" {
		t.Error("the options of the caller were changed")
	}
	lab.Close()
	if lab.archives() != 0 {
		t.Error("the archive is still there after the end")
	}
}

// The java25-7 template used Gradle 9.9.2 and pinned two dependencies on the
// AspectJ classpath. Grading must still run the original script with its EXIT trap.
func TestPreparedSplitAnalysis(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.job, lab.options = exampleJob(t, "split-analysis")
	lab.job.BuildConfig.DockerImage = "ls1tum/artemis-maven-template:java25-7"
	lab.options.Config.Image = lab.job.BuildConfig.DockerImage
	lab.tests = t.TempDir()
	CopyTestTemplate(t, lab.tests, true)
	properties := readFile(t, lab.tests, wrapperProperties)
	writeFile(t, lab.tests, wrapperProperties, strings.Replace(properties, currentGradleVersion(t), "9.9.2", 1))
	lab.state = validState(t, "9.9.2")
	build := readFile(t, lab.tests, "build.gradle")
	writeFile(t, lab.tests, "build.gradle", strings.Replace(build, "constraints {", `constraints {
        aspect 'com.google.guava:guava:33.8.0-jre'
        aspect 'commons-beanutils:commons-beanutils:1.11.0'`, 1))

	lab.prepare()
	if _, err := lab.build(t.Context()); err != nil || len(lab.logs) != 1 || !strings.HasPrefix(lab.logs[0], "Gradle preparation restored ") {
		t.Fatalf("not prepared: %v, %v", lab.logs, err)
	}
	for i, mode := range []string{"seed", "verify"} {
		if !slices.Equal(lab.commands[i][4:], []string{"9.9.2", mode, "clean compileJava compileTestJava", "test", "check -x test"}) {
			t.Errorf("unexpected %s phases: %q", mode, lab.commands[i][4:])
		}
	}
	env := lab.containers[len(lab.containers)-1].Env
	if len(env) != 2 || env[0] != "SCRIPT="+GeneratedScript(t, "split-analysis") || strings.Contains(env[1], "JAVA_TOOL_OPTIONS") {
		t.Error("changed the original grading script or its JVM options")
	}
}

// A changed build file never uses the old state, but the old state stays valid for the
// old file.
func TestChangedBuildFilesNeedANewPreparation(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.prepare()
	settings := readFile(t, lab.tests, "settings.gradle")
	writeFile(t, lab.tests, "settings.gradle", settings+"// changed\n")
	lab.expectNormalBuild("Gradle preparation scheduled ")
	writeFile(t, lab.tests, "settings.gradle", settings)
	if _, err := lab.build(t.Context()); err != nil || !strings.HasPrefix(lab.logs[0], "Gradle preparation restored ") {
		t.Fatalf("the first state is lost: %v, %v", lab.logs, err)
	}
}

// The switch, an unknown script, a special image and additional build files all lead to
// a normal build.
func TestNoPreparation(t *testing.T) {
	t.Parallel()
	disabled := newLab(t, func(settings *Settings) { settings.Enabled = false })
	disabled.expectNormalBuild()
	unknown := newLab(t, nil)
	unknown.job.BuildConfig.BuildScript += "echo own command\n"
	unknown.expectNormalBuild()
	image := newLab(t, nil)
	image.imageEnv = "GRADLE_OPTS=-Xmx4g"
	image.expectNormalBuild()
	custom := newLab(t, nil)
	writeFile(t, custom.tests, "gradle.properties", "")
	custom.expectNormalBuild()
	for _, lab := range []*lab{disabled, unknown, image, custom} {
		if lab.configureReports != (lab == disabled) {
			t.Error("only the supported exercise should get the standard reporting settings")
		}
		if lab.PrepareNext(); lab.finished != nil || len(lab.containers) != 1 {
			t.Error("started a preparation")
		}
	}
}

// A failed second container means that the state is not used, and the agent waits before
// it tries again.
func TestFailedVerificationIsNotUsed(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.execute = func(_ context.Context, id string) error {
		if id == "2" {
			return errors.New("exit code 1")
		}
		return nil
	}
	lab.prepare()
	if lab.archives() != 0 || !slices.Equal(lab.removed, []string{"1", "2"}) {
		t.Fatal("kept the files of a failed preparation")
	}
	lab.expectNormalBuild()
	if lab.PrepareNext(); len(lab.containers) != 4 {
		t.Fatal("tried again without a delay")
	}
	for _, state := range lab.states {
		if delay := time.Until(state.expires); delay > 10*time.Minute || delay < 9*time.Minute {
			t.Errorf("unexpected delay %s", delay)
		}
		state.expires = time.Now()
	}
	lab.expectNormalBuild("Gradle preparation scheduled ")
}

// The files of the first container are refused before a second container gets them.
func TestUnexpectedStateIsNotUsed(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.state = []byte("no archive")
	lab.prepare()
	if lab.archives() != 0 || len(lab.containers) != 2 {
		t.Fatal("continued with a wrong archive")
	}
	lab.expectNormalBuild()
}

// A bug in the preparation must not end the agent with all its builds. It counts as a
// failed preparation.
func TestPanicDuringAPreparation(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.execute = func(context.Context, string) error { panic("bug in the preparation") }
	lab.prepare()
	if lab.archives() != 0 || !slices.Equal(lab.removed, []string{"1"}) || len(lab.pending) != 0 {
		t.Fatalf("the preparation left something behind, removed %v", lab.removed)
	}
	lab.expectNormalBuild()
	if lab.PrepareNext(); len(lab.containers) != 3 {
		t.Fatal("tried again without a delay")
	}
}

// A job that arrives stops the preparation, and the exercise keeps its place.
func TestInterruptedPreparationStartsAgain(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	running := make(chan struct{})
	lab.execute = func(ctx context.Context, _ string) error {
		close(running)
		<-ctx.Done()
		return ctx.Err()
	}
	lab.expectNormalBuild("Gradle preparation scheduled ")
	lab.PrepareNext()
	<-running
	lab.Interrupt()
	lab.wait()
	if !slices.Equal(lab.removed, []string{"1"}) || lab.archives() != 0 || len(lab.states) != 0 {
		t.Fatal("the interrupted preparation left something behind")
	}
	lab.expectNormalBuild() // still waits
	lab.execute = func(context.Context, string) error { return nil }
	lab.PrepareNext()
	lab.wait()
	if _, err := lab.build(t.Context()); err != nil || !strings.HasPrefix(lab.logs[0], "Gradle preparation restored ") {
		t.Fatalf("not prepared after the interruption: %v, %v", lab.logs, err)
	}
}

// The end of the agent stops a running preparation and leaves nothing behind.
func TestCloseDuringAPreparation(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	running := make(chan struct{})
	lab.execute = func(ctx context.Context, _ string) error {
		close(running)
		<-ctx.Done()
		return nil // the command was successful in the last moment
	}
	lab.expectNormalBuild("Gradle preparation scheduled ")
	lab.PrepareNext()
	<-running
	lab.Close()
	if !slices.Equal(lab.removed, []string{"1"}) || lab.archives() != 0 || len(lab.states) != 0 {
		t.Fatalf("left something behind, removed %v", lab.removed)
	}
	lab.expectNormalBuild()
	if lab.PrepareNext(); len(lab.containers) != 3 {
		t.Fatal("started a preparation after the end")
	}
}

// Docker can create a container although the agent has already lost its interest. The
// agent must still learn the ID.
func TestInterruptWhileDockerCreatesAContainer(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	creating, answer := make(chan struct{}), make(chan struct{})
	lab.expectNormalBuild("Gradle preparation scheduled ")
	lab.onCreate = func(string) error {
		close(creating)
		<-answer
		return nil
	}
	lab.PrepareNext()
	<-creating
	lab.Interrupt()
	time.Sleep(20 * time.Millisecond)
	close(answer)
	lab.wait()
	if !slices.Equal(lab.removed, []string{"1"}) || lab.containers[1].started || len(lab.commands) != 0 {
		t.Fatalf("removed %v", lab.removed)
	}
}

// Without an ID the agent removes the container by its unique name.
func TestLostAnswerOfDocker(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.expectNormalBuild("Gradle preparation scheduled ")
	lab.onCreate = func(string) error { return errors.New("answer lost") }
	lab.PrepareNext()
	lab.wait()
	if !slices.Equal(lab.removed, []string{lab.containers[1].name}) || !strings.HasPrefix(lab.removed[0], "agent-gradle-") {
		t.Fatalf("removed %v", lab.removed)
	}
}

// The same job continues with a new normal container, and the damaged archive is gone.
func TestDamagedArchiveLeadsToANormalBuild(t *testing.T) {
	t.Parallel()
	for name, damage := range map[string]func(*lab, string) error{
		"same size": func(_ *lab, archive string) error {
			file, err := os.OpenFile(archive, os.O_WRONLY, 0)
			if err != nil {
				return err
			}
			defer file.Close()
			_, err = file.WriteAt([]byte("X"), 512)
			return err
		},
		"truncated": func(_ *lab, archive string) error { return os.Truncate(archive, 100) },
		"missing":   func(_ *lab, archive string) error { return os.Remove(archive) },
		"refused by Docker": func(lab *lab, _ string) error {
			lab.onUpload = func(string) error { return errors.New("transfer failed") }
			return nil
		},
	} {
		t.Run(name, func(t *testing.T) {
			lab := newLab(t, nil)
			lab.prepare()
			for _, state := range lab.states {
				if err := damage(lab, state.archive); err != nil {
					t.Fatal(err)
				}
			}
			lab.expectNormalBuild("Gradle preparation unavailable")
			if name != "refused by Docker" && len(lab.containers[3].uploads) != 0 {
				t.Fatal("sent a damaged archive to Docker")
			}
			if len(lab.containers) != 5 || lab.removed[len(lab.removed)-1] != "3" || lab.archives() != 0 {
				t.Fatal("the first container or the archive is still there")
			}
			lab.expectNormalBuild("Gradle preparation scheduled ")
		})
	}
}

// If Docker does not answer during the copy, the job still gets a normal container in
// time.
func TestHangingRestoreLeadsToANormalBuild(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	if lab.restoreLimit != 30*time.Second {
		t.Errorf("unexpected limit %s", lab.restoreLimit)
	}
	lab.prepare()
	lab.restoreLimit = 50 * time.Millisecond
	release := make(chan struct{})
	t.Cleanup(func() { close(release) })
	lab.onUpload = func(string) error {
		<-release
		return nil
	}
	// The time of the job is much longer than the limit, but not endless.
	ctx, cancel := context.WithTimeout(t.Context(), 5*time.Second)
	defer cancel()
	if _, err := lab.build(ctx); err != nil {
		t.Fatalf("the hanging copy used the time of the job: %v", err)
	}
	normal := lab.containers[len(lab.containers)-1]
	if len(lab.containers) != 5 || normal.Image != lab.options.Config.Image || lab.removed[len(lab.removed)-1] != "3" ||
		!strings.HasPrefix(lab.logs[0], "Gradle preparation unavailable") {
		t.Fatalf("not a normal build: %q", lab.logs)
	}
}

// A cancellation is not an error of the state.
func TestCanceledJobDoesNotStartAgain(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.prepare()
	ctx, cancel := context.WithCancel(t.Context())
	lab.onUpload = func(string) error {
		cancel()
		return errors.New("canceled")
	}
	if _, err := lab.build(ctx); !errors.Is(err, context.Canceled) {
		t.Fatalf("unexpected result %v", err)
	}
	if len(lab.containers) != 4 || lab.removed[len(lab.removed)-1] != "3" || lab.archives() != 1 {
		t.Fatal("a canceled job must neither get a second container nor cost the prepared state")
	}
}

// A state is valid for one hour, also if no further build of the exercise arrives.
func TestStatesExpire(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.prepare()
	for _, state := range lab.states {
		if rest := time.Until(state.expires); rest > time.Hour || rest < 59*time.Minute {
			t.Errorf("unexpected lifetime %s", rest)
		}
		state.expires = time.Now()
	}
	if lab.PrepareNext(); lab.archives() != 0 {
		t.Fatal("an idle agent keeps an expired archive")
	}
	lab.expectNormalBuild("Gradle preparation scheduled ")
}

// The disk space, the number of states and the number of waiting exercises have a limit.
func TestLimitsOfTheCache(t *testing.T) {
	t.Parallel()
	directory := t.TempDir()
	cache := New(Settings{Enabled: true, Directory: directory, ContainerExpiry: time.Minute})
	add := func(key string, size int64) string {
		archive := filepath.Join(directory, key)
		writeFile(t, directory, key, "")
		cache.remember(&preparedState{plan: &exercisePlan{key: key + strings.Repeat("0", 16)}, archive: archive,
			size: size, used: time.Now(), expires: time.Now().Add(time.Hour)})
		return archive
	}
	exists := func(archive string) bool {
		_, err := os.Stat(archive)
		return err == nil
	}
	first, second := add("first", 200<<20), add("second", 200<<20)
	cache.states["first"+strings.Repeat("0", 16)].used = time.Now().Add(time.Second)
	add("third", 200<<20)
	if !exists(first) || exists(second) || len(cache.states) != 2 {
		t.Fatal("expected to lose the state that was not used for the longest time")
	}
	cache.states = map[string]*preparedState{}
	for i := range maxStates + 1 {
		add(fmt.Sprintf("small-%d", i), 1)
	}
	if len(cache.states) != maxStates || exists(filepath.Join(directory, "small-0")) {
		t.Fatalf("%d states", len(cache.states))
	}

	lab := newLab(t, nil)
	for lab.job.ExerciseID = range int64(maxPending) {
		lab.expectNormalBuild("Gradle preparation scheduled ")
	}
	lab.job.ExerciseID = maxPending
	lab.expectNormalBuild()
	if len(lab.pending) != maxPending {
		t.Fatalf("%d exercises wait", len(lab.pending))
	}
}

func TestArchiveBudgetIncludesTemporaryFile(t *testing.T) {
	t.Parallel()
	lab := newLab(t, func(s *Settings) { s.MaxBytes = 512 })
	lab.prepare()
	if lab.archives() != 0 || len(lab.containers) != 2 {
		t.Fatal("oversized archive reached verification or was retained")
	}
	lab.expectNormalBuild()

	// Evict the oldest entry only once a new write no longer fits.
	path := filepath.Join(lab.settings.Directory, "previous")
	writeFile(t, lab.settings.Directory, "previous", "previous")
	lab.remember(&preparedState{plan: &exercisePlan{key: "previous"}, archive: path, size: 8, used: time.Now()})
	writer := &archiveWriter{cache: lab.Cache, output: io.Discard}
	if _, err := writer.Write(make([]byte, 504)); err != nil || lab.archives() != 1 {
		t.Fatalf("evicted before reaching the limit: %v", err)
	}
	if _, err := writer.Write(make([]byte, 8)); err != nil || lab.archives() != 0 {
		t.Fatalf("failed to evict at the limit: %v", err)
	}
	if n, err := writer.Write([]byte("X")); err == nil || n != 0 {
		t.Fatal("wrote past the budget")
	}
}

func TestDiskPressureSkipsPreparation(t *testing.T) {
	t.Parallel()
	for _, cause := range []string{"reserve", "Docker data directory", "another restore"} {
		t.Run(cause, func(t *testing.T) {
			lab := newLab(t, func(s *Settings) { s.MinFreeBytes = 1 })
			switch cause {
			case "reserve":
				lab.settings.MinFreeBytes = 1 << 60
			case "Docker data directory":
				lab.dockerRoot = filepath.Join(lab.tests, "missing")
			case "another restore":
				lab.restoring = 1 << 60
			}
			lab.prepare()
			if lab.archives() != 0 || len(lab.containers) != 1 {
				t.Fatal("started a probe despite disk pressure")
			}
			lab.expectNormalBuild()
		})
	}
}

func TestPressureReclaimsPreparedArchives(t *testing.T) {
	t.Parallel()
	for _, event := range []string{"job", "idle"} {
		t.Run(event, func(t *testing.T) {
			lab := newLab(t, func(s *Settings) { s.MinFreeBytes = 1; s.Expiry = 5 * time.Minute })
			lab.prepare()
			if lab.archives() != 1 {
				t.Fatal("no state prepared")
			}
			for _, state := range lab.states {
				if state.expires.Sub(state.used) != 5*time.Minute || state.dockerRoot != lab.dockerRoot {
					t.Fatal("ignored expiry or Docker filesystem")
				}
			}
			lab.settings.MinFreeBytes = 1 << 60
			if event == "idle" {
				lab.PrepareNext()
			} else {
				lab.expectNormalBuild()
			}
			if lab.archives() != 0 {
				t.Fatal("archive left on disk under pressure")
			}
		})
	}
}

func TestUnusualSourceDirectoryUsesNormalBuild(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.prepare()
	source := filepath.Join(lab.assignment, "src")
	if err := os.Remove(source); err != nil {
		t.Fatal(err)
	}
	lab.expectNormalBuild()
	writeFile(t, lab.assignment, "src", "file")
	lab.expectNormalBuild()
	if err := os.Remove(source); err != nil {
		t.Fatal(err)
	}
	if err := os.Symlink(t.TempDir(), source); err != nil {
		t.Fatal(err)
	}
	lab.expectNormalBuild()
}

func TestFreeSpaceAccountsForInodes(t *testing.T) {
	disk := syscall.Statfs_t{Bavail: 4, Bsize: 4096, Files: 200000, Ffree: maxArchiveFiles}
	if !enoughSpace(disk, 4*4096, maxArchiveFiles) || enoughSpace(disk, 4*4096+1, maxArchiveFiles) ||
		enoughSpace(disk, 4*4096, 2*maxArchiveFiles) {
		t.Fatal("did not account for available bytes and inodes")
	}
}

func TestRestoreHoldsItsArchiveBudget(t *testing.T) {
	t.Parallel()
	lab := newLab(t, nil)
	lab.prepare()
	for _, state := range lab.states {
		lab.settings.MaxBytes = state.size
	}
	lab.onUpload = func(string) error {
		// The Docker request is still in progress. Neither eviction nor expiry
		// can release its space before the last reader closes the archive.
		writer := &archiveWriter{cache: lab.Cache, output: io.Discard}
		if n, err := writer.Write([]byte("X")); err == nil || n != 0 {
			t.Error("reused the space of an open archive")
		}
		lab.Cache.mutex.Lock()
		defer lab.Cache.mutex.Unlock()
		for _, state := range lab.states {
			state.expires = time.Now()
		}
		lab.expire()
		if lab.archives() != 1 {
			t.Error("removed an open archive")
		}
		return nil
	}
	if _, err := lab.build(t.Context()); err != nil {
		t.Fatal(err)
	}
	if lab.archives() != 0 || lab.restoring != 0 || lab.copies != 0 {
		t.Fatal("retained an expired archive or reservation")
	}
}
