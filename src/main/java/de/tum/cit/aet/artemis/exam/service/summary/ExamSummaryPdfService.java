package de.tum.cit.aet.artemis.exam.service.summary;

import java.time.ZoneId;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.exam.config.ExamPdfEnabled;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;
import de.tum.cit.aet.artemis.exam.service.ExamAccessService;
import de.tum.cit.aet.artemis.exam.service.StudentExamAccessService;

/**
 * The PDF export of the summary of one student exam: checks who may read it, assembles the document, and lets the renderer service print it.
 * <p>
 * Who gets which document:
 * <ul>
 * <li>The student of the exam gets the student document, under the same gates as the summary on the screen: the exam has to be submitted and its summary published,
 * see {@link StudentExamAccessService#checkOwnerSummaryAccessElseThrow}. Test runs are always available to their owner.</li>
 * <li>An instructor of the course gets the instructor document of any student exam of the course, which is marked as a copy for instructors while the results are not
 * published.</li>
 * <li>Everybody else is refused.</li>
 * </ul>
 */
@Conditional(ExamPdfEnabled.class)
@Lazy
@Service
public class ExamSummaryPdfService {

    private static final Logger log = LoggerFactory.getLogger(ExamSummaryPdfService.class);

    /**
     * How many documents one node builds at the same time. The data of an exam with many exercises is large, and the renderer has a limit of its own, so a surge
     * of students at the end of an exam waits briefly and is then asked to try again, instead of exhausting the memory of the node.
     */
    static final int MAX_CONCURRENT_DOCUMENTS = 4;

    private static final long WAIT_FOR_A_SLOT_SECONDS = 5;

    private static final Pattern NOT_A_FILE_NAME_CHARACTER = Pattern.compile("[^a-z0-9]+");

    private static final Pattern EDGE_HYPHENS = Pattern.compile("^-+|-+$");

    private static final int MAX_FILE_NAME_TITLE_LENGTH = 60;

    private final Semaphore slots = new Semaphore(MAX_CONCURRENT_DOCUMENTS, true);

    private final UserRepository userRepository;

    private final StudentExamRepository studentExamRepository;

    private final StudentExamAccessService studentExamAccessService;

    private final ExamAccessService examAccessService;

    private final ExamSummaryDocumentService documentService;

    private final ExamSummaryRenderRequestService renderRequestService;

    private final ExamSummaryPdfRendererService rendererService;

    private final ExamSummaryDiagramService diagramService;

    public ExamSummaryPdfService(UserRepository userRepository, StudentExamRepository studentExamRepository, StudentExamAccessService studentExamAccessService,
            ExamAccessService examAccessService, ExamSummaryDocumentService documentService, ExamSummaryRenderRequestService renderRequestService,
            ExamSummaryPdfRendererService rendererService, ExamSummaryDiagramService diagramService) {
        this.userRepository = userRepository;
        this.studentExamRepository = studentExamRepository;
        this.studentExamAccessService = studentExamAccessService;
        this.examAccessService = examAccessService;
        this.documentService = documentService;
        this.renderRequestService = renderRequestService;
        this.rendererService = rendererService;
        this.diagramService = diagramService;
    }

    /**
     * A PDF to download.
     *
     * @param content  the bytes of the PDF
     * @param fileName a file name without special characters, ending in {@code .pdf}
     */
    public record Download(byte[] content, String fileName) {
    }

    /**
     * Renders the summary of a student exam for the current user.
     *
     * @param courseId      the course in the request
     * @param examId        the exam in the request
     * @param studentExamId the student exam to print
     * @param zone          the time zone the timestamps of the document are printed in
     * @return the PDF
     * @throws ServiceUnavailableException if this node or the renderer has no capacity at the moment
     */
    public Download render(long courseId, long examId, long studentExamId, ZoneId zone) {
        User user = userRepository.getUserWithCourseRolesAndAuthorities();
        StudentExam studentExam = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExamId);
        ExamSummaryViewProfile profile = checkAccessAndChooseProfile(courseId, examId, studentExam, user);
        Locale locale = Locale.forLanguageTag(user.getLangKey() == null ? "en" : user.getLangKey());

        acquireSlot();
        try {
            long start = System.currentTimeMillis();
            var document = documentService.assemble(studentExam, profile, locale, zone);
            var request = renderRequestService.build(document, documentService.contentHash(document), diagramService.drawDiagrams(studentExam));
            var rendered = rendererService.render(renderRequestService.toJson(request));
            log.info("Rendered the {} summary PDF of student exam {} for user {} in {}ms ({} bytes, {} replaced characters)", profile, studentExamId, user.getLogin(),
                    System.currentTimeMillis() - start, rendered.content().length, rendered.replacedGlyphs());
            return new Download(rendered.content(), fileName(document.exam().title(), document.student().login()));
        }
        finally {
            slots.release();
        }
    }

    private ExamSummaryViewProfile checkAccessAndChooseProfile(long courseId, long examId, StudentExam studentExam, User user) {
        if (user.equals(studentExam.getUser())) {
            studentExamAccessService.checkOwnerSummaryAccessElseThrow(courseId, examId, studentExam, user);
            return ExamSummaryViewProfile.STUDENT;
        }
        // not the owner: only an instructor of the course may read it, and the check refuses everybody else with 403
        examAccessService.checkCourseAndExamAndStudentExamAccessElseThrow(courseId, examId, studentExam.getId());
        studentExamAccessService.validateExamRequestParametersElseThrow(studentExam, examId, courseId);
        return ExamSummaryViewProfile.INSTRUCTOR;
    }

    private void acquireSlot() {
        try {
            if (!slots.tryAcquire(WAIT_FOR_A_SLOT_SECONDS, TimeUnit.SECONDS)) {
                throw new ServiceUnavailableException("Many PDF exports are running at the moment, try again in a moment");
            }
        }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailableException("The PDF export was interrupted, try again");
        }
    }

    static String fileName(String examTitle, String login) {
        String title = NOT_A_FILE_NAME_CHARACTER.matcher(examTitle == null ? "" : examTitle.toLowerCase(Locale.ROOT)).replaceAll("-");
        title = title.length() > MAX_FILE_NAME_TITLE_LENGTH ? title.substring(0, MAX_FILE_NAME_TITLE_LENGTH) : title;
        title = EDGE_HYPHENS.matcher(title).replaceAll("");
        String student = NOT_A_FILE_NAME_CHARACTER.matcher(login == null ? "" : login.toLowerCase(Locale.ROOT)).replaceAll("-");
        return "exam-summary" + (title.isEmpty() ? "" : "-" + title) + (student.isEmpty() ? "" : "-" + student) + ".pdf";
    }
}
