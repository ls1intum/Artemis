//go:build integration

package gradle_test

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io/fs"
	"log/slog"
	"net/http/cgi"
	"net/http/httptest"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime"
	"slices"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

// templates are the Java templates of Artemis in the same repository.
const templates = "../../../../main/resources/templates/java/"

// agentLog keeps the log of the agent, because only there it says when a preparation is
// ready.
type agentLog struct {
	mutex   sync.Mutex
	content bytes.Buffer
}

// Write adds a line. Several exercises write at the same time.
func (log *agentLog) Write(line []byte) (int, error) {
	log.mutex.Lock()
	defer log.mutex.Unlock()
	return log.content.Write(line)
}

// contains searches the whole log.
func (log *agentLog) contains(text string) bool {
	log.mutex.Lock()
	defer log.mutex.Unlock()
	return strings.Contains(log.content.String(), text)
}

// exercise is the current Java template of Artemis in real Git repositories, with a
// build agent of its own.
type exercise struct {
	*testing.T
	root   string
	prefix string // of the containers
	agent  *runner.Runner
	job    model.Job
	log    *agentLog
}

// run executes a program in the directory of the exercise.
func (exercise *exercise) run(name string, arguments ...string) string {
	exercise.Helper()
	command := exec.CommandContext(exercise.Context(), name, arguments...)
	command.Dir = exercise.root
	command.Env = append(os.Environ(), "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1",
		"GIT_AUTHOR_NAME=Fixture", "GIT_AUTHOR_EMAIL=test@example.org", "GIT_COMMITTER_NAME=Fixture",
		"GIT_COMMITTER_EMAIL=test@example.org")
	output, err := command.CombinedOutput()
	if err != nil {
		exercise.Fatalf("%s %v: %v: %s", name, arguments, err, output)
	}
	return strings.TrimSpace(string(output))
}

// change replaces a text in a file and pushes the result.
func (exercise *exercise) change(repository, file, old, replacement string) {
	exercise.Helper()
	path := filepath.Join(exercise.root, repository, file)
	content, err := os.ReadFile(path)
	if err != nil || !strings.Contains(string(content), old) {
		exercise.Fatalf("%s does not contain %q: %v", file, old, err)
	}
	if err = os.WriteFile(path, []byte(strings.Replace(string(content), old, replacement, 1)), 0600); err != nil {
		exercise.Fatal(err)
	}
	exercise.push(repository)
}

// push commits all files of a repository and publishes them for the agent.
func (exercise *exercise) push(repository string) {
	exercise.Helper()
	exercise.run("git", "-C", repository, "add", "--all", "--force")
	exercise.run("git", "-C", repository, "commit", "--quiet", "--message", "change")
	exercise.run("git", "-C", repository, "push", "--quiet", "../git/P/p-"+repository+".git", "HEAD:main")
}

// copyTemplate copies a directory of the templates and replaces the package name.
func (exercise *exercise) copyTemplate(source, target string) {
	exercise.Helper()
	files := os.DirFS(templates + source)
	replacer := strings.NewReplacer("${packageNameFolder}", "de/example", "${packageName}", "de.example", "${exerciseNamePomXml}", "Example")
	err := fs.WalkDir(files, ".", func(path string, entry fs.DirEntry, err error) error {
		if err != nil || entry.IsDir() {
			return err
		}
		content, err := fs.ReadFile(files, path)
		if err != nil {
			return err
		}
		if !strings.HasSuffix(path, ".jar") {
			content = []byte(replacer.Replace(string(content)))
		}
		file := filepath.Join(exercise.root, target, replacer.Replace(path))
		if err = os.MkdirAll(filepath.Dir(file), 0700); err != nil {
			return err
		}
		return os.WriteFile(file, content, 0600)
	})
	if err != nil {
		exercise.Fatal(err)
	}
}

// newExercise creates the repositories with the solution as the submission and starts a
// runner that prepares exercises.
func newExercise(t *testing.T, script string, log *agentLog, poolSize int) *exercise {
	t.Helper()
	exercise := &exercise{T: t, root: t.TempDir(), prefix: fmt.Sprintf("artemis-gradle-it-%s-%d-", script, time.Now().UnixNano()), log: log}
	for _, repository := range []string{"assignment", "tests"} {
		exercise.run("git", "init", "--quiet", "--bare", "-b", "main", "git/P/p-"+repository+".git")
		exercise.run("git", "init", "--quiet", "-b", "main", repository)
	}
	analysis := strings.HasSuffix(script, "analysis")
	exercise.copyTemplate("plain_gradle/solution", "assignment")
	exercise.copyTemplate("solution", "assignment")
	exercise.push("assignment")
	gradle.CopyTestTemplate(t, filepath.Join(exercise.root, "tests"), analysis)
	for _, kind := range []string{"behavior", "structural"} {
		exercise.copyTemplate("test/testFiles/"+kind, "tests/test/de/example")
	}
	exercise.push("tests")

	server := httptest.NewServer(&cgi.Handler{Path: filepath.Join(exercise.run("git", "--exec-path"), "git-http-backend"), Root: "/git",
		Env: []string{"GIT_PROJECT_ROOT=" + filepath.Join(exercise.root, "git"), "GIT_HTTP_EXPORT_ALL=1"}})
	t.Cleanup(server.Close)
	origin, _ := url.Parse(server.URL)
	agent, err := runner.New(t.Context(), config.Config{Name: "agent", Slots: 1,
		Git: config.Git{URL: origin, CheckoutPath: filepath.Join(exercise.root, "jobs"), Timeout: 10 * time.Second},
		Docker: config.Docker{URI: exercise.run("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"),
			Prefix: exercise.prefix, Architecture: runtime.GOARCH,
			PrewarmSize: poolSize, PrewarmImages: []string{currentImage(t)},
			PullTimeout: 5 * time.Minute, StallTimeout: time.Minute, ContainerExpiry: 5 * time.Minute, GradleCache: true},
		LogLines: 10000, LogChars: 1024, FeedbackChars: 20000})
	if err != nil {
		t.Fatal(err)
	}
	exercise.agent = agent
	t.Cleanup(func() {
		agent.Close()
		// A finished container ends by itself within half a second.
		for deadline := time.Now().Add(10 * time.Second); ; time.Sleep(200 * time.Millisecond) {
			left, err := exec.Command("docker", "ps", "--all", "--quiet", "--filter", "name="+exercise.prefix).Output()
			if err == nil && len(left) == 0 {
				break
			}
			if time.Now().After(deadline) {
				t.Errorf("containers left behind: %s %v", left, err)
				break
			}
		}
		if archives, _ := filepath.Glob(filepath.Join(exercise.root, "jobs", "agent", "*")); len(archives) != 0 {
			t.Errorf("files left behind: %v", archives)
		}
	})
	exercise.job = model.Job{BuildAgent: model.NewAgent("agent", "member", "agent"), CloneToken: new("synthetic"), CourseID: 1, ExerciseID: 2,
		RepositoryInfo: model.RepositoryInfo{AssignmentRepositoryURI: server.URL + "/git/P/p-assignment.git",
			TestRepositoryURI: new(server.URL + "/git/P/p-tests.git")},
		BuildConfig: model.BuildConfig{BuildScript: gradle.GeneratedScript(t, script), DockerImage: currentImage(t),
			ProgrammingLanguage: "JAVA", ProjectType: "PLAIN_GRADLE", ScaEnabled: analysis,
			// The core sends absolute paths.
			ResultPaths: []string{"/var/tmp/testing-dir/**/test-results/test/*.xml", "/var/tmp/testing-dir/target/spotbugsXml.xml",
				"/var/tmp/testing-dir/target/checkstyle-result.xml", "/var/tmp/testing-dir/target/pmd.xml"}}}
	return exercise
}

// currentImage reads the default image for Java from the configuration of Artemis.
func currentImage(t *testing.T) string {
	t.Helper()
	content, err := os.ReadFile("../../../../main/resources/config/application.yml")
	if err != nil {
		t.Fatal(err)
	}
	image := regexp.MustCompile(`ls1tum/artemis-maven-template:java25-[0-9]+`).Find(content)
	if image == nil {
		t.Fatal("the default image for Java has changed")
	}
	return string(image)
}

// feedback ignores ordering and timing, but preserves test classes, messages,
// results and the details of each analysis finding.
func feedback(t *testing.T, result model.BuildResult) string {
	t.Helper()
	var entries []string
	add := func(kind string, item any) {
		content, err := json.Marshal(item)
		if err != nil {
			t.Fatal(err)
		}
		entries = append(entries, kind+" "+string(content))
	}
	add("exit", result.BuildScriptExitCode)
	tests := result.Jobs[0]
	for _, test := range tests.SuccessfulTests {
		add("passed", test)
	}
	for _, test := range tests.FailedTests {
		add("failed", test)
	}
	for _, report := range result.StaticCodeAnalysisReports {
		add("report", report.Tool)
		for _, issue := range report.Issues {
			add(string(report.Tool), issue)
		}
	}
	slices.Sort(entries)
	return strings.Join(entries, "\n")
}

// build runs one job. It checks how often Gradle reused its configuration and returns
// the log, the number of passed and failed tests and the number of analysis findings.
func (exercise *exercise) build(reused int) (log string, results [3]int, details string) {
	exercise.Helper()
	exercise.job.ID = fmt.Sprintf("fixture-%d", time.Now().UnixNano())
	outcome := exercise.agent.Run(exercise.Context(), exercise.job, &runner.Progress{})
	var text strings.Builder
	for _, entry := range outcome.Logs {
		text.WriteString(entry.Log)
	}
	log = text.String()
	if outcome.Err != nil {
		exercise.Fatalf("build: %v, log: %s", outcome.Err, log)
	}
	if count := strings.Count(log, "Reusing configuration cache."); count != reused {
		exercise.Fatalf("Gradle reused its configuration %d times instead of %d, log: %s", count, reused, log)
	}
	results = [3]int{len(outcome.Result.Jobs[0].SuccessfulTests), len(outcome.Result.Jobs[0].FailedTests)}
	for _, report := range outcome.Result.StaticCodeAnalysisReports {
		results[2] += len(report.Issues)
	}
	return log, results, feedback(exercise.T, outcome.Result)
}

// scheduled returns the name of the preparation that a build has requested.
func (exercise *exercise) scheduled(log string) string {
	exercise.Helper()
	match := regexp.MustCompile(`Gradle preparation scheduled ([0-9a-f]{16})`).FindStringSubmatch(log)
	if match == nil {
		exercise.Fatalf("no preparation scheduled, log: %s", log)
	}
	return match[1]
}

// waitFor polls a condition.
func (exercise *exercise) waitFor(what string, condition func() bool) {
	exercise.Helper()
	for deadline := time.Now().Add(4 * time.Minute); !condition(); time.Sleep(200 * time.Millisecond) {
		if time.Now().After(deadline) {
			exercise.Fatalf("waited too long for %s", what)
		}
	}
}

// prepare offers a free slot and waits until the exercise is ready. Like the agent, it
// repeats the offer, because an interrupted preparation needs a moment to end.
func (exercise *exercise) prepare(name string) {
	exercise.Helper()
	exercise.waitFor("the preparation", func() bool {
		exercise.agent.PrepareWhenIdle()
		return exercise.log.contains(name)
	})
	if !exercise.log.contains("Gradle preparation ready " + name) {
		exercise.Fatalf("the preparation failed: %s", exercise.log.content.String())
	}
}

// TestPreparedExercise builds the current Java template with real containers, once for
// each way in which the agent starts Gradle.
func TestPreparedExercise(t *testing.T) {
	log := &agentLog{}
	previous := slog.Default()
	slog.SetDefault(slog.New(slog.NewTextHandler(log, nil)))
	t.Cleanup(func() { slog.SetDefault(previous) })

	t.Run("several phases", func(t *testing.T) {
		t.Parallel()
		exercise := newExercise(t, "standard-analysis", log, 0)
		first, normal, baseline := exercise.build(0)
		if normal[0] == 0 || normal[1] != 0 || normal[2] == 0 {
			t.Fatalf("unexpected results %v of the normal build, log: %s", normal, first)
		}
		// A job needs the slot while Gradle runs. The exercise waits and the container
		// disappears.
		exercise.agent.PrepareWhenIdle()
		running := func() bool {
			return exercise.run("docker", "ps", "--quiet", "--filter", "name="+exercise.prefix+"gradle-") != ""
		}
		exercise.waitFor("the first container", running)
		time.Sleep(3 * time.Second)
		exercise.agent.InterruptPreparation()
		exercise.waitFor("the end of the preparation", func() bool { return !running() })
		if exercise.log.contains(exercise.scheduled(first)) {
			t.Fatal("the interrupted preparation has a result")
		}
		exercise.prepare(exercise.scheduled(first))
		if second, prepared, actual := exercise.build(3); actual != baseline || prepared != normal || !strings.Contains(second, "Gradle preparation restored") {
			t.Fatalf("results %v instead of %v, log: %s", prepared, normal, second)
		}
		// The build compiles the submission and not something from the preparation.
		exercise.change("assignment", "src/de/example/BubbleSort.java", "> 0", "< 0")
		third, wrong, actual := exercise.build(3)
		exercise.job.ExerciseID++ // same submission without a prepared state
		_, cold, expected := exercise.build(0)
		exercise.job.ExerciseID--
		if wrong != cold || actual != expected || wrong[1] == 0 || wrong[0]+wrong[1] != normal[0] {
			t.Fatalf("results %v of a wrong submission, log: %s", wrong, third)
		}
		// Ares must still reject a class in a reserved package. Compare the
		// actual feedback and findings, including the forced analysis phase.
		file := filepath.Join(exercise.root, "assignment", "src", "ReservedInput.java")
		if err := os.WriteFile(file, []byte("package metatest; public class ReservedInput {public int number=42;}\n"), 0600); err != nil {
			t.Fatal(err)
		}
		exercise.push("assignment")
		rejected, prepared, actual := exercise.build(3)
		exercise.job.ExerciseID++
		normalLog, cold, expected := exercise.build(0)
		exercise.job.ExerciseID--
		const reason = "rejected student output"
		if !strings.Contains(rejected, reason) || !strings.Contains(normalLog, reason) || prepared[0]+prepared[1] != 0 || prepared[2] == 0 || prepared != cold || actual != expected {
			t.Fatalf("reserved package: prepared %v, normal %v, same feedback %v, rejection %v/%v", prepared, cold, actual == expected, strings.Contains(rejected, reason), strings.Contains(normalLog, reason))
		}
		// Check the reports themselves, even if a tool happens to find no issues.
		for _, tool := range []string{"CHECKSTYLE", "PMD", "SPOTBUGS"} {
			if !strings.Contains(actual, `report "`+tool+`"`) {
				t.Errorf("missing %s report on Ares rejection", tool)
			}
		}
		for _, output := range []string{normalLog, rejected} {
			before, analysis, found := strings.Cut(output, "executing static_code_analysis")
			if !found || !strings.Contains(analysis, reason) || !strings.Contains(before, reason) {
				t.Fatal("expected Ares rejection before tests and again in the forced analysis phase")
			}
			for _, task := range []string{"checkstyleMain", "pmdMain", "spotbugsMain"} {
				index := strings.Index(analysis, "> Task :"+task)
				if index < 0 || index > strings.Index(analysis, "> Task :verifyAresReservedPackagesV2 FAILED") {
					t.Errorf("missing or interrupted %s task", task)
				}
			}
		}
		if err := os.Remove(file); err != nil {
			t.Fatal(err)
		}
		exercise.push("assignment")
		// A change of a build file needs a new preparation.
		exercise.change("tests", "build.gradle", "version = '1.0.0'", "version = '1.0.1'")
		if changed, _, _ := exercise.build(0); exercise.scheduled(changed) == exercise.scheduled(first) {
			t.Fatal("the changed exercise has the same name")
		}
	})

	t.Run("earlier split compilation failures", func(t *testing.T) {
		exercise := newExercise(t, "split", log, 0)
		first, normal, _ := exercise.build(0)
		if normal[0] == 0 || normal[1] != 0 {
			t.Fatalf("unexpected results %v of the normal build, log: %s", normal, first)
		}
		exercise.prepare(exercise.scheduled(first))
		checkFailure := func(task string) {
			t.Helper()
			// Only the compile phase should run. Compare with the same submission on a fresh exercise.
			preparedLog, prepared, actual := exercise.build(1)
			exercise.job.ExerciseID++
			ordinaryLog, ordinary, expected := exercise.build(0)
			exercise.job.ExerciseID--
			if !strings.Contains(preparedLog, "Gradle preparation restored") || prepared != ordinary || prepared[0]+prepared[1] != 0 || actual != expected {
				t.Fatalf("%s: prepared %v, ordinary %v, same feedback %v", task, prepared, ordinary, actual == expected)
			}
			for _, output := range []string{preparedLog, ordinaryLog} {
				if !strings.Contains(output, "Execution failed for task ':"+task+"'") || !strings.Contains(output, ".java:") || !strings.Contains(output, "error:") {
					t.Fatalf("missing compiler diagnostic for %s, log: %s", task, output)
				}
			}
		}
		exercise.change("assignment", "src/de/example/BubbleSort.java", "> 0)", "> )")
		checkFailure("compileJava")
		exercise.change("assignment", "src/de/example/BubbleSort.java", "> )", "> 0)")
		// The submission is internally consistent but no longer exposes the method used by the tests.
		for _, name := range []string{"SortStrategy", "MergeSort", "BubbleSort", "Context"} {
			exercise.change("assignment", "src/de/example/"+name+".java", "performSort(", "renamedSort(")
		}
		checkFailure("compileTestJava")
	})

	t.Run("single phase", func(t *testing.T) {
		t.Parallel()
		exercise := newExercise(t, "legacy", log, 0)
		first, normal, baseline := exercise.build(0)
		if normal[0] == 0 || normal[1] != 0 {
			t.Fatalf("unexpected results %v of the normal build, log: %s", normal, first)
		}
		exercise.prepare(exercise.scheduled(first))
		if second, prepared, actual := exercise.build(1); actual != baseline || prepared != normal || !strings.Contains(second, "Gradle preparation restored") {
			t.Fatalf("results %v instead of %v, log: %s", prepared, normal, second)
		}
		// More than 16 MiB across the two streams used to hide a whole JUnit report,
		// including the assertion that should have cost the student points.
		const verboseTest = `class VerboseTest {
    @org.junit.jupiter.api.Test void verboseFailure() {
        String chunk = "x".repeat(8192);
        for (int i = 0; i < 1152; i++) {
            System.out.println(chunk);
            System.err.println(chunk);
        }
        org.junit.jupiter.api.Assertions.fail("meaningful assertion");
    }
}`
		file := filepath.Join(exercise.root, "tests", "test", "VerboseTest.java")
		if err := os.WriteFile(file, []byte(verboseTest), 0600); err != nil {
			t.Fatal(err)
		}
		exercise.push("tests")
		_, prepared, actual := exercise.build(1)
		if prepared[0] != normal[0] || prepared[1] != 1 || !strings.Contains(actual, "meaningful assertion") {
			t.Fatalf("missing assertion in prepared build with verbose output: %v", prepared)
		}
		// A damaged archive leads to a normal build of the same job.
		archives, err := filepath.Glob(filepath.Join(exercise.root, "jobs", "agent", "gradle-*.tar"))
		if err != nil || len(archives) != 1 {
			t.Fatalf("expected one archive: %v, %v", archives, err)
		}
		if err = os.Truncate(archives[0], 1000); err != nil {
			t.Fatal(err)
		}
		if third, results, ordinary := exercise.build(0); actual != ordinary || results != prepared || !strings.Contains(third, "Gradle preparation unavailable") {
			t.Fatalf("verbose test after archive damage: prepared %v, normal %v, same feedback %v", prepared, results, actual == ordinary)
		}
	})
}

// Real Git checkouts and Docker containers exercise both optimizations on the same job.
func TestPrewarmPreparedExercise(t *testing.T) {
	log := &agentLog{}
	previous := slog.Default()
	slog.SetDefault(slog.New(slog.NewTextHandler(log, nil)))
	t.Cleanup(func() { slog.SetDefault(previous) })
	exercise := newExercise(t, "standard", log, 1)
	exercise.job.BuildConfig.BuildScript = strings.Replace(exercise.job.BuildConfig.BuildScript, "#!/usr/bin/env bash\n", "#!/usr/bin/env bash\n# Artemis: use prewarmed Gradle\n", 1)
	exercise.job.BuildConfig.DockerRunConfig = &model.DockerRunConfig{Network: new("bridge")}
	const hit = "Using a prewarmed Gradle container"
	warm := func() string {
		exercise.agent.PrewarmGradle(t.Context())
		var id string
		exercise.waitFor("prewarmed Gradle", func() bool {
			id = exercise.run("docker", "ps", "--quiet", "--filter", "name="+exercise.prefix+"gradle-prewarm-")
			return id != "" && log.contains("container="+id)
		})
		return id
	}
	warm()
	first, normal, baseline := exercise.build(0)
	if !strings.Contains(first, hit) || normal[0] == 0 || normal[1] != 0 {
		t.Fatalf("first build: %v %s", normal, first)
	}
	exercise.prepare(exercise.scheduled(first))
	id := warm()
	start := time.Now()
	second, prepared, actual := exercise.build(2)
	t.Logf("combined build took %s", time.Since(start))
	if !strings.Contains(second, hit) || !strings.Contains(second, "Gradle preparation restored "+exercise.scheduled(first)) || strings.Contains(second, "Starting a Gradle Daemon") || actual != baseline || prepared != normal {
		t.Fatalf("combined build: %v %s", prepared, second)
	}
	exercise.waitFor("single-use disposal", func() bool {
		return exercise.run("docker", "ps", "-aq", "--filter", "id="+id) == ""
	})
	warm()
	exercise.job.ExerciseID++
	other, _, _ := exercise.build(0)
	if strings.Contains(other, hit) || exercise.scheduled(other) == exercise.scheduled(first) {
		t.Fatal("a spare crossed the exercise boundary")
	}
}
