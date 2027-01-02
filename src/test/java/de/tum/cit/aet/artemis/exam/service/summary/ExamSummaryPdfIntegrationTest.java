package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.client.MockRestServiceServer;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.connector.MockRestClientServers;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.exam.api.ExamSummaryPdfApi;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Who may print which summary, and what the renderer is sent. The renderer itself is a mocked HTTP server here; its own tests render the request.
 */
class ExamSummaryPdfIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "examsummarypdf";

    private static final String SUBMISSION_TEXT = "my answer about unique-needle-text";

    private static final byte[] PDF = ExamSummarySampleDocument.pdf();

    @Autowired
    private MockRestClientServers mockRestClientServers;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ExamSummaryPdfApi examSummaryPdfApi;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    private MockRestServiceServer renderer;

    private User student;

    private User instructor;

    private Exam exam;

    private TextExercise textExercise;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 0, 1);
        student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        textExercise = examUtilService.addEnrolledCourseExamWithReviewDatesExerciseGroupWithOneTextExercise(TEST_PREFIX);
        exam = textExercise.getExerciseGroup().getExam();
        exam.setPublishResultsDate(ZonedDateTime.now().minusMinutes(15));
        exam = examRepository.save(exam);
        renderer = mockRestClientServers.serverOf("examPdfRestClient");
        renderer.reset();
    }

    @AfterEach
    void resetRenderer() {
        renderer.reset();
    }

    private StudentExam createStudentExam(boolean submitted) {
        StudentExam studentExam = examUtilService.addStudentExamWithUser(exam, student);
        studentExam.setSubmitted(submitted);
        studentExam.addExercise(textExercise);
        studentExam = studentExamRepository.saveWithStartAndHandIn(studentExam);
        if (submitted) {
            StudentParticipation participation = studentParticipationRepository
                    .save(ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise, student));
            Submission submission = ParticipationFactory.generateTextSubmission(SUBMISSION_TEXT, Language.ENGLISH, true);
            submission.setParticipation(participation);
            participation.addSubmission(submission);
            submission = submissionRepository.save(submission);
            var result = participationUtilService.generateResultWithScore(submission, instructor, 80.0);
            submission.addResult(result);
            studentParticipationRepository.save(participation);
            submissionRepository.save(submission);
            // the reference names a text block that does not exist, and an internal identifier is not printed
            var feedback = ParticipationFactory.createManualTextFeedback(2.0, "dangling-block-id");
            feedback.setDetailText("unique-needle-feedback");
            participationUtilService.addFeedbackToResult(feedback, result);
        }
        return studentExam;
    }

    private String url(StudentExam studentExam) {
        return "/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/student-exams/" + studentExam.getId() + "/summary/pdf";
    }

    /** The renderer answers with a PDF and the request it was sent is kept for the assertions. */
    private AtomicReference<String> expectRender() {
        var sent = new AtomicReference<String>();
        renderer.expect(requestTo("http://localhost:8078/render")).andExpect(method(HttpMethod.POST))
                .andExpect(request -> sent.set(((MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withSuccess(PDF, MediaType.APPLICATION_PDF).header("X-Replaced-Glyphs", "0"));
        return sent;
    }

    private MockHttpServletResponse fetch(StudentExam studentExam, String... params) throws Exception {
        var builder = get(url(studentExam));
        for (int i = 0; i < params.length; i += 2) {
            builder.param(params[i], params[i + 1]);
        }
        return request.performMvcRequest(builder).andReturn().getResponse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void owner_ofASubmittedExamWithPublishedResults_getsThePdfAndTheRendererGetsTheStudentDocument() throws Exception {
        var studentExam = createStudentExam(true);
        var sent = expectRender();

        var response = fetch(studentExam, "timeZone", "Europe/Berlin");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getContentAsByteArray()).isEqualTo(PDF);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment").contains("exam-summary-").endsWith(".pdf\"");
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        assertThat(sent.get()).contains("\"viewProfile\":\"STUDENT\"").contains("\"timeZone\":\"Europe/Berlin\"").contains("unique-needle-text").contains("unique-needle-feedback")
                .contains(student.getLogin()).doesNotContain("dangling-block-id");
        renderer.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void owner_beforeTheResultsArePublished_sendsNeitherScoresNorFeedbackToTheRenderer() throws Exception {
        var studentExam = createStudentExam(true);
        exam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam);
        var sent = expectRender();

        var response = fetch(studentExam);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(sent.get()).contains("RESULTS_NOT_PUBLISHED").contains("unique-needle-text").doesNotContain("unique-needle-feedback").doesNotContain("\"achievedPoints\"");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void owner_ofAnUnsubmittedExam_isForbidden() throws Exception {
        var studentExam = createStudentExam(false);

        assertThat(fetch(studentExam).getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        renderer.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void anotherStudent_isForbidden() throws Exception {
        var studentExam = createStudentExam(true);

        assertThat(fetch(studentExam).getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = { "USER", "TA" })
    void tutor_isForbidden() throws Exception {
        var studentExam = createStudentExam(true);

        assertThat(fetch(studentExam).getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = { "USER", "INSTRUCTOR" })
    void instructor_getsTheInstructorCopyOfAnyStudentExamOfTheCourse() throws Exception {
        var studentExam = createStudentExam(true);
        exam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam);
        var sent = expectRender();

        var response = fetch(studentExam);

        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(HttpStatus.OK.value());
        assertThat(sent.get()).contains("\"viewProfile\":\"INSTRUCTOR\"").contains("INSTRUCTOR_COPY").contains("unique-needle-feedback");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = { "USER", "INSTRUCTOR" })
    void instructor_ofAnotherExamPath_isRejected() throws Exception {
        var studentExam = createStudentExam(true);

        var response = request
                .performMvcRequest(
                        get("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + (exam.getId() + 1000) + "/student-exams/" + studentExam.getId() + "/summary/pdf"))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isIn(HttpStatus.NOT_FOUND.value(), HttpStatus.CONFLICT.value(), HttpStatus.FORBIDDEN.value());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void invalidTimeZone_isABadRequest() throws Exception {
        var studentExam = createStudentExam(true);

        assertThat(fetch(studentExam, "timeZone", "Mars/Olympus").getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void busyRenderer_isReportedAsServiceUnavailable() throws Exception {
        var studentExam = createStudentExam(true);
        renderer.expect(requestTo("http://localhost:8078/render")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "2"));

        var response = fetch(studentExam);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(response.getHeader("Retry-After")).isEqualTo("5");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejectedRequest_isAnInternalErrorWithoutTheContentOfTheExam() throws Exception {
        var studentExam = createStudentExam(true);
        renderer.expect(requestTo("http://localhost:8078/render")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT).body(SUBMISSION_TEXT));

        var response = fetch(studentExam);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("unique-needle-text");
    }

    @Test
    void fileName_isReducedToLowercaseLettersDigitsAndHyphens() {
        assertThat(ExamSummaryPdfService.fileName("Final Exam: Intro to SE (WS 25/26) äöü", "ge42abc")).isEqualTo("exam-summary-final-exam-intro-to-se-ws-25-26-ge42abc.pdf");
        assertThat(ExamSummaryPdfService.fileName("", "")).isEqualTo("exam-summary.pdf");
        assertThat(ExamSummaryPdfService.fileName("x".repeat(200), "a")).hasSizeLessThan(90);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "outsider1", roles = { "USER", "INSTRUCTOR" })
    void instructor_ofAnotherCourse_isForbidden() throws Exception {
        userUtilService.createAndSaveUser(TEST_PREFIX + "outsider1");
        var studentExam = createStudentExam(true);

        assertThat(fetch(studentExam).getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void language_ofTheRequest_replacesTheLanguageOfTheUser() throws Exception {
        var studentExam = createStudentExam(true);
        var sent = expectRender();

        assertThat(fetch(studentExam, "language", "de").getStatus()).isEqualTo(HttpStatus.OK.value());

        assertThat(sent.get()).contains("\"language\":\"de\"").contains("Klausur\u00FCbersicht");
        assertThat(fetch(studentExam, "language", "fr").getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void eTag_isTheHashThatTheDocumentShows() throws Exception {
        var studentExam = createStudentExam(true);
        var sent = expectRender();

        var response = fetch(studentExam);

        String hash = response.getHeader("ETag").substring("W/\"".length(), response.getHeader("ETag").length() - 1);
        assertThat(sent.get()).contains("\"contentHash\":\"" + hash + "\"");
    }

    /** What a text refers to outside of this server, or outside of the directory of the markdown images, never reaches the renderer and is never read. */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void imagesOfOtherServersAndOtherFiles_areNeverSent() throws Exception {
        textExercise.setProblemStatement("![a](https://attacker.example/a.png) ![b](file:///etc/passwd) ![c](/api/core/files/markdown/../../../../etc/passwd) ![d](/etc/passwd)");
        exerciseRepository.save(textExercise);
        var studentExam = createStudentExam(true);
        var sent = expectRender();

        assertThat(fetch(studentExam).getStatus()).isEqualTo(HttpStatus.OK.value());

        String markdown = sent.get().substring(sent.get().indexOf("\"markdown\":"));
        assertThat(markdown).contains("\"alt\":\"a\"").contains("\"alt\":\"d\"").doesNotContain("attacker.example").doesNotContain("passwd").doesNotContain("\"images\"");
    }

    @Test
    void archive_containsTheDocumentOfEveryStudentExam(@TempDir Path directory) {
        var studentExam = createStudentExam(true);
        var sent = expectRender();

        assertThat(writeArchive(directory)).isEmpty();
        assertThat(directory.resolve("student-exams").resolve(exam.getId() + "-" + studentExam.getId() + "-" + student.getLogin() + ".pdf")).hasBinaryContent(PDF);
        assertThat(directory.resolve("student-exams/manifest.csv")).content().contains(student.getLogin());
        assertThat(sent.get()).contains("\"viewProfile\":\"INSTRUCTOR\"").contains("unique-needle-feedback");
    }

    @Test
    void archive_reportsInvalidPdfWithoutWritingAFileOrManifestEntry(@TempDir Path directory) {
        var studentExam = createStudentExam(true);
        renderer.expect(requestTo("http://localhost:8078/render")).andRespond(withSuccess("%PDF-1.7\ntruncated", MediaType.APPLICATION_PDF));

        assertThat(writeArchive(directory)).singleElement().asString().contains("student exam " + studentExam.getId() + " is missing");
        assertThat(directory.resolve("student-exams")).isDirectoryContaining("glob:**/manifest.csv").isDirectoryNotContaining("glob:**/*.pdf");
        assertThat(directory.resolve("student-exams/manifest.csv")).content().doesNotContain(student.getLogin());
        renderer.verify();
    }

    private List<String> writeArchive(Path directory) {
        List<String> errors = new ArrayList<>();
        // as in the thread of the archive: no user is signed in
        SecurityUtils.setAuthorizationObject();
        try {
            examSummaryPdfApi.writeSummaries(exam, directory, errors, message -> {
            });
        }
        finally {
            SecurityContextHolder.clearContext();
        }
        return errors;
    }
}
