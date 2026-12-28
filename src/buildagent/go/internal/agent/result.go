package agent

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

func (a *Agent) result(att *attempt, out runner.Outcome, cause error) model.Result {
	now := time.Now().UTC()
	job := att.job
	status := model.Successful
	result := model.Result{BuildLogs: out.Logs, BuildResult: out.Result}
	appendLog := func(text string) {
		if len(result.BuildLogs) < a.c.LogLines {
			result.BuildLogs = append(result.BuildLogs, model.Log{Time: now, Log: text + "\n"})
		}
	}
	var message string
	switch {
	case errors.Is(cause, context.Canceled):
		status = model.Cancelled
		message = "Build job with id " + job.ID + " was cancelled."
		appendLog(message)
	case errors.Is(cause, context.DeadlineExceeded):
		status = model.Timeout
		message = "java.util.concurrent.TimeoutException"
		seconds := int(att.timeout.Seconds())
		appendLog(fmt.Sprintf("Timed out after %d seconds. This may be due to an infinite loop or inefficient code. Please review your code for potential issues. If the problem persists, contact your instructor for assistance. (Build job ID: %s)", seconds, job.ID))
		appendLog(fmt.Sprintf("Executing build job with id %s timed out after %d seconds.This may be due to strict timeout settings. Consider increasing the exercise timeout and applying stricter timeout constraints within the test cases using @StrictTimeout.", job.ID, seconds))
	case out.Err != nil:
		status = model.Failed
		message = "Build failed"
	}
	if status != model.Successful {
		result.Exception = &model.Failure{Status: status, Message: message}
		result.BuildResult = model.BuildResult{
			AssignmentRepoBranchName: job.BuildConfig.Branch, AssignmentRepoCommitHash: job.BuildConfig.AssignmentCommitHash,
			TestsRepoCommitHash: job.BuildConfig.TestCommitHash, BuildRunDate: now, Jobs: []model.Tests{},
			StaticCodeAnalysisReports: []model.Report{}, BuildLogEntries: result.BuildLogs, HasLogs: len(result.BuildLogs) > 0,
		}
	}
	result.BuildJobQueueItem = job.Finish(status, now)
	return result
}

// Agent statistics measure infrastructure outcomes. A compile error or a
// failed assignment test is a valid, successfully processed submission.
func (a *Agent) record(job model.Job, err error) {
	d := &a.details
	timing := job.JobTimingInfo
	d.LastBuildDate = timing.BuildStartDate
	duration := int64(timing.BuildCompletionDate.Sub(*timing.BuildStartDate) / time.Second)
	if duration > 0 {
		d.AverageBuildDuration = (d.AverageBuildDuration*d.TotalBuilds + duration) / (d.TotalBuilds + 1)
	}
	d.TotalBuilds++
	switch job.Status {
	case model.Successful:
		d.SuccessfulBuilds++
		d.ConsecutiveBuildFailures = 0
	case model.Cancelled:
		d.CancelledBuilds++
	case model.Timeout:
		d.TimedOutBuild++
		d.ConsecutiveBuildFailures++
	case model.Failed:
		d.FailedBuilds++
		if !errors.Is(err, runner.ErrImage) && !errors.Is(err, runner.ErrNetwork) {
			d.ConsecutiveBuildFailures++
		}
	}
}
