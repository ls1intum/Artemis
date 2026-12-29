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
}

type Agent struct {
	config   config.Config
	store    DistributedDataProvider
	runner   Runner
	identity model.Agent
	details  model.Details
	ready    atomic.Bool
	active   map[string]*buildAttempt
	finished chan completion
	paused   model.AgentStatus
	grace    <-chan time.Time
}

type buildAttempt struct {
	job         model.Job
	ctx         context.Context
	cancel      context.CancelCauseFunc
	progress    runner.Progress
	staleChecks int
	timeout     time.Duration
	pending     *completion
	ended       chan struct{} // closed when the runner has returned
	canceled    bool          // Core has canceled the job
}

type completion struct {
	attempt *buildAttempt
	outcome runner.Outcome
	item    *model.Result
	missing time.Time // since when the job is not registered
}

var errRequeue = errors.New("internal requeue")

func New(settings config.Config, provider DistributedDataProvider, buildRunner Runner) *Agent {
	return &Agent{
		config: settings, store: provider, runner: buildRunner, identity: model.NewAgent(settings.Name, settings.Member, settings.DisplayName),
		details: model.Details{StartDate: time.Now().UTC(), GitRevision: &settings.Revision, BuildRunner: "Docker",
			OperatingSystem: new(readOperatingSystem("/etc/os-release"))},
		active: map[string]*buildAttempt{}, finished: make(chan completion),
	}
}

func (agent *Agent) Ready() bool { return agent.ready.Load() }

func (agent *Agent) register(ctx context.Context) error {
	jobs := make([]model.Job, 0, len(agent.active))
	for _, attempt := range agent.active {
		jobs = append(jobs, attempt.job)
	}
	slices.SortFunc(jobs, func(first, second model.Job) int { return strings.Compare(first.ID, second.ID) })
	status := agent.paused
	if status == "" {
		status = model.Idle
		if len(jobs) != 0 {
			status = model.Active
		}
	}
	registration := model.Registration{BuildAgent: agent.identity, BuildAgentDetails: &agent.details, PublicSSHKey: agent.runner.PublicKey(),
		MaxNumberOfConcurrentBuildJobs: agent.config.Slots, NumberOfCurrentBuildJobs: len(jobs), RunningBuildJobs: jobs,
		Status: status, PauseAfterConsecutiveBuildFailures: agent.config.FailureLimit}
	err := agent.store.Register(ctx, registration)
	agent.ready.Store(err == nil && agent.details.DockerVersion != nil)
	return err
}

func (agent *Agent) refreshDocker(ctx context.Context) {
	version, err := agent.runner.Version(ctx)
	if err != nil {
		slog.Warn("Docker is unavailable", "error", err)
		agent.details.DockerVersion, agent.details.BuildRunnerVersion = nil, nil
		return
	}
	agent.details.DockerVersion, agent.details.BuildRunnerVersion = &version, &version
	system, err := agent.runner.OperatingSystem(ctx)
	if err != nil {
		// Only informational, so the agent stays available with the last known value.
		slog.Debug("could not determine the operating system of the Docker host", "error", err)
	}
	if system != "" {
		agent.details.OperatingSystem = &system
	}
}

func (agent *Agent) report(ctx context.Context) {
	address, err := agent.runner.ObservedAddress(ctx)
	if err == nil {
		err = agent.store.Report(ctx, agent.config.Name, &model.AddressReport{AgentName: agent.config.Name, Addresses: model.Addresses{address}, ObservedAt: time.Now().UTC(), WithinAllowlist: true})
	}
	if err != nil {
		slog.Warn("could not report observed LocalVC address", "error", err)
	}
}

func (agent *Agent) Run(parent context.Context) error {
	// Keep the store available while SIGTERM drains or requeues workers.
	ctx, stop := context.WithCancel(context.WithoutCancel(parent))
	defer stop()
	commands, err := agent.store.Subscribe(ctx)
	if err != nil {
		return err
	}
	agent.refreshDocker(ctx)
	if err = agent.register(ctx); err != nil {
		return err
	}
	// A replacement container may have a different IP while the previous
	// process's five-minute address report is still in the map. Refresh it
	// before the first clone, then retry after the normal startup delay.
	agent.report(ctx)
	defer func() {
		agent.ready.Store(false)
		shutdown, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		if err := agent.store.Withdraw(shutdown, agent.config.Name); err != nil {
			slog.Warn("withdrawal failed", "error", err)
		}
	}()
	slog.Info("registered build agent", "name", agent.config.Name, "slots", agent.config.Slots, "docker", model.Value(agent.details.DockerVersion))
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
		if finishErr := agent.finish(ctx, done); finishErr != nil {
			// Stop claiming work on an uncertain handoff. Withdrawing
			// leaves still-owned attempts recoverable by the core.
			err = finishErr
			shuttingDown = true
			agent.pause(model.Paused)
		} else if done.attempt.pending != nil && retry == nil {
			retry = time.After(time.Second)
		}
	}
	for {
		if shuttingDown && len(agent.active) == 0 {
			return err
		}
		if !shuttingDown && agent.ready.Load() && agent.paused == "" && len(agent.active) < agent.config.Slots {
			agent.fill(ctx)
		}
		update := false
		select {
		case <-quit:
			quit = nil
			shuttingDown = true
			agent.pause(model.Paused)
			update = true
		case command, ok := <-commands:
			if !ok {
				commands = nil
				shuttingDown = true
				err = errors.New("lost agent control subscription")
				agent.pause(model.Paused)
				update = true
			} else if !shuttingDown || command.Action == model.Cancel {
				// Core has already removed a canceled job and still waits for
				// its result, also while the agent shuts down.
				update = agent.control(command)
			}
		case <-agent.grace:
			agent.grace = nil
			if agent.paused != "" {
				for _, attempt := range agent.active {
					attempt.interrupt()
				}
			}
		case done := <-agent.finished:
			handoff(&done)
			update = true
		case <-retry:
			retry = nil
			for _, attempt := range agent.active {
				if attempt.pending != nil {
					handoff(attempt.pending)
				}
			}
			update = true
		case <-heartbeat.C:
			if err := agent.store.Sweep(ctx); err != nil {
				slog.Warn("membership check failed", "error", err)
			}
			update = true
		case <-poll.C:
			if agent.paused == "" {
				agent.checkStale(ctx)
			}
		case <-refresh.C:
			agent.refreshDocker(ctx)
			update = true
		case <-report.C:
			agent.report(ctx)
			report.Reset(time.Minute)
		}
		if update {
			if registrationErr := agent.register(ctx); registrationErr != nil {
				slog.Warn("registration update failed", "error", registrationErr)
			}
		}
	}
}

func (agent *Agent) fill(ctx context.Context) {
	for len(agent.active) < agent.config.Slots {
		job, err := agent.store.Claim(ctx, agent.identity)
		if err != nil {
			if !errors.Is(err, model.ErrContended) {
				// An unreadable head stays queued for a compatible agent.
				// Retry after the next heartbeat instead of on every ADD.
				agent.ready.Store(false)
				slog.Error("claim failed, agent unavailable until next heartbeat", "error", err)
			}
			return
		}
		if job == nil {
			return
		}
		budget := agent.config.Timeout
		if limit := time.Duration(job.BuildConfig.TimeoutSeconds) * time.Second; limit > 0 {
			budget = min(budget, limit)
		}
		buildContext, cancel := context.WithCancelCause(ctx)
		attempt := &buildAttempt{job: *job, ctx: buildContext, cancel: cancel, timeout: budget, ended: make(chan struct{})}
		previous := agent.active[job.ID]
		if previous != nil {
			// During an outage Core has given up on this agent and has queued
			// its job again. finish discards the result of the old attempt.
			previous.cancel(context.Canceled)
		}
		agent.active[job.ID] = attempt
		if err = agent.register(ctx); err != nil {
			slog.Warn("could not register active job", "error", err)
		}
		slog.Info("claimed job", "id", job.ID, "retry", job.RetryCount)
		go func() {
			if previous != nil {
				// Both attempts use the same container name.
				<-previous.ended
			}
			go attempt.enforceTimeout(attempt.ended)
			outcome := agent.runner.Run(buildContext, *job, &attempt.progress)
			close(attempt.ended)
			agent.finished <- completion{attempt: attempt, outcome: outcome}
		}()
		if err != nil {
			return
		}
	}
}

func (agent *Agent) control(command model.Command) bool {
	if command.Action == model.Cancel {
		if attempt := agent.active[command.Target]; attempt != nil {
			attempt.canceled = true
			if attempt.pending != nil {
				attempt.pending.item = nil // publish replaces the finished result
			}
			attempt.cancel(context.Canceled)
		}
		return false
	}
	if command.Target != agent.config.Name {
		return false
	}
	switch command.Action {
	case model.Pause:
		agent.pause(model.Paused)
	case model.Resume:
		if agent.paused == "" {
			return false
		}
		agent.paused = ""
		agent.details.ConsecutiveBuildFailures = 0
		agent.grace = nil
	default:
		return false
	}
	return true
}

func (agent *Agent) pause(status model.AgentStatus) {
	if agent.paused != "" {
		return
	}
	agent.paused = status
	if len(agent.active) > 0 {
		agent.grace = time.After(agent.config.PauseGrace)
	}
}

func (attempt *buildAttempt) interrupt() {
	if attempt.job.RetryCount < 5 {
		attempt.cancel(errRequeue)
	} else {
		attempt.cancel(context.Canceled)
	}
}

func (attempt *buildAttempt) enforceTimeout(done <-chan struct{}) {
	ticker := time.NewTicker(250 * time.Millisecond)
	defer ticker.Stop()
	remaining := attempt.timeout
	last := time.Now()
	for {
		select {
		case <-done:
			return
		case <-attempt.ctx.Done():
			return
		case now := <-ticker.C:
			if !attempt.progress.Fetching.Load() {
				remaining -= now.Sub(last)
			}
			last = now
			if remaining <= 0 {
				attempt.cancel(context.DeadlineExceeded)
				return
			}
		}
	}
}

func (agent *Agent) checkStale(ctx context.Context) {
	if time.Since(agent.details.StartDate) < 120*time.Second {
		return
	}
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	jobs, err := agent.store.Processing(ctx)
	if err != nil {
		slog.Warn("could not check processing jobs", "error", err)
		return
	}
	for id, job := range jobs {
		if model.Value(job.BuildAgent.MemberAddress) != agent.config.Member || job.JobTimingInfo.BuildStartDate == nil || time.Since(*job.JobTimingInfo.BuildStartDate) < 120*time.Second {
			continue
		}
		if attempt := agent.active[id]; attempt != nil {
			if attempt.pending != nil || !attempt.job.SameAttempt(job) {
				continue
			}
			if agent.runner.Active(ctx, &attempt.progress) {
				attempt.staleChecks = 0
				continue
			}
			attempt.staleChecks++
			if attempt.staleChecks >= 6 {
				attempt.interrupt()
			}
		} else if err = agent.store.RemoveAttempt(ctx, job); err != nil {
			slog.Warn("stale attempt removal failed", "id", id, "error", err)
		}
	}
}

func (agent *Agent) finish(ctx context.Context, done *completion) error {
	id := done.attempt.job.ID
	if agent.active[id] != done.attempt {
		slog.Info("discarded result of a replaced attempt", "id", id)
		return nil
	}
	err := agent.publish(ctx, done)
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
	delete(agent.active, id)
	done.attempt.cancel(nil)
	return err
}

func (agent *Agent) publish(ctx context.Context, done *completion) error {
	attempt := done.attempt
	job := attempt.job
	cause := context.Cause(attempt.ctx)
	if attempt.canceled {
		// This holds even if the build has ended before. Core cancels a job by
		// its ID only, so the command can be meant for a later attempt on another
		// agent. No other result of this attempt may count then.
		cause = context.Canceled
	}
	if done.item == nil && errors.Is(cause, errRequeue) {
		requeued, err := agent.store.Requeue(ctx, job)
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
		item := agent.result(attempt, done.outcome, cause)
		done.item = &item
	}
	item := done.item
	sent, err := agent.store.Complete(ctx, *item, attempt.canceled)
	if err != nil {
		return fmt.Errorf("complete job %s: %w", job.ID, err)
	}
	if !sent {
		slog.Info("discarded superseded result", "id", job.ID)
		return nil
	}
	status := item.BuildJobQueueItem.Status
	slog.Info("published result", "id", job.ID, "status", status)
	agent.record(item.BuildJobQueueItem, done.outcome.Err)
	if agent.details.ConsecutiveBuildFailures >= agent.config.FailureLimit {
		agent.pause(model.SelfPaused)
	}
	return nil
}
