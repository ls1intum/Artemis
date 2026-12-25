package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.admin.web.ExportWebsocketTopics.EXAM_ARCHIVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService.ArchiveProgress;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.course.domain.CourseExamExportErrorCause;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;

/**
 * Archives exams. The archive contains the summaries of the student exams, which are built with the {@link ExamService}, so the two cannot be one service.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamArchiveService {

    private static final Logger log = LoggerFactory.getLogger(ExamArchiveService.class);

    private static final Duration QUEUE_TTL = Duration.ofHours(1);

    private static final Duration RENEW_INTERVAL = Duration.ofMinutes(5);

    private final TaskScheduler scheduler;

    private final CourseExamExportService courseExamExportService;

    private final ExamRepository examRepository;

    private final Path examArchivesDirPath;

    private final DistributedDataProvider provider;

    private final DistributedMap<Long, String> queuedArchives;

    private final Executor executor;

    public ExamArchiveService(CourseExamExportService courseExamExportService, ExamRepository examRepository, @Value("${artemis.course-archives-path}") Path examArchivesDirPath,
            DistributedDataProvider provider, @Qualifier("longRunningJobExecutor") Executor executor, @Qualifier("taskScheduler") TaskScheduler scheduler) {
        this.courseExamExportService = courseExamExportService;
        this.examRepository = examRepository;
        this.examArchivesDirPath = examArchivesDirPath;
        this.provider = provider;
        this.queuedArchives = provider.getExpiringMap("queued-exam-archives", QUEUE_TTL);
        this.executor = executor;
        this.scheduler = scheduler;
    }

    /**
     * Reject a competing archive or cleanup, including while an archive is queued.
     *
     * @param examId    the exam to reserve
     * @param operation the operation to run under the exam lock
     */
    public void runIfIdle(long examId, Runnable operation) {
        runIfIdle(examId, () -> {
            operation.run();
            return null;
        });
    }

    /**
     * Read the current archive only when the exam is idle.
     *
     * @param examId    the exam whose archive is requested
     * @param operation the operation to run under the exam lock
     * @param <T>       the result type
     * @return the result of the operation
     */
    public <T> T runIfIdle(long examId, Supplier<T> operation) {
        var lock = operationLock(examId);
        if (!lock.tryLock(Duration.ZERO)) {
            throw busy();
        }
        try {
            if (queuedArchives.containsKey(examId)) {
                throw busy();
            }
            return operation.get();
        }
        finally {
            lock.unlock();
        }
    }

    private DistributedLock operationLock(long examId) {
        return provider.getLock("exam-archive-" + examId);
    }

    private ConflictException busy() {
        return new ConflictException("An archive or cleanup is already in progress for this exam", "exam", "examArchiveInProgress");
    }

    /**
     * Reserve the exam before handing off to the worker. Renew the ticket while queued so that only abandoned reservations expire.
     *
     * @param exam the finished exam to archive
     * @return the run number used in progress notifications
     */
    public long archiveExam(Exam exam) {
        long examId = exam.getId();
        String ticket = UUID.randomUUID().toString();
        runIfIdle(examId, () -> queuedArchives.put(examId, ticket));
        try {
            var notifications = courseExamExportService.startProgress(EXAM_ARCHIVE.at(examId));
            ScheduledFuture<?> renewal = scheduler.scheduleAtFixedRate(() -> renewTicket(examId, ticket), Instant.now().plus(RENEW_INTERVAL), RENEW_INTERVAL);
            try {
                executor.execute(() -> {
                    renewal.cancel(false);
                    runQueuedArchive(exam, ticket, notifications);
                });
            }
            catch (RuntimeException e) {
                renewal.cancel(false);
                throw e;
            }
            return notifications.run();
        }
        catch (RuntimeException e) {
            queuedArchives.remove(examId, ticket);
            throw e;
        }
    }

    private void renewTicket(long examId, String ticket) {
        try {
            var lock = operationLock(examId);
            if (!lock.tryLock(Duration.ZERO)) {
                return;
            }
            try {
                if (ticket.equals(queuedArchives.get(examId))) {
                    queuedArchives.refreshTimeToLive(examId, QUEUE_TTL);
                }
            }
            finally {
                lock.unlock();
            }
        }
        catch (RuntimeException e) {
            log.warn("Could not renew the archive reservation for exam {}", examId, e);
        }
    }

    private void runQueuedArchive(Exam exam, String ticket, ArchiveProgress notifications) {
        var lock = operationLock(exam.getId());
        lock.lock();
        try {
            if (queuedArchives.remove(exam.getId(), ticket)) {
                archiveExamSynchronously(exam, notifications);
            }
            else {
                courseExamExportService.failArchive(notifications, CourseExamExportErrorCause.QUEUE_EXPIRED);
            }
        }
        finally {
            lock.unlock();
        }
    }

    private void archiveExamSynchronously(Exam exam, ArchiveProgress notifications) {
        long start = System.nanoTime();
        SecurityUtils.setAuthorizationObject();

        // Archiving an exam is only possible after the exam is over
        if (ZonedDateTime.now().isBefore(exam.getEndDate())) {
            return;
        }

        // This contains possible errors encountered during the archive process
        List<String> exportErrors = Collections.synchronizedList(new ArrayList<>());

        try {
            // Create exam archives directory if it doesn't exist
            Files.createDirectories(examArchivesDirPath);
            log.info("Created the exam archives directory at {} because it didn't exist.", examArchivesDirPath);

            // Export the exam to the archives directory.
            courseExamExportService.exportExam(exam, examArchivesDirPath, exportErrors, notifications).ifPresent(path -> {
                exam.setExamArchivePath(path.getFileName().toString());
                courseExamExportService.publishArchive(notifications, () -> examRepository.saveAndFlush(exam), exportErrors);
            });
        }
        catch (IOException e) {
            courseExamExportService.failArchive(notifications, CourseExamExportErrorCause.DIR_NOT_CREATED);
            var error = "Failed to create exam archives directory " + examArchivesDirPath + ": " + e.getMessage();
            exportErrors.add(error);
            log.info(error);
        }

        log.info("archive exam took {}", TimeLogUtil.formatDurationFrom(start));
    }
}
