package agent

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"testing/synctest"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

// The file os-release allows the quotes and escapes of a shell.
func TestReadOperatingSystem(t *testing.T) {
	out, err := exec.Command("uname", "-sr").Output()
	if err != nil {
		t.Fatal(err)
	}
	kernel := strings.TrimSpace(string(out))
	file := filepath.Join(t.TempDir(), "os-release")
	if got := readOperatingSystem(file); got != kernel {
		t.Errorf("missing file: got %q, want %q", got, kernel)
	}
	for line, name := range map[string]string{
		`PRETTY_NAME="Ubuntu 26.04.1 LTS"`:             "Ubuntu 26.04.1 LTS",
		`PRETTY_NAME='Ubuntu 22.04 LTS'  `:             "Ubuntu 22.04 LTS",
		`PRETTY_NAME=Alpine`:                           "Alpine",
		`PRETTY_NAME=Alpine\$`:                         "Alpine$",
		`PRETTY_NAME="The \"Best\" OS"`:                `The "Best" OS`,
		`PRETTY_NAME='The \"Best\" OS'`:                `The \"Best\" OS`,
		`PRETTY_NAME="Bob's Linux"`:                    "Bob's Linux",
		`PRETTY_NAME="Bob's`:                           `"Bob's`,
		"PRETTY_NAME=\" \"\r\nPRETTY_NAME=\"Later\"\r": "Later",
		`PRETTY_NAME=""`:                               "",
		`VERSION="1"`:                                  "",
	} {
		if err := os.WriteFile(file, []byte("NAME=Other\n"+line+"\nID=other\n"), 0600); err != nil {
			t.Fatal(err)
		}
		want := kernel
		if name != "" {
			want = name + " (" + kernel + ")"
		}
		if got := readOperatingSystem(file); got != want {
			t.Errorf("%s: got %q, want %q", line, got, want)
		}
	}
}

// dockerHost is a Docker daemon whose answers change while the agent runs.
type dockerHost struct {
	*testLab
	atomic.Pointer[answers]
}

// answers holds what the daemon returns, and the system that the agent should publish then.
type answers struct {
	down, infoErr error
	system, want  string
}

// Version fails while the daemon is down.
func (host *dockerHost) Version(context.Context) (string, error) { return "29", host.Load().down }

// OperatingSystem can also fail while the daemon answers other requests.
func (host *dockerHost) OperatingSystem(context.Context) (string, error) {
	return host.Load().system, host.Load().infoErr
}

// The agent asks Docker every minute and keeps the last known system. In a synctest the time
// jumps ahead as soon as all goroutines wait, so the minutes pass at once.
func TestPublishedOperatingSystem(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		host := &dockerHost{testLab: newLab()}
		agent := New(config.Config{Name: "local", Slots: 1, FailureLimit: 2}, host, host)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		for i, step := range []answers{
			{down: errors.New("Docker is starting"), system: "first", want: readOperatingSystem("/etc/os-release")},
			{system: "first", want: "first"},
			{system: "second", want: "second"},
			{want: "second"},
			{infoErr: errors.New("info failed"), want: "second"},
			{down: errors.New("Docker is unavailable"), system: "third", want: "second"},
			{system: "third", want: "third"},
		} {
			host.Store(&step)
			if i == 0 {
				go func() { stopped <- agent.Run(ctx) }()
			} else {
				time.Sleep(time.Minute)
			}
			synctest.Wait()
			var last model.Registration
			for len(host.registrations) > 0 {
				last = <-host.registrations
			}
			if got := model.Value(last.BuildAgentDetails.OperatingSystem); got != step.want || agent.Ready() != (step.down == nil) {
				t.Fatalf("step %d: published %q, ready %v, want %q", i, got, agent.Ready(), step.want)
			}
		}
		cancel()
		if err := receive(t, stopped); err != nil {
			t.Fatal(err)
		}
	})
}

// Without Docker every build would fail. The agent leaves the jobs in the queue until Docker is
// back, and the health endpoint reports the outage.
func TestDockerOutage(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		host := &dockerHost{testLab: newLab()}
		agent := New(config.Config{Name: "local", Slots: 1, Timeout: time.Minute, FailureLimit: 2}, host, host)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		host.Store(&answers{})
		go func() { stopped <- agent.Run(ctx) }()
		// check waits until the agent has asked Docker again.
		check := func(ready bool, queued int) {
			t.Helper()
			time.Sleep(time.Minute)
			synctest.Wait()
			for len(host.registrations) > 0 {
				<-host.registrations
			}
			if agent.Ready() != ready || len(host.pending) != queued {
				t.Fatalf("ready %v with %d queued jobs", agent.Ready(), len(host.pending))
			}
		}
		check(true, 0)
		host.Store(&answers{down: errors.New("Docker is unavailable")})
		check(false, 0)
		host.submit("job")
		check(false, 1)
		host.Store(&answers{})
		check(true, 0)
		if receive(t, host.started) != "job" {
			t.Fatal("wrong job")
		}
		host.returns <- runner.Outcome{}
		receive(t, host.completed)
		cancel()
		if err := receive(t, stopped); err != nil {
			t.Fatal(err)
		}
	})
}

// brokenDocker answers all requests, but starts containers only while it is not broken.
type brokenDocker struct {
	*testLab
	broken atomic.Bool
	checks atomic.Int32
	// lateFault reports the broken Docker only after the time of the build is over.
	lateFault bool
}

// Run plays a build that the test ends, or one with a late error.
func (docker *brokenDocker) Run(ctx context.Context, job model.Job, progress *runner.Progress) runner.Outcome {
	late := docker.lateFault
	outcome := docker.testLab.Run(ctx, job, progress)
	if late {
		outcome.Err = runner.ErrDocker
	}
	return outcome
}

// CheckDocker counts the test containers.
func (docker *brokenDocker) CheckDocker(context.Context) error {
	docker.checks.Add(1)
	if docker.broken.Load() {
		return errors.New("no space left on device")
	}
	return nil
}

// A broken Docker says nothing about the submissions. The agent returns the job and leaves the
// others in the queue until a test container starts.
func TestBrokenDocker(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		docker := &brokenDocker{testLab: newLab()}
		agent := New(config.Config{Name: "local", Slots: 1, Timeout: time.Hour, FailureLimit: 2}, docker, docker)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- agent.Run(ctx) }()
		// forget drops the registrations, because their channel has little room.
		forget := func() {
			synctest.Wait()
			for len(docker.registrations) > 0 {
				<-docker.registrations
			}
		}
		fail := func() {
			docker.returns <- runner.Outcome{Err: fmt.Errorf("%w: no space left on device", runner.ErrDocker)}
		}

		docker.broken.Store(true)
		docker.submit("first")
		docker.submit("second")
		receive(t, docker.started)
		fail()
		if job := receive(t, docker.retried); job.ID != "first" {
			t.Fatalf("returned job %s", job.ID)
		}
		for range 9 {
			time.Sleep(10 * time.Second)
			forget()
		}
		if len(docker.started) != 0 || len(docker.pending) != 1 || agent.Ready() || docker.checks.Load() < 2 {
			t.Fatalf("%d started, %d queued, ready %v, %d checks", len(docker.started), len(docker.pending), agent.Ready(), docker.checks.Load())
		}

		docker.broken.Store(false)
		time.Sleep(31 * time.Second)
		forget()
		if id := receive(t, docker.started); id != "second" || !agent.Ready() {
			t.Fatalf("started %s, ready %v", id, agent.Ready())
		}
		docker.returns <- runner.Outcome{}
		if result := receive(t, docker.completed); result.BuildJobQueueItem.Status != model.Successful {
			t.Fatal("wrong result after the repair")
		}

		// The time of the build can run out while the agent removes the container.
		docker.lateFault = true
		docker.submit("slow")
		receive(t, docker.started)
		time.Sleep(agent.config.Timeout + time.Second)
		forget()
		if job := receive(t, docker.retried); job.ID != "slow" || len(docker.completed) != 0 {
			t.Fatalf("returned job %s, %d results", job.ID, len(docker.completed))
		}
		docker.lateFault = false
		time.Sleep(31 * time.Second)
		forget()

		// A job must not go around forever.
		docker.pending <- model.Job{ID: "last", RetryCount: maxRetries}
		docker.commands <- model.Command{Action: model.JobAvailable}
		receive(t, docker.started)
		fail()
		if result := receive(t, docker.completed); result.BuildJobQueueItem.Status != model.Failed || len(docker.retried) != 0 {
			t.Fatal("job without retries left has not failed")
		}
		forget()
		cancel()
		if err := receive(t, stopped); err != nil {
			t.Fatal(err)
		}
	})
}
