package runner

import (
	"context"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/api/types/network"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

const wrapperTemplate = "../../../../main/resources/templates/java/test/gradle/projectTemplate"

func markedScript(t *testing.T, analysis bool) string {
	t.Helper()
	name := "standard"
	if analysis {
		name += "-analysis"
	}
	script, err := os.ReadFile("../gradle/testdata/" + name + ".sh")
	if err != nil {
		t.Fatal(err)
	}
	return strings.Replace(string(script), "#!/usr/bin/env bash\n", "#!/usr/bin/env bash\n# Artemis: use prewarmed Gradle\n", 1)
}

func warmJob(t *testing.T, analysis bool) (config.Config, model.Job, []repository) {
	t.Helper()
	settings := config.Config{Name: "agent", Slots: 1, Docker: config.Docker{PrewarmImage: "grader:25", PrewarmSize: 1, Prefix: "test-", DefaultNetwork: "none"}}
	job := exampleJob()
	job.BuildConfig = model.BuildConfig{DockerImage: settings.Docker.PrewarmImage, ProgrammingLanguage: "JAVA", ProjectType: "PLAIN_GRADLE", ScaEnabled: analysis, BuildScript: markedScript(t, analysis), DockerRunConfig: &model.DockerRunConfig{Network: new("none")}}
	repos := []repository{{role: assignmentRole, checkout: testingDirectory + "/assignment", slug: "assignment"}, {role: testRole, checkout: testingDirectory, directory: wrapperTemplate, slug: "tests"}}
	return settings, job, repos
}

func TestPrewarmProfile(t *testing.T) {
	t.Parallel()
	for _, analysis := range []bool{false, true} {
		settings, job, repos := warmJob(t, analysis)
		for _, project := range []model.Project{"PLAIN_GRADLE", "GRADLE_GRADLE"} {
			job.BuildConfig.ProjectType = project
			options, err := containerOptions(settings.Docker, job)
			if err != nil || !matchesPrewarm(settings, job, options, repos) {
				t.Fatalf("standard %v %v not accepted: %v", project, analysis, err)
			}
		}
	}
	for name, change := range map[string]func(*config.Config, *model.BuildConfig, []repository){
		"marker only": func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.BuildScript += "echo changed\n" },
		"unmarked": func(_ *config.Config, b *model.BuildConfig, _ []repository) {
			b.BuildScript = strings.Replace(b.BuildScript, "# Artemis: use prewarmed Gradle\n", "", 1)
		},
		"analysis":   func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.ScaEnabled = true },
		"sequential": func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.SequentialTestRunsEnabled = true },
		"project":    func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.ProjectType = "PLAIN_MAVEN" },
		"network": func(_ *config.Config, b *model.BuildConfig, _ []repository) {
			b.DockerRunConfig.Network = new("bridge")
		},
		"restricted job": func(c *config.Config, _ *model.BuildConfig, _ []repository) { c.Docker.DefaultNetwork = "bridge" },
		"cpu":            func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.DockerRunConfig.CPUCount = 1 },
		"memory":         func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.DockerRunConfig.Memory = 512 },
		"image":          func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.DockerImage = "grader:26" },
		"environment": func(_ *config.Config, b *model.BuildConfig, _ []repository) {
			b.DockerRunConfig.Env = []string{"JAVA_TOOL_OPTIONS=other"}
		},
		"proxy": func(c *config.Config, _ *model.BuildConfig, _ []repository) {
			c.Docker.Proxy = []string{"HTTP_PROXY=http://proxy"}
		},
		"layout": func(_ *config.Config, _ *model.BuildConfig, r []repository) {
			r[0].checkout = testingDirectory + "/other"
		},
	} {
		t.Run(name, func(t *testing.T) {
			settings, job, repos := warmJob(t, false)
			change(&settings, &job.BuildConfig, repos)
			opts, err := containerOptions(settings.Docker, job)
			if err != nil || matchesPrewarm(settings, job, opts, repos) {
				t.Fatalf("profile mismatch: %v", err)
			}
		})
	}
}

func TestPrewarmRequiresCompleteWrapper(t *testing.T) {
	t.Parallel()
	for _, name := range []string{"gradlew", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"} {
		root := t.TempDir()
		if err := os.CopyFS(root, os.DirFS(wrapperTemplate)); err != nil {
			t.Fatal(err)
		}
		if !matchesWrapper(root) {
			t.Fatal("shipped wrapper rejected")
		}
		file := filepath.Join(root, name)
		if err := os.WriteFile(file, []byte("changed"), 0600); err != nil {
			t.Fatal(err)
		}
		if matchesWrapper(root) {
			t.Fatalf("accepted modified %s", name)
		}
		if err := os.Remove(file); err != nil {
			t.Fatal(err)
		}
		target, err := filepath.Abs(filepath.Join(wrapperTemplate, name))
		if err != nil {
			t.Fatal(err)
		}
		if err = os.Symlink(target, file); err != nil {
			t.Fatal(err)
		}
		if matchesWrapper(root) {
			t.Fatalf("accepted link %s", name)
		}
	}
}

func TestOnlyOneJobCanReserveASpare(t *testing.T) {
	_, r, _ := startDaemon(t, nil)
	r.config.Slots = 2
	r.config.Docker.PrewarmSize = 1
	r.pool.ready = []spare{{"once", time.Now().Add(time.Hour)}}
	claims := make(chan string, 2)
	for range 2 {
		go func() { claims <- r.reserve(true) }()
	}
	one, two := <-claims, <-claims
	if one+two != "once" || !r.pool.owns("once", "/renamed") {
		t.Fatalf("unexpected claims %q %q", one, two)
	}
	r.DrainGradle()
	if !r.pool.owns("once", "/renamed") {
		t.Fatal("pause took the container of a running job")
	}
	r.pool.release(one)
	r.pool.release(two)
	if r.pool.owns("once", "/renamed") || r.pool.running != 0 {
		t.Fatal("released job still owns its spare")
	}
}

func TestColdBuildAndPauseReleaseUnusedCapacity(t *testing.T) {
	daemon, r, _ := startDaemon(t, nil)
	r.config.Slots = 2
	r.config.Docker.PrewarmSize = 2
	future := time.Now().Add(time.Hour)
	r.pool.ready = []spare{{"expired", time.Now().Add(-time.Minute)}, {"one", future}, {"two", future}}
	if r.reserve(false) != "" || len(r.pool.ready) != 1 {
		t.Fatal("cold job did not displace unused capacity")
	}
	r.pool.release("")
	r.DrainGradle()
	r.pool.tasks.Wait()
	for _, id := range []string{"expired", "one", "two"} {
		if daemon.count("DELETE /containers/"+id) != 1 {
			t.Fatalf("did not release %s exactly once", id)
		}
	}
}

func TestPrewarmStorageAndCleanup(t *testing.T) {
	daemon, r, _ := startDaemon(t, map[string]http.HandlerFunc{
		"GET /containers/json": reply(200, `[
          {"Id":"old","Names":["/test-gradle-prewarm-old"],"Labels":{"de.tum.cit.aet.artemis.build-agent":"agent"}},
          {"Id":"spare","Names":["/test-gradle-prewarm-1"],"Labels":{"de.tum.cit.aet.artemis.build-agent":"agent"}},
          {"Id":"building","Names":["/test-gradle-prewarm-2"],"Labels":{"de.tum.cit.aet.artemis.build-agent":"agent"}}]`),
	})
	r.usage = fakeUsage{}
	r.config.Docker.PrewarmSize = 2
	r.pool.ready = []spare{{"spare", time.Now().Add(time.Hour)}}
	r.pool.preparing = "test-gradle-prewarm-2"
	if err := r.cleanupContainers(t.Context(), true); err != nil {
		t.Fatal(err)
	}
	if daemon.count("DELETE /containers/old") != 1 || daemon.count("DELETE /containers/spare") != 0 || daemon.count("DELETE /containers/building") != 0 {
		t.Fatal("orphan cleanup did not distinguish live spares")
	}
	r.config.Docker.DiskThreshold = 1 << 30
	r.PrewarmGradle(t.Context())
	r.pool.tasks.Wait()
	if len(r.pool.ready) > 0 || daemon.count("DELETE /containers/spare") != 1 || daemon.count(createRequest) != 0 {
		t.Fatal("retained or created a spare under disk pressure")
	}
}

func TestPauseDuringWarmup(t *testing.T) {
	creating, answer := make(chan struct{}), make(chan struct{})
	daemon, r, _ := startDaemon(t, map[string]http.HandlerFunc{
		"GET /images/grader:25/json": reply(200, `{"Id":"sha256:original"}`),
		createRequest: func(w http.ResponseWriter, req *http.Request) {
			close(creating)
			<-answer
			reply(201, `{"Id":"late"}`)(w, req)
		},
	})
	r.config.Docker.PrewarmSize = 1
	r.config.Docker.PrewarmImage = "grader:25"
	r.PrewarmGradle(t.Context())
	select {
	case <-creating:
	case <-time.After(5 * time.Second):
		close(answer)
		t.Fatal("never started")
	}
	r.PrewarmGradle(t.Context())
	r.DrainGradle()
	close(answer)
	r.pool.tasks.Wait()
	if daemon.count(createRequest) != 1 || daemon.count("POST /containers/late/start") != 0 || daemon.count("DELETE /containers/late") != 1 || len(r.pool.ready) != 0 {
		t.Fatal("pause failed to clean up an in-flight creation")
	}
}

func TestNoImagePullForPrewarm(t *testing.T) {
	daemon, r, _ := startDaemon(t, map[string]http.HandlerFunc{
		"GET /images/grader:25/json": reply(404, `{"message":"no image"}`),
	})
	r.config.Docker.PrewarmSize = 1
	r.config.Docker.PrewarmImage = "grader:25"
	for range 2 {
		r.PrewarmGradle(t.Context())
		r.pool.tasks.Wait()
	}
	if daemon.count("GET /images/grader:25/json") != 1 || daemon.count("POST /images/create") != 0 || daemon.count(createRequest) != 0 {
		t.Fatal("retried or pulled the missing image")
	}
}

func TestPrewarmAdoption(t *testing.T) {
	for _, tc := range []struct {
		name, image     string
		cancel, success bool
	}{
		{"matching", "same", false, true}, {"retagged", "other", false, false}, {"canceled", "same", true, false},
	} {
		t.Run(tc.name, func(t *testing.T) {
			daemon, r, _ := startDaemon(t, map[string]http.HandlerFunc{
				"GET /containers/ready/json": reply(200, `{"Id":"ready","State":{"Running":true},"Image":"same","HostConfig":{"NetworkMode":"none","CPUPeriod":100000,"CPUQuota":200000,"Memory":2147483648,"MemorySwap":2147483648,"PidsLimit":1000},"NetworkSettings":{"Networks":{"none":{}}},"Config":{"Labels":{"de.tum.cit.aet.artemis.build-agent":"agent"}}}`),
				"GET /images/grader:25/json": reply(200, `{"Id":"`+tc.image+`"}`),
			})
			settings, job, _ := warmJob(t, false)
			opts, err := containerOptions(settings.Docker, job)
			if err != nil {
				t.Fatal(err)
			}
			ctx, cancel := context.WithCancel(t.Context())
			defer cancel()
			if tc.cancel {
				cancel()
			}
			err = r.adopt(ctx, "ready", opts)
			if (err == nil) != tc.success || (daemon.count("POST /containers/ready/rename") == 1) != tc.success {
				t.Fatalf("adoption error %v", err)
			}
		})
	}
}

func TestPrewarmChecksLiveLimits(t *testing.T) {
	t.Parallel()
	settings, job, _ := warmJob(t, false)
	options, err := containerOptions(settings.Docker, job)
	if err != nil {
		t.Fatal(err)
	}
	host := *options.HostConfig
	live := container.InspectResponse{HostConfig: &host, NetworkSettings: &container.NetworkSettings{Networks: map[string]*network.EndpointSettings{"none": {}}}}
	if !sameWarmLimits(live, options.HostConfig) {
		t.Fatal("matching limits rejected")
	}
	host.CPUQuota++
	if sameWarmLimits(live, options.HostConfig) {
		t.Fatal("changed quota accepted")
	}
	host = *options.HostConfig
	live.NetworkSettings.Networks["bridge"] = &network.EndpointSettings{}
	if sameWarmLimits(live, options.HostConfig) {
		t.Fatal("accepted a second network")
	}
}

func TestDockerDiskPressureDrainsReadySpares(t *testing.T) {
	daemon, r, _ := startDaemon(t, map[string]http.HandlerFunc{
		"GET /info":            reply(200, `{"DockerRootDir":"`+t.TempDir()+`"}`),
		"GET /containers/json": reply(200, "[]"),
		"GET /images/json":     reply(200, "[]"),
	})
	r.usage = fakeUsage{}
	r.config.Docker.ImageCleanup = true
	r.config.Docker.DiskThreshold = 1 << 30
	r.pool.ready = []spare{{"idle", time.Now().Add(time.Hour)}}
	if err := r.cleanupImages(t.Context(), true); err != nil {
		t.Fatal(err)
	}
	r.pool.tasks.Wait()
	if len(r.pool.ready) > 0 || daemon.count("DELETE /containers/idle") != 1 {
		t.Fatal("Docker cleanup did not release spare capacity")
	}
}
