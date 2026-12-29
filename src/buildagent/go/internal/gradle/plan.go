package gradle

import (
	"cmp"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// maxInputBytes limits the build files of one exercise that the agent keeps in memory
// until it has prepared the exercise.
const maxInputBytes = 2 << 20

const (
	wrapperProperties = "gradle/wrapper/gradle-wrapper.properties"
	reservedPackages  = "gradle/AresReservedPackages.gradle"
	analysisDirectory = "staticCodeAnalysisConfig"
)

// launcher describes a build script that Artemis generates.
type launcher struct {
	// phases are the arguments of each Gradle call, in the order of the script.
	phases []string
	// analysisFiles are the settings of the static code analysis. Scripts without analysis
	// have none.
	analysisFiles []string
}

// launchers holds the scripts that can be prepared, by the SHA-256 of their complete
// text. They identify a script and not an exercise. An own script of an instructor can
// do anything, so the agent must never run its commands in advance.
var launchers = map[string]launcher{
	// One phase, from exercises that were created before Artemis had build phases.
	"f185b7412a536810a7708dc2df248c302e2cb396d641f7d0732e38423284e32a": {phases: []string{"clean test"}},
	"defedc58840e4e8107ec5c79fa1674cae58643cfd8cf852fc6a8fdcefc85bbed": {
		phases:        []string{"clean test checkstyleMain pmdMain --continue"},
		analysisFiles: []string{"checkstyle-configuration.xml", "pmd-configuration.xml"},
	},
	// The current templates in src/main/resources/templates/phases/java.
	"432d45d2f580fd5ef4cd39e4fdd3bf06c68d4dfb7decd03dba9e48d1d9258dcc": {
		phases: []string{"clean compileJava compileTestJava", "test"},
	},
	"ce3bb2778ef287fa97d78fb64d97b279b9bb16becb4e9b638ec24c5e369b9bce": {
		phases:        []string{"clean compileJava compileTestJava", "test", "check -x test"},
		analysisFiles: []string{"checkstyle-configuration.xml", "pmd-configuration.xml", "spotbugs-exclusions.xml"},
	},
}

// singlePhase tells whether the script calls Gradle only once.
func (script launcher) singlePhase() bool { return len(script.phases) == 1 }

// findLauncher looks up a build script. Only the exact text of a generated script is
// known.
func findLauncher(script string) (launcher, bool) {
	fingerprint := sha256.Sum256([]byte(script))
	found, ok := launchers[hex.EncodeToString(fingerprint[:])]
	return found, ok
}

var (
	javaImage    = regexp.MustCompile(`^ls1tum/artemis-maven-template:java25-[0-9]+$`)
	distribution = regexp.MustCompile(`(?m)^distributionUrl=https\\?://services\.gradle\.org/` +
		`distributions/gradle-(9\.[89]\.[0-9]+)-bin\.zip\r?$`)

	// customLogic finds build files that can depend on more than the files in the key, for
	// example on the environment, on other projects or on a version that can change. An
	// object of any class can hold such a value too.
	//
	// Gradle notices most build files that look at other files, for example with
	// file(...).exists() or fileTree(...).files, and then reads them again. It does not
	// notice the calls below. The preparation sees only its sample class, so a decision
	// about the submission would be wrong.
	customLogic = regexp.MustCompile(`\b(?:new|include|includeBuild|buildSrc|sourceControl|` +
		`dependencyResolutionManagement|startParameter|credentials|` +
		`commandLine|System|Runtime|ProcessBuilder|environmentVariable|gradleProperty|` +
		`systemProperty|afterEvaluate|beforeEvaluate|doFirst|doLast|Exec|JavaExec|` +
		`forkOptions|annotationProcessor|` +
		`isChanging|changing|SNAPSHOT|latest|apply|` +
		// other files
		`isEmpty|empty|visit|contains|(?:getA|a)sFileTree|canRead|canWrite|canExecute|` +
		`eachFileRecurse|eachDirRecurse|traverse|directorySize|toPath|fromFile|toURI)\b|` +
		// the short forms of isFile() and isDirectory(), and the package java.nio.file
		`\.(?:file|directory)\b\s*(?:[^\s(]|$)|[.:]\+['"]|:[\[(][0-9,]`)
	// changingValue finds build files that can decide something else without a changed
	// file. Gradle keeps such a decision in the configuration cache. A deadline in a build
	// file would then stay open or closed for as long as the prepared state is valid. The
	// names of packages do not count, because the template opens them for Ares. Some
	// classes offer the same under a longer name, such as GregorianCalendar.
	changingValue = regexp.MustCompile(`\b(?:` +
		// time
		`now|Date|\w*[cC]alendar|Clock|InstantSource|TimeCategory|Timestamp|` +
		`currentTimeMillis|currentTimeSeconds|nanoTime|` +
		`ManagementFactory|ProcessHandle|\w*[lL]astModified\w*|` +
		// random values
		`random|\w*Random\w*|UUID|shuffled?|` +
		// network
		`URL|toURL|openStream|openConnection|HttpClient|\w*Socket\w*|Inet\w*Address|` +
		`NetworkInterface|from(?:Insecure)?Uri|ant|getAnt|createAntBuilder|` +
		// other programs and scripts
		`exec|execute|javaexec|evaluate)\b`)
	// standardApply is the only file that a build file may apply. Its content is part of
	// the key.
	standardApply = regexp.MustCompile(`\bapply from: '` + regexp.QuoteMeta(reservedPackages) + `'\s*$`)

	// buildFiles are the files of the test repository that Gradle reads before it runs a
	// task.
	buildFiles = []string{"build.gradle", "settings.gradle", "gradlew",
		"gradle/wrapper/gradle-wrapper.jar", wrapperProperties, reservedPackages}
	// unsupportedFiles can change the build and are not part of the standard template.
	unsupportedFiles = []string{"gradle.properties", "gradle.lockfile", ".gradle", "buildSrc",
		"build-logic", "init.d", "assignment"}
)

// buildFile is a file that the preparation copies from the test repository.
type buildFile struct {
	path    string
	content []byte
}

// exercisePlan is a snapshot of all that a preparation needs. It holds neither the job,
// which has a clone token, nor a path into the checkout, which disappears when the job
// ends.
type exercisePlan struct {
	key             string
	image           string // the ID of the image, because a tag can move
	prefix          string // the start of the container names of this agent
	labels          map[string]string
	host            container.HostConfig // network, resources and restrictions of the job
	version         string               // the version of Gradle
	script          launcher
	sourceDirectory string
	files           []buildFile
}

// shortKey names the plan in the logs.
func (plan *exercisePlan) shortKey() string { return plan.key[:16] }

// hasSameKey tells whether two plans lead to the same state.
func (plan *exercisePlan) hasSameKey(other *exercisePlan) bool { return plan.key == other.key }

// supported tells whether a job is a standard Java exercise without settings of its own.
// It needs neither the checkout nor Docker.
func supported(config model.BuildConfig, image string) bool {
	_, known := findLauncher(config.BuildScript)
	return known && config.ProgrammingLanguage == "JAVA" && config.ProjectType == "PLAIN_GRADLE" &&
		!config.SequentialTestRunsEnabled && javaImage.MatchString(image) &&
		(config.DockerRunConfig == nil || len(config.DockerRunConfig.Env) == 0)
}

// takeSnapshot reads the build files of the test repository. It returns an error if the
// exercise differs from what the agent can prepare.
func takeSnapshot(
	job model.Job, options client.ContainerCreateOptions, image, tests string,
) (*exercisePlan, error) {
	script, ok := findLauncher(job.BuildConfig.BuildScript)
	if !ok || job.BuildConfig.ScaEnabled != (len(script.analysisFiles) > 0) {
		return nil, errors.New("unknown build script")
	}
	if err := checkLayout(tests); err != nil {
		return nil, err
	}
	scope, err := json.Marshal([]any{job.CourseID, job.ExerciseID, image, options.HostConfig,
		job.BuildConfig.BuildScript})
	if err != nil {
		return nil, err
	}
	digest := sha256.New()
	digest.Write(scope)
	paths := slices.Clone(buildFiles)
	for _, name := range script.analysisFiles {
		paths = append(paths, analysisDirectory+"/"+name)
	}
	snapshot := &exercisePlan{image: image, prefix: strings.TrimSuffix(options.Name, job.ID),
		labels: options.Config.Labels, host: *options.HostConfig, script: script}
	contents := map[string]string{}
	remaining := int64(maxInputBytes)
	for _, path := range paths {
		file := filepath.Join(tests, path)
		info, err := os.Lstat(file)
		if err != nil {
			return nil, err
		}
		if !info.Mode().IsRegular() || info.Size() > remaining {
			return nil, fmt.Errorf("unsupported build file %s", path)
		}
		content, err := os.ReadFile(file)
		if err != nil {
			return nil, err
		}
		remaining -= int64(len(content))
		pathHash, contentHash := sha256.Sum256([]byte(path)), sha256.Sum256(content)
		digest.Write(pathHash[:])
		digest.Write(contentHash[:])
		snapshot.files = append(snapshot.files, buildFile{path, content})
		contents[path] = string(content)
	}
	snapshot.key = hex.EncodeToString(digest.Sum(nil))

	build := contents["build.gradle"]
	for _, required := range []string{
		"io.freefair.aspectj.post-compile-weaving", "de.tum.cit.ase:ares:", "AresReservedPackages.gradle",
	} {
		if !strings.Contains(build, required) {
			return nil, fmt.Errorf("build.gradle does not contain %s", required)
		}
	}
	check := contents[reservedPackages]
	if !strings.Contains(check, "tasks.register('verifyAresReservedPackagesV2')") {
		return nil, errors.New("unknown version of the reserved package check")
	}
	if containsAny(build, customLogic, changingValue) ||
		containsAny(contents["settings.gradle"], customLogic, changingValue) {
		return nil, errors.New("custom logic in a build file")
	}
	// The check itself needs an exception and an action of a task, which count as custom
	// logic in the other files.
	if containsAny(check, changingValue) {
		return nil, errors.New("changing value in the reserved package check")
	}
	match := distribution.FindStringSubmatch(contents[wrapperProperties])
	if match == nil || strings.Count(contents[wrapperProperties], "distributionUrl") != 1 {
		return nil, errors.New("unsupported Gradle distribution")
	}
	snapshot.version = match[1]
	snapshot.sourceDirectory = "assignment/src"
	if strings.Contains(build, "assignment/core/src") {
		snapshot.sourceDirectory = "assignment/core/src"
	}
	return snapshot, nil
}

// containsAny searches a build file line by line. Lines that are only a comment do not
// count.
func containsAny(script string, patterns ...*regexp.Regexp) bool {
	isLineBreak := func(char rune) bool { return char == '\n' || char == '\r' }
	for _, line := range strings.FieldsFunc(script, isLineBreak) {
		if strings.HasPrefix(strings.TrimSpace(line), "//") {
			continue
		}
		line = standardApply.ReplaceAllString(line, "")
		for _, pattern := range patterns {
			if pattern.MatchString(line) {
				return true
			}
		}
	}
	return false
}

// checkLayout refuses a test repository with links or with files that can change the
// build and are not in the key.
func checkLayout(tests string) error {
	entries, err := os.ReadDir(tests)
	if err != nil {
		return err
	}
	for _, entry := range entries {
		name := entry.Name()
		script := strings.HasSuffix(name, ".gradle") || strings.HasSuffix(name, ".gradle.kts")
		if slices.Contains(unsupportedFiles, name) || script && !slices.Contains(buildFiles, name) ||
			name == analysisDirectory && !entry.IsDir() {
			return fmt.Errorf("unsupported build input %s", name)
		}
	}
	check := func(path string, entry fs.DirEntry, err error) error {
		if err != nil || entry.IsDir() {
			return err
		}
		name, err := filepath.Rel(tests, path)
		if err == nil && (!entry.Type().IsRegular() || !slices.Contains(buildFiles, name)) {
			err = fmt.Errorf("unsupported build input %s", name)
		}
		return err
	}
	return filepath.WalkDir(filepath.Join(tests, "gradle"), check)
}

// hasPlainEnvironment tells whether the image runs as root and leaves the options of
// Gradle and Java to the build.
func hasPlainEnvironment(user string, environment []string) bool {
	options := []string{"JAVA_OPTS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"}
	return cmp.Or(user, "root") == "root" && !slices.ContainsFunc(environment, func(entry string) bool {
		name, _, _ := strings.Cut(entry, "=")
		return strings.HasPrefix(name, "GRADLE_") || slices.Contains(options, name)
	})
}
