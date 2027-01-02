package runner

import (
	"context"

	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// gradleSettings connects the Gradle preparation to this runner. The archives lie next
// to the checkouts, so the first job also deletes what a killed process left behind.
// Containers that use a proxy are not supported.
func (runner *Runner) gradleSettings() gradle.Settings {
	settings := runner.config.Docker
	return gradle.Settings{
		Enabled: settings.GradleCache && len(settings.Proxy) == 0, Docker: runner.docker,
		Directory: runner.jobsDirectory, ContainerExpiry: settings.ContainerExpiry,
		MaxBytes: settings.GradleCacheBytes, Expiry: settings.GradleCacheExpiry,
		MinFreeBytes: int64(settings.DiskThreshold) << 20,
		Execute:      runner.setup, Remove: runner.remove,
	}
}

// PrepareWhenIdle gives cache preparation and prewarming one shared idle slot.
// The agent is the sole caller of both entry points.
func (runner *Runner) PrepareWhenIdle() bool {
	pool := &runner.pool
	pool.mutex.Lock()
	warming := pool.cancel != nil
	pool.mutex.Unlock()
	if warming {
		return true
	}
	if runner.gradle.PrepareNext() {
		pool.mutex.Lock()
		runner.trimSpares(runner.config.Slots - pool.running - 1)
		pool.mutex.Unlock()
		return true
	}
	return false
}

// InterruptPreparation gives the last slot back to a real job.
func (runner *Runner) InterruptPreparation() {
	runner.gradle.Interrupt()
	runner.pool.mutex.Lock()
	defer runner.pool.mutex.Unlock()
	if runner.pool.cancel != nil {
		runner.pool.cancel()
	}
}

// Check the exercise before choosing a container. A generic warm hit can
// still schedule preparation and must get the same reporting settings.
func (runner *Runner) gradleKey(
	ctx context.Context, options client.ContainerCreateOptions, job model.Job,
	repositories []repository, logs *buildLogs,
) string {
	if len(runner.config.Docker.Proxy) > 0 || !hasStandardLayout(repositories) {
		return ""
	}
	return runner.gradle.Key(ctx, job, options, repositories[0].directory, repositories[1].directory, logs.line)
}

// hasStandardLayout tells whether the job has exactly one assignment and one test
// repository at their default places.
func hasStandardLayout(repositories []repository) bool {
	if len(repositories) != 2 {
		return false
	}
	assignment, tests := repositories[0], repositories[1]
	return assignment.role == assignmentRole && assignment.checkout == testingDirectory+"/assignment" &&
		tests.role == testRole && tests.checkout == testingDirectory && assignment.slug != tests.slug
}
