package de.tum.cit.aet.artemis.exam.api;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryArchiveService;

/**
 * Access to the PDF export of exam summaries for other modules. It exists only if an exam PDF renderer is configured.
 */
@Conditional(ExamPdfEnabled.class)
@Controller
@Lazy
public class ExamSummaryPdfApi extends AbstractExamApi {

    private final ExamSummaryArchiveService archiveService;

    public ExamSummaryPdfApi(ExamSummaryArchiveService archiveService) {
        this.archiveService = archiveService;
    }

    /**
     * Writes the summary of every student exam as a PDF and a manifest, see {@link ExamSummaryArchiveService#writeSummaries}.
     *
     * @param exam         the exam with its course
     * @param directory    the directory of the exam in the archive
     * @param exportErrors receives a message for every document that is missing
     * @param progress     receives a message about the progress from time to time
     */
    public void writeSummaries(Exam exam, Path directory, List<String> exportErrors, Consumer<String> progress) {
        archiveService.writeSummaries(exam, directory, exportErrors, progress);
    }
}
