package model

import "errors"

// This file holds the errors and commands that the store reports to the agent. The
// errors are fixed values that callers recognize with errors.Is, as Java callers
// recognize an exception by its class.

// ErrContended guarantees that a concurrent writer prevented the update
// before any change was made. It is safe to retry the same transition.
var ErrContended = errors.New("concurrent distributed data update")

// ErrUnavailable means that nothing was written, because reading failed or the data
// store has refused the write. This happens for example while it restarts or when its
// memory is full. It is safe to try again later.
var ErrUnavailable = errors.New("distributed data is unavailable")

// ErrMissing means that a finished job is no longer registered. Core has
// either canceled it or given it to another agent.
var ErrMissing = errors.New("job is no longer registered")

// Action is what a command asks for.
type Action uint8

// The actions. iota numbers them from 0, so JobAvailable is also the value of an
// Action that nobody has set.
const (
	JobAvailable Action = iota // a job was added to the queue
	Pause
	Resume
	Cancel
	GradleImageRanking
)

// Command is a message for the build agents. Every agent receives all of them and has to
// check the target itself.
type Command struct {
	Action Action
	Target string // the agent name for Pause and Resume, the job ID for Cancel or comma-separated images for GradleImageRanking
}
