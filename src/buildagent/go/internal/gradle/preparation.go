package gradle

import (
	"bytes"
	"context"
	"crypto/rand"
	"crypto/sha256"
	"fmt"
	"io"
	"log/slog"
	"os"
	"runtime/debug"
	"strconv"
	"time"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/client"
)

// stage tells what a container with Gradle state is for.
type stage int

const (
	seed    stage = iota // creates the state
	verify               // proves that the state works in a fresh container without network
	grading              // builds a submission with a copy of the state
)

const (
	startupOptions = "-XX:TieredStopAtLevel=1 -XX:+UseSerialGC"
	virtualMachine = startupOptions + " --add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED" +
		" --add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED" +
		" --enable-native-access=ALL-UNNAMED -Xms128m -Xmx512m -XX:MaxMetaspaceSize=384m"
)

// ConfigureReports runs before Gradle in ordinary, seed, verification and prepared
// containers. Keep verbose output in the build log, out of the size-limited JUnit
// XML. During the separate analysis phase a failed Ares check must not interrupt
// independent report writers. The check still gates every test as usual.
const ConfigureReports = `
mkdir -p /root/.gradle/init.d
cat > /root/.gradle/init.d/artemis-reports.gradle <<'EOF'
allprojects { project ->
    project.tasks.withType(Test).configureEach {
        reports.junitXml.includeSystemOutLog = false
        reports.junitXml.includeSystemErrLog = false
    }
    if (gradle.startParameter.taskNames == ['check'] && gradle.startParameter.excludedTaskNames.contains('test')) {
        project.tasks.configureEach { task ->
            if (task.name == 'verifyAresReservedPackagesV2') {
                task.mustRunAfter(project.tasks.names.findAll { it in ['checkstyleMain', 'pmdMain', 'spotbugsMain'] })
            }
        }
    }
}
EOF
`

// probeScript runs the phases of the exercise and checks that each one did what a build
// needs: Gradle stored or reused its configuration, the empty test ran, the reserved
// packages were checked and the analysis wrote its reports. The arguments are the
// version of Gradle, the stage and the phases of a known launcher. After a seed run it
// collects the new files. The start marker separates them from the files in the image,
// which have several hundred megabytes.
const probeScript = `
set -euo pipefail
cd /var/tmp/testing-dir
[ "$HOME" = /root ] && [ "$(id -u)" = 0 ] || exit 1
test ! -e /root/.gradle/gradle.properties
test ! -e build
` + ConfigureReports + `
version="$1"
mode="$2"
shift 2
if [ "$mode" = seed ]; then
    touch -d '1 second ago' /tmp/gradle-start
    if [ "$#" -eq 1 ]; then
        mkdir -p "/root/.gradle/caches/$version/localci"
        cp /root/.gradle/wrapper/dists/gradle-"$version"-bin/*/gradle-"$version"/lib/agents/gradle-instrumentation-agent-"$version".jar "/root/.gradle/caches/$version/localci/"
    fi
fi
for tasks in "$@"; do
    ./gradlew $tasks >/tmp/gradle-phase.log 2>&1
    if [ "$mode" = seed ]; then
        grep -q '^Configuration cache entry stored' /tmp/gradle-phase.log
    else
        grep -q '^Reusing configuration cache' /tmp/gradle-phase.log
    fi
    case "$tasks" in
        *checkstyleMain*|"check -x test")
            grep -q '^> Task :checkstyleMain$' /tmp/gradle-phase.log
            grep -q '^> Task :pmdMain$' /tmp/gradle-phase.log
            test -s target/checkstyle-result.xml
            test -s target/pmd.xml
            if [ "$tasks" = "check -x test" ]; then
                grep -q '^> Task :spotbugsMain$' /tmp/gradle-phase.log
                test -s target/spotbugsXml.xml
            fi
            ;;
    esac
    cat /tmp/gradle-phase.log >> /tmp/gradle-probe.log
done
grep -q '^> Task :verifyAresReservedPackagesV2$' /tmp/gradle-probe.log
grep -q '^> Task :compileJava$' /tmp/gradle-probe.log
grep -q '^> Task :compileTestJava$' /tmp/gradle-probe.log
grep -q '^> Task :test$' /tmp/gradle-probe.log
grep -q 'tests="1" skipped="0" failures="0" errors="0"' build/test-results/test/TEST-GradleProbeTest.xml
if [ "$#" -eq 1 ]; then
    test -s "/root/.gradle/caches/$version/localci/ajc.jsa"
fi
if [ "$mode" = seed ]; then
    ./gradlew --stop >/dev/null 2>&1
    cd /
    mkdir ` + stagingDirectory + `
    find root/.gradle/caches/"$version" root/.gradle/caches/modules-2 root/.gradle/caches/jars-* var/tmp/testing-dir/.gradle/configuration-cache \
        -type f -newer /tmp/gradle-start ! -name '*.lock' -exec cp --parents -p -t ` + stagingDirectory + ` '{}' +
    # Gradle recreates the keystore if its validity marker is missing. This is a private copy after shutdown.
    cp --parents -p -t ` + stagingDirectory + ` root/.gradle/caches/"$version"/cc-keystore/cc-keystore.lock
fi`

// environment returns the variable with the options of Gradle. Only Gradle reads it.
// JAVA_TOOL_OPTIONS and the JVM that runs the tests stay under the control of the
// exercise.
func (plan *exercisePlan) environment(current stage) string {
	// Several phases share a daemon inside of their container, so that Gradle does not
	// start from scratch for each one. A single phase runs in the JVM of the Gradle client.
	runtime := "-Dorg.gradle.daemon=true"
	if plan.script.singlePhase() {
		runtime = virtualMachine + " -javaagent:/root/.gradle/caches/" + plan.version +
			"/localci/gradle-instrumentation-agent-" + plan.version + ".jar -Dorg.gradle.daemon=false"
	}
	options := "GRADLE_OPTS=" + runtime + " -Dorg.gradle.vfs.watch=false -Dorg.gradle.workers.max=1" +
		" -Dorg.gradle.caching=false -Dorg.gradle.configuration-cache=true" +
		" '-Dorg.gradle.jvmargs=" + virtualMachine + "'"
	if current != seed {
		options += " -Dorg.gradle.configuration-cache.read-only=true -Dorg.gradle.configuration-cache.problems=warn"
	}
	return options
}

// probeOptions describes a container for a preparation. It has the limits of the job,
// but neither its script nor its name. A started container ends by itself if the agent
// goes away. The cleanup of the agent removes a container that never started.
func (plan *exercisePlan) probeOptions(current stage, lifetime time.Duration) client.ContainerCreateOptions {
	host := plan.host
	if current == verify {
		host.NetworkMode = "none"
	}
	return client.ContainerCreateOptions{
		Name: plan.prefix + ContainerName + rand.Text(),
		Config: &container.Config{Image: plan.image, Env: []string{plan.environment(current)}, Labels: plan.labels,
			Entrypoint: []string{""}, Cmd: []string{"sleep", strconv.Itoa(int(lifetime.Seconds()))}},
		HostConfig: &host,
	}
}

// archiveWriter includes the in-progress archive in the budget. Only one
// preparation can run, so no other writer can consume the space it frees.
type archiveWriter struct {
	cache           *Cache
	output          io.Writer
	size, available int64
}

func (w *archiveWriter) Write(data []byte) (int, error) {
	end := w.size + int64(len(data))
	budget := w.cache.settings.MaxBytes
	if end > min(budget, maxArchiveBytes) {
		return 0, fmt.Errorf("Gradle archive exceeds its size limit")
	}
	if end > w.available {
		w.cache.mutex.Lock()
		w.available = budget - w.cache.trim(budget-end)
		w.cache.mutex.Unlock()
		if end > w.available {
			return 0, fmt.Errorf("Gradle archive budget is in use")
		}
	}
	n, err := w.output.Write(data)
	w.size += int64(n)
	return n, err
}

// prepare creates the archive in one container and verifies it in a second.
// A failure, including a panic, must not affect other jobs.
func (cache *Cache) prepare(ctx context.Context, state *preparedState) (err error) {
	var file *os.File
	defer func() {
		if reason := recover(); reason != nil {
			slog.Error("Gradle preparation panicked", "panic", reason, "stack", string(debug.Stack()))
			err = fmt.Errorf("panic: %v", reason)
		}
		if file != nil {
			if closeErr := file.Close(); err == nil {
				err = closeErr
			}
			if err != nil {
				os.Remove(file.Name())
				state.archive, state.size = "", 0
			}
		}
	}()
	if cache.settings.MinFreeBytes > 0 {
		request, cancel := context.WithTimeout(ctx, 5*time.Second)
		defer cancel()
		info, err := cache.settings.Docker.Info(request, client.InfoOptions{})
		if err != nil {
			return err
		}
		state.dockerRoot = info.Info.DockerRootDir
		if state.dockerRoot == "" {
			return fmt.Errorf("unknown Docker data directory")
		}
	}
	if !cache.roomForProbe(state.dockerRoot) {
		return fmt.Errorf("insufficient free space for Gradle preparation")
	}
	file, err = os.CreateTemp(cache.settings.Directory, "gradle-*.tar")
	if err != nil {
		return err
	}
	digest := sha256.New()
	writer := &archiveWriter{cache: cache, output: io.MultiWriter(file, digest)}
	if err = cache.runProbe(ctx, state, seed, writer); err != nil {
		return err
	}
	state.archive, state.size, state.digest = file.Name(), writer.size, digest.Sum(nil)
	if !cache.roomForProbe(state.dockerRoot) {
		return fmt.Errorf("insufficient free space for Gradle verification")
	}
	return cache.runProbe(ctx, state, verify, nil)
}

// runProbe runs the probe script in a new container and removes the container in any
// case. A seed run writes the archive, a verify run reads it.
func (cache *Cache) runProbe(ctx context.Context, prepared *preparedState, current stage, archive io.Writer) error {
	plan := prepared.plan
	ctx, cancel := context.WithTimeout(ctx, cache.lifetime)
	defer cancel()
	if ctx.Err() != nil {
		return ctx.Err()
	}
	docker := cache.settings.Docker
	options := plan.probeOptions(current, cache.lifetime)
	// Docker can create the container although the request is canceled, and then nobody
	// knows its ID. So this short request always runs to its end, and the unique name
	// replaces the ID if the answer is lost.
	request, stop := context.WithTimeout(context.WithoutCancel(ctx), time.Minute)
	defer stop()
	id := options.Name
	defer func() { cache.settings.Remove(id) }()
	created, err := docker.ContainerCreate(request, options)
	if err != nil {
		return err
	}
	id = created.ID
	if current == verify {
		if err = cache.upload(ctx, id, prepared); err != nil {
			return err
		}
	}
	if ctx.Err() != nil {
		return ctx.Err()
	}
	if _, err = docker.ContainerStart(ctx, id, client.ContainerStartOptions{}); err != nil {
		return err
	}
	project, err := probeProject(plan, current)
	if err != nil {
		return err
	}
	upload := client.CopyToContainerOptions{DestinationPath: "/", Content: bytes.NewReader(project)}
	if _, err = docker.CopyToContainer(ctx, id, upload); err != nil {
		return err
	}
	mode := "verify"
	if current == seed {
		mode = "seed"
	}
	command := append([]string{"bash", "-c", probeScript, "prepare", plan.version, mode},
		plan.script.phases...)
	err = cache.settings.Execute(ctx, id, command...)
	if ctx.Err() != nil {
		return ctx.Err() // says more than the closed connection
	}
	if err != nil || current == verify {
		return err
	}
	state, err := docker.CopyFromContainer(ctx, id,
		client.CopyFromContainerOptions{SourcePath: stagingDirectory})
	if err != nil {
		return err
	}
	defer state.Content.Close()
	return copyState(archive, state.Content, plan)
}

// upload streams an archive from the disk into a container that has not started yet.
func (cache *Cache) upload(ctx context.Context, id string, state *preparedState) error {
	file, err := os.Open(state.archive)
	if err != nil {
		return err
	}
	defer file.Close()
	// Check the complete archive on the same descriptor before sending any bytes to Docker.
	info, err := file.Stat()
	if err != nil {
		return err
	}
	if !info.Mode().IsRegular() || info.Size() != state.size {
		return fmt.Errorf("unexpected Gradle archive type or size")
	}
	hash := sha256.New()
	if _, err = io.Copy(hash, io.LimitReader(file, state.size)); err != nil {
		return err
	}
	if !bytes.Equal(hash.Sum(nil), state.digest) {
		return fmt.Errorf("Gradle archive checksum mismatch")
	}
	if _, err = file.Seek(0, io.SeekStart); err != nil {
		return err
	}
	options := client.CopyToContainerOptions{DestinationPath: "/", Content: io.LimitReader(file, state.size)}
	_, err = cache.settings.Docker.CopyToContainer(ctx, id, options)
	return err
}
