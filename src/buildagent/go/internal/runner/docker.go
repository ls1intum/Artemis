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

// This file creates, starts and removes the build containers and pulls their images.

const (
	testingDirectory = "/var/tmp/testing-dir"
	agentLabel       = "de.tum.cit.aet.artemis.build-agent"
	waitScript       = "while [ ! -f /var/tmp/stop_container.txt ]; do sleep 0.5; done"
)

// sharedNetwork tells whether a container would use the network of the host or of
// another container. No setting can allow this. See
// DockerRunConfig.sharesNetworkNamespace.
func sharedNetwork(network string) bool {
	name := strings.ToLower(strings.TrimSpace(network))
	return name == "host" || strings.HasPrefix(name, "container:")
}

// containerOptions translates the settings of the exercise into the options of the
// build container and applies the maximums of the administrator. It never mounts a
// directory of the host.
func containerOptions(settings config.Docker, job model.Job) (client.ContainerCreateOptions, error) {
	runConfig := model.Value(job.BuildConfig.DockerRunConfig)
	network := strings.TrimSpace(model.Value(runConfig.Network))
	if network == "" {
		network = "bridge"
	}
	if sharedNetwork(network) || len(settings.AllowedNetworks) != 0 && network != "none" && !slices.Contains(settings.AllowedNetworks, network) {
		return client.ContainerCreateOptions{}, fmt.Errorf("%w: %q", ErrNetwork, network)
	}
	defaults := settings.Defaults
	if defaults == (config.Limits{}) {
		defaults = config.DefaultLimits()
	}
	// size returns the requested value in its unit, but at most the limit, or the
	// fallback if the exercise requests nothing.
	size := func(requested, limit int, unit, fallback int64) int64 {
		if requested <= 0 {
			return fallback
		}
		if limit > 0 {
			requested = min(requested, limit)
		}
		return int64(requested) * unit
	}
	memory, swap := size(runConfig.Memory, settings.MaxMemory, 1<<20, defaults.Memory), size(runConfig.MemorySwap, settings.MaxSwap, 1<<20, defaults.Swap)
	// Docker reads the swap limit as the total of memory and swap and refuses a
	// container whose total is below its memory. A job that sets only its memory
	// inherits the default total, so it runs without swap. Neither maximum of the
	// administrator is exceeded. Same rule as BuildJobContainerService.
	if memory > 0 && swap > 0 && swap < memory {
		if total := int64(settings.MaxSwap) << 20; total > 0 {
			memory = min(memory, total)
		}
		slog.Warn("container runs without swap because its swap limit is below its memory limit", "job", job.ID, "memory", memory, "swap", swap)
		swap = memory
	}
	hostConfig := &container.HostConfig{
		AutoRemove: true, NetworkMode: container.NetworkMode(network),
		CapDrop: []string{"MKNOD", "SYS_CHROOT", "SETFCAP"},
		Resources: container.Resources{
			CPUPeriod: 100000, CPUQuota: 100000 * size(runConfig.CPUCount, settings.MaxCPU, 1, defaults.CPUs),
			Memory: memory, MemorySwap: swap,
			PidsLimit: &defaults.Pids,
		},
	}
	if !settings.AllowEscalation {
		hostConfig.CapDrop = append(hostConfig.CapDrop, "AUDIT_WRITE")
		hostConfig.SecurityOpt = []string{"no-new-privileges"}
	}
	if settings.StorageLimit != "" {
		hostConfig.StorageOpt = map[string]string{"size": settings.StorageLimit}
	}
	// Clone the list first. append can write into the memory of its first argument,
	// which all jobs share.
	environment := append(slices.Clone(settings.Proxy), "SCRIPT="+job.BuildConfig.BuildScript)
	return client.ContainerCreateOptions{
		Name: settings.Prefix + job.ID,
		Config: &container.Config{Image: strings.TrimSpace(job.BuildConfig.DockerImage), Env: append(environment, runConfig.Env...),
			Entrypoint: []string{""}, Cmd: []string{"sh", "-c", waitScript},
			Labels: map[string]string{agentLabel: model.Value(job.BuildAgent.Name)}},
		HostConfig: hostConfig,
	}, nil
}

// ensureImage pulls the image if it is missing and checks its architecture.
func (runner *Runner) ensureImage(ctx context.Context, image string, logs *buildLogs) error {
	settings := runner.config.Docker
	logs.stage("Inspecting docker image %s", image)
	// The clock of the job stands still while the image is fetched.
	inspect := func() (client.ImageInspectResult, error) {
		ctx, cancel := context.WithTimeout(ctx, 45*time.Second)
		defer cancel()
		return runner.docker.ImageInspect(ctx, image)
	}
	info, err := inspect()
	if errdefs.IsNotFound(err) || errdefs.IsInvalidArgument(err) {
		// Avoid pulling the same missing image concurrently. Jobs waiting for
		// this slot are cancellable, including during graceful pause. The channel
		// has room for one value: sending takes the slot and receiving frees it.
		select {
		case runner.pullSlot <- struct{}{}:
		case <-ctx.Done():
			return ctx.Err()
		}
		defer func() { <-runner.pullSlot }()
		info, err = inspect()
		if errdefs.IsNotFound(err) || errdefs.IsInvalidArgument(err) {
			cleanCtx, cancel := context.WithTimeout(ctx, 2*time.Minute)
			err = runner.cleanupImages(cleanCtx, true)
			cancel()
			if err != nil {
				slog.Warn("image cleanup skipped", "error", err)
			}
			logs.stage("Pulling docker image %s", image)
			err = runner.pullImage(ctx, image, settings.Architecture)
			if err != nil && runtime.GOOS == "darwin" && settings.Architecture == "arm64" && strings.Contains(err.Error(), "no matching manifest") {
				err = runner.pullImage(ctx, image, "amd64")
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
	architecture := info.Architecture
	if architecture != "" && architecture != settings.Architecture && !(runtime.GOOS == "darwin" && settings.Architecture == "arm64" && architecture == "amd64") {
		return fmt.Errorf("image architecture %s does not match linux/%s", architecture, settings.Architecture)
	}
	return nil
}

// pullImage downloads an image. Two limits stop it: one for the whole time, and one for
// the time without any progress, which starts again with every message of Docker.
func (runner *Runner) pullImage(ctx context.Context, image, architecture string) error {
	ctx, stop := context.WithTimeout(ctx, runner.config.Docker.PullTimeout)
	defer stop()
	ctx, cancel := context.WithCancelCause(ctx)
	defer cancel(nil)
	timer := time.AfterFunc(runner.config.Docker.StallTimeout, func() { cancel(errors.New("Docker image pull stalled")) })
	defer timer.Stop()
	options := client.ImagePullOptions{RegistryAuth: registryAuth(image), Platforms: []ocispec.Platform{{OS: "linux", Architecture: architecture}}}
	stream, err := runner.docker.ImagePull(ctx, image, options)
	if err != nil {
		return err
	}
	for update, err := range stream.JSONMessages(ctx) {
		if ctx.Err() != nil {
			return context.Cause(ctx)
		}
		if err != nil {
			return err
		}
		if update.Error != nil {
			return update.Error
		}
		timer.Reset(runner.config.Docker.StallTimeout)
	}
	return context.Cause(ctx)
}

// create creates the container of a job without starting it.
func (runner *Runner) create(ctx context.Context, options client.ContainerCreateOptions) (client.ContainerCreateResult, error) {
	created, err := runner.docker.ContainerCreate(ctx, options)
	if errdefs.IsConflict(err) {
		// An earlier attempt can still own the name. A container with the name of this
		// job and the label of this agent is always a leftover, because no other attempt
		// of the job runs here now. Never remove another one on a shared daemon.
		existing, lookupErr := runner.docker.ContainerInspect(ctx, options.Name, client.ContainerInspectOptions{})
		if lookupErr == nil && existing.Container.Config != nil && existing.Container.Config.Labels[agentLabel] == runner.config.Name && existing.Container.Name == "/"+options.Name {
			runner.remove(existing.Container.ID)
			return runner.docker.ContainerCreate(ctx, options)
		}
	}
	return created, err
}

// remove kills and deletes a container. It uses its own context, because the one of the
// build is often canceled already.
func (runner *Runner) remove(id string) {
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	_, err := runner.docker.ContainerRemove(ctx, id, client.ContainerRemoveOptions{Force: true, RemoveVolumes: true})
	if err != nil && !errdefs.IsNotFound(err) && !errdefs.IsConflict(err) {
		slog.Warn("Docker cleanup failed", "container", id, "error", err)
	}
}

// stop ends the container of a finished build.
//
// The happy path tells the container's entrypoint to exit, leaving deletion
// to Docker AutoRemove as in DockerBuildJobRunner. Failed attempts are killed.
func (runner *Runner) stop(id string) {
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	command, err := runner.docker.ExecCreate(ctx, id, client.ExecCreateOptions{User: "root", Cmd: []string{"touch", "/var/tmp/stop_container.txt"}})
	if err == nil {
		_, err = runner.docker.ExecStart(ctx, command.ID, client.ExecStartOptions{Detach: true})
	}
	if err != nil && !errdefs.IsNotFound(err) {
		runner.remove(id)
	}
}

// exec runs a command in a container and returns its exit code. With logs it runs as the
// user of the image and its output goes there. Without logs it runs as root and its
// output is dropped.
func (runner *Runner) exec(ctx context.Context, id string, logs *buildLogs, env []string, command ...string) (int, error) {
	options := client.ExecCreateOptions{AttachStdout: true, AttachStderr: true, Cmd: command, Env: env}
	var output io.Writer = io.Discard
	if logs == nil {
		options.User = "root"
	} else {
		output = logs
	}
	execution, err := runner.docker.ExecCreate(ctx, id, options)
	if err != nil {
		return -1, err
	}
	stream, err := runner.docker.ExecAttach(ctx, execution.ID, client.ExecAttachOptions{})
	if err != nil {
		return -1, err
	}
	defer stream.Close()
	// The hijacked stream is no longer managed by net/http cancellation.
	stop := context.AfterFunc(ctx, stream.Close)
	defer stop()
	if _, err = stdcopy.StdCopy(output, output, stream.Reader); err != nil {
		return -1, err
	}
	// The output can end shortly before Docker knows the exit code.
	for {
		status, err := runner.docker.ExecInspect(ctx, execution.ID, client.ExecInspectOptions{})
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

// setup runs a command of the agent, not of the exercise, which has to succeed.
func (runner *Runner) setup(ctx context.Context, id string, args ...string) error {
	return runner.setupWithEnv(ctx, id, nil, args...)
}

func (runner *Runner) setupWithEnv(ctx context.Context, id string, env []string, args ...string) error {
	exitCode, err := runner.exec(ctx, id, nil, env, args...)
	if err != nil {
		return err
	}
	if exitCode != 0 {
		return fmt.Errorf("Docker preparation failed with exit code %d", exitCode)
	}
	return nil
}
