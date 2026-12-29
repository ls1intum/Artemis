package model

import (
	"testing"
	"time"
)

// A started job is the same attempt until its end. A retry is another attempt.
func TestAttemptLifecycle(t *testing.T) {
	when := time.Date(2026, 1, 2, 3, 4, 5, 123456789, time.UTC)
	group := &BuildGroup{BuildGroupID: "group", ExpectedContainerCount: 2, ContainerName: "tests"}
	job := Job{ID: "job", BuildGroup: group, CloneToken: new("fixture"), JobTimingInfo: Timing{SubmissionDate: when, EstimatedDuration: 6}}
	started := job.Start(NewAgent("agent", "member", ""), when)
	if !started.JobTimingInfo.EstimatedCompletionDate.Equal(when.Add(6 * time.Second)) {
		t.Fatal("incorrect estimate")
	}
	ended := started.Finish(Successful, when.Add(time.Second))
	if ended.CloneToken != nil || !started.SameAttempt(ended) {
		t.Fatal("wrong terminal attempt")
	}
	retry := started.Retry(when.Add(2 * time.Second))
	if retry.RetryCount != 1 || Value(retry.CloneToken) != "fixture" || retry.JobTimingInfo.EstimatedCompletionDate != nil || retry.SameAttempt(started) {
		t.Fatal("bad retry")
	}
	if started.BuildGroup != group || ended.BuildGroup != group || retry.BuildGroup != group {
		t.Fatal("lost the build group, the core could not merge the result")
	}
	for _, newer := range []Job{job.Start(NewAgent("agent", "other", ""), when), job.Start(started.BuildAgent, when.Add(time.Nanosecond)), job.Start(started.BuildAgent, when.In(time.FixedZone("Z", 0)))} {
		if newer.SameAttempt(started) {
			t.Fatal("different attempt accepted")
		}
	}
}

// The priority counts first, then the submission date.
func TestQueueOrder(t *testing.T) {
	when := time.Now().UTC()
	first := Job{Priority: 2, JobTimingInfo: Timing{SubmissionDate: when}}
	second := first
	second.JobTimingInfo.SubmissionDate = when.Add(time.Nanosecond)
	if first.Compare(second) >= 0 {
		t.Fatal("time priority")
	}
	second.Priority = 1
	if first.Compare(second) <= 0 {
		t.Fatal("explicit priority")
	}
}
