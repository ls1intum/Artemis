//go:build faults

package faultlab

import (
	"context"
	"fmt"
	"math/rand/v2"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson/wire"
)

// Four simulated cores serve many agents that share one queue. The question is
// not how one agent reacts to a fault, but whether every job still ends with
// exactly one successful result.
const cores = 4

// Join prepares another agent for the same data store, LocalVC and Docker.
func (l *Lab) Join(number int, kind string, command []string) *Lab {
	name := fmt.Sprintf("%s-%s%d", l.name, kind, number)
	socket := strings.TrimPrefix(run(l.T, "docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"), "unix://")
	docker, err := NewDockerProxy(socket)
	l.must(err)
	member := &Lab{T: l.T, Docker: docker, Kind: kind, Prefix: fmt.Sprintf("%s%s%d-", l.Prefix, kind, number), name: name,
		dir: filepath.Join(l.dir, name), command: command, store: l.store, valkey: l.valkey, origin: l.origin, commit: l.commit}
	l.must(os.Mkdir(member.dir, 0700))
	// The last value of a repeated variable counts.
	gate, port := newGate(l.T, l.store.Options().Addr)
	member.gate = gate
	member.env = append(slices.Clone(l.env), fmt.Sprintf("SPRING_DATA_REDIS_PORT=%d", port), "ARTEMIS_CONTINUOUSINTEGRATION_DOCKERCONNECTIONURI="+docker.URI(),
		fmt.Sprintf("SERVER_PORT=%d", freePort(l.T)),
		"ARTEMIS_CHECKEDOUTREPOSPATH="+filepath.Join(member.dir, "repos"),
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDAGENT_SHORTNAME="+name,
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDCONTAINERPREFIX="+member.Prefix,
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDTIMEOUTSECONDS_MAX=120")
	l.Cleanup(func() {
		member.Kill()
		docker.Down()
		if dir := os.Getenv("FAULTLAB_LOGS"); dir != "" {
			if data, err := os.ReadFile(filepath.Join(member.dir, "agent.log")); err == nil {
				os.WriteFile(filepath.Join(dir, strings.ReplaceAll(l.Name(), "/", "_")+"."+kind+fmt.Sprint(number)+".log"), data, 0600)
			}
		}
	})
	return member
}

// core does what every core node does for lost agents: it removes the
// registrations of vanished processes and queues their jobs again. The scripts of
// the agent take the place of the locks of the core. Unlike the core, they cannot
// lose a job if the store refuses only the second of the two steps.
func (l *Lab) core(ctx context.Context, number int) {
	provider := redisson.New(config.Redis{Address: l.store.Options().Addr}, fmt.Sprintf("artemis-core-%d", number))
	defer provider.Close()
	known := map[string]string{}
	for tick := 0; ctx.Err() == nil; tick++ {
		time.Sleep(time.Second)
		if tick%5 == 0 {
			provider.Sweep(ctx)
		}
		entries, err := l.store.HGetAll(ctx, agents).Result()
		if err != nil {
			continue
		}
		current := map[string]string{}
		for key, value := range entries {
			var name string
			var registration model.Registration
			if wire.Decode([]byte(key), &name) == nil && wire.Decode([]byte(value), &registration) == nil {
				current[name] = model.Value(registration.BuildAgent.MemberAddress)
			}
		}
		jobs, err := provider.Processing(ctx)
		if err != nil {
			continue
		}
		registered := func(agents map[string]string, job model.Job) bool {
			name := model.Value(job.BuildAgent.Name)
			member, found := agents[name]
			return found && member == model.Value(job.BuildAgent.MemberAddress)
		}
		for _, job := range jobs {
			// The first rule is the listener for removed agents. The second one is
			// the regular check for jobs that the listener has missed, which the core
			// runs every two minutes instead of every 20 seconds.
			removed := registered(known, job) && !registered(current, job)
			missed := tick%20 == 0 && !registered(current, job) && time.Since(model.Value(job.JobTimingInfo.BuildStartDate)) > 10*time.Second
			if removed || missed {
				provider.Requeue(ctx, job)
			}
		}
		known = current
	}
}

type cluster struct {
	*Lab
	members []*Lab
	stopped map[*Lab]bool // stopped on purpose, so not restarted
	crashes int
	flapped int // closed connections
}

type clusterScenario struct {
	name   string
	during func(c *cluster, second int) // runs once per second
}

var clusterScenarios = []clusterScenario{
	{"steady", nil},
	{"agents-killed", func(c *cluster, second int) {
		if second == 10 {
			for _, member := range c.members[:len(c.members)/4] {
				c.stopped[member] = true
				member.Kill()
			}
		}
	}},
	{"rolling-update", func(c *cluster, second int) {
		if second >= 5 && second-5 < len(c.members) {
			member := c.members[second-5]
			if !member.Terminate(60 * time.Second) {
				c.Error("an agent does not stop")
			}
			member.launch()
		}
	}},
	{"store-restart", func(c *cluster, second int) {
		if second == 10 {
			run(c.T, "docker", "restart", c.valkey)
		}
	}},
	{"store-frozen", func(c *cluster, second int) {
		if second == 10 {
			run(c.T, "docker", "pause", c.valkey)
			time.Sleep(40 * time.Second)
			run(c.T, "docker", "unpause", c.valkey)
		}
	}},
	{"connections-flap", func(c *cluster, second int) {
		if second >= 5 && second < 45 {
			c.flap(c.members[rand.IntN(len(c.members))])
		}
	}},
	// For example out of memory, or a failed snapshot on a full disk.
	{"store-refuses-writes", func(c *cluster, second int) {
		if second == 10 {
			c.must(c.store.ConfigSet(c.Context(), "maxmemory", "1").Err())
			time.Sleep(20 * time.Second)
			c.must(c.store.ConfigSet(c.Context(), "maxmemory", "0").Err())
		}
	}},
	// Long enough that the others remove the registration while the builds go on.
	{"agents-cut-off", func(c *cluster, second int) {
		if second == 10 || second == 30 {
			for _, member := range c.members[:len(c.members)/4] {
				member.gate.Set(second == 10)
			}
		}
	}},
	// Docker answers, but no container can be created, for example on a full disk.
	{"one-agent-broken", func(c *cluster, second int) {
		if second == 5 {
			c.members[0].Docker.On("POST", "/containers/create", 0, -1, Status(500, "no space left on device"))
		}
	}},
}

// flap closes all connections of an agent to the data store.
func (c *cluster) flap(member *Lab) {
	key, _ := wire.Encode(member.name)
	raw, err := c.store.HGet(c.Context(), agents, string(key)).Bytes()
	var registration model.Registration
	if err != nil || wire.Decode(raw, &registration) != nil {
		return
	}
	for line := range strings.Lines(c.store.ClientList(c.Context()).Val()) {
		fields := strings.Fields(line)
		if slices.Contains(fields, "name="+model.Value(registration.BuildAgent.MemberAddress)) {
			c.flapped += int(c.store.ClientKillByFilter(c.Context(), "ID", strings.TrimPrefix(fields[0], "id=")).Val())
		}
	}
}

func (s clusterScenario) run(l *Lab, count map[string]int, commands map[string][]string) {
	c := &cluster{Lab: l, stopped: map[*Lab]bool{}}
	ctx, stop := context.WithCancel(context.Background())
	defer stop()
	for number := range cores {
		go l.core(ctx, number)
	}
	for _, kind := range []string{"go", "java"} {
		for number := range count[kind] {
			member := l.Join(number, kind, commands[kind])
			member.launch()
			c.members = append(c.members, member)
		}
	}
	l.agent = nil
	if !l.Eventually(180*time.Second, "all agents register", func() bool { return l.store.HLen(ctx, agents).Val() == int64(len(c.members)) }) {
		return
	}
	// A quarter of the jobs waits from the start, the others arrive over time.
	total := 6 * len(c.members)
	submit := func(limit int) {
		for l.next < min(limit, total) {
			l.Submit("sleep 3\n" + pass)
		}
	}
	perJob := map[string][]model.Result{}
	submit(total / 4)
	for second := 0; second < 240 && len(perJob) < total; second++ {
		time.Sleep(time.Second)
		if s.during != nil {
			s.during(c, second)
		}
		submit(total/4 + (second+1)*total/40)
		for _, member := range c.members {
			if !c.stopped[member] && !member.Alive() {
				c.crashes++
				member.launch() // the restart policy
			}
		}
		perJob = l.allResults()
	}
	time.Sleep(3 * time.Second) // for duplicates
	perJob = l.allResults()
	statuses, retried, duplicates, perAgent := map[model.BuildStatus]int{}, 0, 0, map[string]int{}
	var delays []time.Duration
	for _, found := range perJob {
		duplicates += len(found) - 1
		job := found[0].BuildJobQueueItem
		statuses[job.Status]++
		perAgent[model.Value(job.BuildAgent.Name)]++
		if job.RetryCount > 0 {
			retried++
		} else {
			delays = append(delays, job.JobTimingInfo.BuildStartDate.Sub(job.JobTimingInfo.SubmissionDate))
		}
	}
	slices.Sort(delays)
	if len(delays) > 0 {
		l.Logf("start delay of jobs without retry: median %s, 95%% %s, max %s", delays[len(delays)/2].Round(time.Millisecond), delays[len(delays)*95/100].Round(time.Millisecond), delays[len(delays)-1].Round(time.Millisecond))
	}
	l.Logf("SUMMARY %s: agents %v, jobs %d, results %v, retried %d, duplicates %d, agent crashes %d, agents that built %d, closed connections %d", s.name, count, total, statuses, retried, duplicates, c.crashes, len(perAgent), c.flapped)
	if statuses[model.Successful] != total {
		l.Errorf("only %d of %d jobs were successful", statuses[model.Successful], total)
	}
	if duplicates > 0 {
		l.Errorf("%d duplicate results", duplicates)
	}
	if c.crashes > 0 {
		l.Errorf("agents stopped %d times and lost their other builds", c.crashes)
	}
	l.Eventually(20*time.Second, "no job stays registered", func() bool { return l.Processing() == 0 })
}

func (l *Lab) allResults() map[string][]model.Result {
	found := map[string][]model.Result{}
	for _, raw := range l.store.LRange(context.Background(), results, 0, -1).Val() {
		result, err := wire.DecodeResult([]byte(raw))
		if err != nil {
			l.Fatal(err)
		}
		id := result.BuildJobQueueItem.ID
		found[id] = append(found[id], result)
	}
	return found
}

// TestCluster runs one scenario after the other, because each one uses many
// containers at the same time. The variants with Java agents need FAULTLAB_JAVA.
func TestCluster(t *testing.T) {
	commands := map[string][]string{}
	if path := os.Getenv("FAULTLAB_GO"); path != "" {
		commands["go"] = []string{path}
	}
	if path := os.Getenv("FAULTLAB_JAVA"); path != "" {
		commands["java"] = []string{filepath.Join(os.Getenv("JAVA_HOME"), "bin", "java"), "-Xmx512m", "-jar", path}
	}
	variants := []struct {
		name  string
		count map[string]int
	}{{"go", map[string]int{"go": 20}}, {"java", map[string]int{"java": 6}}, {"mixed", map[string]int{"go": 16, "java": 4}}}
	for _, variant := range variants {
		if variant.count["go"] > 0 && commands["go"] == nil || variant.count["java"] > 0 && commands["java"] == nil {
			continue
		}
		for _, s := range clusterScenarios {
			t.Run(variant.name+"/"+s.name, func(t *testing.T) { s.run(NewLab(t, variant.name, nil), variant.count, commands) })
		}
	}
}
