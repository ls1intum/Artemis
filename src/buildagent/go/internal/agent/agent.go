// Package agent owns the local build slots and their lifecycle. A single
// event loop serializes claims, control messages and terminal transitions.
// Only the actual builds run concurrently.
package agent

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"runtime/debug"
	"slices"
	"strings"
	"sync/atomic"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

// DistributedDataProvider is the data store that the agent shares with the core
// and the other agents. A Go type implements an interface by having its methods,
// without naming it: redisson.Provider is the implementation, and the tests use
// their own.
type DistributedDataProvider interface {
	// Subscribe returns a channel with the commands of the core and with wakeups for
	// new jobs. The channel is closed when the subscription is lost.
	Subscribe(context.Context) (<-chan model.Command, error)
	// Claim moves the first queued job to the processing jobs of the given agent.
	// It returns nil without an error if the queue is empty.
	Claim(context.Context, model.Agent, func(model.Job) bool) (*model.Job, error)
	// Complete hands over a result and ends the attempt that produced it. It
	// returns false if another attempt has replaced this one.
	Complete(ctx context.Context, result model.Result, canceled bool) (bool, error)
	// Requeue puts an interrupted job back into the queue. It returns false if
	// this attempt no longer owns the job.
	Requeue(context.Context, model.Job) (bool, error)
	// Register publishes the state of this agent.
	Register(context.Context, model.Registration) error
	// Withdraw removes the agent with the given name when it shuts down.
	Withdraw(context.Context, string) error
	// Report publishes the address under which the core sees the named agent.
	Report(context.Context, string, *model.AddressReport) error
	// Sweep removes the registrations of agents whose process has vanished.
	Sweep(context.Context) error
	// Processing returns the claimed jobs of all agents by their ID.
	Processing(context.Context) (map[string]model.Job, error)
	// RemoveAttempt removes a claimed job that no process works on.
	RemoveAttempt(context.Context, model.Job) error
}

// Runner executes builds. runner.Runner is the implementation for Docker.
type Runner interface {
	// PrewarmGradle and DrainGradle never wait for Docker.
	PrewarmGradle(context.Context)
	DrainGradle()
	RankGradleImages(string)
	YieldToWarmAgent(model.Job) bool
	// Version returns the version of Docker, or an error if it is unavailable.
	Version(context.Context) (string, error)
	// OperatingSystem returns the system of the Docker host, or an empty text.
	OperatingSystem(context.Context) (string, error)
	// PublicKey returns the SSH key for LocalVC, or nil if the agent uses HTTP.
	PublicKey() *string
	// ObservedAddress asks the core which address it sees for this agent.
	ObservedAddress(context.Context) (string, error)
	// Run executes a build until it ends or the context is canceled.
	Run(context.Context, model.Job, *runner.Progress) runner.Outcome
	// CheckDocker starts a test container. It returns an error if none has started.
	CheckDocker(context.Context) error
	// Active tells whether a build is fetching its image or its container runs.
	Active(context.Context, *runner.Progress) bool
	// PrepareWhenIdle reports whether the cache is using the idle slot.
	PrepareWhenIdle() bool
	InterruptPreparation()
}

// Agent holds the state of the build agent. Only the event loop in Run changes the
// fields, so they need no lock. The exception is ready, which the health endpoint
// reads at any time.
type Agent struct {
	config       config.Config
	store        DistributedDataProvider
	runner       Runner
	identity     model.Agent
	details      model.Details            // statistics and versions for the overview of the agents
	ready        atomic.Bool              // registered and Docker is available
	broken       bool                     // Docker answers, but it cannot start containers
	repaired     chan struct{}            // waitForDocker reports here that Docker works again
	active       map[string]*buildAttempt // the used build slots by job ID
	finished     chan completion          // the builds report here that they have ended
	paused       model.AgentStatus        // the kind of pause, or empty if the agent is not paused
	coldFallback <-chan time.Time
	grace        <-chan time.Time // fires when a pause interrupts the builds that still run
	timedOut     map[int64]bool   // the participations with a timeout since the last successful build
}

// buildAttempt is one execution of a job. The same job gets a new attempt when it
// is queued again.
type buildAttempt struct {
	job         model.Job
	ctx         context.Context         // canceled when the build has to stop
	cancel      context.CancelCauseFunc // stops the build and records why
	progress    runner.Progress
	staleChecks int           // successive checks that found no trace of the build
	timeout     time.Duration // time for the build without fetching the image
	pending     *completion   // the end of the build, if the store has not accepted it yet
	ended       chan struct{} // closed when the runner has returned
	canceled    bool          // Core has canceled the job
}

// completion is the end of an attempt on its way to the core.
type completion struct {
	attempt *buildAttempt
	outcome runner.Outcome
	item    *model.Result // the finished message, kept so that a retry sends the same one
	missing time.Time     // since when the job is not registered
}

// errRequeue is the reason for stopping a build whose job goes back to the queue.
// A build that is stopped with context.Canceled counts as canceled instead.
var errRequeue = errors.New("internal requeue")

// New creates an agent that works after a call of Run.
func New(settings config.Config, provider DistributedDataProvider, buildRunner Runner) *Agent {
	return &Agent{
		config: settings, store: provider, runner: buildRunner, identity: model.NewAgent(settings.Name, settings.Member, settings.DisplayName),
		details: model.Details{StartDate: time.Now().UTC(), GitRevision: &settings.Revision, BuildRunner: "Docker",
			OperatingSystem: new(readOperatingSystem("/etc/os-release"))},
		active: map[string]*buildAttempt{}, finished: make(chan completion), repaired: make(chan struct{}),
		timedOut: map[int64]bool{},
	}
}

// Ready tells the health endpoint whether the agent is registered and Docker is available.
// It is also false after a failed claim, until the next registration. A paused agent takes
// no jobs, but it is ready.
func (agent *Agent) Ready() bool { return agent.ready.Load() }

// register publishes the status, the running jobs and the statistics, which the
// core shows to administrators. The agent is ready once this has worked and Docker
// is available.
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
	agent.ready.Store(err == nil && agent.details.DockerVersion != nil && !agent.broken)
	return err
}

// refreshDocker reads the version and the host system of Docker. An agent without
// a Docker version is not ready.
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

// waitForDocker starts a test container every 30 seconds until Docker works again. A build
// has failed because of Docker before, so the agent takes no jobs in the meantime.
func (agent *Agent) waitForDocker(ctx context.Context) {
	for {
		select {
		case <-ctx.Done():
			return
		case <-time.After(30 * time.Second):
		}
		err := agent.runner.CheckDocker(ctx)
		if err == nil {
			break
		}
		if ctx.Err() == nil {
			slog.Error("no test container has started, agent still takes no jobs", "error", err)
		}
	}
	select {
	case agent.repaired <- struct{}{}:
	case <-ctx.Done():
	}
}

// report publishes the address that the core sees for this agent. The core uses it
// to check where Git requests come from.
func (agent *Agent) report(ctx context.Context) {
	address, err := agent.runner.ObservedAddress(ctx)
	if err == nil {
		err = agent.store.Report(ctx, agent.config.Name, &model.AddressReport{AgentName: agent.config.Name, Addresses: model.Addresses{address}, ObservedAt: time.Now().UTC(), WithinAllowlist: true})
	}
	if err != nil {
		slog.Warn("could not report observed LocalVC address", "error", err)
	}
}

// Run registers the agent and works until parent is canceled and all builds have
// ended. It returns an error if the agent cannot start, if it no longer gets the
// commands of the core, or if it does not know whether a result has arrived.
//
// The loop at the end handles one event at a time. A select waits for several
// channels and runs the case of one that has a value. A channel that is nil never has
// one, so setting it to nil switches its case off.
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
	// The heartbeat repeats the registration and poll looks for stale jobs. Every pass
	// of the loop also claims jobs if a slot is free, so poll finds a queued job even
	// without a wakeup.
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
	// retry fires when results that the store has not accepted are due again.
	var retry <-chan time.Time
	preferWarm := false
	pollQueue := true
	// handoff finishes an attempt. After an error it lets the other builds end, and the
	// loop then returns this error.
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
		if pollQueue && !shuttingDown && agent.ready.Load() && agent.paused == "" && len(agent.active) < agent.config.Slots {
			agent.fill(ctx, preferWarm)
		}
		if !agent.ready.Load() {
			agent.runner.InterruptPreparation()
			agent.runner.DrainGradle()
		}
		preferWarm = false
		pollQueue = true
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
				// A pool announcement is informational. Avoid a fleet-wide queue read on every update.
				pollQueue = command.Action != model.GradleImageRanking || !strings.HasPrefix(command.Target, "pool ")
				preferWarm = command.Action == model.JobAvailable && agent.coldFallback == nil
				update = agent.control(command)
			}
		case <-agent.coldFallback:
			agent.coldFallback = nil
		case <-agent.grace:
			agent.grace = nil
			if agent.paused != "" {
				for _, attempt := range agent.active {
					attempt.interrupt()
				}
			}
		case done := <-agent.finished:
			if errors.Is(done.outcome.Err, runner.ErrDocker) && !agent.broken {
				slog.Error("Docker cannot start containers, agent takes no jobs until it can", "error", done.outcome.Err)
				agent.broken = true
				go agent.waitForDocker(ctx)
			}
			handoff(&done)
			update = true
		case <-agent.repaired:
			slog.Info("Docker can start containers again")
			agent.broken = false
			update = true
		case <-retry:
			retry = nil
			// finish removes entries of the map during the loop, which Go allows.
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

// fill claims jobs until all slots are used or the queue is empty, and starts a
// goroutine for each of them. A goroutine is a cheap thread. It must not change
// the agent, so it only reports the end of the build through a channel.
func (agent *Agent) fill(ctx context.Context, preferWarm bool) {
	for len(agent.active) < agent.config.Slots {
		// Give a warm agent one chance on an ADD. Completions, further arrivals and the timer never defer the head again.
		deferred := false
		job, err := agent.store.Claim(ctx, agent.identity, func(head model.Job) bool {
			deferred = preferWarm && agent.runner.YieldToWarmAgent(head)
			return deferred
		})
		preferWarm = false
		if deferred {
			agent.coldFallback = time.After(200 * time.Millisecond)
			return
		}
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
			if !agent.runner.PrepareWhenIdle() && len(agent.active) == 0 {
				agent.runner.PrewarmGradle(ctx)
			}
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
		if len(agent.active) >= agent.config.Slots {
			agent.runner.InterruptPreparation()
		}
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
			outcome := agent.execute(attempt)
			close(attempt.ended)
			agent.finished <- completion{attempt: attempt, outcome: outcome}
		}()
		if err != nil {
			return
		}
	}
}

// execute runs the build of an attempt. Go ends the whole process if a panic leaves a
// goroutine, and the core would give the same job to the next agent. So a panic only fails
// this build. The runner has removed the container and the checkouts by then, because its
// deferred functions also run after a panic.
func (agent *Agent) execute(attempt *buildAttempt) (outcome runner.Outcome) {
	job := attempt.job
	defer func() {
		if reason := recover(); reason != nil {
			slog.Error("build panicked", "id", job.ID, "panic", reason, "stack", string(debug.Stack()))
			outcome.Err = fmt.Errorf("panic: %v", reason)
			outcome.Logs = []model.Log{{Time: time.Now().UTC(), Log: "Error while executing build job " + job.ID + ": internal error of the build agent\n"}}
		}
	}()
	return agent.runner.Run(attempt.ctx, job, &attempt.progress)
}

// control handles a command of the core. It returns true if the status of the
// agent has changed and has to be published.
func (agent *Agent) control(command model.Command) bool {
	if command.Action == model.GradleImageRanking {
		agent.runner.RankGradleImages(command.Target)
		return false
	}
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
		clear(agent.timedOut)
		agent.grace = nil
	default:
		return false
	}
	return true
}

// pause stops claiming jobs. Running builds may still end within the grace period,
// after which Run interrupts them. An earlier pause keeps its status and its time.
func (agent *Agent) pause(status model.AgentStatus) {
	if agent.paused != "" {
		return
	}
	agent.runner.DrainGradle()
	agent.paused = status
	agent.runner.InterruptPreparation()
	if len(agent.active) > 0 {
		agent.grace = time.After(agent.config.PauseGrace)
	}
}

// maxRetries is how often a job goes back to the queue, as in the Java agent.
const maxRetries = 5

// interrupt stops a build so that its job is queued again. A job that has already
// been retried five times is canceled instead, as in the Java agent. A build that has
// ended keeps its result, which is already on its way to the event loop.
func (attempt *buildAttempt) interrupt() {
	select {
	case <-attempt.ended:
		return
	default:
	}
	if attempt.job.RetryCount < maxRetries {
		attempt.cancel(errRequeue)
	} else {
		attempt.cancel(context.Canceled)
	}
}

// enforceTimeout stops the build when its time is over. A context with a deadline
// is not enough, because the clock stands still while the image is fetched.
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

// checkStale compares the jobs that the store assigns to this process with the
// builds that really run. It interrupts a build that neither had a running container
// nor fetched its image in six checks in a row, and it removes a job that the agent
// does not know. It leaves jobs alone for their first two minutes, and it does nothing
// in the first two minutes of the agent.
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

// finish hands over the end of an attempt and frees its slot. If the store cannot
// accept it yet, the slot stays occupied and Run calls finish again. After any other
// error it is not certain that the result has arrived, so Run stops the agent.
func (agent *Agent) finish(ctx context.Context, done *completion) error {
	id := done.attempt.job.ID
	if agent.active[id] != done.attempt {
		slog.Info("discarded result of a replaced attempt", "id", id)
		return nil
	}
	err := agent.publish(ctx, done)
	// A job that is not registered was either canceled, and the command is still
	// on its way, or given to another agent. Wait one second for the command.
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

// publish requeues an interrupted job or sends its result, and then counts the
// result. A job that Docker could not start is requeued too, because it says nothing
// about the submission. It also returns nil if another attempt has replaced this one.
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
	if errors.Is(done.outcome.Err, runner.ErrDocker) && (cause == nil || errors.Is(cause, context.DeadlineExceeded)) {
		// The build script has not run. A timeout can only come from the removal of
		// the container that did not start.
		cause = nil
		if job.RetryCount < maxRetries {
			cause = errRequeue
		}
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
	if status == model.Failed {
		// The log of the agent is the only place that always has the technical reason.
		slog.Warn("build failed", "id", job.ID, "error", done.outcome.Err)
	}
	agent.record(item.BuildJobQueueItem, done.outcome.Err)
	if agent.details.ConsecutiveBuildFailures >= agent.config.FailureLimit {
		agent.pause(model.SelfPaused)
	}
	return nil
}
