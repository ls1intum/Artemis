package redisson

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/redis/go-redis/v9"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/redisson/wire"
)

// In addition to the queue lock, check the exact head read before decoding.
// A malformed or newer job must remain available to a compatible agent.
// Register the processing attempt before LocalVC can receive the first clone.
var claim = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + version + `' or redis.call('exists',KEYS[2]) ~= 0 then return -1 end
if redis.call('exists',KEYS[3],KEYS[4]) ~= 0 then return 0 end
if redis.call('lindex',KEYS[5],0) ~= ARGV[1] or redis.call('hexists',KEYS[6],ARGV[2]) ~= 0 then return 0 end
redis.call('hset',KEYS[6],ARGV[2],ARGV[3])
redis.call('lpop',KEYS[5])
redis.call('publish',KEYS[5]..':queue_notification',ARGV[4])
redis.call('publish',KEYS[6]..':map_notification',ARGV[5])
return 1`)

func (p *Provider) Claim(ctx context.Context, agent model.Agent) (*model.Job, error) {
	var claimed *model.Job
	err := retry(ctx, func() error {
		head, err := p.client.LIndex(ctx, queue, 0).Bytes()
		if errors.Is(err, redis.Nil) {
			return nil
		}
		if err != nil {
			return err
		}
		var queued model.Job
		if err = wire.Decode(head, &queued); err != nil {
			return fmt.Errorf("decode queue head: %w", err)
		}
		job := queued.Start(agent, time.Now().UTC())
		key, _ := wire.Encode(job.ID)
		payload, err := wire.Encode(job)
		if err != nil {
			return err
		}
		removed, err := wire.QueueEvent(false, queued)
		if err != nil {
			return err
		}
		added, err := wire.MapEvent(job.ID, nil, job)
		if err != nil {
			return err
		}
		keys := []string{schema, comparator, queueLock, mapLock(processing, key), queue, processing}
		err = p.commit(ctx, claim, keys, head, key, payload, removed, added)
		if err != nil && !errors.Is(err, model.ErrContended) {
			// A lost reply need not mean the transaction was lost.
			if current, _, readErr := readField[model.Job](ctx, p, processing, key); readErr == nil && current != nil && current.SameAttempt(job) {
				err = nil
			}
		}
		if err == nil {
			claimed = &job
		}
		return err
	})
	return claimed, err
}

var complete = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + version + `' then return -1 end
if redis.call('exists',KEYS[2]) ~= 0 then return 0 end
local current = redis.call('hget',KEYS[3],ARGV[1])
if (current or '') ~= ARGV[2] then return 0 end
redis.call('rpush',KEYS[4],ARGV[3])
redis.call('publish',KEYS[4]..':queue_notification',ARGV[4])
if current then
    redis.call('hdel',KEYS[3],ARGV[1])
    redis.call('publish',KEYS[3]..':map_notification',ARGV[5])
end
return 1`)

// Complete commits a result and removes only the processing attempt that
// produced it. Core removes an attempt before publishing a cancellation, but
// also when it gives the job to another agent. The caller decides with
// allowMissing whether a result without its attempt is still wanted. If the
// attempt disappears during the write, the result stays with the caller until
// a cancellation had time to arrive. It must not be replayed after an ambiguous
// acknowledgement.
func (p *Provider) Complete(ctx context.Context, result model.Result, allowMissing bool) (bool, error) {
	job := result.BuildJobQueueItem
	if job.CloneToken != nil {
		return false, errors.New("finished job still has a clone token")
	}
	key, _ := wire.Encode(job.ID)
	data, err := wire.Encode(result)
	if err != nil {
		return false, err
	}
	event, err := wire.QueueEvent(true, result)
	if err != nil {
		return false, err
	}
	keys := []string{schema, mapLock(processing, key), processing, results}
	published, seen := false, false
	err = retry(ctx, func() error {
		cur, raw, err := readField[model.Job](ctx, p, processing, key)
		if err != nil {
			return err
		}
		var removed []byte
		if cur != nil {
			if !cur.SameAttempt(job) {
				return nil
			}
			seen = true
			removed, err = wire.MapEvent(job.ID, *cur, nil)
			if err != nil {
				return err
			}
		} else if !allowMissing {
			return nil
		} else if seen {
			return model.ErrContended
		}
		err = p.commit(ctx, complete, keys, key, raw, data, event, removed)
		published = err == nil
		return err
	})
	return published, err
}

// A concurrent insert or removal can invalidate the client-side binary
// search. Check both neighbors, including the two ends of the queue.
var requeue = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + version + `' or redis.call('exists',KEYS[2]) ~= 0 then return -1 end
if redis.call('exists',KEYS[3],KEYS[4]) ~= 0 then return 0 end
if redis.call('hget',KEYS[5],ARGV[1]) ~= ARGV[2] then return 0 end
local pos = tonumber(ARGV[3])
if pos>0 and redis.call('lindex',KEYS[6],pos-1) ~= ARGV[4] then return 0 end
local pivot = redis.call('lindex',KEYS[6],pos)
if (pivot or '') ~= ARGV[5] then return 0 end
if pivot then
    if redis.call('linsert',KEYS[6],'before',pivot,ARGV[6])<1 then return 0 end
else
    redis.call('rpush',KEYS[6],ARGV[6])
end
redis.call('hdel',KEYS[5],ARGV[1])
redis.call('publish',KEYS[5]..':map_notification',ARGV[7])
redis.call('publish',KEYS[6]..':queue_notification',ARGV[8])
return 1`)

func (p *Provider) Requeue(ctx context.Context, job model.Job) (bool, error) {
	replacement := job.Retry(time.Now().UTC())
	key, _ := wire.Encode(job.ID)
	payload, err := wire.Encode(replacement)
	if err != nil {
		return false, err
	}
	added, err := wire.QueueEvent(true, replacement)
	if err != nil {
		return false, err
	}
	keys := []string{schema, comparator, queueLock, mapLock(processing, key), processing, queue}
	done := false
	err = retry(ctx, func() error {
		cur, raw, err := readField[model.Job](ctx, p, processing, key)
		if err != nil || cur == nil || !cur.SameAttempt(job) {
			return err
		}
		removed, err := wire.MapEvent(job.ID, *cur, nil)
		if err != nil {
			return err
		}
		i, before, after, err := p.position(ctx, replacement)
		if err != nil {
			return err
		}
		err = p.commit(ctx, requeue, keys, key, raw, i, before, after, payload, removed, added)
		done = err == nil
		return err
	})
	return done, err
}

func (p *Provider) position(ctx context.Context, job model.Job) (int64, []byte, []byte, error) {
	hi, err := p.client.LLen(ctx, queue).Result()
	if err != nil {
		return 0, nil, nil, fmt.Errorf("%w: %w", model.ErrUnavailable, err)
	}
	var lo int64
	var before, after []byte
	for lo < hi {
		i := lo + (hi-lo)/2
		raw, err := p.client.LIndex(ctx, queue, i).Bytes()
		if errors.Is(err, redis.Nil) {
			return 0, nil, nil, model.ErrContended
		}
		if err != nil {
			return 0, nil, nil, fmt.Errorf("%w: %w", model.ErrUnavailable, err)
		}
		var candidate model.Job
		if err = wire.Decode(raw, &candidate); err != nil {
			return 0, nil, nil, fmt.Errorf("cannot determine priority at queue index %d: %w", i, err)
		}
		if candidate.Compare(job) < 0 {
			lo = i + 1
			before = raw
		} else {
			hi = i
			after = raw
		}
	}
	return lo, before, after, nil
}
