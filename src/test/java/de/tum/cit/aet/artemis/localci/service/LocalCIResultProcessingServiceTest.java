package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.BuildLogDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildResult;
import de.tum.cit.aet.artemis.buildagent.dto.BuildResultLimits;
import de.tum.cit.aet.artemis.buildagent.dto.FinishedBuildJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.JobTimingInfo;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCIJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.LocalCITestJobDTO;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.buildagent.dto.ResultQueueItem;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.api.queue.DistributedQueue;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalQueue;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.dto.BuildJobStatisticsDTO;
import de.tum.cit.aet.artemis.localci.service.ProgrammingExerciseFeedbackCreationService.MergedBuildRun;
import de.tum.cit.aet.artemis.localci.test_repository.BuildJobTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildStatistics;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.exception.BuildTriggerWebsocketError;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildStatisticsRepository;
import de.tum.cit.aet.artemis.programming.service.BuildLogEntryService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseDeletionService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseDeletionService.ResultProcessingPermit;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseGradingService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseGradingService.AppendedContainerResult;
import de.tum.cit.aet.artemis.programming.service.ProgrammingMessagingService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingSubmissionMessagingService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingTriggerService;
import de.tum.cit.aet.artemis.programming.service.TestRepositoryPushService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;

/**
 * Unit tests for turning what a build agent reports back into a result and a row in the build history.
 * <p>
 * This is the last step of a build, and it is the only one that ever writes the outcome down. Whatever it decides is
 * what the student sees: a build that timed out has to be recorded as a timeout rather than a failure, a build whose
 * participation was deleted while it ran must not take the processing thread down with it, and a build that produced no
 * result at all has to end in an error message, because the client waits for a result that will otherwise never arrive.
 */
@ExtendWith(MockitoExtension.class)
class LocalCIResultProcessingServiceTest {

    private static final long PARTICIPATION_ID = 10L;

    private static final long EXERCISE_ID = 3L;

    private static final long COURSE_ID = 1L;

    private static final UUID LISTENER_ID = UUID.randomUUID();

    @Mock
    private ProgrammingExerciseGradingService programmingExerciseGradingService;

    @Mock
    private ProgrammingMessagingService programmingMessagingService;

    @Mock
    private BuildJobTestRepository buildJobRepository;

    @Mock
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Mock
    private ParticipationTestRepository participationRepository;

    @Mock
    private ProgrammingTriggerService programmingTriggerService;

    @Mock
    private BuildLogEntryService buildLogEntryService;

    @Mock
    private ProgrammingExerciseBuildStatisticsRepository programmingExerciseBuildStatisticsRepository;

    @Mock
    private DistributedDataAccessService distributedDataAccessService;

    @Mock
    private TestRepositoryPushService testPushService;

    @Mock
    private ProgrammingSubmissionMessagingService programmingSubmissionMessagingService;

    @Mock
    private LocalCIQueueWebsocketService localCIQueueWebsocketService;

    @Mock
    private ProgrammingExerciseDeletionService programmingExerciseDeletionService;

    @Mock
    private DistributedQueue<ResultQueueItem> resultQueue;

    @Mock
    private DistributedMap<String, Boolean> aggregationLocks;

    @Mock
    private DistributedQueue<ResultQueueItem> deferredResultQueue;

    @Mock
    private ResultProcessingPermit resultProcessingPermit;

    @Mock
    private ResultProcessingPermit followUpProcessingPermit;

    @Mock
    private BuildResult buildResult;

    private LocalCIResultProcessingService resultProcessingService;

    private ProgrammingExercise exercise;

    private ProgrammingExerciseStudentParticipation participation;

    @BeforeEach
    void setUp() throws InterruptedException {
        // the build groups and the saving of a finished job are real, so the multi-container paths are tested through the result processing
        var finishedBuildJobService = new LocalCIFinishedBuildJobService(buildJobRepository, Optional.of(localCIQueueWebsocketService));
        var buildGroupService = new LocalCIBuildGroupService(programmingExerciseGradingService, buildJobRepository, programmingExerciseRepository, participationRepository,
                distributedDataAccessService, programmingExerciseDeletionService, Optional.of(localCIQueueWebsocketService), finishedBuildJobService);
        resultProcessingService = new LocalCIResultProcessingService(programmingExerciseGradingService, programmingMessagingService, buildJobRepository,
                programmingExerciseRepository, participationRepository, programmingTriggerService, buildLogEntryService, programmingExerciseBuildStatisticsRepository,
                distributedDataAccessService, programmingSubmissionMessagingService, programmingExerciseDeletionService, testPushService, buildGroupService,
                finishedBuildJobService);
        // The production executor hands the work to a pool thread, which would make every assertion below a race. This one
        // runs the same task on the calling thread, so the test observes the finished work rather than polling for it.
        ReflectionTestUtils.setField(resultProcessingService, "resultProcessingExecutor", inlineExecutor());
        // init() rebuilds the executor from this property, which a plain unit test does not read; a size of zero would make
        // the pool refuse to be created at all.
        ReflectionTestUtils.setField(resultProcessingService, "concurrentResultProcessingSize", 1);
        exercise = new ProgrammingExercise();
        exercise.setId(EXERCISE_ID);
        participation = new ProgrammingExerciseStudentParticipation();
        participation.setId(PARTICIPATION_ID);
        participation.setProgrammingExercise(exercise);
        lenient().when(distributedDataAccessService.getDistributedBuildResultQueue()).thenReturn(resultQueue);
        lenient().when(programmingExerciseDeletionService.tryAdmitResultProcessing(EXERCISE_ID)).thenReturn(Optional.of(resultProcessingPermit));
        lenient().when(programmingExerciseDeletionService.awaitResultProcessing(EXERCISE_ID)).thenReturn(followUpProcessingPermit);
        lenient().when(programmingExerciseRepository.existsById(EXERCISE_ID)).thenReturn(true);
        lenient().when(programmingExerciseRepository.findCourseIdById(EXERCISE_ID)).thenReturn(Optional.of(COURSE_ID));
        lenient().when(programmingExerciseRepository.getProgrammingExerciseFromParticipation(any())).thenAnswer(invocation -> {
            ProgrammingExerciseParticipation loaded = invocation.getArgument(0);
            return loaded.getProgrammingExercise();
        });
        lenient().when(distributedDataAccessService.getDistributedDeferredBuildResultQueue()).thenReturn(deferredResultQueue);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static ThreadPoolExecutor inlineExecutor() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>()) {

            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
    }

    private static BuildJobQueueItem buildJob(RepositoryType repositoryType, RepositoryType triggeredByPushTo) {
        return buildJob(repositoryType, triggeredByPushTo, EXERCISE_ID, PARTICIPATION_ID, "job-1");
    }

    private static BuildJobQueueItem buildJob(RepositoryType repositoryType, RepositoryType triggeredByPushTo, long exerciseId, long participationId, String id) {
        return new BuildJobQueueItem(id, id, new BuildAgentDTO("agent", "127.0.0.1:5701", "agent"), participationId, 1L, exerciseId, 0, 1, BuildStatus.BUILDING,
                new RepositoryInfo("repo", repositoryType, triggeredByPushTo, "assignment", "tests", "solution", new String[0], new String[0]),
                new JobTimingInfo(ZonedDateTime.now().minusMinutes(1), ZonedDateTime.now().minusMinutes(1), ZonedDateTime.now(), null, 60),
                new BuildConfig(null, "ghcr.io/example/image:1", "commit", "commit", "test-commit", "main", null, null, false, false, List.of(), 0, null, null, null, null), null,
                null, null);
    }

    private static BuildJobQueueItem containerJob(String buildGroupId, int expectedContainerCount, String containerName) {
        return containerJob(RepositoryType.USER, RepositoryType.USER, buildGroupId, expectedContainerCount, containerName);
    }

    private static BuildJobQueueItem containerJob(RepositoryType repositoryType, RepositoryType triggeredByPushTo, String buildGroupId, int expectedContainerCount,
            String containerName) {
        var job = buildJob(repositoryType, triggeredByPushTo);
        return new BuildJobQueueItem(job.id(), job.name(), job.buildAgent(), job.participationId(), job.courseId(), job.exerciseId(), job.retryCount(), job.priority(),
                job.status(), job.repositoryInfo(), job.jobTimingInfo(), job.buildConfig(), job.submissionResult(),
                new BuildJobQueueItem.BuildGroupMembership(buildGroupId, expectedContainerCount, containerName), job.cloneToken());
    }

    private void withQueuedResult(ResultQueueItem item) {
        when(resultQueue.poll()).thenReturn(item);
    }

    private void withParticipation() {
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.of(participation));
    }

    private void withSavedBuildJob() {
        lenient().when(buildJobRepository.findByBuildJobId(anyString())).thenReturn(Optional.empty());
        lenient().when(buildJobRepository.save(any(BuildJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private BuildStatus capturedBuildStatus() {
        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        return saved.getValue().getBuildStatus();
    }

    // --- the average build duration behind the queue estimate ------------------------------------------------------

    /**
     * A successful build of a participation, which is the only path that updates the build duration statistics.
     */
    private void afterASuccessfulBuild() {
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();
    }

    /**
     * Waits until the statistics refresh, which runs on its own thread, is done: it gives its permit back at the very end.
     */
    private void awaitStatisticsRefresh() {
        verify(followUpProcessingPermit, timeout(2000)).close();
    }

    @Test
    void overlappingSuccessfulBuildsShareOneTrailingStatisticsRefresh() throws InterruptedException {
        afterASuccessfulBuild();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return new BuildJobStatisticsDTO(0.0, 0L, EXERCISE_ID);
        }).thenReturn(new BuildJobStatisticsDTO(42.4, 4L, EXERCISE_ID));

        resultProcessingService.processResultAsync();
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 3; i++) {
                resultProcessingService.processResultAsync();
            }
            verify(buildJobRepository).findBuildJobStatisticsByExerciseId(EXERCISE_ID);
        }
        finally {
            release.countDown();
        }
        ArgumentCaptor<ProgrammingExerciseBuildStatistics> saved = ArgumentCaptor.captor();
        verify(programmingExerciseBuildStatisticsRepository, timeout(2000)).save(saved.capture());
        assertThat(saved.getValue().getBuildCountWhenUpdated()).isEqualTo(4L);
        verify(buildJobRepository, times(2)).findBuildJobStatisticsByExerciseId(EXERCISE_ID);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void refreshesStatisticsWhenABuildArrivesDuringOrAfterAFatalWorkerFailure(boolean overlapping) throws InterruptedException {
        afterASuccessfulBuild();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var failed = new CountDownLatch(1);
        var failure = new AssertionError("Unexpected statistics failure");
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenAnswer(invocation -> {
            Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> {
                if (error == failure) {
                    failed.countDown();
                }
            });
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            throw failure;
        }).thenReturn(new BuildJobStatisticsDTO(42.4, 4L, EXERCISE_ID));

        resultProcessingService.processResultAsync();
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            if (overlapping) {
                resultProcessingService.processResultAsync();
            }
        }
        finally {
            release.countDown();
        }
        assertThat(failed.await(5, TimeUnit.SECONDS)).isTrue();
        if (!overlapping) {
            resultProcessingService.processResultAsync();
        }

        verify(programmingExerciseBuildStatisticsRepository, timeout(2000)).save(any());
        verify(buildJobRepository, times(2)).findBuildJobStatisticsByExerciseId(EXERCISE_ID);
    }

    @Test
    void aSuccessfulBuildRecordsTheAverageDurationOfAnExerciseThatHasNoneYet() {
        // The queue estimate a waiting student sees is computed from this average, so the first build has to establish it.
        afterASuccessfulBuild();
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenReturn(new BuildJobStatisticsDTO(42.4, 5L, EXERCISE_ID));
        when(programmingExerciseBuildStatisticsRepository.findByExerciseId(EXERCISE_ID)).thenReturn(Optional.empty());
        when(programmingExerciseRepository.getReferenceById(EXERCISE_ID)).thenReturn(exercise);

        resultProcessingService.processResultAsync();

        ArgumentCaptor<ProgrammingExerciseBuildStatistics> saved = ArgumentCaptor.captor();
        verify(programmingExerciseBuildStatisticsRepository, timeout(2000)).save(saved.capture());
        assertThat(saved.getValue().getExercise()).as("the row belongs to the exercise that was built").isSameAs(exercise);
        assertThat(saved.getValue().getBuildDurationSeconds()).as("the average is rounded to whole seconds").isEqualTo(42L);
        assertThat(saved.getValue().getBuildCountWhenUpdated()).isEqualTo(5L);
    }

    @Test
    void aStatisticsRowCreatedByAConcurrentBuildIsUpdatedInstead() {
        // The template and solution build of an exercise finish together and both see no row: the second insert hits the unique exercise id.
        afterASuccessfulBuild();
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenReturn(new BuildJobStatisticsDTO(42.4, 5L, EXERCISE_ID));
        when(programmingExerciseBuildStatisticsRepository.findByExerciseId(EXERCISE_ID)).thenReturn(Optional.empty());
        when(programmingExerciseBuildStatisticsRepository.save(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint uc_exercise_id"));

        resultProcessingService.processResultAsync();

        verify(programmingExerciseBuildStatisticsRepository, timeout(2000)).updateStatistics(42L, 5L, EXERCISE_ID);
    }

    @Test
    void aSuccessfulBuildUpdatesAnAverageThatHasChanged() {
        afterASuccessfulBuild();
        var existing = new ProgrammingExerciseBuildStatistics(exercise, 30L, 5L);
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenReturn(new BuildJobStatisticsDTO(60.0, 6L, EXERCISE_ID));
        when(programmingExerciseBuildStatisticsRepository.findByExerciseId(EXERCISE_ID)).thenReturn(Optional.of(existing));

        resultProcessingService.processResultAsync();

        verify(programmingExerciseBuildStatisticsRepository, timeout(2000)).updateStatistics(60L, 6L, EXERCISE_ID);
    }

    @Test
    void aSuccessfulBuildThatChangesNothingDoesNotWriteTheStatisticsAgain() {
        // Every build of every student would otherwise write this row, which is a write per build for no new information.
        afterASuccessfulBuild();
        var existing = new ProgrammingExerciseBuildStatistics(exercise, 60L, 5L);
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenReturn(new BuildJobStatisticsDTO(60.0, 6L, EXERCISE_ID));
        when(programmingExerciseBuildStatisticsRepository.findByExerciseId(EXERCISE_ID)).thenReturn(Optional.of(existing));

        resultProcessingService.processResultAsync();

        awaitStatisticsRefresh();
        verify(programmingExerciseBuildStatisticsRepository, never()).updateStatistics(anyLong(), anyLong(), anyLong());
    }

    @Test
    void anExerciseNobodyHasBuiltYetGetsNoStatisticsRow() {
        afterASuccessfulBuild();
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenReturn(new BuildJobStatisticsDTO(0.0, 0L, EXERCISE_ID));

        resultProcessingService.processResultAsync();

        awaitStatisticsRefresh();
        verify(programmingExerciseBuildStatisticsRepository, never()).save(any());
    }

    @Test
    void aFailureWhileUpdatingTheStatisticsDoesNotAffectTheResultThatWasJustSaved() {
        // The statistics are a convenience; losing them must not cost the student the result of their build.
        afterASuccessfulBuild();
        when(buildJobRepository.findBuildJobStatisticsByExerciseId(EXERCISE_ID)).thenThrow(new IllegalStateException("the database is gone"));

        resultProcessingService.processResultAsync();

        // The statistics update runs on its own thread, so the failure has to be observed before the build job is asserted on.
        verify(buildJobRepository, timeout(2000)).findBuildJobStatisticsByExerciseId(EXERCISE_ID);
        verify(buildJobRepository).save(any(BuildJob.class));
    }

    @Test
    void aParticipationThatArrivesWithoutItsExerciseHasItLoadedFromTheDatabase() {
        // The grading needs the exercise and its build config; without them the result could not be scored at all.
        var withoutExercise = new ProgrammingExerciseStudentParticipation();
        withoutExercise.setId(PARTICIPATION_ID);
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.of(withoutExercise));
        when(programmingExerciseRepository.getProgrammingExerciseFromParticipation(withoutExercise)).thenReturn(exercise);
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        assertThat(withoutExercise.getProgrammingExercise()).isSameAs(exercise);
        verify(programmingExerciseGradingService).processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean());
    }

    @Test
    void aResultWithMoreTestsThanTheLimitIsShortenedBeforeItIsGraded() {
        List<LocalCITestJobDTO> tests = Collections.nCopies(BuildResultLimits.MAX_TESTS + 1, new LocalCITestJobDTO("test", List.of()));
        BuildResult oversized = new BuildResult("main", "a", "b", true, ZonedDateTime.now(), List.of(new LocalCIJobDTO(List.of(), tests)), List.of(), List.of(), false, 0);
        withQueuedResult(new ResultQueueItem(oversized, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildResult> graded = ArgumentCaptor.captor();
        verify(programmingExerciseGradingService).processNewProgrammingExerciseResult(any(), graded.capture(), anyBoolean());
        assertThat(graded.getValue().jobs().getFirst().successfulTests()).hasSize(BuildResultLimits.MAX_TESTS);
    }

    @Test
    void aResultWhoseParticipationBelongsToAnotherExerciseIsDroppedBeforeItIsGraded() {
        ProgrammingExercise otherExercise = new ProgrammingExercise();
        otherExercise.setId(EXERCISE_ID + 1);
        participation.setProgrammingExercise(otherExercise);
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();

        resultProcessingService.processResultAsync();

        verifyNoInteractions(programmingExerciseGradingService);
        verify(buildJobRepository, never()).save(any(BuildJob.class));
    }

    @Test
    void aResultWhoseCourseIsNotTheCourseOfTheExerciseIsDropped() {
        when(programmingExerciseRepository.findCourseIdById(EXERCISE_ID)).thenReturn(Optional.of(COURSE_ID + 1));
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();

        resultProcessingService.processResultAsync();

        verifyNoInteractions(programmingExerciseGradingService);
        verify(buildJobRepository, never()).save(any(BuildJob.class));
    }

    @Test
    void aResultWhoseJobIdBelongsToAnotherParticipationIsDropped() {
        BuildJob recorded = new BuildJob();
        recorded.setParticipationId(PARTICIPATION_ID + 1);
        recorded.setExerciseId(EXERCISE_ID);
        when(buildJobRepository.findByBuildJobId("job-1")).thenReturn(Optional.of(recorded));
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();

        resultProcessingService.processResultAsync();

        verifyNoInteractions(programmingExerciseGradingService);
        verify(buildJobRepository, never()).save(any(BuildJob.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "participation", "exercise", "course" })
    void aMissingParticipationCannotOverwriteAnotherJobsRecord(String mismatchedOwner) {
        withSavedBuildJob();
        BuildJob recorded = new BuildJob();
        recorded.setId(55L);
        recorded.setParticipationId(PARTICIPATION_ID + (mismatchedOwner.equals("participation") ? 1 : 0));
        recorded.setExerciseId(EXERCISE_ID + (mismatchedOwner.equals("exercise") ? 1 : 0));
        recorded.setCourseId(COURSE_ID + (mismatchedOwner.equals("course") ? 1 : 0));
        when(buildJobRepository.findByBuildJobId("job-1")).thenReturn(Optional.of(recorded));
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.empty());
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));

        resultProcessingService.processResultAsync();

        verifyNoInteractions(programmingExerciseGradingService);
        verify(buildJobRepository, never()).save(any(BuildJob.class));
    }

    @Test
    void aMissingParticipationStillRecordsItsOwnBuild() {
        withSavedBuildJob();
        BuildJob recorded = new BuildJob();
        recorded.setId(55L);
        recorded.setParticipationId(PARTICIPATION_ID);
        recorded.setExerciseId(EXERCISE_ID);
        recorded.setCourseId(COURSE_ID);
        when(buildJobRepository.findByBuildJobId("job-1")).thenReturn(Optional.of(recorded));
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.empty());
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo(55L);
        assertThat(saved.getValue().getParticipationId()).isEqualTo(PARTICIPATION_ID);
        verifyNoInteractions(programmingExerciseGradingService);
    }

    @Test
    void aResultIsKeptForALaterAttemptWhenTheConsistencyCheckCannotReadTheDatabase() {
        when(programmingExerciseRepository.findCourseIdById(EXERCISE_ID)).thenThrow(new DataAccessResourceFailureException("no connection"));
        ResultQueueItem item = new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null);
        withQueuedResult(item);
        withParticipation();

        resultProcessingService.processResultAsync();

        verify(deferredResultQueue).add(item);
        verifyNoInteractions(programmingExerciseGradingService);
    }

    @Test
    void aResultIsKeptWhenTheParticipationLookupFailsAndAgainWhenTheRetryFindsTheDatabaseStillUnavailable() {
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenThrow(new DataAccessResourceFailureException("no connection"));
        ResultQueueItem item = new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null);
        withQueuedResult(item);

        resultProcessingService.processResultAsync();
        verify(deferredResultQueue, times(1)).add(item);

        // the retry polls the deferred queue and finds the database still unavailable
        when(deferredResultQueue.poll()).thenReturn(item);
        resultProcessingService.processDeferredResultAsync();

        verify(deferredResultQueue, times(2)).add(item);
        verifyNoInteractions(programmingExerciseGradingService);
    }

    @Test
    void aDeferredResultIsKeptWhenItsParticipationCannotBeReadOnRetry() {
        when(programmingExerciseRepository.findCourseIdById(EXERCISE_ID)).thenThrow(new DataAccessResourceFailureException("no connection"));
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.of(participation))
                .thenThrow(new DataAccessResourceFailureException("still no connection"));
        ResultQueueItem item = new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null);
        withQueuedResult(item);
        when(deferredResultQueue.poll()).thenReturn(item);

        resultProcessingService.processResultAsync();
        resultProcessingService.processDeferredResultAsync();

        verify(deferredResultQueue, times(2)).add(item);
        verifyNoInteractions(programmingExerciseGradingService);
        verify(buildJobRepository, never()).save(any(BuildJob.class));
    }

    // --- lifecycle and health --------------------------------------------------------------------------------------

    @Test
    void init_listensOnTheResultQueueSoResultsAreProcessedWhenTheyArrive() {
        // Without the listener nothing processes a result until the polling schedule fires, which delays every build result.
        when(resultQueue.addItemListener(any())).thenReturn(LISTENER_ID);

        resultProcessingService.init();

        verify(resultQueue).addItemListener(any());
    }

    @Test
    void removeListener_stopsListeningAndShutsTheExecutorDown() {
        when(resultQueue.addItemListener(any())).thenReturn(LISTENER_ID);
        resultProcessingService.init();
        when(distributedDataAccessService.isInstanceRunning()).thenReturn(true);

        resultProcessingService.removeListener();

        verify(resultQueue).removeListener(LISTENER_ID);
    }

    @Test
    void removeListener_whenTheClusterIsAlreadyGone_doesNotTryToDeregister() {
        // On shutdown the distributed instance can be down first; deregistering then would throw during shutdown.
        when(distributedDataAccessService.isInstanceRunning()).thenReturn(false);

        resultProcessingService.removeListener();

        verify(resultQueue, never()).removeListener(any(UUID.class));
    }

    @Test
    void logResultProcessorHealth_reportsTheQueueWithoutFailing() {
        // The health log is what surfaces a stuck processor, so it must survive being called when nothing has been processed.
        ReflectionTestUtils.setField(resultProcessingService, "resultProcessingExecutor", inlineExecutor());
        when(distributedDataAccessService.getResultQueueSize()).thenReturn(3);

        assertThatCode(() -> resultProcessingService.logResultProcessorHealth()).doesNotThrowAnyException();
    }

    @Test
    void theQueueListenerProcessesAResultAsSoonAsItIsAdded() {
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.new ResultQueueListener().itemAdded(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));

        verify(buildJobRepository).save(any(BuildJob.class));
    }

    @Test
    void theQueueListenerIgnoresARemovedItem() {
        assertThatCode(() -> resultProcessingService.new ResultQueueListener()
                .itemRemoved(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null))).doesNotThrowAnyException();
    }

    @Test
    void processResultAsync_whenTheExecutorIsSaturated_dropsTheAttemptInsteadOfFailing() {
        // The result stays in the queue and the next poll picks it up, so a rejected task is not a lost result.
        ThreadPoolExecutor saturated = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>()) {

            @Override
            public void execute(Runnable command) {
                throw new RejectedExecutionException("queue is full");
            }
        };
        ReflectionTestUtils.setField(resultProcessingService, "resultProcessingExecutor", saturated);

        assertThatCode(() -> resultProcessingService.processResultAsync()).doesNotThrowAnyException();
    }

    @Test
    void aFinishedBuildIsAlsoPushedToTheBuildQueueView() {
        // The instructor's build queue page is driven by this notification; without it a finished build stays listed as running.
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        var finished = new BuildJob();
        finished.setBuildJobId("job-1");
        finished.setCourseId(1L);
        finished.setParticipationId(PARTICIPATION_ID);
        finished.setExerciseId(EXERCISE_ID);
        finished.setName("job-1");
        finished.setBuildStatus(BuildStatus.SUCCESSFUL);
        finished.setBuildSubmissionDate(ZonedDateTime.now().minusMinutes(1));
        finished.setBuildStartDate(ZonedDateTime.now().minusMinutes(1));
        finished.setBuildCompletionDate(ZonedDateTime.now());
        when(buildJobRepository.findWithDataByBuildJobId("job-1")).thenReturn(Optional.of(finished));

        resultProcessingService.processResultAsync();

        verify(localCIQueueWebsocketService).sendFinishedBuildJobOverWebsocket(any());
    }

    @Test
    void anExceptionWhilePushingTheFinishedBuildDoesNotLoseTheBuildJob() {
        // The row in the build history matters more than the live view, so the notification must not take the save down.
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(buildJobRepository.findWithDataByBuildJobId("job-1")).thenThrow(new IllegalStateException("the websocket broker is gone"));

        resultProcessingService.processResultAsync();

        verify(buildJobRepository).save(any(BuildJob.class));
    }

    @Test
    void anEmptyResultQueueIsNotAnError() {
        when(resultQueue.poll()).thenReturn(null);

        resultProcessingService.processResultAsync();

        verifyNoInteractions(participationRepository, buildJobRepository, programmingExerciseGradingService);
    }

    @Test
    void twoResultsOfTheSameExerciseCanBeGradedConcurrently() throws Exception {
        var lifecycle = new ProgrammingExerciseDeletionService(null, null, null, Optional.empty(), null, null, null, Optional.empty(), new LocalDataProviderService());
        var finishedBuildJobService = new LocalCIFinishedBuildJobService(buildJobRepository, Optional.of(localCIQueueWebsocketService));
        var buildGroupService = new LocalCIBuildGroupService(programmingExerciseGradingService, buildJobRepository, programmingExerciseRepository, participationRepository,
                distributedDataAccessService, lifecycle, Optional.of(localCIQueueWebsocketService), finishedBuildJobService);
        var service = new LocalCIResultProcessingService(programmingExerciseGradingService, programmingMessagingService, buildJobRepository, programmingExerciseRepository,
                participationRepository, programmingTriggerService, buildLogEntryService, programmingExerciseBuildStatisticsRepository, distributedDataAccessService,
                programmingSubmissionMessagingService, lifecycle, testPushService, buildGroupService, finishedBuildJobService);
        var executor = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());
        ReflectionTestUtils.setField(service, "resultProcessingExecutor", executor);
        withParticipation();
        withSavedBuildJob();
        when(resultQueue.poll()).thenReturn(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null),
                new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER, EXERCISE_ID, PARTICIPATION_ID, "job-2"), List.of(), null));
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return new Result();
        }).when(programmingExerciseGradingService).processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean());
        try {
            service.processResultAsync();
            service.processResultAsync();
            assertThat(entered.await(5, TimeUnit.SECONDS)).as("both same-exercise results enter grading before either finishes").isTrue();
            verify(deferredResultQueue, never()).add(any());
        }
        finally {
            release.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void aBusyExerciseDoesNotConsumeAResultWorkerOrDiscardTheResult() {
        ResultQueueItem item = new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null);
        withQueuedResult(item);
        when(programmingExerciseDeletionService.tryAdmitResultProcessing(EXERCISE_ID)).thenReturn(Optional.empty());

        resultProcessingService.processResultAsync();

        verifyNoInteractions(participationRepository, buildJobRepository, programmingExerciseGradingService);
        verify(deferredResultQueue).add(item);
        verifyNoInteractions(resultProcessingPermit);
    }

    @Test
    void deferredResultIsGradedWhenTheExerciseRemainsAfterDeletionFails() throws InterruptedException {
        var permitClosures = new CountDownLatch(2);
        Answer<Void> recordPermitClosure = invocation -> {
            permitClosures.countDown();
            return null;
        };
        doAnswer(recordPermitClosure).when(resultProcessingPermit).close();
        doAnswer(recordPermitClosure).when(followUpProcessingPermit).close();
        ResultQueueItem item = new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null);
        when(deferredResultQueue.poll()).thenReturn(item);
        withParticipation();
        withSavedBuildJob();
        when(programmingExerciseGradingService.processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean())).thenReturn(new Result());

        resultProcessingService.processDeferredResultAsync();

        assertThat(permitClosures.await(5, TimeUnit.SECONDS)).as("result processing and its asynchronous build-statistics follow-up both release their permits").isTrue();
        verify(programmingExerciseGradingService).processNewProgrammingExerciseResult(participation, buildResult, false);
        verify(resultProcessingPermit).close();
        verify(followUpProcessingPermit).close();
        verify(deferredResultQueue, never()).add(any());
    }

    @Test
    void oneWorkerProcessesAnotherExerciseWhileDeletionHoldsTheFirstLock() {
        var ordinary = new LocalQueue<ResultQueueItem>(new LinkedBlockingQueue<>(), "ordinary-results");
        var deferred = new LocalQueue<ResultQueueItem>(new LinkedBlockingQueue<>(), "deferred-results");
        when(distributedDataAccessService.getDistributedBuildResultQueue()).thenReturn(ordinary);
        when(distributedDataAccessService.getDistributedDeferredBuildResultQueue()).thenReturn(deferred);
        var deleting = new AtomicBoolean(true);
        when(programmingExerciseDeletionService.tryAdmitResultProcessing(EXERCISE_ID))
                .thenAnswer(invocation -> deleting.get() ? Optional.empty() : Optional.of(resultProcessingPermit));
        when(programmingExerciseDeletionService.tryAdmitResultProcessing(4L)).thenReturn(Optional.of(resultProcessingPermit));
        withParticipation();
        var otherExercise = new ProgrammingExercise();
        otherExercise.setId(4L);
        var otherParticipation = new ProgrammingExerciseStudentParticipation();
        otherParticipation.setId(11L);
        otherParticipation.setProgrammingExercise(otherExercise);
        when(participationRepository.findWithProgrammingExerciseById(11L)).thenReturn(Optional.of(otherParticipation));
        when(programmingExerciseRepository.findCourseIdById(4L)).thenReturn(Optional.of(COURSE_ID));
        withSavedBuildJob();
        when(programmingExerciseGradingService.processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean())).thenReturn(new Result());
        ResultQueueItem busy = new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null);
        resultProcessingService.init();
        try {
            ordinary.add(busy);
            ordinary.add(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER, 4L, 11L, "job-2"), List.of(), null));
            verify(programmingExerciseGradingService, timeout(5000)).processNewProgrammingExerciseResult(otherParticipation, buildResult, false);
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(deferred.getAll()).containsExactly(busy));
            verify(participationRepository, never()).findWithProgrammingExerciseById(PARTICIPATION_ID);
            var scheduler = new LocalCIResultListenerService(distributedDataAccessService, resultProcessingService);
            scheduler.processQueuedResults();
            ThreadPoolExecutor executor = (ThreadPoolExecutor) ReflectionTestUtils.getField(resultProcessingService, "resultProcessingExecutor");
            await().atMost(Duration.ofSeconds(5)).until(() -> executor.getCompletedTaskCount() >= 3);
            assertThat(deferred.getAll()).containsExactly(busy);
            deleting.set(false);
            scheduler.processQueuedResults();
            verify(programmingExerciseGradingService, timeout(5000)).processNewProgrammingExerciseResult(participation, buildResult, false);
            verify(programmingExerciseGradingService, times(2)).processNewProgrammingExerciseResult(any(), any(), anyBoolean());
        }
        finally {
            resultProcessingService.removeListener();
        }
    }

    @Test
    void aQueueItemWithoutABuildResultIsSkipped() {
        // Without a build result there is nothing to grade and nothing to record, so the item is dropped rather than saved as failed.
        withQueuedResult(new ResultQueueItem(null, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));

        resultProcessingService.processResultAsync();

        verifyNoInteractions(buildJobRepository, programmingExerciseGradingService);
    }

    @Test
    void aSuccessfulBuildIsGradedRecordedAndPushedToTheStudent() {
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        Result result = new Result();
        when(programmingExerciseGradingService.processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean())).thenReturn(result);

        resultProcessingService.processResultAsync();

        assertThat(capturedBuildStatus()).isEqualTo(BuildStatus.SUCCESSFUL);
        verify(programmingMessagingService).notifyUserAboutNewResult(result, participation);
    }

    @Test
    void aBuildThatWasCancelledIsRecordedAsCancelled() {
        // The build history is what an instructor reads when a student says their build never ran, so a cancelled build must
        // not be indistinguishable from one that failed on its own.
        var job = buildJob(RepositoryType.USER, RepositoryType.USER);
        var cancellation = new RuntimeException("Build job with id job-1 was cancelled.", new CancellationException());
        withQueuedResult(new ResultQueueItem(buildResult, job, List.of(), cancellation));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        assertThat(capturedBuildStatus()).isEqualTo(BuildStatus.CANCELLED);
    }

    @Test
    void aBuildThatRanOutOfTimeIsRecordedAsATimeout() {
        var timeout = new RuntimeException("took too long", new TimeoutException());
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), timeout));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        assertThat(capturedBuildStatus()).isEqualTo(BuildStatus.TIMEOUT);
    }

    @Test
    void aBuildThatFailedForAnyOtherReasonIsRecordedAsFailed() {
        var failure = new RuntimeException("the container died", new IllegalStateException());
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), failure));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        assertThat(capturedBuildStatus()).isEqualTo(BuildStatus.FAILED);
    }

    @Test
    void aBuildWhoseResultCouldNotBeProducedEndsInAnErrorForTheStudent() {
        // Nothing else will arrive for this submission, so without the error the client waits for a result forever.
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(programmingExerciseGradingService.processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean())).thenReturn(null);

        resultProcessingService.processResultAsync();

        verify(programmingSubmissionMessagingService).notifyUserAboutSubmissionError(any(Participation.class), any(BuildTriggerWebsocketError.class));
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
    }

    @Test
    void aBuildWhoseParticipationWasDeletedWhileItRanIsStillRecorded() {
        // The build still happened, and dropping it would leave a job in the history that never finished.
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.empty());
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        assertThat(capturedBuildStatus()).isEqualTo(BuildStatus.SUCCESSFUL);
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(programmingSubmissionMessagingService, never()).notifyUserAboutSubmissionError(any(Participation.class), any());
    }

    @Test
    void aResultForADeletedParticipationReplacesTheRecordOfTheSameParticipation() {
        BuildJob recorded = new BuildJob();
        recorded.setId(77L);
        recorded.setParticipationId(PARTICIPATION_ID);
        recorded.setExerciseId(EXERCISE_ID);
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.empty());
        when(buildJobRepository.findByBuildJobId("job-1")).thenReturn(Optional.of(recorded));
        when(buildJobRepository.save(any(BuildJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo(77L);
    }

    @Test
    void anAdmittedResultFinishesWhenDeletionStartsBeforeGrading() {
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        // The marker can appear after admission. Deletion must drain this writer instead of discarding its result.
        lenient().when(programmingExerciseDeletionService.isBeingDeleted(EXERCISE_ID)).thenReturn(true);
        when(programmingExerciseGradingService.processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean())).thenReturn(new Result());

        resultProcessingService.processResultAsync();

        verify(programmingExerciseGradingService).processNewProgrammingExerciseResult(participation, buildResult, false);
        verify(programmingMessagingService).notifyUserAboutNewResult(any(), any());
    }

    @Test
    void aSolutionBuildDuringDeletionIsDeferredWithoutStartingFollowUps() {
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.SOLUTION, RepositoryType.TESTS), List.of(), null));
        when(programmingExerciseDeletionService.tryAdmitResultProcessing(EXERCISE_ID)).thenReturn(Optional.empty());

        resultProcessingService.processResultAsync();

        verifyNoInteractions(programmingTriggerService, programmingExerciseGradingService, buildJobRepository);
        verify(deferredResultQueue).add(any());
    }

    @Test
    void aResultThatCannotBeWrittenBecauseTheParticipationWasDeletedMeanwhileIsDropped() {
        // The deletion removed the participation between loading it and saving the result, so the foreign key rejects the insert. This must not take the thread down.
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(programmingExerciseGradingService.processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean()))
                .thenThrow(new DataIntegrityViolationException("fk_result_exercise_id"));
        when(participationRepository.existsById(PARTICIPATION_ID)).thenReturn(false);

        resultProcessingService.processResultAsync();

        assertThat(capturedBuildStatus()).isEqualTo(BuildStatus.SUCCESSFUL);
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(programmingSubmissionMessagingService, never()).notifyUserAboutSubmissionError(any(Participation.class), any());
    }

    @Test
    void deletedExerciseDoesNotGetStatisticsFromAsyncFollowUp() throws InterruptedException {
        afterASuccessfulBuild();
        CountDownLatch existenceChecked = new CountDownLatch(1);
        when(programmingExerciseRepository.existsById(EXERCISE_ID)).thenAnswer(invocation -> {
            existenceChecked.countDown();
            return false;
        });

        resultProcessingService.processResultAsync();

        assertThat(existenceChecked.await(5, TimeUnit.SECONDS)).isTrue();
        verifyNoInteractions(programmingExerciseBuildStatisticsRepository);
    }

    @Test
    void deletedExerciseDoesNotGetAnotherTemplateBuildFromAsyncFollowUp() throws InterruptedException {
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.SOLUTION, RepositoryType.TESTS), List.of(), null));
        withSavedBuildJob();
        CountDownLatch existenceChecked = new CountDownLatch(1);
        when(programmingExerciseRepository.existsById(EXERCISE_ID)).thenAnswer(invocation -> {
            existenceChecked.countDown();
            return false;
        });

        resultProcessingService.processResultAsync();

        assertThat(existenceChecked.await(5, TimeUnit.SECONDS)).isTrue();
        verifyNoInteractions(programmingTriggerService);
    }

    @Test
    void aConstraintViolationOfAnExistingParticipationIsNotHidden() {
        // Only the loss of the participation explains the violation. Any other one is a defect and must stay visible.
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        when(programmingExerciseGradingService.processNewProgrammingExerciseResult(any(), any(BuildResult.class), anyBoolean()))
                .thenThrow(new DataIntegrityViolationException("not null"));
        when(participationRepository.existsById(PARTICIPATION_ID)).thenReturn(true);
        withSavedBuildJob();

        assertThatThrownBy(() -> resultProcessingService.processResultAsync()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theBuildLogsOfAFinishedBuildAreKept() {
        // The logs are the only way an instructor can see why a build failed, and they are not in the result.
        var logs = List.of(new BuildLogDTO(ZonedDateTime.now(), "compilation failed"));
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), logs, null));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        verify(buildLogEntryService).saveBuildLogsToFile(logs, "job-1", exercise);
    }

    @Test
    void aSolutionBuildCausedByAPushToTheTestsRebuildsTheTemplate() throws Exception {
        // The template is expected to fail the new tests; without this rebuild its old result keeps claiming it passes them.
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.SOLUTION, RepositoryType.TESTS), List.of(), null));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        verify(programmingTriggerService, timeout(2000)).triggerTemplateBuildAndNotifyUser(EXERCISE_ID, "test-commit", SubmissionType.TEST, RepositoryType.TESTS);
    }

    @Test
    void aBuildOfAStudentRepositoryDoesNotRebuildTheTemplate() {
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        withSavedBuildJob();

        resultProcessingService.processResultAsync();

        verify(programmingTriggerService, never()).triggerTemplateBuildAndNotifyUser(anyLong(), anyString(), any(), any());
    }

    @Test
    void aFinishedBuildReplacesTheRowOfAnEarlierAttemptWithTheSameId() {
        // A retried job keeps its id, so saving it as a new row would leave the build history with two entries for one build.
        var existing = new BuildJob();
        existing.setId(55L);
        withQueuedResult(new ResultQueueItem(buildResult, buildJob(RepositoryType.USER, RepositoryType.USER), List.of(), null));
        withParticipation();
        when(buildJobRepository.findByBuildJobId("job-1")).thenReturn(Optional.of(existing));
        when(buildJobRepository.save(any(BuildJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo(55L);
    }

    // --- a container of a multi-container build --------------------------------------------------------------------

    @Test
    void aContainerWhoseFinalizationFailsKeepsItsJobLinkedToTheAggregate() {
        // reading the group's jobs fails, so the finalization fails after the job was linked
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 2, "container_a"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of());
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, false));
        when(buildJobRepository.findAllByBuildGroupId("group-1")).thenThrow(new IllegalStateException("the group's jobs could not be read"));

        resultProcessingService.processResultAsync();

        // saved exactly once: linked to the aggregate with the status the agent reported, never again as failed
        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        assertThat(saved.getValue().getBuildStatus()).isEqualTo(BuildStatus.SUCCESSFUL);
        assertThat(saved.getValue().getResult()).isSameAs(aggregatedResult);
        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
        // the aggregate is still in progress, so the student is told neither of a result nor of an error
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(programmingSubmissionMessagingService, never()).notifyUserAboutSubmissionError(any(Participation.class), any(BuildTriggerWebsocketError.class));
        verify(aggregationLocks).unlock("group-1");
    }

    /** Its result was merged, so whether it failed to build is the container's own verdict, not the failed save. */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void aFailedJobSaveRetriesTheLinkToTheFirstAggregateUnderTheParticipationLock(boolean containerFailed) {
        // the link's save fails, the recovery's save succeeds
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 2, "container_a"), List.of(), null));
        withParticipation();
        lenient().when(buildJobRepository.findByBuildJobId(anyString())).thenReturn(Optional.empty());
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of());
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, containerFailed));
        List<BuildJob> recordedJobs = new ArrayList<>();
        when(buildJobRepository.findAllByBuildGroupId("group-1")).thenReturn(recordedJobs);
        when(buildJobRepository.save(any(BuildJob.class))).thenThrow(new IllegalStateException("connection lost")).thenAnswer(invocation -> {
            BuildJob retried = invocation.getArgument(0);
            recordedJobs.add(retried);
            return retried;
        });

        resultProcessingService.processResultAsync();

        String participationLock = LocalCIBuildGroupService.participationLockKey(PARTICIPATION_ID);
        InOrder order = inOrder(aggregationLocks, buildJobRepository);
        order.verify(aggregationLocks).lock(participationLock);
        order.verify(buildJobRepository, times(2)).save(any(BuildJob.class));
        order.verify(aggregationLocks).unlock(participationLock);
        assertThat(recordedJobs).hasSize(1);
        BuildJob recorded = recordedJobs.getFirst();
        assertThat(recorded.getBuildStatus()).isEqualTo(BuildStatus.SUCCESSFUL);
        assertThat(recorded.getResult()).isSameAs(aggregatedResult);
        assertThat(recorded.isBuildFailed()).as("the verdict of the merged container").isEqualTo(containerFailed);
        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
        verify(aggregationLocks).unlock("group-1");
    }

    @Test
    void repeatedLinkFailuresNeverFallBackToSavingWithoutTheContainerReport() {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 2, "container_a"), List.of(), null));
        withParticipation();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        Result aggregate = new Result();
        aggregate.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregate, true));
        when(buildJobRepository.save(any(BuildJob.class))).thenThrow(new IllegalStateException("connection lost"));

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildJob> attempts = ArgumentCaptor.captor();
        verify(buildJobRepository, times(3)).save(attempts.capture());
        assertThat(attempts.getAllValues()).allSatisfy(job -> {
            assertThat(job.getResult()).isSameAs(aggregate);
            assertThat(job.isBuildFailed()).isTrue();
        });
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(aggregationLocks).unlock("group-1");
    }

    /**
     * A container whose result could not be merged is missing from the merged result, so it counts as failed to build: the
     * student then sees a failed build rather than only the missing tests as failed.
     */
    @Test
    void aContainerWhoseResultCannotBeMergedCountsAsFailedToBuild() {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 1, "container_a"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of());
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenThrow(new IllegalStateException("the result could not be merged"));

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        assertThat(saved.getValue().getBuildStatus()).isEqualTo(BuildStatus.ERROR);
        assertThat(saved.getValue().getResult()).isNull();
        assertThat(saved.getValue().isBuildFailed()).as("an unmerged container counts as failed to build").isTrue();
        verify(aggregationLocks).unlock("group-1");
    }

    /** The group reports later: its result, which shows the unmerged container as failed, or its failure once its last container has finished. */
    @Test
    void aContainerWhoseResultCannotBeMergedWhileASiblingRunsSendsNoErrorYet() throws Exception {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob(RepositoryType.SOLUTION, RepositoryType.TESTS, "group-1", 2, "container_a"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of());
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenThrow(new IllegalStateException("the result could not be merged"));
        when(buildJobRepository.findAllByBuildGroupId("group-1"))
                .thenReturn(List.of(new BuildJob(containerJob(RepositoryType.SOLUTION, RepositoryType.TESTS, "group-1", 2, "container_a"), BuildStatus.ERROR, null),
                        new BuildJob(containerJob(RepositoryType.SOLUTION, RepositoryType.TESTS, "group-1", 2, "container_b"), BuildStatus.BUILDING, null)));

        resultProcessingService.processResultAsync();

        verify(programmingSubmissionMessagingService, never()).notifyUserAboutSubmissionError(any(Participation.class), any(BuildTriggerWebsocketError.class));
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(programmingTriggerService, never()).triggerTemplateBuildAndNotifyUser(anyLong(), any(), any(), any());
    }

    @Test
    void theLastUnmergedSolutionContainerReportsTheErrorAndTriggersTheTemplate() throws Exception {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob(RepositoryType.SOLUTION, RepositoryType.TESTS, "group-1", 2, "container_b"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of());
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_b"), isNull(), any()))
                .thenThrow(new IllegalStateException("the result could not be merged"));
        // the sibling's result could not be merged either, so the complete group has no aggregate to report
        when(buildJobRepository.findAllByBuildGroupId("group-1"))
                .thenReturn(List.of(new BuildJob(containerJob(RepositoryType.SOLUTION, RepositoryType.TESTS, "group-1", 2, "container_a"), BuildStatus.ERROR, null),
                        new BuildJob(containerJob(RepositoryType.SOLUTION, RepositoryType.TESTS, "group-1", 2, "container_b"), BuildStatus.ERROR, null)));

        resultProcessingService.processResultAsync();

        verify(programmingSubmissionMessagingService).notifyUserAboutSubmissionError(any(Participation.class), any(BuildTriggerWebsocketError.class));
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(programmingTriggerService, timeout(2000)).triggerTemplateBuildAndNotifyUser(EXERCISE_ID, "test-commit", SubmissionType.TEST, RepositoryType.TESTS);
    }

    @Test
    void theLastContainerReportsTheAssessmentItsFeedbackWasMergedIntoEvenWithoutACompletionDate() {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 1, "container_a"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        // no aggregate before the append, the appended one once the job links to it
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of(), List.of(7L));
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, false));
        when(buildJobRepository.findAllByBuildGroupId("group-1"))
                .thenReturn(List.of(new BuildJob(containerJob("group-1", 1, "container_a"), BuildStatus.SUCCESSFUL, aggregatedResult)));
        Result draftAssessment = new Result();
        draftAssessment.setId(3L);
        draftAssessment.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        draftAssessment.setCompletionDate(null);
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), any(), eq(true), eq(false), any(), any())).thenReturn(draftAssessment);

        resultProcessingService.processResultAsync();

        verify(programmingMessagingService).notifyUserAboutNewResult(draftAssessment, participation);
        verify(programmingSubmissionMessagingService, never()).notifyUserAboutSubmissionError(any(Participation.class), any(BuildTriggerWebsocketError.class));
    }

    // --- the sweep over complete groups whose aggregate stayed in progress -------------------------------------------

    /** runs the sweep with the retry policy of the missing-job service: three retries within the last hour */
    private int sweep() {
        return resultProcessingService.finalizeCompletedBuildGroups(3, ZonedDateTime.now().minusHours(1));
    }

    private void withBuildGroupFoundByTheSweep() {
        when(buildJobRepository.findBuildGroupsWithResultInProgressAndNoRunningJob(any(), any(ZonedDateTime.class), any(Pageable.class))).thenReturn(List.of("group-1"));
        lenient().when(buildJobRepository.findExerciseIdOfBuildGroup("group-1")).thenReturn(EXERCISE_ID);
    }

    private void withACompleteGroupInProgress(BuildJobQueueItem anyJobOfTheGroup, ZonedDateTime completionDate) {
        withBuildGroupFoundByTheSweep();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.existsResultInProgressOfBuildGroup("group-1")).thenReturn(true);
        // two finished jobs, both linked to aggregate 7, the second the last to finish
        Result aggregate = new Result();
        aggregate.setId(7L);
        BuildJob firstJob = new BuildJob(anyJobOfTheGroup, BuildStatus.SUCCESSFUL, aggregate);
        firstJob.setBuildCompletionDate(completionDate.minusSeconds(30));
        BuildJob lastJob = new BuildJob(containerJob("group-1", 2, "container_a"), BuildStatus.SUCCESSFUL, aggregate);
        lastJob.setBuildCompletionDate(completionDate);
        when(buildJobRepository.findAllByBuildGroupId("group-1")).thenReturn(List.of(firstJob, lastJob));
    }

    @Test
    void theSweepFinalizesACompleteGroupWhoseAggregateStayedInProgressAndReportsTheResult() {
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(5);
        withACompleteGroupInProgress(containerJob("group-1", 2, "container_b"), completionDate);
        withParticipation();
        Result finalizedResult = new Result();
        finalizedResult.setCompletionDate(completionDate);
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), eq(participation), eq(true), eq(false), eq(completionDate), any())).thenReturn(finalizedResult);

        assertThat(sweep()).isEqualTo(1);

        verify(programmingMessagingService).notifyUserAboutNewResult(finalizedResult, participation);
        verify(programmingTriggerService, never()).triggerTemplateBuildAndNotifyUser(anyLong(), any(), any(), any());
        // the finalization, which deletes abandoned aggregates, runs under the participation's lock inside the group's
        String participationLock = LocalCIBuildGroupService.participationLockKey(PARTICIPATION_ID);
        InOrder order = inOrder(aggregationLocks, programmingExerciseGradingService);
        order.verify(aggregationLocks).lock("group-1");
        order.verify(aggregationLocks).lock(participationLock);
        order.verify(programmingExerciseGradingService).finalizeContainerResult(eq(7L), eq(participation), eq(true), eq(false), eq(completionDate), any());
        order.verify(aggregationLocks).unlock(participationLock);
        order.verify(aggregationLocks).unlock("group-1");
    }

    /** a finished job of the group as the build overview reads it, with nothing linked that the DTO would have to load */
    private static BuildJob finishedJobOfGroup(String buildJobId) {
        var job = new BuildJob();
        job.setBuildJobId(buildJobId);
        job.setCourseId(1L);
        job.setParticipationId(PARTICIPATION_ID);
        job.setExerciseId(EXERCISE_ID);
        job.setBuildStatus(BuildStatus.SUCCESSFUL);
        return job;
    }

    @Test
    void theLastContainerSendsEveryJobOfItsGroupAgainOnceTheResultIsFinalized() {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 1, "container_a"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of(), List.of(7L));
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, false));
        BuildJob jobOfGroup = new BuildJob(containerJob("group-1", 1, "container_a"), BuildStatus.SUCCESSFUL, aggregatedResult);
        when(buildJobRepository.findAllByBuildGroupId("group-1")).thenReturn(List.of(jobOfGroup));
        Result finalizedResult = new Result();
        finalizedResult.setId(7L);
        finalizedResult.setCompletionDate(ZonedDateTime.now());
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), any(), eq(true), eq(false), any(), any())).thenReturn(finalizedResult);
        when(buildJobRepository.findWithDataByBuildGroupId("group-1")).thenReturn(List.of(finishedJobOfGroup("job-a"), finishedJobOfGroup("job-b")));

        resultProcessingService.processResultAsync();

        ArgumentCaptor<FinishedBuildJobDTO> sent = ArgumentCaptor.captor();
        verify(localCIQueueWebsocketService, times(2)).sendChangedFinishedBuildJobOverWebsocket(sent.capture());
        assertThat(sent.getAllValues()).extracting(FinishedBuildJobDTO::id).containsExactly("job-a", "job-b");
    }

    @Test
    void aContainerThatDoesNotCompleteItsGroupSendsNoChangedJobs() {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 2, "container_a"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of());
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, false));
        // one of the two containers has finished, so the group is not complete
        when(buildJobRepository.findAllByBuildGroupId("group-1"))
                .thenReturn(List.of(new BuildJob(containerJob("group-1", 2, "container_a"), BuildStatus.SUCCESSFUL, aggregatedResult)));

        resultProcessingService.processResultAsync();

        verify(localCIQueueWebsocketService, never()).sendChangedFinishedBuildJobOverWebsocket(any());
    }

    /** A missing job that an agent picked up after the sweep's query keeps its group open, instead of it being closed with a partial result. */
    @ParameterizedTest
    @EnumSource(value = BuildStatus.class, names = { "QUEUED", "BUILDING" })
    void theSweepLeavesAGroupOpenWhoseMissingJobRunsAgain(BuildStatus statusOfTheResumedJob) {
        withBuildGroupFoundByTheSweep();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.existsResultInProgressOfBuildGroup("group-1")).thenReturn(true);
        Result aggregate = new Result();
        aggregate.setId(7L);
        BuildJob finishedJob = new BuildJob(containerJob("group-1", 3, "container_a"), BuildStatus.SUCCESSFUL, aggregate);
        BuildJob resumedJob = new BuildJob(containerJob("group-1", 3, "container_b"), statusOfTheResumedJob, null);
        BuildJob missingJob = new BuildJob(containerJob("group-1", 3, "container_c"), BuildStatus.MISSING, null);
        when(buildJobRepository.findAllByBuildGroupId("group-1")).thenReturn(List.of(finishedJob, resumedJob, missingJob));

        assertThat(sweep()).isZero();

        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
        verify(programmingExerciseGradingService, never()).discardContainerResult(anyLong());
        assertThat(missingJob.getBuildStatus()).as("a lost job is not closed while the group stays open").isEqualTo(BuildStatus.MISSING);
        verify(aggregationLocks).unlock("group-1");
    }

    /** A missing job the retry will still pick up keeps its group open: the retry builds the commit again. */
    @Test
    void theSweepLeavesAGroupOpenWhoseMissingJobIsStillRetried() {
        List<BuildJob> jobs = withAGroupThatLostAContainer(ZonedDateTime.now().minusMinutes(5));
        BuildJob missingJob = jobs.getLast();
        missingJob.setRetryCount(2);
        missingJob.setBuildSubmissionDate(ZonedDateTime.now().minusMinutes(10));

        assertThat(sweep()).isZero();

        assertThat(missingJob.getBuildStatus()).as("the job is not closed as lost").isEqualTo(BuildStatus.MISSING);
        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
        verify(aggregationLocks).unlock("group-1");
    }

    /** The sweep takes the exercise's result-processing admission, so it writes no result while the exercise is being deleted. */
    @Test
    void theSweepLeavesAGroupWhoseExerciseIsBeingDeletedForTheNextSweep() {
        withBuildGroupFoundByTheSweep();
        when(programmingExerciseDeletionService.tryAdmitResultProcessing(EXERCISE_ID)).thenReturn(Optional.empty());

        assertThat(sweep()).isZero();

        verify(distributedDataAccessService, never()).getResultAggregationLockMap();
        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
    }

    @Test
    void theSweepSendsTheJobsOfTheGroupItFinalizedAgain() {
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(5);
        withACompleteGroupInProgress(containerJob("group-1", 2, "container_b"), completionDate);
        withParticipation();
        Result finalizedResult = new Result();
        finalizedResult.setCompletionDate(completionDate);
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), eq(participation), eq(true), eq(false), eq(completionDate), any())).thenReturn(finalizedResult);
        when(buildJobRepository.findWithDataByBuildGroupId("group-1")).thenReturn(List.of(finishedJobOfGroup("job-a"), finishedJobOfGroup("job-b")));

        assertThat(sweep()).isEqualTo(1);

        verify(localCIQueueWebsocketService, times(2)).sendChangedFinishedBuildJobOverWebsocket(any());
    }

    @Test
    void aFailedBroadcastAfterTheFinalizationDoesNotFailTheSweep() {
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(5);
        withACompleteGroupInProgress(containerJob("group-1", 2, "container_b"), completionDate);
        withParticipation();
        Result finalizedResult = new Result();
        finalizedResult.setCompletionDate(completionDate);
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), eq(participation), eq(true), eq(false), eq(completionDate), any())).thenReturn(finalizedResult);
        when(buildJobRepository.findWithDataByBuildGroupId("group-1")).thenThrow(new IllegalStateException("the websocket broker is gone"));

        assertThat(sweep()).isEqualTo(1);

        verify(programmingMessagingService).notifyUserAboutNewResult(finalizedResult, participation);
    }

    private SolutionProgrammingExerciseParticipation withSolutionParticipation() {
        var solution = new SolutionProgrammingExerciseParticipation();
        solution.setId(PARTICIPATION_ID);
        solution.setProgrammingExercise(exercise);
        when(participationRepository.findWithProgrammingExerciseById(PARTICIPATION_ID)).thenReturn(Optional.of(solution));
        return solution;
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void theSweepReplaysTheReportedRevisionsOnlyIfAllSolutionContainersAgree(boolean matchingRevisions) {
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(5);
        withACompleteGroupInProgress(containerJob(RepositoryType.SOLUTION, RepositoryType.SOLUTION, "group-1", 2, "container_b"), completionDate);
        var solution = withSolutionParticipation();
        List<BuildJob> jobs = buildJobRepository.findAllByBuildGroupId("group-1");
        jobs.forEach(job -> {
            job.setReportedRevisions("solution-commit", "tests-commit");
            job.setCleanRun(true);
        });
        if (!matchingRevisions) {
            jobs.getFirst().setReportedRevisions("solution-commit", "different-tests");
        }
        Result finalizedResult = new Result();
        finalizedResult.setCompletionDate(completionDate);
        MergedBuildRun expected = matchingRevisions ? new MergedBuildRun("solution-commit", "tests-commit", true) : null;
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), eq(solution), eq(true), eq(false), eq(completionDate), eq(expected))).thenReturn(finalizedResult);

        assertThat(sweep()).isOne();

        verify(programmingMessagingService).notifyUserAboutNewResult(finalizedResult, solution);
    }

    @Test
    void theSweepAdvancesPastAFullPageOfBlockedGroupsAndWrapsAround() {
        when(buildJobRepository.findBuildGroupsWithResultInProgressAndNoRunningJob(any(), any(), any(Pageable.class)))
                .thenAnswer(invocation -> Collections.nCopies(invocation.<Pageable>getArgument(2).getPageNumber() == 0 ? 50 : 1, "blocked"));

        assertThat(sweep()).isZero();
        assertThat(sweep()).isZero();
        assertThat(sweep()).isZero();

        ArgumentCaptor<Pageable> pages = ArgumentCaptor.captor();
        verify(buildJobRepository, times(3)).findBuildGroupsWithResultInProgressAndNoRunningJob(any(), any(), pages.capture());
        assertThat(pages.getAllValues()).extracting(Pageable::getPageNumber).containsExactly(0, 1, 0);
    }

    @Test
    void theSweepRebuildsTheTemplateAfterASolutionBuildOfATestsPush() {
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(5);
        withACompleteGroupInProgress(containerJob(RepositoryType.SOLUTION, RepositoryType.TESTS, "group-1", 2, "container_b"), completionDate);
        var solutionParticipation = withSolutionParticipation();
        Result finalizedResult = new Result();
        finalizedResult.setCompletionDate(completionDate);
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), eq(solutionParticipation), eq(true), eq(false), eq(completionDate), any()))
                .thenReturn(finalizedResult);

        assertThat(sweep()).isEqualTo(1);

        // the job carries the tests commit as the commit it built, which is what the template is built against
        verify(programmingTriggerService, timeout(2000)).triggerTemplateBuildAndNotifyUser(EXERCISE_ID, "commit", SubmissionType.TEST, RepositoryType.TESTS);
        verify(programmingMessagingService).notifyUserAboutNewResult(finalizedResult, solutionParticipation);
    }

    @Test
    void theSweepRebuildsTheTemplateAgainstTheTestCommitAfterASolutionBuildOfAnAuxiliaryPush() {
        // an auxiliary push leaves the jobs without a commit; the test commit comes from the result's TEST submission
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(5);
        withACompleteGroupInProgress(containerJob(RepositoryType.SOLUTION, RepositoryType.AUXILIARY, "group-1", 2, "container_b"), completionDate);
        buildJobRepository.findAllByBuildGroupId("group-1").forEach(job -> job.setCommitHash(null));
        var solutionParticipation = withSolutionParticipation();
        ProgrammingSubmission testSubmission = new ProgrammingSubmission();
        testSubmission.setType(SubmissionType.TEST);
        testSubmission.setCommitHash("test-commit");
        Result finalizedResult = new Result();
        finalizedResult.setCompletionDate(completionDate);
        finalizedResult.setSubmission(testSubmission);
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), eq(solutionParticipation), eq(true), eq(false), eq(completionDate), any()))
                .thenReturn(finalizedResult);

        assertThat(sweep()).isEqualTo(1);

        verify(programmingTriggerService, timeout(2000)).triggerTemplateBuildAndNotifyUser(EXERCISE_ID, "test-commit", SubmissionType.TEST, RepositoryType.AUXILIARY);
    }

    // --- a build group that lost a container ---------------------------------------------------------------------------

    /** a group found by the sweep that lost a container: one job links to aggregate 7, still in progress, the other is missing and retried no more */
    private List<BuildJob> withAGroupThatLostAContainer(ZonedDateTime completionDate) {
        withBuildGroupFoundByTheSweep();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.existsResultInProgressOfBuildGroup("group-1")).thenReturn(true);
        Result aggregate = new Result();
        aggregate.setId(7L);
        BuildJob finishedJob = new BuildJob(containerJob("group-1", 2, "container_a"), BuildStatus.SUCCESSFUL, aggregate);
        finishedJob.setBuildCompletionDate(completionDate);
        BuildJob missingJob = new BuildJob(containerJob("group-1", 2, "container_b"), BuildStatus.MISSING, null);
        missingJob.setBuildCompletionDate(null);
        missingJob.setRetryCount(3);
        List<BuildJob> jobs = List.of(finishedJob, missingJob);
        when(buildJobRepository.findAllByBuildGroupId("group-1")).thenReturn(jobs);
        return jobs;
    }

    @Test
    void theSweepDeletesTheResultOfAGroupThatLostAContainerAndWasReplacedByALaterBuildOfTheSameCommit() {
        List<BuildJob> jobs = withAGroupThatLostAContainer(ZonedDateTime.now().minusMinutes(5));
        when(buildJobRepository.existsByParticipationIdAndCommitHashAndBuildSubmissionDateAfter(eq(PARTICIPATION_ID), eq("commit"), any(ZonedDateTime.class))).thenReturn(true);
        when(buildJobRepository.findWithDataByBuildGroupId("group-1")).thenReturn(List.of(finishedJobOfGroup("job-a"), finishedJobOfGroup("job-b")));

        assertThat(sweep()).isZero();

        // the lost job is closed, so a result it still reports is not merged
        assertThat(jobs.get(1).getBuildStatus()).isEqualTo(BuildStatus.CANCELLED);
        verify(buildJobRepository).saveAll(any());
        verify(programmingExerciseGradingService).discardContainerResult(7L);
        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        // the jobs no longer link to a result, which an open build overview has to learn
        verify(localCIQueueWebsocketService, times(2)).sendChangedFinishedBuildJobOverWebsocket(any());
        verify(aggregationLocks).unlock("group-1");
    }

    @Test
    void theSweepFinalizesAGroupThatLostAContainerAndWasNotReplacedWithTheLostContainerCountedAsFailedToBuild() {
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(5);
        List<BuildJob> jobs = withAGroupThatLostAContainer(completionDate);
        withParticipation();
        when(buildJobRepository.existsByParticipationIdAndCommitHashAndBuildSubmissionDateAfter(eq(PARTICIPATION_ID), eq("commit"), any(ZonedDateTime.class))).thenReturn(false);
        Result finalizedResult = new Result();
        finalizedResult.setCompletionDate(completionDate);
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), eq(participation), eq(false), eq(true), eq(completionDate), any())).thenReturn(finalizedResult);

        assertThat(sweep()).isEqualTo(1);

        assertThat(jobs.get(1).getBuildStatus()).isEqualTo(BuildStatus.ERROR);
        assertThat(jobs.get(1).isBuildFailed()).isTrue();
        verify(programmingExerciseGradingService, never()).discardContainerResult(anyLong());
        verify(programmingMessagingService).notifyUserAboutNewResult(finalizedResult, participation);
    }

    @Test
    void aBuildTriggeredWithoutACommitIsReplacedByItsRetry() {
        // A solution build after a push to an auxiliary repository is triggered without a commit, and so is its retry.
        List<BuildJob> jobs = withAGroupThatLostAContainer(ZonedDateTime.now().minusMinutes(5));
        jobs.forEach(job -> job.setCommitHash(null));
        BuildJob retry = new BuildJob(containerJob("retry", 2, "container_a"), BuildStatus.QUEUED, null);
        retry.setCommitHash(null);
        retry.setRetryCount(1);
        when(buildJobRepository.findFirstByParticipationIdAndBuildSubmissionDateAfterOrderByBuildSubmissionDateAscIdAsc(eq(PARTICIPATION_ID), any(ZonedDateTime.class)))
                .thenReturn(Optional.of(retry));

        assertThat(sweep()).isZero();

        verify(programmingExerciseGradingService).discardContainerResult(7L);
    }

    /** the result of container_b of a group of two arrives while its job is stored with the given status */
    private void withALateResultOfAJobThatIs(BuildStatus storedStatus) {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 2, "container_b"), List.of(), null));
        withParticipation();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        BuildJob storedJob = new BuildJob(containerJob("group-1", 2, "container_b"), storedStatus, null);
        storedJob.setId(55L);
        when(buildJobRepository.findByBuildJobId("job-1")).thenReturn(Optional.of(storedJob));
        lenient().when(buildJobRepository.save(any(BuildJob.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private void verifyTheLateResultWasNotMerged() {
        verify(programmingExerciseGradingService, never()).appendContainerResult(any(), any(), anyBoolean(), any(), any(), any());
        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
        // the job keeps the outcome the sweep gave it
        verify(buildJobRepository, never()).save(any(BuildJob.class));
        // the student is told neither of a result nor of an error: the group's result was dealt with without this container
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(programmingSubmissionMessagingService, never()).notifyUserAboutSubmissionError(any(Participation.class), any(BuildTriggerWebsocketError.class));
        verify(aggregationLocks).unlock("group-1");
    }

    @Test
    void aContainerResultThatArrivesAfterItsReplacedGroupWasClosedIsNotMerged() {
        // the sweep cancelled the job when it deleted the result of its replaced group
        withALateResultOfAJobThatIs(BuildStatus.CANCELLED);

        resultProcessingService.processResultAsync();

        verifyTheLateResultWasNotMerged();
    }

    @Test
    void aContainerResultThatArrivesAfterItsGroupWasFinalizedWithoutItIsNotMerged() {
        // the sweep closed the job as ERROR when it finalized the group without it
        withALateResultOfAJobThatIs(BuildStatus.ERROR);

        resultProcessingService.processResultAsync();

        verifyTheLateResultWasNotMerged();
    }

    @Test
    void aMissingJobThatReportsWhileItsGroupIsStillOpenIsMerged() {
        // the job was declared missing, but the sweep has not closed its group yet
        withALateResultOfAJobThatIs(BuildStatus.MISSING);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of(7L));
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_b"), eq(7L), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, false));
        // the sibling has not reported yet, so the group of two is not complete
        when(buildJobRepository.findAllByBuildGroupId("group-1"))
                .thenReturn(List.of(new BuildJob(containerJob("group-1", 2, "container_b"), BuildStatus.SUCCESSFUL, aggregatedResult)));

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        assertThat(saved.getValue().getResult()).isSameAs(aggregatedResult);
        verify(programmingSubmissionMessagingService, never()).notifyUserAboutSubmissionError(any(Participation.class), any(BuildTriggerWebsocketError.class));
        // appending to an aggregate that a linked job already refers to needs no participation lock
        verify(aggregationLocks, never()).lock(LocalCIBuildGroupService.participationLockKey(PARTICIPATION_ID));
    }

    @Test
    void aMissingJobOfAnOpenGroupWithoutAResultStartsTheResultEvenIfItsBuildWasRetried() {
        // no sibling has reported yet, so the late container starts the result without checking whether its build was retried
        withALateResultOfAJobThatIs(BuildStatus.MISSING);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of());
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_b"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, false));
        when(buildJobRepository.findAllByBuildGroupId("group-1"))
                .thenReturn(List.of(new BuildJob(containerJob("group-1", 2, "container_b"), BuildStatus.SUCCESSFUL, aggregatedResult)));

        resultProcessingService.processResultAsync();

        // the container creates the aggregate and links its job under the participation's lock, which the cleanup of
        // abandoned aggregates in another group's finalization takes as well
        String participationLock = LocalCIBuildGroupService.participationLockKey(PARTICIPATION_ID);
        InOrder order = inOrder(aggregationLocks, programmingExerciseGradingService, buildJobRepository);
        order.verify(aggregationLocks).lock(participationLock);
        order.verify(programmingExerciseGradingService).appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_b"), isNull(), any());
        order.verify(buildJobRepository).save(any(BuildJob.class));
        order.verify(aggregationLocks).unlock(participationLock);
        verify(buildJobRepository, never()).existsByParticipationIdAndCommitHashAndBuildSubmissionDateAfter(anyLong(), any(), any());
    }

    @Test
    void theSweepLeavesAGroupAloneThatItsLastContainerFinalizedMeanwhile() {
        // the last container finalized the group between the sweep's query and its lock
        withBuildGroupFoundByTheSweep();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.existsResultInProgressOfBuildGroup("group-1")).thenReturn(false);

        assertThat(sweep()).isZero();

        verify(programmingExerciseGradingService, never()).finalizeContainerResult(anyLong(), any(), anyBoolean(), anyBoolean(), any(), any());
        verify(programmingMessagingService, never()).notifyUserAboutNewResult(any(), any());
        verify(aggregationLocks).unlock("group-1");
    }

    @Test
    void aContainerThatFailedToBuildIsRecordedOnItsJobAndTheGroupFinalizesWithThatOutcome() {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob("group-1", 1, "container_a"), List.of(), null));
        withParticipation();
        withSavedBuildJob();
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of(), List.of(7L));
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_a"), isNull(), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, true));
        // the job as saved above, read back with the verdict the container recorded on it
        when(buildJobRepository.findAllByBuildGroupId("group-1"))
                .thenReturn(List.of(new BuildJob(containerJob("group-1", 1, "container_a"), BuildStatus.SUCCESSFUL, aggregatedResult, true)));
        Result finalizedResult = new Result();
        finalizedResult.setId(7L);
        finalizedResult.setCompletionDate(ZonedDateTime.now());
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), any(), eq(true), eq(true), any(), any())).thenReturn(finalizedResult);

        resultProcessingService.processResultAsync();

        ArgumentCaptor<BuildJob> saved = ArgumentCaptor.captor();
        verify(buildJobRepository).save(saved.capture());
        assertThat(saved.getValue().isBuildFailed()).as("the container's verdict is recorded on its job").isTrue();
        verify(programmingExerciseGradingService).finalizeContainerResult(eq(7L), any(), eq(true), eq(true), any(), any());
    }

    /**
     * The last container records whether its script ran clean and finalizes the group with whether every container did,
     * which a test case synchronization requires, since the merged feedback drops a failed test the exercise does not know.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void theLastContainerFinalizesWithWhetherEveryContainerOfTheGroupRanClean(boolean siblingRanClean) {
        withQueuedResult(new ResultQueueItem(buildResult, containerJob(RepositoryType.SOLUTION, RepositoryType.SOLUTION, "group-1", 2, "container_b"), List.of(), null));
        withSolutionParticipation();
        List<BuildJob> savedJobs = new ArrayList<>();
        lenient().when(buildJobRepository.findByBuildJobId(anyString())).thenReturn(Optional.empty());
        when(buildJobRepository.save(any(BuildJob.class))).thenAnswer(invocation -> {
            savedJobs.add(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        when(distributedDataAccessService.getResultAggregationLockMap()).thenReturn(aggregationLocks);
        when(buildJobRepository.findResultIdsOfBuildGroup(eq("group-1"), any(Pageable.class))).thenReturn(List.of(7L));
        Result aggregatedResult = new Result();
        aggregatedResult.setId(7L);
        when(programmingExerciseGradingService.appendContainerResult(any(), any(BuildResult.class), anyBoolean(), eq("container_b"), eq(7L), any()))
                .thenReturn(new AppendedContainerResult(aggregatedResult, false));
        // the last container's script exited cleanly and reported no failed test
        when(buildResult.buildScriptExitCode()).thenReturn(0);
        when(buildResult.assignmentRepoCommitHash()).thenReturn("solution-commit");
        when(buildResult.testsRepoCommitHash()).thenReturn("tests-commit");
        BuildJob sibling = new BuildJob(containerJob("group-1", 2, "container_a"), BuildStatus.SUCCESSFUL, aggregatedResult);
        sibling.setReportedRevisions("solution-commit", "tests-commit");
        sibling.setCleanRun(siblingRanClean);
        when(buildJobRepository.findAllByBuildGroupId("group-1")).thenAnswer(_ -> Stream.concat(Stream.of(sibling), savedJobs.stream()).toList());
        Result finalizedResult = new Result();
        finalizedResult.setId(7L);
        finalizedResult.setCompletionDate(ZonedDateTime.now());
        when(programmingExerciseGradingService.finalizeContainerResult(eq(7L), any(), eq(true), eq(false), any(), any())).thenReturn(finalizedResult);

        resultProcessingService.processResultAsync();

        assertThat(savedJobs).extracting(BuildJob::isCleanRun).as("the last container ran clean").containsExactly(true);
        verify(programmingExerciseGradingService).finalizeContainerResult(eq(7L), any(), eq(true), eq(false), any(),
                eq(new MergedBuildRun("solution-commit", "tests-commit", siblingRanClean)));
    }
}
