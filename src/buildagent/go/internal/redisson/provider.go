// Package redisson is the distributed data adapter for the standalone
// agent. All knowledge of Redis, Redisson keys and binary formats stays here.
package redisson

import (
	"context"
	"crypto/tls"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"fmt"
	"log/slog"
	"math/bits"
	"strings"
	"time"

	"github.com/minio/highwayhash"
	"github.com/redis/go-redis/v9"

	"github.com/ls1intum/Artemis/buildagent/internal/config"
	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson/wire"
)

// The Redis keys and channels of the schema that the core creates. Redisson derives
// some of them from the name of a collection: the locks, the notifications and the
// expiry times. The braces only matter for a Redis Cluster, where they decide which
// node holds a key.
const (
	schemaKey       = "artemis:distributed-data-schema"
	schemaVersion   = "3"
	prefix          = "artemis:v" + schemaVersion + ":"
	queue           = prefix + "{buildJobQueue}"
	queueLock       = "redisson_sortedset_lock:" + queue
	queueComparator = queue + ":redisson_sortedset_comparator"
	processing      = prefix + "{processingJobs}"
	results         = prefix + "{buildResultQueue}"
	agents          = prefix + "{buildAgentInformation}"
	addresses       = prefix + "{buildAgentReportedAddresses}"
	addressExpiry   = "redisson__timeout__set:" + addresses
	images          = prefix + "{dockerImageCleanupInfo}"
	queueEvents     = ":queue_notification"
	mapEvents       = ":map_notification"
	pauseTopic      = prefix + "{pauseBuildAgentTopic}"
	resumeTopic     = prefix + "{resumeBuildAgentTopic}"
	cancelTopic     = prefix + "{canceledBuildJobsTopic}"
	rankingTopic    = prefix + "{gradleImageRankingTopic}"
)

// Provider implements agent.DistributedDataProvider. Every change of shared data is
// one Lua script, which Redis runs without any other command in between.
type Provider struct {
	client *redis.Client
	member string // the client name of this process, by which others recognize it
}

// New creates a provider. It connects with the first command.
func New(settings config.Redis, member string) *Provider {
	options := &redis.Options{
		Addr: settings.Address, Username: settings.Username, Password: settings.Password, DB: settings.Database, ClientName: member,
		// Never replay a mutation after an ambiguous connection failure.
		MaxRetries: -1, MinIdleConns: 1, Protocol: 2, ContextTimeoutEnabled: true,
		// A result holds up to 64 MB of reports. An expired timeout leaves the
		// write ambiguous and stops the agent.
		ReadTimeout: 30 * time.Second, WriteTimeout: 30 * time.Second,
	}
	if settings.TLS {
		options.TLSConfig = &tls.Config{MinVersion: tls.VersionTLS12}
	}
	return &Provider{client: redis.NewClient(options), member: member}
}

// Close ends the connections. Redis then no longer lists this process, so other
// members can remove its registration.
func (provider *Provider) Close() error { return provider.client.Close() }

// ErrIncompatible means that this agent can never work with the data store.
var ErrIncompatible = errors.New("incompatible distributed data configuration")

// Check returns nil if the core has prepared the store for this agent. All errors
// except ErrIncompatible can go away, so the caller tries again.
//
// The atomic claim spans two different hash tags. A Redis Cluster would
// reject it. The core owns migrations and the natural-order priority queue.
func (provider *Provider) Check(ctx context.Context) error {
	info, err := provider.client.Info(ctx, "server").Result()
	if err != nil {
		return err
	}
	if !strings.Contains(info, "redis_mode:standalone") && !strings.Contains(info, "server_mode:standalone") {
		return fmt.Errorf("%w: expected standalone Redis or Valkey", ErrIncompatible)
	}
	currentVersion, err := provider.client.Get(ctx, schemaKey).Result()
	if errors.Is(err, redis.Nil) {
		return errors.New("waiting for Artemis to initialize distributed data")
	}
	if err != nil {
		return err
	}
	if currentVersion != schemaVersion {
		return fmt.Errorf("%w: expected schema %s", ErrIncompatible, schemaVersion)
	}
	comparators, err := provider.client.Exists(ctx, queueComparator).Result()
	if err != nil {
		return err
	}
	if comparators != 0 {
		return fmt.Errorf("%w: custom queue comparator", ErrIncompatible)
	}
	return nil
}

// mapLock returns the name of the lock that a Java node holds while it changes the
// entry with this encoded key. The name has to be exactly the one of Redisson.
//
// RedissonObject.getLockByMapKey uses Hash.hash128toBase64. The four key
// words are little endian in HighwayHash, the two result words big endian
// in Netty's Unpooled.copyLong. The hash input includes Kryo's class byte.
func mapLock(name string, key []byte) string {
	var secret [32]byte
	for i, word := range []int64{-7046029254386353131, -892627106017720268, 1189556596181725777, -545944830069338475} {
		binary.LittleEndian.PutUint64(secret[8*i:], uint64(word))
	}
	hash := highwayhash.Sum128(key, secret[:])
	for i := 0; i < 16; i += 8 {
		binary.LittleEndian.PutUint64(hash[i:], bits.ReverseBytes64(binary.LittleEndian.Uint64(hash[i:])))
	}
	// RawStdEncoding is Base64 without padding.
	return name + ":" + base64.RawStdEncoding.EncodeToString(hash[:]) + ":lock"
}

// retry repeats an operation up to eight times while others change the same data.
// The waits double from 2 to 64 milliseconds.
//
// A script checks the exact Redisson lock names *inside* the atomic write.
// We never acquire a lease or need to wake Java lock waiters. Bounded waits
// let the event loop return to cancellation and pause even under contention.
func retry(ctx context.Context, operation func() error) error {
	for i := 0; i < 8; i++ {
		err := operation()
		if !errors.Is(err, model.ErrContended) {
			return err
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(time.Duration(min(2<<i, 64)) * time.Millisecond):
		}
	}
	return model.ErrContended
}

// rejected tells whether the store has refused a script before it changed anything, for
// example because its memory is full or it cannot save to its disk.
//
// The store checks these conditions before a script starts, or at its first write, but
// never after one. Any other error can also come from the middle of a script.
func rejected(err error) bool {
	for _, code := range []string{"OOM ", "MISCONF ", "READONLY ", "LOADING ", "MASTERDOWN ", "NOREPLICAS ", "BUSY "} {
		if redis.HasErrorPrefix(err, code) {
			return true
		}
	}
	return false
}

// commit runs a script. All scripts here return 1 for success, 0 if somebody else
// holds a lock or has changed the data, and -1 if the store does not fit this agent.
func (provider *Provider) commit(ctx context.Context, script *redis.Script, keys []string, args ...any) error {
	status, err := script.Run(ctx, provider.client, keys, args...).Int()
	if rejected(err) {
		return fmt.Errorf("%w: %w", model.ErrUnavailable, err)
	}
	if err != nil {
		return err
	}
	switch status {
	case 1:
		return nil
	case -1:
		return ErrIncompatible
	default:
		return model.ErrContended
	}
}

// Subscribe returns a channel with the commands of the core and a wakeup when a job is
// added to the queue. A goroutine fills it until ctx is canceled or the subscription ends,
// and then closes it.
func (provider *Provider) Subscribe(ctx context.Context) (<-chan model.Command, error) {
	subscription := provider.client.Subscribe(ctx, pauseTopic, resumeTopic, cancelTopic, rankingTopic, queue+queueEvents)
	if _, err := subscription.Receive(ctx); err != nil {
		subscription.Close()
		return nil, err
	}
	commands := make(chan model.Command, 64)
	go func() {
		defer close(commands)
		defer subscription.Close()
		messages := subscription.Channel()
		// The queue channel is missing here. A map returns the zero value for a
		// missing key, which is JobAvailable.
		actions := map[string]model.Action{pauseTopic: model.Pause, resumeTopic: model.Resume, cancelTopic: model.Cancel, rankingTopic: model.GradleImageRanking}
		for {
			select {
			case <-ctx.Done():
				return
			case message, ok := <-messages:
				if !ok {
					return
				}
				command := model.Command{Action: actions[message.Channel]}
				if command.Action == model.JobAvailable {
					// Queue notifications contain the whole job. Only the ADD
					// is a wakeup, never trust the payload as a claim.
					if !wire.IsQueueAdd([]byte(message.Payload)) {
						continue
					}
					// Drop the wakeup if the channel is full. The agent has
					// enough others waiting, and default avoids a wait here.
					select {
					case commands <- command:
					default:
					}
					continue
				}
				if err := wire.Decode([]byte(message.Payload), &command.Target); err != nil {
					slog.Warn("invalid agent command", "error", err)
					continue
				}
				select {
				case commands <- command:
				case <-ctx.Done():
					return
				}
			}
		}
	}()
	return commands, nil
}

// AnnounceGradlePool shares an ephemeral hint with the scheduler and the other agents.
func (provider *Provider) AnnounceGradlePool(ctx context.Context, message string) error {
	data, err := wire.Encode(message)
	if err != nil {
		return err
	}
	return provider.client.Publish(ctx, rankingTopic, data).Err()
}
