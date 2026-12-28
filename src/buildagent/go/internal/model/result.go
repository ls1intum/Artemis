package model

import "time"

type Result struct {
	BuildResult       BuildResult
	BuildJobQueueItem Job
	BuildLogs         []Log
	Exception         *Failure
}

// Failure is only serialized when a job failed at the infrastructure level.
type Failure struct {
	Status  BuildStatus
	Message string
}

type BuildResult struct {
	AssignmentRepoBranchName                      *string
	AssignmentRepoCommitHash, TestsRepoCommitHash *string
	IsBuildSuccessful                             bool
	BuildRunDate                                  time.Time
	Jobs                                          []Tests
	BuildLogEntries                               []Log
	StaticCodeAnalysisReports                     []Report
	HasLogs                                       bool
	BuildScriptExitCode                           *int
}

type Log struct {
	Time time.Time
	Log  string
}

type Tests struct {
	FailedTests, SuccessfulTests []Test
}

type Test struct {
	Name         string
	TestMessages []string
	TestClass    *string
}

type Tool string
type Report struct {
	Tool   Tool
	Issues []Issue
}

type Issue struct {
	FilePath                                   *string
	StartLine, EndLine, StartColumn, EndColumn *int
	Rule, Category, Message, Priority          *string
	Penalty                                    *float64
}

// A queued job normally has no submission result. Keep the optional object
// intact when sending the queue removal notification to existing listeners.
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

type TestCase struct {
	TestName *string
	ID       *int64
}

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

type Participation struct {
	ID                  *int64
	TestRun             bool
	Type                *string
	InitializationState InitializationState
	SubmissionCount     *int
	Exercise            *Exercise
}

type Exercise struct {
	ID                         *int64
	ExerciseType               ExerciseType
	Type                       *string
	AssessmentType             AssessmentType
	DueDate, AssessmentDueDate *time.Time
	MaxPoints                  *float64
	Course                     *Course
}

type Course struct {
	ID               *int64
	AccuracyOfScores *int
}

type AssessmentType string
type FeedbackType string
type Visibility string
type SubmissionType string
type InitializationState string
type ExerciseType string
