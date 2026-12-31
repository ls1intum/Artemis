package redisson

import (
	"context"
	"fmt"
	"io"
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

// reply is an error that the store has sent.
type reply string

// Error returns the text of the reply, which starts with its code.
func (text reply) Error() string { return string(text) }

// RedisError marks the type as a reply for the Redis client.
func (reply) RedisError() {}

// Only replies that guarantee that nothing was written allow a second attempt.
func TestRejectedReplies(t *testing.T) {
	for err, want := range map[error]bool{
		reply("OOM command not allowed when used memory > 'maxmemory'."):       true,
		reply("MISCONF Errors writing to the AOF file: No space left"):         true,
		reply("READONLY You can't write against a read only replica."):         true,
		reply("LOADING Valkey is loading the dataset in memory"):               true,
		reply("MASTERDOWN Link with MASTER is down"):                           true,
		reply("NOREPLICAS Not enough good replicas to write."):                 true,
		reply("BUSY Valkey is busy running a script."):                         true,
		reply("BUSYGROUP Consumer Group name already exists"):                  false,
		reply("WRONGTYPE Operation against a key holding the wrong kind"):      false,
		reply("NOPERM this user has no permissions to run the 'hdel' command"): false,
		reply("ERR unknown command"):                                           false,
		io.EOF:                                                                 false,
		context.DeadlineExceeded:                                               false,
	} {
		if got := rejected(fmt.Errorf("script: %w", err)); got != want {
			t.Errorf("%v: rejected %v", err, got)
		}
	}
	if rejected(nil) {
		t.Error("rejected a success")
	}
}
