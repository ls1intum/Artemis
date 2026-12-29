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
	artemisPackage       = "de.tum.cit.aet.artemis."
	agentPackage         = artemisPackage + "buildagent.dto."
	programmingPackage   = artemisPackage + "programming.dto."
	exercisePackage      = artemisPackage + "exercise.dto."
	eventPackage         = artemisPackage + "core.service.distributed.redisson."
	stringClass          = "java.lang.String"
	immutableCollections = "java.util.ImmutableCollections$"
	arrayList            = "java.util.ArrayList"
)

var (
	timeType        = reflect.TypeFor[time.Time]()
	stringArrayType = reflect.TypeFor[model.StringArray]()
	addressesType   = reflect.TypeFor[model.Addresses]()
	failureType     = reflect.TypeFor[model.Failure]()
)

var classes = map[reflect.Type]string{
	reflect.TypeFor[string]():                stringClass,
	timeType:                                 "java.time.ZonedDateTime",
	failureType:                              "java.lang.RuntimeException",
	reflect.TypeFor[model.Job]():             agentPackage + "BuildJobQueueItem",
	reflect.TypeFor[model.BuildGroup]():      agentPackage + "BuildJobQueueItem$BuildGroupMembership",
	reflect.TypeFor[model.BuildConfig]():     agentPackage + "BuildConfig",
	reflect.TypeFor[model.DockerRunConfig](): agentPackage + "DockerRunConfig",
	reflect.TypeFor[model.Timing]():          agentPackage + "JobTimingInfo",
	reflect.TypeFor[model.RepositoryInfo]():  agentPackage + "RepositoryInfo",
	reflect.TypeFor[model.Agent]():           agentPackage + "BuildAgentDTO",
	reflect.TypeFor[model.Registration]():    agentPackage + "BuildAgentInformation",
	reflect.TypeFor[model.Details]():         agentPackage + "BuildAgentDetailsDTO",
	reflect.TypeFor[model.AddressReport]():   agentPackage + "BuildAgentAddressInfo",
	reflect.TypeFor[model.Result]():          agentPackage + "ResultQueueItem",
	reflect.TypeFor[model.BuildResult]():     agentPackage + "BuildResult",
	reflect.TypeFor[model.Log]():             agentPackage + "BuildLogDTO",
	reflect.TypeFor[model.Tests]():           agentPackage + "LocalCIJobDTO",
	reflect.TypeFor[model.Test]():            agentPackage + "LocalCITestJobDTO",
	reflect.TypeFor[model.Report]():          programmingPackage + "StaticCodeAnalysisReportDTO",
	reflect.TypeFor[model.Issue]():           programmingPackage + "StaticCodeAnalysisIssue",
	reflect.TypeFor[model.ResultDTO]():       programmingPackage + "ResultDTO",
	reflect.TypeFor[model.Feedback]():        programmingPackage + "ResultDTO$FeedbackDTO",
	reflect.TypeFor[model.TestCase]():        programmingPackage + "ResultDTO$TestCaseDTO",
	reflect.TypeFor[model.Submission]():      exercisePackage + "SubmissionDTO",
	reflect.TypeFor[model.Participation]():   exercisePackage + "ParticipationDTO",
	reflect.TypeFor[model.Exercise]():        exercisePackage + "ParticipationDTO$ParticipationExerciseDTO",
	reflect.TypeFor[model.Course]():          exercisePackage + "ParticipationDTO$CourseDTO",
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
	javaSpelling := strings.NewReplacer("ID", "Id", "URI", "Uri", "CPU", "Cpu", "SSH", "Ssh")
	for recordType := range classes {
		if recordType.Kind() != reflect.Struct || recordType == timeType || recordType == failureType {
			continue
		}
		fields := make([]component, recordType.NumField())
		for i := range fields {
			name := javaSpelling.Replace(recordType.Field(i).Name)
			fields[i] = component{i, strings.ToLower(name[:1]) + name[1:]}
		}
		slices.SortFunc(fields, func(first, second component) int { return strings.Compare(first.name, second.name) })
		result[recordType] = fields
	}
	return result
}()
