package agent

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"testing"
	"testing/synctest"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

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

func (lab *testLab) Subscribe(context.Context) (<-chan model.Command, error) {
	return lab.commands, nil
}
func (lab *testLab) Claim(_ context.Context, agent model.Agent) (*model.Job, error) {
	select {
	case queued := <-lab.pending:
		if !lab.reported {
			return nil, errors.New("claimed before refreshing the address")
		}
		job := queued.Start(agent, time.Now().UTC())
		return &job, nil
	default:
		return nil, nil
	}
}
func (lab *testLab) Complete(_ context.Context, result model.Result, _ bool) (bool, error) {
	lab.completed <- result
	return true, nil
}
func (lab *testLab) Requeue(_ context.Context, job model.Job) (bool, error) {
	lab.retried <- job
	return true, nil
}
func (lab *testLab) Register(_ context.Context, registration model.Registration) error {
	details := *registration.BuildAgentDetails
	registration.BuildAgentDetails = &details
	lab.registrations <- registration
	return nil
}
func (lab *testLab) Withdraw(_ context.Context, name string) error { lab.withdrawn <- name; return nil }
func (lab *testLab) Report(_ context.Context, name string, report *model.AddressReport) error {
	lab.reported = name == "local" && len(report.Addresses) == 1 && report.Addresses[0] == "127.0.0.1"
	return nil
}
func (*testLab) Sweep(context.Context) error                              { return nil }
func (*testLab) Processing(context.Context) (map[string]model.Job, error) { return nil, nil }
func (*testLab) RemoveAttempt(context.Context, model.Job) error           { return nil }
func (*testLab) Version(context.Context) (string, error)                  { return "1.0", nil }
func (*testLab) OperatingSystem(context.Context) (string, error)          { return "", nil }
func (*testLab) PublicKey() *string                                       { return nil }
func (*testLab) ObservedAddress(context.Context) (string, error)          { return "127.0.0.1", nil }
func (*testLab) Active(context.Context, *runner.Progress) bool            { return true }
func (lab *testLab) Run(ctx context.Context, job model.Job, _ *runner.Progress) runner.Outcome {
	lab.started <- job.ID
	select {
	case <-ctx.Done():
		return runner.Outcome{Err: ctx.Err()}
	case outcome := <-lab.returns:
		return outcome
	}
}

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

func newLab() *testLab {
	return &testLab{commands: make(chan model.Command, 8), pending: make(chan model.Job, 8), retried: make(chan model.Job, 8), completed: make(chan model.Result, 8),
		registrations: make(chan model.Registration, 32), started: make(chan string, 8), returns: make(chan runner.Outcome, 8), withdrawn: make(chan string, 1)}
}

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

func (lab *testLab) submit(id string) {
	lab.pending <- model.Job{ID: id, CloneToken: new("synthetic")}
	lab.commands <- model.Command{Action: model.JobAvailable}
}

func (lab *testLab) status(t *testing.T, status model.AgentStatus) model.Registration {
	t.Helper()
	for {
		registration := receive(t, lab.registrations)
		if registration.Status == status {
			return registration
		}
	}
}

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
			agent.fill(t.Context())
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

type lockedStore struct {
	*testLab
	responses []error
	observed  []model.Result
	missing   bool
}

func (store *lockedStore) Complete(_ context.Context, item model.Result, canceled bool) (bool, error) {
	err := store.responses[0]
	store.responses = store.responses[1:]
	if err == nil && store.missing && !canceled {
		return false, model.ErrMissing
	}
	store.observed = append(store.observed, item)
	return err == nil, err
}

func (store *lockedStore) Requeue(context.Context, model.Job) (bool, error) {
	return !store.missing, nil
}

func TestDelayedCompletionKeepsSlotAndOriginalResult(t *testing.T) {
	for _, reason := range []error{model.ErrContended, fmt.Errorf("%w: connection refused", model.ErrUnavailable)} {
		testDelayedCompletion(t, reason)
	}
}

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

type missingStore struct{ *testLab }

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

type staleLab struct {
	*testLab
	processing map[string]model.Job
	removed    []string
}

func (stale *staleLab) Processing(context.Context) (map[string]model.Job, error) {
	return stale.processing, nil
}
func (stale *staleLab) RemoveAttempt(_ context.Context, job model.Job) error {
	stale.removed = append(stale.removed, job.ID)
	delete(stale.processing, job.ID)
	return nil
}
func (stale *staleLab) Active(context.Context, *runner.Progress) bool    { return false }
func (stale *staleLab) Requeue(context.Context, model.Job) (bool, error) { return false, nil }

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
