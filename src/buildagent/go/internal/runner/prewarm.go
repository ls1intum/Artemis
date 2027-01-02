package runner

import (
	"cmp"
	"context"
	"crypto/rand"
	"encoding/base64"
	"fmt"
	"log/slog"
	"maps"
	"os"
	"slices"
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

type warmTarget struct {
	profile gradleProfile
	key     string // empty for generic spares, otherwise the verified exercise key
}

type spare struct {
	target  warmTarget
	id      string
	expires time.Time
}

// A spare moves from preparing to ready to claimed exactly once. The mutex
// protects these transitions against concurrent builds, pause and cleanup.
// Docker calls, filesystem checks and wrapper validation run outside it.
type gradlePool struct {
	retiring       int // displaced by a change in demand and still occupying a slot
	mutex          sync.Mutex
	recent         map[usageHour]demand
	assigned       bool
	elsewhere      []string
	peers          map[string]peerPool
	ranking        []string
	rankingExpires time.Time
	ready          []spare
	preparing      string
	cancel         context.CancelFunc
	retryAfter     time.Time
	claimed        map[string]bool
	running        int // jobs past the claim point, including cold jobs
	tasks          sync.WaitGroup
}

type peerPool struct {
	profiles []string
	expires  time.Time
}

// Send only approved images and ready JVM profiles. The core cannot grant access to an image.
func (runner *Runner) gradleAnnouncement(now time.Time) string {
	settings := runner.config.Docker
	name := base64.RawURLEncoding.EncodeToString([]byte(runner.config.Name))
	pool := &runner.pool
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	var profiles []string
	for _, s := range pool.ready {
		if now.Before(s.expires) {
			profiles = append(profiles, profileLabel(s.target.profile.image, s.target.profile.jvmOptions))
		}
	}
	return fmt.Sprintf("pool %s %d %s %s", name, min(settings.PrewarmSize, runner.config.Slots), strings.Join(settings.PrewarmImages, ","), strings.Join(profiles, ","))
}

func profileLabel(image, options string) string {
	if options == "" {
		return "-" + image
	}
	return "+" + image
}

// RankGradleImages accepts only local, operator-approved image names from the core.
// A hint never changes a profile, starts Docker or carries an archive key.
func (runner *Runner) RankGradleImages(message string) {
	approved := runner.config.Docker.PrewarmImages
	if runner.config.Docker.PrewarmSize == 0 {
		return
	}
	if strings.HasPrefix(message, "pool ") {
		parts := strings.Split(message, " ")
		if len(parts) != 5 || parts[1] == "" || parts[1] == base64.RawURLEncoding.EncodeToString([]byte(runner.config.Name)) {
			return
		}
		if capacity, err := strconv.Atoi(parts[2]); err != nil || capacity <= 0 {
			return
		}
		pool := &runner.pool
		pool.mutex.Lock()
		defer pool.mutex.Unlock()
		if pool.peers == nil {
			pool.peers = make(map[string]peerPool)
		}
		now := time.Now()
		maps.DeleteFunc(pool.peers, func(_ string, p peerPool) bool { return !now.Before(p.expires) })
		pool.peers[parts[1]] = peerPool{strings.Split(parts[4], ","), now.Add(15 * time.Second)}
		return
	}
	fields := strings.SplitN(message, ",", 4)
	assigned := len(fields) == 4 && (fields[3] == "v1" || strings.HasPrefix(fields[3], "v1 "))
	var ranking, elsewhere []string
	if assigned {
		name := base64.RawURLEncoding.EncodeToString([]byte(runner.config.Name))
		for token := range strings.FieldsSeq(fields[3]) {
			if len(token) < 3 || token[1] != ':' || token[0] < '0' || token[0] > '2' {
				continue
			}
			image := fields[token[0]-'0']
			if !slices.Contains(approved, image) {
				continue
			}
			if token[2:] != name {
				if !slices.Contains(elsewhere, image) {
					elsewhere = append(elsewhere, image)
				}
			} else if len(ranking) < runner.config.Docker.PrewarmSize {
				ranking = append(ranking, image)
			}
		}
	} else {
		for i, image := range fields {
			if i < 3 && slices.Contains(approved, image) && !slices.Contains(ranking, image) {
				ranking = append(ranking, image)
			}
		}
	}
	pool := &runner.pool
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	pool.assigned, pool.elsewhere = assigned, elsewhere
	pool.ranking, pool.rankingExpires = ranking, time.Now().Add(10*time.Minute)
}

// YieldToWarmAgent is a hint only. The claim still checks the wrapper, image, archive and Docker configuration.
func (runner *Runner) YieldToWarmAgent(job model.Job) bool {
	if runner.config.Docker.PrewarmSize == 0 {
		return false
	}
	pool := &runner.pool
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	now := time.Now()
	image := job.BuildConfig.DockerImage
	if !now.Before(pool.rankingExpires) || !slices.Contains(pool.elsewhere, image) {
		return false
	}
	options, ok := gradleScriptOptions(job.BuildConfig)
	if !ok {
		return false
	}
	matching := false
	for _, peer := range pool.peers {
		if now.Before(peer.expires) && slices.Contains(peer.profiles, profileLabel(image, options)) {
			matching = true
			break
		}
	}
	return matching && !slices.ContainsFunc(pool.ready, func(s spare) bool {
		return s.target.profile.image == image && s.target.profile.jvmOptions == options && now.Before(s.expires)
	})
}

// Keep hourly counters for approved profiles, independent of submission volume.
type usageHour struct {
	profile gradleProfile
	hour    time.Time
}

type demand struct {
	count int
	last  time.Time
	key   string
}

func (pool *gradlePool) observe(target warmTarget, now time.Time) {
	if pool.recent == nil {
		pool.recent = make(map[usageHour]demand)
	}
	hour := usageHour{target.profile, now.Truncate(time.Hour)}
	if pool.recent[hour].count == 0 {
		pool.expireHistory(now)
	}
	pool.recent[hour] = demand{pool.recent[hour].count + 1, now, target.key}
}

func (pool *gradlePool) expireHistory(now time.Time) {
	cutoff := now.Add(-24 * time.Hour)
	maps.DeleteFunc(pool.recent, func(bucket usageHour, _ demand) bool { return !bucket.hour.After(cutoff) })
}

// Rank images by all compatible jobs, then select the most common wrapper
// and JVM settings for each. The most recent job breaks ties at both levels.
func (pool *gradlePool) targets(first string, size int, now time.Time) []warmTarget {
	profiles := make(map[gradleProfile]demand)
	counts := make(map[string]int)
	last := make(map[string]time.Time)
	pool.expireHistory(now)
	for bucket, usage := range pool.recent {
		profile := bucket.profile
		counts[profile.image] += usage.count
		if usage.last.After(last[profile.image]) {
			last[profile.image] = usage.last
		}
		total := profiles[profile]
		total.count += usage.count
		if usage.last.After(total.last) {
			total.last, total.key = usage.last, usage.key
		}
		profiles[profile] = total
	}
	best := make(map[string]gradleProfile)
	for profile, total := range profiles {
		current := profiles[best[profile.image]]
		if total.count > current.count || total.count == current.count && total.last.After(current.last) {
			best[profile.image] = profile
		}
	}
	var targets []warmTarget
	if now.Before(pool.rankingExpires) && (pool.assigned || len(pool.ranking) != 0) {
		for _, image := range pool.ranking {
			profile, known := best[image]
			if !known {
				profile = initialProfile(image)
			}
			targets = append(targets, warmTarget{profile, profiles[profile].key})
		}
		if pool.assigned {
			return targets[:min(size, len(targets))]
		}
	} else {
		for _, profile := range best {
			targets = append(targets, warmTarget{profile, profiles[profile].key})
		}
		slices.SortFunc(targets, func(a, b warmTarget) int {
			x, y := a.profile.image, b.profile.image
			return cmp.Or(cmp.Compare(counts[y], counts[x]), last[y].Compare(last[x]), cmp.Compare(x, y))
		})
	}
	if len(targets) == 0 {
		targets = append(targets, warmTarget{profile: initialProfile(first)})
	}
	targets = targets[:min(3, size, len(targets))]
	for len(targets) < size {
		targets = append(targets, targets[0])
	}
	return targets
}

func (runner *Runner) hasWarmupSpace() bool {
	var disk syscall.Statfs_t
	return syscall.Statfs(runner.jobsDirectory, &disk) == nil &&
		uint64(disk.Bavail)*uint64(disk.Bsize) >= uint64(runner.config.Docker.DiskThreshold)<<20 &&
		(disk.Files == 0 || disk.Ffree > 0)
}

// As on the Java agent, leave 512 MiB available and budget 512 MiB for each additional daemon.
func additionalSpares(availableKiB int64) int {
	return int(availableKiB/(512*1024)) - 1
}

func memoryHeadroom(limit int) int {
	data, err := os.ReadFile("/proc/meminfo")
	if os.IsNotExist(err) {
		return limit
	}
	for line := range strings.Lines(string(data)) {
		if strings.HasPrefix(line, "MemAvailable:") {
			var available int64
			if _, err := fmt.Sscanf(line, "MemAvailable: %d kB", &available); err == nil {
				return additionalSpares(available)
			}
		}
	}
	return -1
}

// PrewarmGradle is called after the agent found the queue empty with no
// active builds. Prepare at most one spare at a time and never wait for it.
func (runner *Runner) PrewarmGradle(parent context.Context) {
	settings := runner.config.Docker
	if settings.PrewarmSize == 0 {
		return
	}
	headroom := memoryHeadroom(settings.PrewarmSize)
	if headroom < 0 || !runner.hasWarmupSpace() {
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
	missing := pool.targets(settings.PrewarmImages[0], min(settings.PrewarmSize, len(pool.ready)+headroom), time.Now())
	for i, target := range missing {
		if target.key != "" && !time.Now().Before(runner.gradle.Expiry(target.key)) {
			missing[i].key = ""
		}
	}
	// Preserve matching spares when only the ranking changes.
	pool.ready = slices.DeleteFunc(pool.ready, func(s spare) bool {
		if index := slices.Index(missing, s.target); index >= 0 {
			missing = slices.Delete(missing, index, index+1)
			return false
		}
		pool.retiring++
		pool.tasks.Go(func() {
			runner.remove(s.id)
			pool.mutex.Lock()
			pool.retiring--
			pool.mutex.Unlock()
		})
		return true
	})
	if pool.retiring > 0 || len(missing) == 0 || time.Now().Before(pool.retryAfter) {
		return
	}
	ctx, cancel := context.WithTimeout(parent, time.Minute)
	name := settings.Prefix + "gradle-prewarm-" + rand.Text()
	pool.preparing, pool.cancel = name, cancel
	pool.tasks.Go(func() {
		defer cancel()
		runner.prepareSpare(ctx, name, missing[0])
	})
}

func (runner *Runner) prepareSpare(ctx context.Context, name string, target warmTarget) {
	profile := target.profile
	expires := time.Now().Add(2 * time.Hour)
	if target.key != "" {
		if until := runner.gradle.Expiry(target.key); until.Before(expires) {
			expires = until
		}
	}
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
		if err == nil && ctx.Err() == nil && pool.running == 0 && time.Now().Before(expires) {
			pool.ready = append(pool.ready, spare{target: target, id: id, expires: expires})
			slog.Info("Gradle container ready", "container", id)
			return
		}
		if err != nil && ctx.Err() != context.Canceled {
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
	create := func(_ context.Context, options client.ContainerCreateOptions) (client.ContainerCreateResult, error) {
		if options.Config.Image != image.ID {
			return client.ContainerCreateResult{}, fmt.Errorf("grading image changed before warmup")
		}
		return runner.docker.ContainerCreate(request, options)
	}
	var created client.ContainerCreateResult
	if target.key != "" {
		created, err = runner.gradle.CreatePrepared(ctx, target.key, opts, create)
	} else {
		created, err = create(ctx, opts)
	}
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
	now := time.Now()
	pool.ready = slices.DeleteFunc(pool.ready, func(s spare) bool {
		if keep > 0 && now.Before(s.expires) {
			keep--
			return false
		}
		pool.tasks.Go(func() { runner.remove(s.id) })
		return true
	})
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
func (runner *Runner) reserve(target warmTarget) spare {
	pool := &runner.pool
	pool.mutex.Lock()
	defer pool.mutex.Unlock()
	pool.running++
	runner.trimSpares(runner.config.Docker.PrewarmSize)
	if target.profile.image != "" {
		pool.observe(target, time.Now())
		if target.key != "" && !time.Now().Before(runner.gradle.Expiry(target.key)) {
			target.key = ""
		}
	}
	for i, s := range pool.ready {
		if target.profile.image == "" || s.target != target {
			continue
		}
		id := s.id
		pool.ready = slices.Delete(pool.ready, i, i+1)
		if pool.claimed == nil {
			pool.claimed = make(map[string]bool)
		}
		pool.claimed[id] = true
		return s
	}
	runner.trimSpares(runner.config.Slots - pool.running)
	return spare{}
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
func (runner *Runner) claimGradle(job model.Job, options client.ContainerCreateOptions, repos []repository, key string) spare {
	if !runner.hasWarmupSpace() {
		runner.DrainGradle()
	}
	return runner.reserve(warmTarget{jobProfile(runner.config, job, options, repos), key})
}
