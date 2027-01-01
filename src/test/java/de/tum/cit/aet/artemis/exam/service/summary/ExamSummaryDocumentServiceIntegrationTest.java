package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryFeedbackKind;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryQuizResult;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragAndDropAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DropLocationDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FeedbackSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MultipleChoiceAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ProgrammingSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerSpotDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisTool;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizExerciseTestRepository;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * The assembler decides what the server-rendered exam summary contains. These tests pin the visibility rules and that the numbers are those of the grade summary endpoint.
 */
class ExamSummaryDocumentServiceIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "examsummarydoc";

    private static final String SUBMISSION_TEXT = "Test submission";

    @Autowired
    private ExamSummaryDocumentService assembler;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private CourseTestRepository courseRepository;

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
    private ComplaintUtilService complaintUtilService;

    @Autowired
    private ResultTestRepository resultTestRepository;

    @Autowired
    private ComplaintTestRepository complaintRepository;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ProgrammingExerciseTestCaseTestRepository testCaseRepository;

    @Autowired
    private QuizExerciseTestRepository quizExerciseRepository;

    private User student;

    private User instructor;

    private Exam exam;

    private TextExercise textExercise;

    private long textSubmissionId;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 1);
        student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        textExercise = examUtilService.addEnrolledCourseExamWithReviewDatesExerciseGroupWithOneTextExercise(TEST_PREFIX);
        exam = textExercise.getExerciseGroup().getExam();
        exam.setPublishResultsDate(ZonedDateTime.now().minusMinutes(15));
        exam = examRepository.save(exam);
    }

    private StudentExam createSubmittedStudentExamWithAssessedText() {
        StudentExam studentExam = createStudentExam(true);
        StudentParticipation participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise, student);
        participation = studentParticipationRepository.save(participation);
        Submission submission = ParticipationFactory.generateTextSubmission(SUBMISSION_TEXT, Language.ENGLISH, true);
        submission.setParticipation(participation);
        participation.addSubmission(submission);
        submission = submissionRepository.save(submission);
        textSubmissionId = submission.getId();

        Result result = participationUtilService.generateResultWithScore(submission, instructor, 80.0);
        submission.addResult(result);
        studentParticipationRepository.save(participation);
        submissionRepository.save(submission);
        participationUtilService.addFeedbackToResult(ParticipationFactory.createManualTextFeedback(2.0, null), result);
        return studentExam;
    }

    private StudentExam createStudentExam(boolean submitted) {
        StudentExam studentExam = examUtilService.addStudentExamWithUser(exam, student);
        studentExam.setSubmitted(submitted);
        studentExam.addExercise(textExercise);
        return studentExamRepository.saveWithStartAndHandIn(studentExam);
    }

    private StudentExam reload(StudentExam studentExam) {
        return studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExam.getId());
    }

    private ExamSummaryDocumentDTO assemble(StudentExam studentExam, ExamSummaryViewProfile profile) {
        return assembler.assemble(reload(studentExam), profile, Locale.ENGLISH, ZoneId.of("Europe/Berlin"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_publishedResults_containsTheNumbersOfTheGradeSummary() throws Exception {
        exam.getCourse().setAccuracyOfScores(3);
        courseRepository.save(exam.getCourse());
        StudentExam studentExam = createSubmittedStudentExamWithAssessedText();
        var gradeSummary = request.get("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary",
                HttpStatus.OK, StudentExamWithGradeDTO.class);

        var document = assemble(studentExam, ExamSummaryViewProfile.STUDENT);

        assertThat(document.exam().accuracyOfScores()).isEqualTo(3);
        assertThat(document.notices()).isEmpty();
        assertThat(document.student().login()).isEqualTo(student.getLogin());
        assertThat(document.student().submitted()).isTrue();
        assertThat(document.exam().title()).isEqualTo(exam.getTitle());
        assertThat(exam.getCourseName()).as("the exam has no course name of its own").isNull();
        assertThat(document.exam().courseTitle()).isEqualTo(exam.getCourse().getTitle());
        var result = document.result();
        assertThat(result).isNotNull();
        assertThat(result.maxPoints()).isEqualTo(gradeSummary.maxPoints());
        assertThat(result.achievedPoints()).isEqualTo(gradeSummary.studentResult().overallPointsAchieved());
        assertThat(result.grade()).isEqualTo(gradeSummary.studentResult().overallGrade());
        assertThat(result.exercises()).hasSize(1);
        assertThat(result.exercises().getFirst().achievedPoints()).isEqualTo(gradeSummary.achievedPointsPerExercise().get(textExercise.getId()));

        assertThat(document.exercises()).hasSize(1);
        var exercise = document.exercises().getFirst();
        assertThat(exercise.position()).isEqualTo(1);
        assertThat(exercise.notSubmitted()).isFalse();
        assertThat(exercise.achievedPoints()).isEqualTo(result.exercises().getFirst().achievedPoints());
        assertThat(exercise.resultCompletedAt()).isNotNull();
        assertThat(exercise.feedback()).hasSize(1);
        assertThat(exercise.feedback().getFirst().credits()).isEqualTo(2.0);
        assertThat(exercise.submission()).isEqualTo(new TextSubmissionDetailsDTO(SUBMISSION_TEXT, "ENGLISH", 2, SUBMISSION_TEXT.length(), List.of(), null));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_anAnsweredComplaint_containsTheComplaintAndTheResponse() {
        StudentExam studentExam = createSubmittedStudentExamWithAssessedText();
        Result result = resultTestRepository.findDistinctBySubmissionId(textSubmissionId).orElseThrow();
        complaintUtilService.generateComplaintAndResponses(TEST_PREFIX, 0, 1, 1, false, result, instructor);

        var complaint = assemble(studentExam, ExamSummaryViewProfile.STUDENT).exercises().getFirst().complaint();

        assertThat(complaint).isNotNull();
        assertThat(complaint.type()).isEqualTo(ComplaintType.MORE_FEEDBACK);
        assertThat(complaint.accepted()).isTrue();
        assertThat(complaint.responseText()).isEqualTo("SomeMoreFeedback");
        assertThat(complaint.respondedAt()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_aComplaintWithoutResponse_isPendingAndTheDocumentChanges() {
        StudentExam studentExam = createSubmittedStudentExamWithAssessedText();
        String before = assembler.contentHash(assemble(studentExam, ExamSummaryViewProfile.STUDENT));
        Result result = resultTestRepository.findDistinctBySubmissionId(textSubmissionId).orElseThrow();
        complaintRepository.save(new Complaint().result(result).complaintType(ComplaintType.COMPLAINT).complaintText("Please check again"));

        var document = assemble(studentExam, ExamSummaryViewProfile.STUDENT);

        var complaint = document.exercises().getFirst().complaint();
        assertThat(complaint).isNotNull();
        assertThat(complaint.type()).isEqualTo(ComplaintType.COMPLAINT);
        assertThat(complaint.text()).isEqualTo("Please check again");
        assertThat(complaint.accepted()).isNull();
        assertThat(complaint.responseText()).isNull();
        assertThat(assembler.contentHash(document)).isNotEqualTo(before);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_withoutComplaint_hasNone() {
        StudentExam studentExam = createSubmittedStudentExamWithAssessedText();

        assertThat(assemble(studentExam, ExamSummaryViewProfile.STUDENT).exercises().getFirst().complaint()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_unpublishedResultsForStudent_containsNoScoresAndNoFeedback() {
        StudentExam studentExam = createSubmittedStudentExamWithAssessedText();
        exam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam);

        var document = assemble(studentExam, ExamSummaryViewProfile.STUDENT);

        assertThat(document.notices()).containsExactly(ExamSummaryNotice.RESULTS_NOT_PUBLISHED);
        assertThat(document.result()).isNull();
        var exercise = document.exercises().getFirst();
        assertThat(exercise.achievedPoints()).isNull();
        assertThat(exercise.percentage()).isNull();
        assertThat(exercise.resultCompletedAt()).isNull();
        assertThat(exercise.feedback()).isEmpty();
        // the answer of the student is part of the record regardless of the results
        assertThat(exercise.submission()).isInstanceOf(TextSubmissionDetailsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "INSTRUCTOR")
    void assemble_unpublishedResultsForInstructor_containsResultsAndIsMarkedAsInstructorCopy() {
        StudentExam studentExam = createSubmittedStudentExamWithAssessedText();
        exam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam);

        var document = assemble(studentExam, ExamSummaryViewProfile.INSTRUCTOR);

        assertThat(document.meta().viewProfile()).isEqualTo(ExamSummaryViewProfile.INSTRUCTOR);
        assertThat(document.notices()).containsExactly(ExamSummaryNotice.INSTRUCTOR_COPY);
        assertThat(document.result()).isNotNull();
        var exercise = document.exercises().getFirst();
        assertThat(exercise.achievedPoints()).isNotNull();
        assertThat(exercise.feedback()).hasSize(1);
    }

    /** Whether each part of the answer counts as correct: an option if it was selected exactly when it is correct. */
    private static List<Boolean> verdicts(QuizAnswerDTO answer) {
        return switch (answer) {
            case MultipleChoiceAnswerDTO choice ->
                choice.options().stream().map(option -> option.correct() == null ? null : Boolean.valueOf(option.correct() == option.selected())).toList();
            case ShortAnswerAnswerDTO shortAnswer -> shortAnswer.spots().stream().map(ShortAnswerSpotDTO::correct).toList();
            case DragAndDropAnswerDTO dragAndDrop -> dragAndDrop.dropLocations().stream().map(DropLocationDTO::correct).toList();
        };
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_publishedQuizWithNoCompletedResult_keepsAnswersWithoutJudgingThem() {
        var studentExam = createStudentExamWithQuizAnswers(false);

        var document = assemble(studentExam, ExamSummaryViewProfile.STUDENT);
        var quiz = (QuizSubmissionDetailsDTO) document.exercises().getFirst().submission();

        assertThat(document.result()).isNotNull();
        assertThat(quiz.resultState()).isEqualTo(ExamSummaryQuizResult.MISSING);
        assertThat(quiz.answers()).hasSize(3).allSatisfy(answer -> assertThat(verdicts(answer)).isNotEmpty().containsOnlyNulls());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_publishedQuizWithCompletedResult_showsTheEvaluation() {
        var studentExam = createStudentExamWithQuizAnswers(true);

        var quiz = (QuizSubmissionDetailsDTO) assemble(studentExam, ExamSummaryViewProfile.STUDENT).exercises().getFirst().submission();

        assertThat(quiz.resultState()).isEqualTo(ExamSummaryQuizResult.VISIBLE);
        assertThat(quiz.answers()).hasSize(3).allSatisfy(answer -> assertThat(verdicts(answer)).isNotEmpty().containsOnly(true));
    }

    private StudentExam createStudentExamWithQuizAnswers(boolean assessed) {
        QuizExercise quiz = quizExerciseRepository.save(QuizExerciseFactory.createQuizForExam(textExercise.getExerciseGroup()));
        StudentExam studentExam = createStudentExam(true);
        studentExam.setExercises(new ArrayList<>(List.of(quiz)));
        studentExamRepository.save(studentExam);
        var submission = new QuizSubmission();
        submission.setSubmitted(true);
        submission.setSubmissionDate(ZonedDateTime.now().minusHours(1));
        quiz.getQuizQuestions().forEach(question -> submission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(question, true)));
        // Even a submission that carries correctness flags may have no completed result.
        submission.getSubmittedAnswers().stream().filter(ShortAnswerSubmittedAnswer.class::isInstance).map(ShortAnswerSubmittedAnswer.class::cast)
                .forEach(answer -> answer.getSubmittedTexts().forEach(text -> text.setIsCorrect(true)));
        participationUtilService.addSubmission(quiz, submission, student.getLogin());
        if (assessed) {
            var result = participationUtilService.generateResultWithScore(submission, instructor, 100.0);
            resultTestRepository.save(result);
        }
        return studentExam;
    }

    /** The questions reach a student without solutions before the results are published. An instructor copy made of them would call every correct answer wrong. */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "INSTRUCTOR")
    void assemble_correctQuizAnswersBeforePublication_areCorrectForInstructorsAndNotJudgedForStudents() {
        exam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam);
        var studentExam = createStudentExamWithQuizAnswers(false);

        var forInstructor = (QuizSubmissionDetailsDTO) assemble(studentExam, ExamSummaryViewProfile.INSTRUCTOR).exercises().getFirst().submission();
        var forStudent = (QuizSubmissionDetailsDTO) assemble(studentExam, ExamSummaryViewProfile.STUDENT).exercises().getFirst().submission();

        assertThat(forInstructor.resultState()).isEqualTo(ExamSummaryQuizResult.VISIBLE);
        assertThat(forStudent.resultState()).isEqualTo(ExamSummaryQuizResult.HIDDEN);
        assertThat(forInstructor.answers()).hasSize(3).allSatisfy(answer -> assertThat(verdicts(answer)).isNotEmpty().containsOnly(true));
        assertThat(forStudent.answers()).hasSize(3).allSatisfy(answer -> assertThat(verdicts(answer)).isNotEmpty().containsOnlyNulls());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "INSTRUCTOR")
    void assemble_unsubmittedStudentExamForInstructor_marksTheExerciseAsNotSubmitted() {
        StudentExam studentExam = createStudentExam(false);

        var document = assemble(studentExam, ExamSummaryViewProfile.INSTRUCTOR);

        assertThat(document.notices()).contains(ExamSummaryNotice.UNSUBMITTED);
        assertThat(document.student().submitted()).isFalse();
        var exercise = document.exercises().getFirst();
        assertThat(exercise.notSubmitted()).isTrue();
        assertThat(exercise.submission()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void contentHash_sameStateAssembledTwice_isEqualAndChangesWithTheSubmission() {
        StudentExam studentExam = createSubmittedStudentExamWithAssessedText();

        var first = assemble(studentExam, ExamSummaryViewProfile.STUDENT);
        var second = assemble(studentExam, ExamSummaryViewProfile.STUDENT);

        assertThat(assembler.contentHash(first)).isEqualTo(assembler.contentHash(second));

        TextSubmission submission = (TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow();
        submission.setText(SUBMISSION_TEXT + " changed");
        submissionRepository.save(submission);

        var changed = assemble(studentExam, ExamSummaryViewProfile.STUDENT);
        assertThat(changed.exercises().getFirst().submission())
                .isEqualTo(new TextSubmissionDetailsDTO(SUBMISSION_TEXT + " changed", "ENGLISH", 3, SUBMISSION_TEXT.length() + 8, List.of(), null));
        assertThat(assembler.contentHash(changed)).isNotEqualTo(assembler.contentHash(first));
    }

    /** The automatic feedback is stored in tables of its own, so a document that reads only the feedback of the result prints a programming exercise without any test. */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void assemble_programmingExercise_containsTestsAndCodeIssuesWithTheirFullMessages() {
        ProgrammingExercise exercise = createProgrammingExercise();
        StudentExam studentExam = createStudentExam(true);
        studentExam.setExercises(new ArrayList<>(List.of(exercise)));
        studentExamRepository.save(studentExam);
        var submission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(exercise, ParticipationFactory.generateProgrammingSubmission(true),
                student.getLogin(), instructor.getLogin(), AssessmentType.AUTOMATIC, true);
        Result result = submission.getLatestResult();
        var tests = testCaseRepository.findByExerciseId(exercise.getId()).stream().sorted(Comparator.comparing(ProgrammingExerciseTestCase::getTestName)).toList();
        var visibleTests = tests.stream().filter(test -> test.getVisibility() == Visibility.ALWAYS).toList();
        var hiddenTest = tests.getFirst();
        hiddenTest.setVisibility(Visibility.NEVER);
        testCaseRepository.save(hiddenTest);
        String longMessage = "expected a sorted array ".repeat(100).strip();
        participationUtilService.addTestCaseFeedbackToResult(result, visibleTests.getLast(), false, longMessage);
        participationUtilService.addTestCaseFeedbackToResult(result, hiddenTest, false, "a hidden test");
        participationUtilService.addScaFeedbackToResult(result, StaticCodeAnalysisTool.SPOTBUGS, "Bad Practice", "BAD_PRACTICE", "exposes its state");

        result.setTestCaseCount(2);
        result.setPassedTestCaseCount(0);
        resultTestRepository.save(result);

        var studentExercise = assemble(studentExam, ExamSummaryViewProfile.STUDENT).exercises().getFirst();
        var instructorExercise = assemble(studentExam, ExamSummaryViewProfile.INSTRUCTOR).exercises().getFirst();
        var forStudent = studentExercise.feedback();
        var forInstructor = instructorExercise.feedback();

        assertThat(((ProgrammingSubmissionDetailsDTO) studentExercise.submission()).testCaseCount()).as("the number of tests does not reveal the hidden test").isEqualTo(1);
        assertThat(((ProgrammingSubmissionDetailsDTO) instructorExercise.submission()).testCaseCount()).isEqualTo(2);

        assertThat(forStudent).extracting(FeedbackSummaryDTO::kind).containsExactly(ExamSummaryFeedbackKind.TEST, ExamSummaryFeedbackKind.CODE_ISSUE);
        assertThat(forStudent.getFirst().detailText()).isEqualTo(longMessage);
        assertThat(forStudent.getFirst().testCaseId()).isEqualTo(visibleTests.getLast().getId());
        assertThat(forStudent.getFirst().text()).as("the exercise does not show the names of the tests").isNull();
        assertThat(forStudent.getLast().detailText()).isEqualTo("exposes its state");
        assertThat(forInstructor).extracting(FeedbackSummaryDTO::detailText).contains("a hidden test");
        assertThat(forInstructor).filteredOn(item -> item.kind() == ExamSummaryFeedbackKind.TEST).extracting(FeedbackSummaryDTO::text).doesNotContainNull();
    }

    private ProgrammingExercise createProgrammingExercise() {
        ProgrammingExercise exercise = programmingExerciseUtilService.addProgrammingExerciseToExam(examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(exam.getId()),
                0);
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(exercise);
        return exercise;
    }
}
