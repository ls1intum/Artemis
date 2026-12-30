package gradle

import (
	"bytes"
	"context"
	"crypto/rand"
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

// prepare creates the state in one container, proves it in a second one and returns the
// file with the archive and its size. The files of the first container come from code of
// the exercise. So a panic only fails this preparation, like a panic in a build, and the
// containers and the archive are removed as after any other failure.
func (cache *Cache) prepare(ctx context.Context, plan *exercisePlan) (archive string, size int64, err error) {
	file, err := os.CreateTemp(cache.settings.Directory, "gradle-*.tar")
	if err != nil {
		return "", 0, err
	}
	defer func() {
		if reason := recover(); reason != nil {
			slog.Error("Gradle preparation panicked", "panic", reason, "stack", string(debug.Stack()))
			err = fmt.Errorf("panic: %v", reason)
		}
		file.Close()
		if err != nil {
			os.Remove(file.Name())
			archive, size = "", 0
		}
	}()
	if err = cache.runProbe(ctx, plan, seed, file); err == nil {
		err = cache.runProbe(ctx, plan, verify, file)
	}
	if err == nil {
		size, err = file.Seek(0, io.SeekEnd)
	}
	return file.Name(), size, err
}

// runProbe runs the probe script in a new container and removes the container in any
// case. A seed run writes the archive, a verify run reads it.
func (cache *Cache) runProbe(ctx context.Context, plan *exercisePlan, current stage, archive *os.File) error {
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
		if err = cache.upload(ctx, id, archive.Name()); err != nil {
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
func (cache *Cache) upload(ctx context.Context, id, archive string) error {
	file, err := os.Open(archive)
	if err != nil {
		return err
	}
	defer file.Close()
	// The client must not see the file itself, because it would close it.
	options := client.CopyToContainerOptions{DestinationPath: "/", Content: io.NopCloser(file)}
	_, err = cache.settings.Docker.CopyToContainer(ctx, id, options)
	return err
}
