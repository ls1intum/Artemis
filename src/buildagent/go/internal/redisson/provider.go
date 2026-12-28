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
	schema      = "artemis:distributed-data-schema"
	version     = "3"
	prefix      = "artemis:v" + version + ":"
	queue       = prefix + "{buildJobQueue}"
	queueLock   = "redisson_sortedset_lock:" + queue
	comparator  = queue + ":redisson_sortedset_comparator"
	processing  = prefix + "{processingJobs}"
	results     = prefix + "{buildResultQueue}"
	agents      = prefix + "{buildAgentInformation}"
	addresses   = prefix + "{buildAgentReportedAddresses}"
	expiry      = "redisson__timeout__set:" + addresses
	images      = prefix + "{dockerImageCleanupInfo}"
	queueEvents = ":queue_notification"
	mapEvents   = ":map_notification"
	pause       = prefix + "{pauseBuildAgentTopic}"
	resume      = prefix + "{resumeBuildAgentTopic}"
	cancel      = prefix + "{canceledBuildJobsTopic}"
)

type Provider struct {
	client *redis.Client
	member string
}

func New(c config.Redis, member string) *Provider {
	options := &redis.Options{
		Addr: c.Address, Username: c.Username, Password: c.Password, DB: c.DB, ClientName: member,
		// Never replay a mutation after an ambiguous connection failure.
		MaxRetries: -1, MinIdleConns: 1, Protocol: 2, ContextTimeoutEnabled: true,
		// A result holds up to 64 MB of reports. An expired timeout leaves the
		// write ambiguous and stops the agent.
		ReadTimeout: 30 * time.Second, WriteTimeout: 30 * time.Second,
	}
	if c.TLS {
		options.TLSConfig = &tls.Config{MinVersion: tls.VersionTLS12}
	}
	return &Provider{client: redis.NewClient(options), member: member}
}

func (p *Provider) Close() error { return p.client.Close() }

var ErrIncompatible = errors.New("incompatible distributed data configuration")

// The atomic claim spans two different hash tags. A Redis Cluster would
// reject it. The core owns migrations and the natural-order priority queue.
func (p *Provider) Check(ctx context.Context) error {
	info, err := p.client.Info(ctx, "server").Result()
	if err != nil {
		return err
	}
	if !strings.Contains(info, "redis_mode:standalone") && !strings.Contains(info, "server_mode:standalone") {
		return fmt.Errorf("%w: expected standalone Redis or Valkey", ErrIncompatible)
	}
	v, err := p.client.Get(ctx, schema).Result()
	if errors.Is(err, redis.Nil) {
		return errors.New("waiting for Artemis to initialize distributed data")
	}
	if err != nil {
		return err
	}
	if v != version {
		return fmt.Errorf("%w: expected schema %s", ErrIncompatible, version)
	}
	n, err := p.client.Exists(ctx, comparator).Result()
	if err != nil {
		return err
	}
	if n != 0 {
		return fmt.Errorf("%w: custom queue comparator", ErrIncompatible)
	}
	return nil
}

// RedissonObject.getLockByMapKey uses Hash.hash128toBase64. The four key
// words are little endian in HighwayHash, the two result words big endian
// in Netty's Unpooled.copyLong. The hash input includes Kryo's class byte.
func mapLock(name string, key []byte) string {
	var secret [32]byte
	for i, n := range []int64{-7046029254386353131, -892627106017720268, 1189556596181725777, -545944830069338475} {
		binary.LittleEndian.PutUint64(secret[8*i:], uint64(n))
	}
	h := highwayhash.Sum128(key, secret[:])
	for i := 0; i < 16; i += 8 {
		binary.LittleEndian.PutUint64(h[i:], bits.ReverseBytes64(binary.LittleEndian.Uint64(h[i:])))
	}
	return name + ":" + base64.RawStdEncoding.EncodeToString(h[:]) + ":lock"
}

// A script checks the exact Redisson lock names *inside* the atomic write.
// We never acquire a lease or need to wake Java lock waiters. Bounded waits
// let the event loop return to cancellation and pause even under contention.
func retry(ctx context.Context, fn func() error) error {
	for i := 0; i < 8; i++ {
		err := fn()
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

func (p *Provider) commit(ctx context.Context, script *redis.Script, keys []string, args ...any) error {
	n, err := script.Run(ctx, p.client, keys, args...).Int()
	if err != nil {
		return err
	}
	switch n {
	case 1:
		return nil
	case -1:
		return ErrIncompatible
	default:
		return model.ErrContended
	}
}

func (p *Provider) Subscribe(ctx context.Context) (<-chan model.Command, error) {
	sub := p.client.Subscribe(ctx, pause, resume, cancel, queue+queueEvents)
	if _, err := sub.Receive(ctx); err != nil {
		sub.Close()
		return nil, err
	}
	out := make(chan model.Command, 64)
	go func() {
		defer close(out)
		defer sub.Close()
		in := sub.Channel()
		actions := map[string]model.Action{pause: model.Pause, resume: model.Resume, cancel: model.Cancel}
		for {
			select {
			case <-ctx.Done():
				return
			case msg, ok := <-in:
				if !ok {
					return
				}
				cmd := model.Command{Action: actions[msg.Channel]}
				if cmd.Action == model.JobAvailable {
					// Queue notifications contain the whole job. Only the ADD
					// is a wakeup, never trust the payload as a claim.
					if !wire.IsQueueAdd([]byte(msg.Payload)) {
						continue
					}
					select {
					case out <- cmd:
					default:
					}
					continue
				}
				if err := wire.Decode([]byte(msg.Payload), &cmd.Target); err != nil {
					slog.Warn("invalid agent command", "error", err)
					continue
				}
				select {
				case out <- cmd:
				case <-ctx.Done():
					return
				}
			}
		}
	}()
	return out, nil
}
