# Fault lab for the build agents

The lab starts a complete build agent as a separate process and makes its surroundings fail. It treats the Go and the
Java agent as black boxes, so the same scenario runs against both and shows where they differ.

| Part | Real or simulated |
| --- | --- |
| Agent | Real executable or WAR, configured only with environment variables |
| Docker | Real daemon behind a proxy that can refuse, hang, drop, delay or answer with an error, per endpoint |
| Data store | Real Valkey in a disposable container |
| LocalVC | Stub HTTP server with real Git repositories |
| Core | Simulated: the lab queues jobs, sends commands and reads results. Only `TestCluster` requeues the jobs of a lost agent |

## Run

Build the Java agent once with `./gradlew -Pprod -Pwar bootBuildAgentWar -x webapp` in the repository root. Then, in
`src/buildagent/go`:

```sh
go build -o /tmp/buildagent .
FAULTLAB_GO=/tmp/buildagent \
FAULTLAB_JAVA=$PWD/../../../build/role-wars/Artemis-buildagent.war JAVA_HOME=<JDK 25> \
FAULTLAB_REPORT=/tmp/matrix.md FAULTLAB_LOGS=/tmp \
go test -count=1 -tags=faults -run TestFaults -parallel 12 -timeout 15m -v ./internal/faultlab
```

Set only one of `FAULTLAB_GO` and `FAULTLAB_JAVA` to test one agent. Use `-run 'TestFaults/go/docker'` for a group.
All scenarios of one agent take three to six minutes. `FAULTLAB_LOGS` receives the log of each agent and all its Docker
requests, with the failed ones marked.

The lab uses your Docker daemon. Its containers have a unique prefix, and the proxy refuses every request that deletes
images, volumes or networks.

## Many agents

`TestCluster` starts 20 Go agents, 6 Java agents or a mix of both on one queue, with four simulated cores that requeue the
jobs of vanished agents. Every job has to end with exactly one successful result. Run single scenarios with
`-run 'TestCluster/go/store-restart$'`. Each one takes one to five minutes and up to 20 containers at a time, so do not run
many of them in parallel.

## Known failures

- Java agent: `TestCluster/java/one-agent-broken`. An agent whose Docker cannot create containers fails many jobs, because it is
  free again at once and only pauses itself after several failures in a row.
- Go agent: `docker/create-reply-lost`. If the answer to the creation of a container is lost, the container stays until the
  regular cleanup.
- Java agent: `agent/sigterm-requeues`, `docker/cannot-create-containers`, `docker/down-jobs-wait`, `git/clone-hangs`, `store/refuses-writes-when-build-ends`.
- Java agent in `TestCluster`: `store-refuses-writes` and `store-frozen` lose the results that end during the fault, and
  `connections-flap` can report a result twice. The simulated cores do not have the check for missing jobs with which a real
  core builds lost jobs again.

## Add a scenario

Add an entry to `scenarios` in `scenarios_test.go`. Inject a fault, submit a job, check its outcome and call `Healthy`,
which verifies that the agent still runs, removes its containers, reports each job once and builds the next job. It also
fails if the fault was never triggered.

```go
{"docker/copy-fails-once", nil, start(func(l *Lab) {
	l.Docker.On("PUT", "/containers/.+/archive", 0, 1, Status(500, "synthetic"))
	l.Outcome(l.Submit(pass), 60*time.Second, model.Successful)
	l.Healthy(10 * time.Second)
})},
```
