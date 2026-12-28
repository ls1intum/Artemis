package runner

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"runtime"
	"slices"
	"strings"
	"time"

	"github.com/containerd/errdefs"
	"github.com/moby/moby/api/pkg/stdcopy"
	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"
	ocispec "github.com/opencontainers/image-spec/specs-go/v1"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

const (
	testingDir = "/var/tmp/testing-dir"
	agentLabel = "de.tum.cit.aet.artemis.build-agent"
	waitScript = "while [ ! -f /var/tmp/stop_container.txt ]; do sleep 0.5; done"
)

func sharedNetwork(network string) bool {
	n := strings.ToLower(strings.TrimSpace(network))
	return n == "host" || strings.HasPrefix(n, "container:")
}

func containerOptions(c config.Docker, j model.Job) (client.ContainerCreateOptions, error) {
	run := model.Value(j.BuildConfig.DockerRunConfig)
	network := strings.TrimSpace(model.Value(run.Network))
	if network == "" {
		network = "bridge"
	}
	if sharedNetwork(network) || len(c.AllowedNetworks) != 0 && network != "none" && !slices.Contains(c.AllowedNetworks, network) {
		return client.ContainerCreateOptions{}, fmt.Errorf("%w: %q", ErrNetwork, network)
	}
	defaults := c.Defaults
	if defaults == (config.Limits{}) {
		defaults = config.DefaultLimits()
	}
	size := func(n, limit int, unit, fallback int64) int64 {
		if n <= 0 {
			return fallback
		}
		if limit > 0 {
			n = min(n, limit)
		}
		return int64(n) * unit
	}
	memory, swap := size(run.Memory, c.MaxMemory, 1<<20, defaults.Memory), size(run.MemorySwap, c.MaxSwap, 1<<20, defaults.Swap)
	// Docker reads the swap limit as the total of memory and swap and refuses a
	// container whose total is below its memory. A job that sets only its memory
	// inherits the default total, so it runs without swap. Neither maximum of the
	// administrator is exceeded. Same rule as BuildJobContainerService.
	if memory > 0 && swap > 0 && swap < memory {
		if total := int64(c.MaxSwap) << 20; total > 0 {
			memory = min(memory, total)
		}
		slog.Warn("container runs without swap because its swap limit is below its memory limit", "job", j.ID, "memory", memory, "swap", swap)
		swap = memory
	}
	host := &container.HostConfig{
		AutoRemove: true, NetworkMode: container.NetworkMode(network),
		CapDrop: []string{"MKNOD", "SYS_CHROOT", "SETFCAP"},
		Resources: container.Resources{
			CPUPeriod: 100000, CPUQuota: 100000 * size(run.CPUCount, c.MaxCPU, 1, defaults.CPUs),
			Memory: memory, MemorySwap: swap,
			PidsLimit: &defaults.Pids,
		},
	}
	if !c.AllowEscalation {
		host.CapDrop = append(host.CapDrop, "AUDIT_WRITE")
		host.SecurityOpt = []string{"no-new-privileges"}
	}
	if c.StorageLimit != "" {
		host.StorageOpt = map[string]string{"size": c.StorageLimit}
	}
	env := append(slices.Clone(c.Proxy), "SCRIPT="+j.BuildConfig.BuildScript)
	return client.ContainerCreateOptions{
		Name: c.Prefix + j.ID,
		Config: &container.Config{Image: strings.TrimSpace(j.BuildConfig.DockerImage), Env: append(env, run.Env...),
			Entrypoint: []string{""}, Cmd: []string{"sh", "-c", waitScript},
			Labels: map[string]string{agentLabel: model.Value(j.BuildAgent.Name)}},
		HostConfig: host,
	}, nil
}

func (r *Runner) ensureImage(ctx context.Context, image string, logs *buildLogs) error {
	cfg := r.c.Docker
	logs.stage("Inspecting docker image %s", image)
	// The clock of the job stands still while the image is fetched.
	inspect := func() (client.ImageInspectResult, error) {
		ctx, cancel := context.WithTimeout(ctx, 45*time.Second)
		defer cancel()
		return r.docker.ImageInspect(ctx, image)
	}
	info, err := inspect()
	if errdefs.IsNotFound(err) || errdefs.IsInvalidArgument(err) {
		// Avoid pulling the same missing image concurrently. Jobs waiting for
		// this slot are cancellable, including during graceful pause.
		select {
		case r.pull <- struct{}{}:
		case <-ctx.Done():
			return ctx.Err()
		}
		defer func() { <-r.pull }()
		info, err = inspect()
		if errdefs.IsNotFound(err) || errdefs.IsInvalidArgument(err) {
			cleanCtx, cancel := context.WithTimeout(ctx, 2*time.Minute)
			err = r.cleanupImages(cleanCtx, true)
			cancel()
			if err != nil {
				slog.Warn("image cleanup skipped", "error", err)
			}
			logs.stage("Pulling docker image %s", image)
			err = r.pullImage(ctx, image, cfg.Architecture)
			if err != nil && runtime.GOOS == "darwin" && cfg.Architecture == "arm64" && strings.Contains(err.Error(), "no matching manifest") {
				err = r.pullImage(ctx, image, "amd64")
			}
			if err != nil {
				return err
			}
			info, err = inspect()
		}
	}
	if err != nil {
		return err
	}
	arch := info.Architecture
	if arch != "" && arch != cfg.Architecture && !(runtime.GOOS == "darwin" && cfg.Architecture == "arm64" && arch == "amd64") {
		return fmt.Errorf("image architecture %s does not match linux/%s", arch, cfg.Architecture)
	}
	return nil
}

func (r *Runner) pullImage(ctx context.Context, image, arch string) error {
	ctx, stop := context.WithTimeout(ctx, r.c.Docker.PullTimeout)
	defer stop()
	ctx, cancel := context.WithCancelCause(ctx)
	defer cancel(nil)
	timer := time.AfterFunc(r.c.Docker.StallTimeout, func() { cancel(errors.New("Docker image pull stalled")) })
	defer timer.Stop()
	options := client.ImagePullOptions{RegistryAuth: registryAuth(image), Platforms: []ocispec.Platform{{OS: "linux", Architecture: arch}}}
	stream, err := r.docker.ImagePull(ctx, image, options)
	if err != nil {
		return err
	}
	for msg, err := range stream.JSONMessages(ctx) {
		if ctx.Err() != nil {
			return context.Cause(ctx)
		}
		if err != nil {
			return err
		}
		if msg.Error != nil {
			return msg.Error
		}
		timer.Reset(r.c.Docker.StallTimeout)
	}
	return context.Cause(ctx)
}

func (r *Runner) create(ctx context.Context, opts client.ContainerCreateOptions, j model.Job) (client.ContainerCreateResult, error) {
	created, err := r.docker.ContainerCreate(ctx, opts)
	if errdefs.IsConflict(err) && j.RetryCount > 0 {
		// A previously interrupted attempt can still own the name. Never
		// remove an unrelated container on a shared daemon.
		old, lookup := r.docker.ContainerInspect(ctx, opts.Name, client.ContainerInspectOptions{})
		if lookup == nil && old.Container.Config != nil && slices.Equal(old.Container.Config.Cmd, opts.Config.Cmd) && old.Container.Name == "/"+opts.Name {
			r.remove(old.Container.ID)
			return r.docker.ContainerCreate(ctx, opts)
		}
	}
	return created, err
}

func (r *Runner) remove(id string) {
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	_, err := r.docker.ContainerRemove(ctx, id, client.ContainerRemoveOptions{Force: true, RemoveVolumes: true})
	if err != nil && !errdefs.IsNotFound(err) && !errdefs.IsConflict(err) {
		slog.Warn("Docker cleanup failed", "container", id, "error", err)
	}
}

// The happy path tells the container's entrypoint to exit, leaving deletion
// to Docker AutoRemove as in DockerBuildJobRunner. Failed attempts are killed.
func (r *Runner) stop(id string) {
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	start, err := r.docker.ExecCreate(ctx, id, client.ExecCreateOptions{User: "root", Cmd: []string{"touch", "/var/tmp/stop_container.txt"}})
	if err == nil {
		_, err = r.docker.ExecStart(ctx, start.ID, client.ExecStartOptions{Detach: true})
	}
	if err != nil && !errdefs.IsNotFound(err) {
		r.remove(id)
	}
}

func (r *Runner) exec(ctx context.Context, id string, logs *buildLogs, cmd ...string) (int, error) {
	options := client.ExecCreateOptions{AttachStdout: true, AttachStderr: true, Cmd: cmd}
	var dest io.Writer = io.Discard
	if logs == nil {
		options.User = "root"
	} else {
		dest = logs
	}
	exec, err := r.docker.ExecCreate(ctx, id, options)
	if err != nil {
		return -1, err
	}
	stream, err := r.docker.ExecAttach(ctx, exec.ID, client.ExecAttachOptions{})
	if err != nil {
		return -1, err
	}
	defer stream.Close()
	// The hijacked stream is no longer managed by net/http cancellation.
	stop := context.AfterFunc(ctx, stream.Close)
	defer stop()
	if _, err = stdcopy.StdCopy(dest, dest, stream.Reader); err != nil {
		return -1, err
	}
	for {
		status, err := r.docker.ExecInspect(ctx, exec.ID, client.ExecInspectOptions{})
		if err != nil {
			return -1, err
		}
		if !status.Running {
			return status.ExitCode, nil
		}
		if err = wait(ctx, 10*time.Millisecond); err != nil {
			return -1, err
		}
	}
}

func (r *Runner) setup(ctx context.Context, id string, args ...string) error {
	code, err := r.exec(ctx, id, nil, args...)
	if err != nil {
		return err
	}
	if code != 0 {
		return fmt.Errorf("Docker preparation failed with exit code %d", code)
	}
	return nil
}
