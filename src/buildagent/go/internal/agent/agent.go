// Package agent owns the local build slots and their lifecycle. A single
// event loop serializes claims, control messages and terminal transitions.
// Only the actual builds run concurrently.
package agent

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"slices"
	"strings"
	"sync/atomic"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

type DistributedDataProvider interface {
	Subscribe(context.Context) (<-chan model.Command, error)
	Claim(context.Context, model.Agent) (*model.Job, error)
	Complete(ctx context.Context, result model.Result, canceled bool) (bool, error)
	Requeue(context.Context, model.Job) (bool, error)
	Register(context.Context, model.Registration) error
	Withdraw(context.Context, string) error
	Report(context.Context, string, *model.AddressReport) error
	Sweep(context.Context) error
	Processing(context.Context) (map[string]model.Job, error)
	RemoveAttempt(context.Context, model.Job) error
}

type Runner interface {
	Version(context.Context) (string, error)
	OperatingSystem(context.Context) (string, error)
	PublicKey() *string
	ObservedAddress(context.Context) (string, error)
	Run(context.Context, model.Job, *runner.Progress) runner.Outcome
	Active(context.Context, *runner.Progress) bool
	// PrepareWhenIdle may use the free slot until InterruptPreparation. Neither waits.
	PrepareWhenIdle()
	InterruptPreparation()
}

type Agent struct {
	c        config.Config
	store    DistributedDataProvider
	runner   Runner
	identity model.Agent
	details  model.Details
	ready    atomic.Bool
	active   map[string]*attempt
	finished chan completion
	paused   model.AgentStatus
	grace    <-chan time.Time
}

type attempt struct {
	job      model.Job
	ctx      context.Context
	cancel   context.CancelCauseFunc
	progress runner.Progress
	stale    int
	timeout  time.Duration
	pending  *completion
	ended    chan struct{} // closed when the runner has returned
	canceled bool          // Core has canceled the job
}

type completion struct {
	attempt *attempt
	outcome runner.Outcome
	item    *model.Result
	missing time.Time // since when the job is not registered
}

var errRequeue = errors.New("internal requeue")

func New(c config.Config, p DistributedDataProvider, r Runner) *Agent {
	return &Agent{
		c: c, store: p, runner: r, identity: model.NewAgent(c.Name, c.Member, c.DisplayName),
		details: model.Details{StartDate: time.Now().UTC(), GitRevision: &c.Revision, BuildRunner: "Docker",
			OperatingSystem: new(readOperatingSystem("/etc/os-release"))},
		active: map[string]*attempt{}, finished: make(chan completion),
	}
}

func (a *Agent) Ready() bool { return a.ready.Load() }

func (a *Agent) register(ctx context.Context) error {
	jobs := make([]model.Job, 0, len(a.active))
	for _, att := range a.active {
		jobs = append(jobs, att.job)
	}
	slices.SortFunc(jobs, func(a, b model.Job) int { return strings.Compare(a.ID, b.ID) })
	status := a.paused
	if status == "" {
		status = model.Idle
		if len(jobs) != 0 {
			status = model.Active
		}
	}
	reg := model.Registration{BuildAgent: a.identity, BuildAgentDetails: &a.details, PublicSSHKey: a.runner.PublicKey(),
		MaxNumberOfConcurrentBuildJobs: a.c.Slots, NumberOfCurrentBuildJobs: len(jobs), RunningBuildJobs: jobs,
		Status: status, PauseAfterConsecutiveBuildFailures: a.c.FailureLimit}
	err := a.store.Register(ctx, reg)
	a.ready.Store(err == nil && a.details.DockerVersion != nil)
	return err
}

func (a *Agent) refreshDocker(ctx context.Context) {
	version, err := a.runner.Version(ctx)
	if err != nil {
		slog.Warn("Docker is unavailable", "error", err)
		a.details.DockerVersion, a.details.BuildRunnerVersion = nil, nil
		return
	}
	a.details.DockerVersion, a.details.BuildRunnerVersion = &version, &version
	system, err := a.runner.OperatingSystem(ctx)
	if err != nil {
		// Only informational, so the agent stays available with the last known value.
		slog.Debug("could not determine the operating system of the Docker host", "error", err)
	}
	if system != "" {
		a.details.OperatingSystem = &system
	}
}

func (a *Agent) report(ctx context.Context) {
	address, err := a.runner.ObservedAddress(ctx)
	if err == nil {
		err = a.store.Report(ctx, a.c.Name, &model.AddressReport{AgentName: a.c.Name, Addresses: model.Addresses{address}, ObservedAt: time.Now().UTC(), WithinAllowlist: true})
	}
	if err != nil {
		slog.Warn("could not report observed LocalVC address", "error", err)
	}
}

func (a *Agent) Run(parent context.Context) error {
	// Keep the store available while SIGTERM drains or requeues workers.
	ctx, stop := context.WithCancel(context.WithoutCancel(parent))
	defer stop()
	cmds, err := a.store.Subscribe(ctx)
	if err != nil {
		return err
	}
	a.refreshDocker(ctx)
	if err = a.register(ctx); err != nil {
		return err
	}
	// A replacement container may have a different IP while the previous
	// process's five-minute address report is still in the map. Refresh it
	// before the first clone, then retry after the normal startup delay.
	a.report(ctx)
	defer func() {
		a.ready.Store(false)
		shutdown, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		if err := a.store.Withdraw(shutdown, a.c.Name); err != nil {
			slog.Warn("withdrawal failed", "error", err)
		}
	}()
	slog.Info("registered build agent", "name", a.c.Name, "slots", a.c.Slots, "docker", model.Value(a.details.DockerVersion))
	heartbeat := time.NewTicker(10 * time.Second)
	poll := time.NewTicker(5 * time.Second)
	refresh := time.NewTicker(time.Minute)
	defer heartbeat.Stop()
	defer poll.Stop()
	defer refresh.Stop()
	report := time.NewTimer(30 * time.Second)
	defer report.Stop()
	quit := parent.Done()
	shuttingDown := false
	var retry <-chan time.Time
	handoff := func(done *completion) {
		if finishErr := a.finish(ctx, done); finishErr != nil {
			// Stop claiming work on an uncertain handoff. Withdrawing
			// leaves still-owned attempts recoverable by the core.
			err = finishErr
			shuttingDown = true
			a.pause(model.Paused)
		} else if done.attempt.pending != nil && retry == nil {
			retry = time.After(time.Second)
		}
	}
	for {
		if shuttingDown && len(a.active) == 0 {
			return err
		}
		if !shuttingDown && a.ready.Load() && a.paused == "" && len(a.active) < a.c.Slots {
			a.fill(ctx)
		}
		update := false
		select {
		case <-quit:
			quit = nil
			shuttingDown = true
			a.pause(model.Paused)
			update = true
		case command, ok := <-cmds:
			if !ok {
				cmds = nil
				shuttingDown = true
				err = errors.New("lost agent control subscription")
				a.pause(model.Paused)
				update = true
			} else if !shuttingDown || command.Action == model.Cancel {
				// Core has already removed a canceled job and still waits for
				// its result, also while the agent shuts down.
				update = a.control(command)
			}
		case <-a.grace:
			a.grace = nil
			if a.paused != "" {
				for _, att := range a.active {
					att.interrupt()
				}
			}
		case done := <-a.finished:
			handoff(&done)
			update = true
		case <-retry:
			retry = nil
			for _, att := range a.active {
				if att.pending != nil {
					handoff(att.pending)
				}
			}
			update = true
		case <-heartbeat.C:
			if err := a.store.Sweep(ctx); err != nil {
				slog.Warn("membership check failed", "error", err)
			}
			update = true
		case <-poll.C:
			if a.paused == "" {
				a.checkStale(ctx)
			}
		case <-refresh.C:
			a.refreshDocker(ctx)
			update = true
		case <-report.C:
			a.report(ctx)
			report.Reset(time.Minute)
		}
		if update {
			if regErr := a.register(ctx); regErr != nil {
				slog.Warn("registration update failed", "error", regErr)
			}
		}
	}
}

func (a *Agent) fill(ctx context.Context) {
	for len(a.active) < a.c.Slots {
		job, err := a.store.Claim(ctx, a.identity)
		if err != nil {
			if !errors.Is(err, model.ErrContended) {
				// An unreadable head stays queued for a compatible agent.
				// Retry after the next heartbeat instead of on every ADD.
				a.ready.Store(false)
				slog.Error("claim failed, agent unavailable until next heartbeat", "error", err)
			}
			return
		}
		if job == nil {
			a.runner.PrepareWhenIdle()
			return
		}
		budget := a.c.Timeout
		if limit := time.Duration(job.BuildConfig.TimeoutSeconds) * time.Second; limit > 0 {
			budget = min(budget, limit)
		}
		run, cancel := context.WithCancelCause(ctx)
		att := &attempt{job: *job, ctx: run, cancel: cancel, timeout: budget, ended: make(chan struct{})}
		old := a.active[job.ID]
		if old != nil {
			// During an outage Core has given up on this agent and has queued
			// its job again. finish discards the result of the old attempt.
			old.cancel(context.Canceled)
		}
		a.active[job.ID] = att
		if len(a.active) >= a.c.Slots {
			a.runner.InterruptPreparation()
		}
		if err = a.register(ctx); err != nil {
			slog.Warn("could not register active job", "error", err)
		}
		slog.Info("claimed job", "id", job.ID, "retry", job.RetryCount)
		go func() {
			if old != nil {
				// Both attempts use the same container name.
				<-old.ended
			}
			go att.enforceTimeout(att.ended)
			out := a.runner.Run(run, *job, &att.progress)
			close(att.ended)
			a.finished <- completion{attempt: att, outcome: out}
		}()
		if err != nil {
			return
		}
	}
}

func (a *Agent) control(cmd model.Command) bool {
	if cmd.Action == model.Cancel {
		if att := a.active[cmd.Target]; att != nil {
			att.canceled = true
			if att.pending != nil {
				att.pending.item = nil // publish replaces the finished result
			}
			att.cancel(context.Canceled)
		}
		return false
	}
	if cmd.Target != a.c.Name {
		return false
	}
	switch cmd.Action {
	case model.Pause:
		a.pause(model.Paused)
	case model.Resume:
		if a.paused == "" {
			return false
		}
		a.paused = ""
		a.details.ConsecutiveBuildFailures = 0
		a.grace = nil
	default:
		return false
	}
	return true
}

func (a *Agent) pause(status model.AgentStatus) {
	if a.paused != "" {
		return
	}
	a.paused = status
	a.runner.InterruptPreparation()
	if len(a.active) > 0 {
		a.grace = time.After(a.c.PauseGrace)
	}
}

func (att *attempt) interrupt() {
	if att.job.RetryCount < 5 {
		att.cancel(errRequeue)
	} else {
		att.cancel(context.Canceled)
	}
}

func (att *attempt) enforceTimeout(done <-chan struct{}) {
	ticker := time.NewTicker(250 * time.Millisecond)
	defer ticker.Stop()
	remaining := att.timeout
	last := time.Now()
	for {
		select {
		case <-done:
			return
		case <-att.ctx.Done():
			return
		case now := <-ticker.C:
			if !att.progress.Fetching.Load() {
				remaining -= now.Sub(last)
			}
			last = now
			if remaining <= 0 {
				att.cancel(context.DeadlineExceeded)
				return
			}
		}
	}
}

func (a *Agent) checkStale(ctx context.Context) {
	if time.Since(a.details.StartDate) < 120*time.Second {
		return
	}
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	jobs, err := a.store.Processing(ctx)
	if err != nil {
		slog.Warn("could not check processing jobs", "error", err)
		return
	}
	for id, job := range jobs {
		if model.Value(job.BuildAgent.MemberAddress) != a.c.Member || job.JobTimingInfo.BuildStartDate == nil || time.Since(*job.JobTimingInfo.BuildStartDate) < 120*time.Second {
			continue
		}
		if att := a.active[id]; att != nil {
			if att.pending != nil || !att.job.SameAttempt(job) {
				continue
			}
			if a.runner.Active(ctx, &att.progress) {
				att.stale = 0
				continue
			}
			att.stale++
			if att.stale >= 6 {
				att.interrupt()
			}
		} else if err = a.store.RemoveAttempt(ctx, job); err != nil {
			slog.Warn("stale attempt removal failed", "id", id, "error", err)
		}
	}
}

func (a *Agent) finish(ctx context.Context, done *completion) error {
	id := done.attempt.job.ID
	if a.active[id] != done.attempt {
		slog.Info("discarded result of a replaced attempt", "id", id)
		return nil
	}
	err := a.publish(ctx, done)
	if !errors.Is(err, model.ErrMissing) {
		done.missing = time.Time{}
	} else if done.missing.IsZero() {
		done.missing = time.Now()
	} else if time.Since(done.missing) >= time.Second {
		slog.Info("discarded result of a job that is no longer registered", "id", id)
		err = nil
	}
	if errors.Is(err, model.ErrMissing) || errors.Is(err, model.ErrContended) || errors.Is(err, model.ErrUnavailable) {
		// Keep the slot occupied and the original completion timestamp.
		// Neither a lock held by Core nor a restart of the data store may
		// lose this result or interrupt unrelated builds. Core removes a
		// canceled job before it sends the command, so wait for that too.
		done.attempt.pending = done
		return nil
	}
	done.attempt.pending = nil
	delete(a.active, id)
	done.attempt.cancel(nil)
	return err
}

func (a *Agent) publish(ctx context.Context, done *completion) error {
	att := done.attempt
	job := att.job
	cause := context.Cause(att.ctx)
	if att.canceled {
		// This holds even if the build has ended before. Core cancels a job by
		// its ID only, so the command can be meant for a later attempt on another
		// agent. No other result of this attempt may count then.
		cause = context.Canceled
	}
	if done.item == nil && errors.Is(cause, errRequeue) {
		requeued, err := a.store.Requeue(ctx, job)
		if err != nil {
			return fmt.Errorf("requeue job %s: %w", job.ID, err)
		}
		if requeued {
			slog.Info("requeued interrupted job", "id", job.ID)
			return nil
		}
		// A simultaneous cancellation by Core may already have removed it.
		cause = context.Canceled
	}
	if done.item == nil {
		item := a.result(att, done.outcome, cause)
		done.item = &item
	}
	item := done.item
	sent, err := a.store.Complete(ctx, *item, att.canceled)
	if err != nil {
		return fmt.Errorf("complete job %s: %w", job.ID, err)
	}
	if !sent {
		slog.Info("discarded superseded result", "id", job.ID)
		return nil
	}
	status := item.BuildJobQueueItem.Status
	slog.Info("published result", "id", job.ID, "status", status)
	a.record(item.BuildJobQueueItem, done.outcome.Err)
	if a.details.ConsecutiveBuildFailures >= a.c.FailureLimit {
		a.pause(model.SelfPaused)
	}
	return nil
}
