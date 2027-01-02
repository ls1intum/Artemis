package agent

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"log"
	"log/slog"
	"strings"
	"sync/atomic"
	"testing"
	"testing/synctest"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

// testLab replaces both the data store and the runner of an agent. A test sends jobs, commands
// and build results into its channels and receives what the agent does from the others.
type testLab struct {
	commands      chan model.Command
	pending       chan model.Job
	retried       chan model.Job
	completed     chan model.Result
	registrations chan model.Registration
	started       chan string
	returns       chan runner.Outcome
	withdrawn     chan string
	reported      bool
}

// Subscribe returns the channel that submit and the tests send commands to.
func (lab *testLab) Subscribe(context.Context) (<-chan model.Command, error) {
	return lab.commands, nil
}

// Claim takes a submitted job. It fails if the agent has not reported its address before,
// because LocalVC could refuse the clone then.
func (lab *testLab) Claim(_ context.Context, agent model.Agent, yield func(model.Job) bool) (*model.Job, error) {
	select {
	case queued := <-lab.pending:
		if !lab.reported {
			return nil, errors.New("claimed before refreshing the address")
		}
		if yield != nil && yield(queued) {
			lab.pending <- queued
			return nil, nil
		}
		job := queued.Start(agent, time.Now().UTC())
		return &job, nil
	default:
		return nil, nil
	}
}

// Complete accepts every result.
func (lab *testLab) Complete(_ context.Context, result model.Result, _ bool) (bool, error) {
	lab.completed <- result
	return true, nil
}
func (lab *testLab) Requeue(_ context.Context, job model.Job) (bool, error) {
	lab.retried <- job
	return true, nil
}

// Register copies the details, because the agent changes them later.
func (lab *testLab) Register(_ context.Context, registration model.Registration) error {
	details := *registration.BuildAgentDetails
	registration.BuildAgentDetails = &details
	lab.registrations <- registration
	return nil
}
func (lab *testLab) Withdraw(_ context.Context, name string) error { lab.withdrawn <- name; return nil }

// Report remembers whether the agent has published the right address.
func (lab *testLab) Report(_ context.Context, name string, report *model.AddressReport) error {
	lab.reported = name == "local" && len(report.Addresses) == 1 && report.Addresses[0] == "127.0.0.1"
	return nil
}

// The remaining methods have fixed answers.

func (*testLab) Sweep(context.Context) error                              { return nil }
func (*testLab) Processing(context.Context) (map[string]model.Job, error) { return nil, nil }
func (*testLab) RemoveAttempt(context.Context, model.Job) error           { return nil }
func (*testLab) Version(context.Context) (string, error)                  { return "1.0", nil }
func (*testLab) YieldToWarmAgent(job model.Job) bool                      { return job.ID == "warm-elsewhere" }
func (*testLab) RankGradleImages(string)                                  {}
func (*testLab) PrewarmGradle(context.Context)                            {}
func (*testLab) DrainGradle()                                             {}
func (*testLab) OperatingSystem(context.Context) (string, error)          { return "", nil }
func (*testLab) PublicKey() *string                                       { return nil }
func (*testLab) ObservedAddress(context.Context) (string, error)          { return "127.0.0.1", nil }
func (*testLab) CheckDocker(context.Context) error                        { return nil }
func (*testLab) Active(context.Context, *runner.Progress) bool            { return true }

// Run plays a build that lasts until a test sends its outcome or the agent stops it.
func (lab *testLab) Run(ctx context.Context, job model.Job, _ *runner.Progress) runner.Outcome {
	lab.started <- job.ID
	select {
	case <-ctx.Done():
		return runner.Outcome{Err: ctx.Err()}
	case outcome := <-lab.returns:
		return outcome
	}
}

// receive returns the next value of a channel and fails the test if there is none in time.
func receive[T any](t *testing.T, channel <-chan T) T {
	t.Helper()
	select {
	case result := <-channel:
		return result
	case <-time.After(5 * time.Second):
		t.Fatal("missing event")
	}
	var zero T
	return zero
}

// newLab creates the channels. They have room for several values, so the agent does not have
// to wait for the test.
func newLab() *testLab {
	return &testLab{commands: make(chan model.Command, 8), pending: make(chan model.Job, 8), retried: make(chan model.Job, 8), completed: make(chan model.Result, 8),
		registrations: make(chan model.Registration, 32), started: make(chan string, 8), returns: make(chan runner.Outcome, 8), withdrawn: make(chan string, 1)}
}

// startLab runs an agent for the test and checks at the end that it stops and withdraws. The
// returned function sends the shutdown signal earlier.
func startLab(t *testing.T, slots int, timeout time.Duration) (*testLab, context.CancelFunc) {
	t.Helper()
	lab := newLab()
	ctx, cancel := context.WithCancel(t.Context())
	agent := New(config.Config{Name: "local", Member: "artemis-1", Slots: slots, PauseGrace: 5 * time.Millisecond, Timeout: timeout, FailureLimit: 2, LogLines: 100}, lab, lab)
	stopped := make(chan error, 1)
	go func() { stopped <- agent.Run(ctx) }()
	t.Cleanup(func() {
		cancel()
		if err := receive(t, stopped); err != nil {
			t.Error(err)
		}
		if receive(t, lab.withdrawn) != "local" || agent.Ready() {
			t.Error("did not exit cleanly")
		}
	})
	if registration := receive(t, lab.registrations); registration.Status != model.Idle || registration.MaxNumberOfConcurrentBuildJobs != slots {
		t.Fatal("invalid initial registration")
	}
	return lab, cancel
}

// submit adds a job to the queue and wakes up the agent.
func (lab *testLab) submit(id string) {
	lab.pending <- model.Job{ID: id, CloneToken: new("synthetic")}
	lab.commands <- model.Command{Action: model.JobAvailable}
}

// status waits until the agent publishes the given status and returns that registration.
func (lab *testLab) status(t *testing.T, status model.AgentStatus) model.Registration {
	t.Helper()
	for {
		registration := receive(t, lab.registrations)
		if registration.Status == status {
			return registration
		}
	}
}

// captureLog returns a buffer that receives the log of the agent until the test ends. Read it
// after the agent has stopped, because the agent writes to it at any time before.
func captureLog(t *testing.T) *bytes.Buffer {
	logger, output, flags := slog.Default(), log.Writer(), log.Flags()
	t.Cleanup(func() {
		// SetDefault also redirects the package log, but only in one direction.
		slog.SetDefault(logger)
		log.SetOutput(output)
		log.SetFlags(flags)
	})
	text := &bytes.Buffer{}
	slog.SetDefault(slog.New(slog.NewTextHandler(text, nil)))
	return text
}

// The third job has to wait until the canceled one has freed its slot.
func TestSlotsAndExternalCancellation(t *testing.T) {
	lab, _ := startLab(t, 2, time.Minute)
	for _, id := range []string{"1", "2", "3"} {
		lab.submit(id)
	}
	first, second := receive(t, lab.started), receive(t, lab.started)
	if first == second || first == "3" || second == "3" || len(lab.pending) != 1 {
		t.Fatal("claimed more jobs than slots")
	}
	lab.commands <- model.Command{Action: model.Cancel, Target: first}
	result := receive(t, lab.completed)
	if result.BuildJobQueueItem.ID != first || result.Exception.Status != model.Cancelled || result.Exception.Message != "Build job with id "+first+" was cancelled." || result.BuildJobQueueItem.CloneToken != nil {
		t.Fatal("wrong cancellation result")
	}
	if receive(t, lab.started) != "3" {
		t.Fatal("slot not reused")
	}
	for range 2 {
		lab.returns <- runner.Outcome{}
		receive(t, lab.completed)
	}
	stats := lab.status(t, model.Idle).BuildAgentDetails
	if stats.TotalBuilds != 3 || stats.SuccessfulBuilds != 2 || stats.CancelledBuilds != 1 {
		t.Fatal("incorrect statistics")
	}
}

// slowRunner needs time to remove the container of a stopped build.
type slowRunner struct {
	*testLab
	cleanup chan struct{}
}

// Run returns after the test has allowed the end of the cleanup.
func (slow *slowRunner) Run(ctx context.Context, job model.Job, progress *runner.Progress) runner.Outcome {
	outcome := slow.testLab.Run(ctx, job, progress)
	<-slow.cleanup
	return outcome
}

// Core has queued the job again, and the same agent claims it a second time.
func TestReclaimedJobReplacesOldAttempt(t *testing.T) {
	for _, oldFirst := range []bool{true, false} {
		lab := &testLab{pending: make(chan model.Job, 1), started: make(chan string, 2), returns: make(chan runner.Outcome), registrations: make(chan model.Registration, 2), reported: true}
		store := &lockedStore{testLab: lab, responses: []error{nil, nil}}
		cleanup := make(chan struct{})
		agent := New(config.Config{Slots: 2, Timeout: time.Minute, FailureLimit: 2}, store, &slowRunner{lab, cleanup})
		for retry := range 2 {
			lab.pending <- model.Job{ID: "job", RetryCount: retry}
			agent.fill(t.Context(), false)
			if retry == 1 {
				select {
				case <-lab.started:
					t.Fatal("started before the old attempt has cleaned up")
				case <-time.After(20 * time.Millisecond):
				}
				close(cleanup)
			}
			receive(t, lab.started)
		}
		old := receive(t, agent.finished)
		if old.attempt.job.RetryCount != 0 {
			t.Fatal("the old attempt was not stopped")
		}
		lab.returns <- runner.Outcome{}
		replacement := receive(t, agent.finished)
		order := []*completion{&replacement, &old}
		if oldFirst {
			order = []*completion{&old, &replacement}
		}
		for _, done := range order {
			if err := agent.finish(t.Context(), done); err != nil {
				t.Fatal(err)
			}
		}
		if len(store.observed) != 1 || store.observed[0].BuildJobQueueItem.RetryCount != 1 || len(agent.active) != 0 {
			t.Fatalf("old attempt first: %v, published results: %d", oldFirst, len(store.observed))
		}
	}
}

// A pause returns the running job to the queue. After it the agent claims jobs again.
func TestPauseRequeuesWithoutPublishing(t *testing.T) {
	lab, _ := startLab(t, 1, time.Minute)
	lab.submit("first")
	receive(t, lab.started)
	lab.commands <- model.Command{Action: model.Pause, Target: "local"}
	lab.status(t, model.Paused)
	if job := receive(t, lab.retried); job.ID != "first" || job.CloneToken == nil {
		t.Fatal("incorrect retry")
	}
	lab.submit("next")
	lab.commands <- model.Command{Action: model.Resume, Target: "local"}
	if receive(t, lab.started) != "next" || len(lab.completed) != 0 {
		t.Fatal("interrupted attempt published a result")
	}
	lab.returns <- runner.Outcome{}
	receive(t, lab.completed)
}

// A wrong network or image does not count, but two other failures in a row pause the agent.
func TestFailureThresholdAndRecovery(t *testing.T) {
	lab, _ := startLab(t, 1, time.Minute)
	for i, err := range []error{runner.ErrNetwork, runner.ErrImage, errors.New("failure"), errors.New("failure")} {
		lab.submit("job")
		receive(t, lab.started)
		lab.returns <- runner.Outcome{Err: err}
		if result := receive(t, lab.completed); result.Exception.Status != model.Failed {
			t.Fatal("missing exception")
		}
		if i < 3 {
			lab.status(t, model.Idle)
		}
	}
	if lab.status(t, model.SelfPaused).BuildAgentDetails.ConsecutiveBuildFailures != 2 {
		t.Fatal("wrong failure threshold")
	}
	lab.commands <- model.Command{Action: model.Resume, Target: "local"}
	if lab.status(t, model.Idle).BuildAgentDetails.ConsecutiveBuildFailures != 0 {
		t.Fatal("failure counter not reset")
	}
}

// A student with an endless loop must not pause the agents. Timeouts of different
// participations do count, because the agent can be too slow.
func TestRepeatedTimeoutsCountOnce(t *testing.T) {
	agent := New(config.Config{Name: "local", FailureLimit: 3}, nil, nil)
	now := time.Now()
	for i, step := range []struct {
		participation int64
		status        model.BuildStatus
		want          int
	}{
		{1, model.Timeout, 1}, {1, model.Timeout, 1}, {2, model.Timeout, 2}, {1, model.Timeout, 2},
		{1, model.Successful, 0}, {1, model.Timeout, 1},
	} {
		agent.record(model.Job{ParticipationID: step.participation, Status: step.status, JobTimingInfo: model.Timing{BuildStartDate: &now, BuildCompletionDate: &now}}, nil)
		if agent.details.ConsecutiveBuildFailures != step.want {
			t.Fatalf("step %d: %d failures, want %d", i, agent.details.ConsecutiveBuildFailures, step.want)
		}
	}
	agent.paused = model.SelfPaused
	agent.control(model.Command{Action: model.Resume, Target: "local"})
	agent.record(model.Job{ParticipationID: 1, Status: model.Timeout, JobTimingInfo: model.Timing{BuildStartDate: &now, BuildCompletionDate: &now}}, nil)
	if agent.details.ConsecutiveBuildFailures != 1 {
		t.Fatal("the resumed agent still knows the old timeouts")
	}
}

// The administrator finds the reason of a failed build in the log of the agent. The store
// refuses the first attempt to publish, which must not repeat the reason.
func TestReasonOfFailedBuildIsLoggedOnce(t *testing.T) {
	text := captureLog(t)
	synctest.Test(t, func(t *testing.T) {
		lab := newLab()
		store := &lockedStore{testLab: lab, responses: []error{model.ErrContended, nil, nil}}
		agent := New(config.Config{Name: "local", Slots: 1, Timeout: time.Minute, FailureLimit: 2}, store, lab)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- agent.Run(ctx) }()
		for _, outcome := range []runner.Outcome{{Err: errors.New("no space left on device")}, {}} {
			lab.submit("job")
			receive(t, lab.started)
			lab.returns <- outcome
			time.Sleep(2 * time.Second)
		}
		if cancel(); receive(t, stopped) != nil || len(store.observed) != 3 {
			t.Fatal("did not publish both results")
		}
	})
	if strings.Count(text.String(), "build failed") != 1 || !strings.Contains(text.String(), `level=WARN msg="build failed" id=job error="no space left on device"`) {
		t.Fatalf("the reason is not logged once:\n%s", text)
	}
}

// panicRunner has a bug that only the job with the ID "broken" triggers.
type panicRunner struct{ *testLab }

// Run panics for this job and plays a normal build for all others.
func (broken *panicRunner) Run(ctx context.Context, job model.Job, progress *runner.Progress) runner.Outcome {
	if job.ID == "broken" {
		panic("bug in the runner")
	}
	return broken.testLab.Run(ctx, job, progress)
}

// A panic fails its own build. The other build goes on, and the slot takes the next job.
func TestPanicFailsOnlyItsBuild(t *testing.T) {
	text := captureLog(t)
	synctest.Test(t, func(t *testing.T) {
		lab := newLab()
		agent := New(config.Config{Name: "local", Slots: 2, Timeout: time.Minute, FailureLimit: 2, LogLines: 100}, lab, &panicRunner{lab})
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- agent.Run(ctx) }()
		lab.submit("other")
		receive(t, lab.started)
		lab.submit("broken")
		result := receive(t, lab.completed)
		if result.BuildJobQueueItem.ID != "broken" || result.BuildJobQueueItem.Status != model.Failed || len(result.BuildLogs) != 1 || !strings.Contains(result.BuildLogs[0].Log, "Error while executing build job broken") {
			t.Fatalf("wrong result of the panic: %+v", result)
		}
		lab.submit("next")
		if receive(t, lab.started) != "next" {
			t.Fatal("slot not reused")
		}
		for range 2 {
			lab.returns <- runner.Outcome{}
			if result := receive(t, lab.completed); result.BuildJobQueueItem.Status != model.Successful {
				t.Fatal("the panic has affected another build")
			}
		}
		cancel()
		if err := receive(t, stopped); err != nil {
			t.Fatal(err)
		}
	})
	if !strings.Contains(text.String(), `msg="build panicked" id=broken panic="bug in the runner"`) || !strings.Contains(text.String(), "(*panicRunner).Run") {
		t.Fatalf("missing job ID or stack:\n%s", text)
	}
}

// A build that takes too long gets a result, but one that a shutdown stops is queued again.
func TestTimeoutAndShutdown(t *testing.T) {
	lab, cancel := startLab(t, 1, 100*time.Millisecond)
	lab.submit("timeout")
	result := receive(t, lab.completed)
	if result.Exception.Status != model.Timeout || !strings.Contains(result.BuildLogs[0].Log, "Timed out") {
		t.Fatal("wrong timeout")
	}
	receive(t, lab.started)
	lab.submit("shutdown")
	receive(t, lab.started)
	cancel()
	if receive(t, lab.retried).ID != "shutdown" {
		t.Fatal("shutdown lost job")
	}
}

// pullingRunner has to download the image first, which takes two minutes.
type pullingRunner struct{ *testLab }

// Run plays the download before the build.
func (pulling *pullingRunner) Run(ctx context.Context, job model.Job, progress *runner.Progress) runner.Outcome {
	progress.Fetching.Store(true)
	time.Sleep(2 * time.Minute)
	progress.Fetching.Store(false)
	return pulling.testLab.Run(ctx, job, progress)
}

// The timeout is meant for the build script. The time of the download must not count, and all of
// the time after it must.
func TestTimeoutStartsAfterImagePull(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		lab := newLab()
		agent := New(config.Config{Name: "local", Slots: 1, Timeout: 30 * time.Second, FailureLimit: 2}, lab, &pullingRunner{lab})
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- agent.Run(ctx) }()
		start := time.Now()
		lab.submit("job")
		result := <-lab.completed
		if duration := time.Since(start).Round(time.Second); duration != 150*time.Second || result.BuildJobQueueItem.Status != model.Timeout {
			t.Errorf("the build ended after %s with status %s", duration, result.BuildJobQueueItem.Status)
		}
		cancel()
		if err := receive(t, stopped); err != nil {
			t.Fatal(err)
		}
	})
}

// lockedStore answers each call of Complete with the next of its responses and records the
// results. With missing it behaves as if the jobs were no longer registered.
type lockedStore struct {
	*testLab
	responses []error
	observed  []model.Result
	missing   bool
}

// Complete returns the next response.
func (store *lockedStore) Complete(_ context.Context, item model.Result, canceled bool) (bool, error) {
	err := store.responses[0]
	store.responses = store.responses[1:]
	if err == nil && store.missing && !canceled {
		return false, model.ErrMissing
	}
	store.observed = append(store.observed, item)
	return err == nil, err
}

// Requeue works only for a registered job.
func (store *lockedStore) Requeue(context.Context, model.Job) (bool, error) {
	return !store.missing, nil
}

// The store can refuse a result for a while. Trying again must send the same result.
func TestDelayedCompletionKeepsSlotAndOriginalResult(t *testing.T) {
	for _, reason := range []error{model.ErrContended, fmt.Errorf("%w: connection refused", model.ErrUnavailable)} {
		testDelayedCompletion(t, reason)
	}
}

// testDelayedCompletion refuses the result once for the given reason.
func testDelayedCompletion(t *testing.T, reason error) {
	store := &lockedStore{responses: []error{reason, nil}}
	agent := New(config.Config{FailureLimit: 2}, store, nil)
	ctx, cancel := context.WithCancelCause(t.Context())
	attempt := &buildAttempt{job: model.Job{ID: "first"}.Start(agent.identity, time.Now().UTC()), ctx: ctx, cancel: cancel}
	agent.active["first"] = attempt
	if err := agent.finish(t.Context(), &completion{attempt: attempt}); err != nil || len(agent.active) != 1 || attempt.pending == nil || agent.details.TotalBuilds != 0 {
		t.Fatal("unwritten result released a slot")
	}
	if err := agent.finish(t.Context(), attempt.pending); err != nil || len(agent.active) != 0 || agent.details.TotalBuilds != 1 {
		t.Fatal("delayed completion failed")
	}
	first, second := store.observed[0].BuildJobQueueItem, store.observed[1].BuildJobQueueItem
	if first.Status != second.Status || !first.JobTimingInfo.BuildCompletionDate.Equal(*second.JobTimingInfo.BuildCompletionDate) {
		t.Fatal("terminal result was changed while waiting")
	}
}

// A job that is no longer registered was canceled or given to another agent.
// Core sends the cancellation after it has removed the job. The command can be
// meant for the other agent, so an earlier success must not be published.
func TestCompletionOfMissingJob(t *testing.T) {
	cancellation := model.Command{Action: model.Cancel, Target: "missing"}
	for _, cause := range []error{nil, errRequeue, context.DeadlineExceeded} {
		for _, canceledAt := range []int{0, 1, -1} {
			synctest.Test(t, func(t *testing.T) {
				store := &lockedStore{responses: []error{nil, nil}, missing: true}
				agent := New(config.Config{FailureLimit: 2}, store, nil)
				ctx, cancel := context.WithCancelCause(t.Context())
				attempt := &buildAttempt{job: model.Job{ID: "missing"}.Start(agent.identity, time.Now().UTC()), ctx: ctx, cancel: cancel}
				agent.active["missing"] = attempt
				if cause != nil {
					cancel(cause)
				}
				done := &completion{attempt: attempt}
				for try := 0; try < 2 && agent.active["missing"] != nil; try++ {
					if try == canceledAt {
						agent.control(cancellation)
					}
					if err := agent.finish(t.Context(), done); err != nil {
						t.Fatal(err)
					}
					if try == 0 && canceledAt != 0 && attempt.pending == nil {
						t.Fatal("did not wait for the cancellation")
					}
					time.Sleep(time.Second)
				}
				published := int64(1)
				if canceledAt < 0 {
					published = 0
				}
				if int64(len(store.observed)) != published || agent.details.TotalBuilds != published || len(agent.active) != 0 {
					t.Fatalf("cause %v, canceled at %d: %d results", cause, canceledAt, len(store.observed))
				}
				if published == 1 && store.observed[0].BuildJobQueueItem.Status != model.Cancelled {
					t.Fatalf("cause %v, canceled at %d: status %s", cause, canceledAt, store.observed[0].BuildJobQueueItem.Status)
				}
			})
		}
	}
}

// missingStore has no registered job, so it only accepts the results of canceled ones.
type missingStore struct{ *testLab }

// Complete passes the result of a canceled job to the lab.
func (store *missingStore) Complete(ctx context.Context, item model.Result, canceled bool) (bool, error) {
	if !canceled {
		return false, model.ErrMissing
	}
	return store.testLab.Complete(ctx, item, canceled)
}

// The first result has already started the retry timer. The second one must
// still wait a full second for its cancellation.
func TestMissingJobsWaitSeparately(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		lab := newLab()
		agent := New(config.Config{Name: "local", Slots: 2, Timeout: time.Minute, FailureLimit: 2}, &missingStore{lab}, lab)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- agent.Run(ctx) }()
		for _, id := range []string{"dropped", "canceled"} {
			lab.submit(id)
			receive(t, lab.started)
			lab.returns <- runner.Outcome{}
			time.Sleep(900 * time.Millisecond)
		}
		lab.commands <- model.Command{Action: model.Cancel, Target: "canceled"}
		if result := receive(t, lab.completed); result.BuildJobQueueItem.ID != "canceled" {
			t.Fatal("published the result of a job without a cancellation")
		}
		time.Sleep(3 * time.Second)
		if cancel(); receive(t, stopped) != nil || len(lab.completed) != 0 {
			t.Fatal("did not finish cleanly")
		}
	})
}

// busyStore needs two seconds for each registration while slow is set.
type busyStore struct {
	*testLab
	slow atomic.Bool
}

// Register keeps the event loop busy.
func (store *busyStore) Register(ctx context.Context, registration model.Registration) error {
	if store.slow.Load() {
		time.Sleep(2 * time.Second)
	}
	return store.testLab.Register(ctx, registration)
}

// During a shutdown a build ends in time, but the event loop is busy until after the grace
// period. It then finds both events and takes one of them at random, so the test runs several
// times. The finished result must win each time.
func TestFinishedBuildIsNotRepeated(t *testing.T) {
	for range 20 {
		synctest.Test(t, func(t *testing.T) {
			lab := newLab()
			store := &busyStore{testLab: lab}
			agent := New(config.Config{Name: "local", Slots: 1, Timeout: time.Minute, PauseGrace: time.Second, FailureLimit: 2}, store, lab)
			ctx, shutdown := context.WithCancel(t.Context())
			stopped := make(chan error, 1)
			go func() { stopped <- agent.Run(ctx) }()
			lab.submit("job")
			receive(t, lab.started)
			synctest.Wait()
			store.slow.Store(true)
			shutdown()
			synctest.Wait()
			lab.returns <- runner.Outcome{}
			if err := <-stopped; err != nil {
				t.Fatal(err)
			}
			if len(lab.retried) != 0 || len(lab.completed) != 1 || (<-lab.completed).BuildJobQueueItem.Status != model.Successful {
				t.Fatal("the finished build was queued again")
			}
		})
	}
}

// Core removes a canceled job, so nobody else would report its end.
func TestCancellationDuringShutdown(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		lab := newLab()
		agent := New(config.Config{Name: "local", Slots: 1, Timeout: time.Minute, PauseGrace: 30 * time.Second, FailureLimit: 2}, &missingStore{lab}, lab)
		ctx, shutdown := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- agent.Run(ctx) }()
		lab.submit("job")
		receive(t, lab.started)
		shutdown()
		lab.status(t, model.Paused)
		lab.commands <- model.Command{Action: model.Resume, Target: "local"}
		lab.commands <- model.Command{Action: model.Cancel, Target: "job"}
		if result := receive(t, lab.completed); result.Exception.Status != model.Cancelled {
			t.Fatal("wrong cancellation result")
		}
		if err := receive(t, stopped); err != nil || agent.paused != model.Paused {
			t.Fatal("did not finish the shutdown")
		}
	})
}

// After an unknown error the result may have arrived. Sending it again could grade it twice.
func TestAmbiguousCompletionIsNotReplayed(t *testing.T) {
	store := &lockedStore{responses: []error{errors.New("connection lost")}}
	agent := New(config.Config{FailureLimit: 2}, store, nil)
	ctx, cancel := context.WithCancelCause(t.Context())
	attempt := &buildAttempt{job: model.Job{ID: "uncertain"}.Start(agent.identity, time.Now().UTC()), ctx: ctx, cancel: cancel}
	agent.active["uncertain"] = attempt
	if err := agent.finish(t.Context(), &completion{attempt: attempt}); err == nil || len(agent.active) != 0 || attempt.pending != nil || agent.details.TotalBuilds != 0 {
		t.Fatal("ambiguous response was retried")
	}
}

// staleLab has claimed jobs, but none of their containers runs.
type staleLab struct {
	*testLab
	processing map[string]model.Job
	removed    []string
}

// Processing returns the claimed jobs of the test.
func (stale *staleLab) Processing(context.Context) (map[string]model.Job, error) {
	return stale.processing, nil
}

// RemoveAttempt records which jobs the agent has removed.
func (stale *staleLab) RemoveAttempt(_ context.Context, job model.Job) error {
	stale.removed = append(stale.removed, job.ID)
	delete(stale.processing, job.ID)
	return nil
}

// Active never finds a container.
func (stale *staleLab) Active(context.Context, *runner.Progress) bool { return false }

// Requeue fails as if the core had canceled the job at the same time.
func (stale *staleLab) Requeue(context.Context, model.Job) (bool, error) { return false, nil }

// Four claimed jobs: one that the agent does not know, one whose container is gone, one of
// another process, and one that has just started. Only the first two are touched.
func TestStaleDetectionAndConcurrentCancellation(t *testing.T) {
	old := time.Now().UTC().Add(-3 * time.Minute)
	self := model.NewAgent("agent", "artemis-test", "")
	other := model.NewAgent("agent", "artemis-other", "")
	store := &staleLab{testLab: &testLab{completed: make(chan model.Result, 1)}, processing: map[string]model.Job{
		"removed": model.Job{ID: "removed"}.Start(self, old),
		"missing": model.Job{ID: "missing"}.Start(self, old),
		"other":   model.Job{ID: "other"}.Start(other, old),
		"young":   model.Job{ID: "young"}.Start(self, time.Now().UTC()),
	}}
	agent := New(config.Config{Member: "artemis-test", FailureLimit: 2}, store, store)
	agent.details.StartDate = old
	ctx, cancel := context.WithCancelCause(t.Context())
	attempt := &buildAttempt{job: store.processing["missing"], ctx: ctx, cancel: cancel}
	agent.active["missing"] = attempt
	for range 5 {
		agent.checkStale(t.Context())
	}
	if ctx.Err() != nil || len(store.removed) != 1 || store.removed[0] != "removed" {
		t.Fatal("cleaned up another attempt or intervened too early")
	}
	agent.checkStale(t.Context())
	if !errors.Is(context.Cause(ctx), errRequeue) {
		t.Fatal("expected an internal handoff")
	}
	if err := agent.finish(t.Context(), &completion{attempt: attempt}); err != nil {
		t.Fatal(err)
	}
	if result := receive(t, store.completed); result.BuildJobQueueItem.Status != model.Cancelled {
		t.Fatal("lost external cancellation during requeue")
	}
}

// The container of a build is gone before the event loop receives its result. The check for
// stale jobs must not take this for a lost build.
func TestStaleDetectionKeepsFinishedBuild(t *testing.T) {
	old := time.Now().UTC().Add(-3 * time.Minute)
	job := model.Job{ID: "finished"}.Start(model.NewAgent("agent", "artemis-test", ""), old)
	store := &staleLab{testLab: newLab(), processing: map[string]model.Job{"finished": job}}
	agent := New(config.Config{Member: "artemis-test", FailureLimit: 2}, store, store)
	agent.details.StartDate = old
	ctx, cancel := context.WithCancelCause(t.Context())
	attempt := &buildAttempt{job: job, ctx: ctx, cancel: cancel, ended: make(chan struct{})}
	agent.active["finished"] = attempt
	close(attempt.ended)
	for range 10 {
		agent.checkStale(t.Context())
	}
	if err := agent.finish(t.Context(), &completion{attempt: attempt}); err != nil {
		t.Fatal(err)
	}
	if result := receive(t, store.completed); result.BuildJobQueueItem.Status != model.Successful {
		t.Fatalf("the finished build ended as %s", result.BuildJobQueueItem.Status)
	}
}

type prewarmRunner struct {
	*testLab
	offers, drains int
	preparing      bool
}

func (r *prewarmRunner) PrepareWhenIdle() bool         { return r.preparing }
func (r *prewarmRunner) PrewarmGradle(context.Context) { r.offers++ }
func (r *prewarmRunner) DrainGradle()                  { r.drains++ }

func TestPrewarmOnlyWhenTheQueueAndAgentAreIdle(t *testing.T) {
	lab := newLab()
	r := &prewarmRunner{testLab: lab}
	a := New(config.Config{Name: "local", Slots: 2, Timeout: time.Minute}, lab, r)
	lab.reported = true
	r.preparing = true
	a.fill(t.Context(), false)
	if r.offers != 0 {
		t.Fatal("cache preparation and prewarming competed for the idle slot")
	}
	r.preparing = false
	a.fill(t.Context(), false)
	if r.offers != 1 {
		t.Fatal("an idle agent did not offer to prewarm")
	}
	lab.pending <- model.Job{ID: "first"}
	a.fill(t.Context(), false)
	if receive(t, lab.started) != "first" || r.offers != 1 {
		t.Fatal("prewarming competed with a queued build")
	}
	a.pause(model.Paused)
	if r.drains != 1 {
		t.Fatal("did not release spares on pause")
	}
	lab.returns <- runner.Outcome{}
	receive(t, a.finished)
}

func TestColdFallbackDoesNotRequireAnotherNotification(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		lab, _ := startLab(t, 1, time.Minute)
		synctest.Wait()
		lab.submit("warm-elsewhere")
		synctest.Wait()
		if len(lab.pending) != 1 || len(lab.started) != 0 {
			t.Fatal("cold agent took the job immediately")
		}
		time.Sleep(200 * time.Millisecond)
		synctest.Wait()
		if len(lab.started) != 1 || <-lab.started != "warm-elsewhere" {
			t.Fatal("job was not claimed on the fallback timer")
		}
		lab.returns <- runner.Outcome{}
		receive(t, lab.completed)
	})
}
