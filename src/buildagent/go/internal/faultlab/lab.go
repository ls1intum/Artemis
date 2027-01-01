//go:build faults

package faultlab

import (
	"context"
	"fmt"
	"net"
	"net/http"
	"net/http/cgi"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync/atomic"
	"syscall"
	"testing"
	"time"

	"github.com/redis/go-redis/v9"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson/wire"
)

const (
	keys       = "artemis:v3:"
	queue      = keys + "{buildJobQueue}"
	processing = keys + "{processingJobs}"
	results    = keys + "{buildResultQueue}"
	agents     = keys + "{buildAgentInformation}"
	image      = "bash:5.3"
	pass       = `echo '<testsuite><testcase classname="Fixture" name="works"/></testsuite>' > /var/tmp/testing-dir/result.xml` + "\n"
)

// Lab is one agent with its own data store, LocalVC and view of Docker.
type Lab struct {
	*testing.T
	Docker *DockerProxy
	Kind   string // "go" or "java"
	Prefix string // of the container names, unique for this lab

	name    string
	dir     string
	command []string
	env     []string
	store   *redis.Client
	valkey  string
	origin  string
	commit  string
	agent   *exec.Cmd
	exited  chan struct{}
	next    int
	gate    *gate                            // to the data store, only for the agents of a cluster
	git     atomic.Pointer[http.HandlerFunc] // replaces LocalVC while set
}

func run(t *testing.T, name string, args ...string) string {
	t.Helper()
	out, err := exec.Command(name, args...).Output()
	if err != nil {
		t.Fatalf("%s %s: %v", name, strings.Join(args, " "), err)
	}
	return strings.TrimSpace(string(out))
}

func freePort(t *testing.T) int {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer l.Close()
	return l.Addr().(*net.TCPAddr).Port
}

// NewLab starts everything except the agent. The timers of the agent are short,
// extra overrides them.
func NewLab(t *testing.T, kind string, command []string, extra ...string) *Lab {
	id := fmt.Sprintf("%s-%x", kind, time.Now().UnixNano()&0xffffffff)
	l := &Lab{T: t, Kind: kind, Prefix: "faultlab-" + id + "-", name: "lab-" + id, dir: t.TempDir(), command: command}
	socket := strings.TrimPrefix(run(t, "docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"), "unix://")
	var err error
	if l.Docker, err = NewDockerProxy(socket); err != nil {
		t.Fatal(err)
	}
	port := freePort(t)
	l.valkey = run(t, "docker", "run", "-d", "-p", fmt.Sprintf("127.0.0.1:%d:6379", port), "valkey/valkey:9.2.2")
	l.store = redis.NewClient(&redis.Options{Addr: fmt.Sprintf("127.0.0.1:%d", port), Protocol: 2, ClientName: "artemis-core-faultlab"})
	t.Cleanup(l.close)
	l.Eventually(20*time.Second, "Valkey answers", func() bool { return l.store.Ping(context.Background()).Err() == nil })
	l.must(l.store.Set(context.Background(), "artemis:distributed-data-schema", "3", 0).Err())
	l.origin = l.localVC()

	l.env = append([]string{"PATH=" + os.Getenv("PATH"), "HOME=" + l.dir,
		"ARTEMIS_DISTRIBUTEDDATA_PROVIDER=Redis", "SPRING_DATA_REDIS_HOST=127.0.0.1", fmt.Sprintf("SPRING_DATA_REDIS_PORT=%d", port),
		"ARTEMIS_VERSIONCONTROL_URL=" + l.origin, fmt.Sprintf("SERVER_PORT=%d", freePort(t)),
		"ARTEMIS_CHECKEDOUTREPOSPATH=" + filepath.Join(l.dir, "repos"),
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDAGENT_SHORTNAME=" + l.name,
		"ARTEMIS_CONTINUOUSINTEGRATION_DOCKERCONNECTIONURI=" + l.Docker.URI(),
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDCONTAINERPREFIX=" + l.Prefix,
		"ARTEMIS_CONTINUOUSINTEGRATION_IMAGEARCHITECTURE=" + runtime.GOARCH,
		"ARTEMIS_CONTINUOUSINTEGRATION_SPECIFYCONCURRENTBUILDS=true", "ARTEMIS_CONTINUOUSINTEGRATION_CONCURRENTBUILDSIZE=1",
		"ARTEMIS_CONTINUOUSINTEGRATION_NETWORKISOLATIONCHECK_ENABLED=false",
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDTIMEOUTSECONDS_MAX=15",
		"ARTEMIS_CONTINUOUSINTEGRATION_IMAGEPULLTIMEOUTSECONDS=40", "ARTEMIS_CONTINUOUSINTEGRATION_IMAGEPULLSTALLTIMEOUTSECONDS=5",
		"ARTEMIS_CONTINUOUSINTEGRATION_PAUSEGRACEPERIODSECONDS=3",
		"ARTEMIS_CONTINUOUSINTEGRATION_CONTAINERCLEANUP_EXPIRYMINUTES=1", "ARTEMIS_CONTINUOUSINTEGRATION_CONTAINERCLEANUP_CLEANUPSCHEDULEMINUTES=1",
	}, extra...)
	return l
}

func (l *Lab) close() {
	if l.agent != nil {
		l.Kill()
	}
	for _, id := range l.Containers() {
		exec.Command("docker", "rm", "-f", id).Run()
	}
	exec.Command("docker", "rm", "-f", "-v", l.valkey).Run()
	if dir := os.Getenv("FAULTLAB_LOGS"); dir != "" {
		base := filepath.Join(dir, strings.ReplaceAll(l.Name(), "/", "_"))
		if data, err := os.ReadFile(filepath.Join(l.dir, "agent.log")); err == nil {
			os.WriteFile(base+".agent.log", data, 0600)
		}
		os.WriteFile(base+".docker.log", []byte(strings.Join(l.Docker.Log(), "\n")), 0600)
	}
	l.Docker.Down()
	l.store.Close()
}

func (l *Lab) must(err error) {
	l.Helper()
	if err != nil {
		l.Fatal(err)
	}
}

func (l *Lab) localVC() string {
	git := func(args ...string) {
		cmd := exec.Command("git", args...)
		cmd.Dir = l.dir
		cmd.Env = append(os.Environ(), "GIT_CONFIG_GLOBAL=/dev/null", "GIT_CONFIG_NOSYSTEM=1", "GIT_AUTHOR_NAME=Fixture", "GIT_AUTHOR_EMAIL=test@example.org", "GIT_COMMITTER_NAME=Fixture", "GIT_COMMITTER_EMAIL=test@example.org")
		if out, err := cmd.CombinedOutput(); err != nil {
			l.Fatalf("git: %v: %s", err, out)
		}
	}
	git("init", "-q", "-b", "main", "work")
	l.must(os.WriteFile(filepath.Join(l.dir, "work", "file"), []byte("content"), 0644))
	git("-C", "work", "add", "file")
	git("-C", "work", "commit", "-q", "-m", "first")
	l.commit = run(l.T, "git", "-C", filepath.Join(l.dir, "work"), "rev-parse", "HEAD")
	for _, name := range []string{"sub", "test"} {
		git("clone", "-q", "--bare", "work", "git/LAB/lab-"+name+".git")
	}
	repositories := &cgi.Handler{Path: filepath.Join(run(l.T, "git", "--exec-path"), "git-http-backend"), Root: "/git",
		Env: []string{"GIT_PROJECT_ROOT=" + filepath.Join(l.dir, "git"), "GIT_HTTP_EXPORT_ALL=1"}}
	mux := http.NewServeMux()
	mux.HandleFunc("/git/", func(w http.ResponseWriter, r *http.Request) {
		if fault := l.git.Load(); fault != nil {
			(*fault)(w, r)
			return
		}
		repositories.ServeHTTP(w, r)
	})
	mux.HandleFunc("/api/localvc/public/observed-client-address", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		fmt.Fprint(w, `{"address":"127.0.0.1"}`)
	})
	server := httptest.NewServer(mux)
	l.Cleanup(func() {
		// The agent still runs and may hold a request that never ends.
		server.CloseClientConnections()
		server.Close()
	})
	return server.URL
}

// Start runs the agent and waits until it has registered itself.
func (l *Lab) Start() {
	l.Helper()
	l.store.Del(context.Background(), agents)
	l.launch()
	l.Eventually(90*time.Second, "agent registers", func() bool { return l.store.HLen(context.Background(), agents).Val() == 1 })
}

func (l *Lab) launch() {
	out, err := os.OpenFile(filepath.Join(l.dir, "agent.log"), os.O_CREATE|os.O_APPEND|os.O_WRONLY, 0600)
	l.must(err)
	defer out.Close()
	cmd := exec.Command(l.command[0], l.command[1:]...)
	cmd.Dir, cmd.Env, cmd.Stdout, cmd.Stderr = l.dir, l.env, out, out
	l.must(cmd.Start())
	exited := make(chan struct{})
	go func() { cmd.Wait(); close(exited) }()
	l.agent, l.exited = cmd, exited
}

func (l *Lab) Kill() {
	l.agent.Process.Kill()
	<-l.exited
}

// Terminate sends SIGTERM and reports whether the agent has stopped in time.
func (l *Lab) Terminate(limit time.Duration) bool {
	l.agent.Process.Signal(syscall.SIGTERM)
	select {
	case <-l.exited:
		return true
	case <-time.After(limit):
		return false
	}
}

func (l *Lab) Alive() bool {
	select {
	case <-l.exited:
		return false
	default:
		return true
	}
}

func (l *Lab) Eventually(limit time.Duration, what string, ok func() bool) bool {
	l.Helper()
	for end := time.Now().Add(limit); time.Now().Before(end); time.Sleep(100 * time.Millisecond) {
		if ok() {
			return true
		}
	}
	l.Errorf("not within %s: %s", limit, what)
	return false
}

// Submit queues a job like the core and returns its ID.
func (l *Lab) Submit(script string, change ...func(*model.Job)) string {
	l.Helper()
	l.next++
	none := "none"
	job := model.Job{ID: fmt.Sprintf("job%d", l.next), Name: "fixture", BuildAgent: model.NewAgent("", "", ""), ParticipationID: 1, CourseID: 1, ExerciseID: 1, Priority: 2,
		RepositoryInfo: model.RepositoryInfo{RepositoryName: "lab-sub", RepositoryType: "USER", TriggeredByPushTo: "USER",
			AssignmentRepositoryURI: l.origin + "/git/LAB/lab-sub.git", TestRepositoryURI: new(l.origin + "/git/LAB/lab-test.git"),
			AuxiliaryRepositoryURIs: model.StringArray{}, AuxiliaryRepositoryCheckoutDirectories: model.StringArray{}},
		JobTimingInfo: model.Timing{SubmissionDate: time.Now().UTC(), EstimatedDuration: 5},
		BuildConfig: model.BuildConfig{BuildScript: script, DockerImage: image, Branch: new("main"), AssignmentCommitHash: &l.commit, TestCommitHash: &l.commit, ProgrammingLanguage: "JAVA", ProjectType: "PLAIN_GRADLE",
			ResultPaths: []string{"/var/tmp/testing-dir/**/*.xml"}, DockerRunConfig: &model.DockerRunConfig{Env: []string{}, Network: &none}},
		CloneToken: new("synthetic")}
	for _, c := range change {
		c(&job)
	}
	data, err := wire.Encode(job)
	l.must(err)
	event, err := wire.QueueEvent(true, job)
	l.must(err)
	l.must(l.store.RPush(context.Background(), queue, data).Err())
	l.must(l.store.Publish(context.Background(), queue+":queue_notification", event).Err())
	return job.ID
}

func (l *Lab) publish(topic, value string) {
	data, err := wire.Encode(value)
	l.must(err)
	l.must(l.store.Publish(context.Background(), keys+"{"+topic+"}", data).Err())
}

func (l *Lab) Pause()  { l.publish("pauseBuildAgentTopic", l.name) }
func (l *Lab) Resume() { l.publish("resumeBuildAgentTopic", l.name) }

// Cancel removes the job from the processing map before the command, as the core does.
func (l *Lab) Cancel(id string) {
	key, _ := wire.Encode(id)
	l.store.HDel(context.Background(), processing, string(key))
	l.publish("canceledBuildJobsTopic", id)
}

func (l *Lab) Processing() int64 { return l.store.HLen(context.Background(), processing).Val() }

func (l *Lab) Queued() (jobs []model.Job) {
	for _, raw := range l.store.LRange(context.Background(), queue, 0, -1).Val() {
		var job model.Job
		l.must(wire.Decode([]byte(raw), &job))
		jobs = append(jobs, job)
	}
	return jobs
}

func (l *Lab) Results(id string) (found []model.Result) {
	l.Helper()
	for _, raw := range l.store.LRange(context.Background(), results, 0, -1).Val() {
		result, err := wire.DecodeResult([]byte(raw))
		l.must(err)
		if result.BuildJobQueueItem.ID == id {
			found = append(found, result)
		}
	}
	return found
}

// Containers returns the IDs of all containers of this agent, also stopped ones.
func (l *Lab) Containers() []string {
	out, _ := exec.Command("docker", "ps", "-aq", "--filter", "name=^/"+l.Prefix).Output()
	return strings.Fields(string(out))
}

func (l *Lab) Inside(id string, args ...string) error {
	return exec.Command("docker", append([]string{"exec", l.Prefix + id}, args...)...).Run()
}

// Running waits until the script of the job has created the file /tmp/started.
func (l *Lab) Running(id string) {
	l.Helper()
	if !l.Eventually(40*time.Second, "build script starts", func() bool { return l.Inside(id, "test", "-e", "/tmp/started") == nil }) {
		l.FailNow()
	}
}

// Outcome waits for the single result of a job and checks its status.
func (l *Lab) Outcome(id string, limit time.Duration, want model.BuildStatus) model.Result {
	l.Helper()
	start := time.Now()
	if !l.Eventually(limit, "result of "+id, func() bool { return len(l.Results(id)) > 0 }) {
		l.FailNow()
	}
	result := l.Results(id)[0]
	l.Logf("%s: %s after %s", id, result.BuildJobQueueItem.Status, time.Since(start).Round(100*time.Millisecond))
	if got := result.BuildJobQueueItem.Status; got != want {
		l.Errorf("status of %s is %s, expected %s", id, got, want)
	}
	return result
}

func Logs(result model.Result) string {
	var b strings.Builder
	for _, entry := range result.BuildLogs {
		b.WriteString(entry.Log)
	}
	return b.String()
}

// Healthy checks what has to hold after every fault: the agent still runs, no
// job stays registered, no container is left, no result is duplicated, and the
// next job succeeds.
func (l *Lab) Healthy(leftovers time.Duration) {
	l.Helper()
	if l.Docker.Unused() {
		l.Error("the agent never sent the request that should fail")
	}
	l.Docker.Heal()
	if !l.Alive() {
		l.Error("the agent has stopped")
		return
	}
	l.Eventually(leftovers, "all containers are removed", func() bool { return len(l.Containers()) == 0 })
	id := l.Submit(pass)
	result := l.Outcome(id, 60*time.Second, model.Successful)
	if len(result.BuildResult.Jobs) != 1 || len(result.BuildResult.Jobs[0].SuccessfulTests) != 1 {
		l.Errorf("the next job has no test result: %s", Logs(result))
	}
	l.Eventually(10*time.Second, "no job stays registered", func() bool { return l.Processing() == 0 })
	for i := 1; i <= l.next; i++ {
		if n := len(l.Results(fmt.Sprintf("job%d", i))); n > 1 {
			l.Errorf("job%d has %d results", i, n)
		}
	}
}
