package runner

import (
	"context"
	"net/http"
	"os"
	"os/exec"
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

func markedScript(t *testing.T, name string, analysis bool) string {
	t.Helper()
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
	settings := config.Config{Name: "agent", Slots: 1, Docker: config.Docker{PrewarmImages: []string{"grader:25"}, PrewarmSize: 1, Prefix: "test-", DefaultNetwork: "none"}}
	job := exampleJob()
	job.BuildConfig = model.BuildConfig{DockerImage: settings.Docker.PrewarmImages[0], ProgrammingLanguage: "JAVA", ProjectType: "PLAIN_GRADLE", ScaEnabled: analysis, BuildScript: markedScript(t, "standard", analysis), DockerRunConfig: &model.DockerRunConfig{Network: new("none")}}
	repos := []repository{{role: assignmentRole, checkout: testingDirectory + "/assignment", slug: "assignment"}, {role: testRole, checkout: testingDirectory, directory: wrapperTemplate, slug: "tests"}}
	return settings, job, repos
}

func TestPrewarmProfile(t *testing.T) {
	t.Parallel()
	for _, analysis := range []bool{false, true} {
		settings, job, repos := warmJob(t, analysis)
		for _, project := range []model.Project{"PLAIN_GRADLE", "GRADLE_GRADLE"} {
			job.BuildConfig.ProjectType = project
			for _, name := range []string{"standard", "split"} {
				job.BuildConfig.BuildScript = markedScript(t, name, analysis)
				options, err := containerOptions(settings.Docker, job)
				if err != nil {
					t.Fatal(err)
				}
				want := gradleProfile{image: "grader:25", distribution: "gradle-9.9.4-bin"}
				if name == "standard" {
					want.jvmOptions = tunedJVMOptions
				}
				if got := jobProfile(settings, job, options, repos); got != want {
					t.Fatalf("%s %v %v: got %+v, want %+v", name, project, analysis, got, want)
				}
			}
		}
	}
	original := markedScript(t, "split", false)
	for name, change := range map[string]func(*config.Config, *model.BuildConfig, []repository){
		"marker only": func(_ *config.Config, b *model.BuildConfig, _ []repository) { b.BuildScript += "echo changed\n" },
		"unmarked": func(_ *config.Config, b *model.BuildConfig, _ []repository) {
			b.BuildScript = strings.Replace(b.BuildScript, "# Artemis: use prewarmed Gradle\n", "", 1)
		},
		"unmarked original": func(_ *config.Config, b *model.BuildConfig, _ []repository) {
			b.BuildScript = strings.Replace(original, "# Artemis: use prewarmed Gradle\n", "", 1)
		},
		"mixed phases": func(_ *config.Config, b *model.BuildConfig, _ []repository) {
			compile, _, _ := strings.Cut(b.BuildScript, "test () {")
			_, test, _ := strings.Cut(original, "test () {")
			b.BuildScript = compile + "test () {" + test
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
			if err != nil || jobProfile(settings, job, opts, repos) != (gradleProfile{}) {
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
		if wrapperDistribution(root) != gradingDistribution {
			t.Fatal("shipped wrapper rejected")
		}
		file := filepath.Join(root, name)
		if err := os.WriteFile(file, []byte("changed"), 0600); err != nil {
			t.Fatal(err)
		}
		if wrapperDistribution(root) != "" {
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
		if wrapperDistribution(root) != "" {
			t.Fatalf("accepted link %s", name)
		}
	}
}

func TestPrewarmHistoricalWrapper(t *testing.T) {
	t.Parallel()
	root := t.TempDir()
	if err := os.CopyFS(root, os.DirFS(wrapperTemplate)); err != nil {
		t.Fatal(err)
	}
	file := filepath.Join(root, "gradle/wrapper/gradle-wrapper.properties")
	properties, err := os.ReadFile(file)
	if err != nil {
		t.Fatal(err)
	}
	// 9.9.2 used the current launcher and JAR. 9.8.0 had another JAR.
	for version, want := range map[string]string{"9.9.2": "gradle-9.9.2-bin", "9.8.0": ""} {
		data := strings.Replace(string(properties), "9.9.4", version, 1)
		if err := os.WriteFile(file, []byte(data), 0600); err != nil {
			t.Fatal(err)
		}
		if got := wrapperDistribution(root); got != want {
			t.Fatalf("%s with current JAR: got %q, want %q", version, got, want)
		}
	}
}

func TestPrewarmJVMOptions(t *testing.T) {
	t.Parallel()
	home := t.TempDir()
	bin := filepath.Join(home, "wrapper/dists", gradingDistribution, "hash/gradle/bin")
	if err := os.MkdirAll(bin, 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(bin, "gradle"), []byte("#!/bin/sh\nprintf '%s' \"${JAVA_TOOL_OPTIONS-unset}\""), 0700); err != nil {
		t.Fatal(err)
	}
	for _, test := range []struct{ options, image, want string }{
		{"", "", "unset"},
		{"", "-Xmx384m", "-Xmx384m"},
		{tunedJVMOptions, "", "-XX:TieredStopAtLevel=1 -XX:+UseSerialGC"},
	} {
		cmd := exec.CommandContext(t.Context(), "sh", "-ec", warmGradle, "warmup", gradingDistribution, test.options, "0")
		cmd.Env = []string{"PATH=" + os.Getenv("PATH"), "GRADLE_USER_HOME=" + home, "TMPDIR=" + home}
		if test.image != "" {
			cmd.Env = append(cmd.Env, "JAVA_TOOL_OPTIONS="+test.image)
		}
		if got, err := cmd.CombinedOutput(); err != nil || string(got) != test.want {
			t.Fatalf("options %q, image %q: got %q, want %q, error %v", test.options, test.image, got, test.want, err)
		}
	}
}

func TestLegacySplitScriptUsesTheWarmDaemonSettings(t *testing.T) {
	t.Parallel()
	settings, job, repos := warmJob(t, false)
	settings.Docker.PrewarmImages = []string{legacyImage}
	job.BuildConfig.DockerImage = legacyImage
	job.BuildConfig.BuildScript = markedScript(t, "split", false)
	options, err := containerOptions(settings.Docker, job)
	if err != nil {
		t.Fatal(err)
	}
	if got := jobProfile(settings, job, options, repos); got != (gradleProfile{}) {
		t.Fatal("mismatched wrapper accepted")
	}
	root := t.TempDir()
	if err := os.CopyFS(root, os.DirFS(wrapperTemplate)); err != nil {
		t.Fatal(err)
	}
	properties := filepath.Join(root, "gradle/wrapper/gradle-wrapper.properties")
	data, err := os.ReadFile(properties)
	if err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(properties, []byte(strings.Replace(string(data), "9.9.4", "9.9.2", 1)), 0600); err != nil {
		t.Fatal(err)
	}
	repos[1].directory = root
	if got := jobProfile(settings, job, options, repos); got != initialProfile(legacyImage) || got.jvmOptions != tunedJVMOptions {
		t.Fatalf("wrong profile: %+v", got)
	}
	job.BuildConfig.DockerRunConfig.Env = []string{"JAVA_TOOL_OPTIONS=-Xmx384m"}
	if tuneLegacyScript(job.BuildConfig) {
		t.Fatal("overrode explicit JVM options")
	}
	job.BuildConfig.DockerRunConfig.Env = nil
	job.BuildConfig.BuildScript += "echo custom"
	if tuneLegacyScript(job.BuildConfig) {
		t.Fatal("changed a custom script")
	}
}

func TestPrewarmInitialProfile(t *testing.T) {
	t.Parallel()
	for _, want := range []gradleProfile{
		{"ls1tum/artemis-maven-template:java25-3", "gradle-9.8.0-bin", ""},
		{"ls1tum/artemis-maven-template:java25-7", "gradle-9.9.2-bin", tunedJVMOptions},
		{"ls1tum/artemis-maven-template:java25-9", gradingDistribution, tunedJVMOptions},
		{"private/grader:java25-7", gradingDistribution, tunedJVMOptions},
	} {
		var pool gradlePool
		if got := pool.targets(want.image, 1, time.Now())[0].profile; got != want {
			t.Errorf("initial profile %+v, want %+v", got, want)
		}
	}
}

func TestPrewarmCountsApprovedJobsAndMissesFor24Hours(t *testing.T) {
	t.Parallel()
	settings, job, repos := warmJob(t, false)
	settings.Docker.PrewarmImages = []string{"grader:25", "grader:24"}
	r := Runner{config: settings, jobsDirectory: t.TempDir()}
	observe := func(count int, image, script string) {
		t.Helper()
		job.BuildConfig.DockerImage = image
		job.BuildConfig.BuildScript = markedScript(t, script, false)
		opts, err := containerOptions(settings.Docker, job)
		if err != nil {
			t.Fatal(err)
		}
		for range count {
			if id := r.claimGradle(job, opts, repos, "").id; id != "" {
				t.Fatal("empty pool handed out a spare")
			}
			r.pool.release("")
		}
	}
	check := func(want gradleProfile) {
		t.Helper()
		if got := r.pool.targets("grader:25", 1, time.Now())[0].profile; got != want {
			t.Fatalf("observations %d, profile %+v, want %+v", len(r.pool.recent), got, want)
		}
	}
	original := gradleProfile{image: "grader:24", distribution: gradingDistribution}
	observe(17, "grader:24", "split")
	observe(15, "grader:25", "standard")
	check(original)
	observe(2, "grader:25", "standard")
	check(initialProfile("grader:25")) // 17 each, latest wins
	observe(1, "grader:24", "split")
	observe(1, "unapproved:1", "standard")
	check(original)
	if got := r.pool.targets("grader:25", 1, time.Now().Add(24*time.Hour)); got[0].profile != initialProfile("grader:25") || len(r.pool.recent) != 0 {
		t.Fatal("old demand still influences preparation")
	}
}

func TestPrewarmRanksImagesAcrossProfilesWithinOneBudget(t *testing.T) {
	t.Parallel()
	var pool gradlePool
	now := time.Now()
	for i, image := range []string{"grader:a", "grader:b", "grader:c", "grader:d"} {
		for range i + 1 {
			pool.observe(warmTarget{profile: initialProfile(image)}, now.Add(-time.Hour))
		}
	}
	// C is the most common image across profiles. Its tuned profile wins.
	other := initialProfile("grader:c")
	other.jvmOptions = ""
	for range 2 {
		pool.observe(warmTarget{profile: other}, now)
	}
	for size, want := range map[int][]string{
		1: {"grader:c"}, 2: {"grader:c", "grader:d"}, 3: {"grader:c", "grader:d", "grader:b"}, 4: {"grader:c", "grader:d", "grader:b", "grader:c"},
	} {
		targets := pool.targets("grader:a", size, now)
		if len(targets) != size {
			t.Fatal("did not respect pool size")
		}
		for i, image := range want {
			if targets[i].profile != initialProfile(image) {
				t.Fatalf("pool %d: got %v, want %v", size, targets, want)
			}
		}
	}
	// Only the two untuned builds remain in the current 24 hourly buckets.
	if got := pool.targets("grader:a", 1, now.Add(23*time.Hour))[0].profile; got != other {
		t.Fatalf("expired demand affected selection: %+v", got)
	}
}

func TestFleetRankingCannotAuthorizeAnImageOrSupplyAnArchive(t *testing.T) {
	t.Parallel()
	settings, _, _ := warmJob(t, false)
	settings.Docker.PrewarmImages = []string{"grader:1", "grader:2"}
	r := Runner{config: settings}
	local := warmTarget{profile: initialProfile("grader:1"), key: "local"}
	now := time.Now()
	r.pool.observe(local, now)
	r.RankGradleImages("outside:1,grader:2,grader:1")
	targets := r.pool.targets("grader:1", 2, now)
	if targets[0] != (warmTarget{profile: initialProfile("grader:2")}) || targets[1] != local {
		t.Fatalf("unexpected targets %v", targets)
	}
	if got := r.pool.targets("grader:1", 1, r.pool.rankingExpires); got[0] != local {
		t.Fatalf("stale ranking: %v", got)
	}
	for _, invalid := range []string{"", "outside:1", "grader:2 other"} {
		r.RankGradleImages(invalid)
		if got := r.pool.targets("grader:1", 1, now); got[0] != local {
			t.Fatalf("unexpected target for %q: %v", invalid, got)
		}
	}
}

func TestPrewarmPreservesOtherReadyImages(t *testing.T) {
	daemon, r, _ := startDaemon(t, nil)
	r.config.Slots = 3
	r.config.Docker.PrewarmSize = 2
	r.config.Docker.PrewarmImages = []string{"grader:a", "grader:b"}
	for _, image := range r.config.Docker.PrewarmImages {
		target := warmTarget{profile: initialProfile(image)}
		r.pool.observe(target, time.Now())
		r.pool.ready = append(r.pool.ready, spare{target, image, time.Now().Add(time.Hour)})
	}
	r.PrewarmGradle(t.Context())
	r.pool.tasks.Wait()
	if len(r.pool.ready) != 2 || daemon.count(createRequest) != 0 {
		t.Fatal("discarded an eligible spare on reordering")
	}
	for _, name := range []string{"grader:b", "grader:a"} {
		got := r.reserve(warmTarget{profile: initialProfile(name)})
		if got.id != name {
			t.Fatalf("wrong spare %s for %s", got.id, name)
		}
		r.pool.release(got.id)
	}
}

func TestPrewarmSwitchesProfilesOnlyWhenIdle(t *testing.T) {
	daemon, r, _ := startDaemon(t, map[string]http.HandlerFunc{
		"GET /images/grader:24/json": reply(404, `{"message":"no image"}`),
	})
	r.config.Slots = 2
	r.config.Docker.PrewarmSize = 1
	r.config.Docker.PrewarmImages = []string{"grader:25", "grader:24"}
	target := warmTarget{profile: initialProfile("grader:25")}
	r.pool.ready = []spare{{target, "previous", time.Now().Add(time.Hour)}}
	for _, different := range []gradleProfile{
		{"grader:25", gradingDistribution, ""},
		{"grader:25", "gradle-9.9.2-bin", tunedJVMOptions},
		initialProfile("grader:24"), initialProfile("grader:24"),
	} {
		if id := r.reserve(warmTarget{profile: different}).id; id != "" {
			t.Fatalf("claimed %s with mismatched profile %+v", id, different)
		}
		r.PrewarmGradle(t.Context())
		if len(r.pool.ready) != 1 {
			t.Fatal("replaced a spare while a job was running")
		}
		r.pool.release("")
	}
	r.PrewarmGradle(t.Context())
	r.pool.tasks.Wait()
	if daemon.count("GET /images/grader:24/json") != 0 {
		t.Fatal("started a replacement while the previous spare still occupied its slot")
	}
	r.PrewarmGradle(t.Context())
	r.pool.tasks.Wait()
	if len(r.pool.ready) != 0 || daemon.count("DELETE /containers/previous") != 1 || daemon.count("GET /images/grader:24/json") != 1 {
		t.Fatal("full pool did not switch profiles when idle")
	}
}

func TestOnlyOneJobCanReserveASpare(t *testing.T) {
	_, r, _ := startDaemon(t, nil)
	r.config.Slots = 2
	r.config.Docker.PrewarmSize = 1
	target := warmTarget{profile: initialProfile("grader:25")}
	r.pool.ready = []spare{{target, "once", time.Now().Add(time.Hour)}}
	claims := make(chan string, 2)
	for range 2 {
		go func() { claims <- r.reserve(target).id }()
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
	r.pool.ready = []spare{{warmTarget{}, "expired", time.Now().Add(-time.Minute)}, {warmTarget{}, "one", future}, {warmTarget{}, "two", future}}
	if r.reserve(warmTarget{}).id != "" || len(r.pool.ready) != 1 {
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
	r.pool.ready = []spare{{warmTarget{}, "spare", time.Now().Add(time.Hour)}}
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
	r.config.Docker.PrewarmImages = []string{"grader:25"}
	r.PrewarmGradle(t.Context())
	select {
	case <-creating:
	case <-time.After(5 * time.Second):
		close(answer)
		t.Fatal("never started")
	}
	if !r.PrepareWhenIdle() {
		t.Error("offered the last slot twice during warmup")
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
	r.config.Docker.PrewarmImages = []string{"grader:25"}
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
	r.pool.ready = []spare{{warmTarget{}, "idle", time.Now().Add(time.Hour)}}
	if err := r.cleanupImages(t.Context(), true); err != nil {
		t.Fatal(err)
	}
	r.pool.tasks.Wait()
	if len(r.pool.ready) > 0 || daemon.count("DELETE /containers/idle") != 1 {
		t.Fatal("Docker cleanup did not release spare capacity")
	}
}

func TestFleetAssignmentsAndWarmPreference(t *testing.T) {
	t.Parallel()
	settings, job, _ := warmJob(t, false)
	r := Runner{config: settings}
	now := time.Now()
	r.RankGradleImages("grader:25,outside:1,,v1 1:YWdlbnQ 0:b3RoZXI")
	if r.YieldToWarmAgent(job) {
		t.Fatal("an assignment alone cannot defer a cold build")
	}
	r.RankGradleImages("pool b3RoZXI 1 grader:25 -grader:25")
	if r.YieldToWarmAgent(job) {
		t.Fatal("different JVM profile")
	}
	r.RankGradleImages("pool b3RoZXI 1 grader:25 +grader:25")
	if len(r.pool.targets("grader:25", 1, now)) != 0 || !r.YieldToWarmAgent(job) {
		t.Fatal("only another agent can warm this image")
	}
	custom := job
	custom.BuildConfig.BuildScript += "echo custom"
	if r.YieldToWarmAgent(custom) {
		t.Fatal("deferred a custom build")
	}
	r.RankGradleImages("grader:25,,,v1 0:YWdlbnQ 0:YWdlbnQ 0:b3RoZXI")
	targets := r.pool.targets("grader:25", 2, now)
	if len(targets) != 1 || targets[0].profile != initialProfile("grader:25") {
		t.Fatalf("pool limit ignored: %v", targets)
	}
	r.pool.ready = []spare{{target: targets[0], expires: now.Add(time.Hour)}}
	if got := r.gradleAnnouncement(now); got != "pool YWdlbnQ 1 grader:25 +grader:25" {
		t.Fatalf("incorrect pool announcement %q", got)
	}
	if r.YieldToWarmAgent(job) {
		t.Fatal("deferred despite a matching spare")
	}
	r.pool.ready[0].expires = now
	if !r.YieldToWarmAgent(job) {
		t.Fatal("expired spare treated as ready")
	}
	r.pool.peers["b3RoZXI"] = peerPool{[]string{"+grader:25"}, now}
	if r.YieldToWarmAgent(job) {
		t.Fatal("expired spare announcement delayed a job")
	}
	r.RankGradleImages("pool b3RoZXI 1 grader:25 +grader:25")
	r.pool.rankingExpires = now
	if r.YieldToWarmAgent(job) {
		t.Fatal("expired plan still delays claims")
	}
	r.RankGradleImages("grader:25,,,v1")
	if len(r.pool.targets("grader:25", 1, now)) != 0 || r.YieldToWarmAgent(job) {
		t.Fatal("no demand should drain the fleet")
	}
}

func TestMemoryHeadroom(t *testing.T) {
	for mib, want := range map[int64]int{511: -1, 512: 0, 1023: 0, 1024: 1, 1536: 2} {
		if got := additionalSpares(mib * 1024); got != want {
			t.Errorf("%d MiB: got %d, want %d", mib, got, want)
		}
	}
}
