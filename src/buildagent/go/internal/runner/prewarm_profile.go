package runner

import (
	"crypto/sha256"
	"fmt"
	"io"
	"os"
	"reflect"

	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// The core generates these two complete scripts, including its prewarm header.
// A marker on its own cannot authorize changes to the execution environment.
const (
	standardGradle      = "6804987e9cb596e55607bd1d1c57e3722501da07cc4bdaf1d844e62d42a90b4d"
	analysisGradle      = "54180109dc8dc7533aeef605d8ad44cf093d9955dedc25870c0be17b01bb6ba6"
	gradingDistribution = "gradle-9.9.4-bin"
	gradingWrapper      = "054c9305bae69fd3dec421411e10660c87ede965e7624a82593ec1d6e49715ec"
)

// Use the same Docker policy as an ordinary job, including the configured
// network. Never pass a submission, credentials or its script to the warmup.
func prewarmOptions(settings config.Config) (client.ContainerCreateOptions, error) {
	job := model.Job{BuildAgent: model.NewAgent(settings.Name, settings.Member, settings.DisplayName),
		BuildConfig: model.BuildConfig{DockerImage: settings.Docker.PrewarmImage,
			DockerRunConfig: &model.DockerRunConfig{Network: &settings.Docker.DefaultNetwork}}}
	return containerOptions(settings.Docker, job)
}

func matchesPrewarm(settings config.Config, job model.Job, options client.ContainerCreateOptions, repos []repository) bool {
	build := job.BuildConfig
	if build.ProgrammingLanguage != "JAVA" || (build.ProjectType != "PLAIN_GRADLE" && build.ProjectType != "GRADLE_GRADLE") ||
		build.SequentialTestRunsEnabled || options.Config.Image != settings.Docker.PrewarmImage ||
		len(settings.Docker.Proxy) != 0 || len(model.Value(build.DockerRunConfig).Env) != 0 ||
		len(repos) != 2 || repos[0].role != assignmentRole || repos[0].checkout != testingDirectory+"/assignment" ||
		repos[1].role != testRole || repos[1].checkout != testingDirectory || repos[0].slug == repos[1].slug {
		return false
	}
	expected := standardGradle
	if build.ScaEnabled {
		expected = analysisGradle
	}
	if fmt.Sprintf("%x", sha256.Sum256([]byte(build.BuildScript))) != expected {
		return false
	}
	spare, err := prewarmOptions(settings)
	return err == nil && reflect.DeepEqual(options.HostConfig, spare.HostConfig) && matchesWrapper(repos[1].directory)
}

// Hash the ordered digests of the three wrapper files. An update of the
// template must update both the distribution name and the verified wrapper.
func matchesWrapper(directory string) bool {
	root, err := os.OpenRoot(directory)
	if err != nil {
		return false
	}
	defer root.Close()
	digest := sha256.New()
	for _, path := range []string{"gradlew", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"} {
		info, err := root.Lstat(path)
		if err != nil || !info.Mode().IsRegular() || info.Size() > 1<<20 {
			return false
		}
		file, err := root.Open(path)
		if err != nil {
			return false
		}
		hash := sha256.New()
		_, err = io.Copy(hash, io.LimitReader(file, 1<<20))
		file.Close()
		if err != nil {
			return false
		}
		digest.Write(hash.Sum(nil))
	}
	return fmt.Sprintf("%x", digest.Sum(nil)) == gradingWrapper
}
