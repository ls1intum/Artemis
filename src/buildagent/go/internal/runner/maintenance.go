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

type Usage interface {
	Processing(context.Context) (map[string]model.Job, error)
	ImageUsage(context.Context) (map[string]time.Time, error)
}

// StartMaintenance schedules only agent-owned work. Container cleanup must
// not stop a sibling agent's job when two agents share one Docker daemon.
func (r *Runner) StartMaintenance(parent context.Context, usage Usage) (func(), error) {
	ctx, cancel := context.WithCancel(parent)
	cfg := r.c.Docker
	var schedule cron.Schedule
	if cfg.ImageCleanup {
		var err error
		schedule, err = cron.NewParser(cron.Second | cron.Minute | cron.Hour | cron.Dom | cron.Month | cron.Dow).Parse(cfg.CleanupSchedule)
		if err != nil {
			cancel()
			return nil, err
		}
	}
	r.usage = usage
	var wg sync.WaitGroup
	wg.Go(func() {
		var scheduled, disk, probe <-chan time.Time
		if schedule != nil {
			scheduled = time.After(time.Until(schedule.Next(time.Now())))
			disk = time.After(cfg.DiskCheck)
		}
		if cfg.Probe {
			probe = time.After(time.Minute)
		}
		cleanup := time.After(10 * time.Second)
		first := true
		for {
			var err error
			select {
			case <-ctx.Done():
				return
			case <-cleanup:
				if err = r.cleanupContainers(ctx, first); err != nil {
					cleanup = time.After(time.Minute)
				} else {
					first = false
					cleanup = time.After(cfg.ContainerCleanup)
				}
			case <-probe:
				err = r.checkIsolation(ctx)
				probe = nil
			case <-scheduled:
				err = r.cleanupImages(ctx, false)
				scheduled = time.After(time.Until(schedule.Next(time.Now())))
			case <-disk:
				err = r.cleanupImages(ctx, true)
				disk = time.After(cfg.DiskCheck)
			}
			if err != nil && ctx.Err() == nil {
				slog.Warn("Docker maintenance failed", "error", err)
			}
		}
	})
	return func() { cancel(); wg.Wait() }, nil
}

func (r *Runner) cleanupContainers(ctx context.Context, first bool) error {
	items, err := r.docker.ContainerList(ctx, client.ContainerListOptions{All: true, Filters: make(client.Filters).Add("label", agentLabel+"="+r.c.Name)})
	if err != nil || len(items.Items) == 0 {
		return err
	}
	active, err := r.usage.Processing(ctx)
	if err != nil {
		return err
	}
	prefix := "/" + r.c.Docker.Prefix
	for _, c := range items.Items {
		if len(c.Names) == 0 || !strings.HasPrefix(c.Names[0], prefix) || c.Labels[agentLabel] != r.c.Name {
			continue
		}
		// The running preparation of an exercise belongs to no job. It ends by itself, so
		// only its age counts, also in the first run.
		preparation := strings.HasPrefix(c.Names[0], prefix+gradle.ContainerName)
		if (!first || preparation) && time.Since(time.Unix(c.Created, 0)) < r.c.Docker.ContainerExpiry {
			continue
		}
		id := strings.TrimPrefix(c.Names[0], prefix)
		if _, ok := active[id]; !ok {
			r.remove(c.ID)
		}
	}
	return nil
}

func (r *Runner) cleanupImages(ctx context.Context, lowSpace bool) error {
	cfg := r.c.Docker
	if !cfg.ImageCleanup || r.usage == nil {
		return nil
	}
	r.cleanMu.Lock()
	defer r.cleanMu.Unlock()
	var root string
	if lowSpace {
		info, err := r.docker.Info(ctx, client.InfoOptions{})
		if err != nil {
			return err
		}
		root = info.Info.DockerRootDir
	}
	spaceOK := func() (bool, error) {
		if !lowSpace {
			return false, nil
		}
		var stat syscall.Statfs_t
		if err := syscall.Statfs(root, &stat); err != nil {
			return false, err
		}
		return uint64(stat.Bavail)*uint64(stat.Bsize) >= uint64(cfg.DiskThreshold)<<20, nil
	}
	if ok, err := spaceOK(); err != nil || ok {
		return err
	}
	history, err := r.usage.ImageUsage(ctx)
	if err != nil {
		return err
	}
	containers, err := r.docker.ContainerList(ctx, client.ContainerListOptions{})
	if err != nil {
		return err
	}
	inUse := map[string]bool{}
	for _, c := range containers.Items {
		inUse[c.ImageID] = true
	}
	images, err := r.docker.ImageList(ctx, client.ImageListOptions{})
	if err != nil {
		return err
	}
	unused := map[string]bool{}
	for _, img := range images.Items {
		if !inUse[img.ID] {
			for _, tag := range img.RepoTags {
				unused[tag] = true
			}
		}
	}
	keys := slices.SortedFunc(maps.Keys(history), func(a, b string) int { return history[a].Compare(history[b]) })
	removed := 0
	var problems error
	for _, tag := range keys {
		if !unused[tag] || !lowSpace && time.Since(history[tag]) <= cfg.ImageExpiry {
			continue
		}
		if ok, err := spaceOK(); err != nil || ok {
			return errors.Join(problems, err)
		}
		if _, err := r.docker.ImageRemove(ctx, tag, client.ImageRemoveOptions{}); err != nil {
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
