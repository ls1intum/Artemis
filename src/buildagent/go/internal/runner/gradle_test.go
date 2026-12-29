package runner

import (
	"net/url"
	"testing"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// Only the assignment and the tests at their default places can use a prepared state.
func TestStandardLayoutForGradle(t *testing.T) {
	origin, err := url.Parse("https://core")
	if err != nil {
		t.Fatal(err)
	}
	for name, test := range map[string]struct {
		change func(*model.Job)
		want   bool
	}{
		"default":                 {func(*model.Job) {}, true},
		"explicit default":        {func(job *model.Job) { job.BuildConfig.AssignmentCheckoutPath = new("assignment") }, true},
		"other assignment path":   {func(job *model.Job) { job.BuildConfig.AssignmentCheckoutPath = new("student") }, false},
		"other test path":         {func(job *model.Job) { job.BuildConfig.TestCheckoutPath = new("custom") }, false},
		"container without tests": {func(job *model.Job) { job.RepositoryInfo.TestRepositoryURI = nil }, false},
		"solution": {func(job *model.Job) {
			job.RepositoryInfo.SolutionRepositoryURI, job.BuildConfig.SolutionCheckoutPath = new("https://core/git/P/p-solution.git"), new("solution")
		}, false},
		"auxiliary repository": {func(job *model.Job) {
			job.RepositoryInfo.AuxiliaryRepositoryURIs = []string{"https://core/git/P/p-aux.git"}
			job.RepositoryInfo.AuxiliaryRepositoryCheckoutDirectories = []string{"aux"}
		}, false},
		"same name": {func(job *model.Job) {
			job.RepositoryInfo.TestRepositoryURI = &job.RepositoryInfo.AssignmentRepositoryURI
		}, false},
	} {
		job := exampleJob()
		test.change(&job)
		repos, err := repositories(origin, job)
		if err != nil {
			t.Fatalf("%s: %v", name, err)
		}
		if hasStandardLayout(repos) != test.want {
			t.Errorf("%s: standard layout %v", name, !test.want)
		}
	}
}

// The switch and the proxy of the agent decide before Docker is asked.
func TestGradleCacheSettings(t *testing.T) {
	for name, test := range map[string]struct {
		settings config.Docker
		want     bool
	}{
		"on":    {config.Docker{GradleCache: true}, true},
		"off":   {config.Docker{}, false},
		"proxy": {config.Docker{GradleCache: true, Proxy: []string{"HTTP_PROXY=http://proxy"}}, false},
	} {
		if got := (&Runner{config: config.Config{Docker: test.settings}}).gradleSettings().Enabled; got != test.want {
			t.Errorf("%s: enabled %v", name, got)
		}
	}
}
