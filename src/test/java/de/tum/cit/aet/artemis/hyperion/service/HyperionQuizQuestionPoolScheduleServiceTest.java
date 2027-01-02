package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.core.task.support.TaskExecutorAdapter;

import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalMap;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettingsEntity;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuild;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsRowDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLastCompletedBuildDTO;
import de.tum.cit.aet.artemis.hyperion.repository.HyperionCourseSettingsRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolBuildRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.StopReason;

class HyperionQuizQuestionPoolScheduleServiceTest {

    @Mock
    private HyperionCourseSettingsRepository settingsRepository;

    @Mock
    private CourseTestRepository courseRepository;

    @Mock
    private QuizQuestionPoolBuildRepository buildRepository;

    @Mock
    private HyperionQuizQuestionPoolBuildService buildService;

    @Mock
    private HyperionQuizQuestionPoolModelService modelService;

    @Mock
    private FeatureToggleService featureToggleService;

    @Mock
    private TaskExecutor executor;

    @Mock
    private DistributedDataProvider distributedDataProvider;

    private LocalMap<String, List<Long>> overnightQueue;

    private HyperionQuizQuestionPoolScheduleService scheduler;

    private AutoCloseable mocks;

    /** The default schedule: the run starts at 22:00 and its window of 7 hours ends at 05:00. */
    private static final String NIGHTLY = "0 0 22 * * *";

    private final ZonedDateTime now = ZonedDateTime.parse("2026-10-16T00:00:00+02:00");

    private final ZonedDateTime openDeadline = ZonedDateTime.now().plusHours(1);

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        overnightQueue = new LocalMap<>();
        when(distributedDataProvider.<String, List<Long>>getExpiringMap(eq(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE), any())).thenReturn(overnightQueue);
        when(modelService.isConfigured()).thenReturn(true);
        when(featureToggleService.isFeatureEnabled(Feature.SmartQuizzes)).thenReturn(true);
        when(buildService.buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt())).thenReturn(outcome(StopReason.COMPLETED));
        // the run reads a course's settings again before each turn; unless a test changes them, they are the ones the run started with
        when(settingsRepository.findManagementSettings(anyLong()))
                .thenAnswer(invocation -> settingsRepository.findAll().stream().filter(entity -> entity.getCourseId().equals(invocation.getArgument(0)))
                        .map(entity -> new HyperionCourseSettingsRowDTO(entity.getSettings(), false, false, false)).findFirst());
        scheduler = new HyperionQuizQuestionPoolScheduleService(settingsRepository, courseRepository, buildRepository, buildService, modelService, featureToggleService, executor,
                distributedDataProvider, NIGHTLY, 7, 1, 12, Duration.ZERO);
    }

    /** A scheduler with a window of 7 hours and the given lanes, questions per turn and pause after the generator stopped answering. */
    private HyperionQuizQuestionPoolScheduleService scheduler(TaskExecutor taskExecutor, int lanes, int questionsPerTurn, Duration pause) {
        return new HyperionQuizQuestionPoolScheduleService(settingsRepository, courseRepository, buildRepository, buildService, modelService, featureToggleService, taskExecutor,
                distributedDataProvider, NIGHTLY, 7, lanes, questionsPerTurn, pause);
    }

    /**
     * Enables overnight generation for courses without an end date with the given ids, in this order; each takes the lease {@code lease} and
     * records its build under its own id.
     */
    private List<Course> enabledCourses(long... ids) {
        List<Course> courses = new ArrayList<>();
        List<HyperionCourseSettingsEntity> entries = new ArrayList<>();
        for (long id : ids) {
            Course course = course(id, null);
            when(courseRepository.findById(id)).thenReturn(Optional.of(course));
            courses.add(course);
            entries.add(settings(id, true));
        }
        when(settingsRepository.findAll()).thenReturn(entries);
        when(buildService.tryStart(anyLong())).thenReturn("lease");
        when(buildService.recordStart(any(), any(), anyInt())).thenAnswer(invocation -> {
            QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
            build.setId(((Course) invocation.getArgument(0)).getId());
            return build;
        });
        return courses;
    }

    /**
     * The scheduler as a spy whose runs do nothing: a run would wait for the start of a window in the future, since its lanes pause until
     * the time the run started.
     */
    private HyperionQuizQuestionPoolScheduleService spiedScheduler() {
        HyperionQuizQuestionPoolScheduleService spied = spy(scheduler);
        doReturn(0).when(spied).buildEnabledPools(any(), any());
        return spied;
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void buildEnabledPools_buildsEnabledCoursesThatHaveNotEnded() {
        Course running = course(1L, now.plusMonths(2));
        Course ended = course(3L, now.minusDays(1));
        Course openEnded = course(4L, null);
        when(settingsRepository.findAll()).thenReturn(List.of(settings(1L, true), settings(2L, false), settings(3L, true), settings(4L, true)));
        when(courseRepository.findById(1L)).thenReturn(Optional.of(running));
        when(courseRepository.findById(3L)).thenReturn(Optional.of(ended));
        when(courseRepository.findById(4L)).thenReturn(Optional.of(openEnded));
        when(buildService.tryStart(anyLong())).thenReturn("lease");
        when(buildService.enqueue(running, "lease")).thenReturn(12);
        when(buildService.enqueue(openEnded, "lease")).thenReturn(0);
        when(buildService.recordStart(any(), any(), anyInt())).thenAnswer(invocation -> {
            QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
            build.setId(((Course) invocation.getArgument(0)).getId() * 10);
            return build;
        });

        int built = scheduler.buildEnabledPools(now, openDeadline);

        assertThat(built).isEqualTo(2);
        verify(buildService).recordStart(running, QuizQuestionPoolBuildTrigger.SCHEDULED, 12);
        verify(buildService).buildAndRelease(1L, null, 10L, "lease", openDeadline, 12);
        verify(buildService).buildAndRelease(4L, null, 40L, "lease", openDeadline, 12);
        verify(buildService, never()).tryStart(2L);
        verify(buildService, never()).tryStart(3L);
        verify(courseRepository, never()).findById(2L);
    }

    @Test
    void buildEnabledPools_continuesWithTheNextCourseWhenABuildFails() {
        Course first = course(1L, null);
        Course second = course(2L, null);
        when(settingsRepository.findAll()).thenReturn(List.of(settings(1L, true), settings(2L, true)));
        when(courseRepository.findById(1L)).thenReturn(Optional.of(first));
        when(courseRepository.findById(2L)).thenReturn(Optional.of(second));
        when(buildService.tryStart(anyLong())).thenReturn("lease");
        when(buildService.recordStart(any(), any(), anyInt())).thenAnswer(invocation -> {
            QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
            build.setId(((Course) invocation.getArgument(0)).getId());
            return build;
        });
        doThrow(new IllegalStateException("database unavailable")).when(buildService).buildAndRelease(1L, null, 1L, "lease", openDeadline, 12);

        int built = scheduler.buildEnabledPools(now, openDeadline);

        assertThat(built).isEqualTo(1);
        verify(buildService).buildAndRelease(2L, null, 2L, "lease", openDeadline, 12);
    }

    @Test
    void buildEnabledPools_skipsACourseWhoseLeaseIsHeldAndReleasesOnEnqueueFailure() {
        Course first = course(1L, null);
        Course second = course(2L, null);
        when(settingsRepository.findAll()).thenReturn(List.of(settings(1L, true), settings(2L, true)));
        when(courseRepository.findById(1L)).thenReturn(Optional.of(first));
        when(courseRepository.findById(2L)).thenReturn(Optional.of(second));
        when(buildService.tryStart(1L)).thenReturn(null);
        when(buildService.tryStart(2L)).thenReturn("lease");
        when(buildService.enqueue(second, "lease")).thenThrow(new IllegalStateException("no material"));

        int built = scheduler.buildEnabledPools(now, openDeadline);

        assertThat(built).isZero();
        verify(buildService, never()).enqueue(eq(first), any());
        verify(buildService).release(2L, "lease");
        verify(buildService, never()).buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt());
    }

    @Test
    void buildEnabledPools_buildsCoursesWithoutACompletedBuildFirstThenTheOldestCompleted() {
        Course recent = course(1L, null);
        Course never = course(2L, null);
        Course old = course(3L, null);
        when(settingsRepository.findAll()).thenReturn(List.of(settings(1L, true), settings(2L, true), settings(3L, true)));
        when(buildRepository.findLastCompletedBuildPerCourse())
                .thenReturn(List.of(new QuizQuestionPoolLastCompletedBuildDTO(1L, now.minusHours(20)), new QuizQuestionPoolLastCompletedBuildDTO(3L, now.minusDays(3))));
        when(courseRepository.findById(1L)).thenReturn(Optional.of(recent));
        when(courseRepository.findById(2L)).thenReturn(Optional.of(never));
        when(courseRepository.findById(3L)).thenReturn(Optional.of(old));
        when(buildService.tryStart(anyLong())).thenReturn("lease");
        when(buildService.recordStart(any(), any(), anyInt())).thenAnswer(invocation -> {
            QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
            build.setId(((Course) invocation.getArgument(0)).getId());
            return build;
        });

        scheduler.buildEnabledPools(now, openDeadline);

        InOrder order = inOrder(buildService);
        order.verify(buildService).buildAndRelease(2L, null, 2L, "lease", openDeadline, 12);
        order.verify(buildService).buildAndRelease(3L, null, 3L, "lease", openDeadline, 12);
        order.verify(buildService).buildAndRelease(1L, null, 1L, "lease", openDeadline, 12);
    }

    @Test
    void buildEnabledPools_publishesTheCoursesWaitingForATurnWhileTheRunLasts() {
        enabledCourses(1L, 2L, 3L);
        List<List<Long>> waitingDuringTurns = new ArrayList<>();
        List<StopReason> stopReasons = new ArrayList<>(List.of(StopReason.TURN_ENDED, StopReason.COMPLETED, StopReason.COMPLETED, StopReason.COMPLETED));
        when(buildService.buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt())).thenAnswer(invocation -> {
            waitingDuringTurns.add(overnightQueue.get(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY));
            return outcome(stopReasons.removeFirst());
        });

        scheduler.buildEnabledPools(now, openDeadline);

        // the first course's turn ends with questions left, so it waits behind the others for a second turn
        assertThat(waitingDuringTurns).containsExactly(List.of(2L, 3L), List.of(3L, 1L), List.of(1L), List.of());
        assertThat(overnightQueue.get(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY)).as("withdrawn once the run is over").isNull();
    }

    @Test
    void buildEnabledPools_skipsGenerationWhenSmartQuizzesAreDisabled() {
        when(featureToggleService.isFeatureEnabled(Feature.SmartQuizzes)).thenReturn(false);

        assertThat(scheduler.buildEnabledPools(now, openDeadline)).isZero();
        verify(settingsRepository, never()).findAll();
        verify(buildService, never()).tryStart(anyLong());
    }

    @Test
    void buildEnabledPools_startsNoFurtherCourseWhenSmartQuizzesAreTurnedOff() {
        Course first = course(1L, null);
        when(settingsRepository.findAll()).thenReturn(List.of(settings(1L, true), settings(2L, true)));
        when(courseRepository.findById(1L)).thenReturn(Optional.of(first));
        when(buildService.tryStart(1L)).thenReturn("lease");
        QuizQuestionPoolBuild build = new QuizQuestionPoolBuild();
        build.setId(10L);
        when(buildService.recordStart(first, QuizQuestionPoolBuildTrigger.SCHEDULED, 0)).thenReturn(build);
        doAnswer(invocation -> {
            when(featureToggleService.isFeatureEnabled(Feature.SmartQuizzes)).thenReturn(false);
            return outcome(StopReason.TURN_ENDED);
        }).when(buildService).buildAndRelease(1L, null, 10L, "lease", openDeadline, 12);

        assertThat(scheduler.buildEnabledPools(now, openDeadline)).isEqualTo(1);
        verify(courseRepository, never()).findById(2L);
    }

    @Test
    void buildEnabledPools_givesNoFurtherTurnToACourseWhoseOvernightGenerationWasTurnedOff() {
        enabledCourses(1L, 2L);
        when(buildService.buildAndRelease(1L, null, 1L, "lease", openDeadline, 12)).thenAnswer(invocation -> {
            // doReturn, since calling findManagementSettings inside when() would run the default answer above and stub its call of findAll instead
            doReturn(Optional.of(new HyperionCourseSettingsRowDTO(settings(1L, false).getSettings(), false, false, false))).when(settingsRepository).findManagementSettings(1L);
            return outcome(StopReason.TURN_ENDED);
        }).thenReturn(outcome(StopReason.COMPLETED));

        assertThat(scheduler.buildEnabledPools(now, openDeadline)).isEqualTo(2);
        verify(buildService).buildAndRelease(1L, null, 1L, "lease", openDeadline, 12);
        verify(buildService).buildAndRelease(2L, null, 2L, "lease", openDeadline, 12);
        verify(buildService).tryStart(1L);
    }

    @Test
    void buildEnabledPools_buildsNothingWithoutAConfiguredModel() {
        when(modelService.isConfigured()).thenReturn(false);
        when(settingsRepository.findAll()).thenReturn(List.of(settings(1L, true)));

        int built = scheduler.buildEnabledPools(now, openDeadline);

        assertThat(built).isZero();
        verify(settingsRepository, never()).findAll();
        verify(buildService, never()).tryStart(anyLong());
    }

    @Test
    void buildEnabledPools_startsNoCourseOnceTheWindowHasEnded() {
        when(settingsRepository.findAll()).thenReturn(List.of(settings(1L, true)));

        int built = scheduler.buildEnabledPools(now, ZonedDateTime.now().minusMinutes(1));

        assertThat(built).isZero();
        verify(courseRepository, never()).findById(anyLong());
        verify(buildService, never()).tryStart(anyLong());
    }

    @Test
    void startScheduledBuilds_runsOnThePoolExecutorWithADeadlineAtTheEndOfTheWindow() {
        HyperionQuizQuestionPoolScheduleService spied = spiedScheduler();
        ZonedDateTime fired = ZonedDateTime.parse("2099-10-16T22:00:00.004+02:00");

        assertThat(spied.startScheduledBuilds(fired)).isTrue();

        ArgumentCaptor<Runnable> run = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).execute(run.capture());
        verify(spied, never()).buildEnabledPools(any(), any());
        run.getValue().run();
        verify(spied).buildEnabledPools(fired, ZonedDateTime.parse("2099-10-17T05:00:00+02:00"));
    }

    @Test
    void startMissedRun_startsTheRunOfTheCurrentWindowThatEndsWithTheWindow() {
        HyperionQuizQuestionPoolScheduleService spied = spiedScheduler();
        ZonedDateTime late = ZonedDateTime.parse("2099-10-16T23:40:00+02:00");
        ArgumentCaptor<Runnable> run = ArgumentCaptor.forClass(Runnable.class);

        assertThat(spied.startMissedRun(late)).isTrue();

        verify(executor).execute(run.capture());
        run.getValue().run();
        verify(spied).buildEnabledPools(late, ZonedDateTime.parse("2099-10-17T05:00:00+02:00"));
    }

    @Test
    void startMissedRun_findsTheWindowThatBeganTheEveningBeforeAfterMidnight() {
        assertThat(scheduler.currentWindowStart(ZonedDateTime.parse("2099-10-17T02:30:00+02:00"))).contains(ZonedDateTime.parse("2099-10-16T22:00:00+02:00"));
        assertThat(scheduler.currentWindowStart(ZonedDateTime.parse("2099-10-17T05:00:00+02:00"))).as("the window has ended").isEmpty();
        assertThat(scheduler.currentWindowStart(ZonedDateTime.parse("2099-10-16T21:59:00+02:00"))).as("the window has not begun").isEmpty();
    }

    @Test
    void startMissedRun_startsNothingOutsideTheWindow() {
        assertThat(scheduler.startMissedRun(ZonedDateTime.parse("2099-10-16T12:00:00+02:00"))).isFalse();

        verify(executor, never()).execute(any());
    }

    @Test
    void startMissedRun_startsNothingWhenTheScheduleIsDisabled() {
        scheduler = new HyperionQuizQuestionPoolScheduleService(settingsRepository, courseRepository, buildRepository, buildService, modelService, featureToggleService, executor,
                distributedDataProvider, "-", 7, 1, 12, Duration.ZERO);

        assertThat(scheduler.startMissedRun(ZonedDateTime.parse("2099-10-16T23:00:00+02:00"))).isFalse();

        verify(executor, never()).execute(any());
    }

    @Test
    void startMissedRun_startsTheRunOfAWindowOnlyOnce() {
        scheduler = spiedScheduler();
        ArgumentCaptor<Runnable> run = ArgumentCaptor.forClass(Runnable.class);
        assertThat(scheduler.startScheduledBuilds(ZonedDateTime.parse("2099-10-16T22:00:00.004+02:00"))).isTrue();
        verify(executor).execute(run.capture());

        assertThat(scheduler.startMissedRun(ZonedDateTime.parse("2099-10-16T22:15:00+02:00"))).as("while the run is going on").isFalse();
        run.getValue().run();
        assertThat(scheduler.startMissedRun(ZonedDateTime.parse("2099-10-17T01:00:00+02:00"))).as("after the run of this window ended").isFalse();
        assertThat(scheduler.startScheduledBuilds(ZonedDateTime.parse("2099-10-16T22:00:00+02:00"))).as("the schedule firing again for this window").isFalse();

        verify(executor).execute(any());
        assertThat(scheduler.startMissedRun(ZonedDateTime.parse("2099-10-17T22:20:00+02:00"))).as("the next window").isTrue();
    }

    @Test
    void startMissedRun_triesAgainWhenTheExecutorTookNoTask() {
        doThrow(new TaskRejectedException("full")).doNothing().when(executor).execute(any());

        assertThat(scheduler.startMissedRun(ZonedDateTime.parse("2099-10-16T22:30:00+02:00"))).isFalse();
        assertThat(scheduler.startMissedRun(ZonedDateTime.parse("2099-10-16T22:45:00+02:00"))).isTrue();

        verify(executor, times(2)).execute(any());
    }

    @Test
    void buildEnabledPools_givesTheNextCourseATurnBeforeContinuingACourseWithQuestionsLeft() {
        List<Course> courses = enabledCourses(1L, 2L);
        Course large = courses.getFirst();
        Course small = courses.get(1);
        when(buildService.buildAndRelease(1L, null, 1L, "lease", openDeadline, 12)).thenReturn(outcome(StopReason.TURN_ENDED), outcome(StopReason.TURN_ENDED),
                outcome(StopReason.COMPLETED));

        int built = scheduler.buildEnabledPools(now, openDeadline);

        assertThat(built).isEqualTo(2);
        InOrder order = inOrder(buildService);
        order.verify(buildService).buildAndRelease(1L, null, 1L, "lease", openDeadline, 12);
        order.verify(buildService).buildAndRelease(2L, null, 2L, "lease", openDeadline, 12);
        order.verify(buildService, times(2)).buildAndRelease(1L, null, 1L, "lease", openDeadline, 12);
        verify(buildService, times(3)).enqueue(eq(large), any());
        verify(buildService, times(1)).enqueue(eq(small), any());
    }

    @Test
    void buildEnabledPools_triesACourseAgainAfterTheGeneratorStoppedAnswering() {
        enabledCourses(1L);
        when(buildService.buildAndRelease(1L, null, 1L, "lease", openDeadline, 12)).thenReturn(outcome(StopReason.GENERATION_UNAVAILABLE),
                outcome(StopReason.GENERATION_UNAVAILABLE), outcome(StopReason.COMPLETED));

        assertThat(scheduler.buildEnabledPools(now, openDeadline)).isEqualTo(1);
        verify(buildService, times(3)).buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt());
    }

    @Test
    void buildEnabledPools_givesACourseUpForTheNightWhenTheGeneratorKeepsNotAnswering() {
        enabledCourses(1L);
        when(buildService.buildAndRelease(1L, null, 1L, "lease", openDeadline, 12)).thenReturn(outcome(StopReason.GENERATION_UNAVAILABLE));

        assertThat(scheduler.buildEnabledPools(now, openDeadline)).isEqualTo(1);
        verify(buildService, times(HyperionQuizQuestionPoolScheduleService.MAX_UNAVAILABLE_TURNS)).buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt());
    }

    @Test
    void buildEnabledPools_pausesNoLongerThanTheWindowLasts() {
        scheduler = scheduler(executor, 1, 12, Duration.ofHours(1));
        enabledCourses(1L);
        ZonedDateTime closingDeadline = ZonedDateTime.now().plusSeconds(1);
        when(buildService.buildAndRelease(1L, null, 1L, "lease", closingDeadline, 12)).thenReturn(outcome(StopReason.GENERATION_UNAVAILABLE));

        long started = System.nanoTime();
        assertThat(scheduler.buildEnabledPools(now, closingDeadline)).isEqualTo(1);

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(30));
        verify(buildService, times(1)).buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt());
    }

    @Test
    void buildEnabledPools_keepsACourseInThePublishedQueueWhileTheLanesPauseAndChecksSmartQuizzesAfterThePause() throws Exception {
        scheduler = scheduler(executor, 1, 12, Duration.ofSeconds(1));
        enabledCourses(1L);
        AtomicBoolean enabled = new AtomicBoolean(true);
        when(featureToggleService.isFeatureEnabled(Feature.SmartQuizzes)).thenAnswer(_ -> enabled.get());
        AtomicReference<List<Long>> publishedDuringThePause = new AtomicReference<>();
        ExecutorService observer = Executors.newSingleThreadExecutor();
        try {
            when(buildService.buildAndRelease(1L, null, 1L, "lease", openDeadline, 12)).thenAnswer(_ -> {
                // during the pause after this turn, the course still waits in the published queue, and the administrator turns Smart Quizzes off
                observer.execute(() -> {
                    sleepQuietly(Duration.ofMillis(300));
                    publishedDuringThePause.set(overnightQueue.get(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY));
                    enabled.set(false);
                });
                return outcome(StopReason.GENERATION_UNAVAILABLE);
            });

            assertThat(scheduler.buildEnabledPools(now, openDeadline)).isEqualTo(1);

            assertThat(publishedDuringThePause.get()).containsExactly(1L);
            verify(buildService, times(1)).buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt());
        }
        finally {
            observer.shutdownNow();
        }
    }

    @Test
    void buildEnabledPools_waitsForEveryLaneBeforeItWithdrawsTheQueueWhenTheLaneOfTheCallingThreadFails() {
        ExecutorService threads = Executors.newSingleThreadExecutor();
        try {
            scheduler = scheduler(new TaskExecutorAdapter(threads), 2, 12, Duration.ZERO);
            enabledCourses(1L, 2L);
            Thread caller = Thread.currentThread();
            CountDownLatch callerFailed = new CountDownLatch(1);
            AtomicBoolean otherLaneEnded = new AtomicBoolean();
            when(courseRepository.findById(anyLong())).thenAnswer(invocation -> {
                if (Thread.currentThread() == caller) {
                    callerFailed.countDown();
                    throw new IllegalStateException("database unavailable");
                }
                return Optional.of(course(invocation.getArgument(0), null));
            });
            when(buildService.buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt())).thenAnswer(_ -> {
                assertThat(callerFailed.await(10, TimeUnit.SECONDS)).isTrue();
                sleepQuietly(Duration.ofMillis(200));
                otherLaneEnded.set(true);
                return outcome(StopReason.COMPLETED);
            });

            assertThatThrownBy(() -> scheduler.buildEnabledPools(now, openDeadline)).isInstanceOf(IllegalStateException.class);

            assertThat(otherLaneEnded).as("the other lane ended before the run withdrew the queue").isTrue();
            assertThat(overnightQueue.get(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY)).isNull();
        }
        finally {
            threads.shutdownNow();
        }
    }

    private static void sleepQuietly(Duration duration) {
        try {
            Thread.sleep(duration);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void buildEnabledPools_buildsCoursesOnSeveralLanesAtTheSameTime() throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            scheduler = scheduler(new TaskExecutorAdapter(threads), 3, 12, Duration.ZERO);
            enabledCourses(1L, 2L, 3L);
            CountDownLatch allRunning = new CountDownLatch(3);
            when(buildService.buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt())).thenAnswer(invocation -> {
                allRunning.countDown();
                // Every lane waits until all three courses are being built, which only happens when the lanes run at the same time.
                assertThat(allRunning.await(10, TimeUnit.SECONDS)).isTrue();
                return outcome(StopReason.COMPLETED);
            });

            assertThat(scheduler.buildEnabledPools(now, openDeadline)).isEqualTo(3);
            assertThat(allRunning.getCount()).isZero();
        }
        finally {
            threads.shutdownNow();
        }
    }

    @Test
    void buildEnabledPools_startsEveryLaneThatTheCoursesFillEvenWhenAStartedLaneTakesACourseAtOnce() {
        // every lane runs on the submitting thread, so it has worked the whole queue before the next lane is submitted
        AtomicInteger startedLanes = new AtomicInteger();
        TaskExecutor runAtOnce = task -> {
            startedLanes.incrementAndGet();
            task.run();
        };
        scheduler = scheduler(runAtOnce, 3, 12, Duration.ZERO);
        enabledCourses(1L, 2L, 3L);
        when(buildService.buildAndRelease(anyLong(), any(), anyLong(), any(), any(), anyInt())).thenReturn(outcome(StopReason.COMPLETED));

        assertThat(scheduler.buildEnabledPools(now, openDeadline)).isEqualTo(3);
        assertThat(startedLanes).as("the lanes besides the one of the calling thread").hasValue(2);
    }

    @Test
    void constructor_rejectsLanesOutsideTheSupportedRange() {
        assertThatThrownBy(() -> scheduler(executor, 0, 12, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scheduler(executor, HyperionQuizQuestionPoolScheduleService.MAX_LANES + 1, 12, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scheduler(executor, 2, 0, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    private static HyperionQuizQuestionPoolBuildService.BuildOutcome outcome(StopReason stopReason) {
        return new HyperionQuizQuestionPoolBuildService.BuildOutcome(0, 0, 0, 0, 0, stopReason);
    }

    private static Course course(long id, ZonedDateTime endDate) {
        Course course = new Course();
        course.setId(id);
        course.setEndDate(endDate);
        return course;
    }

    private static HyperionCourseSettingsEntity settings(long courseId, boolean enabled) {
        HyperionCourseSettingsEntity entity = new HyperionCourseSettingsEntity();
        entity.setCourseId(courseId);
        entity.setSettings(new HyperionCourseSettings(enabled, 10, false, 10, 1, 4, 20, 50, 30, false, false, false));
        return entity;
    }
}
