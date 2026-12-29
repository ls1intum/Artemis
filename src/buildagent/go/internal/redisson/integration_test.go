//go:build integration

package redisson

// These tests use a real Valkey in a container. One of them also talks to a Java process that
// uses Redisson, see testdata/RedissonPeer.java.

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

// testStore starts an empty Valkey, prepares it like the core and returns a provider for it.
func testStore(t *testing.T) *Provider {
	t.Helper()
	ctx := t.Context()
	docker := func(args ...string) string {
		command := exec.Command("docker", args...)
		output, err := command.Output()
		if err != nil {
			t.Fatalf("docker %s: %v", args[0], err)
		}
		return strings.TrimSpace(string(output))
	}
	id := docker("run", "-d", "--rm", "-p", "127.0.0.1::6379", "valkey/valkey:9.2.2")
	t.Cleanup(func() { docker("rm", "-f", id) })
	address := docker("port", id, "6379/tcp")
	if !strings.HasPrefix(address, "127.0.0.1:") {
		t.Fatal("expected a disposable loopback endpoint")
	}
	provider := New(config.Redis{Address: address}, "artemis-go-test")
	t.Cleanup(func() { provider.Close() })
	// Docker opens the port before Valkey answers on it.
	for deadline := time.Now().Add(10 * time.Second); ; time.Sleep(50 * time.Millisecond) {
		err := provider.client.Ping(ctx).Err()
		if err == nil {
			break
		}
		if time.Now().After(deadline) {
			t.Fatalf("Valkey did not start: %v", err)
		}
	}
	if err := provider.client.Set(ctx, schemaKey, "2", 0).Err(); err != nil {
		t.Fatal(err)
	}
	if !errors.Is(provider.Check(ctx), ErrIncompatible) {
		t.Fatal("accepted wrong schema")
	}
	if err := provider.client.Set(ctx, schemaKey, schemaVersion, 0).Err(); err != nil {
		t.Fatal(err)
	}
	if err := provider.Check(ctx); err != nil {
		t.Fatal(err)
	}
	return provider
}

// sample returns the job of the fixtures, encoded as hexadecimal text and decoded.
func sample(t *testing.T) (string, model.Job) {
	data, err := os.ReadFile("wire/testdata/messages.txt")
	if err != nil {
		t.Fatal(err)
	}
	encoded := strings.Fields(string(data))[1]
	payload, err := hex.DecodeString(encoded)
	if err != nil {
		t.Fatal(err)
	}
	var job model.Job
	if err = wire.Decode(payload, &job); err != nil {
		t.Fatal(err)
	}
	return encoded, job
}

// The Java process and the test take turns: it prints when a phase is ready, and it waits for
// one byte before it goes on. It holds the locks of Redisson, adds a job, and waits for the
// result.
func TestRedissonPeer(t *testing.T) {
	provider := testStore(t)
	ctx, cancelCtx := context.WithTimeout(t.Context(), 45*time.Second)
	defer cancelCtx()
	classpath := os.Getenv("ARTEMIS_TEST_CLASSPATH")
	jobHex, fixture := sample(t)
	key, _ := wire.Encode(fixture.ID)
	command := exec.CommandContext(ctx, "java", "-cp", classpath, "testdata/RedissonPeer.java", provider.client.Options().Addr, jobHex, mapLock(processing, key))
	command.Stderr = os.Stderr
	output, err := command.StdoutPipe()
	if err != nil {
		t.Fatal(err)
	}
	input, err := command.StdinPipe()
	if err != nil {
		t.Fatal(err)
	}
	defer input.Close()
	if err = command.Start(); err != nil {
		t.Fatal(err)
	}
	defer func() {
		if command.ProcessState == nil {
			cancelCtx()
			command.Wait()
		}
	}()
	scanner := bufio.NewScanner(output)
	barrier := func(phase string) {
		for scanner.Scan() {
			if scanner.Text() == "ready-"+phase {
				return
			}
		}
		t.Fatalf("Java peer exited before %s", phase)
	}
	agent := model.NewAgent("go-agent", provider.member, "Go")
	registration := model.Registration{BuildAgent: agent, RunningBuildJobs: []model.Job{}, MaxNumberOfConcurrentBuildJobs: 1, Status: model.Idle}
	if err = provider.Register(ctx, registration); err != nil {
		t.Fatal(err)
	}
	if err = provider.Report(ctx, "go-agent", &model.AddressReport{AgentName: "go-agent", Addresses: model.Addresses{"127.0.0.1"}, ObservedAt: time.Now().UTC(), WithinAllowlist: true}); err != nil {
		t.Fatal(err)
	}
	for _, phase := range []string{"queue", "map"} {
		barrier(phase)
		if job, err := provider.Claim(ctx, agent); !errors.Is(err, model.ErrContended) || job != nil {
			t.Fatalf("ignored %s lock: %v", phase, err)
		}
		fmt.Fprint(input, "x")
	}
	barrier("claim")
	job, err := provider.Claim(ctx, agent)
	if err != nil || job == nil {
		t.Fatalf("missing claim: %v", err)
	}
	fmt.Fprint(input, "x")
	barrier("finish")
	result := model.Result{BuildJobQueueItem: job.Finish(model.Failed, time.Now().UTC()), BuildResult: model.BuildResult{BuildRunDate: time.Now().UTC()}, Exception: &model.Failure{Status: model.Failed, Message: "Build failed"}}
	if sent, err := provider.Complete(ctx, result, false); err != nil || !sent {
		t.Fatalf("missing completion: %v", err)
	}
	fmt.Fprint(input, "x")
	if err = command.Wait(); err != nil {
		t.Fatal(err)
	}
	if err = provider.Withdraw(ctx, "go-agent"); err != nil {
		t.Fatal(err)
	}
	if remaining := provider.client.Exists(ctx, agents, addresses, addressExpiry).Val(); remaining != 0 {
		t.Fatal("stale registration")
	}
}

// A requeued job keeps its place in the order. The attempt that was interrupted can no longer
// publish a result, and a job that cannot be read stays in the queue.
func TestRequeueAndLateResult(t *testing.T) {
	provider := testStore(t)
	ctx := t.Context()
	agent := model.NewAgent("go-agent", provider.member, "Go")
	_, job := sample(t)
	add := func(id string, priority int) {
		next := job
		next.ID, next.Priority = id, priority
		payload, err := wire.Encode(next)
		if err != nil {
			t.Fatal(err)
		}
		if err = provider.client.RPush(ctx, queue, payload).Err(); err != nil {
			t.Fatal(err)
		}
	}
	add("original", 5)
	active, err := provider.Claim(ctx, agent)
	if err != nil || active == nil {
		t.Fatalf("claim: %v", err)
	}
	add("first", 1)
	add("last", 10)
	if ok, err := provider.Requeue(ctx, *active); !ok || err != nil {
		t.Fatalf("requeue: %v", err)
	}
	var order []string
	for range 3 {
		current, err := provider.Claim(ctx, agent)
		if err != nil || current == nil {
			t.Fatalf("claim: %v", err)
		}
		order = append(order, current.ID)
		if current.ID == "original" && (current.RetryCount != active.RetryCount+1 || model.Value(current.CloneToken) != model.Value(active.CloneToken)) {
			t.Fatal("lost retry state")
		}
	}
	if !slices.Equal(order, []string{"first", "original", "last"}) {
		t.Fatalf("priority order: %v", order)
	}
	late := model.Result{BuildJobQueueItem: active.Finish(model.Successful, time.Now().UTC()), BuildResult: model.BuildResult{BuildRunDate: time.Now().UTC()}}
	if ok, err := provider.Complete(ctx, late, true); ok || err != nil {
		t.Fatalf("superseded attempt: %v", err)
	}
	if provider.client.LLen(ctx, results).Val() != 0 || provider.client.HLen(ctx, processing).Val() != 3 {
		t.Fatal("late result changed state")
	}
	if err := provider.client.RPush(ctx, queue, "invalid input").Err(); err != nil {
		t.Fatal(err)
	}
	if _, err := provider.Claim(ctx, agent); err == nil || provider.client.LLen(ctx, queue).Val() != 1 {
		t.Fatal("bad job was lost")
	}
}

// removeOnWrite removes all attempts right before the first script runs. It is a hook of the
// Redis client, which can add its own work to every command.
type removeOnWrite struct {
	once   sync.Once
	remove func()
}

// DialHook changes nothing, but the interface needs it.
func (hook *removeOnWrite) DialHook(next redis.DialHook) redis.DialHook { return next }

// ProcessPipelineHook changes nothing, but the interface needs it.
func (hook *removeOnWrite) ProcessPipelineHook(next redis.ProcessPipelineHook) redis.ProcessPipelineHook {
	return next
}

// ProcessHook watches for the command that runs a script.
func (hook *removeOnWrite) ProcessHook(next redis.ProcessHook) redis.ProcessHook {
	return func(ctx context.Context, command redis.Cmder) error {
		if command.Name() == "evalsha" {
			hook.once.Do(hook.remove)
		}
		return next(ctx, command)
	}
}

// The core removes an attempt when it cancels the job. The result is only accepted after the
// cancellation has arrived, no matter when the attempt was removed.
func TestResultOfRemovedAttempt(t *testing.T) {
	provider := testStore(t)
	ctx := t.Context()
	_, job := sample(t)
	payload, err := wire.Encode(job)
	if err != nil {
		t.Fatal(err)
	}
	if err = provider.client.RPush(ctx, queue, payload).Err(); err != nil {
		t.Fatal(err)
	}
	active, err := provider.Claim(ctx, model.NewAgent("go-agent", provider.member, "Go"))
	if err != nil || active == nil {
		t.Fatalf("claim: %v", err)
	}
	result := model.Result{BuildJobQueueItem: active.Finish(model.Successful, time.Now().UTC()), BuildResult: model.BuildResult{BuildRunDate: time.Now().UTC()}}
	admin := redis.NewClient(provider.client.Options())
	defer admin.Close()
	provider.client.AddHook(&removeOnWrite{remove: func() { admin.Del(ctx, processing) }})
	for _, when := range []string{"during", "before"} {
		if ok, err := provider.Complete(ctx, result, false); ok || !errors.Is(err, model.ErrMissing) || provider.client.LLen(ctx, results).Val() != 0 {
			t.Fatalf("attempt removed %s the write: %v %v", when, ok, err)
		}
	}
	if ok, err := provider.Complete(ctx, result, true); !ok || err != nil || provider.client.LLen(ctx, results).Val() != 1 {
		t.Fatalf("canceled attempt: %v %v", ok, err)
	}
}

// Sweep only removes the registration of a process that is gone. The second part sends one
// command of each kind.
func TestSweepAndCommandSubscription(t *testing.T) {
	provider := testStore(t)
	ctx, cancelCtx := context.WithTimeout(t.Context(), 20*time.Second)
	defer cancelCtx()
	commands, err := provider.Subscribe(ctx)
	if err != nil {
		t.Fatal(err)
	}
	agent := model.NewAgent("go-agent", provider.member, "Go")
	if err = provider.Register(ctx, model.Registration{BuildAgent: agent, RunningBuildJobs: []model.Job{}, Status: model.Idle}); err != nil {
		t.Fatal(err)
	}
	key, _ := wire.Encode("java-agent")
	stale, err := wire.Encode(model.Registration{BuildAgent: model.NewAgent("java-agent", "artemis-dead", "old"), RunningBuildJobs: []model.Job{}, Status: model.Idle})
	if err != nil {
		t.Fatal(err)
	}
	if err = provider.client.HSet(ctx, agents, string(key), stale, "unknown", "bad").Err(); err != nil {
		t.Fatal(err)
	}
	if err = provider.Sweep(ctx); err != nil {
		t.Fatal(err)
	}
	if provider.client.HExists(ctx, agents, string(key)).Val() || provider.client.HLen(ctx, agents).Val() != 2 {
		t.Fatal("sweep removed a live or unreadable registration")
	}
	_, job := sample(t)
	for _, test := range []struct {
		channel string
		want    model.Command
	}{
		{queue + queueEvents, model.Command{Action: model.JobAvailable}},
		{pauseTopic, model.Command{Action: model.Pause, Target: "go-agent"}},
		{resumeTopic, model.Command{Action: model.Resume, Target: "go-agent"}},
		{cancelTopic, model.Command{Action: model.Cancel, Target: job.ID}},
	} {
		payload, err := wire.Encode(test.want.Target)
		if test.want.Action == model.JobAvailable {
			payload, err = wire.QueueEvent(true, job)
		}
		if err != nil {
			t.Fatal(err)
		}
		if err = provider.client.Publish(ctx, test.channel, payload).Err(); err != nil {
			t.Fatal(err)
		}
		select {
		case got := <-commands:
			if got != test.want {
				t.Fatalf("expected %+v, got %+v", test.want, got)
			}
		case <-ctx.Done():
			t.Fatalf("missing notification on %s", test.channel)
		}
	}
}
