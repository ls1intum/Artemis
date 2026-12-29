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
)

type Provider struct {
	client *redis.Client
	member string
}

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

func (provider *Provider) Close() error { return provider.client.Close() }

var ErrIncompatible = errors.New("incompatible distributed data configuration")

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
	return name + ":" + base64.RawStdEncoding.EncodeToString(hash[:]) + ":lock"
}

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

func (provider *Provider) commit(ctx context.Context, script *redis.Script, keys []string, args ...any) error {
	status, err := script.Run(ctx, provider.client, keys, args...).Int()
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

func (provider *Provider) Subscribe(ctx context.Context) (<-chan model.Command, error) {
	subscription := provider.client.Subscribe(ctx, pauseTopic, resumeTopic, cancelTopic, queue+queueEvents)
	if _, err := subscription.Receive(ctx); err != nil {
		subscription.Close()
		return nil, err
	}
	commands := make(chan model.Command, 64)
	go func() {
		defer close(commands)
		defer subscription.Close()
		messages := subscription.Channel()
		actions := map[string]model.Action{pauseTopic: model.Pause, resumeTopic: model.Resume, cancelTopic: model.Cancel}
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
