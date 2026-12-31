package redisson

import (
	"bytes"
	"context"
	"encoding/binary"
	"errors"
	"fmt"
	"log/slog"
	"strings"
	"time"

	"github.com/redis/go-redis/v9"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson/wire"
)

// This file reads and changes the shared maps. A Redisson map is a Redis hash, whose
// field names and values are the encoded Java keys and values. After a change the
// Java nodes expect a message, because their listeners depend on it.

// readField reads the value of one encoded key. It returns the decoded and the raw
// value, or nil for both if the key does not exist. The raw value lets a script check
// later that nobody has changed it. T is the Go type of the value.
func readField[T any](ctx context.Context, provider *Provider, name string, key []byte) (*T, []byte, error) {
	raw, err := provider.client.HGet(ctx, name, string(key)).Bytes()
	if errors.Is(err, redis.Nil) {
		return nil, nil, nil
	}
	if err != nil {
		return nil, nil, fmt.Errorf("%w: %w", model.ErrUnavailable, err)
	}
	body := raw
	if name == addresses {
		// RedissonMapCache packs max-idle (double), length (unsigned
		// long), value. Address entries use a TTL and no idle timeout.
		if len(raw) < 16 || binary.LittleEndian.Uint64(raw[8:]) != uint64(len(raw)-16) {
			return nil, nil, errors.New("invalid address report")
		}
		body = raw[16:]
	}
	var value T
	if err = wire.Decode(body, &value); err != nil {
		return nil, nil, fmt.Errorf("read %s: %w", name, err)
	}
	return &value, raw, nil
}

// readMap reads all entries of a map. It skips an entry that it cannot decode,
// because one from another version must not stop the agent.
func readMap[T any](ctx context.Context, provider *Provider, name string) (map[string]T, error) {
	entries, err := provider.client.HGetAll(ctx, name).Result()
	if err != nil {
		return nil, err
	}
	values := make(map[string]T, len(entries))
	for rawKey, rawValue := range entries {
		var field string
		var value T
		if wire.Decode([]byte(rawKey), &field) != nil || wire.Decode([]byte(rawValue), &value) != nil {
			slog.Warn("ignoring unreadable distributed entry", "map", name)
			continue
		}
		values[field] = value
	}
	return values, nil
}

// editScript replaces or removes one map entry and tells the listeners. It does
// nothing if the entry is locked or not the one that was read before.
//
// KEYS are the schema, the lock and the map. The address map also needs its expiry
// times and the map of the agents. ARGV are the key, the old raw value, the new value
// or an empty text to remove the entry, the event for the listeners, and the raw
// registration of the agent that an address belongs to.
var editScript = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + schemaVersion + `' then return -1 end
if redis.call('exists',KEYS[2]) ~= 0 then return 0 end
if (redis.call('hget',KEYS[3],ARGV[1]) or '') ~= ARGV[2] then return 0 end
if #KEYS==5 and redis.call('hget',KEYS[5],ARGV[1]) ~= ARGV[5] then return 0 end
if ARGV[3]=='' then
    redis.call('hdel',KEYS[3],ARGV[1])
    if #KEYS==5 then redis.call('zrem',KEYS[4],ARGV[1]) end
elseif #KEYS==5 then
    local now=redis.call('time')
    local deadline=now[1]*1000+math.floor(now[2]/1000)+300000
    redis.call('zadd',KEYS[4],deadline,ARGV[1])
    redis.call('hset',KEYS[3],ARGV[1],struct.pack('dLc0',0,string.len(ARGV[3]),ARGV[3]))
else
    redis.call('hset',KEYS[3],ARGV[1],ARGV[3])
end
redis.call('publish',KEYS[3]..':map_notification',ARGV[4])
return 1`)

// editField replaces the value of a key, or removes it if next is nil. The function
// allow gets the current value and decides whether the change may happen. An address
// also needs the raw registration of its owner, so that an agent cannot leave a
// report after it has been removed.
func editField[T any](ctx context.Context, provider *Provider, name, field string, next *T, owner []byte, allow func(*T) (bool, error)) error {
	key, _ := wire.Encode(field)
	keys := []string{schemaKey, mapLock(name, key), name}
	if name == addresses {
		keys = append(keys, addressExpiry, agents)
	}
	var data []byte
	if next != nil {
		var err error
		data, err = wire.Encode(next)
		if err != nil {
			return err
		}
	}
	return retry(ctx, func() error {
		old, raw, err := readField[T](ctx, provider, name, key)
		if err != nil {
			return err
		}
		ok, err := allow(old)
		if !ok || err != nil {
			return err
		}
		// Nothing would change. An address is written again to extend its lifetime.
		if old == nil && next == nil || name != addresses && bytes.Equal(data, raw) {
			return nil
		}
		// Copy the values only if they exist. A nil pointer in an any variable is
		// not equal to nil, and MapEvent compares with nil.
		var previous, value any
		if old != nil {
			previous = *old
		}
		if next != nil {
			value = *next
		}
		event, err := wire.MapEvent(field, previous, value)
		if err != nil {
			return err
		}
		return provider.commit(ctx, editScript, keys, key, raw, data, event, owner)
	})
}

// members returns the client names of all connected Artemis processes. It fails if
// this process is not among them, because the list must then be incomplete.
func (provider *Provider) members(ctx context.Context) (map[string]bool, error) {
	clients, err := provider.client.ClientList(ctx).Result()
	if err != nil {
		return nil, err
	}
	live := map[string]bool{}
	for _, field := range strings.Fields(clients) {
		name, ok := strings.CutPrefix(field, "name=")
		if ok && strings.HasPrefix(strings.ToLower(name), "artemis") {
			live[name] = true
		}
	}
	if !live[provider.member] {
		return nil, errors.New("incomplete Redis membership snapshot")
	}
	return live, nil
}

// ErrDuplicateName means that a running agent already uses the short name.
var ErrDuplicateName = errors.New("another process has registered this build agent name")

// Register writes the entry of this agent. It replaces the entry of an earlier
// process with the same name only if that process is no longer connected.
func (provider *Provider) Register(ctx context.Context, registration model.Registration) error {
	name := model.Value(registration.BuildAgent.Name)
	return editField(ctx, provider, agents, name, &registration, nil, func(old *model.Registration) (bool, error) {
		if old != nil && model.Value(old.BuildAgent.MemberAddress) != provider.member {
			live, err := provider.members(ctx)
			if err != nil {
				return false, err
			}
			if live[model.Value(old.BuildAgent.MemberAddress)] {
				return false, ErrDuplicateName
			}
		}
		return true, nil
	})
}

// Report publishes the address of this agent for five minutes, or removes it if the
// report is nil. It does nothing if the name is not registered for this process.
func (provider *Provider) Report(ctx context.Context, name string, report *model.AddressReport) error {
	key, _ := wire.Encode(name)
	owner, raw, err := readField[model.Registration](ctx, provider, agents, key)
	if err != nil || owner == nil || model.Value(owner.BuildAgent.MemberAddress) != provider.member {
		return err
	}
	return editField(ctx, provider, addresses, name, report, raw, func(*model.AddressReport) (bool, error) { return true, nil })
}

// downloadScript adds an entry that expires after two hours, like the one of the Java agent.
// Nobody else writes the key of an attempt, and no node listens to this map. So the script
// needs neither the lock nor a notification.
//
// KEYS are the schema, the map and its expiry times. ARGV are the key and the value.
var downloadScript = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + schemaVersion + `' then return -1 end
local now=redis.call('time')
redis.call('zadd',KEYS[3],now[1]*1000+math.floor(now[2]/1000)+7200000,ARGV[1])
redis.call('hset',KEYS[2],ARGV[1],struct.pack('dLc0',0,string.len(ARGV[2]),ARGV[2]))
return 1`)

// ReportDownloads publishes what a build has downloaded. The key contains the retry count, as
// in DistributedDataAccessService.buildDownloadsKey, so that attempts do not mix.
func (provider *Provider) ReportDownloads(ctx context.Context, job model.Job, report model.Downloads) error {
	key, err := wire.Encode(fmt.Sprintf("%s:%d", job.ID, job.RetryCount))
	if err != nil {
		return err
	}
	data, err := wire.Encode(report)
	if err != nil {
		return err
	}
	return provider.commit(ctx, downloadScript, []string{schemaKey, downloads, downloadExpiry}, key, data)
}

// unregister removes the entry of an agent if it belongs to the given process, and
// only if this is our own process or one that is no longer connected.
func (provider *Provider) unregister(ctx context.Context, name, member string) error {
	return editField(ctx, provider, agents, name, nil, nil, func(registration *model.Registration) (bool, error) {
		if registration == nil || model.Value(registration.BuildAgent.MemberAddress) != member {
			return false, nil
		}
		if member == provider.member {
			return true, nil
		}
		live, err := provider.members(ctx)
		return err == nil && !live[member], err
	})
}

// Withdraw removes the address and then the entry of this agent. errors.Join returns
// nil if both are nil.
func (provider *Provider) Withdraw(ctx context.Context, name string) error {
	reportErr := provider.Report(ctx, name, nil)
	return errors.Join(reportErr, provider.unregister(ctx, name, provider.member))
}

// Sweep removes the entries of processes that are no longer connected.
//
// Notify the core of a vanished process, even if this agent is paused. The
// core requeues that process's outstanding jobs on the map removal event.
func (provider *Provider) Sweep(ctx context.Context) error {
	live, err := provider.members(ctx)
	if err != nil {
		return err
	}
	registrations, err := readMap[model.Registration](ctx, provider, agents)
	if err != nil {
		return err
	}
	for name, registration := range registrations {
		member := model.Value(registration.BuildAgent.MemberAddress)
		if member != "" && !live[member] {
			if err := provider.unregister(ctx, name, member); err != nil {
				return err
			}
		}
	}
	return nil
}

// Processing returns the claimed jobs of all agents by their ID.
func (provider *Provider) Processing(ctx context.Context) (map[string]model.Job, error) {
	return readMap[model.Job](ctx, provider, processing)
}

// RemoveAttempt removes a claimed job unless it has been claimed again since then.
func (provider *Provider) RemoveAttempt(ctx context.Context, job model.Job) error {
	return editField(ctx, provider, processing, job.ID, nil, nil, func(current *model.Job) (bool, error) {
		return current != nil && current.SameAttempt(job), nil
	})
}

// ImageUsage returns when each Docker image was last used. The core writes this map.
func (provider *Provider) ImageUsage(ctx context.Context) (map[string]time.Time, error) {
	return readMap[time.Time](ctx, provider, images)
}
