package agent

import (
	"context"
	"testing"
	"testing/synctest"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

// PrepareWhenIdle ignores the offer, because most tests are not about preparations.
func (*testLab) PrepareWhenIdle() bool { return false }

// InterruptPreparation has nothing to stop.
func (*testLab) InterruptPreparation() {}

// preparingLab counts how often the agent offers its free slot and takes it back.
type preparingLab struct {
	*testLab
	offered, interrupted int
}

// PrepareWhenIdle counts an offered slot.
func (counter *preparingLab) PrepareWhenIdle() bool { counter.offered++; return true }

// InterruptPreparation counts a slot that was taken back.
func (counter *preparingLab) InterruptPreparation() { counter.interrupted++ }

// The agent offers a slot only if it is free and the queue is empty, and takes it back
// for the last slot, a pause and the end.
func TestPreparationOnlyUsesAFreeSlot(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		counter := &preparingLab{testLab: newLab()}
		agent := New(config.Config{Name: "local", Slots: 2, Timeout: time.Hour, FailureLimit: 2}, counter, counter)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- agent.Run(ctx) }()
		// expect lets the agent handle all events and compares the calls since the last step.
		expect := func(step string, offered, interrupted bool) {
			t.Helper()
			synctest.Wait()
			if counter.offered > 0 != offered || counter.interrupted > 0 != interrupted {
				t.Errorf("%s: offered %d times, interrupted %d times", step, counter.offered, counter.interrupted)
			}
			counter.offered, counter.interrupted = 0, 0
		}
		expect("empty queue", true, false)
		counter.submit("first")
		expect("one slot is still free", true, false)
		counter.submit("second")
		expect("the job needs the last slot", false, true)
		counter.commands <- model.Command{Action: model.JobAvailable}
		expect("no free slot", false, false)
		counter.returns <- runner.Outcome{}
		expect("a build has ended", true, false)
		counter.commands <- model.Command{Action: model.Pause, Target: "local"}
		expect("pause", false, true)
		counter.commands <- model.Command{Action: model.JobAvailable}
		expect("still paused", false, false)
		counter.commands <- model.Command{Action: model.Resume, Target: "local"}
		expect("resume", true, false)
		cancel()
		expect("shutdown", false, true)
		if err := receive(t, stopped); err != nil {
			t.Fatal(err)
		}
	})
}
