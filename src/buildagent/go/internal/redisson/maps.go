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
		if old == nil && next == nil || name != addresses && bytes.Equal(data, raw) {
			return nil
		}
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

var ErrDuplicateName = errors.New("another process has registered this build agent name")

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

func (provider *Provider) Report(ctx context.Context, name string, report *model.AddressReport) error {
	key, _ := wire.Encode(name)
	owner, raw, err := readField[model.Registration](ctx, provider, agents, key)
	if err != nil || owner == nil || model.Value(owner.BuildAgent.MemberAddress) != provider.member {
		return err
	}
	return editField(ctx, provider, addresses, name, report, raw, func(*model.AddressReport) (bool, error) { return true, nil })
}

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

func (provider *Provider) Withdraw(ctx context.Context, name string) error {
	reportErr := provider.Report(ctx, name, nil)
	return errors.Join(reportErr, provider.unregister(ctx, name, provider.member))
}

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

func (provider *Provider) Processing(ctx context.Context) (map[string]model.Job, error) {
	return readMap[model.Job](ctx, provider, processing)
}

func (provider *Provider) RemoveAttempt(ctx context.Context, job model.Job) error {
	return editField(ctx, provider, processing, job.ID, nil, nil, func(current *model.Job) (bool, error) {
		return current != nil && current.SameAttempt(job), nil
	})
}

func (provider *Provider) ImageUsage(ctx context.Context) (map[string]time.Time, error) {
	return readMap[time.Time](ctx, provider, images)
}
