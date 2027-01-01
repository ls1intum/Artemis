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

// PrepareWhenIdle starts to prepare an exercise in the background. The agent calls it
// when it has a free slot and the queue is empty.
func (runner *Runner) PrepareWhenIdle() { runner.gradle.PrepareNext() }

// InterruptPreparation gives the slot of a running preparation back.
func (runner *Runner) InterruptPreparation() { runner.gradle.Interrupt() }

// createPrepared creates the container of a job, with the prepared Gradle state of the
// exercise if there is one.
func (runner *Runner) createPrepared(
	ctx context.Context, options client.ContainerCreateOptions, job model.Job,
	repositories []repository, logs *buildLogs,
) (client.ContainerCreateResult, bool, error) {
	if len(runner.config.Docker.Proxy) > 0 || !hasStandardLayout(repositories) {
		created, err := runner.create(ctx, options)
		return created, false, err
	}
	return runner.gradle.CreateContainer(ctx, job, options, repositories[0].directory, repositories[1].directory, runner.create, logs.line)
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
