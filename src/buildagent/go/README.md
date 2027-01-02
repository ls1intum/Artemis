# Artemis Docker build agent

The Go executable takes jobs from Artemis LocalCI, clones from LocalVC and runs each build in a fresh Docker container. The agent image contains Git, OpenSSH and the Go executable. The exercise image supplies the compiler and test tools.

## Local setup

Run these commands from the Artemis repository root.

```sh
docker build --build-arg GIT_REVISION="$(git rev-parse --short=7 HEAD)" \
    -t artemis-buildagent:go src/buildagent/go
```

Use the image for the standalone agent service. Keep the existing core and its data store. The agent reads environment variables using the names in the Java build agent profile. It does not read Spring YAML. Give each agent its own short name and a writable checkout directory (`ARTEMIS_CHECKEDOUTREPOSPATH`). Before its first job the agent deletes the folder with its short name in there, which holds the checkouts of an interrupted run. The image runs as UID 1337. Add the group that owns the Docker socket to the agent container.

| Setting | Purpose |
| --- | --- |
| `ARTEMIS_CONTINUOUSINTEGRATION_BUILDAGENT_SHORTNAME` | Unique lowercase name using letters, numbers and hyphens |
| `ARTEMIS_VERSIONCONTROL_URL` | LocalVC base URL as seen from the agent, including any installation path. Required to clone over HTTP. The agent then always clones from here, also if the core knows another address. Set it with SSH too, because the agent uses it to report its address and to read the SSH fingerprints of the core |
| `SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT` | Standalone Redis or Valkey endpoint used by the core |
| `SPRING_DATA_REDIS_USERNAME`, `SPRING_DATA_REDIS_PASSWORD`, `SPRING_DATA_REDIS_SSL_ENABLED` | Store authentication and TLS |
| `ARTEMIS_CONTINUOUSINTEGRATION_GRADLEPREWARM_POOLSIZE` | Number of single-use Gradle containers to prepare when idle, capped at the number of build slots. Defaults to `0` (off) |
| `ARTEMIS_CONTINUOUSINTEGRATION_GRADLEPREWARM_IMAGE` | One or more approved local grading images, separated by commas. Use the exact tags or digests of the exercises. An empty or invalid entry disables prewarming |
| `ARTEMIS_CONTINUOUSINTEGRATION_IMAGEARCHITECTURE` | Image architecture, `amd64` by default. Set `arm64` on native ARM systems |
| `ARTEMIS_CONTINUOUSINTEGRATION_SPECIFYCONCURRENTBUILDS`, `ARTEMIS_CONTINUOUSINTEGRATION_CONCURRENTBUILDSIZE` | Set the first to `true` and the second to the number of build slots |
| `ARTEMIS_CONTINUOUSINTEGRATION_CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS` | Comma-separated list of permitted build networks. `none` is always permitted |
| `ARTEMIS_CONTINUOUSINTEGRATION_ALLOWPRIVILEGEESCALATION` | Set to `false` to enable `no-new-privileges` |
| `ARTEMIS_CONTINUOUSINTEGRATION_DOCKERCONNECTIONURI` | Docker endpoint, default `unix:///var/run/docker.sock` |
| `ARTEMIS_CONTINUOUSINTEGRATION_GRADLECACHE_ENABLED` | Set to `true` to try [Gradle preparation](#gradle-preparation) on a staging agent. Defaults to `false` |
| `ARTEMIS_CONTINUOUSINTEGRATION_GRADLECACHE_MAXSIZEMB` | Maximum total size of local Gradle archives in MiB, including the archive being written. Defaults to `512`. Minimum `1` |
| `ARTEMIS_CONTINUOUSINTEGRATION_GRADLECACHE_EXPIRYMINUTES` | Lifetime after successful verification in minutes. Defaults to `60`. Minimum `1` |
| `ARTEMIS_CONTINUOUSINTEGRATION_IMAGECLEANUP_DISKSPACETHRESHOLDMB` | Free space to keep for builds in MiB. Defaults to `2000`. Preparation respects this reserve even when image cleanup is off |

Keep the Docker socket and the data store out of the build containers. Configure the build network on the core and allow the same network on the agents. Give the agent access to the data store and the Git endpoint. Verify the network isolation check in the agent log. When agents share a daemon, give each one its own `ARTEMIS_CONTINUOUSINTEGRATION_BUILDCONTAINERPREFIX`, and never start one prefix with another. The Java agent removes every old container whose name starts with its prefix, so `local-ci-` would also hit `local-ci-go-`.

For a private registry mount the `config.json` of `docker login` to `/home/artemis/.docker/config.json`. As in the Java agent, the credentials have to be in the file. Credential helpers are not supported.

The agent does not start with Spring configuration files, unresolved placeholders, unknown settings under the CI, version control and Redis prefixes, or other spellings of these prefixes that Spring accepts. Remove settings that only the core uses when you reuse an environment file. Indexed Docker flags use pairs such as `ARTEMIS_CONTINUOUSINTEGRATION_BUILD_DEFAULTDOCKERFLAGS_0_FLAG=--memory` and `ARTEMIS_CONTINUOUSINTEGRATION_BUILD_DEFAULTDOCKERFLAGS_0_VALUE=2g`. Each omitted flag retains its profile default. Set all four flags explicitly when replacing a custom Java configuration.

LocalVC supplies a short-lived clone token per job. For SSH set `ARTEMIS_VERSIONCONTROL_BUILDAGENTUSESSH=true`, `ARTEMIS_VERSIONCONTROL_SSHTEMPLATECLONEURL` and `ARTEMIS_VERSIONCONTROL_SSHPRIVATEKEYFOLDERPATH`. Give each process a private key directory. Use `ARTEMIS_VERSIONCONTROL_SSHHOSTKEYVERIFICATION=required` with a core that publishes its fingerprints over HTTPS. The default `if-available` allows a connection with a warning when fingerprints are unavailable.

The agent exposes `/management/health/readiness` on port 8080. Readiness goes down if Docker is unavailable, if Docker cannot start containers or if the agent cannot decode a queued job. An unreadable job stays in the queue. Check the schema and agent version before restarting.

If the container of a job does not start because of an internal error of Docker, the agent starts a small test container. If that fails too, Docker is broken, for example because its disk is full. The agent then returns the job to the queue, up to five times per job, and takes no more jobs. It repeats the test every 30 seconds and continues as soon as it succeeds. The test needs the image of the network isolation check, `busybox:1.37.0` by default. Without this image the job fails, as after any other error. An agent that already waits for Docker keeps waiting until it can pull the image, and logs the reason at every attempt. An agent also pauses itself after ten failed or timed out jobs in a row, which `ARTEMIS_CONTINUOUSINTEGRATION_PAUSEAFTERCONSECUTIVEFAILEDJOBS` changes. Repeated timeouts of the same student or team in an exercise count once. An administrator then has to resume it.

Use a restart policy such as `restart: on-failure`. After a short outage of the data store the agent reconnects and then hands over its finished builds. It drops a result if the job is no longer registered and the core has not canceled it, because the core then builds the job again. This also happens to a canceled job if its cancellation is lost during the outage. It exits if the connection breaks while it writes a result, because the result may or may not have arrived. The core then recovers the unfinished work. Send SIGTERM with enough time for the configured pause grace period and container cleanup. A paused agent returns interrupted jobs to the queue after the grace period.

## Gradle preparation

Preparation is experimental and off by default. It saves repeated Gradle setup for submissions to the same exercise. Before enabling it for grading, compare individual test messages and static analysis findings on a staging agent, including large reports and submissions rejected by Ares. See [the rollout criteria](https://github.com/ls1intum/Artemis/issues/15466). To turn it off, set `ARTEMIS_CONTINUOUSINTEGRATION_GRADLECACHE_ENABLED=false` and restart the agent.

An **exercise archive** is a local tar file containing Gradle configuration, compiled build scripts and dependencies for one exercise. Each submission receives a private copy. The archive contains no student files, compiled submissions or test results.

1. The first build of an exercise runs normally. The agent keeps a copy of its build files.
2. When a slot is free and the queue is empty, the agent starts a container with the image, the network and the limits of the exercise. It contains the build files, an empty class and an empty test, but no submission, solution, real tests, Git data or credentials. Gradle runs the phases of the build plan and stores its state.
3. A second container without network gets this state. Every phase has to reuse the configuration, and the empty test and the static code analysis have to run.
4. Each later build gets a copy before its container starts and compiles its own code. The agent never takes files back from such a container.

A job that needs the last free slot interrupts the preparation, which starts again later. A pause and the end of the agent interrupt it too.

The agent prepares plain Gradle exercises in Java with an image `ls1tum/artemis-maven-template:java25-<number>`, an approved Artemis wrapper for Gradle 9.8.0, 9.9.2 or 9.9.4, the reserved package check of Ares and the default checkout paths. The source path must be a directory. The agent checks the wrapper script, JAR and properties together. The image has to contain the Gradle version of the exercise, because the second container cannot download it. Images with the `-gradle` suffix already carry a prepared configuration and skip this optimization.

The agent recognizes the original single-phase scripts and both versions of the separate compile and test phases, before and after Artemis added `JAVA_TOOL_OPTIONS`. Each version works with or without static analysis. Grading runs the original script. Only the complete scripts with separate phases may carry a prewarming header.

The agent builds normally if the script was changed, if the exercise has more repositories, environment variables or sequential test runs, or if the agent uses a proxy for the containers. It also builds normally while Artemis runs only some of the build phases, for example during an exam.

Gradle keeps every decision of a build file in the prepared state, for example a deadline. So `build.gradle` and `settings.gradle` may only contain lines that cannot decide anything: the lines in `internal/gradle/known-lines.txt`, which come from the templates and some existing exercises, dependencies with a fixed version, and names, versions and addresses as plain text. Comments, spaces and the order do not matter. With any other line, also with another plugin, the exercise builds normally, and the log of the agent contains the file and the number of the line. It also builds normally whenever a step fails or if the copy takes longer than 30 seconds.

The key of a state covers the course, the exercise, the ID of the image, the network, the limits, the script and all build files. Only the running agent can use a state. It checks the complete archive against the SHA-256 digest it holds in memory before each upload. After a failed preparation it waits ten minutes before trying this exercise again.

### Grading feedback

The Go agent applies the same reporting settings to supported Java Gradle builds whether preparation is on or off. It checks the image, wrapper, generated script and exercise files before installing these settings in the disposable container. The repositories stay unchanged.

- Gradle omits standard output and standard error from the JUnit XML. The template still prints them to the build log, subject to its usual limits. This keeps debug output from displacing test results and failure messages. The 16 MiB report limit still applies.
- Ares checks reserved packages before tests run. In the separate analysis phase (`check -x test`), Checkstyle, PMD and SpotBugs finish before Gradle repeats the Ares check. A rejection still fails the build. The older single-phase script already uses `--continue` for independent checks.

### Disk space on small agents

The agent keeps up to 64 states in its private checkout directory and limits each archive to 128 MiB. It evicts the least recently used states to stay within the configured budget. A smaller budget can reduce the hit rate. The budget covers archives only. Size the reserve for concurrent grading jobs, temporary Gradle files, container layers, reports and image pulls. Measure peak usage on the smallest host before enabling preparation.

With a positive reserve, the agent checks free space and available inodes on both the checkout filesystem and the Docker data filesystem. It accounts for concurrent restores and stops using prepared state under pressure. When a filesystem check fails, the job runs normally. Docker's data directory must resolve on the agent to the filesystem that stores the container layers. Leave preparation off if you cannot verify this, for example with a remote daemon. Never expose the Docker data directory to a build. Setting the threshold to `0` removes the reserve and skips the Docker filesystem check. Keep a positive reserve on space-constrained hosts.

The build log contains `Gradle preparation restored` and the message `Reusing configuration cache.` of Gradle. The log of the agent contains `Gradle preparation ready` or `Gradle preparation skipped`.

When the build phases for Java in `src/main/resources/templates/phases` change, a test in `internal/gradle` fails. Add the new script to `testdata` and its SHA-256 to `launchers` in `plan.go`, and keep the old one for the exercises that have it. Another test fails when the build files of the template have a new line. Review the line before adding it to `known-lines.txt`. When the template wrapper changes, verify all three wrapper files before updating `wrappers` in `plan.go`. The first test does not see changes in the Java code that assembles the scripts. Exercises then build normally until the agent knows the new scripts.

## Moving from the Java agent

1. Pause the Java agent on the Build Agents page of the administration. Wait until it has no running build jobs, and then stop it.
2. Remove its remaining build containers. The Go agent only removes build containers with its own label. The names of the Java containers start with the configured `ARTEMIS_CONTINUOUSINTEGRATION_BUILDCONTAINERPREFIX`, which is `local-ci-` by default.
3. Give the Go agent its own environment file. It does not start with settings that only the core uses, for example `ARTEMIS_CONTINUOUSINTEGRATION_ARTEMISAUTHENTICATIONTOKENVALUE`, `ARTEMIS_VERSIONCONTROL_LOCALVCSREPOPATH` and `ARTEMIS_VERSIONCONTROL_REPOSITORYAUTHENTICATIONMECHANISMS`.
4. Allow at least 90 seconds for stopping the agent, for example with `stop_grace_period: 90s` in Docker Compose. Running builds may continue for the pause grace period, 60 seconds by default. Removing their containers can take another 20 seconds, and the agent needs up to 8 seconds to remove its registration. If you increase `ARTEMIS_CONTINUOUSINTEGRATION_PAUSEGRACEPERIODSECONDS`, increase this time too.

## Single-use Gradle prewarming

Set a positive pool size and list the grading images installed on the agent, for example `ls1tum/artemis-maven-template:java25-9,ls1tum/artemis-maven-template:java25-7`. All images share one pool. The agent starts with the first image and the current Gradle and JVM settings. For `ls1tum/artemis-maven-template:java25-3` and `ls1tum/artemis-maven-template:java25-7` it starts with Gradle 9.8.0 and 9.9.2 respectively and the image's JVM defaults.

The agent counts compatible builds, including misses, during the current hour and the previous 23 hours. It ranks the approved images by frequency and selects the most common Gradle distribution and JVM settings for each. The most recent build breaks ties. A single slot goes to the most popular image. Larger pools cover up to three distinct images and assign spare capacity to the most popular one. Counts are local to the agent and reset on restart.

Each spare starts one Gradle daemon on an empty offline project. Preparation never pulls an image. The agent checks the complete marked script, wrapper files, repository layout, image ID, network and effective limits before handing a container to one job. Jobs keep their ordinary Docker path on a miss. The agent discards unused spares when the preferred combination changes, after two hours, on pause or under disk pressure. See [the LocalCI setup guide](https://docs.artemis.tum.de/admin/production-setup/localci-build-environment#keep-gradle-running-in-a-single-use-container) for sizing and disk space.

With both settings enabled, verification of an exercise takes priority over warming another container. The agent remembers the latest exercise key for each profile. If its verified state is available, the agent copies it into a fresh stopped container before starting the daemon. A mismatch or expired state prevents adoption. The spare is single-use, even on cancellation. Other jobs can restore their own copies without waiting for a spare. Images ending in `-gradle` use the configuration in the image.

Run `go test -count=1 -race -tags=integration -run '^TestPrewarmPreparedExercise set `ARTEMIS_GRADLE_PREWARM_TEST_IMAGE` to a local grading image containing the current Gradle distribution and run `go test -count=1 -race -tags=integration -run '^TestSingleUsePrewarmedGradle$' ./internal/runner`. To test the earlier commands with either older image, also set `ARTEMIS_GRADLE_PREWARM_TEST_WRAPPER` to the absolute path of the matching template directory containing `gradlew` and `gradle/wrapper`. The test checks the grading daemon PID, cold fallback with an empty pool or a changed CPU quota, and disposal. When updating a template, verify the generated scripts and all three wrapper files before updating the fingerprints in `internal/runner/prewarm_profile.go`.

## Compatibility tests

The runtime targets the Docker runner and distributed data schema 3 with standalone Redis or Valkey. Atomic claims touch several keys in different hash slots, so the agent rejects Redis Cluster and Sentinel configurations. It waits for the core to initialize the schema.

Keep the Java agent for builds on Kubernetes. The Go agent also has these limits:

- Git runs without the environment of the agent. It uses no proxy and trusts only the certificate authorities in the image.
- The LocalVC URL must not redirect, because the agent does not send its credentials to another address.
- A build fails if its test names and static analysis findings contain more than 64 MiB of text in total. Text that is repeated for several entries counts each time.

Automatic image cleanup by free disk space needs the data directory of Docker mounted at the same path.

Run `go test -race ./...` in this directory for the unit tests. The integration suite also needs Docker, Java 25 and the packaged Java agent. From the repository root, run

```sh
./gradlew -Pprod -Pwar bootBuildAgentWar verifyBuildAgentWarResources
classes="$(mktemp -d)"
unzip -q build/role-wars/Artemis-buildagent.war 'WEB-INF/classes/*' 'WEB-INF/lib/*' -d "$classes"
export ARTEMIS_TEST_CLASSPATH="$classes/WEB-INF/classes:$classes/WEB-INF/lib/*"
(cd src/buildagent/go && go vet -tags=integration ./... && go test -count=1 -race -tags=integration ./...)
rm -rf "$classes"
```

The tests use the Java codec, a real Redisson peer with a disposable Valkey instance, and the repository's JUnit and static analysis reports. The fixtures in `internal/redisson/wire/testdata` are synthetic. When a record, enum or serializer changes, check both message directions before updating the fixtures.

The [fault lab](internal/faultlab/README.md) runs complete Go and Java agents while Docker, the data store or LocalVC fails. It does not run in CI.
 ./internal/gradle` with Docker and the regular Java template image to test the combination. It checks both grading phases, compares feedback, verifies cleanup and submits to a different exercise.

To run the offline Docker test, set `ARTEMIS_GRADLE_PREWARM_TEST_IMAGE` to a local grading image containing the current Gradle distribution and run `go test -count=1 -race -tags=integration -run '^TestSingleUsePrewarmedGradle$' ./internal/runner`. To test the earlier commands with either older image, also set `ARTEMIS_GRADLE_PREWARM_TEST_WRAPPER` to the absolute path of the matching template directory containing `gradlew` and `gradle/wrapper`. The test checks the grading daemon PID, cold fallback with an empty pool or a changed CPU quota, and disposal. When updating a template, verify the generated scripts and all three wrapper files before updating the fingerprints in `internal/runner/prewarm_profile.go`.

## Compatibility tests

The runtime targets the Docker runner and distributed data schema 3 with standalone Redis or Valkey. Atomic claims touch several keys in different hash slots, so the agent rejects Redis Cluster and Sentinel configurations. It waits for the core to initialize the schema.

Keep the Java agent for builds on Kubernetes. The Go agent also has these limits:

- Git runs without the environment of the agent. It uses no proxy and trusts only the certificate authorities in the image.
- The LocalVC URL must not redirect, because the agent does not send its credentials to another address.
- A build fails if its test names and static analysis findings contain more than 64 MiB of text in total. Text that is repeated for several entries counts each time.

Automatic image cleanup by free disk space needs the data directory of Docker mounted at the same path.

Run `go test -race ./...` in this directory for the unit tests. The integration suite also needs Docker, Java 25 and the packaged Java agent. From the repository root, run

```sh
./gradlew -Pprod -Pwar bootBuildAgentWar verifyBuildAgentWarResources
classes="$(mktemp -d)"
unzip -q build/role-wars/Artemis-buildagent.war 'WEB-INF/classes/*' 'WEB-INF/lib/*' -d "$classes"
export ARTEMIS_TEST_CLASSPATH="$classes/WEB-INF/classes:$classes/WEB-INF/lib/*"
(cd src/buildagent/go && go vet -tags=integration ./... && go test -count=1 -race -tags=integration ./...)
rm -rf "$classes"
```

The tests use the Java codec, a real Redisson peer with a disposable Valkey instance, and the repository's JUnit and static analysis reports. The fixtures in `internal/redisson/wire/testdata` are synthetic. When a record, enum or serializer changes, check both message directions before updating the fixtures.

The [fault lab](internal/faultlab/README.md) runs complete Go and Java agents while Docker, the data store or LocalVC fails. It does not run in CI.
