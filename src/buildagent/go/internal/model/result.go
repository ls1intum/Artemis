package model

import "time"

// This file holds the result of a build, and the result of a submission that the core can
// attach to a job.

// Result is the message in the result queue of the core, see ResultQueueItem.
type Result struct {
	BuildResult       BuildResult
	BuildJobQueueItem Job
	BuildLogs         []Log
	Exception         *Failure // null if the job is SUCCESSFUL, which includes failed tests
}

// Failure is only serialized when a job failed at the infrastructure level. It
// becomes a Java exception, whose cause tells whether it was canceled or timed out.
type Failure struct {
	Status  BuildStatus
	Message string
}

// BuildResult holds the reports of a build, see the Java record with the same name.
type BuildResult struct {
	AssignmentRepoBranchName                      *string
	AssignmentRepoCommitHash, TestsRepoCommitHash *string // the commits that were built
	IsBuildSuccessful                             bool    // see the end of Runner.run, the core does not rely on it
	BuildRunDate                                  time.Time
	Jobs                                          []Tests // one entry, or none if the build was stopped or failed
	BuildLogEntries                               []Log
	StaticCodeAnalysisReports                     []Report
	HasLogs                                       bool
	BuildScriptExitCode                           *int
}

// Downloads tells what a build received over the network, see BuildDownloadsDTO. It does not
// belong to the result, because the core reads it from a map of its own.
type Downloads struct {
	ReceivedBytes int64
	Groups        []DownloadGroup // empty if no known kind was found, but not nil
}

// DownloadGroup holds the downloaded dependencies of one kind, see DownloadGroupDTO.
type DownloadGroup struct {
	Kind     string // the name of a constant of the Java enum DownloadKind
	Count    int
	Examples []string // the first names, not nil
}

// Log is one line of the build log, see BuildLogDTO.
type Log struct {
	Time time.Time
	Log  string
}

// Tests holds the test results of a build, see LocalCIJobDTO.
type Tests struct {
	FailedTests, SuccessfulTests []Test
}

// Test is the result of one test case, see LocalCITestJobDTO.
type Test struct {
	Name         string
	TestMessages []string
	TestClass    *string // null if the report does not name it
}

// Tool is a constant of the Java enum StaticCodeAnalysisTool.
type Tool string

// Report holds the findings of one tool, see StaticCodeAnalysisReportDTO.
type Report struct {
	Tool   Tool
	Issues []Issue
}

// Issue is one finding of a tool, see StaticCodeAnalysisIssue.
type Issue struct {
	FilePath                                   *string
	StartLine, EndLine, StartColumn, EndColumn *int
	Rule, Category, Message, Priority          *string
	Penalty                                    *float64
}

// ResultDTO is the result of a submission that the core can attach to a job. The agent
// does not use it, and a queued job normally has none. Keep the optional object intact when sending the
// queue removal notification to existing listeners.
//
// This type and the ones below only exist for this purpose. They mirror the Java
// records that ResultDTO contains.
type ResultDTO struct {
	ID                                                 *int64
	CompletionDate                                     *time.Time
	Successful                                         *bool
	Score                                              *float64
	Rated                                              *bool
	Submission                                         *Submission
	Participation                                      *Participation
	Feedbacks                                          []Feedback
	AssessmentType                                     AssessmentType
	CorrectionRound                                    *int
	HasComplaint, ExampleResult                        *bool
	TestCaseCount, PassedTestCaseCount, CodeIssueCount *int
}

// Feedback is ResultDTO.FeedbackDTO.
type Feedback struct {
	ID                  *int64
	Text, DetailText    *string
	HasLongFeedbackText bool
	Reference           *string
	Credits             *float64
	Positive            *bool
	Type                FeedbackType
	Visibility          Visibility
	TestCase            *TestCase
}

// TestCase is ResultDTO.TestCaseDTO.
type TestCase struct {
	TestName *string
	ID       *int64
}

// Submission is SubmissionDTO.
type Submission struct {
	ID                                      *int64
	Submitted                               *bool
	Type                                    SubmissionType
	ExampleSubmission                       *bool
	SubmissionDate                          *time.Time
	CommitHash                              *string
	BuildFailed                             *bool
	Participation                           *Participation
	SubmissionExerciseType                  *string
	IsProcessing                            bool
	BuildStartDate, EstimatedCompletionDate *time.Time
}

// Participation is ParticipationDTO.
type Participation struct {
	ID                  *int64
	TestRun             bool
	Type                *string
	InitializationState InitializationState
	SubmissionCount     *int
	Exercise            *Exercise
}

// Exercise is ParticipationDTO.ParticipationExerciseDTO.
type Exercise struct {
	ID                         *int64
	ExerciseType               ExerciseType
	Type                       *string
	AssessmentType             AssessmentType
	DueDate, AssessmentDueDate *time.Time
	MaxPoints                  *float64
	Course                     *Course
}

// Course is ParticipationDTO.CourseDTO.
type Course struct {
	ID               *int64
	AccuracyOfScores *int
}

// AssessmentType is a constant of the Java enum with the same name.
type AssessmentType string

// FeedbackType is a constant of the Java enum with the same name.
type FeedbackType string

// Visibility tells when students can see a feedback.
type Visibility string

// SubmissionType is a constant of the Java enum with the same name.
type SubmissionType string

// InitializationState is a constant of the Java enum with the same name.
type InitializationState string

// ExerciseType is a constant of the Java enum with the same name.
type ExerciseType string
