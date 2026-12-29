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

func Value[T any](p *T) (v T) {
	if p != nil {
		return *p
	}
	return v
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

func (j Job) Start(agent Agent, now time.Time) Job {
	j.BuildAgent, j.Status, j.SubmissionResult = agent, "", nil
	estimate := now.Add(time.Second * time.Duration(max(0, j.JobTimingInfo.EstimatedDuration)))
	j.JobTimingInfo.BuildStartDate = &now
	j.JobTimingInfo.EstimatedCompletionDate = &estimate
	j.JobTimingInfo.BuildCompletionDate = nil
	return j
}

func (j Job) Finish(status BuildStatus, now time.Time) Job {
	j.Status, j.JobTimingInfo.BuildCompletionDate = status, &now
	j.CloneToken, j.SubmissionResult = nil, nil
	return j
}

func (j Job) Retry(now time.Time) Job {
	j = j.Start(NewAgent("", "", ""), now)
	j.JobTimingInfo.EstimatedCompletionDate = nil
	j.RetryCount++
	return j
}

// Compare follows BuildJobQueueItem.compareTo and ZonedDateTime.compareTo.
func (j Job) Compare(other Job) int {
	a, b := j.JobTimingInfo.SubmissionDate, other.JobTimingInfo.SubmissionDate
	_, ao := a.Zone()
	_, bo := b.Zone()
	return cmp.Or(cmp.Compare(j.Priority, other.Priority), a.Compare(b),
		cmp.Compare(ao, bo), cmp.Compare(a.Location().String(), b.Location().String()))
}

func (j Job) SameAttempt(other Job) bool {
	a, b := Value(j.JobTimingInfo.BuildStartDate), Value(other.JobTimingInfo.BuildStartDate)
	return j.ID == other.ID && j.RetryCount == other.RetryCount &&
		Value(j.BuildAgent.Name) == Value(other.BuildAgent.Name) &&
		Value(j.BuildAgent.MemberAddress) == Value(other.BuildAgent.MemberAddress) &&
		a.Equal(b) && a.Location().String() == b.Location().String()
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
