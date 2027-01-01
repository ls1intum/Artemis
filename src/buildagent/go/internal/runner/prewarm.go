package runner

import (
	"context"
	"crypto/rand"
	"fmt"
	"log/slog"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// The daemon only sees an empty, temporary project. Use the same distribution,
// JVM options and image user as the Java agent. Only the warmup is offline.
const warmGradle = `
distribution=$1
options=$2
if [ -n "$options" ]; then
    [ "${JAVA_TOOL_OPTIONS:-$options}" = "$options" ]
    export JAVA_TOOL_OPTIONS="$options"
fi
reserve=$3
check_space() {
    free=$(df -Pk /var/tmp | awk 'END { print $4 }')
    inodes=$(df -Pi /var/tmp | awk 'END { print $4 }')
    [ "$free" -ge "$reserve" ] && [ "$inodes" -gt 0 ] || exit 75
}
check_space
set -- "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/$distribution"/*/*/bin/gradle
[ "$#" -eq 1 ] && [ -x "$1" ] || exit 1
project=$(mktemp -d)
trap 'rm -rf "$project"' EXIT
cd "$project"
: > settings.gradle
"$1" --offline --daemon help
check_space
`

type spare struct {
	id      string
	expires time.Time
}

// A spare moves from preparing to ready to claimed exactly once. The mutex
// protects these transitions against concurrent builds, pause and cleanup.
// Docker calls, filesystem checks and wrapper validation run outside it.
type gradlePool struct {
	mutex      sync.Mutex
	profile    gradleProfile // all ready spares share this profile
	recent     []gradleProfile
	ready      []spare
	preparing  string
	cancel     context.CancelFunc
	retryAfter time.Time
	claimed    map[string]bool
	running    int // jobs past the claim point, including cold jobs
	tasks      sync.WaitGroup
}

// Count oldest to newest so that the last profile to reach the highest
// count wins ties. No job files or credentials are kept in the history.
func (pool *gradlePool) preferredProfile(firstImage string) gradleProfile {
	if len(pool.recent) == 0 {
		return initialProfile(firstImage)
	}
	var selected gradleProfile
	counts := make(map[gradleProfile]int)
	for _, profile := range pool.recent {
		counts[profile]++
		if counts[profile] >= counts[selected] {
			selected = profile
		}
	}
	return selected
}

func (runner *Runner) hasWarmupSpace() bool {
	var disk syscall.Statfs_t
	return syscall.Statfs(runner.jobsDirectory, &disk) == nil &&
		uint64(disk.Bavail)*uint64(disk.Bsize) >= uint64(runner.config.Docker.DiskThreshold)<<20 &&
		(disk.Files == 0 || disk.Ffree > 0)
}

// PrewarmGradle is called after the agent found the queue empty with no
// active builds. Prepare at most one spare at a time and never wait for it.
func (runner *Runner) PrewarmGradle(parent context.Context) {
	settings := runner.config.Docker
	if settings.PrewarmSize == 0 {
		return
	}
	if !runner.hasWarmupSpace() {
		runner.DrainGradle()
		return
	}
	pool := &runner.pool
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	runner.trimSpares(settings.PrewarmSize)
	if pool.cancel != nil || pool.running > 0 {
		return
	}
	profile := pool.preferredProfile(settings.PrewarmImages[0])
	if profile != pool.profile {
		runner.trimSpares(0)
		pool.profile = profile
	}
	if len(pool.ready) >= settings.PrewarmSize || time.Now().Before(pool.retryAfter) {
		return
	}
	ctx, cancel := context.WithTimeout(parent, time.Minute)
	name := settings.Prefix + "gradle-prewarm-" + rand.Text()
	pool.preparing, pool.cancel = name, cancel
	pool.tasks.Go(func() {
		defer cancel()
		runner.prepareSpare(ctx, name, profile)
	})
}

func (runner *Runner) prepareSpare(ctx context.Context, name string, profile gradleProfile) {
	pool := &runner.pool
	var id string
	var err error
	defer func() {
		if reason := recover(); reason != nil {
			err = fmt.Errorf("Gradle preparation panicked: %v", reason)
		}
		pool.mutex.Lock()
		defer pool.mutex.Unlock()
		pool.preparing, pool.cancel = "", nil
		if err == nil && ctx.Err() == nil && pool.running == 0 {
			pool.ready = append(pool.ready, spare{id: id, expires: time.Now().Add(2 * time.Hour)})
			slog.Info("Gradle container ready", "container", id)
			return
		}
		if ctx.Err() != context.Canceled {
			pool.retryAfter = time.Now().Add(time.Minute)
			slog.Warn("Gradle prewarming unavailable", "error", err)
		}
		if id != "" {
			pool.tasks.Go(func() { runner.remove(id) })
		}
	}()
	opts, err := prewarmOptions(runner.config, profile.image)
	if err != nil {
		return
	}
	opts.Name = name
	// Only use a locally available image. A missing image must not cause
	// prewarming to pull it or delay another build.
	image, err := runner.docker.ImageInspect(ctx, opts.Config.Image)
	if err != nil {
		return
	}
	if image.ID == "" || ctx.Err() != nil {
		err = fmt.Errorf("grading image unavailable or preparation canceled")
		return
	}
	opts.Config.Image = image.ID
	// Allow a short create request to finish even on cancellation so that
	// we can remove the container by ID before returning.
	request, stop := context.WithTimeout(context.WithoutCancel(ctx), 10*time.Second)
	defer stop()
	created, err := runner.docker.ContainerCreate(request, opts)
	if err != nil {
		return
	}
	id = created.ID
	if id == "" {
		err = fmt.Errorf("empty Gradle container ID")
		return
	}
	if err = ctx.Err(); err != nil {
		return
	}
	if _, err = runner.docker.ContainerStart(ctx, id, client.ContainerStartOptions{}); err != nil {
		return
	}
	var exit int
	reserveKiB := strconv.FormatInt(int64(runner.config.Docker.DiskThreshold)<<10, 10)
	exit, err = runner.exec(ctx, id, &buildLogs{}, nil, "sh", "-ec", warmGradle, "artemis-gradle-warmup", profile.distribution, profile.jvmOptions, reserveKiB)
	if err == nil && exit != 0 {
		if exit == 75 {
			// The Docker data directory can be on a different filesystem.
			pool.mutex.Lock()
			runner.trimSpares(0)
			pool.mutex.Unlock()
		}
		err = fmt.Errorf("Gradle warmup exited with %d", exit)
	}
}

// trimSpares discards expired and excess spares without blocking the agent.
// The caller holds the pool mutex.
func (runner *Runner) trimSpares(keep int) {
	pool := &runner.pool
	for len(pool.ready) > 0 && (len(pool.ready) > keep || !time.Now().Before(pool.ready[0].expires)) {
		id := pool.ready[0].id
		pool.ready = pool.ready[1:]
		pool.tasks.Go(func() { runner.remove(id) })
	}
}

// DrainGradle retires unused containers on pause or loss of readiness.
// Already claimed containers remain the responsibility of their jobs.
func (runner *Runner) DrainGradle() {
	pool := &runner.pool
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	if pool.cancel != nil {
		pool.cancel()
	}
	runner.trimSpares(0)
}

func (pool *gradlePool) owns(id, name string) bool {
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	if pool.claimed[id] || pool.preparing != "" && pool.preparing == strings.TrimPrefix(name, "/") {
		return true
	}
	for _, spare := range pool.ready {
		if spare.id == id {
			return true
		}
	}
	return false
}

// reserve accounts for every job about to use a container. A cold job
// displaces a spare if necessary to stay within the agent's slot count.
func (runner *Runner) reserve(profile gradleProfile) string {
	pool := &runner.pool
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	pool.running++
	runner.trimSpares(runner.config.Docker.PrewarmSize)
	if profile.image != "" {
		pool.recent = append(pool.recent, profile)
		if len(pool.recent) > 32 {
			pool.recent = pool.recent[1:]
		}
	}
	if profile.image != "" && profile == pool.profile && len(pool.ready) > 0 {
		id := pool.ready[0].id
		pool.ready = pool.ready[1:]
		if pool.claimed == nil {
			pool.claimed = make(map[string]bool)
		}
		pool.claimed[id] = true
		return id
	}
	runner.trimSpares(runner.config.Slots - pool.running)
	return ""
}

func (pool *gradlePool) release(id string) {
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	pool.running--
	delete(pool.claimed, id)
}

// Docker can update resource limits or attach a second network to a running
// container. Check the live values before the job gets any files.
func sameWarmLimits(live container.InspectResponse, expected *container.HostConfig) bool {
	host := live.HostConfig
	if host == nil || live.NetworkSettings == nil || len(live.NetworkSettings.Networks) != 1 {
		return false
	}
	_, network := live.NetworkSettings.Networks[string(expected.NetworkMode)]
	return network && host.NetworkMode == expected.NetworkMode && !host.Privileged &&
		host.CPUPeriod == expected.CPUPeriod && host.CPUQuota == expected.CPUQuota &&
		host.Memory == expected.Memory && host.MemorySwap == expected.MemorySwap &&
		model.Value(host.PidsLimit) == model.Value(expected.PidsLimit)
}

// adopt verifies the live container and resolves the tag again before
// copying any repositories. A pull can have replaced the local image.
func (runner *Runner) adopt(ctx context.Context, id string, options client.ContainerCreateOptions) error {
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	info, err := runner.docker.ContainerInspect(ctx, id, client.ContainerInspectOptions{})
	if err != nil {
		return err
	}
	live := info.Container
	if live.ID != id || live.State == nil || !live.State.Running || live.State.Paused || live.RestartCount != 0 ||
		live.Config == nil || live.Config.Labels[agentLabel] != runner.config.Name || !sameWarmLimits(live, options.HostConfig) {
		return fmt.Errorf("spare no longer matches the job")
	}
	image, err := runner.docker.ImageInspect(ctx, options.Config.Image)
	if err != nil {
		return err
	}
	if image.ID == "" || image.ID != live.Image {
		return fmt.Errorf("grading image changed")
	}
	_, err = runner.docker.ContainerRename(ctx, id, client.ContainerRenameOptions{NewName: options.Name})
	return err
}

// claimGradle is called only with the pool enabled. It transfers ownership
// before contacting Docker. A failed adoption never returns to the pool.
func (runner *Runner) claimGradle(job model.Job, options client.ContainerCreateOptions, repos []repository) string {
	if !runner.hasWarmupSpace() {
		runner.DrainGradle()
	}
	return runner.reserve(jobProfile(runner.config, job, options, repos))
}
