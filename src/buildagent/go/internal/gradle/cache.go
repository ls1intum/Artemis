// Package gradle prepares the Gradle state of an exercise, so that later builds start
// with its configuration cache, script caches and dependencies. The agent creates the
// state in a disposable container that sees only the build files of the exercise and an
// empty sample project, and proves it in a second container without network. Each
// grading container then gets a copy before it starts. Nothing ever comes back from a
// grading container. Any doubt leads to a normal build.
package gradle

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"os"
	"slices"
	"sync"
	"syscall"
	"time"

	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

const (
	maxPending   = 16
	maxStates    = 64
	retryDelay   = 10 * time.Minute
	closeTimeout = 5 * time.Second
	restoreLimit = 30 * time.Second
)

// ContainerName is the start of the name of a container for a preparation, after the
// prefix of the agent. Such a container belongs to no job.
const ContainerName = "gradle-"

// Settings connects the cache to the runner of the agent.
type Settings struct {
	Enabled bool
	Docker  *client.Client
	// Directory is a private directory for the archives. It must exist when the first
	// exercise is prepared.
	Directory    string
	MaxBytes     int64 // archive budget, including the archive being written
	Expiry       time.Duration
	MinFreeBytes int64 // space to leave for builds on each filesystem
	// ContainerExpiry is the age at which the agent removes an unknown container.
	ContainerExpiry time.Duration
	Execute         func(ctx context.Context, container string, command ...string) error
	Remove          func(container string)
}

// Create creates a container with the given options, like the runner does for a job.
type Create func(context.Context, client.ContainerCreateOptions) (client.ContainerCreateResult, error)

// Log writes a line to the build log of a job.
type Log func(format string, values ...any)

// Cache holds the exercises that wait for a preparation and the prepared states. Only
// the state of this process counts, and the archives stay on the disk.
type Cache struct {
	settings Settings
	lifetime time.Duration // of a container for a preparation
	// restoreLimit ends a copy that hangs, so that enough time is left for a normal build.
	restoreLimit time.Duration

	mutex     sync.Mutex // protects the fields below and is never held during a call to Docker
	pending   []*exercisePlan
	states    map[string]*preparedState
	interrupt context.CancelFunc // stops the running preparation, nil if there is none
	finished  chan struct{}      // closed when the running preparation has ended
	closed    bool
	restoring int64  // bytes being copied into grading containers
	copies    uint64 // active transfers that can consume inodes
}

// preparedState is the result of a preparation. After a failed one the archive is empty,
// and the agent does not try again until the state expires.
type preparedState struct {
	plan       *exercisePlan
	archive    string
	size       int64
	digest     []byte
	dockerRoot string
	expires    time.Time
	used       time.Time
	readers    int // defer removal of archives in use until their last reader exits
}

// New creates an empty cache.
func New(settings Settings) *Cache {
	if settings.MaxBytes == 0 {
		settings.MaxBytes = 512 << 20
	}
	if settings.Expiry == 0 {
		settings.Expiry = time.Hour
	}
	// The agent must not mistake a running preparation for a forgotten container.
	lifetime := min(4*time.Minute, settings.ContainerExpiry) - 5*time.Second
	return &Cache{settings: settings, lifetime: lifetime, restoreLimit: restoreLimit,
		states: map[string]*preparedState{}}
}

// CreateContainer creates the container of a job. If the exercise is prepared, the
// container gets a copy of the state before it starts. In all other cases, and if
// anything goes wrong, the result is the normal container. The repository with the tests
// must be checked out at the default place, next to nothing but the assignment. The
// function create is the one of the runner, and the log is the one of the job.
// The second result tells the runner to apply the same reporting settings on
// every supported build, even on a miss or when preparation is disabled.
func (cache *Cache) CreateContainer(
	ctx context.Context, job model.Job, options client.ContainerCreateOptions, assignment, tests string,
	create Create, log Log,
) (client.ContainerCreateResult, bool, error) {
	plan := cache.plan(ctx, job, options, assignment, tests)
	var state *preparedState
	if plan != nil && cache.settings.Enabled {
		state = cache.find(plan, log)
	}
	if state == nil {
		created, err := create(ctx, options)
		return created, plan != nil, err
	}
	defer func() {
		cache.mutex.Lock()
		cache.restoring -= state.size
		cache.copies--
		state.readers--
		if state.readers == 0 && state.expires.IsZero() {
			cache.drop(state)
		}
		cache.mutex.Unlock()
	}()
	created, err := create(ctx, state.gradingOptions(options))
	if err == nil {
		if err = cache.restore(ctx, created.ID, state); err == nil {
			log("Gradle preparation restored %s", state.plan.shortKey())
			return created, true, nil
		}
		cache.settings.Remove(created.ID)
	}
	if ctx.Err() != nil {
		return client.ContainerCreateResult{}, false, ctx.Err()
	}
	slog.Warn("Gradle preparation not restored", "job", job.ID, "error", err)
	log("Gradle preparation unavailable, using the original build")
	cache.discard(state)
	created, err = create(ctx, options)
	return created, true, err
}

// plan checks the entire profile before the agent changes any Gradle settings.
func (cache *Cache) plan(
	ctx context.Context, job model.Job, options client.ContainerCreateOptions, assignment, tests string,
) *exercisePlan {
	if !supported(job.BuildConfig, options.Config.Image) {
		return nil
	}
	image, err := cache.settings.Docker.ImageInspect(ctx, options.Config.Image)
	if err != nil || image.Config == nil || !hasPlainEnvironment(image.Config.User, image.Config.Env) {
		slog.Debug("Gradle preparation is not possible with this image", "job", job.ID, "error", err)
		return nil
	}
	plan, err := takeSnapshot(job, options, image.ID, tests)
	if err != nil {
		slog.Info("Gradle preparation is not possible", "job", job.ID, "error", err)
		return nil
	}
	if !plan.hasSourceDirectory(assignment) {
		return nil
	}
	return plan
}

// find reserves a copy of a prepared state, or schedules the exercise for an idle slot.
func (cache *Cache) find(plan *exercisePlan, log Log) *preparedState {
	cache.mutex.Lock()
	defer cache.mutex.Unlock()
	cache.expire()
	if state := cache.states[plan.key]; state != nil {
		if state.archive == "" || state.expires.IsZero() || !cache.hasSpace(state.dockerRoot, state.size) {
			return nil
		}
		cache.restoring += state.size
		cache.copies++
		state.readers++
		state.used = time.Now()
		return state
	}
	waiting := slices.ContainsFunc(cache.pending, plan.hasSameKey)
	if !cache.closed && !waiting && len(cache.pending) < maxPending {
		cache.pending = append(cache.pending, plan)
		log("Gradle preparation scheduled %s", plan.shortKey())
	}
	return nil
}

// gradingOptions changes the options of a job, so that its container uses the prepared
// state. The options of the caller stay as they are for a normal build.
func (state *preparedState) gradingOptions(
	options client.ContainerCreateOptions,
) client.ContainerCreateOptions {
	config := *options.Config
	config.Image = state.plan.image
	config.Env = append(slices.Clone(config.Env), state.plan.environment(grading))
	options.Config = &config
	return options
}

// restore copies the state into a container that has not started yet.
func (cache *Cache) restore(ctx context.Context, container string, state *preparedState) error {
	ctx, cancel := context.WithTimeout(ctx, cache.restoreLimit)
	defer cancel()
	return cache.upload(ctx, container, state)
}

// discard forgets a state that could not be restored. The next build of the exercise
// schedules a new preparation.
func (cache *Cache) discard(state *preparedState) {
	cache.mutex.Lock()
	defer cache.mutex.Unlock()
	if cache.states[state.plan.key] == state {
		cache.drop(state)
	}
}

// PrepareNext starts the preparation of the next exercise, if there is one and none is
// running. The caller must have a free slot and an empty queue.
func (cache *Cache) PrepareNext() {
	cache.mutex.Lock()
	defer cache.mutex.Unlock()
	cache.expire()
	for _, state := range cache.states {
		if state.archive != "" {
			cache.hasSpace(state.dockerRoot, 0)
			break
		}
	}
	if cache.closed || cache.interrupt != nil || len(cache.pending) == 0 {
		return
	}
	ctx, cancel := context.WithCancel(context.Background())
	finished := make(chan struct{})
	cache.interrupt, cache.finished = cancel, finished
	next := cache.pending[0]
	go func() {
		defer close(finished)
		cache.run(ctx, next)
	}()
}

// run prepares one exercise and stores the result. An interrupted exercise keeps its
// place.
func (cache *Cache) run(ctx context.Context, plan *exercisePlan) {
	start := time.Now()
	state := &preparedState{plan: plan}
	err := cache.prepare(ctx, state)
	cache.mutex.Lock()
	defer cache.mutex.Unlock()
	interrupted := ctx.Err() != nil
	cache.interrupt()
	cache.interrupt = nil
	if interrupted {
		if state.archive != "" {
			os.Remove(state.archive)
		}
		return
	}
	state.used = time.Now()
	state.expires = state.used.Add(cache.settings.Expiry)
	if err != nil {
		state.expires = time.Now().Add(retryDelay)
		slog.Info(fmt.Sprintf("Gradle preparation skipped %s", plan.shortKey()), "error", err)
	} else {
		slog.Info(fmt.Sprintf("Gradle preparation ready %s (%d bytes, %d ms)",
			plan.shortKey(), state.size, time.Since(start).Milliseconds()))
	}
	cache.remember(state)
}

// remember replaces a waiting exercise by its state and drops the states that were not
// used for the longest time if there are too many.
func (cache *Cache) remember(state *preparedState) {
	cache.pending = slices.DeleteFunc(cache.pending, state.plan.hasSameKey)
	state.plan.files = nil // only the preparation needs them
	cache.states[state.plan.key] = state
	cache.trim(cache.settings.MaxBytes)
}

// trim makes room for a new archive and returns the total bytes still in use.
// The caller holds the cache mutex.
func (cache *Cache) trim(limit int64) int64 {
	for {
		var total int64
		var oldest *preparedState
		for _, other := range cache.states {
			total += other.size
			if other.readers == 0 && (oldest == nil || other.used.Before(oldest.used)) {
				oldest = other
			}
		}
		if oldest == nil || len(cache.states) <= maxStates && total <= limit {
			return total
		}
		cache.drop(oldest)
	}
}

func (cache *Cache) roomForProbe(dockerRoot string) bool {
	cache.mutex.Lock()
	defer cache.mutex.Unlock()
	return cache.hasSpace(dockerRoot, 0)
}

// hasSpace runs under the cache mutex. Free optional state before allowing the
// cache to compete with grading. A failed disk check also disables this attempt.
func (cache *Cache) hasSpace(dockerRoot string, needed int64) bool {
	copies := cache.copies
	if needed > 0 {
		copies++
	}
	if cache.interrupt != nil {
		// A probe can still write an archive while other jobs are restoring.
		needed += min(cache.settings.MaxBytes, maxArchiveBytes)
		copies++
	}
	reserve := uint64(cache.settings.MinFreeBytes + needed + cache.restoring)
	for _, directory := range []string{cache.settings.Directory, dockerRoot} {
		if directory == "" {
			continue
		}
		var disk syscall.Statfs_t
		if err := syscall.Statfs(directory, &disk); err != nil {
			slog.Warn("Cannot check free space for Gradle preparation", "directory", directory, "error", err)
		} else if enoughSpace(disk, reserve, max(copies, 1)*maxArchiveFiles) {
			continue
		}
		for _, state := range cache.states {
			if state.archive != "" {
				cache.drop(state)
			}
		}
		return false
	}
	return true
}

func enoughSpace(disk syscall.Statfs_t, bytes, inodes uint64) bool {
	return uint64(disk.Bavail)*uint64(disk.Bsize) >= bytes && (disk.Files == 0 || uint64(disk.Ffree) >= inodes)
}

// expire drops the states that are too old.
func (cache *Cache) expire() {
	for _, state := range cache.states {
		if time.Now().After(state.expires) {
			cache.drop(state)
		}
	}
}

// drop removes a state and its archive.
func (cache *Cache) drop(state *preparedState) {
	if state.readers > 0 {
		// Unlinking an open archive would incorrectly free its budget.
		state.expires = time.Time{}
		return
	}
	delete(cache.states, state.plan.key)
	if state.archive != "" {
		if err := os.Remove(state.archive); err != nil && !errors.Is(err, os.ErrNotExist) {
			slog.Warn("Gradle archive not removed", "error", err)
		}
	}
}

// Interrupt stops the running preparation to free its slot. It does not wait for the
// removal of the container.
func (cache *Cache) Interrupt() {
	cache.mutex.Lock()
	defer cache.mutex.Unlock()
	if cache.interrupt != nil {
		cache.interrupt()
	}
}

// Close stops the running preparation, gives it time to remove its container and deletes
// all archives.
func (cache *Cache) Close() {
	cache.mutex.Lock()
	cache.closed = true
	cache.pending = nil
	if cache.interrupt != nil {
		cache.interrupt() // under the lock, so that the preparation cannot store a state any more
	}
	for _, state := range cache.states {
		cache.drop(state)
	}
	finished := cache.finished
	cache.mutex.Unlock()
	if finished == nil {
		return
	}
	select {
	case <-finished:
	case <-time.After(closeTimeout):
		slog.Warn("Gradle preparation did not stop in time")
	}
}
