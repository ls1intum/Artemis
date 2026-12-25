package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.admin.web.ExportWebsocketTopics.COURSE_ARCHIVE;
import static de.tum.cit.aet.artemis.admin.web.ExportWebsocketTopics.EXAM_ARCHIVE;
import static de.tum.cit.aet.artemis.core.config.Constants.COURSE_OPERATION_PROGRESS_STATUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
import de.tum.cit.aet.artemis.admin.service.export.CourseStudentDataExportService;
import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.ZipFileService;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseOperationStatus;
import de.tum.cit.aet.artemis.course.domain.CourseOperationType;
import de.tum.cit.aet.artemis.course.dto.CourseOperationProgressDTO;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.service.ExamArchiveService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseWithSubmissionsExportService;

class CourseArchiveFailureTest {

    @TempDir
    private Path directory;

    private final WebsocketMessagingService messaging = mock(WebsocketMessagingService.class);

    private final ZipFileService zipService = mock(ZipFileService.class);

    private final CourseTestRepository repository = mock(CourseTestRepository.class);

    private final LocalDataProviderService provider = spy(new LocalDataProviderService());

    private final TaskScheduler scheduler = mock(TaskScheduler.class);

    private final ScheduledFuture<?> renewal = mock(ScheduledFuture.class);

    private final DistributedMap<String, Long> sequences = spy(provider.<String, Long>getExpiringMap("archive-message-sequences", Duration.ofDays(1)));

    private final Course course = new Course();

    private final Exam exam = new Exam();

    private final ExamTestRepository examRepository = mock(ExamTestRepository.class);

    private final CourseStudentDataExportService studentData = mock(CourseStudentDataExportService.class);

    private CourseOperationProgressService progress;

    private CourseExamExportService exporter;

    private CourseArchiveService archive;

    @BeforeEach
    void setUp() throws IOException {
        doReturn(sequences).when(provider).getExpiringMap(eq("archive-message-sequences"), any());
        when(scheduler.scheduleAtFixedRate(any(Runnable.class), any(Instant.class), any(Duration.class))).thenAnswer(_ -> renewal);
        progress = new CourseOperationProgressService(new ConcurrentMapCacheManager(COURSE_OPERATION_PROGRESS_STATUS), messaging, provider, scheduler);
        var quizExport = mock(QuizExerciseWithSubmissionsExportService.class);
        var quiz = new QuizExercise();
        quiz.setId(1L);
        quiz.setTitle("Quiz");
        when(quizExport.exportExerciseWithSubmissions(eq(quiz), any(), any(), any())).thenReturn(directory.resolve("quiz.zip"));
        exporter = new CourseExamExportService(null, zipService, mock(FileService.class), Optional.empty(), Optional.empty(), Optional.empty(), quizExport, messaging,
                Optional.of(mock(ExamRepositoryApi.class)), Optional.empty(), studentData, progress, provider);
        ReflectionTestUtils.setField(exporter, "courseArchivesDirPath", directory.toString());
        course.setId(42L);
        course.setTitle("Course");
        course.setShortName("course");
        course.setEndDate(ZonedDateTime.parse("2000-01-01T00:00:00Z"));
        course.setExercises(Set.of(quiz));
        exam.setId(5L);
        exam.setTitle("Exam");
        exam.setEndDate(course.getEndDate());

        archive = new CourseArchiveService(repository, exporter, null, null, null, Optional.empty(), Optional.empty(), null, progress);
        ReflectionTestUtils.setField(archive, "courseArchivesDirPath", directory);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void courseCompletionFollowsSavingThePath(boolean withWarnings) {
        if (withWarnings) {
            when(studentData.exportAllStudentData(eq(course.getId()), any(), any())).thenAnswer(invocation -> {
                invocation.<List<String>>getArgument(2).add("Missing student data");
                return List.of();
            });
        }
        String expectedState = withWarnings ? "COMPLETED_WITH_WARNINGS" : "COMPLETED";
        assertThat(archive.archiveCourseSynchronously(course)).isTrue();
        var order = inOrder(repository, messaging);
        order.verify(repository).saveAndFlush(course);
        order.verify(messaging).sendMessage(eq(COURSE_ARCHIVE.at(course.getId())),
                argThat((Object payload) -> payload instanceof Map<?, ?> message && expectedState.equals(message.get("exportState"))));
    }

    @Test
    void messagesStayOrderedAcrossRepeatedExamArchives() {
        var service = new ExamArchiveService(exporter, examRepository, directory, provider, Runnable::run, scheduler);
        service.archiveExam(exam);
        service.archiveExam(exam);
        ArgumentCaptor<Object> messages = ArgumentCaptor.forClass(Object.class);
        verify(messaging, atLeast(4)).sendMessage(eq(EXAM_ARCHIVE.at(exam.getId())), messages.capture());
        var runs = messages.getAllValues().stream().map(message -> (Long) ((Map<?, ?>) message).get("run")).toList();
        assertThat(runs).doesNotContainNull().isSorted();
        assertThat(runs.stream().distinct()).hasSize(2);
        for (Long run : runs.stream().distinct().toList()) {
            var steps = messages.getAllValues().stream().map(message -> (Map<?, ?>) message).filter(message -> run.equals(message.get("run"))).toList();
            assertThat(steps).extracting(message -> (Integer) message.get("sequence")).startsWith(1).isSorted().doesNotHaveDuplicates();
            assertThat(steps.getLast().get("exportState")).isEqualTo("COMPLETED");
        }
    }

    @Test
    void sequenceStoreOutageAfterProgressDoesNotDropCompletion() {
        when(examRepository.saveAndFlush(exam)).thenAnswer(_ -> {
            doThrow(new IllegalStateException("Store unavailable")).when(sequences).putIfAbsent(any(), any());
            return exam;
        });
        new ExamArchiveService(exporter, examRepository, directory, provider, Runnable::run, scheduler).archiveExam(exam);
        var order = inOrder(messaging, examRepository);
        order.verify(messaging, atLeast(1)).sendMessage(eq(EXAM_ARCHIVE.at(exam.getId())),
                argThat((Object payload) -> payload instanceof Map<?, ?> message && "RUNNING".equals(message.get("exportState"))));
        order.verify(examRepository).saveAndFlush(exam);
        order.verify(messaging).sendMessage(eq(EXAM_ARCHIVE.at(exam.getId())),
                argThat((Object payload) -> payload instanceof Map<?, ?> message && "COMPLETED".equals(message.get("exportState"))));
    }

    @Test
    void renewsOnlyTheOwnedTicketWhileWaitingLongerThanTheQueueLifetime() {
        var lifetime = Duration.ofHours(1);
        var tickets = spy(provider.<Long, String>getExpiringMap("queued-exam-archives", lifetime));
        doReturn(tickets).when(provider).getExpiringMap("queued-exam-archives", lifetime);
        var jobs = new ArrayList<Runnable>();
        var service = new ExamArchiveService(exporter, examRepository, directory, provider, jobs::add, scheduler);
        service.archiveExam(exam);
        var task = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleAtFixedRate(task.capture(), any(Instant.class), eq(Duration.ofMinutes(5)));
        for (int tick = 0; tick < 13; tick++) {
            task.getValue().run();
        }
        verify(tickets, times(13)).refreshTimeToLive(exam.getId(), lifetime);
        jobs.getFirst().run();
        verify(renewal).cancel(false);
        verify(examRepository).saveAndFlush(exam);
        assertThat(tickets.containsKey(exam.getId())).isFalse();

        tickets.put(exam.getId(), "successor");
        task.getValue().run();
        verify(tickets, times(13)).refreshTimeToLive(exam.getId(), lifetime);
        assertThat(tickets.get(exam.getId())).isEqualTo("successor");
    }

    @Test
    void expiredWorkerReportsFailureWithoutTakingAReplacementTicket() {
        var jobs = new ArrayList<Runnable>();
        var service = new ExamArchiveService(exporter, examRepository, directory, provider, jobs::add, scheduler);
        service.archiveExam(exam);
        var tickets = provider.<Long, String>getExpiringMap("queued-exam-archives", Duration.ofHours(1));
        tickets.remove(exam.getId());
        service.archiveExam(exam);
        var successor = tickets.get(exam.getId());
        jobs.getFirst().run();
        verify(messaging).sendMessage(eq(EXAM_ARCHIVE.at(exam.getId())), argThat((Object payload) -> payload instanceof Map<?, ?> message
                && "COMPLETED_WITH_ERRORS".equals(message.get("exportState")) && "QUEUE_EXPIRED".equals(message.get("subMessage"))));
        verify(examRepository, never()).saveAndFlush(any());
        assertThat(tickets.get(exam.getId())).isEqualTo(successor);
        jobs.getLast().run();
        verify(examRepository).saveAndFlush(exam);
    }

    @Test
    void schedulingFailureReleasesTheTicketWithoutQueuingWork() {
        when(scheduler.scheduleAtFixedRate(any(Runnable.class), any(Instant.class), any(Duration.class))).thenThrow(new RejectedExecutionException());
        var jobs = new ArrayList<Runnable>();
        var service = new ExamArchiveService(exporter, examRepository, directory, provider, jobs::add, scheduler);
        assertThatThrownBy(() -> service.archiveExam(exam)).isInstanceOf(RejectedExecutionException.class);
        assertThat(jobs).isEmpty();
        var cleanup = mock(Runnable.class);
        service.runIfIdle(exam.getId(), cleanup);
        verify(cleanup).run();
    }

    @Test
    void pendingAndActiveExamArchivesBlockArchiveAndCleanupUntilCompletion() throws Exception {
        var jobs = new ArrayList<Runnable>();
        var first = new ExamArchiveService(exporter, examRepository, directory, provider, jobs::add, scheduler);
        var second = new ExamArchiveService(exporter, examRepository, directory, provider, jobs::add, scheduler);
        var cleanup = mock(Runnable.class);
        first.archiveExam(exam);
        assertThatThrownBy(() -> second.archiveExam(exam)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> second.runIfIdle(exam.getId(), cleanup)).isInstanceOf(ConflictException.class);
        verify(cleanup, never()).run();
        assertThat(jobs).hasSize(1);
        var saving = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        when(examRepository.saveAndFlush(exam)).thenAnswer(_ -> {
            saving.countDown();
            assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
            return exam;
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var job = executor.submit(jobs.getFirst());
            try {
                assertThat(saving.await(10, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> second.archiveExam(exam)).isInstanceOf(ConflictException.class);
                assertThatThrownBy(() -> second.runIfIdle(exam.getId(), cleanup)).isInstanceOf(ConflictException.class);
                verify(cleanup, never()).run();
            }
            finally {
                resume.countDown();
            }
            job.get(10, TimeUnit.SECONDS);
        }
        second.runIfIdle(exam.getId(), cleanup);
        verify(cleanup).run();
    }

    @Test
    void rejectedArchiveReleasesTheQueueTicket() {
        var service = new ExamArchiveService(exporter, examRepository, directory, provider, _ -> {
            throw new RejectedExecutionException();
        }, scheduler);
        assertThatThrownBy(() -> service.archiveExam(exam)).isInstanceOf(RejectedExecutionException.class);
        verify(renewal).cancel(false);
        var cleanup = mock(Runnable.class);
        service.runIfIdle(exam.getId(), cleanup);
        verify(cleanup).run();
    }

    @Test
    void failedPathSaveEndsProgressWithoutAnnouncingADownload() {
        doThrow(new IllegalStateException("Save failed")).when(repository).saveAndFlush(course);
        assertThat(archive.archiveCourseSynchronously(course)).isFalse();
        verify(messaging).sendMessage(eq(COURSE_ARCHIVE.at(course.getId())), argThat((Object payload) -> payload instanceof Map<?, ?> message
                && "COMPLETED_WITH_ERRORS".equals(message.get("exportState")) && "PATH_NOT_SAVED".equals(message.get("subMessage"))));
        verify(messaging, never()).sendMessage(any(), argThat((Object payload) -> payload instanceof Map<?, ?> message
                && ("COMPLETED".equals(message.get("exportState")) || "COMPLETED_WITH_WARNINGS".equals(message.get("exportState")))));
    }

    @Test
    void examCompletionFollowsSavingThePath() {
        new ExamArchiveService(exporter, examRepository, directory, provider, Runnable::run, scheduler).archiveExam(exam);
        var order = inOrder(examRepository, messaging);
        order.verify(examRepository).saveAndFlush(exam);
        order.verify(messaging).sendMessage(eq(EXAM_ARCHIVE.at(exam.getId())),
                argThat((Object payload) -> payload instanceof Map<?, ?> message && "COMPLETED".equals(message.get("exportState"))));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void zipFailureReportsFailureAndAllowsRetry(boolean throughArchiveService) throws IOException {
        doThrow(new IOException("Disk full")).when(zipService).createZipFile(any(Path.class), any());
        if (throughArchiveService) {
            assertThat(archive.archiveCourseSynchronously(course)).isFalse();
        }
        else {
            assertThat(exporter.exportCourseForArchive(course, directory, new ArrayList<>(), Map.of())).isEmpty();
        }

        verify(messaging).sendMessage(any(), argThat((Object payload) -> payload instanceof Map<?, ?> message && "COMPLETED_WITH_ERRORS".equals(message.get("exportState"))
                && "ZIP_NOT_CREATED".equals(message.get("subMessage"))));
        verify(zipService).createZipFile(any(Path.class), any());
        verify(repository, never()).saveAndFlush(any());
        assertThat(progress.getOperationProgress(course.getId())).get().extracting(CourseOperationProgressDTO::status).isEqualTo(CourseOperationStatus.FAILED);
        var retry = progress.startOperation(course.getId(), CourseOperationType.ARCHIVE, "Retry", 4, ZonedDateTime.now());
        progress.releaseOperationClaim(retry);
    }
}
