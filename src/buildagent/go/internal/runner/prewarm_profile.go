package runner

import (
	"crypto/sha256"
	"fmt"
	"io"
	"os"
	"reflect"
	"slices"

	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// The core generates these complete scripts, including its prewarm header.
// A marker on its own cannot authorize changes to the execution environment.
const (
	legacyImage         = "ls1tum/artemis-maven-template:java25-7"
	standardGradle      = "6804987e9cb596e55607bd1d1c57e3722501da07cc4bdaf1d844e62d42a90b4d"
	analysisGradle      = "54180109dc8dc7533aeef605d8ad44cf093d9955dedc25870c0be17b01bb6ba6"
	splitGradle         = "902d114ca0c30995427d50d6423ee0c1ec987826a23b6f4c353e73516eb17471"
	splitAnalysisGradle = "aece91aaf49fe81b192a0bd3cc07a89b203392f78be34ceaad2c3a1c62da3748"
	tunedJVMOptions     = "-XX:TieredStopAtLevel=1 -XX:+UseSerialGC"
	gradingDistribution = "gradle-9.9.4-bin"
)

// Each digest identifies the complete launcher, JAR and properties together.
var wrapperDistributions = map[string]string{
	"054c9305bae69fd3dec421411e10660c87ede965e7624a82593ec1d6e49715ec": gradingDistribution,
	"5769e942ffc5688e35c5c0f9738fe23e1dcc3efae891aa147cfe56f4355fb9ec": "gradle-9.9.2-bin",
	"8efd31459b57e62278b37f3e418fb3f4b1cea0877215b5b81982e425f4acb068": "gradle-9.8.0-bin",
}

// A Gradle daemon retains its startup JVM options even when the next
// invocation omits them. An empty jvmOptions leaves the image defaults alone.
type gradleProfile struct {
	image, distribution, jvmOptions string
}

// The image selects the initial settings until the agent sees a compatible
// job. A job always has to match the actual wrapper and script.
func initialProfile(image string) gradleProfile {
	switch image {
	case "ls1tum/artemis-maven-template:java25-3":
		return gradleProfile{image: image, distribution: "gradle-9.8.0-bin"}
	case legacyImage:
		return gradleProfile{image: image, distribution: "gradle-9.9.2-bin", jvmOptions: tunedJVMOptions}
	default:
		return gradleProfile{image: image, distribution: gradingDistribution, jvmOptions: tunedJVMOptions}
	}
}

// Use the same Docker policy as an ordinary job, including the configured
// network. Never pass a submission, credentials or its script to the warmup.
func prewarmOptions(settings config.Config, image string) (client.ContainerCreateOptions, error) {
	job := model.Job{BuildAgent: model.NewAgent(settings.Name, settings.Member, settings.DisplayName),
		BuildConfig: model.BuildConfig{DockerImage: image,
			DockerRunConfig: &model.DockerRunConfig{Network: &settings.Docker.DefaultNetwork}}}
	return containerOptions(settings.Docker, job)
}

func jobProfile(settings config.Config, job model.Job, options client.ContainerCreateOptions, repos []repository) gradleProfile {
	build := job.BuildConfig
	if build.ProgrammingLanguage != "JAVA" || (build.ProjectType != "PLAIN_GRADLE" && build.ProjectType != "GRADLE_GRADLE") ||
		build.SequentialTestRunsEnabled || !slices.Contains(settings.Docker.PrewarmImages, options.Config.Image) ||
		len(settings.Docker.Proxy) != 0 || len(model.Value(build.DockerRunConfig).Env) != 0 ||
		!hasStandardLayout(repos) {
		return gradleProfile{}
	}
	jvm, ok := gradleScriptOptions(build)
	if !ok {
		return gradleProfile{}
	}
	spare, err := prewarmOptions(settings, options.Config.Image)
	if err != nil || !reflect.DeepEqual(options.HostConfig, spare.HostConfig) {
		return gradleProfile{}
	}
	distribution := wrapperDistribution(repos[1].directory)
	if distribution == "" || (tuneLegacyScript(build) && distribution != "gradle-9.9.2-bin") {
		return gradleProfile{}
	}
	return gradleProfile{image: options.Config.Image, distribution: distribution, jvmOptions: jvm}
}

// Only a verified warm claim may supply the template JVM settings to a legacy split script.
func tuneLegacyScript(build model.BuildConfig) bool {
	return build.DockerImage == legacyImage && !build.ScaEnabled && len(model.Value(build.DockerRunConfig).Env) == 0 && fmt.Sprintf("%x", sha256.Sum256([]byte(build.BuildScript))) == splitGradle
}

func gradleScriptOptions(build model.BuildConfig) (string, bool) {
	tuned, original := standardGradle, splitGradle
	if build.ScaEnabled {
		tuned, original = analysisGradle, splitAnalysisGradle
	}
	script := fmt.Sprintf("%x", sha256.Sum256([]byte(build.BuildScript)))
	if script == tuned || tuneLegacyScript(build) {
		return tunedJVMOptions, true
	}
	return "", script == original
}

// Hash the ordered digests of the three wrapper files. An update of the
// template must update both the distribution name and the verified wrapper.
func wrapperDistribution(directory string) string {
	root, err := os.OpenRoot(directory)
	if err != nil {
		return ""
	}
	defer root.Close()
	digest := sha256.New()
	for _, path := range []string{"gradlew", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties"} {
		info, err := root.Lstat(path)
		if err != nil || !info.Mode().IsRegular() || info.Size() > 1<<20 {
			return ""
		}
		file, err := root.Open(path)
		if err != nil {
			return ""
		}
		hash := sha256.New()
		_, err = io.Copy(hash, io.LimitReader(file, 1<<20))
		file.Close()
		if err != nil {
			return ""
		}
		digest.Write(hash.Sum(nil))
	}
	return wrapperDistributions[fmt.Sprintf("%x", digest.Sum(nil))]
}
