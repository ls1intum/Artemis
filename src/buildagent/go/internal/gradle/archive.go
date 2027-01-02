package gradle

import (
	"archive/tar"
	"bytes"
	"errors"
	"fmt"
	"io"
	"path"
	"strings"
	"time"
)

const (
	maxArchiveBytes = 128 << 20
	maxArchiveFiles = 16384

	stagingDirectory = "/tmp/artemis-gradle-state"
	projectDirectory = "var/tmp/testing-dir/"
	gradleCaches     = "root/.gradle/caches/"
	projectCache     = projectDirectory + ".gradle/configuration-cache/"
)

// compileInit changes how Gradle calls the compilers in a script with a single phase.
// Such a script always starts with clean, so Gradle can never use the data of an
// incremental compilation. The JDK writes a class archive for the short-lived AspectJ
// compiler while the agent prepares the exercise. Only this compiler reads it. The
// aspect path and the JVM that runs the tests stay the same.
const compileInit = `allprojects { project ->
    project.plugins.withId('io.freefair.aspectj.post-compile-weaving') {
        project.afterEvaluate {
            project.tasks.withType(JavaCompile).configureEach { task ->
                task.options.incremental = false
                def ajc = task.extensions.findByName('ajc')
                if (ajc != null && ajc.enabled && !ajc.options.forkOptions.jvmArgs) {
                    ajc.options.forkOptions.jvmArgs = ['-XX:TieredStopAtLevel=1', '-XX:+UseSerialGC',
                            '-XX:SharedArchiveFile=/root/.gradle/caches/%s/localci/ajc.jsa', '-XX:+AutoCreateSharedArchive']
                }
            }
        }
    }
}
`

// addFile writes a file that the agent itself provides.
func addFile(archive *tar.Writer, name string, mode int64, content []byte) error {
	if err := archive.WriteHeader(&tar.Header{Name: name, Mode: mode, Size: int64(len(content))}); err != nil {
		return err
	}
	_, err := archive.Write(content)
	return err
}

// addCompileInit writes the init script for a single phase. It always comes from the
// agent and never from a container.
func addCompileInit(archive *tar.Writer, version string) error {
	content := fmt.Appendf(nil, compileInit, version)
	return addFile(archive, "root/.gradle/init.d/artemis-compile.gradle", 0644, content)
}

// probeProject builds the small project that stands in for a submission: the build files
// of the exercise, an empty class and an empty test.
func probeProject(plan *exercisePlan, current stage) ([]byte, error) {
	var content bytes.Buffer
	archive := tar.NewWriter(&content)
	if current == seed && plan.script.singlePhase() {
		if err := addCompileInit(archive, plan.version); err != nil {
			return nil, err
		}
	}
	files := append([]buildFile{
		{plan.sourceDirectory + "/GradleProbe.java", []byte("class GradleProbe {}\n")},
		{"test/GradleProbeTest.java",
			[]byte("class GradleProbeTest { @org.junit.jupiter.api.Test void probe() {} }\n")},
	}, plan.files...)
	for _, file := range files {
		mode := int64(0644)
		if file.path == "gradlew" {
			mode = 0755
		}
		if err := addFile(archive, projectDirectory+file.path, mode, file.content); err != nil {
			return nil, err
		}
	}
	err := archive.Close()
	return content.Bytes(), err
}

// copyState streams the files of the seed container into an archive for later
// containers. The agent never unpacks them. It writes every header itself, so that
// links, owners, extended attributes and special permissions are lost, and it refuses
// every path outside the caches of Gradle.
func copyState(output io.Writer, input io.Reader, plan *exercisePlan) error {
	source, archive := tar.NewReader(input), tar.NewWriter(output)
	seen := map[string]bool{}
	remaining := int64(maxArchiveBytes)
	hasConfiguration := false
	for count := 0; ; count++ {
		header, err := source.Next()
		if err == io.EOF {
			break
		}
		if err != nil {
			return err
		}
		if count >= maxArchiveFiles {
			return errors.New("too many files in the Gradle state")
		}
		if header.Typeflag == tar.TypeDir {
			continue
		}
		name, inside := strings.CutPrefix(header.Name, path.Base(stagingDirectory)+"/")
		if !inside || header.Typeflag != tar.TypeReg || seen[name] || !allowedPath(name, plan.version) {
			return fmt.Errorf("unexpected entry %q in the Gradle state", header.Name)
		}
		if header.Size > remaining {
			return errors.New("the Gradle state is too large")
		}
		seen[name] = true
		remaining -= header.Size
		if strings.HasPrefix(name, projectCache) && path.Base(name) == "entry.bin" {
			hasConfiguration = true
		}
		clean := &tar.Header{Name: name, Mode: 0600, Size: header.Size,
			ModTime: header.ModTime.Truncate(time.Second)}
		if err = archive.WriteHeader(clean); err != nil {
			return err
		}
		if _, err = io.Copy(archive, source); err != nil {
			return err
		}
	}
	if !hasConfiguration {
		return errors.New("the Gradle state has no configuration cache")
	}
	if plan.script.singlePhase() {
		if err := addCompileInit(archive, plan.version); err != nil {
			return err
		}
	}
	return archive.Close()
}

// allowedPath tells whether a file belongs to the dependencies, script caches or
// configuration cache of this version of Gradle.
func allowedPath(name, version string) bool {
	if name == gradleCaches+version+"/cc-keystore/cc-keystore.lock" {
		// Without this file Gradle creates a new key and discards the configuration cache.
		return true
	}
	if len(name) > 1024 || strings.Contains(name, "\\") || strings.HasSuffix(name, ".lock") ||
		path.Clean(name) != name {
		return false
	}
	for _, prefix := range []string{
		projectCache, gradleCaches + version + "/", gradleCaches + "modules-2/", gradleCaches + "jars-",
	} {
		if strings.HasPrefix(name, prefix) {
			return true
		}
	}
	return false
}
