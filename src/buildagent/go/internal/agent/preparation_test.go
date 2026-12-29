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

func (*lab) PrepareWhenIdle()      {}
func (*lab) InterruptPreparation() {}

// preparingLab counts how often the agent offers its free slot and takes it back.
type preparingLab struct {
	*lab
	offered, interrupted int
}

func (l *preparingLab) PrepareWhenIdle()      { l.offered++ }
func (l *preparingLab) InterruptPreparation() { l.interrupted++ }

func TestPreparationOnlyUsesAFreeSlot(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		l := &preparingLab{lab: newLab()}
		a := New(config.Config{Name: "local", Slots: 2, Timeout: time.Hour, FailureLimit: 2}, l, l)
		ctx, cancel := context.WithCancel(t.Context())
		stopped := make(chan error, 1)
		go func() { stopped <- a.Run(ctx) }()
		// expect lets the agent handle all events and compares the calls since the last step.
		expect := func(step string, offered, interrupted bool) {
			t.Helper()
			synctest.Wait()
			if l.offered > 0 != offered || l.interrupted > 0 != interrupted {
				t.Errorf("%s: offered %d times, interrupted %d times", step, l.offered, l.interrupted)
			}
			l.offered, l.interrupted = 0, 0
		}
		expect("empty queue", true, false)
		l.submit("first")
		expect("one slot is still free", true, false)
		l.submit("second")
		expect("the job needs the last slot", false, true)
		l.commands <- model.Command{Action: model.JobAvailable}
		expect("no free slot", false, false)
		l.returns <- runner.Outcome{}
		expect("a build has ended", true, false)
		l.commands <- model.Command{Action: model.Pause, Target: "local"}
		expect("pause", false, true)
		l.commands <- model.Command{Action: model.JobAvailable}
		expect("still paused", false, false)
		l.commands <- model.Command{Action: model.Resume, Target: "local"}
		expect("resume", true, false)
		cancel()
		expect("shutdown", false, true)
		if err := receive(t, stopped); err != nil {
			t.Fatal(err)
		}
	})
}
