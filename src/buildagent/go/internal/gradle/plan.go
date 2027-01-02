package gradle

import (
	"cmp"
	"crypto/sha256"
	_ "embed"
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

// Both generations of the split templates run the same tasks. The grading
// container keeps the original script, including its JVM options and EXIT trap.
var (
	split             = launcher{phases: []string{"clean compileJava compileTestJava", "test"}}
	splitWithAnalysis = launcher{
		phases:        []string{"clean compileJava compileTestJava", "test", "check -x test"},
		analysisFiles: []string{"checkstyle-configuration.xml", "pmd-configuration.xml", "spotbugs-exclusions.xml"},
	}
)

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
	// Split phases before the templates added JAVA_TOOL_OPTIONS in #14873.
	"55222f0c0870c68626919b313d9648f03528e79ddf8366d062b15bdb4fe48803": split,
	"6d8d1e86a8e52b51cadb23d0c2ec5785872b7542109ce1f481ba2601107cd3f9": splitWithAnalysis,
	// The current templates in src/main/resources/templates/phases/java.
	"432d45d2f580fd5ef4cd39e4fdd3bf06c68d4dfb7decd03dba9e48d1d9258dcc": split,
	"ce3bb2778ef287fa97d78fb64d97b279b9bb16becb4e9b638ec24c5e369b9bce": splitWithAnalysis,
}

// singlePhase tells whether the script calls Gradle only once.
func (script launcher) singlePhase() bool { return len(script.phases) == 1 }

// Only exact split-phase scripts can also carry the core's prewarming header.
// The marker never authorizes other commands.
func findLauncher(script string) (launcher, bool) {
	const shebang = "#!/usr/bin/env bash\n"
	body, marked := strings.CutPrefix(script, shebang+"# Artemis: use prewarmed Gradle\n")
	if marked {
		script = shebang + body
	}
	fingerprint := sha256.Sum256([]byte(script))
	found, ok := launchers[hex.EncodeToString(fingerprint[:])]
	return found, ok && (!marked || !found.singlePhase())
}

var (
	javaImage = regexp.MustCompile(`^ls1tum/artemis-maven-template:java25-[0-9]+$`)
	// Each key hashes the concatenated SHA-256 digests of the launcher, JAR and
	// properties, in buildFiles order. Only add complete, reviewed Artemis wrappers.
	wrappers = map[string]string{
		"054c9305bae69fd3dec421411e10660c87ede965e7624a82593ec1d6e49715ec": "9.9.4",
		"5769e942ffc5688e35c5c0f9738fe23e1dcc3efae891aa147cfe56f4355fb9ec": "9.9.2",
		"8efd31459b57e62278b37f3e418fb3f4b1cea0877215b5b81982e425f4acb068": "9.8.0",
	}

	// plainText and dependency are the only lines that may differ from the known ones. The
	// text has no $, so it is constant. The left side is a name of the build file or a
	// property. Other calls are not possible, because evaluate 'file' would run a script.
	plainText = regexp.MustCompile(`^(?:(?:name|url) |(?:def |rootProject\.)?\w+ = )` +
		`(?:'[\w .:/-]*'|"[\w .:/-]*")$`)
	dependency = regexp.MustCompile(`^(?:implementation|compileOnly|runtimeOnly|testImplementation|` +
		`testCompileOnly|testRuntimeOnly|mockitoAgent) (?:'[\w.-]+:[\w.-]+:[0-9][\w.-]*'|` +
		`"[\w.-]+:[\w.-]+:(?:[0-9][\w.-]*|\$\{\w+Version\})")$`)
	// changingVersion finds versions that can mean another file tomorrow. The ones with a
	// plus or a range do not match the patterns above.
	changingVersion = regexp.MustCompile(`SNAPSHOT|latest\.`)
	secureAddress   = regexp.MustCompile(`^url (?:= )?['"]https://`)

	// reservedPackageChecks holds the known versions of reservedPackages by the SHA-256 of
	// their statements. This file has real code, so the order of its lines matters.
	reservedPackageChecks = []string{
		"384244ffbdf550224c4d3303a02589b185171103b4a8ab6c735192aff49a39c7", // the template
		// from existing exercises, see testdata
		"9d0801424ac4c2c33ad8f6347fbcc8ca7f8d4de23342fdc5bfb92307f2ce9d5c",
		"beaf8ff3b965e4d062e7848315af5612c1a22874e25e5e8afc7c138078a26312",
	}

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
	wrapper := sha256.New()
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
		switch path {
		case "gradlew", "gradle/wrapper/gradle-wrapper.jar", wrapperProperties:
			wrapper.Write(contentHash[:])
		}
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
	for _, name := range []string{"build.gradle", "settings.gradle"} {
		if number := findUnknownLine(contents[name]); number > 0 {
			return nil, fmt.Errorf("unknown line %d in %s", number, name)
		}
	}
	code := slices.DeleteFunc(statements(contents[reservedPackages]), func(line string) bool { return line == "" })
	check := sha256.Sum256([]byte(strings.Join(code, "\n")))
	if !slices.Contains(reservedPackageChecks, hex.EncodeToString(check[:])) {
		return nil, errors.New("unknown version of the reserved package check")
	}
	snapshot.version = wrappers[hex.EncodeToString(wrapper.Sum(nil))]
	if snapshot.version == "" {
		return nil, errors.New("unknown Gradle wrapper")
	}
	snapshot.sourceDirectory = "assignment/src"
	if strings.Contains(build, "assignment/core/src") {
		snapshot.sourceDirectory = "assignment/core/src"
	}
	return snapshot, nil
}

// A file in place of the source directory can make configuration and
// execution fail differently. Check only the directory type, never read
// submission content into a plan.
func (plan *exercisePlan) hasSourceDirectory(assignment string) bool {
	for _, part := range strings.Split(strings.TrimPrefix(plan.sourceDirectory, "assignment/"), "/") {
		assignment = filepath.Join(assignment, part)
		info, err := os.Lstat(assignment)
		if err != nil || !info.IsDir() {
			return false
		}
	}
	return true
}

// knownLinesFile lists the lines that a build file may contain besides the two patterns.
//
// Gradle keeps every decision of a build file in the prepared state, and it skips
// everything else that the file did, such as copying a file. So a line may only declare
// something. No line in the list reads the time, the environment, the network or a file
// while Gradle configures the project, so no combination can decide anything by them. The
// only condition compares the name of a dependency. No line opens a comment or a text that
// the next line continues.
//
// A test fails when the template has a new line. Check this line for the rules above and
// add it. Keep the old lines for the exercises that have them.
//
//go:embed known-lines.txt
var knownLinesFile string

var knownLines = statements(knownLinesFile)

// statements returns the lines of a build file without additional spaces. Comments become
// empty lines, so that the position of a line is its number. For Gradle a carriage return
// ends a line and a comment too.
func statements(script string) []string {
	lines := strings.Split(strings.NewReplacer("\r\n", "\n", "\r", "\n").Replace(script), "\n")
	for i, line := range lines {
		lines[i] = strings.Join(strings.Fields(line), " ")
		if strings.HasPrefix(lines[i], "//") {
			lines[i] = ""
		}
	}
	return lines
}

// findUnknownLine returns the number of the first line that the agent cannot judge, or 0.
// The text of the line can be secret, for example an address with a token, so nobody may
// log it.
func findUnknownLine(script string) int {
	for i, line := range statements(script) {
		harmless := line == "" || (plainText.MatchString(line) || dependency.MatchString(line)) && !changingVersion.MatchString(line)
		if strings.HasPrefix(line, "url ") && !secureAddress.MatchString(line) {
			harmless = false // a directory, maybe one of the submission
		}
		if !harmless && !slices.Contains(knownLines, line) {
			return i + 1
		}
	}
	return 0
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
