package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.admin.web.ExportWebsocketTopics.EXAM_ARCHIVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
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

    private final CourseExamExportService courseExamExportService;

    private final ExamRepository examRepository;

    private final Path examArchivesDirPath;

    private final DistributedDataProvider provider;

    private final DistributedMap<Long, String> queuedArchives;

    private final Executor executor;

    public ExamArchiveService(CourseExamExportService courseExamExportService, ExamRepository examRepository, @Value("${artemis.course-archives-path}") Path examArchivesDirPath,
            DistributedDataProvider provider, @Qualifier("longRunningJobExecutor") Executor executor) {
        this.courseExamExportService = courseExamExportService;
        this.examRepository = examRepository;
        this.examArchivesDirPath = examArchivesDirPath;
        this.provider = provider;
        this.queuedArchives = provider.getExpiringMap("queued-exam-archives", Duration.ofHours(1));
        this.executor = executor;
    }

    /** Reject a competing archive or cleanup before returning to the instructor, including while an archive is queued. */
    public void runIfIdle(long examId, Runnable operation) {
        var lock = operationLock(examId);
        if (!lock.tryLock(Duration.ZERO)) {
            throw busy();
        }
        try {
            if (queuedArchives.containsKey(examId)) {
                throw busy();
            }
            operation.run();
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

    /** Reserve the exam before handing off to the worker. Only the queue ticket expires, never the running export. */
    public void archiveExam(Exam exam) {
        long examId = exam.getId();
        String ticket = UUID.randomUUID().toString();
        runIfIdle(examId, () -> queuedArchives.put(examId, ticket));
        try {
            executor.execute(() -> runQueuedArchive(exam, ticket));
        }
        catch (RuntimeException e) {
            queuedArchives.remove(examId, ticket);
            throw e;
        }
    }

    private void runQueuedArchive(Exam exam, String ticket) {
        var lock = operationLock(exam.getId());
        lock.lock();
        try {
            if (queuedArchives.remove(exam.getId(), ticket)) {
                archiveExamSynchronously(exam);
            }
            else {
                log.warn("Skipping expired archive request for exam {}", exam.getId());
            }
        }
        finally {
            lock.unlock();
        }
    }

    private void archiveExamSynchronously(Exam exam) {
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
            var archivedExamPath = courseExamExportService.exportExam(exam, examArchivesDirPath, exportErrors);

            // Attach the path to the archive to the exam and save it in the database
            if (archivedExamPath.isPresent()) {
                exam.setExamArchivePath(archivedExamPath.get().getFileName().toString());
                courseExamExportService.publishArchive(EXAM_ARCHIVE.at(exam.getId()), () -> examRepository.saveAndFlush(exam), exportErrors);
            }
        }
        catch (IOException e) {
            var error = "Failed to create exam archives directory " + examArchivesDirPath + ": " + e.getMessage();
            exportErrors.add(error);
            log.info(error);
        }

        log.info("archive exam took {}", TimeLogUtil.formatDurationFrom(start));
    }
}
