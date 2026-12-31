import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentAddressInfo;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDetailsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildDownloadsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.BuildLogDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildResult;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.buildagent.dto.DownloadGroupDTO;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCIJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.buildagent.dto.ResultQueueItem;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.BackwardCompatibleSerializationCodec;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.MapItemEvent;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.QueueItemEvent;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisTool;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisIssue;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisReportDTO;
import io.netty.buffer.Unpooled;

// Run as a Java 25 source file against the unmodified standalone agent WAR.
class Oracle {
    static final BackwardCompatibleSerializationCodec CODEC = new BackwardCompatibleSerializationCodec();
    static final ZonedDateTime WHEN = ZonedDateTime.parse("2026-02-26T14:03:02.123456789+01:00[Europe/Berlin]");
    static final HexFormat HEX = HexFormat.of();

    static byte[] encode(Object obj, boolean map) throws Exception {
        var buffer = (map ? CODEC.getMapValueEncoder() : CODEC.getValueEncoder()).encode(obj);
        try {
            byte[] data = new byte[buffer.readableBytes()];
            buffer.readBytes(data);
            return data;
        }
        finally {
            buffer.release();
        }
    }

    static void send(String name, Object item) throws Exception {
        System.out.println(name + " " + HEX.formatHex(encode(item, name.startsWith("jdk"))));
    }

    static RuntimeException failure(String message, Exception cause) {
        if (cause != null) {
            cause.setStackTrace(new StackTraceElement[0]);
        }
        var error = new RuntimeException(message, cause);
        error.setStackTrace(new StackTraceElement[0]);
        return error;
    }

    public static void main(String[] args) throws Exception {
        var agent = new BuildAgentDTO("test-agent", "member", "Test 🔧");
        var info = new RepositoryInfo("slug", RepositoryType.USER, RepositoryType.TESTS, "https://core/git/P/assignment.git", "https://core/git/P/test.git", null,
                new String[] { "https://core/git/P/aux.git" }, new String[] { "aux" });
        var timing = new JobTimingInfo(WHEN, WHEN, null, WHEN.plusSeconds(5), 5);
        var docker = new DockerRunConfig(new ArrayList<>(List.of("A=B", "C=D")), "none", 2, 1024, 2048);
        var config = new BuildConfig("set -e\nprintf '🍏'\n" + "a".repeat(90), "example.com/image:1", "hash", "assignment", "test", "main", ProgrammingLanguage.JAVA,
                ProjectType.PLAIN_GRADLE, true, false, new ArrayList<>(List.of("res/*.xml", "cpd.xml")), 150, "assignment", "tests", null, docker);
        var group = new BuildJobQueueItem.BuildGroupMembership("group-1", 2, "student_tests");
        var job = new BuildJobQueueItem("123", "title", agent, 4, 99, 19, 1, 7, BuildStatus.QUEUED, info, timing, config, null, group, "SYNTHETIC");
        // One container without a group, and one that is not allowed to see the tests. Older participations have no branch.
        var single = new BuildJobQueueItem("124", "title", agent, 4, 99, 19, 1, 7, BuildStatus.QUEUED, info, timing, config, null, null, "SYNTHETIC");
        var untrusted = new BuildJobQueueItem("125", "title", agent, 4, 99, 19, 1, 7, BuildStatus.QUEUED,
                new RepositoryInfo("slug", RepositoryType.USER, RepositoryType.USER, "https://core/git/P/assignment.git", null, null, new String[0], new String[0]), timing,
                new BuildConfig("true", "image", null, null, null, null, ProgrammingLanguage.JAVA, null, false, false, new ArrayList<>(List.of("res/*.xml")), 0, null, null, null, null), null,
                group, "SYNTHETIC");
        var details = new BuildAgentDetailsDTO(2, 3, 4, 5, 6, 7, null, WHEN, "rev", 2, "docker", "Docker", "ver", "Ubuntu 26.04.1 LTS (Linux 7.0.0-56-generic)");
        var registration = new BuildAgentInformation(agent, 3, 1, List.of(job), BuildAgentStatus.ACTIVE, null, details, 100);
        var address = new BuildAgentAddressInfo("test-agent", Set.of("10.0.0.1"), WHEN, true);
        var downloads = new BuildDownloadsDTO(42_000_000,
                List.of(new DownloadGroupDTO("GRADLE_DEPENDENCY", 6, List.of("de.tum.cit.ase:ares:2.2.2")), new DownloadGroupDTO("NPM_PACKAGE", 2, List.of())));
        var log = new BuildLogDTO(WHEN, "build log");
        var tests = new LocalCIJobDTO(List.of(new LocalCITestJobDTO("case1", List.of("msg"), "Class")), List.of(new LocalCITestJobDTO("case2", List.of())));
        var issue = new StaticCodeAnalysisIssue("a.java", 1, 2, null, 3, "Rule", "Group", "message", "2", 1.25);
        var report = new StaticCodeAnalysisReportDTO(StaticCodeAnalysisTool.PMD, List.of(issue));
        var result = new BuildResult("main", "assignment", "test", true, WHEN, List.of(tests), List.of(log), List.of(report), true, 1);
        var finished = new BuildJobQueueItem(job, WHEN, BuildStatus.SUCCESSFUL);
        send("job", job);
        send("single", single);
        send("untrusted", untrusted);
        send("jdkSingle", single);
        send("jdkUntrusted", untrusted);
        send("registration", registration);
        send("address", address);
        send("downloads", downloads);
        send("jdkJob", job);
        send("jdkRegistration", registration);
        send("jdkAddress", address);
        send("jdkTime", WHEN);
        send("result", new ResultQueueItem(result, finished, List.of(log), null));
        // Use the same concrete collection classes as Go for byte-for-byte event checks.
        var canonical = new BuildAgentInformation(agent, 3, 1, new ArrayList<>(List.of(job)), BuildAgentStatus.ACTIVE, null, details, 100);
        send("map", MapItemEvent.updated("test-agent", canonical, canonical));
        send("remove", MapItemEvent.removed("123", job));
        send("queue", QueueItemEvent.removed(job));
        send("added", QueueItemEvent.added(job));
        send("cancel", failure("Build job with id 123 was cancelled.", new CancellationException()));
        send("timeout", failure("java.util.concurrent.TimeoutException", new TimeoutException()));
        send("failed", failure("Build failed", null));
        for (var type : List.of(BuildStatus.class, BuildAgentStatus.class, ProgrammingLanguage.class, ProjectType.class, RepositoryType.class, StaticCodeAnalysisTool.class,
                AssessmentType.class, FeedbackType.class, Visibility.class, ExerciseType.class, InitializationState.class, SubmissionType.class)) {
            var names = Arrays.stream(type.getEnumConstants()).map(Enum::name).toList();
            System.out.println("enum " + type.getSimpleName() + " " + String.join(" ", names));
        }
        for (String file : args) {
            var buffer = Unpooled.wrappedBuffer(Files.readAllBytes(Path.of(file)));
            Object value = CODEC.getValueDecoder().decode(buffer, null);
            if (buffer.isReadable()) {
                throw new AssertionError("trailing bytes in " + file);
            }
            if (value instanceof ResultQueueItem item) {
                if (item.buildJobQueueItem().cloneToken() != null || !item.buildResult().equals(result)) {
                    throw new AssertionError("unexpected build result");
                }
                var e = item.exception();
                System.out.println("decoded " + (e == null ? "ok" : (e.getCause() == null ? "failed" : e.getCause().getClass().getSimpleName()) + " " + e.getMessage()));
            }
            else if (!List.of(job, untrusted, registration, address, downloads).contains(value)) {
                throw new AssertionError("unexpected " + value.getClass());
            }
            buffer.release();
        }
    }
}
