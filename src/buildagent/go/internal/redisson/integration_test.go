//go:build integration

package redisson

import (
	"bufio"
	"context"
	"encoding/hex"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"slices"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/redis/go-redis/v9"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson/wire"
)

func testStore(t *testing.T) *Provider {
	t.Helper()
	ctx := t.Context()
	docker := func(args ...string) string {
		cmd := exec.Command("docker", args...)
		b, err := cmd.Output()
		if err != nil {
			t.Fatalf("docker %s: %v", args[0], err)
		}
		return strings.TrimSpace(string(b))
	}
	id := docker("run", "-d", "--rm", "-p", "127.0.0.1::6379", "valkey/valkey:9.2.2")
	t.Cleanup(func() { docker("rm", "-f", id) })
	addr := docker("port", id, "6379/tcp")
	if !strings.HasPrefix(addr, "127.0.0.1:") {
		t.Fatal("expected a disposable loopback endpoint")
	}
	p := New(config.Redis{Address: addr}, "artemis-go-test")
	t.Cleanup(func() { p.Close() })
	// Docker opens the port before Valkey answers on it.
	for deadline := time.Now().Add(10 * time.Second); ; time.Sleep(50 * time.Millisecond) {
		err := p.client.Ping(ctx).Err()
		if err == nil {
			break
		}
		if time.Now().After(deadline) {
			t.Fatalf("Valkey did not start: %v", err)
		}
	}
	if err := p.client.Set(ctx, schema, "2", 0).Err(); err != nil {
		t.Fatal(err)
	}
	if !errors.Is(p.Check(ctx), ErrIncompatible) {
		t.Fatal("accepted wrong schema")
	}
	if err := p.client.Set(ctx, schema, version, 0).Err(); err != nil {
		t.Fatal(err)
	}
	if err := p.Check(ctx); err != nil {
		t.Fatal(err)
	}
	return p
}

func sample(t *testing.T) (string, model.Job) {
	data, err := os.ReadFile("wire/testdata/messages.txt")
	if err != nil {
		t.Fatal(err)
	}
	s := strings.Fields(string(data))[1]
	b, err := hex.DecodeString(s)
	if err != nil {
		t.Fatal(err)
	}
	var job model.Job
	if err = wire.Decode(b, &job); err != nil {
		t.Fatal(err)
	}
	return s, job
}

func TestRedissonPeer(t *testing.T) {
	p := testStore(t)
	ctx, cancelCtx := context.WithTimeout(t.Context(), 45*time.Second)
	defer cancelCtx()
	cp := os.Getenv("ARTEMIS_TEST_CLASSPATH")
	jobHex, fixture := sample(t)
	key, _ := wire.Encode(fixture.ID)
	cmd := exec.CommandContext(ctx, "java", "-cp", cp, "testdata/RedissonPeer.java", p.client.Options().Addr, jobHex, mapLock(processing, key))
	cmd.Stderr = os.Stderr
	out, err := cmd.StdoutPipe()
	if err != nil {
		t.Fatal(err)
	}
	in, err := cmd.StdinPipe()
	if err != nil {
		t.Fatal(err)
	}
	defer in.Close()
	if err = cmd.Start(); err != nil {
		t.Fatal(err)
	}
	defer func() {
		if cmd.ProcessState == nil {
			cancelCtx()
			cmd.Wait()
		}
	}()
	scan := bufio.NewScanner(out)
	barrier := func(phase string) {
		for scan.Scan() {
			if scan.Text() == "ready-"+phase {
				return
			}
		}
		t.Fatalf("Java peer exited before %s", phase)
	}
	agent := model.NewAgent("go-agent", p.member, "Go")
	reg := model.Registration{BuildAgent: agent, RunningBuildJobs: []model.Job{}, MaxNumberOfConcurrentBuildJobs: 1, Status: model.Idle}
	if err = p.Register(ctx, reg); err != nil {
		t.Fatal(err)
	}
	if err = p.Report(ctx, "go-agent", &model.AddressReport{AgentName: "go-agent", Addresses: model.Addresses{"127.0.0.1"}, ObservedAt: time.Now().UTC(), WithinAllowlist: true}); err != nil {
		t.Fatal(err)
	}
	for _, phase := range []string{"queue", "map"} {
		barrier(phase)
		if job, err := p.Claim(ctx, agent); !errors.Is(err, model.ErrContended) || job != nil {
			t.Fatalf("ignored %s lock: %v", phase, err)
		}
		fmt.Fprint(in, "x")
	}
	barrier("claim")
	job, err := p.Claim(ctx, agent)
	if err != nil || job == nil {
		t.Fatalf("missing claim: %v", err)
	}
	fmt.Fprint(in, "x")
	barrier("finish")
	r := model.Result{BuildJobQueueItem: job.Finish(model.Failed, time.Now().UTC()), BuildResult: model.BuildResult{BuildRunDate: time.Now().UTC()}, Exception: &model.Failure{Status: model.Failed, Message: "Build failed"}}
	if sent, err := p.Complete(ctx, r, true); err != nil || !sent {
		t.Fatalf("missing completion: %v", err)
	}
	fmt.Fprint(in, "x")
	if err = cmd.Wait(); err != nil {
		t.Fatal(err)
	}
	if err = p.Withdraw(ctx, "go-agent"); err != nil {
		t.Fatal(err)
	}
	if n := p.client.Exists(ctx, agents, addresses, expiry).Val(); n != 0 {
		t.Fatal("stale registration")
	}
}

func TestRequeueAndLateResult(t *testing.T) {
	p := testStore(t)
	ctx := t.Context()
	agent := model.NewAgent("go-agent", p.member, "Go")
	_, job := sample(t)
	add := func(id string, priority int) {
		next := job
		next.ID, next.Priority = id, priority
		payload, err := wire.Encode(next)
		if err != nil {
			t.Fatal(err)
		}
		if err = p.client.RPush(ctx, queue, payload).Err(); err != nil {
			t.Fatal(err)
		}
	}
	add("original", 5)
	active, err := p.Claim(ctx, agent)
	if err != nil || active == nil {
		t.Fatalf("claim: %v", err)
	}
	add("first", 1)
	add("last", 10)
	if ok, err := p.Requeue(ctx, *active); !ok || err != nil {
		t.Fatalf("requeue: %v", err)
	}
	var order []string
	for range 3 {
		cur, err := p.Claim(ctx, agent)
		if err != nil || cur == nil {
			t.Fatalf("claim: %v", err)
		}
		order = append(order, cur.ID)
		if cur.ID == "original" && (cur.RetryCount != active.RetryCount+1 || model.Value(cur.CloneToken) != model.Value(active.CloneToken)) {
			t.Fatal("lost retry state")
		}
	}
	if !slices.Equal(order, []string{"first", "original", "last"}) {
		t.Fatalf("priority order: %v", order)
	}
	late := model.Result{BuildJobQueueItem: active.Finish(model.Successful, time.Now().UTC()), BuildResult: model.BuildResult{BuildRunDate: time.Now().UTC()}}
	if ok, err := p.Complete(ctx, late, true); ok || err != nil {
		t.Fatalf("superseded attempt: %v", err)
	}
	if p.client.LLen(ctx, results).Val() != 0 || p.client.HLen(ctx, processing).Val() != 3 {
		t.Fatal("late result changed state")
	}
	if err := p.client.RPush(ctx, queue, "invalid input").Err(); err != nil {
		t.Fatal(err)
	}
	if _, err := p.Claim(ctx, agent); err == nil || p.client.LLen(ctx, queue).Val() != 1 {
		t.Fatal("bad job was lost")
	}
}

// removeOnWrite removes all attempts right before the first script runs.
type removeOnWrite struct {
	once sync.Once
	do   func()
}

func (h *removeOnWrite) DialHook(next redis.DialHook) redis.DialHook { return next }
func (h *removeOnWrite) ProcessPipelineHook(next redis.ProcessPipelineHook) redis.ProcessPipelineHook {
	return next
}
func (h *removeOnWrite) ProcessHook(next redis.ProcessHook) redis.ProcessHook {
	return func(ctx context.Context, cmd redis.Cmder) error {
		if cmd.Name() == "evalsha" {
			h.once.Do(h.do)
		}
		return next(ctx, cmd)
	}
}

func TestResultOfRemovedAttempt(t *testing.T) {
	p := testStore(t)
	ctx := t.Context()
	_, job := sample(t)
	payload, err := wire.Encode(job)
	if err != nil {
		t.Fatal(err)
	}
	if err = p.client.RPush(ctx, queue, payload).Err(); err != nil {
		t.Fatal(err)
	}
	active, err := p.Claim(ctx, model.NewAgent("go-agent", p.member, "Go"))
	if err != nil || active == nil {
		t.Fatalf("claim: %v", err)
	}
	result := model.Result{BuildJobQueueItem: active.Finish(model.Successful, time.Now().UTC()), BuildResult: model.BuildResult{BuildRunDate: time.Now().UTC()}}
	admin := redis.NewClient(p.client.Options())
	defer admin.Close()
	p.client.AddHook(&removeOnWrite{do: func() { admin.Del(ctx, processing) }})
	if ok, err := p.Complete(ctx, result, true); ok || !errors.Is(err, model.ErrContended) {
		t.Fatalf("attempt removed during the write: %v %v", ok, err)
	}
	if ok, err := p.Complete(ctx, result, false); ok || err != nil || p.client.LLen(ctx, results).Val() != 0 {
		t.Fatalf("recovered attempt: %v %v", ok, err)
	}
	if ok, err := p.Complete(ctx, result, true); !ok || err != nil || p.client.LLen(ctx, results).Val() != 1 {
		t.Fatalf("canceled attempt: %v %v", ok, err)
	}
}

func TestSweepAndCommandSubscription(t *testing.T) {
	p := testStore(t)
	ctx, cancelCtx := context.WithTimeout(t.Context(), 20*time.Second)
	defer cancelCtx()
	cmds, err := p.Subscribe(ctx)
	if err != nil {
		t.Fatal(err)
	}
	agent := model.NewAgent("go-agent", p.member, "Go")
	if err = p.Register(ctx, model.Registration{BuildAgent: agent, RunningBuildJobs: []model.Job{}, Status: model.Idle}); err != nil {
		t.Fatal(err)
	}
	key, _ := wire.Encode("java-agent")
	stale, err := wire.Encode(model.Registration{BuildAgent: model.NewAgent("java-agent", "artemis-dead", "old"), RunningBuildJobs: []model.Job{}, Status: model.Idle})
	if err != nil {
		t.Fatal(err)
	}
	if err = p.client.HSet(ctx, agents, string(key), stale, "unknown", "bad").Err(); err != nil {
		t.Fatal(err)
	}
	if err = p.Sweep(ctx); err != nil {
		t.Fatal(err)
	}
	if p.client.HExists(ctx, agents, string(key)).Val() || p.client.HLen(ctx, agents).Val() != 2 {
		t.Fatal("sweep removed a live or unreadable registration")
	}
	_, job := sample(t)
	for _, test := range []struct {
		channel string
		want    model.Command
	}{
		{queue + queueEvents, model.Command{Action: model.JobAvailable}},
		{pause, model.Command{Action: model.Pause, Target: "go-agent"}},
		{resume, model.Command{Action: model.Resume, Target: "go-agent"}},
		{cancel, model.Command{Action: model.Cancel, Target: job.ID}},
	} {
		payload, err := wire.Encode(test.want.Target)
		if test.want.Action == model.JobAvailable {
			payload, err = wire.QueueEvent(true, job)
		}
		if err != nil {
			t.Fatal(err)
		}
		if err = p.client.Publish(ctx, test.channel, payload).Err(); err != nil {
			t.Fatal(err)
		}
		select {
		case got := <-cmds:
			if got != test.want {
				t.Fatalf("expected %+v, got %+v", test.want, got)
			}
		case <-ctx.Done():
			t.Fatalf("missing notification on %s", test.channel)
		}
	}
}
