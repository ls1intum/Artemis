package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.admin.web.ExportWebsocketTopics.EXAM_ARCHIVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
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

    public ExamArchiveService(CourseExamExportService courseExamExportService, ExamRepository examRepository, @Value("${artemis.course-archives-path}") Path examArchivesDirPath) {
        this.courseExamExportService = courseExamExportService;
        this.examRepository = examRepository;
        this.examArchivesDirPath = examArchivesDirPath;
    }

    /**
     * Archives the exam by creating a zip file with student submissions for
     * exercises of the exam.
     *
     * @param exam the exam to archive
     */
    @Async("longRunningJobExecutor")
    public void archiveExam(Exam exam) {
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
                String archiveName = archivedExamPath.get().getFileName().toString();
                courseExamExportService.publishArchive(EXAM_ARCHIVE.at(exam.getId()), () -> {
                    if (examRepository.updateExamArchivePath(exam.getId(), archiveName) == 0) {
                        throw new IllegalStateException("Exam " + exam.getId() + " was deleted during archive creation");
                    }
                }, exportErrors);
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
