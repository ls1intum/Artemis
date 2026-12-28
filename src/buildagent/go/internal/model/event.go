package model

import "errors"

// ErrContended guarantees that a concurrent writer prevented the update
// before any change was made. It is safe to retry the same transition.
var ErrContended = errors.New("concurrent distributed data update")

// ErrUnavailable means that reading failed before anything was written, for
// example while the data store restarts. It is safe to try again later.
var ErrUnavailable = errors.New("distributed data is unavailable")

// ErrMissing means that a finished job is no longer registered. Core has
// either canceled it or given it to another agent.
var ErrMissing = errors.New("job is no longer registered")

type Action uint8

const (
	JobAvailable Action = iota
	Pause
	Resume
	Cancel
)

type Command struct {
	Action Action
	Target string
}
