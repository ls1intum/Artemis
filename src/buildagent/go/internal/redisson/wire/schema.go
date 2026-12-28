// Package wire implements the closed subset of Redisson's Kryo5Codec used by
// Artemis distributed data schema 3. Java map values use ObjectOutputStream.
// See BackwardCompatibleSerializationCodec and the executable Java oracle.
package wire

import (
	"reflect"
	"slices"
	"strings"
	"time"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

const (
	base        = "de.tum.cit.aet.artemis."
	agent       = base + "buildagent.dto."
	programming = base + "programming.dto."
	exercise    = base + "exercise.dto."
	events      = base + "core.service.distributed.redisson."
	stringClass = "java.lang.String"
	immutable   = "java.util.ImmutableCollections$"
	arrayList   = "java.util.ArrayList"
)

var (
	timeType    = reflect.TypeFor[time.Time]()
	arrayType   = reflect.TypeFor[model.StringArray]()
	setType     = reflect.TypeFor[model.Addresses]()
	failureType = reflect.TypeFor[model.Failure]()
)

var classes = map[reflect.Type]string{
	reflect.TypeFor[string]():                stringClass,
	timeType:                                 "java.time.ZonedDateTime",
	failureType:                              "java.lang.RuntimeException",
	reflect.TypeFor[model.Job]():             agent + "BuildJobQueueItem",
	reflect.TypeFor[model.BuildGroup]():      agent + "BuildJobQueueItem$BuildGroupMembership",
	reflect.TypeFor[model.BuildConfig]():     agent + "BuildConfig",
	reflect.TypeFor[model.DockerRunConfig](): agent + "DockerRunConfig",
	reflect.TypeFor[model.Timing]():          agent + "JobTimingInfo",
	reflect.TypeFor[model.RepositoryInfo]():  agent + "RepositoryInfo",
	reflect.TypeFor[model.Agent]():           agent + "BuildAgentDTO",
	reflect.TypeFor[model.Registration]():    agent + "BuildAgentInformation",
	reflect.TypeFor[model.Details]():         agent + "BuildAgentDetailsDTO",
	reflect.TypeFor[model.AddressReport]():   agent + "BuildAgentAddressInfo",
	reflect.TypeFor[model.Result]():          agent + "ResultQueueItem",
	reflect.TypeFor[model.BuildResult]():     agent + "BuildResult",
	reflect.TypeFor[model.Log]():             agent + "BuildLogDTO",
	reflect.TypeFor[model.Tests]():           agent + "LocalCIJobDTO",
	reflect.TypeFor[model.Test]():            agent + "LocalCITestJobDTO",
	reflect.TypeFor[model.Report]():          programming + "StaticCodeAnalysisReportDTO",
	reflect.TypeFor[model.Issue]():           programming + "StaticCodeAnalysisIssue",
	reflect.TypeFor[model.ResultDTO]():       programming + "ResultDTO",
	reflect.TypeFor[model.Feedback]():        programming + "ResultDTO$FeedbackDTO",
	reflect.TypeFor[model.TestCase]():        programming + "ResultDTO$TestCaseDTO",
	reflect.TypeFor[model.Submission]():      exercise + "SubmissionDTO",
	reflect.TypeFor[model.Participation]():   exercise + "ParticipationDTO",
	reflect.TypeFor[model.Exercise]():        exercise + "ParticipationDTO$ParticipationExerciseDTO",
	reflect.TypeFor[model.Course]():          exercise + "ParticipationDTO$CourseDTO",
}

// Kryo's enum serializer uses ordinal + 1 and reserves zero for null.
var enums = map[reflect.Type][]string{
	reflect.TypeFor[model.RepositoryType]():      strings.Fields("TEMPLATE SOLUTION TESTS AUXILIARY USER"),
	reflect.TypeFor[model.Language]():            strings.Fields("EMPTY JAVA PYTHON C HASKELL KOTLIN VHDL ASSEMBLER SWIFT OCAML JAVASCRIPT C_SHARP C_PLUS_PLUS SQL R TYPESCRIPT RUST GO MATLAB BASH RUBY POWERSHELL ADA DART PHP"),
	reflect.TypeFor[model.Project]():             strings.Fields("MAVEN_MAVEN PLAIN_MAVEN PLAIN XCODE FACT GCC PLAIN_GRADLE GRADLE_GRADLE MAVEN_BLACKBOX"),
	reflect.TypeFor[model.BuildStatus]():         strings.Fields("SUCCESSFUL FAILED ERROR CANCELLED QUEUED BUILDING TIMEOUT MISSING"),
	reflect.TypeFor[model.AgentStatus]():         strings.Fields("ACTIVE IDLE PAUSED SELF_PAUSED"),
	reflect.TypeFor[model.Tool]():                strings.Fields("CHECKSTYLE CLANG_TIDY CLIPPY DART_ANALYZE ESLINT GCC LINTR PMD PMD_CPD RUBOCOP RUFF SPOTBUGS SWIFTLINT OTHER DETEKT GOLANGCI_LINT ROSLYN"),
	reflect.TypeFor[model.AssessmentType]():      strings.Fields("AUTOMATIC SEMI_AUTOMATIC MANUAL AUTOMATIC_ATHENA"),
	reflect.TypeFor[model.FeedbackType]():        strings.Fields("MANUAL MANUAL_UNREFERENCED AUTOMATIC_ADAPTED AUTOMATIC"),
	reflect.TypeFor[model.Visibility]():          strings.Fields("ALWAYS AFTER_DUE_DATE NEVER"),
	reflect.TypeFor[model.SubmissionType]():      strings.Fields("MANUAL TIMEOUT TEST OTHER INSTRUCTOR EXTERNAL"),
	reflect.TypeFor[model.InitializationState](): strings.Fields("UNINITIALIZED REPO_COPIED REPO_CONFIGURED INACTIVE BUILD_PLAN_COPIED BUILD_PLAN_CONFIGURED INITIALIZED FINISHED"),
	reflect.TypeFor[model.ExerciseType]():        strings.Fields("TEXT PROGRAMMING MODELING FILE_UPLOAD QUIZ"),
}

type component struct {
	index int
	name  string
}

// RecordSerializer sorts by Java component name, independently of the
// declaration/constructor order. Resolve Go's initialisms once at startup.
var records = func() map[reflect.Type][]component {
	result := map[reflect.Type][]component{}
	names := strings.NewReplacer("ID", "Id", "URI", "Uri", "CPU", "Cpu", "SSH", "Ssh")
	for t := range classes {
		if t.Kind() != reflect.Struct || t == timeType || t == failureType {
			continue
		}
		fields := make([]component, t.NumField())
		for i := range fields {
			name := names.Replace(t.Field(i).Name)
			fields[i] = component{i, strings.ToLower(name[:1]) + name[1:]}
		}
		slices.SortFunc(fields, func(a, b component) int { return strings.Compare(a.name, b.name) })
		result[t] = fields
	}
	return result
}()
