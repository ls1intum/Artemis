//go:build faults

package faultlab

import (
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// A leftover container ignores SIGTERM, so stopping it takes longer than the
// build time of the other scenarios.
var longBuilds = []string{"ARTEMIS_CONTINUOUSINTEGRATION_BUILDTIMEOUTSECONDS_MAX=60"}

const forever = "touch /tmp/started\nsleep 1000\n"

type scenario struct {
	name string
	env  []string
	run  func(l *Lab)
}

func start(run func(l *Lab)) func(l *Lab) {
	return func(l *Lab) { l.Start(); run(l) }
}

func missingImage(l *Lab, inspects int) {
	l.Docker.On("GET", "/images/.+/json", 0, inspects, Status(404, "No such image"))
}

var scenarios = []scenario{
	{"baseline", nil, start(func(l *Lab) { l.Healthy(10 * time.Second) })},

	// The build misbehaves.
	{"build/timeout", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		r := l.Outcome(id, 60*time.Second, model.Timeout)
		if !strings.Contains(Logs(r), "Timed out after 15 seconds") {
			l.Error("the log does not explain the timeout")
		}
		l.Healthy(30 * time.Second)
	})},
	{"build/out-of-memory", nil, start(func(l *Lab) {
		id := l.Submit("tail /dev/zero\n", func(j *model.Job) { j.BuildConfig.DockerRunConfig.Memory = 64 })
		r := l.Outcome(id, 60*time.Second, model.Successful)
		if model.Value(r.BuildResult.BuildScriptExitCode) == 0 {
			l.Error("the exit code hides the killed script")
		}
		l.Healthy(20 * time.Second)
	})},
	{"build/background-process-keeps-output-open", nil, start(func(l *Lab) {
		id := l.Submit("sleep 1000 &\n" + pass)
		l.Outcome(id, 60*time.Second, model.Successful)
		l.Healthy(30 * time.Second)
	})},
	{"build/process-limit-exhausted", nil, start(func(l *Lab) {
		id := l.Submit(pass + "for i in $(seq 1100); do sleep 1000 >/dev/null 2>&1 & done 2>/dev/null\n")
		l.Eventually(60*time.Second, "a result", func() bool { return len(l.Results(id)) > 0 })
		l.Healthy(40 * time.Second)
	})},
	{"build/oversized-report", nil, start(func(l *Lab) {
		id := l.Submit(pass + "head -c 20000000 /dev/zero > /var/tmp/testing-dir/huge.xml\n")
		r := l.Outcome(id, 60*time.Second, model.Successful)
		if !strings.Contains(Logs(r), "huge.xml is too large") || len(r.BuildResult.Jobs[0].SuccessfulTests) != 1 {
			l.Error("the other report is lost or the log does not name the large one")
		}
		l.Healthy(10 * time.Second)
	})},
	{"build/no-bash-in-image", nil, start(func(l *Lab) {
		id := l.Submit(pass, func(j *model.Job) { j.BuildConfig.DockerImage = "busybox:1.37.0" })
		l.Outcome(id, 60*time.Second, model.Failed)
		l.Healthy(20 * time.Second)
	})},

	// The container disappears.
	{"container/killed-during-build", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		l.Running(id)
		exec.Command("docker", "kill", l.Prefix+id).Run()
		l.Outcome(id, 30*time.Second, model.Failed)
		l.Healthy(20 * time.Second)
	})},
	{"container/name-taken-first-attempt", longBuilds, start(func(l *Lab) { nameTaken(l, 0) })},
	{"container/name-taken-retry", longBuilds, start(func(l *Lab) { nameTaken(l, 1) })},

	// Docker cannot be reached, answers with errors or does not answer.
	{"docker/connection-lost-during-build", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		l.Running(id)
		l.Docker.Down()
		l.Outcome(id, 60*time.Second, model.Failed)
		l.must(l.Docker.Up())
		time.Sleep(70 * time.Second) // The agent checks Docker once per minute.
		l.Healthy(130 * time.Second)
	})},
	{"docker/down-jobs-wait", nil, start(func(l *Lab) {
		time.Sleep(12 * time.Second)
		l.Docker.Down()
		time.Sleep(75 * time.Second)
		id := l.Submit(pass)
		time.Sleep(20 * time.Second)
		if len(l.Results(id)) != 0 {
			l.Error("a job was failed although Docker is known to be unavailable")
		}
		l.must(l.Docker.Up())
		time.Sleep(65 * time.Second)
		l.Outcome(id, 60*time.Second, model.Successful)
		l.Healthy(20 * time.Second)
	})},
	{"docker/down-at-start", nil, func(l *Lab) {
		l.Docker.Down()
		l.Start()
		l.must(l.Docker.Up())
		time.Sleep(75 * time.Second)
		l.Healthy(10 * time.Second)
	}},
	{"docker/create-hangs", nil, start(func(l *Lab) {
		l.Docker.On("POST", "/containers/create", 0, -1, Hang)
		l.Eventually(100*time.Second, "a result", resultOf(l, l.Submit(pass)))
		l.Healthy(20 * time.Second)
	})},
	// Docker answers, but its disk is full for a while. The job is not lost and does not fail.
	{"docker/cannot-create-containers", nil, start(func(l *Lab) {
		l.Docker.On("POST", "/containers/create", 0, -1, Status(500, "no space left on device"))
		id := l.Submit(pass)
		requeued(l, id, 20*time.Second)
		l.Docker.Heal()
		l.Outcome(id, 60*time.Second, model.Successful)
		l.Healthy(10 * time.Second)
	})},
	{"docker/create-reply-lost", nil, start(func(l *Lab) {
		l.Docker.On("POST", "/containers/create", 0, 1, LoseReply)
		l.Outcome(l.Submit(pass), 60*time.Second, model.Failed)
		l.Healthy(5 * time.Second)
	})},
	{"docker/exec-hangs", nil, start(func(l *Lab) {
		l.Docker.On("POST", "/exec/.+/start", 0, -1, Hang)
		l.Eventually(100*time.Second, "a result", resultOf(l, l.Submit(pass)))
		l.Healthy(40 * time.Second)
	})},
	{"docker/removal-hangs-after-timeout", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		l.Running(id)
		for _, r := range [][2]string{{"DELETE", "/containers/[^/]+"}, {"POST", "/containers/[^/]+/(stop|kill)"}} {
			l.Docker.On(r[0], r[1], 0, -1, Hang)
		}
		l.Outcome(id, 150*time.Second, model.Timeout)
		l.Healthy(130 * time.Second)
	})},
	{"docker/copy-fails-once", nil, start(func(l *Lab) {
		l.Docker.On("PUT", "/containers/.+/archive", 0, 1, Status(500, "synthetic"))
		l.Outcome(l.Submit(pass), 60*time.Second, model.Successful)
		l.Healthy(10 * time.Second)
	})},
	{"docker/copy-always-fails", nil, start(func(l *Lab) {
		l.Docker.On("PUT", "/containers/.+/archive", 0, -1, Status(500, "synthetic"))
		r := l.Outcome(l.Submit(pass), 60*time.Second, model.Failed)
		if log := Logs(r); !strings.Contains(log, "not a problem with your code") && !strings.Contains(log, "not caused by your code") {
			l.Error("the log does not tell the student that this is an infrastructure problem")
		}
		l.Healthy(30 * time.Second)
	})},
	{"docker/result-transfer-fails-once", nil, start(func(l *Lab) {
		l.Docker.On("GET", "/containers/.+/archive", 0, 1, Drop)
		l.Outcome(l.Submit(pass), 60*time.Second, model.Successful)
		l.Healthy(10 * time.Second)
	})},

	// The image cannot be fetched.
	{"image/registry-silent", nil, start(func(l *Lab) {
		missingImage(l, -1)
		l.Docker.On("POST", "/images/create", 0, -1, Hang)
		r := l.Outcome(l.Submit(pass), 60*time.Second, model.Failed)
		if log := Logs(r); !strings.Contains(log, "no progress") && !strings.Contains(log, "stalled") {
			l.Errorf("the log does not name the stalled pull: %s", log)
		} else {
			l.Log(log)
		}
		l.Healthy(10 * time.Second)
	})},
	{"image/slow-pull-does-not-count-as-build-time", nil, start(func(l *Lab) {
		// The simulated pull reports progress but cannot install the fixture on the real daemon.
		if err := exec.CommandContext(l.Context(), "docker", "image", "inspect", image).Run(); err != nil {
			run(l.T, "docker", "pull", image)
		}
		missingImage(l, 2)
		l.Docker.On("POST", "/images/create", 0, 1, Progress(20*time.Second))
		l.Outcome(l.Submit(pass), 90*time.Second, model.Successful)
		l.Healthy(10 * time.Second)
	})},
	{"image/cancel-while-cleanup-hangs", []string{"ARTEMIS_CONTINUOUSINTEGRATION_IMAGECLEANUP_ENABLED=true", "ARTEMIS_CONTINUOUSINTEGRATION_IMAGECLEANUP_DISKSPACECHECKINTERVALMINUTES=1"}, start(func(l *Lab) {
		l.Docker.On("GET", "/info", 0, -1, Hang)
		time.Sleep(65 * time.Second)
		missingImage(l, -1)
		id := l.Submit(pass)
		l.Eventually(30*time.Second, "job is claimed", func() bool { return l.Processing() == 1 })
		time.Sleep(3 * time.Second)
		l.Cancel(id)
		if l.Eventually(60*time.Second, "result after the cancellation", resultOf(l, id)) {
			l.Healthy(10 * time.Second)
		} else if !l.Terminate(40 * time.Second) {
			l.Error("the agent does not even stop on SIGTERM")
		}
	})},

	// LocalVC cannot be reached or does not answer.
	{"git/unavailable-for-a-moment", nil, start(func(l *Lab) {
		l.git.Store(new(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(503) })))
		id := l.Submit(pass)
		time.Sleep(3 * time.Second)
		l.git.Store(nil)
		l.Outcome(id, 60*time.Second, model.Successful)
		l.Healthy(10 * time.Second)
	})},
	{"git/clone-hangs", nil, start(func(l *Lab) {
		l.git.Store(new(http.HandlerFunc(func(_ http.ResponseWriter, r *http.Request) { <-r.Context().Done() })))
		l.Outcome(l.Submit(pass), 90*time.Second, model.Timeout)
		l.git.Store(nil)
		l.Healthy(10 * time.Second)
	})},

	// Commands and crashes.
	{"agent/cancel", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		l.Running(id)
		l.Cancel(id)
		l.Outcome(id, 40*time.Second, model.Cancelled)
		l.Healthy(30 * time.Second)
	})},
	{"agent/pause-requeues", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		l.Running(id)
		l.Pause()
		requeued(l, id, 40*time.Second)
		l.Eventually(30*time.Second, "the container is removed", func() bool { return len(l.Containers()) == 0 })
		l.store.Del(l.Context(), queue)
		time.Sleep(6 * time.Second)
		l.Resume()
		l.Healthy(30 * time.Second)
	})},
	{"agent/sigterm-requeues", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		l.Running(id)
		if !l.Terminate(60 * time.Second) {
			l.Error("the agent does not stop")
		}
		requeued(l, id, 5*time.Second)
		if n := l.store.HLen(l.Context(), agents).Val(); n != 0 {
			l.Error("the agent is still registered, so the core does not recover its jobs")
		}
		l.Eventually(5*time.Second, "the container is removed", func() bool { return len(l.Containers()) == 0 })
	})},
	{"agent/killed-and-restarted", nil, start(func(l *Lab) {
		id := l.Submit(forever)
		l.Running(id)
		l.Kill()
		l.launch()
		// The core needs up to three minutes to take the job back. The orphaned
		// script must not use the CPU of the host for that long.
		l.Eventually(45*time.Second, "the container of the killed process is removed", func() bool { return len(l.Containers()) == 0 })
	})},

	// The data store restarts while a build runs.
	{"store/restart-during-build", nil, start(func(l *Lab) {
		id := l.Submit("touch /tmp/started\nsleep 6\n" + pass)
		l.Running(id)
		run(l.T, "docker", "restart", l.valkey)
		l.Outcome(id, 60*time.Second, model.Successful)
		l.Healthy(20 * time.Second)
	})},
	{"store/refuses-writes-when-build-ends", nil, start(func(l *Lab) {
		id := l.Submit("touch /tmp/started\nsleep 3\n" + pass)
		l.Running(id)
		l.must(l.store.ConfigSet(l.Context(), "maxmemory", "1").Err())
		time.Sleep(8 * time.Second)
		l.must(l.store.ConfigSet(l.Context(), "maxmemory", "0").Err())
		l.Outcome(id, 20*time.Second, model.Successful)
		l.Healthy(20 * time.Second)
	})},
}

func resultOf(l *Lab, id string) func() bool {
	return func() bool { return len(l.Results(id)) > 0 }
}

func requeued(l *Lab, id string, limit time.Duration) {
	l.Helper()
	l.Eventually(limit, "the job is queued again", func() bool {
		jobs := l.Queued()
		return len(jobs) == 1 && jobs[0].ID == id && jobs[0].RetryCount == 1
	})
	if len(l.Results(id)) != 0 {
		l.Error("a requeued job has a result")
	}
}

func nameTaken(l *Lab, retry int) {
	// Same command and label as a build container, as an interrupted attempt leaves it.
	run(l.T, "docker", "run", "-d", "--rm", "--name", l.Prefix+"job1", "--label", "de.tum.cit.aet.artemis.build-agent="+l.name, "--entrypoint", "", image, "sh", "-c", "while [ ! -f /var/tmp/stop_container.txt ]; do sleep 0.5; done")
	l.Outcome(l.Submit(pass, func(j *model.Job) { j.RetryCount = retry }), 60*time.Second, model.Successful)
	l.Healthy(20 * time.Second)
}

// TestFaults runs every scenario against each agent that is configured with
// FAULTLAB_GO (the executable) and FAULTLAB_JAVA (the executable WAR).
func TestFaults(t *testing.T) {
	agents := map[string][]string{}
	if path := os.Getenv("FAULTLAB_GO"); path != "" {
		agents["go"] = []string{path}
	}
	if path := os.Getenv("FAULTLAB_JAVA"); path != "" {
		java := filepath.Join(os.Getenv("JAVA_HOME"), "bin", "java")
		agents["java"] = []string{java, "-Xmx512m", "-jar", path}
	}
	if len(agents) == 0 {
		t.Skip("set FAULTLAB_GO or FAULTLAB_JAVA")
	}
	var mu sync.Mutex
	verdicts := map[string]string{}
	t.Cleanup(func() { report(t, verdicts) })
	for kind, command := range agents {
		for _, s := range scenarios {
			t.Run(kind+"/"+s.name, func(t *testing.T) {
				t.Parallel()
				begin := time.Now()
				t.Cleanup(func() {
					mu.Lock()
					defer mu.Unlock()
					verdicts[kind+"/"+s.name] = map[bool]string{false: "pass", true: "**FAIL**"}[t.Failed()] + " " + time.Since(begin).Round(time.Second).String()
				})
				s.run(NewLab(t, kind, command, s.env...))
			})
		}
	}
}

// report writes the matrix of all scenarios to FAULTLAB_REPORT.
func report(t *testing.T, verdicts map[string]string) {
	path := os.Getenv("FAULTLAB_REPORT")
	if path == "" {
		return
	}
	var b strings.Builder
	b.WriteString("| Scenario | Java | Go |\n| --- | --- | --- |\n")
	for _, s := range scenarios {
		b.WriteString("| `" + s.name + "` | " + verdicts["java/"+s.name] + " | " + verdicts["go/"+s.name] + " |\n")
	}
	if err := os.WriteFile(path, []byte(b.String()), 0600); err != nil {
		t.Error(err)
	}
}
