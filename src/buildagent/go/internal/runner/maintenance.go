package runner

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"maps"
	"slices"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/containerd/errdefs"
	"github.com/moby/moby/client"
	"github.com/robfig/cron/v3"

	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// This file runs the regular work besides the builds: the removal of old containers and
// images, and the network check.

// Usage tells which containers and images are still needed.
type Usage interface {
	// AnnounceGradlePool reports spare capacity without changing the registration format.
	AnnounceGradlePool(context.Context, string) error
	// Processing returns the claimed jobs of all agents by their ID.
	Processing(context.Context) (map[string]model.Job, error)
	// ImageUsage returns when each image was last used.
	ImageUsage(context.Context) (map[string]time.Time, error)
}

// StartMaintenance starts a goroutine for the maintenance and returns a function that
// stops it and waits for its end.
//
// StartMaintenance schedules only agent-owned work. Container cleanup must
// not stop a sibling agent's job when two agents share one Docker daemon.
//
// The first container cleanup waits until ready returns true, so until the agent has
// registered. Before that, another process with the same name can still run its builds.
func (runner *Runner) StartMaintenance(parent context.Context, usage Usage, ready func() bool) (func(), error) {
	ctx, cancel := context.WithCancel(parent)
	settings := runner.config.Docker
	var schedule cron.Schedule
	if settings.ImageCleanup {
		var err error
		schedule, err = cron.NewParser(cron.Second | cron.Minute | cron.Hour | cron.Dom | cron.Month | cron.Dow).Parse(settings.CleanupSchedule)
		if err != nil {
			cancel()
			return nil, err
		}
	}
	runner.usage = usage
	var running sync.WaitGroup
	// Docker maintenance can outlast the 15-second lifetime of a pool announcement.
	if settings.PrewarmSize > 0 {
		running.Go(func() {
			ticker := time.NewTicker(5 * time.Second)
			defer ticker.Stop()
			for {
				select {
				case <-ctx.Done():
					return
				case <-ticker.C:
					if ready() {
						report, done := context.WithTimeout(ctx, 2*time.Second)
						err := usage.AnnounceGradlePool(report, runner.gradleAnnouncement(time.Now()))
						done()
						if err != nil && ctx.Err() == nil {
							slog.Debug("Gradle pool announcement failed", "error", err)
						}
					}
				}
			}
		})
	}
	running.Go(func() {
		// Each channel fires when its work is due. The ones that stay nil never fire,
		// which switches off work that is not configured.
		var scheduled, disk, probe <-chan time.Time
		if schedule != nil {
			scheduled = time.After(time.Until(schedule.Next(time.Now())))
			disk = time.After(settings.DiskCheck)
		}
		if settings.Probe {
			probe = time.After(time.Minute)
		}
		cleanup := time.After(10 * time.Second)
		first := true
		// removeImages limits the time, because Docker may never answer. A job that needs a
		// new image waits for the end of a running cleanup, but only for two minutes.
		removeImages := func(lowSpace bool) error {
			ctx, cancel := context.WithTimeout(ctx, 10*time.Minute)
			defer cancel()
			return runner.cleanupImages(ctx, lowSpace)
		}
		for {
			var err error
			select {
			case <-ctx.Done():
				return
			case <-cleanup:
				if first && !ready() {
					cleanup = time.After(10 * time.Second)
				} else if err = runner.cleanupContainers(ctx, first); err != nil {
					cleanup = time.After(time.Minute)
				} else {
					first = false
					cleanup = time.After(settings.ContainerCleanup)
				}
			case <-probe:
				err = runner.checkIsolation(ctx)
				probe = nil
			case <-scheduled:
				err = removeImages(false)
				scheduled = time.After(time.Until(schedule.Next(time.Now())))
			case <-disk:
				err = removeImages(true)
				disk = time.After(settings.DiskCheck)
			}
			if err != nil && ctx.Err() == nil {
				slog.Warn("Docker maintenance failed", "error", err)
			}
		}
	})
	return func() { cancel(); running.Wait() }, nil
}

// cleanupContainers removes the containers of this agent that belong to no running job.
// The first run ignores their age, so that the containers of an earlier process are gone
// soon after a restart. The jobs of that process can still be registered then, but nobody
// waits for their containers any more. So this run only spares the jobs of this process.
func (runner *Runner) cleanupContainers(ctx context.Context, first bool) error {
	containers, err := runner.docker.ContainerList(ctx, client.ContainerListOptions{All: true, Filters: make(client.Filters).Add("label", agentLabel+"="+runner.config.Name)})
	if err != nil || len(containers.Items) == 0 {
		return err
	}
	active, err := runner.usage.Processing(ctx)
	if err != nil {
		return err
	}
	prefix := "/" + runner.config.Docker.Prefix
	for _, container := range containers.Items {
		if len(container.Names) == 0 || !strings.HasPrefix(container.Names[0], prefix) || container.Labels[agentLabel] != runner.config.Name {
			continue
		}
		// The running preparation of an exercise belongs to no job. It ends by itself, so
		// only its age counts, also in the first run.
		preparation := strings.HasPrefix(container.Names[0], prefix+gradle.ContainerName) && !strings.HasPrefix(container.Names[0], prefix+"gradle-prewarm-")
		if (!first || preparation) && time.Since(time.Unix(container.Created, 0)) < runner.config.Docker.ContainerExpiry {
			continue
		}
		if runner.pool.owns(container.ID, container.Names[0]) {
			continue
		}
		jobID := strings.TrimPrefix(container.Names[0], prefix)
		job, ok := active[jobID]
		if !ok || first && model.Value(job.BuildAgent.MemberAddress) != runner.config.Member {
			runner.remove(container.ID)
		}
	}
	return nil
}

// cleanupImages removes images that no running container uses. With lowSpace it removes up
// to five images, the least recently used first, until enough space is free. Otherwise it
// removes all images that have not been used for the configured time. An image that is not
// in the usage map of the core is never removed.
func (runner *Runner) cleanupImages(ctx context.Context, lowSpace bool) error {
	settings := runner.config.Docker
	if !settings.ImageCleanup || runner.usage == nil {
		return nil
	}
	// Only one cleanup at a time. Unlike a mutex, a channel lets a canceled job stop waiting.
	select {
	case runner.cleanupSlot <- struct{}{}:
	case <-ctx.Done():
		return ctx.Err()
	}
	defer func() { <-runner.cleanupSlot }()
	var root string
	if lowSpace {
		info, err := runner.docker.Info(ctx, client.InfoOptions{})
		if err != nil {
			return err
		}
		root = info.Info.DockerRootDir
	}
	// spaceOK tells whether enough disk space is free. Without lowSpace the answer is always
	// no, so that the cleanup goes on.
	spaceOK := func() (bool, error) {
		if !lowSpace {
			return false, nil
		}
		var fileSystem syscall.Statfs_t
		if err := syscall.Statfs(root, &fileSystem); err != nil {
			return false, err
		}
		return uint64(fileSystem.Bavail)*uint64(fileSystem.Bsize) >= uint64(settings.DiskThreshold)<<20, nil
	}
	if ok, err := spaceOK(); err != nil || ok {
		return err
	}
	if lowSpace {
		// Release idle writable layers before trying to evict grading images.
		runner.DrainGradle()
	}
	history, err := runner.usage.ImageUsage(ctx)
	if err != nil {
		return err
	}
	containers, err := runner.docker.ContainerList(ctx, client.ContainerListOptions{})
	if err != nil {
		return err
	}
	inUse := map[string]bool{}
	for _, container := range containers.Items {
		inUse[container.ImageID] = true
	}
	images, err := runner.docker.ImageList(ctx, client.ImageListOptions{})
	if err != nil {
		return err
	}
	unused := map[string]bool{}
	for _, image := range images.Items {
		if !inUse[image.ID] {
			for _, tag := range image.RepoTags {
				unused[tag] = true
			}
		}
	}
	keys := slices.SortedFunc(maps.Keys(history), func(first, second string) int { return history[first].Compare(history[second]) })
	removed := 0
	var problems error
	for _, tag := range keys {
		if !unused[tag] || !lowSpace && time.Since(history[tag]) <= settings.ImageExpiry {
			continue
		}
		if ok, err := spaceOK(); err != nil || ok {
			return errors.Join(problems, err)
		}
		if _, err := runner.docker.ImageRemove(ctx, tag, client.ImageRemoveOptions{}); err != nil {
			if !errdefs.IsNotFound(err) {
				problems = errors.Join(problems, fmt.Errorf("remove unused image: %w", err))
			}
			continue
		}
		removed++
		if lowSpace && removed == 5 {
			break
		}
	}
	return problems
}
