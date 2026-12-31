// Package model contains the values a standalone agent exchanges with Artemis.
// Pointer fields distinguish null from a Java empty string or boxed zero.
//
// Most structs mirror a Java record. Do not rename their fields: the package wire
// derives the names of the Java record components from the field names, and it
// writes the components in the order of these names. A new, renamed or removed
// component in Java needs the same change here.
package model

import (
	"cmp"
	"time"
)

// Agent identifies a build agent, see BuildAgentDTO.
type Agent struct {
	Name          *string // the unique short name
	MemberAddress *string // the Redis client name, unique for every process
	DisplayName   *string
}

// NewAgent creates the identity of an agent. None of its values is null.
func NewAgent(name, member, display string) Agent {
	return Agent{&name, &member, &display}
}

// Value returns what the pointer refers to, or the zero value of the type T for a
// nil pointer, for example an empty string. Use it where null and empty mean the
// same. The result is named, so it starts as the zero value.
func Value[T any](pointer *T) (value T) {
	if pointer != nil {
		return *pointer
	}
	return value
}

// Job is a build job in the queue or in the processing map, see BuildJobQueueItem.
type Job struct {
	ID, Name                              string
	BuildAgent                            Agent // without names while the job is queued
	ParticipationID, CourseID, ExerciseID int64
	RetryCount                            int
	Priority                              int         // a lower number is built first
	Status                                BuildStatus // empty until the build has ended
	RepositoryInfo                        RepositoryInfo
	JobTimingInfo                         Timing
	BuildConfig                           BuildConfig
	SubmissionResult                      *ResultDTO
	BuildGroup                            *BuildGroup
	CloneToken                            *string // the password for the repositories of this job
}

// BuildGroup ties the jobs of a build with several containers together. The
// core merges their results, so every record of the job has to keep it.
type BuildGroup struct {
	BuildGroupID           string
	ExpectedContainerCount int
	ContainerName          string
}

// Timing holds the dates of a job, see JobTimingInfo.
type Timing struct {
	SubmissionDate                                               time.Time
	BuildStartDate, BuildCompletionDate, EstimatedCompletionDate *time.Time
	EstimatedDuration                                            int64 // in seconds
}

// RepositoryInfo names the repositories of a build, see the Java record with the
// same name.
type RepositoryInfo struct {
	RepositoryName                                                  string
	RepositoryType, TriggeredByPushTo                               RepositoryType
	AssignmentRepositoryURI                                         string
	TestRepositoryURI, SolutionRepositoryURI                        *string     // The tests are null for a container that must not see them.
	AuxiliaryRepositoryURIs, AuxiliaryRepositoryCheckoutDirectories StringArray // The entries with the same index belong together.
}

// BuildConfig holds the settings of the exercise for a build, see the Java record
// with the same name. The checkout paths are relative to the testing directory in
// the container.
type BuildConfig struct {
	BuildScript, DockerImage                                       string
	CommitHashToBuild, AssignmentCommitHash, TestCommitHash        *string
	Branch                                                         *string
	ProgrammingLanguage                                            Language
	ProjectType                                                    Project
	ScaEnabled                                                     bool // static code analysis
	SequentialTestRunsEnabled                                      bool
	ResultPaths                                                    []string // patterns for the report files in the container
	TimeoutSeconds                                                 int      // 0 means the maximum of the agent
	AssignmentCheckoutPath, TestCheckoutPath, SolutionCheckoutPath *string
	DockerRunConfig                                                *DockerRunConfig
}

// DockerRunConfig holds the container settings of the exercise, see the Java record
// with the same name. A limit of 0 means the default of the agent.
type DockerRunConfig struct {
	Env        []string // entries of the form NAME=value
	Network    *string
	CPUCount   int
	Memory     int // in MB
	MemorySwap int // memory and swap together, in MB
}

// StringArray is a Java String[]. It is a type of its own because Java writes an
// array in another format than a List, which is a []string here.
type StringArray []string

// Language is a constant of the Java enum ProgrammingLanguage. This and the other
// enum types are strings, and the package wire knows the allowed values.
type Language string

// Project is a constant of the Java enum ProjectType.
type Project string

// RepositoryType tells whose repository it is, for example USER or TESTS.
type RepositoryType string

// BuildStatus is a constant of the Java enum with the same name. An empty text is null in
// Java, which the core uses for a job that is queued or running.
type BuildStatus string

// The build statuses that an agent sets.
const (
	Successful BuildStatus = "SUCCESSFUL"
	Failed     BuildStatus = "FAILED"
	Cancelled  BuildStatus = "CANCELLED"
	Timeout    BuildStatus = "TIMEOUT"
)

// Start returns the job as the given agent processes it. The receiver is a copy of
// the caller's job, because its type is Job and not *Job. So Start, Finish and Retry
// can change it without changing the original.
func (job Job) Start(agent Agent, now time.Time) Job {
	job.BuildAgent, job.Status, job.SubmissionResult = agent, "", nil
	estimate := now.Add(time.Second * time.Duration(max(0, job.JobTimingInfo.EstimatedDuration)))
	job.JobTimingInfo.BuildStartDate = &now
	job.JobTimingInfo.EstimatedCompletionDate = &estimate
	job.JobTimingInfo.BuildCompletionDate = nil
	return job
}

// Finish returns the ended job. It drops the clone token, which must not be stored
// with a finished build.
func (job Job) Finish(status BuildStatus, now time.Time) Job {
	job.Status, job.JobTimingInfo.BuildCompletionDate = status, &now
	job.CloneToken, job.SubmissionResult = nil, nil
	return job
}

// Retry returns the job for the queue after an interruption. No agent owns it, but
// it has a start date as in the Java agent.
func (job Job) Retry(now time.Time) Job {
	job = job.Start(NewAgent("", "", ""), now)
	job.JobTimingInfo.EstimatedCompletionDate = nil
	job.RetryCount++
	return job
}

// Compare returns a negative number if this job is built before the other one. It
// follows BuildJobQueueItem.compareTo and ZonedDateTime.compareTo. The latter also
// compares the offset and the zone of equal instants. cmp.Or returns the first of
// the results that is not 0.
func (job Job) Compare(other Job) int {
	submitted, otherSubmitted := job.JobTimingInfo.SubmissionDate, other.JobTimingInfo.SubmissionDate
	_, offset := submitted.Zone()
	_, otherOffset := otherSubmitted.Zone()
	return cmp.Or(cmp.Compare(job.Priority, other.Priority), submitted.Compare(otherSubmitted),
		cmp.Compare(offset, otherOffset), cmp.Compare(submitted.Location().String(), otherSubmitted.Location().String()))
}

// SameAttempt tells whether both describe the same execution of a job by the same
// agent process, as BuildJobQueueItem.sameAttempt does. A job that was requeued has
// the same ID but is another attempt.
func (job Job) SameAttempt(other Job) bool {
	started, otherStarted := Value(job.JobTimingInfo.BuildStartDate), Value(other.JobTimingInfo.BuildStartDate)
	return job.ID == other.ID && job.RetryCount == other.RetryCount &&
		Value(job.BuildAgent.Name) == Value(other.BuildAgent.Name) &&
		Value(job.BuildAgent.MemberAddress) == Value(other.BuildAgent.MemberAddress) &&
		started.Equal(otherStarted) && started.Location().String() == otherStarted.Location().String()
}

// AgentStatus is a constant of the Java enum BuildAgentStatus.
type AgentStatus string

// The statuses of an agent.
const (
	Idle       AgentStatus = "IDLE"
	Active     AgentStatus = "ACTIVE"
	Paused     AgentStatus = "PAUSED"      // by an administrator or because the agent shuts down
	SelfPaused AgentStatus = "SELF_PAUSED" // after too many failures in a row
)

// Registration is the entry of an agent in the map of all build agents, see
// BuildAgentInformation.
type Registration struct {
	BuildAgent                                               Agent
	MaxNumberOfConcurrentBuildJobs, NumberOfCurrentBuildJobs int
	RunningBuildJobs                                         []Job
	Status                                                   AgentStatus
	PublicSSHKey                                             *string // null if the agent clones over HTTP
	BuildAgentDetails                                        *Details
	PauseAfterConsecutiveBuildFailures                       int
}

// Details holds the statistics and versions of an agent, see BuildAgentDetailsDTO.
type Details struct {
	AverageBuildDuration                                                        int64 // in seconds
	SuccessfulBuilds, FailedBuilds, CancelledBuilds, TimedOutBuild, TotalBuilds int64
	LastBuildDate                                                               *time.Time
	StartDate                                                                   time.Time
	GitRevision                                                                 *string
	ConsecutiveBuildFailures                                                    int
	DockerVersion                                                               *string // null while Docker is unavailable
	BuildRunner                                                                 string
	BuildRunnerVersion, OperatingSystem                                         *string
}

// Addresses is a Java Set<String>. The type tells the package wire to write a set
// instead of a list.
type Addresses []string

// AddressReport tells the core under which address its Git endpoint sees an agent,
// see BuildAgentAddressInfo.
type AddressReport struct {
	AgentName       string
	Addresses       Addresses
	ObservedAt      time.Time
	WithinAllowlist bool // the core calculates the real value for its display
}
