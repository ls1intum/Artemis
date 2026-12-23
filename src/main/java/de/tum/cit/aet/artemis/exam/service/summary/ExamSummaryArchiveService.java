package de.tum.cit.aet.artemis.exam.service.summary;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;

/**
 * Writes the instructor document of every student exam of an exam into the exam archive, together with a manifest.
 * <p>
 * The documents are rendered one after the other. That is deliberate: it needs the memory of a single student exam however many students took part, and it leaves the other
 * render slot of the renderer to the users who export a document at the same time.
 */
@Conditional(ExamPdfEnabled.class)
@Lazy
@Service
public class ExamSummaryArchiveService {

    private static final Logger log = LoggerFactory.getLogger(ExamSummaryArchiveService.class);

    static final String DIRECTORY = "student-exams";

    static final String MANIFEST = "manifest.csv";

    /** How often a document is tried while the renderer is busy. The pause doubles from {@link #retryPauseMillis}. */
    private static final int MAX_ATTEMPTS = 5;

    /** After this many documents in a row without an available renderer the remaining ones are not tried, so that an archive does not wait for hours for a service that is down. */
    private static final int MAX_UNAVAILABLE_IN_A_ROW = 3;

    private static final int PROGRESS_INTERVAL = 10;

    private final StudentExamRepository studentExamRepository;

    private final ExamSummaryPdfService pdfService;

    private final ZoneId zone;

    private final long retryPauseMillis;

    public ExamSummaryArchiveService(StudentExamRepository studentExamRepository, ExamSummaryPdfService pdfService,
            @Value("${artemis.exam-pdf.archive-time-zone:UTC}") String timeZone, @Value("${artemis.exam-pdf.archive-retry-pause-millis:2000}") long retryPauseMillis) {
        this.studentExamRepository = studentExamRepository;
        this.pdfService = pdfService;
        this.zone = zoneOf(timeZone);
        this.retryPauseMillis = retryPauseMillis;
    }

    private static ZoneId zoneOf(String timeZone) {
        try {
            return ZoneId.of(timeZone);
        }
        catch (DateTimeException invalid) {
            throw new IllegalArgumentException("artemis.exam-pdf.archive-time-zone is not a time zone: " + timeZone, invalid);
        }
    }

    /**
     * Writes the documents of all student exams that were started or submitted, except test runs, to {@code student-exams/<exam id>-<student exam id>-<login>.pdf}, and
     * {@code student-exams/manifest.csv} with the content hash of each. A document that cannot be written is reported and does not stop the others.
     *
     * @param exam         the exam with its course
     * @param directory    the directory of the exam in the archive
     * @param exportErrors receives a message for every document that is missing
     * @param progress     receives a message about the progress from time to time
     */
    public void writeSummaries(Exam exam, Path directory, List<String> exportErrors, Consumer<String> progress) {
        List<Long> studentExamIds = studentExamRepository.findIdsForSummaryArchive(exam.getId());
        if (studentExamIds.isEmpty()) {
            return;
        }
        Path target = directory.resolve(DIRECTORY);
        var courseLanguage = exam.getCourse().getLanguage();
        Locale locale = Locale.forLanguageTag(courseLanguage == null ? Language.ENGLISH.getShortName() : courseLanguage.getShortName());
        long start = System.currentTimeMillis();
        int written = 0;
        try {
            Files.createDirectories(target);
            try (var writer = Files.newBufferedWriter(target.resolve(MANIFEST), StandardCharsets.UTF_8);
                    var manifest = new CSVPrinter(writer,
                            CSVFormat.DEFAULT.builder().setHeader("student_exam_id", "login", "registration_number", "file", "content_hash", "generated_at").get())) {
                int unavailableInARow = 0;
                for (int i = 0; i < studentExamIds.size(); i++) {
                    if (i % PROGRESS_INTERVAL == 0) {
                        progress.accept("Rendering student exam summaries: " + i + "/" + studentExamIds.size() + " done");
                    }
                    long studentExamId = studentExamIds.get(i);
                    try {
                        writeSummary(exam, studentExamId, locale, target, manifest);
                        written++;
                        unavailableInARow = 0;
                    }
                    catch (ServiceUnavailableException unavailable) {
                        report(exportErrors, "The summary PDF of student exam " + studentExamId + " is missing: the exam PDF renderer is not available", unavailable);
                        if (++unavailableInARow == MAX_UNAVAILABLE_IN_A_ROW) {
                            report(exportErrors, "The summary PDFs of the remaining " + (studentExamIds.size() - i - 1)
                                    + " student exams are missing: the exam PDF renderer is not available. Archive the exam again when it runs", unavailable);
                            break;
                        }
                    }
                    catch (RuntimeException error) {
                        report(exportErrors, "The summary PDF of student exam " + studentExamId + " is missing: it could not be created", error);
                        unavailableInARow = 0;
                    }
                }
            }
        }
        catch (IOException error) {
            report(exportErrors, "The summary PDFs of exam " + exam.getId() + " could not be written completely", error);
        }
        log.info("Wrote {} of {} summary PDFs of exam {} to its archive in {}ms", written, studentExamIds.size(), exam.getId(), System.currentTimeMillis() - start);
    }

    private void writeSummary(Exam exam, long studentExamId, Locale locale, Path target, CSVPrinter manifest) throws IOException {
        StudentExam studentExam = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExamId);
        var document = printWithRetries(studentExam, locale);
        User user = studentExam.getUser();
        String fileName = FileUtil.sanitizeFilename(exam.getId() + "-" + studentExamId + "-" + user.getLogin() + ".pdf");
        FileUtils.writeByteArrayToFile(target.resolve(fileName).toFile(), document.content());
        manifest.printRecord(studentExamId, user.getLogin(), user.getRegistrationNumber(), fileName, document.contentHash(), document.generatedAt());
    }

    private ExamSummaryPdfService.Download printWithRetries(StudentExam studentExam, Locale locale) {
        ExamSummaryPdfService.PreparedDocument document = null;
        for (int attempt = 1;; attempt++) {
            try {
                if (document == null) {
                    document = pdfService.prepare(studentExam, ExamSummaryViewProfile.INSTRUCTOR, locale, zone);
                }
                return pdfService.print(document);
            }
            catch (ServiceUnavailableException unavailable) {
                if (attempt == MAX_ATTEMPTS) {
                    throw unavailable;
                }
                pause(retryPauseMillis << (attempt - 1), unavailable);
            }
        }
    }

    private static void pause(long millis, ServiceUnavailableException reason) {
        try {
            Thread.sleep(millis);
        }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw reason;
        }
    }

    private static void report(List<String> exportErrors, String message, Exception error) {
        log.warn("{}: {}", message, error.getMessage());
        exportErrors.add(message);
    }
}
