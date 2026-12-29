package gradle

import (
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"testing"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// resources are the templates of Artemis in the same repository.
const resources = "../../../../main/resources/templates/"

// GeneratedScript reads a script that LocalCIBuildConfigurationService generated from a
// template.
func GeneratedScript(t *testing.T, name string) string {
	t.Helper()
	content, err := os.ReadFile("testdata/" + name + ".sh")
	if err != nil {
		t.Fatal(err)
	}
	return string(content)
}

// CopyTestTemplate writes the current test repository of a plain Gradle exercise as
// Artemis creates it, without the tests.
func CopyTestTemplate(t *testing.T, directory string, analysis bool) {
	t.Helper()
	if err := os.CopyFS(directory, os.DirFS(resources+"java/test/gradle/projectTemplate")); err != nil {
		t.Fatal(err)
	}
	for _, name := range []string{"build.gradle", "settings.gradle", "SecurityPolicy.yaml"} {
		content := readFile(t, directory, name)
		for section, keep := range map[string]bool{
			"static-code-analysis": analysis, "non-sequential": true, "sequential": false,
			"maven-central-mirror": false,
		} {
			block := regexp.MustCompile(`(?ms)^[^\n]*%` + section + `-start%[^\n]*\n(.*?)^[^\n]*%` + section + `-stop%[^\n]*\n`)
			replacement := ""
			if keep {
				replacement = "$1"
			}
			content = block.ReplaceAllString(content, replacement)
		}
		content = strings.NewReplacer("${studentWorkingDirectoryNoSlash}", "assignment/src", "${packageName}", "de.example").Replace(content)
		writeFile(t, directory, name, content)
	}
	if analysis {
		if err := os.CopyFS(filepath.Join(directory, analysisDirectory), os.DirFS(resources+"java/test/"+analysisDirectory)); err != nil {
			t.Fatal(err)
		}
	}
}

// readFile returns the content of a file as text.
func readFile(t *testing.T, directory, name string) string {
	t.Helper()
	content, err := os.ReadFile(filepath.Join(directory, name))
	if err != nil {
		t.Fatal(err)
	}
	return string(content)
}

// writeFile creates or replaces a file and its directories.
func writeFile(t *testing.T, directory, name, content string) {
	t.Helper()
	file := filepath.Join(directory, name)
	if err := os.MkdirAll(filepath.Dir(file), 0700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(file, []byte(content), 0600); err != nil {
		t.Fatal(err)
	}
}

// currentGradleVersion reads the version of Gradle in the template.
func currentGradleVersion(t *testing.T) string {
	t.Helper()
	properties := readFile(t, resources+"java/test/gradle/projectTemplate", wrapperProperties)
	match := regexp.MustCompile(`gradle-([0-9.]+)-bin`).FindStringSubmatch(properties)
	if match == nil {
		t.Fatal("the template has no version of Gradle")
	}
	return match[1]
}

// exampleJob returns a job with the given script and the container options that the
// runner creates for it.
func exampleJob(t *testing.T, script string) (model.Job, client.ContainerCreateOptions) {
	job := model.Job{ID: "job-1", CourseID: 1, ExerciseID: 2, BuildConfig: model.BuildConfig{
		BuildScript: GeneratedScript(t, script), DockerImage: "ls1tum/artemis-maven-template:java25-9",
		ProgrammingLanguage: "JAVA", ProjectType: "PLAIN_GRADLE", ScaEnabled: strings.HasSuffix(script, "analysis")}}
	return job, client.ContainerCreateOptions{
		Name: "agent-job-1",
		Config: &container.Config{Image: job.BuildConfig.DockerImage,
			Env: []string{"SCRIPT=" + job.BuildConfig.BuildScript}, Cmd: []string{"wait"},
			Labels: map[string]string{"agent": "one"}},
		HostConfig: &container.HostConfig{NetworkMode: "builds", AutoRemove: true,
			Resources: container.Resources{Memory: 2 << 30, PidsLimit: new(int64(1000))}},
	}
}

// The agent knows exactly the four scripts that Artemis generates. A single other
// character makes a script unknown.
func TestGeneratedScripts(t *testing.T) {
	t.Parallel()
	for name, phases := range map[string][]string{
		"legacy":            {"clean test"},
		"legacy-analysis":   {"clean test checkstyleMain pmdMain --continue"},
		"standard":          {"clean compileJava compileTestJava", "test"},
		"standard-analysis": {"clean compileJava compileTestJava", "test", "check -x test"},
	} {
		script := GeneratedScript(t, name)
		found, ok := findLauncher(script)
		if !ok || !slices.Equal(found.phases, phases) ||
			found.singlePhase() != strings.HasPrefix(name, "legacy") ||
			(len(found.analysisFiles) > 0) != strings.HasSuffix(name, "analysis") {
			t.Errorf("%s: unexpected launcher %+v", name, found)
		}
		for _, changed := range []string{script + "\necho extra", strings.Replace(script, "./gradlew clean", "./gradlew otherTask clean", 1), ""} {
			if _, ok = findLauncher(changed); ok {
				t.Errorf("%s: accepted a changed script", name)
			}
		}
	}
}

// TestScriptsMatchCurrentTemplates compares the scripts with the build phases in the
// templates. If it fails, Artemis generates other scripts than the ones in testdata, and
// the agent does not prepare new exercises any more. Add the new script and its
// fingerprint.
func TestScriptsMatchCurrentTemplates(t *testing.T) {
	t.Parallel()
	for file, script := range map[string]string{"plain_gradle.yaml": "standard", "plain_gradle_static.yaml": "standard-analysis"} {
		generated := GeneratedScript(t, script)
		functions := 0
		for line := range strings.Lines(readFile(t, resources+"phases/java", file)) {
			expected := "\n" + line // a line of a script has two spaces more than the block in the template, in both files
			if name, ok := strings.CutPrefix(line, "- name: "); ok {
				functions++
				expected = "\n" + strings.TrimSpace(name) + " () {\n"
			} else if !strings.HasPrefix(line, "    chmod") && !strings.HasPrefix(line, "    JAVA_TOOL_OPTIONS") {
				if !regexp.MustCompile(`^(  script: \|-|  forceRun: true|  resultPaths:|    - .*)\n?$`).MatchString(line) {
					t.Errorf("unknown line in %s: %s", file, line)
				}
				continue
			} else {
				expected = "\n" + strings.TrimPrefix(line, "  ")
			}
			if !strings.Contains(generated, expected) {
				t.Errorf("%s.sh does not contain the current line %q", script, expected)
			}
		}
		if launcher, _ := findLauncher(generated); functions != len(launcher.phases) {
			t.Errorf("%s has %d phases", file, functions)
		}
	}
}

// The build files with all optional sections at once stand for every variant of the
// template, because the search looks at single lines.
func TestCurrentBuildFilesAreAccepted(t *testing.T) {
	t.Parallel()
	template := resources + "java/test/gradle/projectTemplate"
	for _, name := range []string{"build.gradle", "settings.gradle"} {
		if containsAny(readFile(t, template, name), customLogic, changingValue) {
			t.Errorf("the current %s of the template is refused", name)
		}
	}
	for _, line := range []string{
		"implementation 'org.json:json:20260814'",
		"testImplementation 'org.mockito:mockito-core:5.24.0'",
		"    timestampedReports = false",
		"'--add-opens', 'java.base/java.util=ALL-UNNAMED', 'java.base/java.net=ALL-UNNAMED',",
		"        url = uri('https://example.org/releases')",
	} {
		if containsAny(line, customLogic, changingValue) {
			t.Errorf("refused %q", line)
		}
	}
}

// Existing exercises have other copies of the reserved package check than the template. The
// two in testdata come from real exercises, some of them without the final line break.
func TestCopiesOfReservedPackageCheckAreAccepted(t *testing.T) {
	t.Parallel()
	contents := map[string]string{
		"template": readFile(t, resources+"java/test/gradle/projectTemplate", reservedPackages)}
	for _, name := range []string{"long", "short"} {
		content := readFile(t, "testdata", "reserved-packages-"+name+".gradle")
		contents[name] = content
		contents[name+" without line break"] = strings.TrimSuffix(content, "\n")
	}
	keys := map[string]bool{}
	for name, content := range contents {
		if !strings.Contains(content, "new GradleException") {
			t.Errorf("%s: the sample does not throw an exception", name)
		}
		tests := t.TempDir()
		CopyTestTemplate(t, tests, false)
		writeFile(t, tests, reservedPackages, content)
		job, options := exampleJob(t, "standard")
		plan, err := takeSnapshot(job, options, "image", tests)
		if err != nil {
			t.Errorf("%s: %v", name, err)
			continue
		}
		keys[plan.key] = true
	}
	if len(keys) != len(contents) {
		t.Errorf("%d contents have %d keys", len(contents), len(keys))
	}
}

// A decision that depends on the time, on chance or on the network must never come from
// the configuration cache.
func TestChangingValuesAreRefused(t *testing.T) {
	t.Parallel()
	for kind, lines := range map[string][]string{
		"time": {
			"if (Date.parse('yyyy-MM-dd', '2026-12-31').before(today)) { exclude '**/Hidden*' }",
			"def open = java.time.Instant.now().isBefore(deadline)",
			"import static java.time.LocalDate.now as today",
			"def hour = Calendar.instance.get(Calendar.HOUR)",
			"def start = Clock.systemUTC().millis()",
			"def changed = file('build.gradle').lastModified()",
			"def changed = Files.getLastModifiedTime(path)",
			"def start = ManagementFactory.runtimeMXBean.startTime",
			"def start = ProcessHandle.current().info()",
			`def deadline = java.time.Instant.parse("2030-01-01T00:00:00Z")
test {
    if (GregorianCalendar.getInstance().toInstant().isBefore(deadline)) {
        exclude "**/Hidden*"
    }
}`,
			"def start = java.text.DateFormat.getInstance().calendar.time",
			"def today = use(groovy.time.TimeCategory) { 0.days.ago }",
			"def today = java.time.InstantSource.system().instant()",
		},
		"random value": {
			"def seed = Math.random()", "def seed = ThreadLocalRandom.current().nextInt()",
			"def id = UUID.randomUUID()", "Collections.shuffle(tests)", "tests.shuffled().first()",
		},
		"new object": {"if (new Date() > deadline) { exclude '**/Hidden*' }", "def seed = new Foo()"},
		"network": {"def text = 'https://example.org'.toURL().text",
			"URL address = ['https://example.org']",
			"InetAddress.localHost", "HttpClient.newHttpClient()",
			"resources.text.fromUri('https://example.org')",
			"ant.get(src: 'https://example.org')", "Socket socket = ['host', 80]",
			"NetworkInterface.networkInterfaces", "Inet4Address.localHost",
			"java.nio.channels.SocketChannel.open(address)",
			"javax.net.SocketFactory.default.createSocket('host', 80)",
			"project.getAnt().get(src: 'https://example.org')",
			"createAntBuilder().get(src: 'https://example.org')",
		},
		"own program": {"'date'.execute().text", "providers.exec { args 'date' }", "evaluate(file('other.txt'))"},
	} {
		for _, line := range lines {
			if !containsAny("plugins { id 'java' }\n"+line+"\n", customLogic, changingValue) {
				t.Errorf("accepted %s: %s", kind, line)
			}
		}
	}
}

// Gradle 9.8 and 9.9 keep a decision that uses one of these calls, even if the submission
// has other files than the preparation.
func TestUnnoticedLooksAtFilesAreRefused(t *testing.T) {
	t.Parallel()
	for _, look := range []string{
		"sourceSets.main.java.isEmpty()",
		"sourceSets.main.java.empty",
		"sourceSets.main.java.visit { number++ }",
		"sourceSets.main.java.contains(sort)",
		"layout.projectDirectory.dir('assignment/src').asFileTree.files.size()",
		"files('assignment/src').getAsFileTree().files.size()",
		"file('assignment/src/Sort.java').canRead()",
		"file('assignment/src/Sort.java').canWrite()",
		"file('assignment/src').canExecute()",
		"file('assignment/src/Sort.java').file",
		"file('assignment/src/sort').directory ? 1 : 2",
		"file('assignment/src').eachFileRecurse { number++ }",
		"file('assignment/src').eachDirRecurse { number++ }",
		"file('assignment/src').traverse { number++ }",
		"file('assignment/src').directorySize()",
		"java.nio.file.Files.walk(directory).count()",
		"file('assignment/src').toPath().toRealPath()",
		"resources.text.fromFile('assignment/src/Sort.java').asString()",
		"file('assignment/src/sort').toURI()",
	} {
		if !containsAny("plugins { id 'java' }\ndef found = "+look+"\n", customLogic) {
			t.Errorf("accepted %s", look)
		}
	}
	for _, noticed := range []string{
		"file('assignment/src/Sort.java').exists()", "file('assignment/src/Sort.java').isFile()",
		"fileTree('assignment/src').files.size()", "sourceSets.main.java.files.size()",
		"layout.projectDirectory.file('assignment/src/Sort.java')",
	} {
		if containsAny("def found = "+noticed+"\n", customLogic, changingValue) {
			t.Errorf("refused %s", noticed)
		}
	}
}

// The current test repository of Artemis can be prepared with every script, and each
// stage gets its own options.
func TestSnapshotOfCurrentTemplate(t *testing.T) {
	t.Parallel()
	version := currentGradleVersion(t)
	for script, files := range map[string]int{"legacy": 6, "standard": 6, "legacy-analysis": 8, "standard-analysis": 9} {
		job, options := exampleJob(t, script)
		if !supported(job.BuildConfig, options.Config.Image) {
			t.Fatalf("%s is not supported", script)
		}
		tests := t.TempDir()
		CopyTestTemplate(t, tests, job.BuildConfig.ScaEnabled)
		plan, err := takeSnapshot(job, options, "sha256:one", tests)
		if err != nil {
			t.Fatalf("%s: %v", script, err)
		}
		if plan.version != version || plan.sourceDirectory != "assignment/src" || len(plan.files) != files ||
			plan.prefix != "agent-" || plan.image != "sha256:one" {
			t.Errorf("%s: unexpected plan with version %s, %d files and prefix %s", script, plan.version, len(plan.files), plan.prefix)
		}
		for _, current := range []stage{seed, verify, grading} {
			environment := plan.environment(current)
			for part, want := range map[string]bool{
				"GRADLE_OPTS=": true, "-Dorg.gradle.caching=false": true, "JAVA_TOOL_OPTIONS": false,
				"configuration-cache.read-only=true": current != seed,
				"-Dorg.gradle.daemon=false":          plan.script.singlePhase(), "-javaagent:/root/.gradle/caches/" + version: plan.script.singlePhase(),
				"-Dorg.gradle.daemon=true": !plan.script.singlePhase(),
			} {
				if strings.Contains(environment, part) != want {
					t.Errorf("%s, stage %d: %s in %s", script, current, part, environment)
				}
			}
		}
	}
}

// Everything that can change the result of the preparation changes the key, and nothing
// else does.
func TestKeyCoversTheExerciseAndItsBuildFiles(t *testing.T) {
	t.Parallel()
	tests := t.TempDir()
	CopyTestTemplate(t, tests, true)
	job, options := exampleJob(t, "standard-analysis")
	key := func(image string) string {
		plan, err := takeSnapshot(job, options, image, tests)
		if err != nil {
			t.Fatal(err)
		}
		return plan.key
	}
	first := key("sha256:one")
	// Another submission and hidden test do not matter. New pointers to equal limits do not
	// matter either.
	writeFile(t, tests, "test/ExampleTest.java", "hidden test")
	job.ID, options.Name, options.HostConfig.PidsLimit = "job-2", "agent-job-2", new(int64(1000))
	if key("sha256:one") != first {
		t.Error("the key depends on the job or the tests")
	}
	keys := map[string]bool{first: true}
	expectNew := func(what, changed string) {
		if keys[changed] {
			t.Errorf("the key does not cover %s", what)
		}
		keys[changed] = true
	}
	expectNew("the image", key("sha256:two"))
	job.ExerciseID++
	expectNew("the exercise", key("sha256:one"))
	job.ExerciseID--
	job.CourseID++
	expectNew("the course", key("sha256:one"))
	job.CourseID--
	options.HostConfig.NetworkMode = "other"
	expectNew("the network", key("sha256:one"))
	options.HostConfig.NetworkMode = "builds"
	options.HostConfig.Memory++
	expectNew("the memory", key("sha256:one"))
	options.HostConfig.Memory--
	options.HostConfig.PidsLimit = new(int64(1))
	expectNew("the process limit", key("sha256:one"))
	options.HostConfig.PidsLimit = new(int64(1000))
	plan, err := takeSnapshot(job, options, "sha256:one", tests)
	if err != nil {
		t.Fatal(err)
	}
	for _, file := range plan.files {
		writeFile(t, tests, file.path, string(file.content)+"\n")
		expectNew(file.path, key("sha256:one"))
		writeFile(t, tests, file.path, string(file.content))
	}
	if key("sha256:one") != first {
		t.Error("the key is not stable")
	}
}

// Each setting that differs from the standard leads to a normal build.
func TestUnsupportedJobs(t *testing.T) {
	t.Parallel()
	for name, change := range map[string]func(*model.BuildConfig){
		"own script":   func(config *model.BuildConfig) { config.BuildScript = "./gradlew test" },
		"language":     func(config *model.BuildConfig) { config.ProgrammingLanguage = "KOTLIN" },
		"project type": func(config *model.BuildConfig) { config.ProjectType = "PLAIN_MAVEN" },
		"sequential":   func(config *model.BuildConfig) { config.SequentialTestRunsEnabled = true },
		"environment": func(config *model.BuildConfig) {
			config.DockerRunConfig = &model.DockerRunConfig{Env: []string{"TOKEN=private"}}
		},
		"Java version": func(config *model.BuildConfig) { config.DockerImage = "ls1tum/artemis-maven-template:java21-9" },
		"other registry": func(config *model.BuildConfig) {
			config.DockerImage = "example.org/ls1tum/artemis-maven-template:java25-9"
		},
	} {
		job, _ := exampleJob(t, "standard")
		change(&job.BuildConfig)
		if supported(job.BuildConfig, job.BuildConfig.DockerImage) {
			t.Errorf("accepted a job with another %s", name)
		}
	}
	for environment, want := range map[string]bool{
		"PATH=/bin": true, "JAVA_HOME=/opt": true, "GRADLE_OPTS=-Xmx4g": false,
		"JAVA_TOOL_OPTIONS=": false, "JAVA_OPTS=x": false,
	} {
		if hasPlainEnvironment("", []string{environment}) != want {
			t.Errorf("unexpected decision for an image with %s", environment)
		}
	}
	if !hasPlainEnvironment("root", nil) || hasPlainEnvironment("student", nil) {
		t.Error("only root is supported")
	}
}

// Additional build inputs, own logic and links in the test repository lead to a normal
// build.
func TestUnsupportedTestRepositories(t *testing.T) {
	t.Parallel()
	refuse := func(name string, change func(tests string, job *model.Job)) {
		tests := filepath.Join(t.TempDir(), "tests")
		CopyTestTemplate(t, tests, true)
		job, options := exampleJob(t, "standard-analysis")
		change(tests, &job)
		if _, err := takeSnapshot(job, options, "image", tests); err == nil {
			t.Errorf("accepted %s", name)
		}
	}
	add := func(name, content string) {
		refuse(name+" with "+content, func(tests string, _ *model.Job) { writeFile(t, tests, name, content) })
	}
	for _, name := range []string{".gradle/file", ".gradle", "gradle.properties", "gradle.lockfile", "custom.gradle",
		"init.d", "buildSrc", "build-logic", "settings.gradle.kts",
		"gradle/libs.versions.toml", "gradle/init.gradle", "gradle/wrapper/custom", "assignment"} {
		add(name, "")
	}
	for _, line := range []string{"includeBuild('extra')", "apply from: 'config.gradle'",
		"apply from: 'gradle/AresReservedPackages.gradle'; apply plugin: 'x'", "implementation 'a:b:1.+'",
		"implementation 'a:b:1-SNAPSHOT'", "def opt = System.getenv('OPTION')",
		"def home = providers.environmentVariable('HOME')", "test.doFirst { println 1 }",
		"implementation 'a:b:[1.0,2.0)'", "// comment\rincludeBuild('extra')"} {
		add("settings.gradle", line)
	}
	add("build.gradle", "plugins { id 'java' }")
	add("settings.gradle", "if (new Date() > deadline) { include 'x' }")
	add("settings.gradle", strings.Repeat("\n", maxInputBytes+1))
	check := readFile(t, resources+"java/test/gradle/projectTemplate", reservedPackages)
	add(reservedPackages, "// verifyAresReservedPackagesV2")
	for _, line := range []string{"if (Date.parse('yyyy', '2027').time > 0) { }",
		"def start = System.currentTimeMillis()", "def start = System.nanoTime()", "def seed = Math.random()",
		"def text = 'https://example.org'.toURL().text"} {
		add(reservedPackages, check+line+"\n")
	}
	properties := readFile(t, resources+"java/test/gradle/projectTemplate", wrapperProperties)
	add(wrapperProperties, strings.Replace(properties, "gradle-9.", "gradle-8.", 1))
	add(wrapperProperties, properties+"\ndistributionUrl=https\\://example.org/gradle-9.9.4-bin.zip\n")

	refuse("a missing analysis configuration", func(tests string, _ *model.Job) {
		os.Remove(filepath.Join(tests, analysisDirectory, "pmd-configuration.xml"))
	})
	refuse("a script that does not match the setting", func(_ string, job *model.Job) { job.BuildConfig.ScaEnabled = false })
	for _, name := range []string{"settings.gradle", "gradle", "gradle/wrapper", analysisDirectory} {
		refuse("a link at "+name, func(tests string, _ *model.Job) {
			target := filepath.Join(filepath.Dir(tests), "elsewhere")
			if err := os.Rename(filepath.Join(tests, name), target); err != nil {
				t.Fatal(err)
			}
			if err := os.Symlink(target, filepath.Join(tests, name)); err != nil {
				t.Fatal(err)
			}
		})
	}
}
