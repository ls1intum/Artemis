package agent

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
	"github.com/ls1intum/Artemis/buildagent/internal/runner"
)

func (agent *Agent) result(attempt *buildAttempt, outcome runner.Outcome, cause error) model.Result {
	now := time.Now().UTC()
	job := attempt.job
	status := model.Successful
	result := model.Result{BuildLogs: outcome.Logs, BuildResult: outcome.Result}
	appendLog := func(text string) {
		if len(result.BuildLogs) < agent.config.LogLines {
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
		seconds := int(attempt.timeout.Seconds())
		appendLog(fmt.Sprintf("Timed out after %d seconds. This may be due to an infinite loop or inefficient code. Please review your code for potential issues. If the problem persists, contact your instructor for assistance. (Build job ID: %s)", seconds, job.ID))
		appendLog(fmt.Sprintf("Executing build job with id %s timed out after %d seconds.This may be due to strict timeout settings. Consider increasing the exercise timeout and applying stricter timeout constraints within the test cases using @StrictTimeout.", job.ID, seconds))
	case outcome.Err != nil:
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
func (agent *Agent) record(job model.Job, err error) {
	details := &agent.details
	timing := job.JobTimingInfo
	details.LastBuildDate = timing.BuildStartDate
	duration := int64(timing.BuildCompletionDate.Sub(*timing.BuildStartDate) / time.Second)
	if duration > 0 {
		details.AverageBuildDuration = (details.AverageBuildDuration*details.TotalBuilds + duration) / (details.TotalBuilds + 1)
	}
	details.TotalBuilds++
	switch job.Status {
	case model.Successful:
		details.SuccessfulBuilds++
		details.ConsecutiveBuildFailures = 0
	case model.Cancelled:
		details.CancelledBuilds++
	case model.Timeout:
		details.TimedOutBuild++
		details.ConsecutiveBuildFailures++
	case model.Failed:
		details.FailedBuilds++
		if !errors.Is(err, runner.ErrImage) && !errors.Is(err, runner.ErrNetwork) {
			details.ConsecutiveBuildFailures++
		}
	}
}
