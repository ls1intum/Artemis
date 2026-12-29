package runner

import (
	"context"

	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/gradle"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// gradleSettings connects the Gradle preparation to this runner. The archives lie next to the checkouts, so the first job also deletes what a killed process left behind. Containers
// that use a proxy are not supported.
func (r *Runner) gradleSettings() gradle.Settings {
	settings := r.c.Docker
	return gradle.Settings{Enabled: settings.GradleCache && len(settings.Proxy) == 0, Docker: r.docker, Directory: r.jobs,
		ContainerExpiry: settings.ContainerExpiry, Execute: r.setup, Remove: r.remove}
}

// PrepareWhenIdle starts to prepare an exercise in the background. The agent calls it when it has a free slot and the queue is empty.
func (r *Runner) PrepareWhenIdle() { r.gradle.PrepareNext() }

// InterruptPreparation gives the slot of a running preparation back.
func (r *Runner) InterruptPreparation() { r.gradle.Interrupt() }

// createPrepared creates the container of a job, with the prepared Gradle state of the exercise if there is one.
func (r *Runner) createPrepared(ctx context.Context, options client.ContainerCreateOptions, job model.Job, repositories []repository, logs *buildLogs) (client.ContainerCreateResult, error) {
	create := func(ctx context.Context, options client.ContainerCreateOptions) (client.ContainerCreateResult, error) {
		return r.create(ctx, options, job)
	}
	if !hasStandardLayout(repositories) {
		return create(ctx, options)
	}
	return r.gradle.CreateContainer(ctx, job, options, repositories[1].dir, create, logs.line)
}

// hasStandardLayout tells whether the job has exactly one assignment and one test repository at their default places.
func hasStandardLayout(repositories []repository) bool {
	return len(repositories) == 2 && repositories[0].role == assignmentRole && repositories[0].checkout == testingDir+"/assignment" &&
		repositories[1].role == testRole && repositories[1].checkout == testingDir && repositories[0].slug != repositories[1].slug
}
