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

Keep the Docker socket and the data store out of the build containers. Configure the build network on the core and allow the same network on the agents. Give the agent access to the data store and the Git endpoint. Verify the network isolation check in the agent log. When agents share a daemon, give each one its own `ARTEMIS_CONTINUOUSINTEGRATION_BUILDCONTAINERPREFIX`, and never start one prefix with another. The Java agent removes every old container whose name starts with its prefix, so `local-ci-` would also hit `local-ci-go-`.

For a private registry mount the `config.json` of `docker login` to `/home/artemis/.docker/config.json`. As in the Java agent, the credentials have to be in the file. Credential helpers are not supported.

The agent does not start with Spring configuration files, unresolved placeholders, unknown settings under the CI, version control and Redis prefixes, or other spellings of these prefixes that Spring accepts. Remove settings that only the core uses when you reuse an environment file. Indexed Docker flags use pairs such as `ARTEMIS_CONTINUOUSINTEGRATION_BUILD_DEFAULTDOCKERFLAGS_0_FLAG=--memory` and `ARTEMIS_CONTINUOUSINTEGRATION_BUILD_DEFAULTDOCKERFLAGS_0_VALUE=2g`. Each omitted flag retains its profile default. Set all four flags explicitly when replacing a custom Java configuration.

LocalVC supplies a short-lived clone token per job. For SSH set `ARTEMIS_VERSIONCONTROL_BUILDAGENTUSESSH=true`, `ARTEMIS_VERSIONCONTROL_SSHTEMPLATECLONEURL` and `ARTEMIS_VERSIONCONTROL_SSHPRIVATEKEYFOLDERPATH`. Give each process a private key directory. Use `ARTEMIS_VERSIONCONTROL_SSHHOSTKEYVERIFICATION=required` with a core that publishes its fingerprints over HTTPS. The default `if-available` allows a connection with a warning when fingerprints are unavailable.

The agent exposes `/management/health/readiness` on port 8080. Readiness goes down if Docker is unavailable, if Docker cannot start containers or if the agent cannot decode a queued job. An unreadable job stays in the queue. Check the schema and agent version before restarting.

If the container of a job does not start because of an internal error of Docker, the agent starts a small test container. If that fails too, Docker is broken, for example because its disk is full. The agent then returns the job to the queue, up to five times per job, and takes no more jobs. It repeats the test every 30 seconds and continues as soon as it succeeds. The test needs the image of the network isolation check, `busybox:1.37.0` by default. Without this image the job fails, as after any other error. An agent that already waits for Docker keeps waiting until it can pull the image, and logs the reason at every attempt. An agent also pauses itself after ten failed or timed out jobs in a row, which `ARTEMIS_CONTINUOUSINTEGRATION_PAUSEAFTERCONSECUTIVEFAILEDJOBS` changes. Repeated timeouts of the same student or team in an exercise count once. An administrator then has to resume it.

Use a restart policy such as `restart: on-failure`. After a short outage of the data store the agent reconnects and then hands over its finished builds. It drops a result if the job is no longer registered and the core has not canceled it, because the core then builds the job again. This also happens to a canceled job if its cancellation is lost during the outage. It exits if the connection breaks while it writes a result, because the result may or may not have arrived. The core then recovers the unfinished work. Send SIGTERM with enough time for the configured pause grace period and container cleanup. A paused agent returns interrupted jobs to the queue after the grace period.

## Moving from the Java agent

1. Pause the Java agent on the Build Agents page of the administration. Wait until it has no running build jobs, and then stop it.
2. Remove its remaining build containers. The Go agent only removes build containers with its own label. The names of the Java containers start with the configured `ARTEMIS_CONTINUOUSINTEGRATION_BUILDCONTAINERPREFIX`, which is `local-ci-` by default.
3. Give the Go agent its own environment file. It does not start with settings that only the core uses, for example `ARTEMIS_CONTINUOUSINTEGRATION_ARTEMISAUTHENTICATIONTOKENVALUE`, `ARTEMIS_VERSIONCONTROL_LOCALVCSREPOPATH` and `ARTEMIS_VERSIONCONTROL_REPOSITORYAUTHENTICATIONMECHANISMS`.
4. Allow at least 90 seconds for stopping the agent, for example with `stop_grace_period: 90s` in Docker Compose. Running builds may continue for the pause grace period, 60 seconds by default. Removing their containers can take another 20 seconds, and the agent needs up to 8 seconds to remove its registration. If you increase `ARTEMIS_CONTINUOUSINTEGRATION_PAUSEGRACEPERIODSECONDS`, increase this time too.

## Single-use Gradle prewarming

Set a positive pool size and list the grading images installed on the agent, for example `ls1tum/artemis-maven-template:java25-9,ls1tum/artemis-maven-template:java25-7`. All images share one pool. The agent starts with the first image and the current Gradle and JVM settings. For `ls1tum/artemis-maven-template:java25-3` and `ls1tum/artemis-maven-template:java25-7` it starts with Gradle 9.8.0 and 9.9.2 respectively and the image's JVM defaults.

While idle, the agent prepares the most frequent combination of image, Gradle distribution and JVM settings among its last 32 compatible jobs. The most recent job breaks a tie. Each spare starts one Gradle daemon on an empty offline project. Preparation never pulls an image. The agent checks the complete marked script, wrapper files, repository layout, image ID, network and effective limits before handing a container to one job. Jobs keep their ordinary Docker path on a miss. The agent discards unused spares when the preferred combination changes, after two hours, on pause or under disk pressure. See [the LocalCI setup guide](https://docs.artemis.tum.de/admin/production-setup/localci-build-environment#keep-gradle-running-in-a-single-use-container) for sizing and disk space.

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
