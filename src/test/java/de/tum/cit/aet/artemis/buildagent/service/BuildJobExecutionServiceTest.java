package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildDownloadsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.BuildLogDTO;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.buildagent.dto.DownloadGroupDTO;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.buildagent.service.runner.BuildJobRunner;
import de.tum.cit.aet.artemis.buildagent.service.runner.BuildJobRunnerResult;
import de.tum.cit.aet.artemis.buildagent.service.runner.BuildRunnerType;
import de.tum.cit.aet.artemis.buildagent.service.runner.PreparedBuildJob;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.exception.GitException;

class BuildJobExecutionServiceTest {

    @TempDir
    private Path temporaryDirectory;

    private final BuildJobGitService git = mock(BuildJobGitService.class);

    private final BuildJobRunner runner = mock(BuildJobRunner.class);

    private final BuildLogsMap logs = mock(BuildLogsMap.class);

    private final DistributedDataAccessService distributedDataAccessService = new DistributedDataAccessService(Optional.of(new LocalDataProviderService()));

    private final BuildJobExecutionService service = new BuildJobExecutionService(git, runner, logs, distributedDataAccessService);

    private final ZonedDateTime completedAt = ZonedDateTime.parse("2026-08-01T12:00:00Z");

    private final List<Duration> cloneRetryWaits = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        ReflectionTestUtils.setField(service, "checkedOutReposPath", temporaryDirectory.toString());
        ReflectionTestUtils.setField(service, "defaultBranch", "main");
        ReflectionTestUtils.setField(service, "cloneRetryWait", (BuildJobExecutionService.CloneRetryWait) cloneRetryWaits::add);
        when(runner.type()).thenReturn(BuildRunnerType.DOCKER);
        when(git.cloneRepository(any(), any())).thenAnswer(call -> repository(call.getArgument(1)));
        when(git.getExistingCheckedOutRepositoryByLocalPath(any(), any(), eq("main"))).thenAnswer(call -> repository(call.getArgument(0)));
        when(git.getLastCommitHash(any())).thenAnswer(call -> ((LocalVCRepositoryUri) call.getArgument(0)).repositorySlug() + "-head");
    }

    @Test
    void parsesMixedResultArchiveAndAlwaysReleasesRunnerAndCloneToken() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("results/", "");
        entries.put("pom.xml", "ignored invalid xml");
        entries.put("README.md", "ignored");
        entries.put("results/blank.xml", " \n\t ");
        entries.put("results/broken.xml", "not XML");
        entries.put("results/unknown.xml", "<unknownsuite><unknowncase name=\"unknown\"><failure message=\"wrong\"/></unknowncase></unknownsuite>");
        entries.put("TEST-result.xml",
                "<testsuite name=\"suite\"><testcase name=\"pass\" classname=\"Example\"/><testcase name=\"fail\" classname=\"Example\"><failure message=\"wrong\">details</failure></testcase></testsuite>");
        entries.put("results/feedback.json", "{\"name\":\"custom\",\"successful\":false,\"message\":\"custom failure\"}");
        AtomicBoolean released = new AtomicBoolean();
        List<BuildLogDTO> buildLogs = List.of(new BuildLogDTO(completedAt, "compiler log"));
        when(logs.getAndTruncateBuildLogs("job")).thenReturn(buildLogs);
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(new ByteArrayInputStream(archive(entries)), 1, completedAt, () -> released.set(true)));
        var job = buildJob(RepositoryType.USER, true, uri("course-solution"), new String[] { uri("course-auxiliary") });

        var result = service.runBuildJob(new BuildDownloadMeasurement(), job);

        assertThat(result.assignmentRepoCommitHash()).isEqualTo("assignment-commit");
        assertThat(result.testsRepoCommitHash()).isEqualTo("test-commit");
        assertThat(result.assignmentRepoBranchName()).isEqualTo("main");
        assertThat(result.buildRunDate()).isEqualTo(completedAt);
        assertThat(result.buildScriptExitCode()).isEqualTo(1);
        assertThat(result.jobs()).hasSize(1);
        assertThat(result.jobs().getFirst().successfulTests()).extracting(LocalCITestJobDTO::name).containsExactly("pass");
        assertThat(result.jobs().getFirst().failedTests()).extracting(LocalCITestJobDTO::name).containsExactly("fail", "custom");
        assertThat(result.buildLogEntries()).isEqualTo(buildLogs);
        assertThat(released).isTrue();
        var prepared = org.mockito.ArgumentCaptor.forClass(PreparedBuildJob.class);
        verify(runner).execute(eq(job), prepared.capture());
        assertThat(prepared.getValue().solutionRepository()).isNotNull();
        assertThat(prepared.getValue().auxiliaryRepositories()).hasSize(1);
        verify(git).checkoutRepositoryAtCommit(any(), eq("assignment-commit"));
        verify(git, times(4)).deleteLocalRepository(any());
        verify(git).setCloneTokenForCurrentThread("job-clone-token");
        verify(git).clearCloneTokenForCurrentThread();
        verify(logs).appendBuildLogEntry("job", "The file blank.xml does not contain any testcases.");
    }

    @Test
    void resultFilesAboveTheSizeLimitAreSkippedWithoutReadingThem() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("TEST-oversized.xml", "x".repeat((int) BuildJobExecutionService.MAX_RESULT_FILE_BYTES + 1));
        entries.put("TEST-result.xml", "<testsuite name=\"suite\"><testcase name=\"pass\" classname=\"Example\"/></testsuite>");
        when(logs.getAndTruncateBuildLogs("job")).thenReturn(List.of());
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(new ByteArrayInputStream(archive(entries)), 0, completedAt, () -> {
        }));

        var result = service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, false, null, new String[0]));

        assertThat(result.jobs().getFirst().successfulTests()).extracting(LocalCITestJobDTO::name).containsExactly("pass");
        verify(logs).appendBuildLogEntry("job", "The file TEST-oversized.xml is too large and is ignored.");
    }

    @Test
    void aStaticCodeAnalysisReportAboveTheSizeLimitFailsTheJobInsteadOfCountingAsAReportWithoutFindings() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("checkstyle-result.xml", "x".repeat((int) BuildJobExecutionService.MAX_RESULT_FILE_BYTES + 1));
        when(logs.getAndTruncateBuildLogs("job")).thenReturn(List.of());
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(new ByteArrayInputStream(archive(entries)), 0, completedAt, () -> {
        }));

        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, false, null, new String[0])))
                .isInstanceOf(LocalCIException.class).hasMessageContaining("too large");
    }

    @ParameterizedTest
    @ValueSource(strings = { "../other", "a/b", "..", ".", "a b", "", "job\u0000" })
    void buildJobIdThatCouldLeaveTheCheckoutDirectoryIsRejected(String id) {
        assertThatThrownBy(() -> BuildJobExecutionService.validateBuildJobId(id)).isInstanceOf(LocalCIException.class);
    }

    @Test
    void buildJobIdThatIsTooLongOrMissingIsRejected() {
        assertThatThrownBy(() -> BuildJobExecutionService.validateBuildJobId("x".repeat(101))).isInstanceOf(LocalCIException.class);
        assertThatThrownBy(() -> BuildJobExecutionService.validateBuildJobId(null)).isInstanceOf(LocalCIException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "../other", "a/b", ".." })
    void runBuildJobRefusesAnIdThatCouldLeaveTheCheckoutDirectoryBeforeTouchingAnything(String id) throws Exception {
        var job = buildJob(id, RepositoryType.USER, true, null, new String[0]);

        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), job)).isInstanceOf(LocalCIException.class);

        verify(git, never()).cloneRepository(any(), any());
        verify(git, never()).setCloneTokenForCurrentThread(any());
        verify(runner, never()).execute(any(), any());
    }

    @Test
    void runBuildJobAcceptsAnIdOfTheLongestAllowedLength() throws Exception {
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(null, 0, completedAt, () -> {
        }));

        assertThatCode(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob("a".repeat(100), RepositoryType.USER, true, null, new String[0])))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "12345671700000000000", "hyperion-sync-7", "job", "build_job-1" })
    void buildJobIdOfTheUsualFormatIsAccepted(String id) {
        assertThatCode(() -> BuildJobExecutionService.validateBuildJobId(id)).doesNotThrowAnyException();
    }

    @Test
    void handsTheMeasuredDownloadsToTheNodeThatProcessesTheResult() throws Exception {
        var downloads = new BuildDownloadsDTO(178_000_000L, List.of(new DownloadGroupDTO("GRADLE_DISTRIBUTION", 1, List.of("Gradle 9.8.1"))));
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(new ByteArrayInputStream(archive(Map.of())), 0, completedAt, () -> {
        }, () -> downloads));

        service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.TEMPLATE, false, uri("course-solution"), new String[0]));

        assertThat(distributedDataAccessService.getDistributedBuildDownloads().get("job:0")).isEqualTo(downloads);
    }

    @Test
    void publishesNothingWhenTheRunnerMeasuredNothing() throws Exception {
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(new ByteArrayInputStream(archive(Map.of())), 0, completedAt, () -> {
        }));

        service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, false, uri("course-student"), new String[0]));

        assertThat(distributedDataAccessService.getDistributedBuildDownloads().get("job:0")).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = RepositoryType.class, names = { "TESTS", "AUXILIARY", "USER" })
    void missingArchivePreservesCommitMetadataAndReusesAssignmentAsSolution(RepositoryType trigger) throws Exception {
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(null, 7, completedAt, () -> {
            throw new IllegalStateException("cleanup failed");
        }));
        var job = buildJob(trigger, false, uri("course-student"), new String[0]);
        var result = service.runBuildJob(new BuildDownloadMeasurement(), job);
        assertThat(result.assignmentRepoCommitHash()).isEqualTo("course-student-head");
        assertThat(result.testsRepoCommitHash()).isEqualTo("course-tests-head");
        assertThat(result.jobs().getFirst().failedTests()).isEmpty();
        assertThat(result.jobs().getFirst().successfulTests()).isEmpty();
        assertThat(result.isBuildSuccessful()).isFalse();
        assertThat(result.buildScriptExitCode()).isEqualTo(7);
        verify(git, times(2)).cloneRepository(any(), any());
        verify(git, never()).checkoutRepositoryAtCommit(any(), any());
        verify(git, times(2)).deleteLocalRepository(any());
        var prepared = org.mockito.ArgumentCaptor.forClass(PreparedBuildJob.class);
        verify(runner).execute(eq(job), prepared.capture());
        assertThat(prepared.getValue().solutionRepository()).isEqualTo(prepared.getValue().assignmentRepository());
    }

    @ParameterizedTest
    @EnumSource(value = RepositoryType.class, names = { "TESTS", "AUXILIARY" })
    void pushesToSharedRepositoriesCheckOutTheRecordedAssignmentCommit(RepositoryType trigger) throws Exception {
        // the containers of a multi-container build of such a push must not run assignment revisions pushed in between
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(new TarArchiveInputStream(new ByteArrayInputStream(archive(Map.of()))), 0, completedAt, () -> {
        }));
        var result = service.runBuildJob(new BuildDownloadMeasurement(), buildJob(trigger, true, null, new String[0]));
        assertThat(result.assignmentRepoCommitHash()).isEqualTo("assignment-commit");
        verify(git).checkoutRepositoryAtCommit(argThat(repository -> isCloneOf(repository, "course-student")), eq("assignment-commit"));
        verify(git).checkoutRepositoryAtCommit(argThat(repository -> isCloneOf(repository, "course-tests")), eq("test-commit"));
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void testsAreCheckedOutAtTheRecordedCommitRatherThanTheCurrentHead() throws Exception {
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(null, 0, completedAt, () -> {
        }));

        var result = service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]));

        assertThat(result.testsRepoCommitHash()).isEqualTo("test-commit");
        verify(git).checkoutRepositoryAtCommit(argThat(repository -> isCloneOf(repository, "course-tests")), eq("test-commit"));
        verify(git, never()).getLastCommitHash(any());
    }

    @Test
    void retriesTransientCloneFailureAndCleansUpAfterRunnerFailure() throws Exception {
        when(git.cloneRepository(any(), any())).thenThrow(new IOException("connection reset")).thenAnswer(call -> repository(call.getArgument(1)));
        when(runner.execute(any(), any())).thenThrow(new LocalCIException("runner rejected build"));
        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]))).isInstanceOf(LocalCIException.class)
                .hasMessage("runner rejected build");
        verify(git, times(3)).cloneRepository(any(), any());
        verify(git, times(2)).deleteLocalRepository(any());
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void exhaustedCloneAndCheckoutFailuresClearCredentials() throws Exception {
        when(git.cloneRepository(any(), any())).thenThrow(new IOException("unreachable"));
        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]))).isInstanceOf(LocalCIException.class)
                .hasMessageContaining("after 4 attempts");
        verify(git, times(4)).cloneRepository(any(), any());
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void waitsLongerBeforeEachCloneAttempt() throws Exception {
        // A repository of a new exercise can take some seconds to become visible to every server node, so attempts in quick succession all fail.
        when(git.cloneRepository(any(), any())).thenThrow(new IOException("not found")).thenThrow(new IOException("not found")).thenThrow(new IOException("not found"))
                .thenAnswer(call -> repository(call.getArgument(1)));
        when(runner.execute(any(), any())).thenThrow(new LocalCIException("runner rejected build"));

        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]))).hasMessage("runner rejected build");

        assertThat(cloneRetryWaits).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(15), Duration.ofSeconds(30));
        assertThat(cloneRetryWaits.stream().reduce(Duration.ZERO, Duration::plus)).as("covers the delay seen in production").isGreaterThan(Duration.ofSeconds(30));
        verify(git, times(5)).cloneRepository(any(), any());
    }

    @Test
    void anInterruptedWaitStopsTheCloneAttempts() throws Exception {
        // a cancelled build job must not wait for the remaining attempts
        ReflectionTestUtils.setField(service, "cloneRetryWait", (BuildJobExecutionService.CloneRetryWait) delay -> {
            throw new InterruptedException("cancelled");
        });
        when(git.cloneRepository(any(), any())).thenThrow(new IOException("not found"));
        try {
            assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0])))
                    .isInstanceOf(LocalCIException.class).hasMessageContaining("Interrupted while waiting to clone repository");
            assertThat(Thread.currentThread().isInterrupted()).as("the interrupt is kept for the caller").isTrue();
        }
        finally {
            // clears the flag again so that it does not leak into other tests of the thread
            Thread.interrupted();
        }
        verify(git, times(1)).cloneRepository(any(), any());
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void checkoutFailureDoesNotStartRunnerAndStillClearsCredentials() throws Exception {
        doThrow(new GitException("missing revision")).when(git).checkoutRepositoryAtCommit(any(), any());
        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]))).isInstanceOf(LocalCIException.class)
                .hasMessageContaining("Error while checking out commit assignment-commit");
        verify(runner, never()).execute(any(), any());
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void missingHeadReportsRepositoryKindAndAlwaysClearsCredentials() {
        doThrow(new EntityNotFoundException("missing")).when(git).getLastCommitHash(any());
        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, false, null, new String[0])))
                .isInstanceOf(LocalCIException.class).hasMessageContaining("Could not find last commit hash for assignment repository course-student");
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void repositoryCleanupFailuresDoNotDiscardResult() throws Exception {
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(null, 0, completedAt, () -> {
        }));
        when(git.getExistingCheckedOutRepositoryByLocalPath(any(), any(), eq("main"))).thenReturn(null);
        var result = service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]));
        assertThat(result.buildScriptExitCode()).isZero();
        verify(logs, times(2)).appendBuildLogEntry("job", "Repository for build job job not found");
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void startupCleanupRemovesOnlyExpiredDirectories() throws Exception {
        Path old = Files.createDirectory(temporaryDirectory.resolve("old"));
        Path recent = Files.createDirectory(temporaryDirectory.resolve("recent"));
        Path regularFile = temporaryDirectory.resolve("keep.txt");
        FileUtils.writeStringToFile(regularFile.toFile(), "keep", StandardCharsets.UTF_8);
        FileTime expired = FileTime.from(Instant.now().minusSeconds(600));
        Files.setLastModifiedTime(old, expired);
        Files.setLastModifiedTime(regularFile, expired);
        service.initAsync();
        assertThat(old).doesNotExist();
        assertThat(recent).isDirectory();
        assertThat(regularFile).hasContent("keep");
        ReflectionTestUtils.setField(service, "checkedOutReposPath", temporaryDirectory.resolve("absent").toString());
        service.initAsync();
        assertThat(temporaryDirectory.resolve("absent")).doesNotExist();
    }

    @Test
    void malformedArchiveIsReportedAsParsingFailureAndRunnerCleanupStillRuns() throws Exception {
        AtomicBoolean released = new AtomicBoolean();
        var broken = new java.io.InputStream() {

            @Override
            public int read() throws IOException {
                throw new IOException("archive stream interrupted");
            }
        };
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(broken, 0, completedAt, () -> released.set(true)));
        assertThatThrownBy(() -> service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]))).isInstanceOf(LocalCIException.class)
                .hasMessage("Error while parsing build results");
        assertThat(released).isTrue();
        verify(git, times(2)).deleteLocalRepository(any());
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void ioFailureDuringRepositoryDeletionDoesNotDiscardResult() throws Exception {
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(null, 0, completedAt, () -> {
        }));
        doThrow(new IOException("directory locked")).when(git).deleteLocalRepository(any());
        var result = service.runBuildJob(new BuildDownloadMeasurement(), buildJob(RepositoryType.USER, true, null, new String[0]));
        assertThat(result.buildScriptExitCode()).isZero();
        verify(logs, times(2)).appendBuildLogEntry("job", "Error while deleting repository");
        verify(git).clearCloneTokenForCurrentThread();
    }

    @Test
    void jobOfAContainerWithoutTheTestRepositoryReachesTheRunnerWithoutCloningTheTests() throws Exception {
        when(runner.execute(any(), any())).thenReturn(new BuildJobRunnerResult(null, 0, completedAt, () -> {
        }));
        var job = buildJob("job", RepositoryType.USER, true, null, null, new String[0]);

        var result = service.runBuildJob(new BuildDownloadMeasurement(), job);

        assertThat(result.buildScriptExitCode()).isZero();
        var prepared = org.mockito.ArgumentCaptor.forClass(PreparedBuildJob.class);
        verify(runner).execute(eq(job), prepared.capture());
        assertThat(prepared.getValue().testRepository()).as("the instructor's tests are never cloned for this container").isNull();
        verify(git, times(1)).cloneRepository(any(), any());
    }

    private Repository repository(Path path) {
        Repository repository = mock(Repository.class);
        when(repository.getLocalPath()).thenReturn(path);
        return repository;
    }

    private static boolean isCloneOf(Repository repository, String slug) {
        return repository != null && repository.getLocalPath().getFileName().toString().contains(slug);
    }

    private String uri(String slug) {
        return "https://vc.invalid/git/COURSE/" + slug + ".git";
    }

    private BuildJobQueueItem buildJob(RepositoryType trigger, boolean explicitCommits, String solution, String[] auxiliary) {
        return buildJob("job", trigger, explicitCommits, solution, auxiliary);
    }

    private BuildJobQueueItem buildJob(String id, RepositoryType trigger, boolean explicitCommits, String solution, String[] auxiliary) {
        return buildJob(id, trigger, explicitCommits, uri("course-tests"), solution, auxiliary);
    }

    private BuildJobQueueItem buildJob(String id, RepositoryType trigger, boolean explicitCommits, String tests, String solution, String[] auxiliary) {
        var repositories = new RepositoryInfo("repository", RepositoryType.USER, trigger, uri("course-student"), tests, solution, auxiliary, new String[auxiliary.length]);
        var timing = new JobTimingInfo(completedAt.minusMinutes(1), null, null, null, 60);
        var config = new BuildConfig("echo test", "ubuntu:24.04", "commit", explicitCommits ? "assignment-commit" : null, explicitCommits ? "test-commit" : null, "main",
                ProgrammingLanguage.JAVA, null, false, false, List.of("results/*.xml"), 60, "assignment", "tests", "solution", new DockerRunConfig(List.of(), null, 0, 0, 0));
        return new BuildJobQueueItem(id, id, new BuildAgentDTO(null, null, null), 1, 2, 3, 0, 1, null, repositories, timing, config, null, null, "job-clone-token");
    }

    private byte[] archive(Map<String, String> entries) throws IOException {
        try (var output = new ByteArrayOutputStream(); var tar = new TarArchiveOutputStream(output)) {
            for (var item : entries.entrySet()) {
                byte[] bytes = item.getValue().getBytes(StandardCharsets.UTF_8);
                var entry = new TarArchiveEntry(item.getKey());
                entry.setSize(bytes.length);
                tar.putArchiveEntry(entry);
                tar.write(bytes);
                tar.closeArchiveEntry();
            }
            tar.finish();
            return output.toByteArray();
        }
    }
}
