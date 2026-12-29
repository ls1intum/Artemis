package redisson

import (
	"testing"

	"github.com/ls1intum/Artemis/buildagent/internal/redisson/wire"
)

// The expected name is the one that Redisson uses for this key.
func TestRedissonMapLock(t *testing.T) {
	key, err := wire.Encode("test-agent")
	if err != nil {
		t.Fatal(err)
	}
	if got := mapLock(agents, key); got != agents+":V3IBvI7FqAAYVpfc3OA2XQ:lock" {
		t.Errorf("different lock than Java: %s", got)
	}
}
