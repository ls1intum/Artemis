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

// This file moves a job between the queue, the processing map and the result queue.
// Each move is one script, so a crash in between cannot lose or duplicate a job.

// claimScript takes the first job from the queue and adds it to the processing map.
// KEYS are the schema, the comparator, the locks of the queue and of the job, the
// queue and the map. ARGV are the raw queued job, the key, the claimed job, and the
// events for the listeners of the queue and the map.
//
// In addition to the queue lock, check the exact head read before decoding.
// A malformed or newer job must remain available to a compatible agent.
// Register the processing attempt before LocalVC can receive the first clone.
var claimScript = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + schemaVersion + `' or redis.call('exists',KEYS[2]) ~= 0 then return -1 end
if redis.call('exists',KEYS[3],KEYS[4]) ~= 0 then return 0 end
if redis.call('lindex',KEYS[5],0) ~= ARGV[1] or redis.call('hexists',KEYS[6],ARGV[2]) ~= 0 then return 0 end
redis.call('hset',KEYS[6],ARGV[2],ARGV[3])
redis.call('lpop',KEYS[5])
redis.call('publish',KEYS[5]..':queue_notification',ARGV[4])
redis.call('publish',KEYS[6]..':map_notification',ARGV[5])
return 1`)

// Claim returns the first job of the queue as this agent has claimed it, or nil if
// the queue is empty or the caller yields before any queue mutation.
func (provider *Provider) Claim(ctx context.Context, agent model.Agent, yield func(model.Job) bool) (*model.Job, error) {
	var claimed *model.Job
	err := retry(ctx, func() error {
		head, err := provider.client.LIndex(ctx, queue, 0).Bytes()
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
		if yield != nil && yield(queued) {
			return nil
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
		keys := []string{schemaKey, queueComparator, queueLock, mapLock(processing, key), queue, processing}
		err = provider.commit(ctx, claimScript, keys, head, key, payload, removed, added)
		if err != nil && !errors.Is(err, model.ErrContended) {
			// A lost reply need not mean the transaction was lost.
			if current, _, readErr := readField[model.Job](ctx, provider, processing, key); readErr == nil && current != nil && current.SameAttempt(job) {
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

// completeScript appends a result to the result queue and removes the job from the
// processing map. KEYS are the schema, the lock of the job, the map and the result
// queue. ARGV are the key, the raw processing job or an empty text, the result, and
// the events for the listeners of the queue and the map.
var completeScript = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + schemaVersion + `' then return -1 end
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
// produced it. It returns false without an error if another attempt has replaced
// this one. Core also removes an attempt when it cancels the job. Only then
// the result is wanted without its attempt. It must not be replayed after an
// ambiguous acknowledgement.
func (provider *Provider) Complete(ctx context.Context, result model.Result, canceled bool) (bool, error) {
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
	keys := []string{schemaKey, mapLock(processing, key), processing, results}
	published := false
	err = retry(ctx, func() error {
		current, raw, err := readField[model.Job](ctx, provider, processing, key)
		if err != nil {
			return err
		}
		var removed []byte
		if current != nil {
			if !current.SameAttempt(job) {
				return nil
			}
			removed, err = wire.MapEvent(job.ID, *current, nil)
			if err != nil {
				return err
			}
		} else if !canceled {
			return model.ErrMissing
		}
		err = provider.commit(ctx, completeScript, keys, key, raw, data, event, removed)
		published = err == nil
		return err
	})
	return published, err
}

// requeueScript inserts a job into the queue and removes it from the processing map.
// KEYS are the schema, the comparator, the locks of the queue and of the job, the map
// and the queue. ARGV are the key, the raw processing job, the position, the raw jobs
// before and after it, the new queued job, and the events for the listeners of the
// map and the queue.
//
// A concurrent insert or removal can invalidate the client-side binary
// search. Check both neighbors, including the two ends of the queue.
var requeueScript = redis.NewScript(`
if redis.call('get',KEYS[1]) ~= '` + schemaVersion + `' or redis.call('exists',KEYS[2]) ~= 0 then return -1 end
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

// Requeue puts an interrupted job back into the queue according to its priority. It
// returns false if the job is no longer registered for this attempt.
func (provider *Provider) Requeue(ctx context.Context, job model.Job) (bool, error) {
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
	keys := []string{schemaKey, queueComparator, queueLock, mapLock(processing, key), processing, queue}
	done := false
	err = retry(ctx, func() error {
		current, raw, err := readField[model.Job](ctx, provider, processing, key)
		if err != nil || current == nil || !current.SameAttempt(job) {
			return err
		}
		removed, err := wire.MapEvent(job.ID, *current, nil)
		if err != nil {
			return err
		}
		index, before, after, err := provider.position(ctx, replacement)
		if err != nil {
			return err
		}
		err = provider.commit(ctx, requeueScript, keys, key, raw, index, before, after, payload, removed, added)
		done = err == nil
		return err
	})
	return done, err
}

// position finds the place of a job in the sorted queue with a binary search. It
// returns the index and the raw jobs before and after it, each of which is nil at the
// end of the queue. The Java nodes keep the queue sorted in the same way.
func (provider *Provider) position(ctx context.Context, job model.Job) (int64, []byte, []byte, error) {
	high, err := provider.client.LLen(ctx, queue).Result()
	if err != nil {
		return 0, nil, nil, fmt.Errorf("%w: %w", model.ErrUnavailable, err)
	}
	var low int64
	var before, after []byte
	for low < high {
		middle := low + (high-low)/2
		raw, err := provider.client.LIndex(ctx, queue, middle).Bytes()
		if errors.Is(err, redis.Nil) {
			return 0, nil, nil, model.ErrContended
		}
		if err != nil {
			return 0, nil, nil, fmt.Errorf("%w: %w", model.ErrUnavailable, err)
		}
		var candidate model.Job
		if err = wire.Decode(raw, &candidate); err != nil {
			return 0, nil, nil, fmt.Errorf("cannot determine priority at queue index %d: %w", middle, err)
		}
		if candidate.Compare(job) < 0 {
			low = middle + 1
			before = raw
		} else {
			high = middle
			after = raw
		}
	}
	return low, before, after, nil
}
