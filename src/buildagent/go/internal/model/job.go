// Package model contains the values a standalone agent exchanges with Artemis.
// Pointer fields distinguish null from a Java empty string or boxed zero.
package model

import (
	"cmp"
	"time"
)

type Agent struct {
	Name, MemberAddress, DisplayName *string
}

func NewAgent(name, member, display string) Agent {
	return Agent{&name, &member, &display}
}

func Value[T any](pointer *T) (value T) {
	if pointer != nil {
		return *pointer
	}
	return value
}

type Job struct {
	ID, Name                              string
	BuildAgent                            Agent
	ParticipationID, CourseID, ExerciseID int64
	RetryCount, Priority                  int
	Status                                BuildStatus
	RepositoryInfo                        RepositoryInfo
	JobTimingInfo                         Timing
	BuildConfig                           BuildConfig
	SubmissionResult                      *ResultDTO
	BuildGroup                            *BuildGroup
	CloneToken                            *string
}

// BuildGroup ties the jobs of a build with several containers together. The
// core merges their results, so every record of the job has to keep it.
type BuildGroup struct {
	BuildGroupID           string
	ExpectedContainerCount int
	ContainerName          string
}

type Timing struct {
	SubmissionDate                                               time.Time
	BuildStartDate, BuildCompletionDate, EstimatedCompletionDate *time.Time
	EstimatedDuration                                            int64
}

type RepositoryInfo struct {
	RepositoryName                                                  string
	RepositoryType, TriggeredByPushTo                               RepositoryType
	AssignmentRepositoryURI                                         string
	TestRepositoryURI, SolutionRepositoryURI                        *string // The tests are null for a container that must not see them.
	AuxiliaryRepositoryURIs, AuxiliaryRepositoryCheckoutDirectories StringArray
}

type BuildConfig struct {
	BuildScript, DockerImage                                       string
	CommitHashToBuild, AssignmentCommitHash, TestCommitHash        *string
	Branch                                                         *string
	ProgrammingLanguage                                            Language
	ProjectType                                                    Project
	ScaEnabled, SequentialTestRunsEnabled                          bool
	ResultPaths                                                    []string
	TimeoutSeconds                                                 int
	AssignmentCheckoutPath, TestCheckoutPath, SolutionCheckoutPath *string
	DockerRunConfig                                                *DockerRunConfig
}

type DockerRunConfig struct {
	Env                          []string
	Network                      *string
	CPUCount, Memory, MemorySwap int
}

type StringArray []string
type Language string
type Project string
type RepositoryType string
type BuildStatus string

const (
	Successful BuildStatus = "SUCCESSFUL"
	Failed     BuildStatus = "FAILED"
	Cancelled  BuildStatus = "CANCELLED"
	Timeout    BuildStatus = "TIMEOUT"
)

func (job Job) Start(agent Agent, now time.Time) Job {
	job.BuildAgent, job.Status, job.SubmissionResult = agent, "", nil
	estimate := now.Add(time.Second * time.Duration(max(0, job.JobTimingInfo.EstimatedDuration)))
	job.JobTimingInfo.BuildStartDate = &now
	job.JobTimingInfo.EstimatedCompletionDate = &estimate
	job.JobTimingInfo.BuildCompletionDate = nil
	return job
}

func (job Job) Finish(status BuildStatus, now time.Time) Job {
	job.Status, job.JobTimingInfo.BuildCompletionDate = status, &now
	job.CloneToken, job.SubmissionResult = nil, nil
	return job
}

func (job Job) Retry(now time.Time) Job {
	job = job.Start(NewAgent("", "", ""), now)
	job.JobTimingInfo.EstimatedCompletionDate = nil
	job.RetryCount++
	return job
}

// Compare follows BuildJobQueueItem.compareTo and ZonedDateTime.compareTo.
func (job Job) Compare(other Job) int {
	submitted, otherSubmitted := job.JobTimingInfo.SubmissionDate, other.JobTimingInfo.SubmissionDate
	_, offset := submitted.Zone()
	_, otherOffset := otherSubmitted.Zone()
	return cmp.Or(cmp.Compare(job.Priority, other.Priority), submitted.Compare(otherSubmitted),
		cmp.Compare(offset, otherOffset), cmp.Compare(submitted.Location().String(), otherSubmitted.Location().String()))
}

func (job Job) SameAttempt(other Job) bool {
	started, otherStarted := Value(job.JobTimingInfo.BuildStartDate), Value(other.JobTimingInfo.BuildStartDate)
	return job.ID == other.ID && job.RetryCount == other.RetryCount &&
		Value(job.BuildAgent.Name) == Value(other.BuildAgent.Name) &&
		Value(job.BuildAgent.MemberAddress) == Value(other.BuildAgent.MemberAddress) &&
		started.Equal(otherStarted) && started.Location().String() == otherStarted.Location().String()
}

type AgentStatus string

const (
	Idle       AgentStatus = "IDLE"
	Active     AgentStatus = "ACTIVE"
	Paused     AgentStatus = "PAUSED"
	SelfPaused AgentStatus = "SELF_PAUSED"
)

type Registration struct {
	BuildAgent                                               Agent
	MaxNumberOfConcurrentBuildJobs, NumberOfCurrentBuildJobs int
	RunningBuildJobs                                         []Job
	Status                                                   AgentStatus
	PublicSSHKey                                             *string
	BuildAgentDetails                                        *Details
	PauseAfterConsecutiveBuildFailures                       int
}

type Details struct {
	AverageBuildDuration, SuccessfulBuilds, FailedBuilds, CancelledBuilds, TimedOutBuild, TotalBuilds int64
	LastBuildDate                                                                                     *time.Time
	StartDate                                                                                         time.Time
	GitRevision                                                                                       *string
	ConsecutiveBuildFailures                                                                          int
	DockerVersion                                                                                     *string
	BuildRunner                                                                                       string
	BuildRunnerVersion, OperatingSystem                                                               *string
}

type Addresses []string

type AddressReport struct {
	AgentName       string
	Addresses       Addresses
	ObservedAt      time.Time
	WithinAllowlist bool
}
