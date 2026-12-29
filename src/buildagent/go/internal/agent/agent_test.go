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

type lab struct {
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

func (l *lab) Subscribe(context.Context) (<-chan model.Command, error) { return l.commands, nil }
func (l *lab) Claim(_ context.Context, agent model.Agent) (*model.Job, error) {
	select {
	case j := <-l.pending:
		if !l.reported {
			return nil, errors.New("claimed before refreshing the address")
		}
		job := j.Start(agent, time.Now().UTC())
		return &job, nil
	default:
		return nil, nil
	}
}
func (l *lab) Complete(_ context.Context, r model.Result, _ bool) (bool, error) {
	l.completed <- r
	return true, nil
}
func (l *lab) Requeue(_ context.Context, j model.Job) (bool, error) { l.retried <- j; return true, nil }
func (l *lab) Register(_ context.Context, v model.Registration) error {
	d := *v.BuildAgentDetails
	v.BuildAgentDetails = &d
	l.registrations <- v
	return nil
}
func (l *lab) Withdraw(_ context.Context, name string) error { l.withdrawn <- name; return nil }
func (l *lab) Report(_ context.Context, name string, report *model.AddressReport) error {
	l.reported = name == "local" && len(report.Addresses) == 1 && report.Addresses[0] == "127.0.0.1"
	return nil
}
func (*lab) Sweep(context.Context) error                              { return nil }
func (*lab) Processing(context.Context) (map[string]model.Job, error) { return nil, nil }
func (*lab) RemoveAttempt(context.Context, model.Job) error           { return nil }
func (*lab) Version(context.Context) (string, error)                  { return "1.0", nil }
func (*lab) OperatingSystem(context.Context) (string, error)          { return "", nil }
func (*lab) PublicKey() *string                                       { return nil }
func (*lab) ObservedAddress(context.Context) (string, error)          { return "127.0.0.1", nil }
func (*lab) Active(context.Context, *runner.Progress) bool            { return true }
func (l *lab) Run(ctx context.Context, j model.Job, _ *runner.Progress) runner.Outcome {
	l.started <- j.ID
	select {
	case <-ctx.Done():
		return runner.Outcome{Err: ctx.Err()}
	case r := <-l.returns:
		return r
	}
}

func receive[T any](t *testing.T, ch <-chan T) T {
	t.Helper()
	select {
	case result := <-ch:
		return result
	case <-time.After(5 * time.Second):
		t.Fatal("missing event")
	}
	var zero T
	return zero
}

func newLab() *lab {
	return &lab{commands: make(chan model.Command, 8), pending: make(chan model.Job, 8), retried: make(chan model.Job, 8), completed: make(chan model.Result, 8),
		registrations: make(chan model.Registration, 32), started: make(chan string, 8), returns: make(chan runner.Outcome, 8), withdrawn: make(chan string, 1)}
}

func startLab(t *testing.T, slots int, timeout time.Duration) (*lab, context.CancelFunc) {
	t.Helper()
	l := newLab()
	ctx, cancel := context.WithCancel(t.Context())
	a := New(config.Config{Name: "local", Member: "artemis-1", Slots: slots, PauseGrace: 5 * time.Millisecond, Timeout: timeout, FailureLimit: 2, LogLines: 100}, l, l)
	stopped := make(chan error, 1)
	go func() { stopped <- a.Run(ctx) }()
	t.Cleanup(func() {
		cancel()
		if err := receive(t, stopped); err != nil {
			t.Error(err)
		}
		if receive(t, l.withdrawn) != "local" || a.Ready() {
			t.Error("did not exit cleanly")
		}
	})
	if r := receive(t, l.registrations); r.Status != model.Idle || r.MaxNumberOfConcurrentBuildJobs != slots {
		t.Fatal("invalid initial registration")
	}
	return l, cancel
}

func (l *lab) submit(id string) {
	l.pending <- model.Job{ID: id, CloneToken: new("synthetic")}
	l.commands <- model.Command{Action: model.JobAvailable}
}

func (l *lab) status(t *testing.T, status model.AgentStatus) model.Registration {
	t.Helper()
	for {
		r := receive(t, l.registrations)
		if r.Status == status {
			return r
		}
	}
}

func TestSlotsAndExternalCancellation(t *testing.T) {
	l, _ := startLab(t, 2, time.Minute)
	for _, id := range []string{"1", "2", "3"} {
		l.submit(id)
	}
	first, second := receive(t, l.started), receive(t, l.started)
	if first == second || first == "3" || second == "3" || len(l.pending) != 1 {
		t.Fatal("claimed more jobs than slots")
	}
	l.commands <- model.Command{Action: model.Cancel, Target: first}
	r := receive(t, l.completed)
	if r.BuildJobQueueItem.ID != first || r.Exception.Status != model.Cancelled || r.Exception.Message != "Build job with id "+first+" was cancelled." || r.BuildJobQueueItem.CloneToken != nil {
		t.Fatal("wrong cancellation result")
	}
	if receive(t, l.started) != "3" {
		t.Fatal("slot not reused")
	}
	for range 2 {
		l.returns <- runner.Outcome{}
		receive(t, l.completed)
	}
	stats := l.status(t, model.Idle).BuildAgentDetails
	if stats.TotalBuilds != 3 || stats.SuccessfulBuilds != 2 || stats.CancelledBuilds != 1 {
		t.Fatal("incorrect statistics")
	}
}

// slowRunner needs time to remove the container of a stopped build.
type slowRunner struct {
	*lab
	cleanup chan struct{}
}

func (r *slowRunner) Run(ctx context.Context, j model.Job, progress *runner.Progress) runner.Outcome {
	out := r.lab.Run(ctx, j, progress)
	<-r.cleanup
	return out
}

// Core has queued the job again, and the same agent claims it a second time.
func TestReclaimedJobReplacesOldAttempt(t *testing.T) {
	for _, oldFirst := range []bool{true, false} {
		l := &lab{pending: make(chan model.Job, 1), started: make(chan string, 2), returns: make(chan runner.Outcome), registrations: make(chan model.Registration, 2), reported: true}
		store := &lockedStore{lab: l, responses: []error{nil, nil}}
		cleanup := make(chan struct{})
		a := New(config.Config{Slots: 2, Timeout: time.Minute, FailureLimit: 2}, store, &slowRunner{l, cleanup})
		for retry := range 2 {
			l.pending <- model.Job{ID: "job", RetryCount: retry}
			a.fill(t.Context())
			if retry == 1 {
				select {
				case <-l.started:
					t.Fatal("started before the old attempt has cleaned up")
				case <-time.After(20 * time.Millisecond):
				}
				close(cleanup)
			}
			receive(t, l.started)
		}
		old := receive(t, a.finished)
		if old.attempt.job.RetryCount != 0 {
			t.Fatal("the old attempt was not stopped")
		}
		l.returns <- runner.Outcome{}
		replacement := receive(t, a.finished)
		order := []*completion{&replacement, &old}
		if oldFirst {
			order = []*completion{&old, &replacement}
		}
		for _, done := range order {
			if err := a.finish(t.Context(), done); err != nil {
				t.Fatal(err)
			}
		}
		if len(store.observed) != 1 || store.observed[0].BuildJobQueueItem.RetryCount != 1 || len(a.active) != 0 {
			t.Fatalf("old attempt first: %v, published results: %d", oldFirst, len(store.observed))
		}
	}
}

func TestPauseRequeuesWithoutPublishing(t *testing.T) {
	l, _ := startLab(t, 1, time.Minute)
	l.submit("first")
	receive(t, l.started)
	l.commands <- model.Command{Action: model.Pause, Target: "local"}
	l.status(t, model.Paused)
	if j := receive(t, l.retried); j.ID != "first" || j.CloneToken == nil {
		t.Fatal("incorrect retry")
	}
	l.submit("next")
	l.commands <- model.Command{Action: model.Resume, Target: "local"}
	if receive(t, l.started) != "next" || len(l.completed) != 0 {
		t.Fatal("interrupted attempt published a result")
	}
	l.returns <- runner.Outcome{}
	receive(t, l.completed)
}

func TestFailureThresholdAndRecovery(t *testing.T) {
	l, _ := startLab(t, 1, time.Minute)
	for i, err := range []error{runner.ErrNetwork, runner.ErrImage, errors.New("failure"), errors.New("failure")} {
		l.submit("job")
		receive(t, l.started)
		l.returns <- runner.Outcome{Err: err}
		if r := receive(t, l.completed); r.Exception.Status != model.Failed {
			t.Fatal("missing exception")
		}
		if i < 3 {
			l.status(t, model.Idle)
		}
	}
	if l.status(t, model.SelfPaused).BuildAgentDetails.ConsecutiveBuildFailures != 2 {
		t.Fatal("wrong failure threshold")
	}
	l.commands <- model.Command{Action: model.Resume, Target: "local"}
	if l.status(t, model.Idle).BuildAgentDetails.ConsecutiveBuildFailures != 0 {
		t.Fatal("failure counter not reset")
	}
}

func TestTimeoutAndShutdown(t *testing.T) {
	l, cancel := startLab(t, 1, 100*time.Millisecond)
	l.submit("timeout")
	r := receive(t, l.completed)
	if r.Exception.Status != model.Timeout || !strings.Contains(r.BuildLogs[0].Log, "Timed out") {
		t.Fatal("wrong timeout")
	}
	receive(t, l.started)
	l.submit("shutdown")
	receive(t, l.started)
	cancel()
	if receive(t, l.retried).ID != "shutdown" {
		t.Fatal("shutdown lost job")
	}
}

type lockedStore struct {
	*lab
	responses []error
	observed  []model.Result
	missing   bool
}

func (s *lockedStore) Complete(_ context.Context, item model.Result, canceled bool) (bool, error) {
	err := s.responses[0]
	s.responses = s.responses[1:]
	if err == nil && s.missing && !canceled {
		return false, model.ErrMissing
	}
	s.observed = append(s.observed, item)
	return err == nil, err
}

func (s *lockedStore) Requeue(context.Context, model.Job) (bool, error) { return !s.missing, nil }

func TestDelayedCompletionKeepsSlotAndOriginalResult(t *testing.T) {
	for _, reason := range []error{model.ErrContended, fmt.Errorf("%w: connection refused", model.ErrUnavailable)} {
		testDelayedCompletion(t, reason)
	}
}

func testDelayedCompletion(t *testing.T, reason error) {
	store := &lockedStore{responses: []error{reason, nil}}
	a := New(config.Config{FailureLimit: 2}, store, nil)
	ctx, cancel := context.WithCancelCause(t.Context())
	att := &attempt{job: model.Job{ID: "first"}.Start(a.identity, time.Now().UTC()), ctx: ctx, cancel: cancel}
	a.active["first"] = att
	if err := a.finish(t.Context(), &completion{attempt: att}); err != nil || len(a.active) != 1 || att.pending == nil || a.details.TotalBuilds != 0 {
		t.Fatal("unwritten result released a slot")
	}
	if err := a.finish(t.Context(), att.pending); err != nil || len(a.active) != 0 || a.details.TotalBuilds != 1 {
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
				a := New(config.Config{FailureLimit: 2}, store, nil)
				ctx, cancel := context.WithCancelCause(t.Context())
				att := &attempt{job: model.Job{ID: "missing"}.Start(a.identity, time.Now().UTC()), ctx: ctx, cancel: cancel}
				a.active["missing"] = att
				if cause != nil {
					cancel(cause)
				}
				done := &completion{attempt: att}
				for try := 0; try < 2 && a.active["missing"] != nil; try++ {
					if try == canceledAt {
						a.control(cancellation)
					}
					if err := a.finish(t.Context(), done); err != nil {
						t.Fatal(err)
					}
					if try == 0 && canceledAt != 0 && att.pending == nil {
						t.Fatal("did not wait for the cancellation")
					}
					time.Sleep(time.Second)
				}
				published := int64(1)
				if canceledAt < 0 {
					published = 0
				}
				if int64(len(store.observed)) != published || a.details.TotalBuilds != published || len(a.active) != 0 {
					t.Fatalf("cause %v, canceled at %d: %d results", cause, canceledAt, len(store.observed))
				}
				if published == 1 && store.observed[0].BuildJobQueueItem.Status != model.Cancelled {
					t.Fatalf("cause %v, canceled at %d: status %s", cause, canceledAt, store.observed[0].BuildJobQueueItem.Status)
				}
			})
		}
	}
}

type missingStore struct{ *lab }

func (s *missingStore) Complete(ctx context.Context, item model.Result, canceled bool) (bool, error) {
	if !canceled {
		return false, model.ErrMissing
	}
	return s.lab.Complete(ctx, item, canceled)
}

// The first result has already started the retry timer. The second one must
// still wait a full second for its cancellation.
func TestMissingJobsWaitSeparately(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		l := newLab()
		a := New(config.Config{Name: "local", Slots: 2, Timeout: time.Minute, FailureLimit: 2}, &missingStore{l}, l)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- a.Run(ctx) }()
		for _, id := range []string{"dropped", "canceled"} {
			l.submit(id)
			receive(t, l.started)
			l.returns <- runner.Outcome{}
			time.Sleep(900 * time.Millisecond)
		}
		l.commands <- model.Command{Action: model.Cancel, Target: "canceled"}
		if r := receive(t, l.completed); r.BuildJobQueueItem.ID != "canceled" {
			t.Fatal("published the result of a job without a cancellation")
		}
		time.Sleep(3 * time.Second)
		if cancel(); receive(t, stopped) != nil || len(l.completed) != 0 {
			t.Fatal("did not finish cleanly")
		}
	})
}

// Core removes a canceled job, so nobody else would report its end.
func TestCancellationDuringShutdown(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		l := newLab()
		a := New(config.Config{Name: "local", Slots: 1, Timeout: time.Minute, PauseGrace: 30 * time.Second, FailureLimit: 2}, &missingStore{l}, l)
		ctx, shutdown := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- a.Run(ctx) }()
		l.submit("job")
		receive(t, l.started)
		shutdown()
		l.status(t, model.Paused)
		l.commands <- model.Command{Action: model.Resume, Target: "local"}
		l.commands <- model.Command{Action: model.Cancel, Target: "job"}
		if r := receive(t, l.completed); r.Exception.Status != model.Cancelled {
			t.Fatal("wrong cancellation result")
		}
		if err := receive(t, stopped); err != nil || a.paused != model.Paused {
			t.Fatal("did not finish the shutdown")
		}
	})
}

func TestAmbiguousCompletionIsNotReplayed(t *testing.T) {
	store := &lockedStore{responses: []error{errors.New("connection lost")}}
	a := New(config.Config{FailureLimit: 2}, store, nil)
	ctx, cancel := context.WithCancelCause(t.Context())
	att := &attempt{job: model.Job{ID: "uncertain"}.Start(a.identity, time.Now().UTC()), ctx: ctx, cancel: cancel}
	a.active["uncertain"] = att
	if err := a.finish(t.Context(), &completion{attempt: att}); err == nil || len(a.active) != 0 || att.pending != nil || a.details.TotalBuilds != 0 {
		t.Fatal("ambiguous response was retried")
	}
}

type staleLab struct {
	*lab
	processing map[string]model.Job
	removed    []string
}

func (s *staleLab) Processing(context.Context) (map[string]model.Job, error) {
	return s.processing, nil
}
func (s *staleLab) RemoveAttempt(_ context.Context, j model.Job) error {
	s.removed = append(s.removed, j.ID)
	delete(s.processing, j.ID)
	return nil
}
func (s *staleLab) Active(context.Context, *runner.Progress) bool    { return false }
func (s *staleLab) Requeue(context.Context, model.Job) (bool, error) { return false, nil }

func TestStaleDetectionAndConcurrentCancellation(t *testing.T) {
	old := time.Now().UTC().Add(-3 * time.Minute)
	self := model.NewAgent("agent", "artemis-test", "")
	other := model.NewAgent("agent", "artemis-other", "")
	store := &staleLab{lab: &lab{completed: make(chan model.Result, 1)}, processing: map[string]model.Job{
		"removed": model.Job{ID: "removed"}.Start(self, old),
		"missing": model.Job{ID: "missing"}.Start(self, old),
		"other":   model.Job{ID: "other"}.Start(other, old),
		"young":   model.Job{ID: "young"}.Start(self, time.Now().UTC()),
	}}
	a := New(config.Config{Member: "artemis-test", FailureLimit: 2}, store, store)
	a.details.StartDate = old
	ctx, cancel := context.WithCancelCause(t.Context())
	att := &attempt{job: store.processing["missing"], ctx: ctx, cancel: cancel}
	a.active["missing"] = att
	for range 5 {
		a.checkStale(t.Context())
	}
	if ctx.Err() != nil || len(store.removed) != 1 || store.removed[0] != "removed" {
		t.Fatal("cleaned up another attempt or intervened too early")
	}
	a.checkStale(t.Context())
	if !errors.Is(context.Cause(ctx), errRequeue) {
		t.Fatal("expected an internal handoff")
	}
	if err := a.finish(t.Context(), &completion{attempt: att}); err != nil {
		t.Fatal(err)
	}
	if r := receive(t, store.completed); r.BuildJobQueueItem.Status != model.Cancelled {
		t.Fatal("lost external cancellation during requeue")
	}
}
