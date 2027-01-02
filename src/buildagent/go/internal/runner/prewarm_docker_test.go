//go:build integration

package runner

import (
	"context"
	"fmt"
	"net/http"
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
)

// Test the same offline Java grading scenario as GradlePrewarmedDockerTest.
// Use a local image containing the distribution named by the template.
func TestSingleUsePrewarmedGradle(t *testing.T) {
	image := os.Getenv("ARTEMIS_GRADLE_PREWARM_TEST_IMAGE")
	if image == "" {
		t.Skip("set ARTEMIS_GRADLE_PREWARM_TEST_IMAGE to a locally installed grading image")
	}
	ctx, cancel := context.WithTimeout(t.Context(), 3*time.Minute)
	defer cancel()
	root := t.TempDir()
	run := func(name string, args ...string) string {
		t.Helper()
		cmd := exec.CommandContext(ctx, name, args...)
		cmd.Dir = root
		cmd.Env = append(os.Environ(), "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1", "GIT_AUTHOR_NAME=Fixture", "GIT_AUTHOR_EMAIL=test@example.org", "GIT_COMMITTER_NAME=Fixture", "GIT_COMMITTER_EMAIL=test@example.org")
		output, err := cmd.CombinedOutput()
		if err != nil {
			t.Fatalf("%s %v: %v %s", name, args, err, output)
		}
		return strings.TrimSpace(string(output))
	}
	write := func(name, content string) {
		t.Helper()
		file := filepath.Join(root, name)
		if err := os.MkdirAll(filepath.Dir(file), 0700); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(file, []byte(content), 0600); err != nil {
			t.Fatal(err)
		}
	}
	settings, job, _ := warmJob(t, false)
	wrapper := wrapperTemplate
	if historical := os.Getenv("ARTEMIS_GRADLE_PREWARM_TEST_WRAPPER"); historical != "" {
		wrapper = historical
		job.BuildConfig.BuildScript = markedScript(t, "split", false)
	}
	for _, file := range []string{"gradlew", "gradle/wrapper/gradle-wrapper.properties", "gradle/wrapper/gradle-wrapper.jar"} {
		content, err := os.ReadFile(filepath.Join(wrapper, file))
		if err != nil {
			t.Fatal(err)
		}
		write("test/"+file, string(content))
	}
	write("sub/src/Answer.java", "class Answer { static int answer() { return 42; } }")
	write("test/grader/Grader.java", "class Grader { public static void main(String[] args) { if (Answer.answer() != 42) throw new AssertionError(); } }")
	write("test/settings.gradle", "rootProject.name = 'grading'")
	write("test/build.gradle", `
plugins { id 'java' }
sourceSets.main.java.srcDirs = ['assignment/src', 'grader']
tasks.register('grade', JavaExec) {
    classpath = sourceSets.main.runtimeClasspath
    mainClass = 'Grader'
    doLast {
        assert System.getenv('SCRIPT').contains('# Artemis: use prewarmed Gradle')
        assert file('/tmp/grading-job').createNewFile()
        println 'passed in daemon ' + ProcessHandle.current().pid()
    }
}
tasks.named('test') { dependsOn 'grade' }`)
	for _, repo := range []string{"sub", "test"} {
		git := "git/P/p-" + repo + ".git"
		run("git", "init", "-b", "main", repo)
		run("git", "-C", repo, "add", "--force", ".")
		run("git", "-C", repo, "commit", "-m", "fixture")
		run("git", "clone", "--bare", repo, git)
		run("git", "-C", git, "update-server-info")
	}
	server := httptest.NewServer(http.FileServer(http.Dir(root)))
	defer server.Close()
	origin, _ := url.Parse(server.URL)
	settings.Git = config.Git{URL: origin, CheckoutPath: filepath.Join(root, "jobs"), Timeout: 10 * time.Second}
	settings.LogChars, settings.LogLines = 1024, 1000
	settings.Docker.URI = run("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}")
	settings.Docker.Architecture = runtime.GOARCH
	settings.Docker.Prefix = fmt.Sprintf("artemis-pool-it-%d-", time.Now().UnixNano())
	settings.Docker.AllowedNetworks = []string{"none"}
	settings.Docker.PrewarmImages = []string{image}
	settings.Docker.DiskThreshold = 1
	job.BuildConfig.DockerImage = image
	runner, err := New(ctx, settings)
	if err != nil {
		t.Fatal(err)
	}
	defer runner.Close()
	runner.PrewarmGradle(ctx)
	runner.pool.tasks.Wait()
	if len(runner.pool.ready) != 1 {
		t.Fatal("no spare after warmup")
	}
	id := runner.pool.ready[0].id
	// Simulate a full Docker filesystem without writing any large files.
	profile := runner.pool.ready[0].target.profile
	exit, err := runner.exec(ctx, id, &buildLogs{}, nil, "sh", "-ec", warmGradle, "artemis-gradle-warmup", profile.distribution, profile.jvmOptions, "2199023254528")
	if err != nil || exit != 75 {
		t.Fatalf("expected low-space exit, got %d: %v", exit, err)
	}
	pid := run("docker", "exec", id, "sh", "-c", "jps -l | awk '/org.gradle.launcher.daemon.bootstrap.GradleDaemon/ {print $1}'")
	if pid == "" {
		t.Fatal("no Gradle daemon")
	}
	for _, scenario := range []string{"warm", "empty", "changed-quota"} {
		if scenario == "changed-quota" {
			runner.PrewarmGradle(ctx)
			runner.pool.tasks.Wait()
			if len(runner.pool.ready) != 1 {
				t.Fatal("pool did not refill")
			}
			run("docker", "update", "--cpu-quota", "100000", runner.pool.ready[0].id)
		}
		warm := scenario == "warm"
		job.ID = "grading-" + scenario
		started := time.Now()
		outcome := runner.Run(ctx, job, &Progress{})
		var log strings.Builder
		for _, entry := range outcome.Logs {
			log.WriteString(entry.Log)
		}
		text := log.String()
		if outcome.Err != nil || outcome.Result.BuildScriptExitCode == nil || *outcome.Result.BuildScriptExitCode != 0 ||
			strings.Contains(text, "Using a prewarmed Gradle container") != warm || !strings.Contains(text, "passed in daemon ") ||
			warm && !strings.Contains(text, "passed in daemon "+pid+"\n") {
			t.Fatalf("%s: %v, daemon %s, log %s", scenario, outcome.Err, pid, text)
		}
		t.Logf("%s: %v", scenario, time.Since(started))
	}
	for deadline := time.Now().Add(10 * time.Second); run("docker", "ps", "-aq", "--filter", "name="+settings.Docker.Prefix) != ""; time.Sleep(100 * time.Millisecond) {
		if time.Now().After(deadline) {
			t.Fatal("job container left behind")
		}
	}
}
