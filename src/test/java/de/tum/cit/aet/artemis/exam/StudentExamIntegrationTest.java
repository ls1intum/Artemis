package de.tum.cit.aet.artemis.exam;

import static de.tum.cit.aet.artemis.core.util.OpenApiSpecification.assertValid;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topic;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.CONDUCTION_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.LIVE_EVENTS_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.QUIZ_QUESTION_WITHOUT_SOLUTION;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.QUIZ_QUESTION_WITH_SOLUTION;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.SUBMIT_REQUEST;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.SUMMARY_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.answerOptionId;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.dragItemId;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.dropItem;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.dropLocationId;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.fillSpot;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.firstExercise;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.firstQuizQuestion;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.openOwnStudentExam;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.participation;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.quizQuestions;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.selectOptions;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.spotId;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.submission;
import static de.tum.cit.aet.artemis.exam.util.StudentExamTestUtil.submittedAnswer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.function.ThrowingConsumer;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.BonusStrategy;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradeType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.BonusRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.util.BonusFactory;
import de.tum.cit.aet.artemis.assessment.util.GradingScaleUtilService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.domain.event.ExamLiveEvent;
import de.tum.cit.aet.artemis.exam.dto.CreateTestRunDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamChecklistDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamExerciseStartPreparationStatusDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUpdateDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseRowDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.ProgrammingExerciseForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.ProgrammingParticipationFieldsForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.StudentExamForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.StudentParticipationForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.SubmissionForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamAttendanceCheckEventDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamLiveEventBaseDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamWideAnnouncementEventDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.WorkingTimeUpdateEventDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.FileUploadExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.ModelingExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.ProgrammingExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.QuizExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.SubmitExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.SubmitStudentExamDTO;
import de.tum.cit.aet.artemis.exam.dto.submit.TextExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.ExamForSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.StudentExamForSummaryDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamLiveEventHistoryRow;
import de.tum.cit.aet.artemis.exam.repository.ExamSessionRepository;
import de.tum.cit.aet.artemis.exam.service.ExamLiveEventsService;
import de.tum.cit.aet.artemis.exam.service.ExamQuizService;
import de.tum.cit.aet.artemis.exam.service.ExamService;
import de.tum.cit.aet.artemis.exam.service.StudentExamLiveEventService;
import de.tum.cit.aet.artemis.exam.service.StudentExamService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamLiveEventTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamUserTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamPrepareExercisesTestUtil;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exam.util.SubmitStudentExamRequests;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionVersion;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResponseDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionVersionRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationDeletionService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadSubmissionDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadSubmissionInputDTO;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.dto.ModelingSubmissionRequestDTO;
import de.tum.cit.aet.artemis.modeling.dto.ModelingSubmissionResponseDTO;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismCaseTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPenaltyPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingSubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseTestService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.dto.question.DragAndDropQuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.MultipleChoiceQuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.ShortAnswerQuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.DragAndDropSubmittedAnswerAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.DragAndDropSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedAnswerAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizSubmissionTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationJenkinsLocalVCTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionRequestDTO;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

class StudentExamIntegrationTest extends AbstractSpringIntegrationJenkinsLocalVCTest {

    private static final Logger log = LoggerFactory.getLogger(StudentExamIntegrationTest.class);

    private static final String TEST_PREFIX = "studexam";

    private static final String OTHER_STUDENT = TEST_PREFIX + "other" + "student42";

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private ProgrammingExerciseTestService programmingExerciseTestService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ExamUserTestRepository examUserRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private StudentExamService studentExamService;

    @Autowired
    private ExamSessionRepository examSessionRepository;

    @Autowired
    private TokenProvider tokenProvider;

    @Autowired
    private ProgrammingSubmissionTestRepository programmingSubmissionRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private SubmissionVersionRepository submissionVersionRepository;

    @Autowired
    private ExamLiveEventsService examLiveEventsService;

    @Autowired
    private ExamLiveEventTestRepository examLiveEventRepository;

    @Autowired
    private ExamQuizService examQuizService;

    @Autowired
    private QuizSubmissionTestRepository quizSubmissionTestRepository;

    @Autowired
    private ParticipationDeletionService participationDeletionService;

    @Autowired
    private SubmissionService submissionService;

    @Autowired
    private GradingScaleRepository gradingScaleRepository;

    @Autowired
    private BonusRepository bonusRepository;

    @Autowired
    private PlagiarismCaseTestRepository plagiarismCaseRepository;

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private TempFileUtilService tempFileUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private GradingScaleUtilService gradingScaleUtilService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private User student1;

    private Course course1;

    private Course course2;

    private Exam exam1;

    private Exam exam2;

    private Exam practiceExam1;

    private Exam practiceExam2;

    private Exam testRunExam;

    private StudentExam studentExam1;

    private StudentExam studentExamForPracticeExam1;

    private StudentExam studentExamForPracticeExam2;

    private final List<LocalVCTestRepository> studentRepos = new ArrayList<>();

    private final Map<Long, String> programmingInitialCommitHashes = new HashMap<>();

    private final Map<Long, String> programmingUpdatedCommitHashes = new HashMap<>();

    private static final int NUMBER_OF_STUDENTS = 2;

    private static final boolean IS_TEST_RUN = false;

    @BeforeEach
    void initTestCase() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, 1, 0, 2);

        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        User student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam1 = examUtilService.addActiveExamWithRegisteredUser(course1, student2);
        exam1 = examRepository.save(exam1);

        studentExam1 = examUtilService.addStudentExam(exam1);
        studentExam1.setWorkingTime(7200);
        studentExam1.setUser(student1);
        studentExamRepository.save(studentExam1);

        userUtilService.createAndSaveUser(OTHER_STUDENT);
        studentRepos.clear();
        programmingInitialCommitHashes.clear();
        programmingUpdatedCommitHashes.clear();
        // TODO: all parts using programmingExerciseTestService should also be provided for LocalVC+Jenkins
        programmingExerciseTestService.connect(this, versionControlService);
        jenkinsRequestMockProvider.enableMockingOfRequests();
    }

    // The exams below are created by the tests that need them. Storing their exercises takes longer than most tests of this class.

    private void createExam2() {
        exam2 = examUtilService.addExam(course1);
        exam2.setTitle("Real exam 2");  // Change the name to avoid confusion with 'exam1'
        exam2 = examRepository.save(exam2);
        exam2 = examUtilService.addTextModelingProgrammingExercisesToExam(exam2, true, false);
        examUtilService.addStudentExam(exam2);
    }

    private void createActivePracticeExam() {
        practiceExam1 = examUtilService.addActivePracticeExamWithRegisteredUserWithoutStudentExam(course1, student1);
        studentExamForPracticeExam1 = examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);
    }

    private void createFinishedPracticeExam() {
        practiceExam2 = examUtilService.addPracticeExamWithRegisteredUser(course1, student1);
        practiceExam2.setVisibleDate(ZonedDateTime.now().minusHours(3));
        practiceExam2.setStartDate(ZonedDateTime.now().minusHours(2));
        practiceExam2.setEndDate(ZonedDateTime.now().minusHours(1));
        practiceExam2 = examRepository.save(practiceExam2);
        practiceExam2 = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam2, false, true);
        studentExamForPracticeExam2 = examUtilService.addStudentExamForPracticeExam(practiceExam2, student1);
        studentExamForPracticeExam2.setSubmitted(true);
        studentExamForPracticeExam2.setSubmissionDate(ZonedDateTime.now().minusMinutes(65));
        studentExamRepository.saveWithStartAndHandIn(studentExamForPracticeExam2);
    }

    @AfterEach
    void tearDown() throws Exception {
        programmingExerciseTestService.tearDown();
        jenkinsRequestMockProvider.reset();
        RepositoryExportTestUtil.cleanupTrackedRepositories();

        for (var repo : studentRepos) {
            repo.deleteWorkingCopy();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ownerSummaryKeepsNestedStudentProjectionAfterPromotion() throws Exception {
        StudentExam attempt = createStudentExamWithResultsAndAssessments(true, 1);
        Exam exam = attempt.getExam();
        exam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam);
        userUtilService.enrollUserInCourse(attempt.getUser(), exam.getCourse(), CourseRole.INSTRUCTOR);
        userUtilService.changeUser(attempt.getUser().getLogin());
        String path = "/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/student-exams/" + attempt.getId();
        StudentExamForSummaryDTO summary = request.get(path + "/summary", HttpStatus.OK, StudentExamForSummaryDTO.class);
        assertThat(submission(firstExercise(summary.exercises(), ExerciseType.TEXT)).base().results()).isNullOrEmpty();
        JsonNode summaryWire = request.get(path + "/summary", HttpStatus.OK, JsonNode.class);
        assertExerciseWireMasksQuizSolutions(summaryWire.get("exercises"), "instructor choosing owner summary");
        request.get(path + "/grade-summary", HttpStatus.FORBIDDEN, StudentExamWithGradeDTO.class);
    }

    @Test
    void instructorOwnerConductionUsesCurrentMembershipWithSameJwt() throws Exception {
        var owner = student1;
        String token = tokenProvider.createToken(new UsernamePasswordAuthenticationToken(owner.getLogin(), "password", List.of(new SimpleGrantedAuthority("ROLE_USER"))), false);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        String path = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/conduction/for-instructor";
        TestSecurityContextHolder.clearContext();
        request.postWithResponseBody(path, null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN, headers);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isZero();
        userUtilService.enrollUserInCourse(owner, course1, CourseRole.INSTRUCTOR);
        TestSecurityContextHolder.clearContext();
        request.postWithResponseBody(path, null, StudentExamForConductionDTO.class, HttpStatus.OK, headers);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isOne();
        userUtilService.unenrollUserFromCourseByRole(owner, course1, CourseRole.INSTRUCTOR);
        TestSecurityContextHolder.clearContext();
        request.postWithResponseBody(path, null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN, headers);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isOne();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorRealConductionRetainsEarlyWindowAndBindsAllIdsWithoutSideEffects() throws Exception {
        createExam2();
        studentExam1.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        studentExamRepository.save(studentExam1);
        exam1.setStartDate(ZonedDateTime.now().plusHours(2));
        exam1.setEndDate(ZonedDateTime.now().plusHours(4));
        examRepository.save(exam1);
        String base = "/api/exam/courses/" + course1.getId() + "/exams/";
        String attempt = "/student-exams/" + studentExam1.getId();
        request.postWithResponseBody(base + exam1.getId() + attempt + "/conduction/for-instructor", null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
        request.postWithResponseBody(base + exam1.getId() + "/test-runs/" + studentExam1.getId() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
        request.postWithResponseBody(base + exam2.getId() + attempt + "/conduction/for-instructor", null, StudentExamForConductionDTO.class, HttpStatus.CONFLICT);
        Course otherCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        request.postWithResponseBody("/api/exam/courses/" + otherCourse.getId() + "/exams/" + exam1.getId() + attempt + "/conduction/for-instructor", null,
                StudentExamForConductionDTO.class, HttpStatus.CONFLICT);
        assertThat(studentExamRepository.findByIdElseThrow(studentExam1.getId()).isStarted()).isNotEqualTo(true);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void ownerSummaryAndGradeBindAttemptToExamBeforeReading() throws Exception {
        createExam2();
        studentExam1.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        String path = "/api/exam/courses/" + course1.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam1.getId();
        request.get(path + "/summary", HttpStatus.CONFLICT, StudentExamForSummaryDTO.class);
        request.get(path + "/grade-summary", HttpStatus.CONFLICT, StudentExamWithGradeDTO.class);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ownerStudentReadsDoNotBypassPublicationForInstructor() throws Exception {
        studentExam1.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        studentExam1.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        exam1.setExamSummaryPublicationDate(ZonedDateTime.now().plusDays(1));
        exam1.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam1);
        String path = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId();
        long sessions = examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId());
        request.postWithResponseBody(path + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
        request.get(path + "/summary", HttpStatus.FORBIDDEN, StudentExamForSummaryDTO.class);
        request.get(path + "/grade-summary", HttpStatus.FORBIDDEN, StudentExamWithGradeDTO.class);
        request.get(path, HttpStatus.OK, StudentExamWithGradeDTO.class);
        assertThat(studentExamRepository.findByIdElseThrow(studentExam1.getId()).isStarted()).isNotEqualTo(true);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isEqualTo(sessions);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void contentOfAnAttemptWhoseTimeIsOverIsWithheldUntilTheSummaryIsPublished() throws Exception {
        var start = ZonedDateTime.now().minusHours(3).withNano(0);
        exam1.setVisibleDate(start.minusMinutes(10));
        exam1.setStartDate(start);
        exam1.setEndDate(start.plusHours(1));
        exam1.setPublishResultsDate(null);
        exam1.setExamSummaryPublicationDate(ZonedDateTime.now().plusDays(1));
        exam1 = examRepository.save(exam1);
        studentExam1.setWorkingTime(3600);
        studentExam1.setSubmitted(false);
        studentExam1 = studentExamRepository.saveWithStartAndHandIn(studentExam1);
        examLiveEventsService.createAndDistributeExamAnnouncementEvent(exam1, "An announcement");
        String path = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/";

        // never started and never handed in: the attempt is not started after its end, and its events are not listed
        request.postWithResponseBody(path + studentExam1.getId() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
        assertThat(studentExamRepository.findByIdElseThrow(studentExam1.getId()).isStarted()).isNotEqualTo(true);
        request.performMvcRequest(get(path + "live-events")).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

        // during the working time the same attempt is served
        studentExam1.setWorkingTime(4 * 3600);
        studentExam1 = studentExamRepository.save(studentExam1);
        request.performMvcRequest(get(path + "live-events")).andExpect(status().isOk()).andExpect(jsonPath("$[0].text").value("An announcement"));
        request.postWithResponseBody(path + studentExam1.getId() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateWorkingTime_failsIfIndividualEndPassesExampleSolutionPublicationDate() throws Exception {
        exam1.setVisibleDate(exam1.getStartDate().minusMinutes(30));
        exam1.setPublishResultsDate(null);
        exam1.setExampleSolutionPublicationDate(exam1.getStartDate().plusHours(3));
        exam1 = examRepository.save(exam1);
        int originalWorkingTime = studentExam1.getWorkingTime();
        String workingTimeUrl = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time";

        request.performMvcRequest(patch(workingTimeUrl).contentType(MediaType.APPLICATION_JSON).content(String.valueOf(3 * 3600 + 60))).andExpect(status().isBadRequest())
                .andExpect(header().string("X-artemisApp-error", "error.exampleSolutionPublicationDateConflict"));
        assertThat(studentExamRepository.findById(studentExam1.getId()).orElseThrow().getWorkingTime()).isEqualTo(originalWorkingTime);

        // an extension that ends with the publication of the example solutions is allowed
        StudentExamDTO result = request.patchWithResponseBody(workingTimeUrl, 3 * 3600, StudentExamDTO.class, HttpStatus.OK);
        assertThat(result.workingTime()).isEqualTo(3 * 3600);

        // with the extension in place, the date can no longer be moved in front of the end of this student, although it is still after the end of the exam
        Exam examWithExtension = examRepository.findByIdElseThrow(exam1.getId());
        examWithExtension.setExampleSolutionPublicationDate(examWithExtension.getStartDate().plusHours(3).minusMinutes(1));
        assertThat(examWithExtension.getExampleSolutionPublicationDate()).isAfter(examWithExtension.getEndDate());
        request.performMvcRequest(put("/api/exam/courses/" + course1.getId() + "/exams").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(ExamUpdateDTO.of(examWithExtension)))).andExpect(status().isBadRequest())
                .andExpect(header().string("X-artemisApp-error", "error.exampleSolutionPublicationDateBeforeIndividualEnd"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void pastExamWhoseExtensionReachedPastTheExampleSolutionsStaysEditable() throws Exception {
        // an older exam: an individual extension ended after the example solutions were published
        var start = ZonedDateTime.now().minusDays(2).withNano(0);
        exam1.setVisibleDate(start.minusMinutes(30));
        exam1.setStartDate(start);
        exam1.setEndDate(start.plusHours(2));
        exam1.setPublishResultsDate(null);
        exam1.setExampleSolutionPublicationDate(start.plusHours(2));
        exam1 = examRepository.save(exam1);
        studentExam1.setWorkingTime(3 * 3600);
        studentExamRepository.save(studentExam1);
        String examsUrl = "/api/exam/courses/" + course1.getId() + "/exams";

        Exam edited = examRepository.findByIdElseThrow(exam1.getId());
        edited.setTitle("Edited after the exam");
        request.put(examsUrl, ExamUpdateDTO.of(edited), HttpStatus.OK);
        assertThat(examRepository.findByIdElseThrow(exam1.getId()).getTitle()).isEqualTo("Edited after the exam");

        // moving the date is still checked
        edited.setExampleSolutionPublicationDate(start.plusHours(2).plusMinutes(1));
        request.performMvcRequest(put(examsUrl).contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(ExamUpdateDTO.of(edited))))
                .andExpect(status().isBadRequest()).andExpect(header().string("X-artemisApp-error", "error.exampleSolutionPublicationDateBeforeIndividualEnd"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void problemStatementUpdateReachesOnlyAttemptsThatStillReceiveContent() throws Exception {
        createExam2();
        var start = ZonedDateTime.now().minusHours(1).withNano(0);
        Exercise exercise = exam2.getExerciseGroups().getFirst().getExercises().iterator().next();
        exam2.setVisibleDate(start.minusMinutes(30));
        exam2.setStartDate(start);
        exam2.setEndDate(start.plusHours(2));
        exam2.setPublishResultsDate(null);
        exam2.setExamSummaryPublicationDate(start.plusDays(1));
        exam2 = examRepository.save(exam2);
        StudentExam writing = examUtilService.addStudentExamWithUser(exam2, TEST_PREFIX + "student1");
        StudentExam handedIn = examUtilService.addStudentExamWithUser(exam2, TEST_PREFIX + "student2");
        for (StudentExam attempt : List.of(writing, handedIn)) {
            attempt.setWorkingTime(2 * 3600);
            attempt.setExercises(new ArrayList<>(List.of(exercise)));
        }
        handedIn.setSubmitted(true);
        List.of(writing, handedIn).forEach(studentExamRepository::saveWithStartAndHandIn);

        examLiveEventsService.createAndSendProblemStatementUpdateEvent(exercise, "A correction");

        // the history lists an attempt without events as one row without an event
        assertThat(examLiveEventRepository.findHistoryWithTiming(writing.getId())).filteredOn(row -> row.event() != null).hasSize(1);
        assertThat(examLiveEventRepository.findHistoryWithTiming(handedIn.getId())).filteredOn(row -> row.event() != null).isEmpty();

        String liveEvents = request
                .performMvcRequest(
                        get("/api/exam/courses/" + course1.getId() + "/exams/" + exam2.getId() + "/student-exams/live-events").param("studentExamId", writing.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].eventType").value("problemStatementUpdate")).andReturn().getResponse().getContentAsString();
        assertValid(LIVE_EVENTS_RESPONSE, request.getObjectMapper().readTree(liveEvents));

        // every kind of event is read with exactly the values that were sent
        examLiveEventsService.createAndSendWorkingTimeUpdateEvent(writing, 3 * 3600, 2 * 3600, true);
        examLiveEventsService.createAndSendExamAttendanceCheckEvent(writing, "Attendance check");
        assertThat(examLiveEventRepository.findHistoryWithTiming(writing.getId())).extracting(ExamLiveEventHistoryRow::event).hasSize(3)
                .containsExactlyElementsOf(examLiveEventRepository.findAllByStudentExamId(writing.getId()).stream().map(ExamLiveEvent::asDTO).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorOwnerConductionRetainsStartAndSessionEffects() throws Exception {
        studentExam1.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        studentExam1.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        exam1.setExamSummaryPublicationDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam1);
        String path = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId();
        long sessions = examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId());
        request.postWithResponseBody(path + "/conduction/for-instructor", null, StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(studentExamRepository.findByIdElseThrow(studentExam1.getId()).isStarted()).isTrue();
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isEqualTo(sessions + 1);
        userUtilService.changeUser(TEST_PREFIX + "instructor2");
        request.postWithResponseBody(path + "/conduction/for-instructor", null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(studentExam1.getId())).isEqualTo(sessions + 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void gradeSummaryCannotSelectAnotherOwnerEvenForInstructor() throws Exception {
        studentExam1.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        exam1.setPublishResultsDate(ZonedDateTime.now().minusDays(1));
        examRepository.save(exam1);
        String path = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId();
        request.get(path + "/grade-summary?userId=" + student1.getId(), HttpStatus.FORBIDDEN, StudentExamWithGradeDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindOne() {
        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> studentExamRepository.findByIdElseThrow(Long.MAX_VALUE));
        assertThat(studentExamRepository.findByIdElseThrow(studentExam1.getId())).isEqualTo(studentExam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindOneWithExercisesByUserIdAndExamId() {
        var studentExam = studentExamRepository.findWithExercisesByUserIdAndExamId(Long.MAX_VALUE, exam1.getId(), IS_TEST_RUN);
        assertThat(studentExam).isEmpty();
        studentExam = studentExamRepository.findWithExercisesByUserIdAndExamId(student1.getId(), exam1.getId(), IS_TEST_RUN);
        assertThat(studentExam).contains(studentExam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindAllDistinctWorkingTimesByExamId() {
        assertThat(studentExamRepository.findAllDistinctWorkingTimesByExamId(Long.MAX_VALUE)).isEqualTo(Set.of());
        assertThat(studentExamRepository.findAllDistinctWorkingTimesByExamId(exam1.getId())).isEqualTo(Set.of(studentExam1.getWorkingTime()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindMaxWorkingTimeById() {
        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> studentExamRepository.findMaxWorkingTimeByExamIdElseThrow(Long.MAX_VALUE));

        assertThat(studentExamRepository.findMaxWorkingTimeByExamIdElseThrow(exam1.getId())).isEqualTo(studentExam1.getWorkingTime());
    }

    private void deleteExamWithInstructor(Exam exam) throws Exception {
        // change back to instructor user
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // Clean up to prevent exceptions during reset database
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAll_asStudent() throws Exception {
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testAll_asTutor() throws Exception {
        this.testAllPreAuthorize();
    }

    private void testAllPreAuthorize() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId(), HttpStatus.FORBIDDEN,
                StudentExamWithGradeDTO.class);
        request.getList("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams", HttpStatus.FORBIDDEN, StudentExamDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExam_asInstructor() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId(), HttpStatus.OK, StudentExamWithGradeDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExamsForExam_asInstructor() throws Exception {
        var summaries = assertThatDb(() -> studentExamRepository.findStudentExamSummariesByExamId(exam1.getId())).hasBeenCalledTimes(1);
        assertThat(summaries).filteredOn(dto -> dto.id() == studentExam1.getId()).singleElement().satisfies(dto -> {
            assertThat(dto.workingTime()).isEqualTo(studentExam1.getWorkingTime());
            assertThat(dto.testRun()).isFalse();
        });
        List<StudentExamDTO> studentExams = assertThatDb(
                () -> request.getList("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams", HttpStatus.OK, StudentExamDTO.class))
                .hasBeenCalledAtMostTimes(8);
        assertThat(studentExams).hasSize(2);
        assertThat(studentExams).allSatisfy(dto -> {
            assertThat(dto.exam()).isNull();
            assertThat(dto.user()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExamForExam_withProgrammingExerciseWithActiveSubmissionPolicy_asInstructor() throws Exception {
        createExam2();

        // set up a programming exercise with a submission policy
        SubmissionPolicy submissionPolicy = new LockRepositoryPolicy();
        submissionPolicy.setSubmissionLimit(5);
        submissionPolicy.setActive(true);
        var programmingExercise = ExerciseUtilService.getFirstExerciseWithType(exam2, ProgrammingExercise.class);
        programmingExerciseUtilService.addSubmissionPolicyToExercise(submissionPolicy, programmingExercise);
        StudentExam studentExam = examUtilService.addStudentExamWithUser(exam2, student1);
        examUtilService.addExerciseToStudentExam(studentExam, programmingExercise);

        var response = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId(), HttpStatus.OK,
                StudentExamWithGradeDTO.class);

        assertThat(response.studentExam().exercises()).singleElement().satisfies(exercise -> {
            assertThat(exercise.programmingExercise().submissionPolicy()).isNotNull();
            assertThat(exercise.programmingExercise().submissionPolicy().active()).isTrue();
            assertThat(exercise.programmingExercise().submissionPolicy().submissionLimit()).isEqualTo(5);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteExamWithMultipleTestRuns() throws Exception {
        prepareStudentExamsForConduction(false, true, 1);

        assertThat(studentExamRepository.findByExamId(exam2.getId())).hasSize(1);

        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        exam2 = examRepository.findByIdWithExamUsersExerciseGroupsAndExercisesElseThrow(exam2.getId());
        var usersOfExam = exam2.getRegisteredUsers();
        usersOfExam.add(instructor);

        var programmingExercise = ExerciseUtilService.getFirstExerciseWithType(exam2, ProgrammingExercise.class);

        jenkinsRequestMockProvider.reset();

        // the empty commit is not necessary for this test
        // A test run names its build plan after the practice-prefixed participant, so that it cannot collide with the
        // plan of a graded participation of the same instructor and exercise.
        String testRunPlanParticipant = "practice-" + instructor.getParticipantIdentifier();
        mockConnectorRequestsForStartParticipation(programmingExercise, testRunPlanParticipant, Set.of(instructor), true);
        mockConnectorRequestsForStartParticipation(programmingExercise, testRunPlanParticipant, Set.of(instructor), true);
        mockConnectorRequestsForStartParticipation(programmingExercise, testRunPlanParticipant, Set.of(instructor), true);

        // create multiple test runs for the same user (i.e. instructor1), login again because "createTestRun" invokes a server method with changes the authorization
        createTestRun(exam2);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        createTestRun(exam2);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        createTestRun(exam2);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        assertThat(studentExamRepository.findAllTestRunsByExamId(exam2.getId())).hasSize(3);

        jenkinsRequestMockProvider.reset();
        mockDeleteProgrammingExercise(programmingExercise, usersOfExam);
        // The test run participations name their build plan after the practice-prefixed participant, so deleting them
        // deletes that plan rather than the one of the instructor's graded participation.
        jenkinsRequestMockProvider.mockDeleteBuildPlan(programmingExercise.getProjectKey(),
                programmingExercise.getProjectKey() + "-PRACTICE" + instructor.getParticipantIdentifier().toUpperCase(Locale.ROOT), false);

        request.delete("/api/exam/courses/" + exam2.getCourse().getId() + "/exams/" + exam2.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam2.getId());

        assertThat(examRepository.findById(exam2.getId())).isEmpty();
        assertThat(studentExamRepository.findAllTestRunsByExamId(exam2.getId())).isEmpty();
        assertThat(studentExamRepository.findByExamId(exam2.getId())).isEmpty();
    }

    private List<StudentExam> prepareStudentExamsForConduction(boolean early, boolean setFields, int numberOfStudents) throws Exception {
        ZonedDateTime visibleDate;
        ZonedDateTime startDate;
        ZonedDateTime endDate;
        if (early) {
            startDate = ZonedDateTime.now().plusHours(1);
            endDate = ZonedDateTime.now().plusHours(3);
        }
        else {
            // If the exam is prepared only 5 minutes before the release date, the repositories of the students are unlocked as well.
            startDate = ZonedDateTime.now().plusMinutes(6);
            endDate = ZonedDateTime.now().plusMinutes(8);
        }

        visibleDate = ZonedDateTime.now().minusMinutes(15);
        // --> 2 min = 120s working time

        Set<User> registeredStudents = getRegisteredStudents(numberOfStudents);
        var studentExams = programmingExerciseTestService.prepareStudentExamsForConduction(TEST_PREFIX, visibleDate, startDate, endDate, registeredStudents, studentRepos);
        Exam exam = examRepository.findByIdElseThrow(studentExams.getFirst().getExam().getId());
        Course course = exam.getCourse();

        if (!early) {
            // simulate "wait" for exam to start
            exam.setStartDate(ZonedDateTime.now());
            exam.setEndDate(ZonedDateTime.now().plusMinutes(2));
            examRepository.save(exam);
        }

        if (setFields) {
            exam2 = exam;
            course2 = course;
        }
        return studentExams;
    }

    private Set<User> getRegisteredStudents(int numberOfRegisteredStudents) {
        Set<User> registeredStudents = new HashSet<>();
        for (int i = 1; i <= numberOfRegisteredStudents; i++) {
            registeredStudents.add(userUtilService.getUserByLogin(TEST_PREFIX + "student" + i));
        }
        return registeredStudents;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStartExercises_practiceExam() throws Exception {
        createActivePracticeExam();
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/start-exercises", null, HttpStatus.BAD_REQUEST,
                null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseStartStatus_noPreparationStarted() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        String statusUrl = "/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/student-exams/start-exercises/status";
        assertThat(request.getNullable(statusUrl, HttpStatus.NO_CONTENT, ExamExerciseStartPreparationStatusDTO.class)).as("no preparation has been started").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStartExercises_practiceExamWithSupervisedSession_noDuplicateParticipations() throws Exception {
        Exam practiceExamWithSupervisedSession = examUtilService.addPracticeExam(course1);
        practiceExamWithSupervisedSession = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession, false, true);
        practiceExamWithSupervisedSession.setExamMode(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
        practiceExamWithSupervisedSession.setVisibleDate(ZonedDateTime.now().minusHours(1));
        practiceExamWithSupervisedSession.setStartDate(ZonedDateTime.now().plusHours(1));
        practiceExamWithSupervisedSession.setWorkingTime(3600);
        practiceExamWithSupervisedSession.setEndDate(ZonedDateTime.now().plusHours(2));
        practiceExamWithSupervisedSession.setExamMaxPoints(19);
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        // Register student to exam
        var examUser = new de.tum.cit.aet.artemis.exam.domain.ExamUser();
        examUser.setUser(student1);
        examUser.setExam(practiceExamWithSupervisedSession);
        examUserRepository.save(examUser);

        // Generate student exams
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession.getId() + "/generate-missing-student-exams", null,
                HttpStatus.OK, null);

        practiceExamWithSupervisedSession.setStartDate(ZonedDateTime.now().minusMinutes(10));
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        // Start exercises for the supervised session exam for the first time
        int firstGenerated = de.tum.cit.aet.artemis.exam.util.ExamPrepareExercisesTestUtil.prepareExerciseStart(request, practiceExamWithSupervisedSession, course1);
        assertThat(firstGenerated).isEqualTo(practiceExamWithSupervisedSession.getExerciseGroups().size());

        var studentExam = studentExamRepository.findByExamIdAndUserId(practiceExamWithSupervisedSession.getId(), student1.getId()).orElseThrow();
        var studentExamWithParticipations = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExam.getId());
        assertThat(studentExamWithParticipations.getStudentParticipations()).hasSize(practiceExamWithSupervisedSession.getExerciseGroups().size());

        Long participationId = studentExamWithParticipations.getStudentParticipations().iterator().next().getId();
        Optional<Boolean> submitted = studentExamRepository.isSubmitted(participationId);
        assertThat(submitted).isPresent();

        // Start exercises for the supervised session exam a second time, this should reuse participations
        queryInterceptor.startQueryCount();
        int secondGenerated = de.tum.cit.aet.artemis.exam.util.ExamPrepareExercisesTestUtil.prepareExerciseStart(request, practiceExamWithSupervisedSession, course1);
        assertThat(secondGenerated).isZero();
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("initialization_state")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from exercise_group ") && sql.contains(".id=?"));

        // Verify that the participations were not lost
        var studentExamWithParticipationsAfterSecondRun = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExam.getId());
        assertThat(studentExamWithParticipationsAfterSecondRun.getStudentParticipations()).hasSize(practiceExamWithSupervisedSession.getExerciseGroups().size());

        Optional<Boolean> submittedAfterSecondRun = studentExamRepository.isSubmitted(participationId);
        assertThat(submittedAfterSecondRun).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExamForConduction() throws Exception {
        List<StudentExam> studentExams = prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);
        var observedStarts = new AtomicLong();
        doAnswer(invocation -> {
            // The websocket observer must see the committed start, not the count from before conduction preparation.
            long persistedStarts = studentExamRepository.countStudentExamsStartedByExamIdIgnoreTestRuns(exam2.getId());
            assertThat(persistedStarts).isEqualTo(observedStarts.incrementAndGet());
            return null;
        }).when(websocketMessagingService).sendMessage(topic("/topic/exam/" + exam2.getId() + "/started"), eq(""));

        for (var studentExam : studentExams) {
            var user = studentExam.getUser();
            userUtilService.changeUser(user.getLogin());
            final HttpHeaders headers = getHttpHeadersForExamSession();
            queryInterceptor.startQueryCount();
            var response = request.postWithResponseBody(
                    "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                    StudentExamForConductionDTO.class, HttpStatus.OK, headers);
            assertThat(response.id()).isEqualTo(studentExam.getId());
            assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("max(") && sql.contains(" join submission "))
                    .singleElement().satisfies(sql -> assertThat(sql).doesNotContain(" join exercise ", " join jhi_user ", " join course ", " join exam "));
            assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from submission ") && sql.contains(" join result ")).hasSize(1);
            assertThat(response.exercises()).extracting(exercise -> exercise.base().id())
                    .containsExactlyElementsOf(studentExam.getExercises().stream().map(Exercise::getId).toList());
            assertThat(response.started()).isTrue();
            assertThat(response.exercises()).hasSize(exam2.getNumberOfExercisesInExam());
            assertThat(response.exercises()).allSatisfy(exercise -> assertThat(exercise.base().exerciseGroup()).isNotNull());
            assertThat(studentExamRepository.findById(studentExam.getId()).orElseThrow().isStarted()).isTrue();
            assertParticipationAndSubmissions(response, user);
        }

        assertThat(observedStarts.get()).isEqualTo(studentExams.size());
        deleteExamWithInstructor(exam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExamForConduction_userNoLongerInCourse() throws Exception {
        List<StudentExam> studentExams = prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);
        var studentExam = studentExams.getFirst();
        var user = studentExam.getUser();
        userUtilService.unenrollUserFromCourse(user, course2);
        userUtilService.changeUser(user.getLogin());

        request.postWithResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN, getHttpHeadersForExamSession());
        assertThat(studentExamRepository.findById(studentExam.getId()).orElseThrow().isStarted()).isNotEqualTo(true);

        deleteExamWithInstructor(exam1);
    }

    private static HttpHeaders getHttpHeadersForExamSession() {
        final HttpHeaders headers = new HttpHeaders();
        headers.set("User-Agent", "foo");
        headers.set("X-Artemis-Client-Fingerprint", "bar");
        // An address header of the request is not used, the session stores the address that the servlet container resolved
        headers.set("X-Forwarded-For", "10.0.28.1");
        return headers;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForConduction_practiceExam() throws Exception {
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(4);
        var examEndDate = ZonedDateTime.now().plusMinutes(3);
        var exam = examUtilService.addExam(course1, examVisibleDate, examStartDate, examEndDate);
        exam = examUtilService.addExerciseGroupsAndExercisesToExam(exam, true);
        exam.setExamMode(ExamMode.PRACTICE);
        var examUser5 = new ExamUser();
        examUser5.setExam(exam);
        examUser5.setUser(student1);
        examUser5 = examUserRepository.save(examUser5);
        exam.addExamUser(examUser5);
        exam = examRepository.save(exam);

        var programmingExercise = (ProgrammingExercise) exam.getExerciseGroups().get(6).getExercises().iterator().next();
        programmingExerciseTestService.setupRepositories(programmingExercise);
        mockConnectorRequestsForStartParticipation(programmingExercise, student1.getLogin(), Set.of(student1), true);

        queryInterceptor.startQueryCount();
        var studentExamForStart = openOwnStudentExam(request, course1.getId(), exam.getId());

        assertBoundedPracticeEntryReads();
        queryInterceptor.startQueryCount();
        var reopened = openOwnStudentExam(request, course1.getId(), exam.getId());
        assertThat(reopened.id()).isEqualTo(studentExamForStart.id());
        assertBoundedPracticeEntryReads();

        final HttpHeaders headers = getHttpHeadersForExamSession();
        queryInterceptor.startQueryCount();
        var response = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/student-exams/" + studentExamForStart.id() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK, headers);
        var reads = queryInterceptor.getStatements().stream().filter(sql -> sql.startsWith("select ")).toList();
        assertThat(reads).hasSizeLessThanOrEqualTo(25);
        assertThat(reads).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("exercise_id in (") && sql.contains("student_id=?")).hasSize(1);
        // Programming details come from the same attempt-wide read as all other participations.
        assertThat(reads).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("repository_url") && sql.contains("discriminator='PESP'")).singleElement()
                .satisfies(sql -> assertThat(sql).contains(" join student_exam_participation ", " join submission ", "max(").doesNotContain(" join exercise ", " join jhi_user "));
        // The one programming exercise needs its Git, test and build configuration. Other exercises share the batch.
        assertThat(reads).filteredOn(sql -> sql.contains(" from exercise ") && sql.contains(".id=?")).hasSizeLessThanOrEqualTo(5);
        assertThat(response.id()).isEqualTo(studentExamForStart.id());
        assertThat(studentExamRepository.findById(studentExamForStart.id()).orElseThrow().isStarted()).isTrue();
        assertParticipationAndSubmissions(response, student1);
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(programmingExercise.getId(), student1.getId())).singleElement()
                .isInstanceOfSatisfying(ProgrammingExerciseStudentParticipation.class, stored -> {
                    assertThat(stored.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
                    assertThat(stored.getInitializationDate()).isNotNull();
                    assertThat(stored.getRepositoryUri()).isNotBlank();
                    assertThat(stored.getBranch()).isNotBlank();
                    assertThat(stored.getBuildPlanId()).isNotBlank();
                });

        // TODO: test the conduction / submission of the test exams, in particular that the summary includes all submissions
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExamForConduction_preparedSupervisedSessionExam_noDuplicateParticipations() throws Exception {
        Exam practiceExamWithSupervisedSession = examUtilService.addPracticeExam(course1);
        practiceExamWithSupervisedSession = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession, false, true);
        practiceExamWithSupervisedSession.setExamMode(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
        practiceExamWithSupervisedSession.setVisibleDate(ZonedDateTime.now().minusHours(1));
        practiceExamWithSupervisedSession.setStartDate(ZonedDateTime.now().plusHours(1));
        practiceExamWithSupervisedSession.setWorkingTime(3600);
        practiceExamWithSupervisedSession.setEndDate(ZonedDateTime.now().plusHours(2));
        practiceExamWithSupervisedSession.setExamMaxPoints(19);
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        // Register student to exam
        var examUser = new ExamUser();
        examUser.setUser(student1);
        examUser.setExam(practiceExamWithSupervisedSession);
        examUserRepository.save(examUser);

        // Generate student exams
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession.getId() + "/generate-missing-student-exams", null,
                HttpStatus.OK, null);

        practiceExamWithSupervisedSession.setStartDate(ZonedDateTime.now().minusMinutes(10));
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        // Prepare the supervised session exam (this creates participations)
        int generated = ExamPrepareExercisesTestUtil.prepareExerciseStart(request, practiceExamWithSupervisedSession, course1);
        assertThat(generated).isEqualTo(practiceExamWithSupervisedSession.getExerciseGroups().size());

        // Fast-forward time to cross into practice phase (now >= supervisedSessionEndDate)
        practiceExamWithSupervisedSession.setWorkingTime(60); // 1 minute working time -> supervised session ended 9 mins ago
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        var studentExam = studentExamRepository.findByExamIdAndUserId(practiceExamWithSupervisedSession.getId(), student1.getId()).orElseThrow();

        // Switch to student user
        userUtilService.changeUser(TEST_PREFIX + "student1");
        final HttpHeaders headers = getHttpHeadersForExamSession();

        // Cross into practice: conduction is called
        var response = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK, headers);

        // Assert that the student exam is started and we don't have duplicate participations (1 per exercise)
        assertThat(response.started()).isTrue();
        assertUntouchedParticipations(response, student1);

        // Validate in DB
        var studentExamWithParticipations = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExam.getId());
        assertThat(studentExamWithParticipations.getStudentParticipations()).hasSize(practiceExamWithSupervisedSession.getExerciseGroups().size());

        deleteExamWithInstructor(practiceExamWithSupervisedSession);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExamForConduction_unpreparedSupervisedSession_linksParticipationsAndSurvivesReload() throws Exception {
        Exam practiceExamWithSupervisedSession = examUtilService.addPracticeExam(course1);
        practiceExamWithSupervisedSession = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession, false, true);
        practiceExamWithSupervisedSession.setExamMode(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
        practiceExamWithSupervisedSession.setVisibleDate(ZonedDateTime.now().minusHours(1));
        practiceExamWithSupervisedSession.setStartDate(ZonedDateTime.now().plusHours(1));
        practiceExamWithSupervisedSession.setWorkingTime(3600);
        practiceExamWithSupervisedSession.setEndDate(ZonedDateTime.now().plusHours(3));
        practiceExamWithSupervisedSession.setExamMaxPoints(19);
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        var examUser = new ExamUser();
        examUser.setUser(student1);
        examUser.setExam(practiceExamWithSupervisedSession);
        examUserRepository.save(examUser);

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession.getId() + "/generate-missing-student-exams", null,
                HttpStatus.OK, null);

        // The supervised session is running, but the exercises were never prepared in bulk
        practiceExamWithSupervisedSession.setStartDate(ZonedDateTime.now().minusMinutes(10));
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);
        var studentExam = studentExamRepository.findByExamIdAndUserId(practiceExamWithSupervisedSession.getId(), student1.getId()).orElseThrow();
        assertThat(studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExam.getId()).getStudentParticipations()).isEmpty();

        userUtilService.changeUser(TEST_PREFIX + "student1");
        final HttpHeaders headers = getHttpHeadersForExamSession();
        String conductionUrl = "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession.getId() + "/student-exams/" + studentExam.getId()
                + "/conduction";

        var response = request.postWithResponseBody(conductionUrl, null, StudentExamForConductionDTO.class, HttpStatus.OK, headers);
        assertThat(response.started()).isTrue();
        assertOneParticipationPerExercise(response);
        int exerciseCount = response.exercises().size();
        assertThat(exerciseCount).isPositive();
        var linkedAfterStart = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExam.getId()).getStudentParticipations();
        assertThat(linkedAfterStart).as("the participations created at the start are linked to the student exam").hasSize(exerciseCount);

        // Reloading must neither lose nor duplicate the participations
        var reloaded = request.postWithResponseBody(conductionUrl, null, StudentExamForConductionDTO.class, HttpStatus.OK, headers);
        assertOneParticipationPerExercise(reloaded);
        assertThat(studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExam.getId()).getStudentParticipations())
                .extracting(participation -> participation.getId())
                .containsExactlyInAnyOrderElementsOf(linkedAfterStart.stream().map(participation -> participation.getId()).toList());

        deleteExamWithInstructor(practiceExamWithSupervisedSession);
    }

    private void assertOneParticipationPerExercise(StudentExamForConductionDTO response) {
        assertThat(response.exercises())
                .allSatisfy(exercise -> assertThat(exercise.base().studentParticipations()).as("participations of the %s exercise", exercise.base().type()).hasSize(1));
    }

    private void assertUntouchedParticipations(StudentExamForConductionDTO response, User user) {
        assertOneParticipationPerExercise(response);
        for (var exercise : response.exercises()) {
            if (exercise.base().exerciseType() != ExerciseType.PROGRAMMING) {
                var submission = submission(exercise);
                assertThat(participation(exercise).base().student().id()).isEqualTo(user.getId());
                assertThat(submission.base().submitted()).isFalse();
                assertThat(submission.base().results()).as("results of the %s exercise", exercise.base().type()).isNullOrEmpty();
            }
        }
    }

    private void assertParticipationAndSubmissions(StudentExamForConductionDTO response, User user) {
        assertUntouchedParticipations(response, user);
        assertThat(response.exercises().getFirst().base().exerciseType()).isEqualTo(ExerciseType.TEXT);
        var quizExercise = response.exercises().get(1);
        assertThat(quizExercise.base().exerciseType()).isEqualTo(ExerciseType.QUIZ);

        // Check that sensitive information has been removed
        assertThat(quizQuestions(quizExercise)).hasSize(3).allSatisfy(question -> {
            assertContainsNoSolution(question);
            if (question instanceof MultipleChoiceQuizQuestionWithSolutionDTO multipleChoice) {
                assertThat(multipleChoice.multipleChoiceQuestionWithSolutionDTO().answerOptions()).hasSize(2);
            }
        });

        assertThat(response.examSessions()).hasSize(1);
        var examSession = response.examSessions().getFirst();
        final var optionalExamSession = examSessionRepository.findById(examSession.id());
        assertThat(optionalExamSession).isPresent();

        assertThat(examSession.sessionToken()).isNotNull();
        assertThat(optionalExamSession.get().getUserAgent()).isEqualTo("foo");
        assertThat(optionalExamSession.get().getBrowserFingerprintHash()).isEqualTo("bar");
        assertThat(optionalExamSession.get().getIpAddressAsIpAddress().toNormalizedString()).isEqualTo("127.0.0.1");
    }

    private static void assertContainsNoSolution(QuizQuestionWithSolutionDTO question) {
        assertThat(question.explanation()).isNull();
        switch (question) {
            case MultipleChoiceQuizQuestionWithSolutionDTO multipleChoice ->
                assertThat(multipleChoice.multipleChoiceQuestionWithSolutionDTO().answerOptions()).isNotEmpty().allSatisfy(answerOption -> {
                    assertThat(answerOption.isCorrect()).isNull();
                    assertThat(answerOption.explanation()).isNull();
                });
            case DragAndDropQuizQuestionWithSolutionDTO dragAndDrop -> assertThat(dragAndDrop.dragAndDropQuestionWithSolutionDTO().correctMappings()).isNullOrEmpty();
            case ShortAnswerQuizQuestionWithSolutionDTO shortAnswer -> {
                assertThat(shortAnswer.shortAnswerQuestionWithMappingDTO().correctMappings()).isNullOrEmpty();
                assertThat(shortAnswer.shortAnswerQuestionWithMappingDTO().shortAnswerQuestionWithoutMappingDTO().solutions()).isNullOrEmpty();
            }
        }
    }

    private static void assertContainsSolution(QuizQuestionWithSolutionDTO question) {
        assertThat(question.explanation()).isNotNull();
        switch (question) {
            case MultipleChoiceQuizQuestionWithSolutionDTO multipleChoice ->
                assertThat(multipleChoice.multipleChoiceQuestionWithSolutionDTO().answerOptions()).isNotEmpty().allSatisfy(answerOption -> {
                    assertThat(answerOption.isCorrect()).isNotNull();
                    assertThat(answerOption.explanation()).isNotNull();
                });
            case DragAndDropQuizQuestionWithSolutionDTO dragAndDrop -> assertThat(dragAndDrop.dragAndDropQuestionWithSolutionDTO().correctMappings()).isNotEmpty();
            case ShortAnswerQuizQuestionWithSolutionDTO shortAnswer -> {
                assertThat(shortAnswer.shortAnswerQuestionWithMappingDTO().correctMappings()).isNotEmpty();
                assertThat(shortAnswer.shortAnswerQuestionWithMappingDTO().shortAnswerQuestionWithoutMappingDTO().solutions()).isNotEmpty();
            }
        }
    }

    /**
     * Wire-contract guard for the student-facing data minimisation the conduction endpoint performs on the raw JSON.
     * <p>
     * During conduction (results not published, not a test run) the server strips every solution signal a student must
     * not see while keeping exactly the ids the exam-taking client needs to render the question and build an answer.
     * This pins that masking at the wire, at the exact locations the client reads: quiz answer options must carry an
     * {@code id} but neither {@code isCorrect} nor {@code explanation}; drag-and-drop / short-answer questions must
     * carry their answerable {@code dragItems}/{@code dropLocations}/{@code spots} (with ids) but no
     * {@code correctMappings}; short-answer questions must not leak {@code solutions}; and the text exercise must not
     * leak its {@code exampleSolution}. A conduction DTO projection must reproduce this masked shape exactly — never
     * re-adding the stripped fields — so this guards the migration against silently exposing solutions to students.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testConductionWireMasksSolutionsButKeepsAnswerableIds() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();
        userUtilService.changeUser(studentExam.getUser().getLogin());

        final HttpHeaders headers = getHttpHeadersForExamSession();
        JsonNode conductionWire = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null, JsonNode.class, HttpStatus.OK,
                headers);
        assertValid(CONDUCTION_RESPONSE, conductionWire);
        assertQuizQuestionsMatch(conductionWire, QUIZ_QUESTION_WITHOUT_SOLUTION);

        boolean sawQuiz = false;
        boolean sawText = false;
        for (JsonNode exercise : conductionWire.get("exercises")) {
            if ("text".equals(exercise.path("type").asString())) {
                sawText = true;
                assertThat(exercise.has("exampleSolution")).as("text exercise must not leak exampleSolution during conduction").isFalse();
            }
            JsonNode questions = exercise.get("quizQuestions");
            if (questions == null) {
                continue;
            }
            sawQuiz = true;
            assertThat(questions).hasSize(3);
            for (JsonNode question : questions) {
                assertThat(question.hasNonNull("id")).as("quiz question carries an id for the client").isTrue();
                assertThat(question.hasNonNull("type")).as("quiz question carries its polymorphic type discriminator").isTrue();
                switch (question.get("type").asString()) {
                    case "multiple-choice" -> {
                        JsonNode options = question.get("answerOptions");
                        assertThat(options).as("MC question keeps its answer options for the client").isNotNull();
                        assertThat(options).hasSize(2);
                        for (JsonNode option : options) {
                            assertThat(option.hasNonNull("id")).as("answer option carries an id the client needs to submit a selection").isTrue();
                            assertThat(option.has("isCorrect")).as("answer option must not leak isCorrect during conduction").isFalse();
                            assertThat(option.has("explanation")).as("answer option must not leak explanation during conduction").isFalse();
                        }
                    }
                    case "drag-and-drop" -> {
                        assertThat(question.get("dragItems")).as("DnD question keeps its drag items for the client").isNotNull();
                        assertThat(question.get("dropLocations")).as("DnD question keeps its drop locations for the client").isNotNull();
                        assertThat(question.path("correctMappings").isEmpty()).as("DnD question must not leak correctMappings during conduction").isTrue();
                    }
                    case "short-answer" -> {
                        assertThat(question.get("spots")).as("SA question keeps its spots for the client").isNotNull();
                        assertThat(question.path("correctMappings").isEmpty()).as("SA question must not leak correctMappings during conduction").isTrue();
                        assertThat(question.path("solutions").isEmpty()).as("SA question must not leak solutions during conduction").isTrue();
                    }
                    default -> {
                    }
                }
            }
        }

        assertThat(sawQuiz).as("conduction wire exposed a quiz exercise to mask-check").isTrue();
        assertThat(sawText).as("conduction wire exposed a text exercise to mask-check").isTrue();

        deleteExamWithInstructor(exam1);
    }

    @ParameterizedTest
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @ValueSource(booleans = { true, false })
    void testGetTestRunForConduction(boolean isPracticeExam) throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(4);
        var examEndDate = ZonedDateTime.now().plusMinutes(3);
        // --> 2 min = 120s working time

        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam2 = examUtilService.addExam(course2, examVisibleDate, examStartDate, examEndDate);

        exam2.setExamMode(isPracticeExam ? ExamMode.PRACTICE : ExamMode.REAL);
        exam2 = examRepository.save(exam2);

        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam2, true, false);
        final var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        var programmingExercise = (ProgrammingExercise) exam.getExerciseGroups().get(2).getExercises().iterator().next();
        programmingExerciseTestService.setupRepositories(programmingExercise);
        mockConnectorRequestsForStartParticipation(programmingExercise, instructor.getLogin(), Set.of(instructor), true);

        assertThat(testRun.isTestRun()).isTrue();

        var response = request.postWithResponseBody("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/test-runs/" + testRun.getId() + "/conduction",
                null, StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(response.id()).isEqualTo(testRun.getId());
        assertThat(response.started()).isTrue();
        assertThat(response.testRun()).isTrue();
        assertThat(response.exercises()).hasSize(exam.getNumberOfExercisesInExam());
        assertOneParticipationPerExercise(response);
        // Ensure that student exam was marked as started
        assertThat(studentExamRepository.findById(testRun.getId()).orElseThrow().isStarted()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindAllTestRunsForExam() throws Exception {
        createExam2();
        var instructor1 = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var instructor2 = userUtilService.getUserByLogin(TEST_PREFIX + "instructor2");
        var instructor3 = userUtilService.addInstructorToCourse(TEST_PREFIX + "instructor3", course1);
        var submittedRun = examUtilService.generateTestRunForInstructor(exam2, instructor1, List.of());
        submittedRun.setWorkingTime(3600);
        submittedRun.setStartedAndStartDate(ZonedDateTime.parse("2026-01-15T09:00:00Z"));
        submittedRun.setSubmitted(true);
        submittedRun.setSubmissionDate(ZonedDateTime.parse("2026-01-15T09:45:00Z"));
        submittedRun = studentExamRepository.saveWithStartAndHandIn(submittedRun);

        var runs = studentExamRepository.saveAll(List.of(submittedRun, examUtilService.generateTestRunForInstructor(exam2, instructor2, List.of()),
                examUtilService.generateTestRunForInstructor(exam2, instructor3, List.of()), ExamFactory.generateExamTestRun(exam2)));
        studentExamRepository.save(examUtilService.generateTestRunForInstructor(exam1, instructor1, List.of()));

        // The request budget includes authorization and response headers, regardless of how many instructors have test runs.
        List<StudentExamDTO> response = assertThatDb(
                () -> request.getList("/api/exam/courses/" + course1.getId() + "/exams/" + exam2.getId() + "/test-runs", HttpStatus.OK, StudentExamDTO.class))
                .hasBeenCalledAtMostTimes(8);
        assertThat(response).containsExactlyInAnyOrderElementsOf(runs.stream().map(StudentExamDTO::withUser).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllTestRunSubmissionsForExercise() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(4);
        var examEndDate = ZonedDateTime.now().plusMinutes(3);
        exam2 = examUtilService.addExam(course2, examVisibleDate, examStartDate, examEndDate);
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam2, false, false);
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        JsonNode response = request.postWithoutBody("/api/exercise/exercises/" + testRun.getExercises().getFirst().getId() + "/test-run-submissions/lock", HttpStatus.OK,
                JsonNode.class);
        assertThat(response.isArray()).isTrue();
        assertThat(response).isNotEmpty();
        JsonNode listed = response.get(0);
        assertThat(listed.path("participation").path("testRun").asBoolean()).isTrue();
        // Submission is polymorphic; the client switches on the discriminator, so it has to survive the DTO
        assertThat(listed.path("submissionExerciseType").asString()).isNotBlank();
        // the assessment link needs the participation id, and the client restores the participation subclass from its type
        assertThat(listed.path("participation").path("id").isNumber()).isTrue();
        assertThat(listed.path("participation").path("type").asString()).isEqualTo("student");
        // the exam assessment dashboard picks the result of the displayed round by correctionRound and silently drops the row without it
        assertThat(listed.path("results")).isNotEmpty().allSatisfy(result -> assertThat(result.path("correctionRound").isInt()).isTrue());
        assertThat(listed.path("results")).anySatisfy(result -> assertThat(result.path("correctionRound").asInt()).isZero());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetTestRunSubmissionsForProgrammingExerciseKeepsAutomaticFeedback() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(4);
        var examEndDate = ZonedDateTime.now().plusMinutes(3);
        exam2 = examUtilService.addExam(course2, examVisibleDate, examStartDate, examEndDate);
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam2, true, false);
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        var programmingExercise = (ProgrammingExercise) testRun.getExercises().stream().filter(exercise -> exercise instanceof ProgrammingExercise).findFirst().orElseThrow();

        // give the test-run submission an automatic result with typed test-case feedback (including a
        // deduplicated message) - the assessment draft must copy and expose it
        var testRunParticipation = studentParticipationRepository
                .findTestRunParticipationsByStudentIdAndIndividualExercisesWithEagerSubmissionsResult(instructor.getId(), List.of(programmingExercise.getId())).getFirst();
        var submission = (ProgrammingSubmission) testRunParticipation.findLatestSubmission().orElseThrow();
        submission.setCommitHash("1234abcd");
        submission = programmingSubmissionRepository.save(submission);
        var automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now(), submission);
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(programmingExercise, "testRunTest");
        participationUtilService.addTestCaseFeedbackToResult(automaticResult, testCase, false, "test-run failure message");

        JsonNode wire = request.postWithoutBody("/api/exercise/exercises/" + programmingExercise.getId() + "/test-run-submissions/lock", HttpStatus.OK, JsonNode.class);
        List<SubmissionResponseDTO> response = objectMapper.readerForListOf(SubmissionResponseDTO.class).readValue(wire);

        assertThat(response).hasSize(1);
        // the result badge reads "x of y passed tests" off these two counters of the listed draft
        assertThat(wire.get(0).path("results")).anySatisfy(result -> {
            assertThat(result.path("assessmentType").asString()).isEqualTo(AssessmentType.SEMI_AUTOMATIC.name());
            assertThat(result.path("testCaseCount").isInt()).isTrue();
            assertThat(result.path("passedTestCaseCount").isInt()).isTrue();
        });
        var draft = response.getFirst().results().stream().filter(result -> result.assessmentType() == AssessmentType.SEMI_AUTOMATIC).findFirst().orElseThrow();
        // the automatic feedback was copied into the draft as typed rows and is exposed as synthesized views
        assertThat(draft.feedbacks()).anySatisfy(feedback -> {
            assertThat(feedback.id()).isNegative();
            assertThat(feedback.detailText()).isEqualTo("test-run failure message");
            // the synthesized view has no text: the test case is the only carrier of the name the popup prints
            assertThat(feedback.testCase()).isNotNull();
            assertThat(feedback.testCase().testName()).isEqualTo("testRunTest");
        });
        // the feedback popup of a programming result prints the commit the submission was built from
        assertThat(response.getFirst().commitHash()).isEqualTo("1234abcd");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllTestRunSubmissionsForExercise_notExamExercise() throws Exception {
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var exercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course2, false);
        request.postListWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/test-run-submissions/lock", null, SubmissionResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllTestRunSubmissionsForExercise_notInstructor() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(4);
        var examEndDate = ZonedDateTime.now().plusMinutes(3);
        exam2 = examUtilService.addExam(course2, examVisibleDate, examStartDate, examEndDate);
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam2, false, false);
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        userUtilService.changeUser(TEST_PREFIX + "student2");
        request.postListWithResponseBody("/api/exercise/exercises/" + testRun.getExercises().getFirst().getId() + "/test-run-submissions/lock", null, SubmissionResponseDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllTestRunSubmissionsForExercise_noTestRunSubmissions() throws Exception {
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(4);
        var examEndDate = ZonedDateTime.now().plusMinutes(3);
        exam2 = examUtilService.addExam(course2, examVisibleDate, examStartDate, examEndDate);
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam2, false, false);
        final var latestSubmissions = request.postListWithResponseBody(
                "/api/exercise/exercises/" + exam.getExerciseGroups().getFirst().getExercises().iterator().next().getId() + "/test-run-submissions/lock", null,
                SubmissionResponseDTO.class, HttpStatus.OK);
        assertThat(latestSubmissions).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetWorkingTimesNoStudentExams() {
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(5);
        var examEndDate = ZonedDateTime.now().plusMinutes(20);

        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Exam exam = examUtilService.addExam(course, examVisibleDate, examStartDate, examEndDate);
        exam = examUtilService.addExerciseGroupsAndExercisesToExam(exam, true);

        // register user
        Set<User> registeredStudents = getRegisteredStudents(NUMBER_OF_STUDENTS);
        for (User student : registeredStudents) {
            var examUser = new ExamUser();
            examUser.setUser(student);
            examUser.setExam(exam);
            examUser = examUserRepository.save(examUser);
            exam.addExamUser(examUser);
        }
        exam.setNumberOfExercisesInExam(2);
        exam.setRandomizeExerciseOrder(false);
        exam = examRepository.save(exam);

        /*
         * don't generate individual student exams
         */
        assertThat(studentExamRepository.findMaxWorkingTimeByExamId(exam.getId())).isEmpty();
        assertThat(studentExamRepository.findAllDistinctWorkingTimesByExamId(exam.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetWorkingTimesDifferentStudentExams() throws Exception {
        var examVisibleDate = ZonedDateTime.now().minusMinutes(5);
        var examStartDate = ZonedDateTime.now().plusMinutes(5);
        var examEndDate = ZonedDateTime.now().plusMinutes(20);

        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Exam exam = examUtilService.addExam(course, examVisibleDate, examStartDate, examEndDate);
        exam = examUtilService.addExerciseGroupsAndExercisesToExam(exam, true);

        // register user
        Set<User> registeredStudents = getRegisteredStudents(NUMBER_OF_STUDENTS);
        for (User student : registeredStudents) {
            var examUser = new ExamUser();
            examUser.setUser(student);
            examUser.setExam(exam);
            examUser = examUserRepository.save(examUser);
            exam.addExamUser(examUser);
        }
        exam.setRandomizeExerciseOrder(false);
        exam = examRepository.save(exam);

        // generate individual student exams (the response masks the nested exam; re-fetch managed entities to modify them)
        request.postListWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/generate-student-exams", Optional.empty(), StudentExamDTO.class,
                HttpStatus.OK);
        List<StudentExam> studentExams = new ArrayList<>(studentExamRepository.findByExamId(exam.getId()));

        // Modify working times

        var expectedWorkingTimes = new HashSet<Integer>();
        int maxWorkingTime = (int) Duration.between(examStartDate, examEndDate).getSeconds();

        for (int i = 0; i < studentExams.size(); i++) {
            if (i % 2 == 0) {
                maxWorkingTime += 35;
            }
            expectedWorkingTimes.add(maxWorkingTime);

            var studentExam = studentExams.get(i);
            studentExam.setWorkingTime(maxWorkingTime);
            studentExamRepository.save(studentExam);
        }

        assertThat(studentExamRepository.findMaxWorkingTimeByExamId(exam.getId())).contains(maxWorkingTime);
        assertThat(studentExamRepository.findAllDistinctWorkingTimesByExamId(exam.getId())).containsExactlyInAnyOrderElementsOf(expectedWorkingTimes);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateWorkingTime() throws Exception {
        int newWorkingTime = 180 * 60;
        exam1.setVisibleDate(ZonedDateTime.now().plusMinutes(5));
        exam1 = examRepository.save(exam1);
        StudentExamDTO result = request.patchWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time", newWorkingTime,
                StudentExamDTO.class, HttpStatus.OK);
        assertThat(result.workingTime()).isEqualTo(newWorkingTime);
        assertThat(studentExamRepository.findById(studentExam1.getId()).orElseThrow().getWorkingTime()).isEqualTo(newWorkingTime);
        // the client's processStudentExam/setAccessRightsForCourse need the nested exam + course
        assertThat(result.exam()).isNotNull();
        assertThat(result.exam().id()).isEqualTo(exam1.getId());
        assertThat(result.exam().course()).isNotNull();
        assertThat(result.exam().course().id()).isEqualTo(course1.getId());
        // user is intentionally omitted from this endpoint's response (see StudentExamDTO#withExam)
        assertThat(result.user()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateWorkingTime_keepsHandInDuringTheChange() {
        int newWorkingTime = 180 * 60;
        ZonedDateTime submissionDate = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        // the last change was made by somebody else
        studentExamRepository.updateWorkingTime(studentExam1.getId(), studentExam1.getWorkingTime(), "other", Instant.now());
        // The service loads the exam after the student exam and before it writes the working time. The student hands in at that moment.
        ExamService examServiceWithHandIn = mock(ExamService.class);
        when(examServiceWithHandIn.findByIdWithExerciseGroupsAndExercisesElseThrow(exam1.getId(), false)).thenAnswer(_ -> {
            studentExamRepository.submitStudentExam(studentExam1.getId(), submissionDate);
            return examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(exam1.getId());
        });
        var studentExamLiveEventService = new StudentExamLiveEventService(null, studentExamRepository, examAccessService, examServiceWithHandIn, examLiveEventsService,
                instanceMessageSendService, Optional.empty());

        StudentExam result = studentExamLiveEventService.updateWorkingTime(exam1.getId(), studentExam1.getId(), newWorkingTime);

        assertThat(result.getWorkingTime()).isEqualTo(newWorkingTime);
        StudentExam studentExam = studentExamRepository.findByIdElseThrow(studentExam1.getId());
        assertThat(studentExam.getWorkingTime()).isEqualTo(newWorkingTime);
        assertThat(studentExam.getLastModifiedBy()).isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(studentExam.isSubmitted()).isTrue();
        assertThat(studentExam.getSubmissionDate().toInstant()).isEqualTo(submissionDate.toInstant());
        // Saving the student exam that was loaded before the hand-in keeps it as well
        assertThat(result.isSubmitted()).isNotEqualTo(true);
        studentExamRepository.save(result);
        assertThat(studentExamRepository.findByIdElseThrow(studentExam1.getId()).isSubmitted()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateWorkingTimeInvalid() throws Exception {
        int newWorkingTime = 0;
        exam1.setVisibleDate(ZonedDateTime.now().plusMinutes(5));
        exam1 = examRepository.save(exam1);
        request.patchWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time",
                newWorkingTime, StudentExamDTO.class, HttpStatus.BAD_REQUEST);
        // working time did not change
        var studentExamDB = studentExamRepository.findById(studentExam1.getId()).orElseThrow();
        assertThat(studentExamDB.getWorkingTime()).isEqualTo(studentExam1.getWorkingTime());

        newWorkingTime = -10;
        request.patchWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time",
                newWorkingTime, StudentExamDTO.class, HttpStatus.BAD_REQUEST);
        // working time did not change
        studentExamDB = studentExamRepository.findById(studentExam1.getId()).orElseThrow();
        assertThat(studentExamDB.getWorkingTime()).isEqualTo(studentExam1.getWorkingTime());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateWorkingTime_failsIfIndividualEndReachesSummaryPublicationDate() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().plusMinutes(5));
        // Derive the boundary from the same clock origin so getSeconds() does not truncate a fractional-second gap.
        exam1.setPublishResultsDate(null);
        exam1.setExamSummaryPublicationDate(exam1.getStartDate().plusHours(3));
        exam1 = examRepository.save(exam1);
        int originalWorkingTime = studentExam1.getWorkingTime();
        long secondsUntilPublication = Duration.between(exam1.getStartDate(), exam1.getExamSummaryPublicationDate()).getSeconds();

        // an individual extension that would push this student past the publication date must be rejected: otherwise the summary and conduction gates open for students who
        // already submitted while this student is still writing
        request.patchWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time",
                (int) secondsUntilPublication + 60, StudentExamDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(studentExamRepository.findById(studentExam1.getId()).orElseThrow().getWorkingTime()).isEqualTo(originalWorkingTime);

        // an extension landing exactly on the publication date is rejected as well (the summary must not open at the very moment the student is still allowed to submit)
        request.patchWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time",
                (int) secondsUntilPublication, StudentExamDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(studentExamRepository.findById(studentExam1.getId()).orElseThrow().getWorkingTime()).isEqualTo(originalWorkingTime);

        // an extension that keeps the individual end before the publication date is still allowed
        int allowedWorkingTime = (int) secondsUntilPublication - 60;
        StudentExamDTO result = request.patchWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time", allowedWorkingTime,
                StudentExamDTO.class, HttpStatus.OK);
        assertThat(result.workingTime()).isEqualTo(allowedWorkingTime);

        // with the individual extension in place, the instructor may no longer pull the publication date in front of that student's individual end date
        Exam examWithExtension = examRepository.findByIdElseThrow(exam1.getId());
        examWithExtension.setExamSummaryPublicationDate(examWithExtension.getStartDate().plusSeconds(allowedWorkingTime));
        request.put("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examWithExtension), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateExamDuration_failsWhenRescaledIndividualExtensionCrossesSummaryPublicationDate() throws Exception {
        // NOTE: unlike the working-time PATCH tests above, this one goes through the full exam update, which validates
        // the date ordering. The "active exam" fixture starts an hour in the past but keeps a visible date near now, so
        // the visible date has to be pulled in front of the start date for any update of it to be accepted at all.
        exam1.setVisibleDate(exam1.getStartDate().minusMinutes(30));
        exam1.setPublishResultsDate(null);
        exam1 = examRepository.save(exam1);
        int examDuration = exam1.getDuration();

        // Give the student a modest individual extension (+10% of the exam duration) and set the publication date just
        // after that individual end, so the invariant holds for the current state.
        int extendedWorkingTime = examDuration + examDuration / 10;
        request.patchWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time",
                extendedWorkingTime, StudentExamDTO.class, HttpStatus.OK);
        Exam examWithExtension = examRepository.findByIdElseThrow(exam1.getId());
        ZonedDateTime individualEnd = examWithExtension.getStartDate().plusSeconds(extendedWorkingTime);
        examWithExtension.setExamSummaryPublicationDate(individualEnd.plusMinutes(5));
        ExamDTO updatedExam = request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examWithExtension), ExamDTO.class, HttpStatus.OK);
        Exam savedExam = examRepository.findByIdElseThrow(updatedExam.id());

        // Now stretch the exam end date. The nominal end stays before the publication date, but updateStudentExamsAndRescheduleExercises
        // rescales the individual extension proportionally, which pushes this student past it — so the update has to be rejected.
        savedExam.setEndDate(savedExam.getExamSummaryPublicationDate().minusMinutes(1));
        assertThat(savedExam.getEndDate()).isBefore(savedExam.getExamSummaryPublicationDate());
        request.put("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(savedExam), HttpStatus.BAD_REQUEST);

        // the rejected update must not have touched the stored working time
        assertThat(studentExamRepository.findById(studentExam1.getId()).orElseThrow().getWorkingTime()).isEqualTo(extendedWorkingTime);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateWorkingTimeLate() throws Exception {
        int newWorkingTime = 180 * 60;
        int oldWorkingTime = studentExam1.getWorkingTime();
        exam1.setVisibleDate(ZonedDateTime.now().minusMinutes(1));
        exam1 = examRepository.save(exam1);
        StudentExamDTO result = request.patchWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/working-time", newWorkingTime,
                StudentExamDTO.class, HttpStatus.OK);
        assertThat(result.workingTime()).isEqualTo(newWorkingTime);
        assertThat(studentExamRepository.findById(studentExam1.getId()).orElseThrow().getWorkingTime()).isEqualTo(newWorkingTime);

        var capturedEvent = (WorkingTimeUpdateEventDTO) captureExamLiveEventForId(studentExam1.getId(), false);

        assertThat(capturedEvent.newWorkingTime()).isEqualTo(newWorkingTime);
        assertThat(capturedEvent.oldWorkingTime()).isEqualTo(oldWorkingTime);
        // The event also carries the exam's current schedule so a conducting student can refresh the countdown (#13071).
        var examDb = examRepository.findById(exam1.getId()).orElseThrow();
        assertThat(capturedEvent.newStartDate()).isEqualTo(examDb.getStartDate().toInstant());
        assertThat(capturedEvent.newEndDate()).isEqualTo(examDb.getEndDate().toInstant());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void liveEventHistoryIncludesCurrentPersonalDeadline() throws Exception {
        var start = ZonedDateTime.now().minusMinutes(30).withNano(0);
        exam1.setVisibleDate(start.minusMinutes(10));
        exam1.setStartDate(start);
        examRepository.save(exam1);
        studentExam1.setStartedAndStartDate(start);
        studentExam1.setSubmitted(false);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        var url = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/live-events";
        request.performMvcRequest(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty())
                .andExpect(header().string("X-Artemis-Student-Exam-Id", studentExam1.getId().toString()))
                .andExpect(header().string("X-Artemis-Individual-End", start.plusSeconds(studentExam1.getWorkingTime()).toInstant().toString()));

        // A schedule change can update only the exam row. Use its current start even without a student exam modification.
        exam1.setStartDate(start.plusMinutes(5));
        examRepository.save(exam1);
        request.performMvcRequest(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty())
                .andExpect(header().string("X-Artemis-Individual-End", start.plusMinutes(5).plusSeconds(studentExam1.getWorkingTime()).toInstant().toString()));

        studentExam1.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        request.performMvcRequest(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty()).andExpect(header().doesNotExist("X-Artemis-Individual-End"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void liveEventHistorySeesExtensionCommittedAfterLoadingAttempt() {
        createActivePracticeExam();
        var start = ZonedDateTime.now().minusMinutes(40).withNano(0);
        var attempt = studentExamForPracticeExam1;
        attempt.setStartedAndStartDate(start);
        attempt.setWorkingTime(1800);
        studentExamRepository.saveWithStartAndHandIn(attempt);

        var writer = new TransactionTemplate(transactionManager);
        writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var url = "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/live-events";
        new TransactionTemplate(transactionManager).executeWithoutResult(ThrowingConsumer.of(reader -> {
            // The request's persistence context already holds the expired attempt used for the access check.
            assertThat(studentExamRepository.findByIdElseThrow(attempt.getId()).getWorkingTime()).isEqualTo(1800);
            writer.executeWithoutResult(tx -> {
                var updated = studentExamRepository.findByIdElseThrow(attempt.getId());
                updated.setWorkingTime(5400);
                examLiveEventsService.createAndSendWorkingTimeUpdateEvent(updated, 5400, 1800, false);
            });

            String liveEvents = request.performMvcRequest(get(url).param("studentExamId", attempt.getId().toString())).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].eventType").value("workingTimeUpdate")).andExpect(jsonPath("$[0].newWorkingTime").value(5400))
                    .andExpect(header().string("X-Artemis-Individual-End", start.plusSeconds(5400).toInstant().toString())).andReturn().getResponse().getContentAsString();
            assertValid(LIVE_EVENTS_RESPONSE, request.getObjectMapper().readTree(liveEvents));
        }));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void liveEventHistoryUsesTheSupervisedOrPersonalStart(boolean insideSupervisedSession) throws Exception {
        var start = ZonedDateTime.now().minusHours(2).withNano(0);
        practiceExam1 = examUtilService.addPracticeExamWithSupervisedSession(course1);
        practiceExam1.setStartDate(start);
        practiceExam1.setWorkingTime(3600);
        examRepository.save(practiceExam1);
        studentExamForPracticeExam1 = examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);
        var personalStart = insideSupervisedSession ? start.plusMinutes(10) : start.plusHours(1);
        studentExamForPracticeExam1.setStartedAndStartDate(personalStart);
        studentExamForPracticeExam1.setWorkingTime(5400);
        studentExamRepository.saveWithStartAndHandIn(studentExamForPracticeExam1);

        var url = "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/live-events";
        var expectedEnd = (insideSupervisedSession ? start : personalStart).plusSeconds(5400);
        request.performMvcRequest(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty())
                .andExpect(header().string("X-Artemis-Individual-End", expectedEnd.toInstant().toString()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void liveEventHistorySelectsTheRequestedPracticeExamAttempt() throws Exception {
        createActivePracticeExam();
        var firstAttempt = studentExamForPracticeExam1;
        var firstStart = ZonedDateTime.now().minusHours(2).withNano(0);
        firstAttempt.setStartedAndStartDate(firstStart);
        studentExamRepository.saveWithStartAndHandIn(firstAttempt);
        var retake = examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);
        var retakeStart = firstStart.plusHours(1);
        retake.setStartedAndStartDate(retakeStart);
        studentExamRepository.saveWithStartAndHandIn(retake);
        examLiveEventsService.createAndDistributeExamAnnouncementEvent(practiceExam1, "Both attempts");
        examLiveEventsService.createAndSendExamAttendanceCheckEvent(firstAttempt, "First attempt");
        examLiveEventsService.createAndSendExamAttendanceCheckEvent(retake, "Retake");

        var url = "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/live-events";
        String liveEvents = request.performMvcRequest(get(url).param("studentExamId", firstAttempt.getId().toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].text").value("First attempt")).andExpect(jsonPath("$[1].text").value("Both attempts")).andExpect(jsonPath("$[2]").doesNotExist())
                .andExpect(jsonPath("$[0].eventType").value("examAttendanceCheck")).andExpect(jsonPath("$[1].eventType").value("examWideAnnouncement"))
                .andExpect(header().string("X-Artemis-Student-Exam-Id", firstAttempt.getId().toString()))
                .andExpect(header().string("X-Artemis-Individual-End", firstStart.plusSeconds(firstAttempt.getWorkingTime()).toInstant().toString())).andReturn().getResponse()
                .getContentAsString();
        assertValid(LIVE_EVENTS_RESPONSE, request.getObjectMapper().readTree(liveEvents));
        request.performMvcRequest(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$[0].text").value("Retake")).andExpect(jsonPath("$[1].text").value("Both attempts"))
                .andExpect(jsonPath("$[2]").doesNotExist()).andExpect(header().string("X-Artemis-Student-Exam-Id", retake.getId().toString()))
                .andExpect(header().string("X-Artemis-Individual-End", retakeStart.plusSeconds(retake.getWorkingTime()).toInstant().toString()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void liveEventHistoryRejectsAttemptsForOtherStudentsOrExams() throws Exception {
        createActivePracticeExam();
        createFinishedPracticeExam();
        var otherStudentsAttempt = examUtilService.addStudentExamForPracticeExam(practiceExam1, TEST_PREFIX + "student2");
        var url = "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/live-events";
        request.performMvcRequest(get(url).param("studentExamId", otherStudentsAttempt.getId().toString())).andExpect(status().isForbidden());
        request.performMvcRequest(get(url).param("studentExamId", studentExamForPracticeExam2.getId().toString())).andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateWorkingTimePracticeExamDoesNotCarrySchedule() throws Exception {
        createActivePracticeExam();
        // For a test exam the exam start/end dates are only the availability window, not the student's conduction window
        // (which is derived from their individual startedDate). A working time update must therefore NOT carry them, so
        // the client keeps recomputing the timer from the student's startedDate rather than the wrong exam start (#13071).
        int newWorkingTime = 180 * 60;
        practiceExam1.setVisibleDate(ZonedDateTime.now().minusMinutes(1));
        practiceExam1.setStartDate(ZonedDateTime.now().minusMinutes(1));
        practiceExam1.setEndDate(ZonedDateTime.now().plusHours(1));
        practiceExam1 = examRepository.save(practiceExam1);

        StudentExamDTO result = request.patchWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExamForPracticeExam1.getId() + "/working-time",
                newWorkingTime, StudentExamDTO.class, HttpStatus.OK);
        assertThat(result.workingTime()).isEqualTo(newWorkingTime);

        var capturedEvent = (WorkingTimeUpdateEventDTO) captureExamLiveEventForId(studentExamForPracticeExam1.getId(), false);
        assertThat(capturedEvent.newWorkingTime()).isEqualTo(newWorkingTime);
        // Even though the (test) exam has start/end dates set above, the schedule must be omitted for test exams.
        assertThat(capturedEvent.newStartDate()).isNull();
        assertThat(capturedEvent.newEndDate()).isNull();
    }

    private ExamLiveEventBaseDTO captureExamLiveEventForId(Long studentExamOrExamId, boolean examWide) {
        // Create an ArgumentCaptor for the WebSocket message
        ArgumentCaptor<ExamLiveEventBaseDTO> websocketEventCaptor = ArgumentCaptor.forClass(ExamLiveEventBaseDTO.class);

        // Verify that the sendMessage method was called with the expected WebSocket event
        var expectedTopic = examWide ? "/topic/exam-participation/exam/" + studentExamOrExamId + "/events"
                : "/topic/exam-participation/studentExam/" + studentExamOrExamId + "/events";
        verify(websocketMessagingService, timeout(2000)).sendMessage(topic(expectedTopic), websocketEventCaptor.capture());

        // Get the captured WebSocket event
        return websocketEventCaptor.getValue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void practiceExamAnnouncementSent() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().minusMinutes(1));
        exam1 = examRepository.save(exam1);

        var testMessage = "Test message";
        var result = request.postWithPlainStringResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/announcements", testMessage,
                ExamWideAnnouncementEventDTO.class, HttpStatus.OK);

        assertThat(result.id()).isGreaterThan(0L);
        assertThat(result.text()).isEqualTo(testMessage);
        assertThat(result.createdDate()).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));

        var event = captureExamLiveEventForId(exam1.getId(), true);
        assertThat(event).isEqualTo(result);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void practiceExamAnnouncementHistory() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().minusHours(3));
        examRepository.save(exam1);
        String base = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/announcements";
        var first = request.postWithPlainStringResponseBody(base, "First message", ExamWideAnnouncementEventDTO.class, HttpStatus.OK);
        var second = request.postWithPlainStringResponseBody(base, "Second message", ExamWideAnnouncementEventDTO.class, HttpStatus.OK);
        // History remains available after conduction, even when the exam is no longer visible.
        exam1.setEndDate(ZonedDateTime.now().minusMinutes(1));
        exam1.setVisibleDate(ZonedDateTime.now().plusHours(1));
        examRepository.save(exam1);
        var history = request.getList(base, HttpStatus.OK, ExamWideAnnouncementEventDTO.class);
        assertThat(history).extracting(ExamWideAnnouncementEventDTO::id).containsExactly(second.id(), first.id());
        assertThat(history).extracting(ExamWideAnnouncementEventDTO::text).containsExactly("Second message", "First message");
        assertThat(history).allSatisfy(event -> assertThat(event.createdDate()).isNotNull());
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + Long.MAX_VALUE + "/announcements", HttpStatus.NOT_FOUND, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamAnnouncementHistoryRejectsStudents() throws Exception {
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/announcements", HttpStatus.FORBIDDEN, List.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void practiceExamsCanNotBeSentBeforeVisibleDate() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().plusMinutes(1));
        exam1 = examRepository.save(exam1);

        var testMessage = "Test message";
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/announcements", testMessage, ExamWideAnnouncementEventDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void practiceExamAttendanceCheck() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().minusMinutes(1));
        exam1 = examRepository.save(exam1);

        var testMessage = "Test message";
        var result = request.postWithPlainStringResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/students/" + studentExam1.getUser().getLogin() + "/attendance-check", testMessage,
                ExamAttendanceCheckEventDTO.class, HttpStatus.OK);

        assertThat(result.id()).isGreaterThan(0L);
        assertThat(result.text()).isEqualTo(testMessage);
        assertThat(result.createdDate()).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void practiceExamAttendanceCheckRejectsTooLongMessage() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().minusMinutes(1));
        exam1 = examRepository.save(exam1);

        var tooLongMessage = "a".repeat(1001);
        request.postWithPlainStringResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/students/" + studentExam1.getUser().getLogin() + "/attendance-check", tooLongMessage,
                ExamAttendanceCheckEventDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void practiceExamsCanNotBeSentBeforeVisibleDateForAttendance() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().plusMinutes(1));
        exam1 = examRepository.save(exam1);

        var testMessage = "Test message";
        request.postWithPlainStringResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/students/" + studentExam1.getUser().getLogin() + "/attendance-check", testMessage,
                ExamAttendanceCheckEventDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamAttendanceCheckForbidden() throws Exception {
        exam1.setVisibleDate(ZonedDateTime.now().minusMinutes(1));
        exam1 = examRepository.save(exam1);

        var testMessage = "Test message";
        request.postWithPlainStringResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/students/" + studentExam1.getUser().getLogin() + "/attendance-check", testMessage,
                ExamAttendanceCheckEventDTO.class, HttpStatus.FORBIDDEN);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSubmitStudentExam_alreadySubmitted() throws Exception {
        // Set up an exercise
        exam1 = examUtilService.addExerciseGroupsAndExercisesToExam(exam1, false);
        var exercise = exam1.getExerciseGroups().getFirst().getExercises().iterator().next();
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise, studentExam1.getUser());
        var submission = ParticipationFactory.generateTextSubmission("Test1", Language.ENGLISH, true);
        studentExam1.addExercise(exercise);
        exercise.addParticipation(participation);
        participation.addSubmission(submission);
        studentParticipationRepository.save(participation);
        submissionRepository.save(submission);
        exerciseRepository.save(exercise);
        studentExamRepository.save(studentExam1);

        // Change our submission
        submission.setText("Test2");
        submission.setSubmitted(false);

        // The client-supplied submitted flag is no longer read (it is dropped from the DTO): the submitted state is
        // derived from the database. A client that claims submitted=true while its DB copy is not yet submitted therefore
        // does NOT short-circuit — the exam is legitimately submitted and the change is saved.
        studentExam1.setSubmitted(true);
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", SubmitStudentExamRequests.of(studentExam1),
                HttpStatus.OK, null);
        assertStudentExam1HasSingleTextSubmissionWithTextAndIsSubmitted("Test2", true);

        // Change submission again
        submission.setText("Test3");
        submission.setSubmitted(false);

        // Subsequent calls are ignored because the DATABASE now marks the exam as submitted (the idempotent double-submit
        // guard), regardless of the client-supplied flag, and still return OK without persisting the new change.
        studentExam1.setSubmitted(false);
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", SubmitStudentExamRequests.of(studentExam1),
                HttpStatus.OK, null);
        assertStudentExam1HasSingleTextSubmissionWithTextAndIsSubmitted("Test2", true);
    }

    private void assertStudentExam1HasSingleTextSubmissionWithTextAndIsSubmitted(String content, Boolean submitted) {
        var fromDB = studentExamRepository.findWithExercisesParticipationsSubmissionsById(studentExam1.getId(), false).orElseThrow();
        assertThat(fromDB.isSubmitted()).isEqualTo(submitted);
        assertThat(fromDB.getExercises().getFirst().getStudentParticipations()).hasSize(1);
        assertThat(fromDB.getExercises().getFirst().getStudentParticipations().iterator().next().getSubmissions()).hasSize(1);
        assertThat(((TextSubmission) fromDB.getExercises().getFirst().getStudentParticipations().iterator().next().findLatestSubmission().orElseThrow()).getText())
                .isEqualTo(content);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSubmitStudentExam_notInTime() throws Exception {
        studentExam1.setSubmitted(false);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        // Forbidden because user tried to submit before start
        exam1.setStartDate(ZonedDateTime.now().plusHours(1));
        examRepository.save(exam1);
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", SubmitStudentExamRequests.of(studentExam1),
                HttpStatus.FORBIDDEN);
        // Forbidden because user tried to submit after end
        exam1.setStartDate(ZonedDateTime.now().minusHours(5));
        examRepository.save(exam1);
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", SubmitStudentExamRequests.of(studentExam1),
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSubmitStudentExam_manipulatedUserInBodyIsIgnored() throws Exception {
        studentExam1.setSubmitted(false);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        // The submit body no longer carries a user field: ownership is derived from the persisted student exam (owned by
        // student1, the authenticated user), not from a client claim. A body that still claims a different user (a stale
        // full-entity body from before the DTO rollout) is deserialized ignoring that field, so the request succeeds and
        // the DB ownership stays student1. Cross-user submission is rejected by DB truth in testSubmitExamOtherUser_forbidden.
        User student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        studentExam1.setUser(student2);
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", SubmitStudentExamRequests.of(studentExam1),
                HttpStatus.OK, null);

        studentExam1 = studentExamRepository.findByIdElseThrow(studentExam1.getId());
        assertThat(studentExam1.getUser()).isEqualTo(student1);
        assertThat(studentExam1.isSubmitted()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSubmitStudentExam() throws Exception {
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", SubmitStudentExamRequests.of(studentExam1),
                HttpStatus.OK, null);
        StudentExam submittedStudentExam = studentExamRepository.findById(studentExam1.getId()).orElseThrow();
        // Ensure that student exam has been marked as submitted
        assertThat(submittedStudentExam.isSubmitted()).isTrue();
        // Ensure that student exam has been set
        assertThat(submittedStudentExam.getSubmissionDate()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSubmitStudentExam_practiceExamRequiresConduction() throws Exception {
        createActivePracticeExam();
        String examUrl = "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId();
        assertThat(studentExamRepository.findByIdElseThrow(studentExamForPracticeExam1.getId()).getStartedDate()).isNull();

        request.post(examUrl + "/student-exams/submit", SubmitStudentExamRequests.of(studentExamForPracticeExam1), HttpStatus.FORBIDDEN);

        StudentExam unstartedStudentExam = studentExamRepository.findByIdElseThrow(studentExamForPracticeExam1.getId());
        assertThat(unstartedStudentExam.isSubmitted()).isFalse();
        assertThat(unstartedStudentExam.getSubmissionDate()).isNull();
        assertThat(unstartedStudentExam.getStartedDate()).isNull();

        request.postWithResponseBody(examUrl + "/student-exams/" + studentExamForPracticeExam1.getId() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.OK);
        request.postWithoutLocation(examUrl + "/student-exams/submit", SubmitStudentExamRequests.of(studentExamForPracticeExam1), HttpStatus.OK, null);

        StudentExam submittedStudentExam = studentExamRepository.findByIdElseThrow(studentExamForPracticeExam1.getId());
        assertThat(submittedStudentExam.getStartedDate()).isNotNull();
        assertThat(submittedStudentExam.isSubmitted()).isTrue();
        assertThat(submittedStudentExam.getSubmissionDate()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSubmitStudentExam_practiceExamTriggersBuilds() throws Exception {
        createActivePracticeExam();
        ExamFactory.generateExerciseGroup(true, practiceExam1);
        practiceExam1 = examRepository.save(practiceExam1);
        ProgrammingExercise programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToExam(practiceExam1, 0);

        studentExamForPracticeExam1.addExercise(programmingExercise);
        // the submission window of a practice exam attempt is derived from its start date, so the attempt has to be started before it is handed in
        studentExamForPracticeExam1.setStartedAndStartDate(ZonedDateTime.now());
        studentExamForPracticeExam1 = studentExamRepository.saveWithStartAndHandIn(studentExamForPracticeExam1);
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        ProgrammingSubmission submission = new ProgrammingSubmission();
        programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, submission, TEST_PREFIX + "student1");

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(studentExamForPracticeExam1), HttpStatus.OK, null);

        StudentExam submittedStudentExam = studentExamRepository.findById(studentExamForPracticeExam1.getId()).orElseThrow();
        assertThat(submittedStudentExam.isSubmitted()).isTrue();

        verify(programmingTriggerService, timeout(60000)).triggerBuildForParticipations(List.of(participation));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitExamOtherUser_forbidden() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();

        // make sure the exam is generally accessible
        exam2.setStartDate(ZonedDateTime.now().plusMinutes(4));
        exam2 = examRepository.save(exam2);

        userUtilService.changeUser(TEST_PREFIX + "student1");
        var studentExamResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);
        // use a different user
        userUtilService.changeUser(TEST_PREFIX + "student2");
        request.post("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit", new SubmitStudentExamDTO(studentExamResponse.id(), null),
                HttpStatus.FORBIDDEN);
        deleteExamWithInstructor(exam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testgetExamTooEarly_forbidden() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(true, true, 1).getFirst();

        userUtilService.changeUser(TEST_PREFIX + "student1");

        request.postWithResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
    }

    private List<StudentParticipation> findNonQuizParticipations(StudentExam attempt) {
        var exercises = attempt.getExercises().stream().filter(exercise -> !(exercise instanceof QuizExercise)).toList();
        return studentParticipationRepository.findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(attempt.getUser().getId(), exercises);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAssessUnsubmittedStudentExams() throws Exception {
        prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(10));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(8));
        exam2 = examRepository.save(exam2);

        // Verify that unsubmitted exercises exist before automatic assessment
        ExamChecklistDTO examChecklistDTO = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/statistics", HttpStatus.OK, ExamChecklistDTO.class);
        assertThat(examChecklistDTO.existsUnsubmittedExercises()).isTrue();

        request.postWithoutLocation("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/assess-unsubmitted-and-empty-student-exams",
                Optional.empty(), HttpStatus.OK, null);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        Set<StudentExam> unsubmittedStudentExams = studentExamRepository.findAllUnsubmittedWithExercisesByExamId(exam2.getId());
        for (var studentExam : unsubmittedStudentExams) {
            for (var studentParticipation : findNonQuizParticipations(studentExam)) {
                if (studentParticipation.findLatestSubmission().isPresent()) {
                    var result = studentParticipation.findLatestSubmission().get().getLatestResult();
                    assertThat(result).isNotNull();
                    assertThat(result.getScore()).isZero();
                    assertThat(result.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
                    result = resultRepository.findByIdWithEagerFeedbacks(result.getId()).orElseThrow();
                    assertThat(result.getFeedbacks()).extracting(Feedback::getDetailText).containsExactly("You did not submit your exam");
                }
                else {
                    fail("StudentParticipation which is part of an unsubmitted StudentExam contains no submission or result after automatic assessment of unsubmitted student exams call.");
                }
            }
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAutomaticExamFeedbackPreservesResultCreatedAfterSubmissionWasLoaded() throws Exception {
        var studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();
        var participation = studentParticipationRepository
                .findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(studentExam.getUser().getId(), studentExam.getExercises()).stream()
                .filter(candidate -> candidate.getExercise() instanceof TextExercise).findFirst().orElseThrow();
        var submission = participation.findLatestSubmission().orElseThrow();
        assertThat(submission.getResults()).isEmpty();
        assertThat(submission.isSubmitted()).isFalse();

        // The tutor commits after the exam assessment loaded the submission.
        var tutorResult = new Result();
        tutorResult.setSubmission(submission);
        tutorResult.setExerciseId(participation.getExercise().getId());
        tutorResult.setCorrectionRound(0);
        tutorResult.setAssessmentType(AssessmentType.MANUAL);
        long tutorResultId = resultRepository.save(tutorResult).getId();

        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        submissionService.assessMissingExamWork(List.of(participation), instructor, "Empty submission", 1);
        var submissionAfterOccupiedRound = submissionRepository.findByIdWithResultsElseThrow(submission.getId());
        assertThat(submissionAfterOccupiedRound.isSubmitted()).isTrue();
        assertThat(submissionAfterOccupiedRound.getResults()).extracting(Result::getId).containsExactly(tutorResultId);

        submissionService.assessMissingExamWork(List.of(participation), instructor, "Empty submission", 2);

        var storedSubmission = submissionRepository.findByIdWithResultsElseThrow(submission.getId());
        assertThat(storedSubmission.isSubmitted()).isTrue();
        assertThat(storedSubmission.getResults()).hasSize(2);
        assertThat(storedSubmission.getResultForCorrectionRound(0).getId()).isEqualTo(tutorResultId);
        var automaticResult = resultRepository.findByIdWithEagerFeedbacks(storedSubmission.getResultForCorrectionRound(1).getId()).orElseThrow();
        assertThat(automaticResult.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        assertThat(automaticResult.getFeedbacks()).extracting(Feedback::getDetailText).containsExactly("Empty submission");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAssessUnsubmittedStudentExamsForMultipleCorrectionRounds() throws Exception {
        prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);
        exam2.setNumberOfCorrectionRoundsInExam(2);
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(10));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(8));
        exam2.setWorkingTime(2 * 60);
        exam2 = examRepository.save(exam2);

        queryInterceptor.startQueryCount();
        request.postWithoutLocation("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/assess-unsubmitted-and-empty-student-exams",
                Optional.empty(), HttpStatus.OK, null);
        assertBatchedExamAssessment();
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        Set<StudentExam> unsubmittedStudentExams = studentExamRepository.findAllUnsubmittedWithExercisesByExamId(exam2.getId());
        for (var studentExam : unsubmittedStudentExams) {
            for (var studentParticipation : findNonQuizParticipations(studentExam)) {
                if (studentParticipation.findLatestSubmission().isPresent()) {
                    assertThat(studentParticipation.findLatestSubmission().get().getResults()).isNotNull().hasSize(exam2.getNumberOfCorrectionRoundsInExam());
                    for (var result : studentParticipation.findLatestSubmission().get().getResults()) {
                        assertThat(result).isNotNull();
                        assertThat(result.getScore()).isZero();
                        assertThat(result.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
                        result = resultRepository.findByIdWithEagerFeedbacks(result.getId()).orElseThrow();
                        assertThat(result.getFeedbacks()).extracting(Feedback::getDetailText).containsExactly("You did not submit your exam");
                    }
                }
                else {
                    fail("StudentParticipation which is part of an unsubmitted StudentExam contains no submission or result after automatic assessment of unsubmitted student exams call.");
                }
            }
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAssessEmptyExamSubmissions() throws Exception {
        final var studentExams = prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);

        // submit student exam with empty submissions
        for (final var studentExam : studentExams) {
            studentExam.setSubmitted(true);
            studentExam.setSubmissionDate(ZonedDateTime.now());
            studentExamRepository.saveWithStartAndHandIn(studentExam);
        }
        // this test should be after the end date of the exam
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(10));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(7));
        exam2.setWorkingTime(3 * 60);
        examRepository.save(exam2);

        request.postWithoutLocation("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/assess-unsubmitted-and-empty-student-exams",
                Optional.empty(), HttpStatus.OK, null);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        for (var studentExam : studentExams) {
            for (var studentParticipation : findNonQuizParticipations(studentExam)) {
                if (studentParticipation.findLatestSubmission().isPresent()) {
                    var result = studentParticipation.findLatestSubmission().get().getLatestResult();
                    assertThat(result).isNotNull();
                    assertThat(result.getScore()).isZero();
                    assertThat(result.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
                    result = resultRepository.findByIdWithEagerFeedbacks(result.getId()).orElseThrow();
                    assertThat(result.getFeedbacks()).extracting(Feedback::getDetailText).containsExactly("Empty submission");
                }
                else {
                    fail("StudentParticipation which is part of an unsubmitted StudentExam contains no submission or result after automatic assessment of unsubmitted student exams call.");
                }
            }
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAssessEmptyExamSubmissionsForMultipleCorrectionRounds() throws Exception {
        final var studentExams = prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);

        // submit student exam with empty submissions
        for (final var studentExam : studentExams) {
            studentExam.setSubmitted(true);
            studentExam.setSubmissionDate(ZonedDateTime.now());
            studentExamRepository.saveWithStartAndHandIn(studentExam);
        }
        // this test should be after the end date of the exam
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(10));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(7));
        exam2.setNumberOfCorrectionRoundsInExam(2);
        examRepository.save(exam2);

        queryInterceptor.startQueryCount();
        request.postWithoutLocation("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/assess-unsubmitted-and-empty-student-exams",
                Optional.empty(), HttpStatus.OK, null);
        assertBatchedExamAssessment();
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        for (var studentExam : studentExams) {
            for (var studentParticipation : findNonQuizParticipations(studentExam)) {
                if (studentParticipation.findLatestSubmission().isPresent()) {
                    assertThat(studentParticipation.findLatestSubmission().get().getResults()).isNotNull().hasSize(exam2.getNumberOfCorrectionRoundsInExam());
                    for (var result : studentParticipation.findLatestSubmission().get().getResults()) {
                        assertThat(result).isNotNull();
                        assertThat(result.getScore()).isZero();
                        assertThat(result.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
                        result = resultRepository.findByIdWithEagerFeedbacks(result.getId()).orElseThrow();
                        assertThat(result.getFeedbacks()).extracting(Feedback::getDetailText).containsExactly("Empty submission");
                    }
                }
                else {
                    fail("StudentParticipation which is part of an unsubmitted StudentExam contains no submission or result after automatic assessment of unsubmitted student exams call.");
                }
            }
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAssessUnsubmittedStudentExams_forbidden() throws Exception {
        prepareStudentExamsForConduction(false, true, 1);
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(3));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(1));
        exam2 = examRepository.save(exam2);

        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        request.postWithoutLocation("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/assess-unsubmitted-and-empty-student-exams", null,
                HttpStatus.FORBIDDEN, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAssessUnsubmittedStudentExams_badRequest() throws Exception {
        prepareStudentExamsForConduction(false, true, 1);
        exam2 = examRepository.save(exam2);

        request.postWithoutLocation("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/assess-unsubmitted-and-empty-student-exams", null,
                HttpStatus.BAD_REQUEST, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAssessExamWithSubmissionResult() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();

        // this test should be after the end date of the exam
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(3));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(1));
        examRepository.save(exam2);

        userUtilService.changeUser(studentExam.getUser().getLogin());
        var studentExamResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);
        Map<Long, SubmitExamSubmissionDTO> newSubmissions = new HashMap<>();
        for (var exercise : studentExamResponse.exercises()) {
            createSubmission(exercise.base().exerciseType()).ifPresent(submission -> newSubmissions.put(participation(exercise).base().id(), submission));
        }

        request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(studentExamResponse, newSubmissions), HttpStatus.OK);

        // check that the result was not injected and that the student exam was still submitted correctly

        var studentExamDatabase = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(studentExamDatabase.submitted()).isTrue();
        assertThat(studentExamDatabase.submissionDate()).isNotNull();
        for (var exercise : studentExamDatabase.exercises()) {
            var submissions = participation(exercise).base().submissions();
            if (submissions != null) {
                assertThat(submissions).allSatisfy(submission -> assertThat(submission.base().results()).isNullOrEmpty());
            }
        }
        deleteExamWithInstructor(exam1);
    }

    private static Optional<SubmitExamSubmissionDTO> createSubmission(ExerciseType exerciseType) {
        return switch (exerciseType) {
            case PROGRAMMING -> Optional.of(new ProgrammingExamSubmissionDTO(null));
            case TEXT -> Optional.of(new TextExamSubmissionDTO(null, null, null));
            case MODELING -> Optional.of(new ModelingExamSubmissionDTO(null, null, null));
            case QUIZ -> Optional.of(new QuizExamSubmissionDTO(null, Set.of()));
            case FILE_UPLOAD -> Optional.empty();
        };
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitStudentExam_early() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();

        userUtilService.changeUser(studentExam.getUser().getLogin());
        var studentExamResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);
        final List<ProgrammingExerciseForConductionDTO> exercisesToBeLocked = new ArrayList<>();
        final List<ProgrammingParticipationFieldsForConductionDTO> studentProgrammingParticipations = new ArrayList<>();

        for (var exercise : studentExamResponse.exercises()) {
            var participation = participation(exercise);
            if (exercise.base().exerciseType() == ExerciseType.PROGRAMMING) {
                studentProgrammingParticipations.add(participation.programmingParticipation());
                exercisesToBeLocked.add(exercise.programmingExercise());
            }
        }

        // submit early
        request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(studentExamResponse), HttpStatus.OK);
        var submittedStudentExam = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExamResponse.id() + "/summary",
                HttpStatus.OK, StudentExamForSummaryDTO.class);
        assertThat(submittedStudentExam.submitted()).isTrue();
        assertThat(submittedStudentExam.submissionDate()).isNotNull();

        // assert that all repositories of programming exercises have been locked
        assertThat(exercisesToBeLocked).hasSameSizeAs(studentProgrammingParticipations);
        deleteExamWithInstructor(exam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStudentExamForSummary_examSummaryPublicationDate() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();

        // configure a submission-overview publication date far in the future before the student conducts the exam
        exam2.setPublishResultsDate(null);
        exam2.setExamSummaryPublicationDate(ZonedDateTime.now().plusDays(1));
        exam2 = examRepository.save(exam2);

        final String conductionUrl = "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction";
        final String summaryUrl = "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/summary";

        userUtilService.changeUser(studentExam.getUser().getLogin());
        // a student who has NOT submitted yet must still be able to fetch the conduction even though the summary is not published yet (the gate must not break ongoing exams)
        var studentExamResponse = request.postWithResponseBody(conductionUrl, null, StudentExamForConductionDTO.class, HttpStatus.OK);
        // submit early so the summary would generally be accessible (it only requires the student exam to be submitted)
        request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(studentExamResponse), HttpStatus.OK);

        // 1) summary publication date in the future: the submitted student may NOT access the summary yet, and must not be able to re-fetch the exam content via conduction either
        request.get(summaryUrl, HttpStatus.FORBIDDEN, StudentExamForSummaryDTO.class);
        request.postWithResponseBody(conductionUrl, null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);

        // 2) summary publication date in the past: the student may access the summary
        exam2.setExamSummaryPublicationDate(ZonedDateTime.now().minusMinutes(1));
        exam2 = examRepository.save(exam2);
        var summary = request.get(summaryUrl, HttpStatus.OK, StudentExamForSummaryDTO.class);
        assertThat(summary.submitted()).isTrue();

        // 3) summary publication date still in the future, but results are already published: the summary is available as a safeguard
        exam2.setExamSummaryPublicationDate(ZonedDateTime.now().plusDays(1));
        exam2.setPublishResultsDate(ZonedDateTime.now().minusMinutes(1));
        exam2 = examRepository.save(exam2);
        request.get(summaryUrl, HttpStatus.OK, StudentExamForSummaryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitStudentExam_realistic() throws Exception {
        List<StudentExam> studentExams = prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);

        List<StudentExamForConductionDTO> studentExamsAfterStart = new ArrayList<>();
        Map<Long, SubmitExamSubmissionDTO> answersByParticipationId = new HashMap<>();
        for (var studentExam : studentExams) {
            userUtilService.changeUser(studentExam.getUser().getLogin());
            var studentExamResponse = request.postWithResponseBody(
                    "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                    StudentExamForConductionDTO.class, HttpStatus.OK);

            for (var exercise : studentExamResponse.exercises()) {
                answersByParticipationId.put(participation(exercise).base().id(), saveSubmissionByExerciseType(exercise));
            }

            studentExamsAfterStart.add(studentExamResponse);
        }

        // now we change to the point of time when the student exam needs to be submitted
        // IMPORTANT NOTE: this needs to be configured in a way that the individual student exam ended, but we are still in the grace period time
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(3));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(1));
        exam2 = examRepository.save(exam2);

        jenkinsRequestMockProvider.reset();

        for (var studentExam : studentExamsAfterStart) {
            for (var exercise : studentExam.exercises()) {
                if (exercise.base().exerciseType() == ExerciseType.PROGRAMMING) {
                    // do another programming submission to check if the StudentExam after submit contains the new commit hash
                    var latestCommitHash = commitNewFileToParticipationRepo(participation(exercise));
                    programmingUpdatedCommitHashes.put(participation(exercise).base().id(), latestCommitHash);
                    userUtilService.changeUser(studentExam.user().login());
                    triggerBuild(exercise);
                    // do not add programming submission to participation, because we want to simulate, that the latest submission is not present
                }
            }
        }

        List<StudentExamForSummaryDTO> studentExamsAfterFinish = new ArrayList<>();
        for (var studentExamAfterStart : studentExamsAfterStart) {
            userUtilService.changeUser(studentExamAfterStart.user().login());
            request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit",
                    SubmitStudentExamRequests.of(studentExamAfterStart, answersByParticipationId), HttpStatus.OK);
            var studentExamFinished = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExamAfterStart.id() + "/summary",
                    HttpStatus.OK, StudentExamForSummaryDTO.class);
            assertThat(studentExamFinished.exercises()).extracting(exercise -> exercise.base().id())
                    .containsExactlyInAnyOrderElementsOf(studentExamAfterStart.exercises().stream().map(exercise -> exercise.base().id()).toList());
            // Check that all text/quiz/modeling submissions were saved and that submitted versions were created
            for (var exercise : studentExamFinished.exercises()) {
                var participationId = participation(exercise).base().id();
                var submissionAfterFinish = submission(exercise);
                var answer = answersByParticipationId.get(participationId);
                assertThat(answer).as("answer recorded for participation %s", participationId).isNotNull();

                switch (exercise.base().exerciseType()) {
                    case MODELING, TEXT, QUIZ -> {
                        assertThat(submissionAfterFinish.base().id()).isEqualTo(answer.id());
                        assertVersionedSubmission(answer);
                        assertVersionedSubmission(submissionAfterFinish);
                    }
                    case PROGRAMMING -> {
                        var expectedInitialHash = programmingInitialCommitHashes.get(participationId);
                        assertThat(expectedInitialHash).as("initial commit hash recorded for participation %s", participationId).isNotNull();
                        assertThat(programmingSubmissionRepository.findById(answer.id()).orElseThrow().getCommitHash()).isEqualTo(expectedInitialHash);
                        var expectedUpdatedHash = programmingUpdatedCommitHashes.get(participationId);
                        assertThat(expectedUpdatedHash).as("updated commit hash recorded for participation %s", participationId).isNotNull();
                        assertThat(submissionAfterFinish.programmingSubmission().commitHash()).isEqualTo(expectedUpdatedHash);
                    }
                    case FILE_UPLOAD -> {
                    }
                }
            }

            studentExamsAfterFinish.add(studentExamFinished);

            assertThat(studentExamFinished.submitted()).isTrue();
            assertThat(studentExamFinished.submissionDate()).isNotNull();
        }
        assertThat(studentExamsAfterFinish).hasSize(studentExamsAfterStart.size());

        deleteExamWithInstructor(exam1);
    }

    /**
     * Wire-contract guard for the exam conduction -> hand-in round trip.
     * <p>
     * The exam-taking client fetches the conduction response, keeps it typed as the full {@code StudentExam} model, and
     * later builds the hand-in body from it via {@code toSubmitStudentExamDTO}, which reads exactly
     * {@code exercises[].id}, {@code studentParticipations[].id} and {@code submissions[].{id, submissionExerciseType}}
     * plus the per-type content (text+language / model+explanationText / submittedAnswers). This test reproduces that
     * exact walk against the <em>raw JSON</em> the conduction endpoint returns: it asserts every id path the client
     * mapper depends on is present on the wire, then builds the slim submit body from those wire ids (injecting the
     * last-second answers a student would enter), posts it, and fresh-queries the database to prove the text, modeling
     * and quiz content survived the round trip.
     * <p>
     * Unlike the other submit tests, this one never echoes the full conduction entity back to the submit endpoint and
     * never saves through the dedicated per-exercise submission endpoints — the content reaches the server only through
     * the slim body assembled from the wire. That makes it the regression guard for the conduction-response DTO
     * migration: if a migrated conduction projection drops any id path the client mapper reads, the slim body can no
     * longer be assembled (the id assertions fail) or the content no longer round-trips.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testConductionWireToSlimSubmitBodyRoundTripPersistsContent() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();
        User student = studentExam.getUser();
        userUtilService.changeUser(student.getLogin());

        final HttpHeaders headers = getHttpHeadersForExamSession();
        // 1. Fetch the conduction response as the raw JSON the client receives.
        JsonNode conductionWire = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null, JsonNode.class, HttpStatus.OK,
                headers);
        assertThat(conductionWire.hasNonNull("id")).as("conduction wire carries the student exam id").isTrue();
        assertThat(conductionWire.get("exercises")).as("conduction wire carries exercises").isNotNull();

        final String expectedText = "Round-trip text " + UUID.randomUUID();
        final String expectedModel = "{\"element\":\"round-trip model\"}";
        final String expectedExplanation = "Round-trip explanation";

        // 2. Build the slim submit body exactly as the client's toSubmitStudentExamDTO mapper does, reading only the wire
        // ids the mapper reads and injecting the per-type content a student would have entered.
        JsonMapper mapper = request.getObjectMapper();
        ObjectNode submitBody = mapper.createObjectNode();
        submitBody.put("id", conductionWire.get("id").asLong());
        ArrayNode submitExercises = submitBody.putArray("exercises");

        Long textSubmissionId = null;
        Long modelingSubmissionId = null;
        Long quizSubmissionId = null;
        Long mcQuestionId = null;
        Long mcOptionId = null;
        Set<String> submissionTypes = new HashSet<>();

        for (JsonNode exercise : conductionWire.get("exercises")) {
            assertThat(exercise.hasNonNull("id")).as("conduction wire exercise carries an id").isTrue();
            ObjectNode slimExercise = submitExercises.addObject();
            slimExercise.put("id", exercise.get("id").asLong());
            ArrayNode slimParticipations = slimExercise.putArray("studentParticipations");

            JsonNode wireParticipations = exercise.get("studentParticipations");
            if (wireParticipations == null) {
                continue;
            }
            for (JsonNode participation : wireParticipations) {
                assertThat(participation.hasNonNull("id")).as("conduction wire participation carries an id").isTrue();
                ObjectNode slimParticipation = slimParticipations.addObject();
                slimParticipation.put("id", participation.get("id").asLong());
                ArrayNode slimSubmissions = slimParticipation.putArray("submissions");

                JsonNode wireSubmissions = participation.get("submissions");
                if (wireSubmissions == null) {
                    continue;
                }
                for (JsonNode submission : wireSubmissions) {
                    String type = submission.path("submissionExerciseType").asString(null);
                    ObjectNode slimSubmission = slimSubmissions.addObject();
                    if (submission.hasNonNull("id")) {
                        slimSubmission.put("id", submission.get("id").asLong());
                    }
                    if (type != null) {
                        slimSubmission.put("submissionExerciseType", type);
                    }
                    if (type == null) {
                        continue;
                    }
                    submissionTypes.add(type);
                    switch (type) {
                        case "text" -> {
                            assertThat(submission.hasNonNull("id")).as("conduction wire text submission carries an id").isTrue();
                            textSubmissionId = submission.get("id").asLong();
                            slimSubmission.put("text", expectedText);
                        }
                        case "modeling" -> {
                            assertThat(submission.hasNonNull("id")).as("conduction wire modeling submission carries an id").isTrue();
                            modelingSubmissionId = submission.get("id").asLong();
                            slimSubmission.put("model", expectedModel);
                            slimSubmission.put("explanationText", expectedExplanation);
                        }
                        case "quiz" -> {
                            assertThat(submission.hasNonNull("id")).as("conduction wire quiz submission carries an id").isTrue();
                            quizSubmissionId = submission.get("id").asLong();
                            JsonNode questions = exercise.get("quizQuestions");
                            assertThat(questions).as("conduction wire quiz exercise carries quizQuestions").isNotNull();
                            ArrayNode answers = slimSubmission.putArray("submittedAnswers");
                            for (JsonNode question : questions) {
                                if ("multiple-choice".equals(question.path("type").asString()) && mcQuestionId == null) {
                                    JsonNode options = question.get("answerOptions");
                                    assertThat(options).as("conduction wire MC question carries answerOptions").isNotNull();
                                    assertThat(options.isEmpty()).as("conduction wire MC question exposes at least one option").isFalse();
                                    mcQuestionId = question.get("id").asLong();
                                    mcOptionId = options.get(0).get("id").asLong();
                                    ObjectNode answer = answers.addObject();
                                    answer.put("type", "multiple-choice");
                                    answer.putObject("quizQuestion").put("id", mcQuestionId);
                                    answer.putArray("selectedOptions").addObject().put("id", mcOptionId);
                                }
                            }
                        }
                        default -> {
                            // programming / file-upload carry no content the hand-in persists
                        }
                    }
                }
            }
        }

        assertThat(textSubmissionId).as("conduction wire exposed a text submission").isNotNull();
        assertThat(quizSubmissionId).as("conduction wire exposed a quiz submission").isNotNull();
        assertThat(mcOptionId).as("conduction wire exposed an MC question with a selectable option").isNotNull();

        // The conduction wire carries no programming submission, so the client sends none.
        assertThat(submissionTypes).as("submission types in the slim body").containsExactlyInAnyOrder("text", "modeling", "quiz", "file-upload");
        assertValid(SUBMIT_REQUEST, submitBody);

        // 3. Post the slim body — the exact shape the client assembles from the conduction wire.
        request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit", submitBody, HttpStatus.OK);

        // 4. Fresh-query the database and assert the last-second content survived the round trip.
        StudentExam persisted = studentExamRepository.findById(studentExam.getId()).orElseThrow();
        assertThat(persisted.isSubmitted()).as("student exam is marked submitted after hand-in").isTrue();

        TextSubmission persistedText = (TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow();
        assertThat(persistedText.getText()).as("text hand-in content persisted from the slim body").isEqualTo(expectedText);

        if (modelingSubmissionId != null) {
            ModelingSubmission persistedModel = (ModelingSubmission) submissionRepository.findById(modelingSubmissionId).orElseThrow();
            assertThat(persistedModel.getModel()).as("modeling hand-in content persisted from the slim body").isEqualTo(expectedModel);
            assertThat(persistedModel.getExplanationText()).as("modeling explanation persisted from the slim body").isEqualTo(expectedExplanation);
        }

        QuizSubmission persistedQuiz = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(quizSubmissionId);
        assertThat(persistedQuiz.getSubmittedAnswers()).as("quiz hand-in answers persisted from the slim body").isNotEmpty();
        var mcAnswer = persistedQuiz.getSubmittedAnswers().stream().filter(answer -> answer instanceof MultipleChoiceSubmittedAnswer)
                .map(answer -> (MultipleChoiceSubmittedAnswer) answer).findFirst().orElseThrow();
        final Long expectedOptionId = mcOptionId;
        assertThat(mcAnswer.getSelectedOptions()).as("MC selected option persisted from the slim body").anyMatch(option -> expectedOptionId.equals(option.getId()));

        deleteExamWithInstructor(exam1);
    }

    /**
     * Validates each quiz question against the projection it must match. The enclosing anyOf also accepts a question through the other
     * projection, so it cannot check this alone.
     */
    private static void assertQuizQuestionsMatch(JsonNode studentExamWire, String projection) {
        Set<String> types = new HashSet<>();
        for (JsonNode exercise : studentExamWire.get("exercises")) {
            for (JsonNode question : exercise.path("quizQuestions")) {
                assertValid(projection, question);
                types.add(question.get("type").asString());
            }
        }
        assertThat(types).as("quiz question types").containsExactlyInAnyOrder("multiple-choice", "drag-and-drop", "short-answer");
    }

    /** Saves an answer as the student does during the exam and returns the submission that the client hands in for this exercise. */
    private SubmitExamSubmissionDTO saveSubmissionByExerciseType(ExamExerciseForConductionDTO exercise) throws Exception {
        return switch (exercise.base().exerciseType()) {
            case PROGRAMMING -> {
                long participationId = participation(exercise).base().id();
                Optional<ProgrammingSubmission> programmingSubmission = triggerBuild(exercise);
                assertThat(programmingSubmission).isPresent();
                programmingInitialCommitHashes.put(participationId, programmingSubmission.get().getCommitHash());
                yield new ProgrammingExamSubmissionDTO(programmingSubmission.get().getId());
            }
            case MODELING -> {
                var answer = saveModel(exercise, "This is a new model", "This is an explanation");
                var savedModelingSubmission = request.get("/api/modeling/participations/" + participation(exercise).base().id() + "/latest-modeling-submission", HttpStatus.OK,
                        ModelingSubmissionResponseDTO.class);
                // check that the submission was saved
                assertThat(savedModelingSubmission.model()).isEqualTo(answer.model());
                // check that a submitted version was created
                assertVersionedSubmission(answer);
                yield answer;
            }
            case TEXT -> {
                var answer = saveText(exercise, "New Text");
                var savedTextSubmission = (TextSubmission) submissionRepository.findById(answer.id()).orElseThrow();
                // check that the submission was saved
                assertThat(savedTextSubmission.getText()).isEqualTo(answer.text());
                // check that a submitted version was created
                assertVersionedSubmission(answer);
                yield answer;
            }
            case QUIZ -> {
                assertThat(quizQuestions(exercise)).hasSize(3).allSatisfy(StudentExamIntegrationTest::assertContainsNoSolution);
                yield submitQuizInExam(exercise);
            }
            case FILE_UPLOAD -> new FileUploadExamSubmissionDTO(submission(exercise).base().id());
        };
    }

    private Optional<ProgrammingSubmission> triggerBuild(ExamExerciseForConductionDTO programmingExercise) throws Exception {
        var participation = participation(programmingExercise);
        jenkinsRequestMockProvider.reset();
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExercise.programmingExercise().projectKey(), participation.programmingParticipation().buildPlanId(), false);
        request.postWithoutLocation("/api/programming/programming-submissions/" + participation.base().id() + "/trigger-build", null, HttpStatus.OK, new HttpHeaders());
        return programmingSubmissionRepository.findFirstByParticipationIdOrderBySubmissionDateDesc(participation.base().id());
    }

    private TextExamSubmissionDTO saveText(ExamExerciseForConductionDTO textExercise, String text) throws Exception {
        var submission = submission(textExercise).base();
        request.put("/api/text/exercises/" + textExercise.base().id() + "/text-submissions", new TextSubmissionRequestDTO(submission.id(), text, null, submission.submitted()),
                HttpStatus.OK);
        return new TextExamSubmissionDTO(submission.id(), text, null);
    }

    private ModelingExamSubmissionDTO saveModel(ExamExerciseForConductionDTO modelingExercise, String model, String explanationText) throws Exception {
        var submission = submission(modelingExercise).base();
        request.put("/api/modeling/exercises/" + modelingExercise.base().id() + "/modeling-submissions",
                new ModelingSubmissionRequestDTO(submission.id(), model, explanationText, submission.submitted()), HttpStatus.OK);
        return new ModelingExamSubmissionDTO(submission.id(), model, explanationText);
    }

    private String commitNewFileToParticipationRepo(StudentParticipationForConductionDTO participation) throws Exception {
        LocalVCRepositoryUri repositoryUri = new LocalVCRepositoryUri(participation.programmingParticipation().repositoryUri());
        Path cloneDirectory = tempFileUtilService.createTempDirectory(tempPath, "student-repo-" + participation.base().id());
        Path remotePath = repositoryUri.getLocalRepositoryPath(localVCBasePath);
        try (Git git = Git.cloneRepository().setURI(remotePath.toUri().toString()).setDirectory(cloneDirectory.toFile()).call()) {
            String fileName = "update-" + UUID.randomUUID() + ".txt";
            FileUtils.writeStringToFile(cloneDirectory.resolve(fileName).toFile(), "updated content", java.nio.charset.StandardCharsets.UTF_8);
            git.add().addFilepattern(fileName).call();
            RevCommit commit = de.tum.cit.aet.artemis.localvc.service.GitService.commit(git).setMessage("Add " + fileName).call();
            git.push().call();
            return commit.getId().getName();
        }
        finally {
            RepositoryExportTestUtil.safeDeleteDirectory(cloneDirectory);
        }
    }

    private QuizExamSubmissionDTO submitQuizInExam(ExamExerciseForConductionDTO quizExercise) throws Exception {
        int dndDragItemIndex = 1;
        int dndLocationIndex = 2;
        String shortAnswerText = "New Short Answer Text";
        int saSpotIndex = 1;
        int mcSelectedOptionIndex = 0;
        var multipleChoice = firstQuizQuestion(quizExercise, MultipleChoiceQuizQuestionWithSolutionDTO.class);
        var dragAndDrop = firstQuizQuestion(quizExercise, DragAndDropQuizQuestionWithSolutionDTO.class);
        var shortAnswer = firstQuizQuestion(quizExercise, ShortAnswerQuizQuestionWithSolutionDTO.class);
        var answer = new QuizExamSubmissionDTO(submission(quizExercise).base().id(), Set.of(selectOptions(multipleChoice, List.of(mcSelectedOptionIndex)),
                dropItem(dragAndDrop, dndDragItemIndex, dndLocationIndex), fillSpot(shortAnswer, shortAnswerText, saSpotIndex)));

        // check that the submission was saved
        String answerPath = "$.submittedAnswers[?(@.quizQuestion.id == %s)]";
        request.performMvcRequest(put("/api/quiz/exercises/" + quizExercise.base().id() + "/submissions/exam").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new QuizSubmissionFromLiveClientDTO(answer.id(), answer.submittedAnswers())))).andExpect(status().isOk())
                .andExpect(jsonPath("$.submittedAnswers.length()").value(3))
                .andExpect(jsonPath(answerPath + ".selectedOptions[0].id", multipleChoice.quizQuestionBaseDTO().id())
                        .value(Math.toIntExact(answerOptionId(multipleChoice, mcSelectedOptionIndex))))
                .andExpect(jsonPath(answerPath + ".submittedTexts[0].text", shortAnswer.quizQuestionBaseDTO().id()).value(shortAnswerText))
                .andExpect(jsonPath(answerPath + ".submittedTexts[0].spot.id", shortAnswer.quizQuestionBaseDTO().id()).value(Math.toIntExact(spotId(shortAnswer, saSpotIndex))))
                .andExpect(
                        jsonPath(answerPath + ".mappings[0].dragItem.id", dragAndDrop.quizQuestionBaseDTO().id()).value(Math.toIntExact(dragItemId(dragAndDrop, dndDragItemIndex))))
                .andExpect(jsonPath(answerPath + ".mappings[0].dropLocation.id", dragAndDrop.quizQuestionBaseDTO().id())
                        .value(Math.toIntExact(dropLocationId(dragAndDrop, dndLocationIndex))));
        // check that a submitted version was created
        assertVersionedSubmission(answer);
        return answer;
    }

    private void assertVersionedSubmission(SubmitExamSubmissionDTO answer) {
        switch (answer) {
            case TextExamSubmissionDTO text -> assertVersionedContent(text.id(), text.text());
            case ModelingExamSubmissionDTO modeling -> assertVersionedContent(modeling.id(), "Model: " + modeling.model() + "; Explanation: " + modeling.explanationText());
            case QuizExamSubmissionDTO quiz -> assertVersionedQuizAnswers(quiz.id(), quiz.submittedAnswers().stream().map(submittedAnswer -> switch (submittedAnswer) {
                case MultipleChoiceSubmittedAnswerFromLiveClientDTO ignored -> "multiple-choice";
                case DragAndDropSubmittedAnswerFromLiveClientDTO ignored -> "drag-and-drop";
                case ShortAnswerSubmittedAnswerFromLiveClientDTO ignored -> "short-answer";
            }).toList());
            case ProgrammingExamSubmissionDTO ignored -> fail("Programming submissions have no versions");
            case FileUploadExamSubmissionDTO ignored -> fail("The hand-in of a file upload submission has no content");
        }
    }

    private void assertVersionedSubmission(SubmissionForConductionDTO submission) {
        long id = submission.base().id();
        switch (submission.base().submissionExerciseType()) {
            case "text" -> assertVersionedContent(id, submission.textSubmission().text());
            case "modeling" ->
                assertVersionedContent(id, "Model: " + submission.modelingSubmission().model() + "; Explanation: " + submission.modelingSubmission().explanationText());
            case "quiz" -> assertVersionedQuizAnswers(id,
                    submission.quizSubmission().submittedAnswers().stream().map(submittedAnswer -> submittedAnswer.quizQuestion().quizQuestionBaseDTO().type()).toList());
            default -> fail("Unexpected submission: " + submission);
        }
    }

    private SubmissionVersion findLatestVersion(long submissionId) {
        SecurityContextHolder.setContext(TestSecurityContextHolder.getContext());
        return submissionVersionRepository.findLatestVersion(submissionId).orElseThrow();
    }

    private void assertVersionedContent(long submissionId, String expectedContent) {
        assertThat(findLatestVersion(submissionId).getContent()).isEqualTo(expectedContent);
    }

    /**
     * The version content captures the student's submitted answers for audit purposes. What matters here is that it has
     * one JSON entry per submitted answer and that the question types line up; the content of a version and the
     * score/feedback/answer-specific assertions live in the dedicated quiz tests.
     */
    private void assertVersionedQuizAnswers(long submissionId, List<String> expectedQuestionTypes) {
        var version = findLatestVersion(submissionId);
        try {
            var versionTree = objectMapper.readTree(version.getContent());
            assertThat(versionTree.isArray()).as("version content must be a JSON array of submitted answers").isTrue();
            List<String> versionedQuestionTypes = new ArrayList<>();
            versionTree.forEach(node -> versionedQuestionTypes.add(node.path("quizQuestion").path("type").asString()));
            assertThat(versionedQuestionTypes).as("version must contain one entry per submitted answer, with the same question types as the submission")
                    .containsExactlyInAnyOrderElementsOf(expectedQuestionTypes);
        }
        catch (JacksonException e) {
            fail("Exception thrown while parsing versioned submission content", e);
        }
        assertThat(version.getSubmission().getId()).isEqualTo(submissionId);
    }

    private void addResultsToAllSubmissionsExceptQuizzes(StudentExamForSummaryDTO studentExam) {
        for (var exercise : studentExam.exercises()) {
            if (exercise.base().exerciseType() == ExerciseType.QUIZ) {
                continue;
            }
            Participation participation = studentParticipationRepository.findByIdElseThrow(participation(exercise).base().id());
            participationUtilService.addResultToSubmission(participation, submissionRepository.findByIdWithResultsElseThrow(submission(exercise).base().id()));
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStudentExamSummaryAsStudentBeforePublishResults_doFilter() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();
        SubmitStudentExamDTO handIn = addExamExerciseSubmissionsForUser(exam2, studentExam.getUser().getLogin(), studentExam);

        // now we change to the point of time when the student exam needs to be submitted
        // IMPORTANT NOTE: this needs to be configured in a way that the individual student exam ended, but we are still in the grace period time
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(3));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(1));
        exam2 = examRepository.save(exam2);

        // submitExam
        request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit", handIn, HttpStatus.OK);
        var studentExamFinished = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + handIn.id() + "/summary", HttpStatus.OK,
                StudentExamForSummaryDTO.class);

        // Add results to all exercise submissions
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        addResultsToAllSubmissionsExceptQuizzes(studentExamFinished);
        // evaluate quizzes
        request.postWithoutLocation("/api/exam/courses/" + exam2.getCourse().getId() + "/exams/" + exam2.getId() + "/student-exams/evaluate-quiz-exercises", null, HttpStatus.OK,
                new HttpHeaders());

        // user tries to access exam summary
        userUtilService.changeUser(studentExam.getUser().getLogin());
        var studentExamSummary = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        // check that all relevant information is visible to the student
        for (final var exercise : studentExamSummary.exercises()) {
            assertThat(submission(exercise).base().results()).isNullOrEmpty();

            if (exercise.base().exerciseType() == ExerciseType.QUIZ) {
                assertThat(quizQuestions(exercise)).hasSize(3);
                var quizSubmission = submission(exercise).quizSubmission();
                assertThat(quizSubmission.scoreInPoints()).isNull();
                assertThat(quizSubmission.submittedAnswers()).hasSize(3).allSatisfy(submittedAnswer -> {
                    assertThat(submittedAnswer.scoreInPoints()).isNull();
                    if (submittedAnswer instanceof ShortAnswerSubmittedAnswerAfterEvaluationDTO shortAnswer) {
                        assertThat(shortAnswer.shortAnswerSubmittedAnswer().submittedTexts()).allSatisfy(submittedText -> assertThat(submittedText.isCorrect()).isNull());
                    }
                    if (submittedAnswer.quizQuestion() != null) {
                        assertContainsNoSolution(submittedAnswer.quizQuestion());
                    }
                });
            }
        }
        deleteExamWithInstructor(exam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStudentExamSummaryAsStudentAfterPublishResults_dontFilter() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        // users tries to access exam summary after results are published
        userUtilService.changeUser(studentExam.getUser().getLogin());
        var studentExamSummary = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        // check that all relevant information is visible to the student
        for (final var exercise : studentExamSummary.exercises()) {
            assertThat(submission(exercise).base().results()).hasSize(1);

            if (exercise.base().exerciseType() == ExerciseType.QUIZ) {
                assertThat(quizQuestions(exercise)).hasSize(3);
                var quizSubmission = submission(exercise).quizSubmission();
                assertThat(quizSubmission.scoreInPoints()).isNotNull();
                assertThat(quizSubmission.submittedAnswers()).hasSize(3).allSatisfy(submittedAnswer -> {
                    assertThat(submittedAnswer.scoreInPoints()).isNotNull();
                    if (submittedAnswer instanceof ShortAnswerSubmittedAnswerAfterEvaluationDTO shortAnswer) {
                        assertThat(shortAnswer.shortAnswerSubmittedAnswer().submittedTexts()).allSatisfy(submittedText -> assertThat(submittedText.isCorrect()).isNotNull());
                    }
                    if (submittedAnswer.quizQuestion() != null) {
                        assertContainsSolution(submittedAnswer.quizQuestion());
                    }
                });
            }
        }
        deleteExamWithInstructor(exam1);
    }

    /**
     * Wire-contract guard for the SUMMARY path's exercise-level quiz questions once results are published.
     * <p>
     * After the publish-results date the quiz summary UI ({@code quiz-exam-summary}, rendered with
     * {@code showResult = resultsPublished}) reads the correct answers off the exercise-level quiz questions to show
     * which options were right/wrong. The pre-DTO wire stopped masking quizzes after the publish date, so it carried
     * these solutions; the DTO projection must do the same or the published student sees no right/wrong on the quiz
     * summary. This pins that the published {@code /summary} wire carries the multiple-choice {@code isCorrect} /
     * {@code explanation}, the drag-and-drop {@code correctMappings} and the short-answer {@code correctMappings} on the
     * exercise-level questions — the exact fields the summary UI needs. Uses a genuinely answered, published quiz
     * fixture, since a prior wire dump using a non-published / answer-less fixture is exactly how this regressed.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSummaryWireServesQuizSolutionsAfterPublishResults() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        userUtilService.changeUser(studentExam.getUser().getLogin());
        JsonNode summaryWire = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/summary", HttpStatus.OK,
                JsonNode.class);
        assertValid(SUMMARY_RESPONSE, summaryWire);
        assertQuizQuestionsMatch(summaryWire, QUIZ_QUESTION_WITH_SOLUTION);

        boolean sawQuiz = false;
        for (JsonNode exercise : summaryWire.get("exercises")) {
            JsonNode questions = exercise.get("quizQuestions");
            if (questions == null) {
                continue;
            }
            sawQuiz = true;
            assertThat(questions).hasSize(3);
            for (JsonNode question : questions) {
                switch (question.get("type").asString()) {
                    case "multiple-choice" -> {
                        assertThat(question.hasNonNull("explanation")).as("published summary MC question must carry its explanation").isTrue();
                        JsonNode options = question.get("answerOptions");
                        assertThat(options).as("published summary MC question keeps its answer options").isNotNull();
                        long correctOptions = 0;
                        boolean sawOptionExplanation = false;
                        for (JsonNode option : options) {
                            if (option.path("isCorrect").asBoolean(false)) {
                                correctOptions++;
                            }
                            sawOptionExplanation |= option.hasNonNull("explanation");
                        }
                        assertThat(correctOptions).as("published summary MC wire must reveal the correct answer option via isCorrect").isGreaterThanOrEqualTo(1);
                        assertThat(sawOptionExplanation).as("published summary MC options must carry their explanation").isTrue();
                    }
                    case "drag-and-drop" -> assertThat(question.path("correctMappings").isEmpty()).as("published summary DnD wire must carry correctMappings").isFalse();
                    case "short-answer" -> assertThat(question.path("correctMappings").isEmpty()).as("published summary SA wire must carry correctMappings").isFalse();
                    default -> {
                    }
                }
            }
        }
        assertThat(sawQuiz).as("published summary wire exposed a quiz exercise to check").isTrue();
        deleteExamWithInstructor(exam1);
    }

    /**
     * Security-sensitive counterpart to {@link #testSummaryWireServesQuizSolutionsAfterPublishResults()}: before the
     * publish-results date the {@code /summary} endpoint is reachable (it only requires the student exam to be
     * submitted), and the exercise-level quiz questions must stay solution-hidden exactly as during conduction. This
     * pins that the not-yet-published summary wire leaks neither the multiple-choice {@code isCorrect} /
     * {@code explanation} nor the drag-and-drop / short-answer {@code correctMappings} / {@code solutions}, so making
     * the summary publish-aware never regresses the pre-publish masking.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSummaryWireMasksQuizSolutionsBeforePublishResults() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();
        SubmitStudentExamDTO handIn = addExamExerciseSubmissionsForUser(exam2, studentExam.getUser().getLogin(), studentExam);

        // move to a point where the individual student exam has ended but is still in the grace period, so the student can submit
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(3));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(1));
        exam2 = examRepository.save(exam2);

        // submit as the student (addExamExerciseSubmissionsForUser already switched to the student user); results are NOT published
        request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit", handIn, HttpStatus.OK);

        JsonNode summaryWire = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + handIn.id() + "/summary", HttpStatus.OK,
                JsonNode.class);
        assertValid(SUMMARY_RESPONSE, summaryWire);
        assertQuizQuestionsMatch(summaryWire, QUIZ_QUESTION_WITHOUT_SOLUTION);

        boolean sawQuiz = false;
        for (JsonNode exercise : summaryWire.get("exercises")) {
            JsonNode questions = exercise.get("quizQuestions");
            if (questions == null) {
                continue;
            }
            sawQuiz = true;
            assertThat(questions).hasSize(3);
            for (JsonNode question : questions) {
                assertThat(question.has("explanation")).as("unpublished summary quiz question must not leak explanation").isFalse();
                switch (question.get("type").asString()) {
                    case "multiple-choice" -> {
                        for (JsonNode option : question.get("answerOptions")) {
                            assertThat(option.has("isCorrect")).as("unpublished summary MC option must not leak isCorrect").isFalse();
                            assertThat(option.has("explanation")).as("unpublished summary MC option must not leak explanation").isFalse();
                        }
                    }
                    case "drag-and-drop" -> assertThat(question.path("correctMappings").isEmpty()).as("unpublished summary DnD must not leak correctMappings").isTrue();
                    case "short-answer" -> {
                        assertThat(question.path("correctMappings").isEmpty()).as("unpublished summary SA must not leak correctMappings").isTrue();
                        assertThat(question.path("solutions").isEmpty()).as("unpublished summary SA must not leak solutions").isTrue();
                    }
                    default -> {
                    }
                }
            }
        }
        assertThat(sawQuiz).as("unpublished summary wire exposed a quiz exercise to mask-check").isTrue();

        // The detail projection follows the same publish gate (its summary consumers only render results once
        // published), so the not-yet-published instructor detail wire must stay solution-hidden too.
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        JsonNode detailWire = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + handIn.id(), HttpStatus.OK, JsonNode.class);
        assertExerciseWireMasksQuizSolutions(detailWire.get("studentExam").get("exercises"), "unpublished instructor detail");
        deleteExamWithInstructor(exam1);
    }

    /**
     * Test-run counterpart to {@link #testSummaryWireServesQuizSolutionsAfterPublishResults()}: test runs are exempt
     * from quiz masking (the server never strips their quiz solutions and the client's {@code resultsArePublished}
     * treats test runs as published immediately), so the test-run summary wire must carry the quiz solutions even
     * while the real exam's results are NOT yet published. Gating the summary projection only on
     * {@code areResultsPublishedYet()} regressed exactly this: an instructor finishing a test run saw no quiz
     * right/wrong on its summary.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testTestRunSummaryWireServesQuizSolutionsBeforePublishResults() throws Exception {
        var testRun = createTestRun();
        // pin the interesting state: the real exam's results are NOT published, only the test-run exemption applies
        testRunExam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        testRunExam = examRepository.save(testRunExam);

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var testRunResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, StudentExamForConductionDTO.class,
                HttpStatus.OK);
        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(testRunResponse), HttpStatus.OK, null);

        JsonNode summaryWire = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/" + testRun.getId() + "/summary",
                HttpStatus.OK, JsonNode.class);

        assertExerciseWireCarriesQuizSolutions(summaryWire.get("exercises"), "unpublished test-run summary");

        // The instructor test-run summary route resolves its student exam via the DETAIL endpoint (getStudentExam ->
        // StudentExamWithGradeDTO.studentExam), so the detail projection must apply the same test-run exemption.
        JsonNode detailWire = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/" + testRun.getId(), HttpStatus.OK,
                JsonNode.class);
        assertExerciseWireCarriesQuizSolutions(detailWire.get("studentExam").get("exercises"), "unpublished test-run detail");
    }

    /**
     * Regression for the reconstructed-participation merge. {@link de.tum.cit.aet.artemis.exam.service.StudentExamSubmitMapper}
     * hands {@code ExamQuizService.evaluateQuizParticipationsForTestRunAndPracticeExam} a participation carrying only the
     * fields the submit path needs (id, participant, exercise, testRun, INITIALIZED). Saving that id-bearing partial
     * entity merges it over the persisted row and wipes every column it does not carry.
     * <p>
     * The assertions re-read the row from the database after the hand-in has completed, so they see the persisted
     * columns rather than the warm in-memory object that would hide the clobber. {@code attempt} is the field that
     * tells repeated practice-exam attempts apart; test exams reach this same code path.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitKeepsPersistedQuizParticipationMetadata() throws Exception {
        var testRun = createTestRun();
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var testRunResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, StudentExamForConductionDTO.class,
                HttpStatus.OK);

        var quizExercise = firstExercise(testRunResponse.exercises(), ExerciseType.QUIZ);
        long participationId = participation(quizExercise).base().id();

        // stamp the persisted row with the metadata the reconstruction never carries; truncated to milliseconds so the
        // values survive the database round-trip exactly (PostgreSQL keeps microseconds, not nanoseconds)
        ZonedDateTime initializationDate = ZonedDateTime.now().minusHours(2).truncatedTo(ChronoUnit.MILLIS);
        ZonedDateTime individualDueDate = ZonedDateTime.now().plusHours(2).truncatedTo(ChronoUnit.MILLIS);
        StudentParticipation beforeSubmit = studentParticipationRepository.findById(participationId).orElseThrow();
        beforeSubmit.setInitializationDate(initializationDate);
        beforeSubmit.setIndividualDueDate(individualDueDate);
        beforeSubmit.setAttempt(3);
        beforeSubmit.setPresentationScore(7.0);
        beforeSubmit.setInitializationState(InitializationState.FINISHED);
        studentParticipationRepository.save(beforeSubmit);

        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(testRunResponse), HttpStatus.OK, null);

        StudentParticipation afterSubmit = studentParticipationRepository.findById(participationId).orElseThrow();
        assertThat(afterSubmit.getInitializationDate()).as("initializationDate must survive the hand-in").isNotNull();
        assertThat(afterSubmit.getInitializationDate().toInstant()).isEqualTo(initializationDate.toInstant());
        assertThat(afterSubmit.getIndividualDueDate()).as("individualDueDate must survive the hand-in").isNotNull();
        assertThat(afterSubmit.getIndividualDueDate().toInstant()).isEqualTo(individualDueDate.toInstant());
        assertThat(afterSubmit.getAttempt()).as("attempt must survive the hand-in, it numbers repeated practice-exam attempts").isEqualTo(3);
        assertThat(afterSubmit.getPresentationScore()).as("presentationScore must survive the hand-in").isEqualTo(7.0);
        assertThat(afterSubmit.getInitializationState()).as("a FINISHED participation must not regress to INITIALIZED").isEqualTo(InitializationState.FINISHED);
    }

    /**
     * Submit-path counterpart to {@link StudentExamProjectionNullExerciseTest}, which pins only that the RESPONSE
     * projections drop null exercises. {@code StudentExam.exercises} is an {@code @OrderColumn} list, so a hole in
     * {@code exercise_order} materializes as a null element, and a null passes every {@code instanceof} filter on the
     * submit path. {@code ExamQuizService.evaluateQuizParticipationsForTestRunAndPracticeExam} runs after the exam was
     * already marked submitted and outside the caller's try/catch, so dereferencing the gap answered the hand-in with
     * a 500 on an exam the student can no longer resubmit.
     * <p>
     * Asserts the hand-in returns 200 and that the quiz which survived the gap was still evaluated (it got a result).
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitTestRunWithNullExerciseGapSucceedsAndStillEvaluatesQuiz() throws Exception {
        var testRun = createTestRun();
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var testRunResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, StudentExamForConductionDTO.class,
                HttpStatus.OK);
        var quizExercise = firstExercise(testRunResponse.exercises(), ExerciseType.QUIZ);

        // punch a hole into exercise_order: prepending a null shifts every real exercise up one index and leaves
        // index 0 without a row, which is exactly how a gap loads back
        StudentExam persisted = studentExamRepository.findWithExercisesById(testRun.getId()).orElseThrow();
        List<Exercise> exercisesWithGap = new ArrayList<>(persisted.getExercises());
        exercisesWithGap.addFirst(null);
        persisted.setExercises(exercisesWithGap);
        studentExamRepository.save(persisted);
        assertThat(studentExamRepository.findWithExercisesById(testRun.getId()).orElseThrow().getExercises()).as("the fixture must really produce a null gap").containsNull();

        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(testRunResponse), HttpStatus.OK, null);

        String path = "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/" + testRun.getId();
        var ownerSummary = request.get(path + "/summary", HttpStatus.OK, StudentExamForSummaryDTO.class);
        assertThat(ownerSummary.exercises()).doesNotContainNull();
        var ownerGrades = request.get(path + "/grade-summary", HttpStatus.OK, StudentExamWithGradeDTO.class);
        assertThat(ownerGrades.studentExam().exercises()).doesNotContainNull();
        var management = request.get(path, HttpStatus.OK, StudentExamWithGradeDTO.class);
        assertThat(management.studentExam().exercises()).doesNotContainNull();

        assertThat(studentExamRepository.findById(testRun.getId()).orElseThrow().isSubmitted()).isTrue();
        var quizParticipations = studentParticipationRepository.findByExerciseIdAndStudentIdWithEagerSubmissionsResultsAndFeedbacks(quizExercise.base().id(),
                userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId());
        assertThat(quizParticipations).as("the quiz that survived the gap must still have a participation").isNotEmpty();
        assertThat(quizParticipations.stream().flatMap(participation -> participation.getSubmissions().stream()).flatMap(submission -> submission.getResults().stream()))
                .as("the quiz that survived the gap must still have been evaluated").isNotEmpty();
    }

    /**
     * Pins the configured exam metadata on the live conduction wire.
     * <p>
     * {@code moduleNumber}, {@code courseName} and {@code examiner} come straight off the {@code Exam} entity and are
     * rendered by {@code ExamStartInformationComponent} (one information box each, on the exam cover) and
     * {@code ExamGeneralInformationComponent} (the summary table). Both guard every field with a presence check, so a
     * projection that drops them degrades silently: HTTP 200, no error, and the metadata the instructor configured
     * simply never appears. {@code ExamForConductionDTO} is shared by the conduction, summary and detail payloads
     * (the latter two through {@code ExamForSummaryDTO}'s {@code @JsonUnwrapped}), so this one wire covers all three.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testConductionWireCarriesExamMetadata() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();
        exam2.setModuleNumber("IN2000");
        exam2.setCourseName("Introduction to Software Engineering");
        exam2.setExaminer("Prof. Dr. Stephan Krusche");
        exam2 = examRepository.save(exam2);

        userUtilService.changeUser(TEST_PREFIX + "student1");
        JsonNode conductionWire = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null, JsonNode.class, HttpStatus.OK);

        JsonNode examNode = conductionWire.get("exam");
        assertThat(examNode).as("conduction wire must carry the exam").isNotNull();
        assertThat(examNode.path("moduleNumber").asString()).as("moduleNumber must reach the exam cover").isEqualTo("IN2000");
        assertThat(examNode.path("courseName").asString()).as("courseName must reach the exam cover").isEqualTo("Introduction to Software Engineering");
        assertThat(examNode.path("examiner").asString()).as("examiner must reach the exam cover").isEqualTo("Prof. Dr. Stephan Krusche");
        deleteExamWithInstructor(exam1);
    }

    /**
     * Conduction counterpart to {@link #testTestRunSummaryWireServesQuizSolutionsBeforePublishResults()}: the test-run
     * exemption is decided on the entity by {@code ExamService.loadQuizExercisesForStudentExam}, which masks only when
     * {@code !(areResultsPublishedYet() || isTestRun())}. A test run therefore reaches the conduction projection with
     * its solutions intact, and the projection must carry them through — that is what gives the instructor the
     * right/wrong preview the test run exists for. Projecting conduction unconditionally through the solution-hidden
     * quiz shape silently stripped them on a 200.
     * <p>
     * Note that a stripped test-run conduction wire still LOOKS solution-bearing at a glance: the short-answer
     * projection keeps its {@code solutions} array (only {@code correctMappings} is dropped) and drag-and-drop keeps
     * its {@code dragItems}. The assertion therefore checks the fields that actually reveal the answer — multiple-choice
     * {@code isCorrect} and {@code correctMappings} — rather than the presence of a "solutions" key.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testTestRunConductionWireServesQuizSolutions() throws Exception {
        var testRun = createTestRun();
        // pin the interesting state: the real exam's results are NOT published, only the test-run exemption applies
        testRunExam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        testRunExam = examRepository.save(testRunExam);

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        JsonNode conductionWire = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, JsonNode.class, HttpStatus.OK);

        assertExerciseWireCarriesQuizSolutions(conductionWire.get("exercises"), "test-run conduction");
    }

    /**
     * Guards the other half of {@link #testTestRunConductionWireServesQuizSolutions()}: threading the test-run
     * exemption into the conduction projection must not loosen the gate for a real student sitting the exam. A
     * student's conduction wire stays solution-hidden.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStudentConductionWireMasksQuizSolutions() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();

        userUtilService.changeUser(TEST_PREFIX + "student1");
        JsonNode conductionWire = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null, JsonNode.class, HttpStatus.OK);

        assertExerciseWireMasksQuizSolutions(conductionWire.get("exercises"), "student conduction");
        deleteExamWithInstructor(exam1);
    }

    /**
     * Pins the two student-facing programming fields on the live conduction wire.
     * <p>
     * {@code allowOnlineEditor} gates the embedded editor ({@code programming-exam-submission.component.html}) and the
     * "offline IDE only" branches of the exam navigation. The fixture is deliberately an ONLINE-EDITOR-ONLY exercise
     * ({@code allowOfflineIde = false}), which is the case that degrades worst: without the field the student gets a
     * 200 with no editor and no offline fallback either.
     * <p>
     * {@code submissionPolicy} feeds the remaining-submissions indicator
     * ({@code ProgrammingSubmissionPolicyStatusComponent} reads {@code active}, {@code submissionLimit}, {@code type}
     * and {@code exceedingPenalty}). {@code prepareStudentExamForConduction} loads the policy onto the exercise, so
     * dropping it from the projection means the server keeps enforcing a limit the student cannot see. Non-default
     * values throughout, so a projection that emitted the field but not its contents still fails.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testConductionWireCarriesProgrammingEditorGateAndSubmissionPolicy() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();
        long programmingExerciseId = studentExam.getExercises().stream().filter(ProgrammingExercise.class::isInstance).findFirst().orElseThrow().getId();
        // reload a clean instance: the exercise hanging off the student exam carries a detached participations
        // collection, and saving that graph would cascade an orphan removal onto the student's participations
        ProgrammingExercise programmingExercise = (ProgrammingExercise) exerciseRepository.findById(programmingExerciseId).orElseThrow();
        programmingExercise.setAllowOnlineEditor(true);
        programmingExercise.setAllowOfflineIde(false);
        programmingExercise = (ProgrammingExercise) exerciseRepository.save(programmingExercise);

        SubmissionPenaltyPolicy submissionPolicy = new SubmissionPenaltyPolicy();
        submissionPolicy.setActive(true);
        submissionPolicy.setSubmissionLimit(5);
        submissionPolicy.setExceedingPenalty(2.0);
        programmingExerciseUtilService.addSubmissionPolicyToExercise(submissionPolicy, programmingExercise);

        userUtilService.changeUser(TEST_PREFIX + "student1");
        JsonNode conductionWire = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null, JsonNode.class, HttpStatus.OK);

        JsonNode programmingNode = null;
        for (JsonNode exercise : conductionWire.get("exercises")) {
            if (exercise.path("id").asLong() == programmingExercise.getId()) {
                programmingNode = exercise;
            }
        }
        assertThat(programmingNode).as("conduction wire must carry the programming exercise").isNotNull();
        assertThat(programmingNode.path("allowOnlineEditor").asBoolean()).as("allowOnlineEditor must be on the conduction wire, else the online editor never renders").isTrue();

        JsonNode policyNode = programmingNode.get("submissionPolicy");
        assertThat(policyNode).as("conduction wire must carry the active submission policy").isNotNull();
        assertThat(policyNode.path("active").asBoolean()).isTrue();
        assertThat(policyNode.path("submissionLimit").asInt()).isEqualTo(5);
        assertThat(policyNode.path("type").asString()).as("type is the discriminator the client's SubmissionPolicyType switches on").isEqualTo("submission_penalty");
        assertThat(policyNode.path("exceedingPenalty").asDouble()).isEqualTo(2.0);
        deleteExamWithInstructor(exam1);
    }

    /**
     * Asserts that the given {@code exercises} wire node carries the quiz solutions the summary UI renders: at least one
     * multiple-choice option flagged {@code isCorrect} and non-empty {@code correctMappings} on drag-and-drop /
     * short-answer questions.
     */
    private static void assertExerciseWireCarriesQuizSolutions(JsonNode exercises, String context) {
        boolean sawQuizQuestionWithSolution = false;
        for (JsonNode exercise : exercises) {
            JsonNode questions = exercise.get("quizQuestions");
            if (questions == null) {
                continue;
            }
            for (JsonNode question : questions) {
                switch (question.get("type").asString()) {
                    case "multiple-choice" -> {
                        long correctOptions = 0;
                        for (JsonNode option : question.get("answerOptions")) {
                            if (option.path("isCorrect").asBoolean(false)) {
                                correctOptions++;
                            }
                        }
                        assertThat(correctOptions).as(context + " MC wire must reveal the correct answer option via isCorrect").isGreaterThanOrEqualTo(1);
                        sawQuizQuestionWithSolution = true;
                    }
                    case "drag-and-drop", "short-answer" -> {
                        assertThat(question.path("correctMappings").isEmpty()).as(context + " wire must carry correctMappings").isFalse();
                        sawQuizQuestionWithSolution = true;
                    }
                    default -> {
                    }
                }
            }
        }
        assertThat(sawQuizQuestionWithSolution).as(context + " wire exposed a quiz question to solution-check").isTrue();
    }

    /**
     * Asserts that the given {@code exercises} wire node keeps the quiz questions solution-hidden: no {@code explanation},
     * no multiple-choice {@code isCorrect}, empty drag-and-drop / short-answer {@code correctMappings}.
     */
    private static void assertExerciseWireMasksQuizSolutions(JsonNode exercises, String context) {
        boolean sawQuiz = false;
        for (JsonNode exercise : exercises) {
            JsonNode questions = exercise.get("quizQuestions");
            if (questions == null) {
                continue;
            }
            sawQuiz = true;
            for (JsonNode question : questions) {
                assertThat(question.has("explanation")).as(context + " quiz question must not leak explanation").isFalse();
                if ("multiple-choice".equals(question.get("type").asString())) {
                    for (JsonNode option : question.get("answerOptions")) {
                        assertThat(option.has("isCorrect")).as(context + " MC option must not leak isCorrect").isFalse();
                    }
                }
                else {
                    assertThat(question.path("correctMappings").isEmpty()).as(context + " must not leak correctMappings").isTrue();
                }
            }
        }
        assertThat(sawQuiz).as(context + " wire exposed a quiz exercise to mask-check").isTrue();
    }

    /**
     * Instructor-detail counterpart to {@link #testSummaryWireServesQuizSolutionsAfterPublishResults()}: the instructor
     * student-exam summary route resolves its student exam via {@code getStudentExam}
     * ({@code StudentExamWithGradeDTO.studentExam} = the detail projection) into the same shared summary component, so
     * once results are published the DETAIL wire must carry the quiz solutions as well — fixing only the student
     * {@code /summary} endpoint regressed exactly this instructor path.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorDetailWireServesQuizSolutionsAfterPublishResults() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        JsonNode detailWire = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId(), HttpStatus.OK,
                JsonNode.class);
        assertExerciseWireCarriesQuizSolutions(detailWire.get("studentExam").get("exercises"), "published instructor detail");
        deleteExamWithInstructor(exam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorDetailRowsContainTheValuesOfTheEntities() throws Exception {
        long studentExamId = createStudentExamWithResultsAndAssessments(true, 1).getId();
        var studentExam = studentExamRepository.findWithExercisesById(studentExamId).orElseThrow();

        var exerciseRows = studentExamRepository.findExerciseRowsById(studentExamId);
        assertThat(exerciseRows).containsExactlyElementsOf(studentExam.getExercises().stream().map(ExamExerciseRowDTO::of).toList());
        assertThat(exerciseRows).extracting(ExamExerciseRowDTO::type).contains(ExerciseType.PROGRAMMING, ExerciseType.QUIZ, ExerciseType.MODELING, ExerciseType.TEXT,
                ExerciseType.FILE_UPLOAD);

        var row = studentExamRepository.findDetailRowById(studentExamId).orElseThrow();
        assertThat(row.exam()).isEqualTo(ExamForSummaryDTO.of(studentExam.getExam(), null));
        assertThat(row.ended()).isEqualTo(studentExam.isEnded());
        assertThat(row.shouldRevealQuizSolutions()).isEqualTo(studentExam.shouldRevealQuizSolutions());
        assertThat(row.user().name()).isEqualTo(studentExam.getUser().getName());
        assertThat(row.user().visibleRegistrationNumber()).isEqualTo(studentExam.getUser().getRegistrationNumber());
        deleteExamWithInstructor(exam1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryWithoutGradingScaleAsStudentAfterPublishResults() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        // users tries to access exam summary after results are published
        userUtilService.changeUser(studentExam.getUser().getLogin());

        var studentExamGradeInfoFromServer = request.get(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary", HttpStatus.OK,
                StudentExamWithGradeDTO.class);

        queryInterceptor.startQueryCount();
        var refresh = request.get(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary?includeStudentExam=false",
                HttpStatus.OK, StudentExamWithGradeDTO.class);
        assertThat(refresh.studentExam()).isNull();
        assertThat(refresh).usingRecursiveComparison().ignoringFields("studentExam").isEqualTo(studentExamGradeInfoFromServer);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from quiz_question ") || sql.contains(" from submitted_answer "));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("initialization_state")).hasSize(1);

        assertThat(studentExamGradeInfoFromServer.maxPoints()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.maxBonusPoints()).isEqualTo(5.0);
        assertThat(studentExamGradeInfoFromServer.gradeType()).isNull();
        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallScoreAchieved()).isEqualTo(100.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGrade()).isNull();
        assertThat(studentExamGradeInfoFromServer.studentResult().hasPassed()).isFalse();
        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchievedInFirstCorrection()).isZero();
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGradeInFirstCorrection()).isNull();
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus()).isNull();
        assertThat(studentExamGradeInfoFromServer.studentExam().id()).isEqualTo(studentExam.getId());

        var studentExamFromServer = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        for (final var exercise : studentExamFromServer.exercises()) {
            if (exercise.base().exerciseType() == ExerciseType.QUIZ) {
                assertThat(studentExamGradeInfoFromServer.achievedPointsPerExercise().get(exercise.base().id())).isEqualTo(4.0);
            }
            else {
                assertThat(studentExamGradeInfoFromServer.achievedPointsPerExercise().get(exercise.base().id())).isEqualTo(5.0);
            }
        }
        deleteExamWithInstructor(exam1);
    }

    @NonNull
    private StudentExam createStudentExamWithResultsAndAssessments(boolean setFields, int numberOfStudents) throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, setFields, numberOfStudents).getFirst();
        var exam = examRepository.findById(studentExam.getExam().getId()).orElseThrow();
        SubmitStudentExamDTO handIn = addExamExerciseSubmissionsForUser(exam, studentExam.getUser().getLogin(), studentExam);

        // now we change to the point of time when the student exam needs to be submitted
        // IMPORTANT NOTE: this needs to be configured in a way that the individual student exam ended, but we are still in the grace period time
        exam.setStartDate(ZonedDateTime.now().minusMinutes(3));
        exam = examRepository.save(exam);

        // submitExam
        request.postWithoutResponseBody("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/student-exams/submit", handIn, HttpStatus.OK);
        var studentExamFinished = request.get("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/student-exams/" + handIn.id() + "/summary",
                HttpStatus.OK, StudentExamForSummaryDTO.class);

        exam.setEndDate(ZonedDateTime.now());
        exam = examRepository.save(exam);

        // Add results to all exercise submissions
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        addResultsToAllSubmissionsExceptQuizzes(studentExamFinished);
        exam.setPublishResultsDate(ZonedDateTime.now());
        exam = examRepository.save(exam);

        // evaluate quizzes
        request.postWithoutLocation("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", null, HttpStatus.OK,
                new HttpHeaders());
        return studentExam;
    }

    private GradingScale createGradeScale(boolean isBonus, Exam exam) {
        GradingScale gradingScale;
        if (isBonus) {
            gradingScale = gradingScaleUtilService.generateGradingScaleWithStickyStep(new double[] { 60, 40, 50 }, Optional.of(new String[] { "0", "0.3", "0.6" }), true, 1);
            gradingScale.setGradeType(GradeType.BONUS);
        }
        else {
            gradingScale = gradingScaleUtilService.generateGradingScaleWithStickyStep(new double[] { 60, 25, 15, 50 }, Optional.of(new String[] { "5.0", "3.0", "1.0", "1.0" }),
                    true, 1);
        }
        // A grading scale grades a course or an exam, and the row has to name one of the two before it is written.
        gradingScale.setExam(exam);
        gradingScaleRepository.save(gradingScale);
        return gradingScale;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryWithGradingScaleAsStudentAfterPublishResults() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        GradingScale gradingScale = createGradeScale(false, exam2);
        gradingScaleRepository.save(gradingScale);

        // users tries to access exam summary after results are published
        userUtilService.changeUser(studentExam.getUser().getLogin());

        var studentExamGradeInfoFromServer = request.get(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary", HttpStatus.OK,
                StudentExamWithGradeDTO.class);

        assertThat(studentExamGradeInfoFromServer.maxPoints()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.maxBonusPoints()).isEqualTo(5.0);
        assertThat(studentExamGradeInfoFromServer.gradeType()).isEqualTo(GradeType.GRADE);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallScoreAchieved()).isEqualTo(100.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGrade()).isEqualTo("1.0");
        assertThat(studentExamGradeInfoFromServer.studentResult().hasPassed()).isTrue();
        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchievedInFirstCorrection()).isZero();
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGradeInFirstCorrection()).isEqualTo("5.0");
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus()).isNull();
        assertThat(studentExamGradeInfoFromServer.studentExam().id()).isEqualTo(studentExam.getId());

        var studentExamFromServer = request.postWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        for (final var exercise : studentExamFromServer.exercises()) {
            if (exercise.base().exerciseType() == ExerciseType.QUIZ) {
                assertThat(studentExamGradeInfoFromServer.achievedPointsPerExercise().get(exercise.base().id())).isEqualTo(4.0);
            }
            else {
                assertThat(studentExamGradeInfoFromServer.achievedPointsPerExercise().get(exercise.base().id())).isEqualTo(5.0);
            }
        }
        deleteExamWithInstructor(exam1);
    }

    /** Conducts the exam as the student: opens it, saves an answer for every exercise, and returns what the client hands in at the end. */
    private SubmitStudentExamDTO addExamExerciseSubmissionsForUser(Exam exam, String userLogin, StudentExam studentExam) throws Exception {
        if (userLogin != null) {
            userUtilService.changeUser(userLogin);
        }
        // start exam conduction for a user
        var studentExamFromServer = request.postWithResponseBody(
                "/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        Map<Long, SubmitExamSubmissionDTO> answers = new HashMap<>();
        for (var exercise : studentExamFromServer.exercises()) {
            var participation = participation(exercise);
            long participationId = participation.base().id();
            switch (exercise.base().exerciseType()) {
                case PROGRAMMING -> {
                    commitNewFileToParticipationRepo(participation);
                    triggerBuild(exercise).ifPresent(submission -> answers.put(participationId, new ProgrammingExamSubmissionDTO(submission.getId())));
                }
                case MODELING -> answers.put(participationId, saveModel(exercise, "This is a new model", null));
                case TEXT -> answers.put(participationId, saveText(exercise, "New Text"));
                case QUIZ -> answers.put(participationId, submitQuizInExam(exercise));
                case FILE_UPLOAD -> {
                    var submission = submission(exercise).base();
                    var file = new MockMultipartFile("file", "filename.pdf", "application/json", "some data".getBytes());
                    request.postWithMultipartFile("/api/fileupload/exercises/" + exercise.base().id() + "/file-upload-submissions",
                            new FileUploadSubmissionInputDTO(submission.id(), Boolean.TRUE.equals(submission.submitted()), exercise.base().id()), "submission", file,
                            FileUploadSubmissionDTO.class, HttpStatus.OK);
                }
            }
        }
        return SubmitStudentExamRequests.of(studentExamFromServer, answers);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryWithGradingScaleAsStudentBeforePublishResults() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        exam2.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        exam2 = examRepository.save(exam2);

        GradingScale gradingScale = createGradeScale(false, exam2);
        gradingScaleRepository.save(gradingScale);

        // users tries to access exam summary after results are published
        userUtilService.changeUser(studentExam.getUser().getLogin());

        request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary", HttpStatus.FORBIDDEN,
                StudentExamWithGradeDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryAsStudentOfAnotherStudentExamIsForbidden() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 2);

        GradingScale gradingScale = createGradeScale(false, exam2);
        gradingScaleRepository.save(gradingScale);

        String gradeSummaryUrl = "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary";

        // the owner reads the grade summary of the student exam
        userUtilService.changeUser(studentExam.getUser().getLogin());
        request.get(gradeSummaryUrl, HttpStatus.OK, StudentExamWithGradeDTO.class);

        // another student of the exam must not read it by the id of the student exam, neither without nor with the id of the owner as the target user
        String otherStudentLogin = examRepository.findByIdWithExamUsersElseThrow(exam2.getId()).getExamUsers().stream().map(examUser -> examUser.getUser().getLogin())
                .filter(login -> !login.equals(studentExam.getUser().getLogin())).findFirst().orElseThrow();
        userUtilService.changeUser(otherStudentLogin);
        request.get(gradeSummaryUrl, HttpStatus.FORBIDDEN, StudentExamWithGradeDTO.class);
        request.get(gradeSummaryUrl + "?includeStudentExam=false", HttpStatus.FORBIDDEN, StudentExamWithGradeDTO.class);
        request.get(gradeSummaryUrl + "?userId=" + studentExam.getUser().getId(), HttpStatus.FORBIDDEN, StudentExamWithGradeDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryWithGradingScaleAsStudentAfterPublishResultsWithOwnUserId() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        GradingScale gradingScale = createGradeScale(false, exam2);
        gradingScaleRepository.save(gradingScale);

        // users tries to access exam summary after results are published
        userUtilService.changeUser(studentExam.getUser().getLogin());

        var studentExamGradeInfoFromServerForUserId = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId()
                + "/grade-summary?userId=" + studentExam.getUser().getId(), HttpStatus.OK, StudentExamWithGradeDTO.class);

        var studentExamGradeInfoFromServer = request.get(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary", HttpStatus.OK,
                StudentExamWithGradeDTO.class);

        assertThat(studentExamGradeInfoFromServerForUserId.gradeType()).isEqualTo(studentExamGradeInfoFromServer.gradeType());
        assertThat(studentExamGradeInfoFromServerForUserId.studentResult().overallGrade()).isEqualTo(studentExamGradeInfoFromServer.studentResult().overallGrade());
        assertThat(studentExamGradeInfoFromServerForUserId.studentResult().overallPointsAchieved())
                .isEqualTo(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved());
        assertThat(studentExamGradeInfoFromServerForUserId.studentResult().hasPassed()).isEqualTo(studentExamGradeInfoFromServer.studentResult().hasPassed());
        assertThat(studentExamGradeInfoFromServer.studentExam().id()).isEqualTo(studentExam.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryWithGradingScaleAsStudentAfterPublishResultsWithOtherUserId() throws Exception {
        exam2 = createStudentExamWithResultsAndAssessments(true, 2).getExam();

        GradingScale gradingScale = createGradeScale(false, exam2);
        gradingScaleRepository.save(gradingScale);

        // users try to access exam summary after results are published
        User student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.changeUser(student1.getLogin());
        User student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        // Note: student1 cannot see the grade summary for student2
        request.get(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/"
                        + studentExamRepository.findOneByExamIdAndUserIdElseThrow(exam2.getId(), student2.getId()).getId() + "/grade-summary",
                HttpStatus.FORBIDDEN, StudentExamWithGradeDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryWithGradingScaleAsInstructorAfterPublishResultsWithOtherUserId() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);
        exam2 = studentExam.getExam();

        GradingScale gradingScale = createGradeScale(false, exam2);
        gradingScaleRepository.save(gradingScale);

        var studentExamGradeInfoFromServer = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId(),
                HttpStatus.OK, StudentExamWithGradeDTO.class);

        assertThat(studentExamGradeInfoFromServer.maxPoints()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.maxBonusPoints()).isEqualTo(5.0);
        assertThat(studentExamGradeInfoFromServer.gradeType()).isEqualTo(GradeType.GRADE);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallScoreAchieved()).isEqualTo(100.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGrade()).isEqualTo("1.0");
        assertThat(studentExamGradeInfoFromServer.studentResult().hasPassed()).isTrue();
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedStudentExamSummaryWithGradingScaleWithCorrectlyRoundedPoints() throws Exception {
        StudentExam studentExam = createStudentExamWithResultsAndAssessments(true, 1);

        GradingScale gradingScale = createGradeScale(false, exam2);
        gradingScaleRepository.save(gradingScale);
        List<StudentParticipation> participations = studentParticipationRepository
                .findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(studentExam.getUser().getId(), studentExam.getExercises());
        var latestResults = participations.stream().flatMap(participation -> participation.getSubmissions().stream().map(Submission::getLatestResult)).toList();
        for (var result : latestResults) {
            // First set all results to 0 since we don't want any additions to affect the manually assigned results below.
            result.setScore(0.0);
        }

        // The sum of the below scores have more than 1 digits after decimal due to how doubles are stored.
        // i.e. 0.3 + 0.3 + 0.3 = 0.8999999999999999
        latestResults.stream().limit(3).forEach(result -> {
            Exercise exercise = result.getSubmission().getParticipation().getExercise();
            exercise.setMaxPoints(100.0);  // To make points equal to scores for simplicity.
            result.setScore(0.3);
        });

        resultRepository.saveAll(latestResults);
        exerciseRepository.saveAll(latestResults.stream().map(result -> result.getSubmission().getParticipation().getExercise()).toList());

        // Assert prerequisites of this test case
        final int desiredAccuracyOfScores = 1;
        assertThat(studentExam.getExam().getCourse().getAccuracyOfScores()).isEqualTo(desiredAccuracyOfScores);

        double sumOfResultScores = latestResults.stream().mapToDouble(Result::getScore).sum();
        double expectedOverallPoints = RoundingUtil.roundToNDecimalPlaces(sumOfResultScores, desiredAccuracyOfScores);

        assertThat(sumOfResultScores).isNotEqualTo(expectedOverallPoints);

        // Assert actual computed result.
        userUtilService.changeUser(studentExam.getUser().getLogin());
        var studentExamGradeInfoFromServer = request.get(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/grade-summary", HttpStatus.OK,
                StudentExamWithGradeDTO.class);

        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved()).isEqualTo(expectedOverallPoints);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedFinalExamSummaryWithBonusExam(boolean asStudent) throws Exception {
        StudentExam finalStudentExam = createStudentExamWithResultsAndAssessments(false, 1);
        jenkinsRequestMockProvider.reset();
        StudentExam bonusStudentExam = createStudentExamWithResultsAndAssessments(false, 1);

        BonusStrategy bonusStrategy = BonusStrategy.GRADES_CONTINUOUS;

        Exam finalExam = configureFinalExamWithBonusExam(finalStudentExam, bonusStudentExam, bonusStrategy);

        String summarySuffix = asStudent ? "/grade-summary" : "";
        if (asStudent) {
            // users tries to access exam summary after results are published
            userUtilService.changeUser(finalStudentExam.getUser().getLogin());
        }

        queryInterceptor.startQueryCount();
        var studentExamGradeInfoFromServer = request.get(
                "/api/exam/courses/" + finalExam.getCourse().getId() + "/exams/" + finalExam.getId() + "/student-exams/" + finalStudentExam.getId() + summarySuffix, HttpStatus.OK,
                StudentExamWithGradeDTO.class);

        if (!asStudent) {
            assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains("initialization_state")).hasSize(1);
            assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from exercise_group ")).hasSizeLessThanOrEqualTo(1);
            assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" join student_exam_participation "));
        }
        assertThat(studentExamGradeInfoFromServer.maxPoints()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.maxBonusPoints()).isEqualTo(5.0);
        assertThat(studentExamGradeInfoFromServer.gradeType()).isEqualTo(GradeType.GRADE);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved()).isEqualTo(24.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGrade()).isEqualTo("3.0");
        assertThat(studentExamGradeInfoFromServer.studentResult().hasPassed()).isTrue();
        assertThat(studentExamGradeInfoFromServer.studentResult().mostSeverePlagiarismVerdict()).isNull();
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().bonusStrategy()).isEqualTo(bonusStrategy);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().bonusFromTitle()).isEqualTo("Real exam 1");
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().studentPointsOfBonusSource()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().bonusGrade()).isEqualTo("0.3");
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().finalGrade()).isEqualTo("2.7");
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().mostSeverePlagiarismVerdict()).isNull();
    }

    @NonNull
    private Exam configureFinalExamWithBonusExam(StudentExam finalStudentExam, StudentExam bonusStudentExam, BonusStrategy bonusStrategy) {
        var finalExam = examRepository.findById(finalStudentExam.getExam().getId()).orElseThrow();
        var bonusExam = examRepository.findById(bonusStudentExam.getExam().getId()).orElseThrow();
        assertThat(finalExam.getId()).isNotEqualTo(bonusExam.getId());

        GradingScale finalExamGradingScale = createGradeScale(false, finalExam);
        finalExamGradingScale.setBonusStrategy(bonusStrategy);
        gradingScaleRepository.save(finalExamGradingScale);

        GradingScale bonusGradingScale = createGradeScale(true, bonusExam);
        gradingScaleRepository.save(bonusGradingScale);

        double weight = bonusStrategy == BonusStrategy.POINTS ? 1.0 : -1.0;
        var bonus = BonusFactory.generateBonus(weight, bonusGradingScale.getId(), finalExamGradingScale.getId());
        bonusRepository.save(bonus);

        StudentParticipation participationWithLatestResult = studentParticipationRepository
                .findByExerciseIdAndStudentIdAndTestRunWithLatestResult(finalStudentExam.getExercises().getFirst().getId(), finalStudentExam.getUser().getId(), false)
                .orElseThrow();
        Result result = participationUtilService.getResultsForParticipation(participationWithLatestResult).iterator().next();
        result.setScore(0.0); // To reduce grade to a grade lower than the max grade.
        resultRepository.save(result);
        return finalExam;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedFinalExamSummaryWithBonusExamAndPlagiarismAsStudent() throws Exception {
        StudentExam finalStudentExam = createStudentExamWithResultsAndAssessments(false, 1);
        jenkinsRequestMockProvider.reset();
        StudentExam bonusStudentExam = createStudentExamWithResultsAndAssessments(false, 1);

        BonusStrategy bonusStrategy = BonusStrategy.POINTS;

        Exam finalExam = configureFinalExamWithBonusExam(finalStudentExam, bonusStudentExam, bonusStrategy);

        User student = finalStudentExam.getUser();

        var finalPlagiarismCase = new PlagiarismCase();
        finalPlagiarismCase.setStudent(student);
        Exercise exerciseWithPointDeduction = finalStudentExam.getExercises().get(1); // We get the second exercise because the first one has already 0 points.
        finalPlagiarismCase.setExercise(exerciseWithPointDeduction);
        finalPlagiarismCase.setVerdict(PlagiarismVerdict.POINT_DEDUCTION);
        finalPlagiarismCase.setVerdictPointDeduction(50);
        plagiarismCaseRepository.save(finalPlagiarismCase);

        var bonusPlagiarismCase = new PlagiarismCase();
        bonusPlagiarismCase.setStudent(student);
        bonusPlagiarismCase.setExercise(bonusStudentExam.getExercises().getFirst());
        bonusPlagiarismCase.setVerdict(PlagiarismVerdict.PLAGIARISM);
        plagiarismCaseRepository.save(bonusPlagiarismCase);

        // users tries to access exam summary after results are published
        userUtilService.changeUser(student.getLogin());

        var studentExamGradeInfoFromServer = request.get(
                "/api/exam/courses/" + finalExam.getCourse().getId() + "/exams/" + finalExam.getId() + "/student-exams/" + finalStudentExam.getId() + "/grade-summary",
                HttpStatus.OK, StudentExamWithGradeDTO.class);

        queryInterceptor.startQueryCount();
        var refresh = request.get("/api/exam/courses/" + finalExam.getCourse().getId() + "/exams/" + finalExam.getId() + "/student-exams/" + finalStudentExam.getId()
                + "/grade-summary?includeStudentExam=false", HttpStatus.OK, StudentExamWithGradeDTO.class);
        assertThat(refresh.studentExam()).isNull();
        assertThat(refresh).usingRecursiveComparison().ignoringFields("studentExam").isEqualTo(studentExamGradeInfoFromServer);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from quiz_question ") || sql.contains(" from submitted_answer "));

        // A bonus needs raw points, without another grading scale or the source exam's submission graph.
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ")).hasSize(3);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from plagiarism_case ")).hasSize(2)
                .allSatisfy(sql -> assertThat(sql).doesNotContain(" join post "));

        assertThat(studentExamGradeInfoFromServer.maxPoints()).isEqualTo(29.0);
        assertThat(studentExamGradeInfoFromServer.maxBonusPoints()).isEqualTo(5.0);
        assertThat(studentExamGradeInfoFromServer.gradeType()).isEqualTo(GradeType.GRADE);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved()).isEqualTo(22.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGrade()).isEqualTo("3.0");
        assertThat(studentExamGradeInfoFromServer.studentResult().hasPassed()).isTrue();
        assertThat(studentExamGradeInfoFromServer.studentResult().mostSeverePlagiarismVerdict()).isEqualTo(PlagiarismVerdict.POINT_DEDUCTION);
        assertThat(studentExamGradeInfoFromServer.studentResult().exerciseGroupIdToExerciseResult().get(exerciseWithPointDeduction.getExerciseGroup().getId()).achievedPoints())
                .isEqualTo(2.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().bonusStrategy()).isEqualTo(bonusStrategy);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().bonusFromTitle()).isEqualTo("Real exam 1");
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().studentPointsOfBonusSource()).isZero();
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().bonusGrade()).isEqualTo(GradingScale.DEFAULT_PLAGIARISM_GRADE);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().finalPoints()).isEqualTo(22.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().finalGrade()).isEqualTo("3.0");
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().mostSeverePlagiarismVerdict()).isEqualTo(PlagiarismVerdict.PLAGIARISM);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGradedFinalExamSummaryWithPlagiarismAndNotParticipatedBonusExamAsStudent() throws Exception {
        StudentExam finalStudentExam = createStudentExamWithResultsAndAssessments(false, 1);
        jenkinsRequestMockProvider.reset();

        User student = finalStudentExam.getUser();
        final String noParticipationGrade = "NoParticipation";
        studentExam1.setSubmitted(false);
        studentExam1.setUser(student);
        studentExam1 = studentExamRepository.saveWithStartAndHandIn(studentExam1);

        StudentExam bonusStudentExam = studentExam1;

        BonusStrategy bonusStrategy = BonusStrategy.POINTS;

        Exam finalExam = configureFinalExamWithBonusExam(finalStudentExam, bonusStudentExam, bonusStrategy);
        var bonusGradingScale = bonusRepository.findAllByBonusToExamId(finalExam.getId()).iterator().next().getSourceGradingScale();
        bonusGradingScale.setNoParticipationGrade(noParticipationGrade);
        gradingScaleRepository.save(bonusGradingScale);

        // users tries to access exam summary after results are published
        userUtilService.changeUser(student.getLogin());

        var studentExams = studentExamRepository.findAllWithExercisesByUserIdAndExamId(student.getId(), bonusGradingScale.getExam().getId());
        log.debug("Found {} student exams for student {} {} and exam {}", studentExams.size(), student.getId(), student.getLogin(), finalExam.getId());
        assertThat(studentExams).as("Found too many student exams" + studentExams).hasSize(1);

        var studentExamGradeInfoFromServer = request.get(
                "/api/exam/courses/" + finalExam.getCourse().getId() + "/exams/" + finalExam.getId() + "/student-exams/" + finalStudentExam.getId() + "/grade-summary",
                HttpStatus.OK, StudentExamWithGradeDTO.class);

        assertThat(studentExamGradeInfoFromServer.studentResult().overallPointsAchieved()).isEqualTo(24.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().overallGrade()).isEqualTo("3.0");

        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().studentPointsOfBonusSource()).isZero();
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().bonusGrade()).isEqualTo(noParticipationGrade);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().finalPoints()).isEqualTo(24.0);
        assertThat(studentExamGradeInfoFromServer.studentResult().gradeWithBonus().finalGrade()).isEqualTo("3.0");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteExamWithStudentExamsAfterConductionAndEvaluation() throws Exception {
        final var baseTime = ZonedDateTime.now();  // use a base time rather than repeated 'ZonedDateTime.now()' calls
        // to prevent potential time-related flakiness

        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();

        SubmitStudentExamDTO handIn = addExamExerciseSubmissionsForUser(exam2, studentExam.getUser().getLogin(), studentExam);

        // now we change to the point of time when the student exam needs to be submitted
        // IMPORTANT NOTE: this needs to be configured in a way that the individual student exam ended, but we are still in the grace period time
        exam2.setStartDate(baseTime.minusMinutes(3));
        exam2 = examRepository.save(exam2);

        // submitExam
        request.postWithoutResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/submit", handIn, HttpStatus.OK);
        var studentExamFinished = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + handIn.id() + "/summary", HttpStatus.OK,
                StudentExamForSummaryDTO.class);

        exam2.setEndDate(baseTime);
        exam2 = examRepository.save(exam2);

        // Add results to all exercise submissions (evaluation)
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        addResultsToAllSubmissionsExceptQuizzes(studentExamFinished);
        exam2.setPublishResultsDate(baseTime);
        exam2 = examRepository.save(exam2);
        exam2 = examRepository.findByIdWithExamUsersExerciseGroupsAndExercisesElseThrow(exam2.getId());

        // evaluate quizzes
        request.postWithoutLocation("/api/exam/courses/" + exam2.getCourse().getId() + "/exams/" + exam2.getId() + "/student-exams/evaluate-quiz-exercises", null, HttpStatus.OK,
                new HttpHeaders());

        jenkinsRequestMockProvider.reset();
        final ProgrammingExercise programmingExercise = (ProgrammingExercise) exam2.getExerciseGroups().get(6).getExercises().iterator().next();

        SecurityContextHolder.setContext(TestSecurityContextHolder.getContext());

        Set<User> users = exam2.getRegisteredUsers();
        mockDeleteProgrammingExercise(programmingExercise, users);

        request.delete("/api/exam/courses/" + exam2.getCourse().getId() + "/exams/" + exam2.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam2.getId());
        assertThat(examRepository.findById(exam2.getId())).as("Exam was deleted").isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTestRun() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        request.delete("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/test-runs/" + testRun.getId(), HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTestRunWithReferencedParticipationsDeleteOneParticipation() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        var testRun1 = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        var testRun2 = new StudentExam();
        testRun2.setTestRun(true);
        testRun2.setExam(testRun1.getExam());
        testRun2.setUser(instructor);
        testRun2.setExercises(List.of(testRun1.getExercises().getFirst()));
        testRun2.setWorkingTime(testRun1.getWorkingTime());
        studentExamRepository.save(testRun2);
        request.delete("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/test-runs/" + testRun1.getId(), HttpStatus.OK);
        var testRunList = studentExamRepository.findAllTestRunsWithExercisesParticipationsSubmissionsResultsByExamId(exam.getId());
        assertThat(testRunList).hasSize(1);
        testRunList.getFirst().getExercises().forEach(exercise -> assertThat(exercise.getStudentParticipations()).isNotEmpty());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTestRunWithReferencedParticipationsDeleteNoParticipation() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        var testRun1 = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        var testRun2 = new StudentExam();
        testRun2.setTestRun(true);
        testRun2.setExam(testRun1.getExam());
        testRun2.setUser(instructor);
        testRun2.setExercises(List.of(testRun1.getExercises().getFirst()));
        testRun2.setWorkingTime(testRun1.getWorkingTime());
        studentExamRepository.save(testRun2);
        request.delete("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/test-runs/" + testRun2.getId(), HttpStatus.OK);
        var testRunList = studentExamRepository.findAllTestRunsWithExercisesParticipationsSubmissionsResultsByExamId(exam.getId());
        assertThat(testRunList).hasSize(1);
        testRunList.getFirst().getExercises().forEach(exercise -> assertThat(exercise.getStudentParticipations()).isNotEmpty());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTestRunWithMissingParticipation() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam, instructor, exam.getExerciseGroups());
        var participations = studentParticipationRepository.findByExerciseIdAndStudentId(testRun.getExercises().getFirst().getId(), instructor.getId());
        assertThat(participations).isNotEmpty();
        participationDeletionService.delete(participations.getFirst().getId());
        request.delete("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/test-runs/" + testRun.getId(), HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testDeleteTestRunAsTutor() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam1, instructor, exam1.getExerciseGroups());
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/test-runs/" + testRun.getId(), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTestRunRejectsStudentExamThatIsNoTestRun() throws Exception {
        var studentExam = examUtilService.addStudentExam(exam1);
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/test-runs/" + studentExam.getId(), HttpStatus.FORBIDDEN);
        assertThat(studentExamRepository.existsById(studentExam.getId())).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTestRunRejectsTestRunOfAnotherExam() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var otherExam = examUtilService.addExam(course1);
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam1, instructor, exam1.getExerciseGroups());
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + otherExam.getId() + "/test-runs/" + testRun.getId(), HttpStatus.FORBIDDEN);
        assertThat(studentExamRepository.existsById(testRun.getId())).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetTestRunForConductionRejectsTestRunOfAnotherExam() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var otherExam = examUtilService.addExam(course1);
        var testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(exam1, instructor, exam1.getExerciseGroups());
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + otherExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, String.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetTestRunForConduction_asTutor_forbiddenBeforeTheTestRunIsLoaded() throws Exception {
        // a missing test run would answer 404, so the 403 shows that the course role is checked before the test run is loaded
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/test-runs/-1/conduction", null, String.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateTestRun() throws Exception {
        createTestRun();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateTestRunStudentIsForbiddenBeforePayloadValidation(boolean emptyBody) throws Exception {
        createExam2();
        Map<String, Long> body = emptyBody ? Map.of() : Map.of("examId", exam2.getId());
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/test-runs", body, HttpStatus.FORBIDDEN);
        assertThat(studentExamRepository.findAllByExamId_AndTestRunIsTrue(exam1.getId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateTestRunTutorIsForbiddenBeforePayloadValidation(boolean emptyBody) throws Exception {
        createExam2();
        Map<String, Long> body = emptyBody ? Map.of() : Map.of("examId", exam2.getId());
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/test-runs", body, HttpStatus.FORBIDDEN);
        assertThat(studentExamRepository.findAllByExamId_AndTestRunIsTrue(exam1.getId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateTestRunInstructorRejectsMismatchedPayload(boolean emptyBody) throws Exception {
        createExam2();
        Map<String, Long> body = emptyBody ? Map.of() : Map.of("examId", exam2.getId());
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/test-runs", body, HttpStatus.BAD_REQUEST);
        assertThat(studentExamRepository.findAllByExamId_AndTestRunIsTrue(exam1.getId())).isEmpty();
    }

    /**
     * The server resolves the requested exercise ids straight from the exercise repository, which accepts any id, so it
     * must reject ids that point outside the exam the test run belongs to. Otherwise an instructor could pull a foreign
     * exam's exercise into a test run of their own exam.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateTestRunRejectsExerciseOfAnotherExam() throws Exception {
        Exam ownExam = examUtilService.addTextModelingProgrammingExercisesToExam(examUtilService.addExam(course1), false, true);
        Exam foreignExam = examUtilService.addTextModelingProgrammingExercisesToExam(examUtilService.addExam(course1), false, true);

        List<Long> exerciseIds = new ArrayList<>(ownExam.getExerciseGroups().stream().map(exerciseGroup -> exerciseGroup.getExercises().iterator().next().getId()).toList());
        exerciseIds.add(foreignExam.getExerciseGroups().getFirst().getExercises().iterator().next().getId());
        CreateTestRunDTO testRunConfiguration = new CreateTestRunDTO(ownExam.getId(), exerciseIds, 6000);

        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + ownExam.getId() + "/test-runs", testRunConfiguration, StudentExamDTO.class,
                HttpStatus.CONFLICT);
        assertThat(studentExamRepository.findAllByExamId_AndTestRunIsTrue(ownExam.getId())).isEmpty();
    }

    /**
     * the server invokes SecurityUtils.setAuthorizationObject() so after invoking this method you need to "login" the user again
     *
     * @return the created test run
     * @throws Exception if errors occur
     */
    private StudentExam createTestRun() throws Exception {
        testRunExam = examUtilService.addExam(course1);
        testRunExam = examUtilService.addTextModelingProgrammingExercisesToExam(testRunExam, false, true);
        return createTestRun(testRunExam);
    }

    private StudentExam createTestRun(Exam exam) throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");

        // the client builds this list by iterating the exam's exercise groups in order, picking one exercise per
        // group; the order must be preserved end-to-end since StudentExam.exercises is an @OrderColumn list
        List<Long> exerciseIds = exam.getExerciseGroups().stream().map(exerciseGroup -> exerciseGroup.getExercises().iterator().next().getId()).toList();
        CreateTestRunDTO testRunConfiguration = new CreateTestRunDTO(exam.getId(), exerciseIds, 6000);

        var testRunsInDbBefore = studentExamRepository.findAllByExamId_AndTestRunIsTrue(exam.getId());
        var newTestRun = request.postWithResponseBody("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/test-runs", testRunConfiguration,
                StudentExamDTO.class, HttpStatus.OK);
        var testRunsInDbAfter = studentExamRepository.findAllByExamId_AndTestRunIsTrue(exam.getId());
        assertThat(testRunsInDbAfter).hasSize(testRunsInDbBefore.size() + 1);
        assertThat(newTestRun.testRun()).isTrue();
        assertThat(newTestRun.workingTime()).isEqualTo(6000);
        assertThat(newTestRun.user()).isNotNull();
        assertThat(newTestRun.user().id()).isEqualTo(instructor.getId());
        // the nested exam is intentionally omitted from this endpoint's response (see StudentExamDTO#withUser)
        assertThat(newTestRun.exam()).isNull();

        // reload from the repository: verifies actual persistence (not just the echoed response) and, since
        // StudentExam.exercises is an @OrderColumn list, that the exact order of exerciseIds was preserved
        StudentExam persistedTestRun = studentExamRepository.findByIdWithExercisesElseThrow(newTestRun.id());
        assertThat(persistedTestRun.getExercises().stream().map(Exercise::getId).toList()).containsExactlyElementsOf(exerciseIds);
        assertThat(persistedTestRun.getUser().getId()).isEqualTo(instructor.getId());
        assertThat(persistedTestRun.getWorkingTime()).isEqualTo(6000);
        assertThat(persistedTestRun.isTestRun()).isTrue();
        return persistedTestRun;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateTestRunSetsUpItsOwnParticipationNextToAGradedOne() throws Exception {
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        Exam exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, true);
        // A graded participation of the instructor, left over from an earlier attempt at the same exercise. The test run
        // reads back only its own participations, so this one must not make the setup skip creating one: the exercise
        // would then be conducted without a participation, and nothing the instructor submits could be saved.
        Exercise exerciseWithGradedParticipation = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        StudentParticipation gradedParticipation = new StudentParticipation();
        gradedParticipation.setParticipant(instructor);
        gradedParticipation.setExercise(exerciseWithGradedParticipation);
        gradedParticipation.setTestRun(false);
        gradedParticipation.setInitializationState(InitializationState.INITIALIZED);
        gradedParticipation.setInitializationDate(ZonedDateTime.now());
        studentParticipationRepository.save(gradedParticipation);

        StudentExam testRun = createTestRun(exam);

        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exerciseWithGradedParticipation.getId(), instructor.getId(), true))
                .as("the test run sets up its own participation even though a graded one already exists").isPresent();
        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exerciseWithGradedParticipation.getId(), instructor.getId(), false))
                .as("the graded participation is kept as it was rather than relabelled as a test run")
                .hasValueSatisfying(participation -> assertThat(participation.getId()).isEqualTo(gradedParticipation.getId()));

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var conduction = request.postWithResponseBody("/api/exam/courses/" + exam.getCourse().getId() + "/exams/" + exam.getId() + "/test-runs/" + testRun.getId() + "/conduction",
                null, StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(conduction.exercises()).filteredOn(exercise -> exercise.base().id() == exerciseWithGradedParticipation.getId()).singleElement()
                .as("the conduction serves the exercise with a participation to submit to").satisfies(exercise -> assertThat(exercise.base().studentParticipations()).isNotEmpty());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPreparingExerciseStartSetsUpAGradedParticipationNextToATestRunOne() throws Exception {
        // The other setup order: the test run exists first, and the graded participation is prepared afterwards. It must
        // be insertable next to the test run's row rather than collide with it on the unique attempt, and it must not
        // consume the test run's participation either.
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        Exam exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, true);
        Exercise sharedExercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        createTestRun(exam);
        var testRunParticipation = studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(sharedExercise.getId(), instructor.getId(), true)
                .orElseThrow();
        int testRunSubmissionCount = testRunParticipation.getSubmissions().size();

        // the same instructor is also a registered participant of the exam, with a student exam of their own
        StudentExam studentExam = new StudentExam();
        studentExam.setExam(exam);
        studentExam.setUser(instructor);
        studentExam.setExercises(List.of(sharedExercise));
        studentExam.setWorkingTime(exam.getWorkingTime());
        studentExam.setSubmitted(false);
        studentExamRepository.save(studentExam);

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        ExamPrepareExercisesTestUtil.prepareExerciseStart(request, exam, exam.getCourse());

        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(sharedExercise.getId(), instructor.getId(), false))
                .as("the graded participation is set up next to the test run one").isPresent();
        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(sharedExercise.getId(), instructor.getId(), true))
                .as("the test run participation and its submissions are left untouched")
                .hasValueSatisfying(participation -> assertThat(participation.getId()).isEqualTo(testRunParticipation.getId()))
                .hasValueSatisfying(participation -> assertThat(participation.getSubmissions()).hasSize(testRunSubmissionCount));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPracticeExamTestRunConductionDoesNotCreateAdditionalParticipations() throws Exception {
        Exam practiceExam = examUtilService.addPracticeExam(course1);
        practiceExam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam, false, true);
        StudentExam testRun = createTestRun(practiceExam);
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");

        Set<Long> participationIdsBeforeConduction = testRun.getExercises().stream()
                .flatMap(exercise -> studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), instructor.getId()).stream()).map(StudentParticipation::getId)
                .collect(Collectors.toSet());
        assertThat(participationIdsBeforeConduction).hasSize(testRun.getExercises().size());
        // The conduction reads only the participations of the test run side, so the ones the test run created have to be stored on that side
        assertThat(testRun.getExercises()).allSatisfy(
                exercise -> assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), instructor.getId(), true))
                        .as("the test run participation of exercise %s", exercise.getId()).isPresent());

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var conduction = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam.getId() + "/test-runs/" + testRun.getId() + "/conduction",
                null, StudentExamForConductionDTO.class, HttpStatus.OK);

        Set<Long> participationIdsAfterConduction = testRun.getExercises().stream()
                .flatMap(exercise -> studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), instructor.getId()).stream()).map(StudentParticipation::getId)
                .collect(Collectors.toSet());
        assertThat(participationIdsAfterConduction).isEqualTo(participationIdsBeforeConduction);
        assertThat(conduction.exercises()).as("every exercise is conducted with a participation to submit to")
                .allSatisfy(exercise -> assertThat(exercise.base().studentParticipations()).isNotEmpty());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void submitTestRunRequiresCurrentInstructorRoleBeforeChangingState() throws Exception {
        var owner = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var exam = examUtilService.addExamWithExerciseGroup(course1, true);
        var group = exam.getExerciseGroups().getFirst();
        var exercise = TextExerciseFactory.generateTextExerciseForExam(group);
        exerciseRepository.save(exercise);
        group.addExercise(exercise);
        var testRun = createTestRun(exam);
        userUtilService.changeUser(owner.getLogin());
        String base = "/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId();
        var body = request.postWithResponseBody(base + "/test-runs/" + testRun.getId() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.OK);
        var receivedExercise = body.exercises().getFirst();
        long submissionId = submission(receivedExercise).base().id();
        var storedSubmission = (TextSubmission) submissionRepository.findByIdWithResultsElseThrow(submissionId);
        String originalText = storedSubmission.getText();
        var originalSubmitted = storedSubmission.isSubmitted();
        var originalSubmissionDate = storedSubmission.getSubmissionDate();
        var originalResultIds = storedSubmission.getResults().stream().map(Result::getId).toList();
        long submissionCount = submissionRepository.count();
        long resultCount = resultRepository.count();
        var handIn = SubmitStudentExamRequests.of(body,
                Map.of(participation(receivedExercise).base().id(), new TextExamSubmissionDTO(submissionId, "Last-second test run changes", null)));

        userUtilService.unenrollUserFromCourseByRole(owner, course1, CourseRole.INSTRUCTOR);
        userUtilService.enrollUserInCourse(owner, course1, CourseRole.STUDENT);
        request.postWithoutResponseBody(base + "/student-exams/submit", handIn, HttpStatus.FORBIDDEN, null);

        var rejectedAttempt = studentExamRepository.findByIdElseThrow(testRun.getId());
        assertThat(rejectedAttempt.isSubmitted()).isFalse();
        assertThat(rejectedAttempt.getSubmissionDate()).isNull();
        var unchangedSubmission = (TextSubmission) submissionRepository.findByIdWithResultsElseThrow(submissionId);
        assertThat(unchangedSubmission.getText()).isEqualTo(originalText);
        assertThat(unchangedSubmission.isSubmitted()).isEqualTo(originalSubmitted);
        assertThat(unchangedSubmission.getSubmissionDate()).isEqualTo(originalSubmissionDate);
        assertThat(unchangedSubmission.getResults()).extracting(Result::getId).containsExactlyInAnyOrderElementsOf(originalResultIds);
        assertThat(submissionRepository.count()).isEqualTo(submissionCount);
        assertThat(resultRepository.count()).isEqualTo(resultCount);

        userUtilService.enrollUserInCourse(owner, course1, CourseRole.INSTRUCTOR);
        request.postWithoutResponseBody(base + "/student-exams/submit", handIn, HttpStatus.OK, null);
        var submittedAttempt = studentExamRepository.findByIdElseThrow(testRun.getId());
        assertThat(submittedAttempt.isSubmitted()).isTrue();
        assertThat(submittedAttempt.getSubmissionDate()).isNotNull();
        assertThat(((TextSubmission) submissionRepository.findByIdWithResultsElseThrow(submissionId)).getText()).isEqualTo("Last-second test run changes");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitTestRun() throws Exception {
        var testRun = createTestRun();
        testRunExam.setPublishResultsDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(testRunExam);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var testRunResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, StudentExamForConductionDTO.class,
                HttpStatus.OK);

        assertThat(testRunResponse.exercises()).allSatisfy(exercise -> assertThat(submission(exercise)).isNotNull());
        var quizExercise = firstExercise(testRunResponse.exercises(), ExerciseType.QUIZ);
        QuizExamSubmissionDTO quizSubmission = submitQuizInExam(quizExercise);

        ZonedDateTime oldSubmissionDate = ZonedDateTime.now().minusDays(1);
        QuizSubmission persistedQuizSubmission = quizSubmissionTestRepository.findById(quizSubmission.id()).orElseThrow();
        persistedQuizSubmission.setSubmissionDate(oldSubmissionDate);
        quizSubmissionTestRepository.saveAndFlush(persistedQuizSubmission);

        Instant beforeInitialEvaluation = Instant.now();
        request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/submit",
                SubmitStudentExamRequests.of(testRunResponse, Map.of(participation(quizExercise).base().id(), quizSubmission)), HttpStatus.OK, null);
        Instant afterInitialEvaluation = Instant.now();
        var summary = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/" + testRunResponse.id() + "/summary", HttpStatus.OK,
                StudentExamForSummaryDTO.class);

        var summarySubmission = submission(firstExercise(summary.exercises(), ExerciseType.QUIZ));
        assertThat(summarySubmission.quizSubmission().scoreInPoints()).as("a genuine test run keeps evaluated scores before real result publication").isEqualTo(4D);
        assertThat(summarySubmission.base().results()).as("a genuine test run keeps its completed result on the owner summary").singleElement()
                .satisfies(result -> assertThat(result.score()).isEqualTo(44.4));
        assertThat(summarySubmission.quizSubmission().submittedAnswers()).hasSize(3);
        assertThat(summarySubmission.quizSubmission().submittedAnswers()).allSatisfy(answer -> assertThat(answer.scoreInPoints()).isNotNull());

        Result initialResult = checkQuizSubmission(quizExercise.base().id(), quizSubmission.id());
        assertThat(initialResult.getCompletionDate().toInstant()).isBetween(beforeInitialEvaluation, afterInitialEvaluation).isNotEqualTo(oldSubmissionDate.toInstant());

        ZonedDateTime staleCompletionDate = ZonedDateTime.now().minusHours(1);
        initialResult.setCompletionDate(staleCompletionDate);
        resultRepository.saveAndFlush(initialResult);

        var submittedTestRun = studentExamRepository.findAllTestRunsWithExercisesParticipationsSubmissionsResultsByExamId(testRunExam.getId()).getFirst();
        // reconnect references so that the following method works
        submittedTestRun.getExercises().forEach(exercise -> exercise.getStudentParticipations().forEach(studentParticipation -> studentParticipation.setExercise(exercise)));
        // invoke a second time to test the else case in this method
        SecurityUtils.setAuthorizationObject();
        Instant beforeCompletionDateRepair = Instant.now();
        examQuizService.evaluateQuizParticipationsForTestRunAndPracticeExam(submittedTestRun);
        Instant afterCompletionDateRepair = Instant.now();

        // make sure that the existing result is repaired and no second result is created
        Result repairedResult = checkQuizSubmission(quizExercise.base().id(), quizSubmission.id());
        assertThat(repairedResult.getId()).isEqualTo(initialResult.getId());
        assertThat(repairedResult.getCompletionDate().toInstant()).isBetween(beforeCompletionDateRepair, afterCompletionDateRepair).isNotEqualTo(staleCompletionDate.toInstant());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitTextExerciseDuringTestRun() throws Exception {
        // Create a test run and get conduction data (which creates participations + submissions)
        var testRun = createTestRun();
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var testRunResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, StudentExamForConductionDTO.class,
                HttpStatus.OK);

        // Simulate the student saving the text submission during the exam (the code path that was broken for test runs)
        saveText(firstExercise(testRunResponse.exercises(), ExerciseType.TEXT), "Updated text submission during test run");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitModelingExerciseDuringTestRun() throws Exception {
        var testRun = createTestRun();
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var testRunResponse = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/test-runs/" + testRun.getId() + "/conduction", null, StudentExamForConductionDTO.class,
                HttpStatus.OK);

        // Simulate saving the modeling submission during the exam test run
        saveModel(firstExercise(testRunResponse.exercises(), ExerciseType.MODELING), "{\"updated\": true}", null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testTestRunGradeSummaryDoesNotReturn404() throws Exception {
        testRunExam = examUtilService.addTextModelingProgrammingExercisesToExam(examUtilService.addExam(course1), false, true);
        testRunExam.setPublishResultsDate(ZonedDateTime.now());
        testRunExam.setExampleSolutionPublicationDate(ZonedDateTime.now().plusDays(2));
        examRepository.save(testRunExam);
        User instructor1 = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        StudentExam testRun = examUtilService.setupTestRunForExamWithExerciseGroupsForInstructor(testRunExam, instructor1, testRunExam.getExerciseGroups());
        testRun.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(testRun);

        StudentExamWithGradeDTO studentExamGradeInfoFromServer = request.get("/api/exam/courses/" + course1.getId() + "/exams/" + testRunExam.getId() + "/student-exams/"
                + testRun.getId() + "/grade-summary?userId=" + instructor1.getId() + "&isTestRun=true", HttpStatus.OK, StudentExamWithGradeDTO.class);

        assertThat(studentExamGradeInfoFromServer.achievedPointsPerExercise()).hasSize(testRunExam.getExerciseGroups().size());
    }

    private Result checkQuizSubmission(long quizExerciseId, long quizSubmissionId) {

        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExerciseId)).hasSize(1);

        List<Result> results = resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExerciseId);
        assertThat(results).hasSize(1);
        var result = results.getFirst();
        assertThat(result.getSubmission().getId()).isEqualTo(quizSubmissionId);
        assertThat(result.getCompletionDate()).isNotNull();

        assertThat(result.getScore()).isEqualTo(44.4);
        var resultQuizSubmission = (QuizSubmission) result.getSubmission();
        resultQuizSubmission = quizSubmissionTestRepository.findWithEagerResultAndFeedbackById(resultQuizSubmission.getId()).orElseThrow();
        assertThat(resultQuizSubmission.getScoreInPoints()).isEqualTo(4D);
        var submittedAnswers = resultQuizSubmission.getSubmittedAnswers();
        for (SubmittedAnswer submittedAnswer : submittedAnswers) {
            // MC submitted answers 0 points as one correct and one false -> ALL_OR_NOTHING
            if (submittedAnswer instanceof MultipleChoiceSubmittedAnswer) {
                assertThat(submittedAnswer.getScoreInPoints()).isEqualTo(4D);
            } // DND submitted answers 0 points as one correct and two false -> PROPORTIONAL_WITH_PENALTY
              // or
              // SA submitted answers 0 points as one correct and one false -> PROPORTIONAL_WITHOUT_PENALTY
            else if (submittedAnswer instanceof DragAndDropSubmittedAnswer || submittedAnswer instanceof ShortAnswerSubmittedAnswer) {
                assertThat(submittedAnswer.getScoreInPoints()).isZero();
            }
        }
        return result;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSubmitAndUnSubmitStudentExamAfterExamIsOver() throws Exception {
        StudentExam studentExam = prepareStudentExamsForConduction(false, true, 1).getFirst();

        // now we change to the point of time when the student exam needs to be submitted
        // IMPORTANT NOTE: this needs to be configured in a way that the individual student exam ended, but we are still in the grace period time
        exam2.setStartDate(ZonedDateTime.now().minusMinutes(10));
        studentExam.setStartedAndStartDate(ZonedDateTime.now().minusMinutes(8));
        exam2.setEndDate(ZonedDateTime.now().minusMinutes(5));
        exam2 = examRepository.save(exam2);
        studentExam = studentExamRepository.saveWithStartAndHandIn(studentExam);
        assertThat(studentExam.isSubmitted()).isFalse();
        assertThat(studentExam.getSubmissionDate()).isNull();

        // submitting the exam, although the endDate is over
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.put("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-submitted", null,
                HttpStatus.FORBIDDEN);
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        request.put("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-submitted", null,
                HttpStatus.FORBIDDEN);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.put("/api/exam/courses/" + course1.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-submitted", null,
                HttpStatus.CONFLICT);
        StudentExamDTO submitResponse = request.putWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-submitted", null, StudentExamDTO.class,
                HttpStatus.OK);
        assertThat(submitResponse.id()).isEqualTo(studentExam.getId());
        assertThat(submitResponse.submitted()).isTrue();
        assertThat(submitResponse.submissionDate()).isNotNull();
        // no exercise/user data leaks through this endpoint's response (see StudentExamDTO#of)
        assertThat(submitResponse.exam()).isNull();
        assertThat(submitResponse.user()).isNull();
        studentExam = studentExamRepository.findById(studentExam.getId()).orElseThrow();
        assertThat(studentExam.isSubmitted()).isTrue();
        assertThat(studentExam.getSubmissionDate()).isNotNull();
        // the submission date of the first submission stays
        assertThat(studentExamRepository.submitStudentExamIfNotSubmitted(studentExam.getId(), ZonedDateTime.now(), "other", Instant.now())).isZero();
        assertThat(studentExamRepository.findByIdElseThrow(studentExam.getId()).getSubmissionDate()).isEqualTo(studentExam.getSubmissionDate());

        // setting the exam to unsubmitted again
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.put("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-unsubmitted", null,
                HttpStatus.FORBIDDEN);
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        request.put("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-unsubmitted", null,
                HttpStatus.FORBIDDEN);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.put("/api/exam/courses/" + course1.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-unsubmitted", null,
                HttpStatus.CONFLICT);
        StudentExamDTO unsubmitResponse = request.putWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/student-exams/" + studentExam.getId() + "/toggle-to-unsubmitted", null, StudentExamDTO.class,
                HttpStatus.OK);
        assertThat(unsubmitResponse.id()).isEqualTo(studentExam.getId());
        assertThat(unsubmitResponse.submitted()).isFalse();
        assertThat(unsubmitResponse.submissionDate()).isNull();
        // no exercise/user data leaks through this endpoint's response (see StudentExamDTO#of)
        assertThat(unsubmitResponse.exam()).isNull();
        assertThat(unsubmitResponse.user()).isNull();
        studentExam = studentExamRepository.findById(studentExam.getId()).orElseThrow();
        assertThat(studentExam.isSubmitted()).isFalse();
        assertThat(studentExam.getSubmissionDate()).isNull();
        assertThat(studentExamRepository.unsubmitStudentExam(studentExam.getId(), "other", Instant.now())).isZero();
    }

    // StudentExamResource - getStudentExamForPracticeExamForConduction
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForConduction_NoStudentExamFound() throws Exception {
        createActivePracticeExam();
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + 5555L + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForConduction_NoExamAccess() throws Exception {
        createActivePracticeExam();
        createFinishedPracticeExam();
        StudentExam studentExam = examUtilService.addStudentExamForPracticeExam(practiceExam2, userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForConduction_NotVisible() throws Exception {
        Exam exam = examUtilService.addPracticeExam(course1);
        exam.setVisibleDate(ZonedDateTime.now().plusMinutes(60));
        examRepository.save(exam);
        StudentExam studentExam = examUtilService.addStudentExamForPracticeExam(exam, userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetStudentExamForPracticeExamForConduction_UserIdMismatch() throws Exception {
        createActivePracticeExam();
        request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExamForPracticeExam1.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetStudentExamForPracticeExamForConduction_realExam() throws Exception {
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForConduction_success() throws Exception {
        createActivePracticeExam();
        StudentExamForConductionDTO studentExamReceived = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExamForPracticeExam1.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(studentExamReceived.id()).isEqualTo(studentExamForPracticeExam1.getId());
        var persistedStart = studentExamRepository.findByIdElseThrow(studentExamReceived.id()).getStartedDate();
        assertThat(studentExamReceived.startedDate()).isNotNull().isEqualTo(persistedStart);
    }

    // StudentExamResource - getStudentExamsForCoursePerUser

    @Test
    @WithMockUser(username = OTHER_STUDENT, roles = "USER")
    void testGetStudentExamsForCoursePerUser_NoCourseAccess() throws Exception {
        createActivePracticeExam();
        examUtilService.addStudentExamForPracticeExam(practiceExam1, userUtilService.getUserByLogin(OTHER_STUDENT));
        request.getList("/api/exam/courses/" + course1.getId() + "/practice-exams-per-user", HttpStatus.FORBIDDEN, StudentExamDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamsForCoursePerUser_success() throws Exception {
        createExam2();
        createActivePracticeExam();
        createFinishedPracticeExam();
        examUtilService.addStudentExamForPracticeExam(exam2, userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        List<StudentExamDTO> studentExamListReceived = request.getList("/api/exam/courses/" + course1.getId() + "/practice-exams-per-user", HttpStatus.OK, StudentExamDTO.class);
        var attempts = assertThatDb(() -> studentExamRepository.findPracticeAttempts(student1.getId(), course1.getId())).hasBeenCalledTimes(1);
        assertThat(attempts).extracting(StudentExamDTO.PracticeAttemptDTO::id)
                .containsExactlyInAnyOrderElementsOf(studentExamListReceived.stream().map(StudentExamDTO::id).toList());
        assertThat(studentExamListReceived).hasSizeGreaterThanOrEqualTo(2);
        assertThat(studentExamListReceived).extracting(StudentExamDTO::id).contains(studentExamForPracticeExam1.getId(), studentExamForPracticeExam2.getId());
        // the client reads exam.id/.course.id (setAccessRightsForCourse) and exam.workingTime/.practiceExam (working-time display)
        StudentExamDTO dtoForPracticeExam1 = studentExamListReceived.stream().filter(dto -> dto.id() == studentExamForPracticeExam1.getId()).findFirst().orElseThrow();
        StudentExamDTO dtoForPracticeExam2 = studentExamListReceived.stream().filter(dto -> dto.id() == studentExamForPracticeExam2.getId()).findFirst().orElseThrow();
        assertThat(dtoForPracticeExam1.exam()).isNotNull();
        assertThat(dtoForPracticeExam1.exam().id()).isEqualTo(practiceExam1.getId());
        assertThat(dtoForPracticeExam2.exam()).isNotNull();
        assertThat(dtoForPracticeExam2.exam().id()).isEqualTo(practiceExam2.getId());
        assertThat(studentExamListReceived).allSatisfy(dto -> {
            assertThat(dto.exam()).isNotNull();
            assertThat(!dto.exam().examMode().isReal()).isTrue();
            assertThat(dto.exam().course()).isNotNull();
            assertThat(dto.exam().course().id()).isEqualTo(course1.getId());
            // user is intentionally omitted from this endpoint's response (see StudentExamDTO#withExam)
            assertThat(dto.user()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamsForCoursePerUser_success_noStudentExams() throws Exception {
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        List<StudentExamDTO> studentExamListReceived = request.getList("/api/exam/courses/" + course2.getId() + "/practice-exams-per-user", HttpStatus.OK, StudentExamDTO.class);
        assertThat(studentExamListReceived).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamsForCoursePerUser_deprecatedPathStillWorks() throws Exception {
        createExam2();
        createActivePracticeExam();
        examUtilService.addStudentExamForPracticeExam(exam2, userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        List<StudentExamDTO> viaNewPath = request.getList("/api/exam/courses/" + course1.getId() + "/practice-exams-per-user", HttpStatus.OK, StudentExamDTO.class);
        List<StudentExamDTO> viaDeprecatedPath = request.getList("/api/exam/courses/" + course1.getId() + "/test-exams-per-user", HttpStatus.OK, StudentExamDTO.class);
        assertThat(viaDeprecatedPath).isNotEmpty().extracting(StudentExamDTO::id).containsExactlyInAnyOrderElementsOf(viaNewPath.stream().map(StudentExamDTO::id).toList());
    }

    // StudentExamResource - getStudentExamForPracticeExamForSummary

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForSummary_NoStudentExamFound() throws Exception {
        createActivePracticeExam();
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + 5555L + "/summary", HttpStatus.NOT_FOUND,
                StudentExamForSummaryDTO.class);
    }

    @Test
    @WithMockUser(username = OTHER_STUDENT, roles = "USER")
    void testGetStudentExamForPracticeExamForSummary_NoCourseAccess() throws Exception {
        createActivePracticeExam();
        StudentExam studentExam = examUtilService.addStudentExamForPracticeExam(practiceExam1, userUtilService.getUserByLogin(OTHER_STUDENT));
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExam.getId() + "/summary", HttpStatus.FORBIDDEN,
                StudentExamForSummaryDTO.class);
    }

    @Test
    @WithMockUser(username = OTHER_STUDENT, roles = "USER")
    void testGetStudentExamForPracticeExamForSummary_NoExamAccess() throws Exception {
        createActivePracticeExam();
        Exam exam99 = examUtilService.addPracticeExam(course1);
        StudentExam studentExam99 = examUtilService.addStudentExamForPracticeExam(exam99, userUtilService.getUserByLogin(OTHER_STUDENT));
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExam99.getId() + "/summary", HttpStatus.FORBIDDEN,
                StudentExamForSummaryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForSummary_NotVisible() throws Exception {
        createFinishedPracticeExam();
        Exam exam = examUtilService.addPracticeExam(course1);
        exam.setVisibleDate(ZonedDateTime.now().plusMinutes(60));
        examRepository.save(exam);
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/student-exams/" + studentExamForPracticeExam2.getId() + "/summary", HttpStatus.FORBIDDEN,
                StudentExamForSummaryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetStudentExamForPracticeExamForSummary_UserIdMismatch() throws Exception {
        createActivePracticeExam();
        createFinishedPracticeExam();
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExamForPracticeExam2.getId() + "/summary",
                HttpStatus.FORBIDDEN, StudentExamForSummaryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForSummary_realExam() throws Exception {
        studentExam1.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(studentExam1);
        request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/summary", HttpStatus.OK,
                StudentExamForSummaryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForSummary_success() throws Exception {
        createFinishedPracticeExam();
        StudentExamForSummaryDTO studentExamReceived = request.get(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam2.getId() + "/student-exams/" + studentExamForPracticeExam2.getId() + "/summary", HttpStatus.OK,
                StudentExamForSummaryDTO.class);
        assertThat(studentExamReceived.id()).isEqualTo(studentExamForPracticeExam2.getId());
    }

    // StudentExamRessource - GetStudentExamForConduction
    @Test
    @WithMockUser(username = OTHER_STUDENT, roles = "USER")
    void testGetStudentExamForConduction_notRegisteredInCourse() throws Exception {
        createActivePracticeExam();
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExam1.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForConduction_studentExamNotExistent() throws Exception {
        createActivePracticeExam();
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + 5555L + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForConduction_examIdNotMatching() throws Exception {
        createActivePracticeExam();
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + 2 + "/student-exams/" + studentExam1.getId() + "/conduction",
                null, StudentExamForConductionDTO.class, HttpStatus.CONFLICT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForConduction_realExam() throws Exception {
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam1.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForConduction_successful() throws Exception {
        createActivePracticeExam();
        StudentExamForConductionDTO studentExamRetrieved = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/" + studentExamForPracticeExam1.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(studentExamRetrieved.id()).isEqualTo(studentExamForPracticeExam1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForConduction_notVisible() throws Exception {
        Exam practiceExam = examUtilService.addPracticeExam(course1);
        practiceExam.setVisibleDate(ZonedDateTime.now().plusMinutes(60));
        practiceExam = examRepository.save(practiceExam);
        StudentExam studentExam = examUtilService.addStudentExamWithUser(practiceExam, userUtilService.getUserByLogin(TEST_PREFIX + "student1"));

        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testConductionOfPracticeExam_successful() throws Exception {
        Exam practiceExamWithExercises = examUtilService.addPracticeExam(course1);
        practiceExamWithExercises = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithExercises, false, true);
        practiceExamWithExercises.setExamMaxPoints(19);
        practiceExamWithExercises.setVisibleDate(ZonedDateTime.now().minusHours(1));
        practiceExamWithExercises.setStartDate(ZonedDateTime.now().minusMinutes(30));
        practiceExamWithExercises.setWorkingTime(6000);
        var examUser5 = new ExamUser();
        examUser5.setExam(practiceExamWithExercises);
        examUser5.setUser(student1);
        examUser5 = examUserRepository.save(examUser5);
        practiceExamWithExercises.addExamUser(examUser5);
        practiceExamWithExercises = examRepository.save(practiceExamWithExercises);

        // Step 1: Call /start
        var studentExamForStart = openOwnStudentExam(request, course1.getId(), practiceExamWithExercises.getId());

        assertThat(studentExamForStart.user().id()).isEqualTo(student1.getId());
        assertThat(studentExamForStart.exam().id()).isEqualTo(practiceExamWithExercises.getId());
        assertThat(studentExamForStart.started()).isFalse();
        assertThat(studentExamForStart.submitted()).isFalse();
        assertThat(studentExamForStart.startedDate()).isNull();
        assertThat(studentExamForStart.submissionDate()).isNull();

        // Step 2: Call /conduction to get the exam with exercises and started date set
        StudentExamForConductionDTO studentExamForConduction = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithExercises.getId() + "/student-exams/" + studentExamForStart.id() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        assertThat(studentExamForConduction.id()).isEqualTo(studentExamForStart.id());
        assertThat(studentExamForConduction.user().id()).isEqualTo(student1.getId());
        assertThat(studentExamForConduction.exam().id()).isEqualTo(practiceExamWithExercises.getId());
        assertThat(studentExamForConduction.started()).isTrue();
        assertThat(studentExamForConduction.submitted()).isFalse();
        // Acceptance range, startedDate is to be set to now()
        assertThat(ZonedDateTime.now().minusSeconds(10).isBefore(studentExamForConduction.startedDate())).isTrue();
        assertThat(ZonedDateTime.now().plusSeconds(10).isAfter(studentExamForConduction.startedDate())).isTrue();
        assertThat(studentExamForConduction.submissionDate()).isNull();
        assertThat(studentExamForConduction.exercises()).hasSize(3);
        var quizExercise = studentExamForConduction.exercises().get(2);
        assertThat(quizExercise.base().exerciseType()).isEqualTo(ExerciseType.QUIZ);
        assertThat(quizQuestions(quizExercise)).hasSize(3);

        for (var studentParticipation : findNonQuizParticipations(studentExamRepository.findByIdWithExercisesElseThrow(studentExamForConduction.id()))) {
            // Acceptance range, initialization Date is to be set to now()
            assertThat(ZonedDateTime.now().minusSeconds(10).isBefore(studentParticipation.getInitializationDate())).isTrue();
            assertThat(ZonedDateTime.now().plusSeconds(10).isAfter(studentParticipation.getInitializationDate())).isTrue();
            // Compare started date and initialization Date
            assertThat(studentParticipation.getInitializationDate()).isCloseTo(studentExamForConduction.startedDate(), within(1, ChronoUnit.SECONDS));
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void retryAfterAnotherPracticeAttemptUsesTheSameTextParticipationForConductionAndAutosave() throws Exception {
        createActivePracticeExam();
        var practice = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var text = practice.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream()).filter(TextExercise.class::isInstance).findFirst().orElseThrow();
        var first = studentExamForPracticeExam1;
        first.setExercises(List.of(text));
        studentExamRepository.save(first);
        studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(first);
        var originalId = first.getStudentParticipations().iterator().next().getId();

        // Simulate a later setup failure. Another attempt starts before the first one retries.
        var second = examUtilService.addStudentExamForPracticeExam(practice, student1);
        second.setExercises(List.of(text));
        studentExamRepository.save(second);
        studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(second);
        var otherId = second.getStudentParticipations().iterator().next().getId();

        userUtilService.changeUser(TEST_PREFIX + "student1");
        var response = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practice.getId() + "/student-exams/" + first.getId() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        var target = studentParticipationRepository.findLatestSubmitTargetByExerciseIdAndStudentId(text.getId(), student1.getId()).orElseThrow();
        assertThat(target.id()).isEqualTo(originalId);
        assertThat(participation(firstExercise(response.exercises(), ExerciseType.TEXT)).base().id()).isEqualTo(target.id());
        assertThat(studentExamRepository.findWithStudentParticipationsById(first.getId()).orElseThrow().getStudentParticipations()).extracting(StudentParticipation::getId)
                .containsExactly(target.id());
        assertThat(studentExamRepository.findWithStudentParticipationsById(second.getId()).orElseThrow().getStudentParticipations()).extracting(StudentParticipation::getId)
                .containsExactly(otherId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void failedGitTokenRollsBackPracticeAttemptAndKeepsPriorAttemptActive() {
        var practice = examUtilService.addTextModelingProgrammingExercisesToExam(examUtilService.addPracticeExam(course1), true, false);
        var exercise = practice.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream()).filter(ProgrammingExercise.class::isInstance).findFirst()
                .orElseThrow();
        var prior = new ProgrammingExerciseStudentParticipation();
        prior.setParticipant(student1);
        prior.setExercise(exercise);
        prior.setInitializationState(InitializationState.INITIALIZED);
        prior.setAttempt(0);
        studentParticipationRepository.saveAndFlush(prior);

        var next = new ProgrammingExerciseStudentParticipation();
        next.setParticipant(student1);
        next.setExercise(exercise);
        next.setInitializationState(InitializationState.UNINITIALIZED);
        next.setAttempt(1);
        assertThatThrownBy(() -> studentParticipationRepository.insertPracticeExamAttempt(next, List.of(prior.getId()), inserted -> {
            assertThat(inserted.getId()).isNotNull();
            throw new DataIntegrityViolationException("Token write failed");
        })).isInstanceOf(DataIntegrityViolationException.class).hasMessage("Token write failed");
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student1.getId())).singleElement().satisfies(saved -> {
            assertThat(saved.getId()).isEqualTo(prior.getId());
            assertThat(saved.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testConductionOfPracticeExam_secondAttemptReusesExercises() throws Exception {
        Exam practiceExamWithExercises = examUtilService.addPracticeExam(course1);
        practiceExamWithExercises = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithExercises, false, true);
        practiceExamWithExercises.setExamMaxPoints(19);
        practiceExamWithExercises.setVisibleDate(ZonedDateTime.now().minusHours(1));
        practiceExamWithExercises.setStartDate(ZonedDateTime.now().minusMinutes(30));
        practiceExamWithExercises.setWorkingTime(6000);
        var examUser = new ExamUser();
        examUser.setExam(practiceExamWithExercises);
        examUser.setUser(student1);
        examUserRepository.save(examUser);
        practiceExamWithExercises.addExamUser(examUser);
        practiceExamWithExercises = examRepository.save(practiceExamWithExercises);

        String studentExamsUrl = "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithExercises.getId() + "/student-exams/";
        var firstAttempt = openOwnStudentExam(request, course1.getId(), practiceExamWithExercises.getId());
        var firstConduction = request.postWithResponseBody(studentExamsUrl + firstAttempt.id() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.OK);

        // Explicitly restore the user to fix the test security context because the previous call mutated it
        // when startExercises -> setUpExerciseParticipationsAndSubmissions invoked SecurityUtils.setAuthorizationObject()
        userUtilService.changeUser("studexamstudent1");

        var body = objectMapper.createObjectNode();
        body.put("id", firstAttempt.id());
        body.set("exercises", objectMapper.createArrayNode());

        request.postWithoutResponseBody(studentExamsUrl + "submit", body, HttpStatus.OK);

        var secondAttempt = openOwnStudentExam(request, course1.getId(), practiceExamWithExercises.getId());
        assertThat(secondAttempt.id()).isNotEqualTo(firstAttempt.id());
        var secondConduction = request.postWithResponseBody(studentExamsUrl + secondAttempt.id() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.OK);

        assertThat(secondConduction.exercises()).hasSize(3);
        assertThat(participationIds(secondConduction)).hasSize(3);
        assertThat(participationIds(firstConduction)).doesNotContainAnyElementsOf(participationIds(secondConduction));
    }

    private static List<Long> participationIds(StudentExamForConductionDTO studentExam) {
        return studentExam.exercises().stream().flatMap(exercise -> exercise.base().studentParticipations().stream()).map(participation -> participation.base().id()).toList();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testConductionOfPracticeExamWithSupervisedSessionUsesFixedSupervisedSessionEndDate() throws Exception {
        Exam practiceExamWithSupervisedSession = examUtilService.addPracticeExam(course1);
        practiceExamWithSupervisedSession = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession, false, true);
        practiceExamWithSupervisedSession.setExamMode(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
        practiceExamWithSupervisedSession.setExamMaxPoints(19);
        practiceExamWithSupervisedSession.setVisibleDate(ZonedDateTime.now().minusHours(1));
        practiceExamWithSupervisedSession.setStartDate(ZonedDateTime.now().minusMinutes(10));
        practiceExamWithSupervisedSession.setWorkingTime(3600);
        practiceExamWithSupervisedSession.setEndDate(ZonedDateTime.now().plusHours(2));
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        // Register student to exam
        var examUser = new ExamUser();
        examUser.setUser(student1);
        examUser.setExam(practiceExamWithSupervisedSession);
        examUserRepository.save(examUser);
        practiceExamWithSupervisedSession.addExamUser(examUser);
        practiceExamWithSupervisedSession = examRepository.save(practiceExamWithSupervisedSession);

        // Add pre-generated student exam for the active supervised session
        examUtilService.addStudentExamForPracticeExam(practiceExamWithSupervisedSession, student1);

        var studentExamForStart = openOwnStudentExam(request, course1.getId(), practiceExamWithSupervisedSession.getId());

        StudentExamForConductionDTO studentExamForConduction = request.postWithResponseBody(
                "/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession.getId() + "/student-exams/" + studentExamForStart.id() + "/conduction", null,
                StudentExamForConductionDTO.class, HttpStatus.OK);

        assertThat(studentExamForConduction.workingTime()).isEqualTo(practiceExamWithSupervisedSession.getWorkingTime());
        assertThat(studentExamRepository.findByIdWithExercisesElseThrow(studentExamForConduction.id()).getIndividualEndDate())
                .isCloseTo(practiceExamWithSupervisedSession.getStartDate().plusSeconds(practiceExamWithSupervisedSession.getWorkingTime()), within(10, ChronoUnit.SECONDS));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testConductionOfPracticeExamWithSupervisedSessionPracticeAttemptBoundary() {
        Exam practiceExamWithSupervisedSession = new Exam();
        practiceExamWithSupervisedSession.setExamMode(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
        ZonedDateTime startDate = ZonedDateTime.now().minusMinutes(10);
        practiceExamWithSupervisedSession.setStartDate(startDate);
        int workingTime = 3600;
        practiceExamWithSupervisedSession.setWorkingTime(workingTime);

        // Supervised session end date is startDate + workingTime
        ZonedDateTime supervisedSessionEndDate = practiceExamWithSupervisedSession.getSupervisedSessionEndDate();

        // 1. Started exactly at supervisedSessionEndDate
        StudentExam studentExamAtBoundary = new StudentExam();
        studentExamAtBoundary.setExam(practiceExamWithSupervisedSession);
        studentExamAtBoundary.setWorkingTime(workingTime);
        studentExamAtBoundary.setStartedAndStartDate(supervisedSessionEndDate);

        assertThat(studentExamAtBoundary.getIndividualEndDate()).isEqualTo(supervisedSessionEndDate.plusSeconds(workingTime));

        // 2. Started strictly after supervisedSessionEndDate
        StudentExam studentExamAfterBoundary = new StudentExam();
        studentExamAfterBoundary.setExam(practiceExamWithSupervisedSession);
        studentExamAfterBoundary.setWorkingTime(workingTime);
        ZonedDateTime afterSupervisedSessionEndDate = supervisedSessionEndDate.plusSeconds(1);
        studentExamAfterBoundary.setStartedAndStartDate(afterSupervisedSessionEndDate);

        assertThat(studentExamAfterBoundary.getIndividualEndDate()).isEqualTo(afterSupervisedSessionEndDate.plusSeconds(workingTime));

        // 3. Started strictly before supervisedSessionEndDate
        StudentExam studentExamBeforeBoundary = new StudentExam();
        studentExamBeforeBoundary.setExam(practiceExamWithSupervisedSession);
        studentExamBeforeBoundary.setWorkingTime(workingTime);
        ZonedDateTime beforeSupervisedSessionEndDate = supervisedSessionEndDate.minusSeconds(1);
        studentExamBeforeBoundary.setStartedAndStartDate(beforeSupervisedSessionEndDate);

        assertThat(studentExamBeforeBoundary.getIndividualEndDate()).isEqualTo(startDate.plusSeconds(workingTime));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetLongestWorkingTimeForExam() throws Exception {
        // Step 1: Create mock student exams
        List<StudentExam> studentExams = prepareStudentExamsForConduction(false, true, NUMBER_OF_STUDENTS);

        // Step 2: Get the maximum working time among the exams to find the longest time
        final int longestWorkingTime = studentExams.stream().mapToInt(StudentExam::getWorkingTime).max().orElse(0);

        // When
        final int response = request.get("/api/exam/courses/" + course2.getId() + "/exams/" + exam2.getId() + "/longest-working-time", HttpStatus.OK, Integer.class);

        // Then
        assertThat(response).isEqualTo(longestWorkingTime);
    }

    @Nested
    class ChangedAndUnchangedSubmissionsIntegrationTest {

        // the bare hand-in: read the student exam with its exercises, mark it submitted, and read the participations with
        // their submissions to compare the last-second changes. The separate identity read is gone, because the student
        // exam already carries its owner.
        private final int BASE_QUERY_COUNT = 5;

        // Measured baselines for the endpoints the exam simulation drives. They are upper bounds, so a new query fails
        // the build; lower them whenever a change removes one, and never raise one without saying in the PR what it
        // bought.
        //
        // NOTE on the submission endpoints: the submission-version write is @Async in production but its executor is a
        // SyncTaskExecutor under the test profile (see AsyncConfiguration#submissionVersionExecutor), so its INSERT is
        // counted here even though a real student never waits for it.

        // exam start: user with course roles, student exam with exercises, mark started, submission policies, quiz
        // questions, participations with latest submission and result, submitted answers, exam session insert + count
        private final int CONDUCTION_QUERY_COUNT = 8;

        // starting an exercise whose participation was already generated: exercise, user, student-exam working time
        // projection, existing participation, and the terminal save
        private final int START_PARTICIPATION_QUERY_COUNT = 7;

        // text autosave: result-exists probe, user with course roles, exercise, submission gate with current schedule,
        // participations (twice, see below), scalar ownership check, participation state update, submission update,
        // plus the four statements of the submission-version write that only run on this thread under test
        private final int TEXT_AUTOSAVE_QUERY_COUNT = 14;

        private final int MODELING_AUTOSAVE_QUERY_COUNT = 14;

        // the quiz path additionally loads the quiz exercise with its question tree to re-resolve the submitted answers,
        // and its submission save stays a merge because it cascades to the submitted answers. It must NOT contain an
        // update of quiz_question: a student's submission may never write a shared question row (see
        // QuizQuestionContent#haveEqualPersistedForm), and this count is what keeps that write from coming back.
        // The save also reads the ids of the stored answers (one projection, no entities), so that it updates their rows instead of replacing them: the database
        // allows only one answer per question and submission, and the answers of an exam save arrive without ids.
        private final int QUIZ_SUBMISSION_QUERY_COUNT = 17;

        // exam summary: user with course roles, student exam with its exercises' groups, exam, quiz questions,
        // participations with latest submission and result, submitted answers. A real exam summary does not read the
        // course's Athena configuration: only a test exam offers the AI feedback request.
        private final int SUMMARY_QUERY_COUNT = 9;

        private ExamExerciseForConductionDTO textExercise;

        private ExamExerciseForConductionDTO modeExercise;

        private ExamExerciseForConductionDTO quizExercise;

        private long textSubmissionId;

        private long modeSubmissionId;

        private long quizSubmissionId;

        private DragAndDropQuizQuestionWithSolutionDTO dragAndDropQuestion;

        private MultipleChoiceQuizQuestionWithSolutionDTO multipleChoiceQuestion;

        private ShortAnswerQuizQuestionWithSolutionDTO shortAnswerQuestion;

        private StudentExamForConductionDTO studentExamForConduction;

        @BeforeEach
        void setUpStudentExamWithExercises() throws Exception {
            userUtilService.changeUser(TEST_PREFIX + "instructor1");

            // Add exercises to active exam
            exam1.setExamMaxPoints(19);
            exam1 = examUtilService.addExerciseGroupsAndExercisesToExam(exam1, false);

            // Generate student exam (the response masks the nested exam/user; re-fetch the single managed entity below)
            List<StudentExamDTO> studentExams = request.postListWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/generate-student-exams",
                    Optional.empty(), StudentExamDTO.class, HttpStatus.OK);
            assertThat(studentExams).hasSize(exam1.getExamUsers().size());
            assertThat(studentExamRepository.findByExamId(exam1.getId())).hasSize(1);

            // Prepare student exam
            ExamPrepareExercisesTestUtil.prepareExerciseStart(request, exam1, course1);
            StudentExam studentExam = studentExamRepository.findByExamId(exam1.getId()).iterator().next();
            userUtilService.changeUser(studentExam.getUser().getLogin());
            studentExamForConduction = request.postWithResponseBody(
                    "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExam.getId() + "/conduction", null,
                    StudentExamForConductionDTO.class, HttpStatus.OK);
            assertThat(studentExamForConduction.started()).isTrue();

            // Get exercises for testing
            textExercise = firstExercise(studentExamForConduction.exercises(), ExerciseType.TEXT);
            modeExercise = firstExercise(studentExamForConduction.exercises(), ExerciseType.MODELING);
            quizExercise = firstExercise(studentExamForConduction.exercises(), ExerciseType.QUIZ);

            // Get quiz questions for testing
            dragAndDropQuestion = firstQuizQuestion(quizExercise, DragAndDropQuizQuestionWithSolutionDTO.class);
            multipleChoiceQuestion = firstQuizQuestion(quizExercise, MultipleChoiceQuizQuestionWithSolutionDTO.class);
            shortAnswerQuestion = firstQuizQuestion(quizExercise, ShortAnswerQuizQuestionWithSolutionDTO.class);

            textSubmissionId = submission(textExercise).base().id();
            modeSubmissionId = submission(modeExercise).base().id();
            quizSubmissionId = submission(quizExercise).base().id();
        }

        private SubmitStudentExamDTO handInUnchanged() {
            return SubmitStudentExamRequests.of(studentExamForConduction);
        }

        private SubmitStudentExamDTO handInWith(ExamExerciseForConductionDTO exercise, SubmitExamSubmissionDTO answer) {
            return SubmitStudentExamRequests.of(studentExamForConduction, Map.of(participationId(exercise), answer));
        }

        private void submit(SubmitStudentExamDTO handIn) throws Exception {
            request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", handIn, HttpStatus.OK);
        }

        private StudentExamForSummaryDTO getSummary() throws Exception {
            return request.get("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExamForConduction.id() + "/summary", HttpStatus.OK,
                    StudentExamForSummaryDTO.class);
        }

        private QuizExamSubmissionDTO quizAnswers(SubmittedAnswerFromLiveClientDTO... answers) {
            return new QuizExamSubmissionDTO(quizSubmissionId, Set.of(answers));
        }

        private void saveQuiz(QuizExamSubmissionDTO answer) throws Exception {
            request.put("/api/quiz/exercises/" + quizExercise.base().id() + "/submissions/exam", new QuizSubmissionFromLiveClientDTO(answer.id(), answer.submittedAnswers()),
                    HttpStatus.OK);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testConductionQueryCount() throws Exception {
            // Guards the exam-start endpoint against new queries and against N+1 regressions: this exam has several
            // exercises including a quiz, so a per-exercise or per-submission query would show up here as growth. The
            // user is loaded with its course roles, so the instructor check in the participation filter costs nothing.
            assertThatDb(() -> request.postWithResponseBody(
                    "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/" + studentExamForConduction.id() + "/conduction", null,
                    StudentExamForConductionDTO.class, HttpStatus.OK)).hasBeenCalledAtMostTimes(CONDUCTION_QUERY_COUNT);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStartParticipationQueryCount() throws Exception {
            // The exam participations were prepared up front, so this is the hot "participation already exists" path the
            // client hits on every (re)entry into an exercise.
            assertThatDb(() -> request.postWithResponseBody("/api/exercise/exercises/" + textExercise.base().id() + "/participations", null, StudentParticipationDTO.class,
                    HttpStatus.CREATED)).hasBeenCalledAtMostTimes(START_PARTICIPATION_QUERY_COUNT);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testTextSubmissionAutosaveQueryCount() throws Exception {
            assertThatDb(() -> saveText(textExercise, "A changed answer that has to be persisted")).hasBeenCalledAtMostTimes(TEXT_AUTOSAVE_QUERY_COUNT);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testModelingSubmissionAutosaveQueryCount() throws Exception {
            assertThatDb(() -> saveModel(modeExercise, "A changed model", "A changed explanation")).hasBeenCalledAtMostTimes(MODELING_AUTOSAVE_QUERY_COUNT);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testQuizSubmissionQueryCount() throws Exception {
            var answer = quizAnswers(selectOptions(multipleChoiceQuestion, List.of(0, 1)));
            assertThatDb(() -> {
                saveQuiz(answer);
                return null;
            }).hasBeenCalledAtMostTimes(QUIZ_SUBMISSION_QUERY_COUNT);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testSummaryQueryCount() throws Exception {
            submit(handInUnchanged());
            assertThatDb(this::getSummary).hasBeenCalledAtMostTimes(SUMMARY_QUERY_COUNT);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testUnchangedSubmissionsDoNotChangeQueryCount() throws Exception {
            // The conduction quiz submission carries no answers, so the reconstruction skips the quiz question-tree load
            // (FIX 5) and no content actually changes, so nothing is persisted: the hand-in stays at the bare skeleton
            // cost. Tightened from BASE + QUIZ_RECONSTRUCTION to just BASE now that the empty-answer reload is elided.
            assertThatDb(() -> {
                submit(handInUnchanged());
                return null;
            }).hasBeenCalledAtMostTimes(BASE_QUERY_COUNT);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testChangedAndSubmittedDoesNotChangeQueryCount() throws Exception {
            // Given
            final String changedAnswer = "This is a changed and submitted answer";
            var textAnswer = saveText(textExercise, changedAnswer);

            final String changedModel = "This is a changed and submitted model";
            final String changedExplanation = "This is a changed and submitted explanation";
            var modelingAnswer = saveModel(modeExercise, changedModel, changedExplanation);

            final String text = "Changed and submitted short answer text";
            final int spotIndex = 0;
            final List<Integer> selectedOptionIndices = List.of(0, 1);
            var quizAnswer = quizAnswers(dropItem(dragAndDropQuestion, 1, 0), fillSpot(shortAnswerQuestion, text, spotIndex),
                    selectOptions(multipleChoiceQuestion, selectedOptionIndices));
            saveQuiz(quizAnswer);

            // Persisting the changed quiz, text and modeling submissions on top of the bare hand-in: the quiz question
            // tree for the DTO reconstruction, the submitted answers, and the writes themselves.
            final int changedSubmissionsQueryCount = 7;

            // When
            var handIn = SubmitStudentExamRequests.of(studentExamForConduction,
                    Map.of(participationId(textExercise), textAnswer, participationId(modeExercise), modelingAnswer, participationId(quizExercise), quizAnswer));
            assertThatDb(() -> {
                submit(handIn);
                return null;
            }).hasBeenCalledAtMostTimes(BASE_QUERY_COUNT + changedSubmissionsQueryCount);
            StudentExamForSummaryDTO submittedExam = getSummary();

            // Then
            verifyTextSubmission(textAnswer, submittedExam);
            verifyModelingSubmission(modelingAnswer, submittedExam);

            var quizSubmissionAfterExamSubmission = verifyQuizSubmission(quizAnswer, submittedExam);
            verifyDragAndDropSubmission(1, 0, quizSubmissionAfterExamSubmission);
            verifyShortAnswerSubmission(text, spotIndex, quizSubmissionAfterExamSubmission);
            verifyMultipleChoiceSubmission(selectedOptionIndices, quizSubmissionAfterExamSubmission);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testPoisonedExerciseIsDroppedWhileHandInSucceedsAndOtherExercisesSave() throws Exception {
            // Governing principle: the exam is ALWAYS marked submitted, and a broken per-exercise submission degrades to
            // a logged drop of only that exercise's answers — never a 5xx and never data loss for other exercises. Here
            // the quiz submission references a non-existent submission id, so the per-exercise save rejects and swallows
            // it, while the healthy text change is still persisted and the exam is submitted.
            final String healthyAnswer = "This healthy text answer must survive a poisoned sibling exercise";
            var handIn = SubmitStudentExamRequests.of(studentExamForConduction, Map.of(participationId(textExercise),
                    new TextExamSubmissionDTO(textSubmissionId, healthyAnswer, null), participationId(quizExercise), new QuizExamSubmissionDTO(999_999_999L, Set.of())));

            // must return 200 (not 5xx): the hand-in is never aborted by a broken exercise
            submit(handIn);

            // the exam is marked submitted despite the poisoned quiz
            StudentExam submitted = studentExamRepository.findById(studentExamForConduction.id()).orElseThrow();
            assertThat(submitted.isSubmitted()).isTrue();
            assertThat(submitted.getSubmissionDate()).isNotNull();

            // no data loss for the healthy sibling: the changed text answer is persisted
            var textSubmissionAfter = submission(firstExercise(getSummary().exercises(), ExerciseType.TEXT));
            assertThat(textSubmissionAfter.textSubmission().text()).isEqualTo(healthyAnswer);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testChangedAndNotSubmittedTextSubmission() throws Exception {
            // Given
            var answer = new TextExamSubmissionDTO(textSubmissionId, "This is a changed answer", null);

            // When
            submit(handInWith(textExercise, answer));

            // Then
            verifyTextSubmission(answer, getSummary());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testHandInPersistsTextSubmissionLanguageFromSlimDto() throws Exception {
            // Wire-parity regression guard: the slim submit DTO must carry the client-detected language. The downstream
            // save (saveSubmissionTextExercise) persists the reconstructed submission via a JPA merge that overwrites
            // every mapped column, so a language dropped from the DTO would be nulled out on this hand-in. The conduction
            // submission starts with a null language; here we set it the way the client does (predictLanguage) and change
            // the text so the content-equality short-circuit does not skip the save, hand in, then re-read the row.
            assertThat(((TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow()).getLanguage()).as("the conduction submission starts without a language")
                    .isNull();
            final String changedAnswer = "Dies ist eine geänderte Antwort auf Deutsch";

            submit(handInWith(textExercise, new TextExamSubmissionDTO(textSubmissionId, changedAnswer, Language.GERMAN)));

            // fresh query straight from the repository (not the summary DTO): both the text AND the language must have
            // been persisted, proving the language survived the slim-DTO round-trip and the overwriting merge.
            TextSubmission persisted = (TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow();
            assertThat(persisted.getText()).isEqualTo(changedAnswer);
            assertThat(persisted.getLanguage()).isEqualTo(Language.GERMAN);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testChangedAndNotSubmittedModelingSubmission() throws Exception {
            // Given
            var answer = new ModelingExamSubmissionDTO(modeSubmissionId, "This is a changed model", "This is a changed explanation");

            // When
            submit(handInWith(modeExercise, answer));

            // Then
            verifyModelingSubmission(answer, getSummary());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testChangedAndNotSubmittedDragAndDropQuestionSubmission() throws Exception {
            // Given
            var answer = quizAnswers(dropItem(dragAndDropQuestion, 0, 1));

            // When
            submit(handInWith(quizExercise, answer));

            // Then
            verifyDragAndDropSubmission(0, 1, verifyQuizSubmission(answer, getSummary()));
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testChangedAndNotSubmittedShortAnswerQuestionSubmission() throws Exception {
            // Given
            saveQuiz(quizAnswers(fillSpot(shortAnswerQuestion, "First changed and submitted answer", 0)));

            final String text = "Changed short answer text";
            final int spotIndex = 1;
            var answer = quizAnswers(fillSpot(shortAnswerQuestion, text, spotIndex));

            // When
            submit(handInWith(quizExercise, answer));

            // Then
            verifyShortAnswerSubmission(text, spotIndex, verifyQuizSubmission(answer, getSummary()));
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testChangedAndNotSubmittedMultipleChoiceQuestionSubmission() throws Exception {
            // Given
            final List<Integer> selectedOptionIndices = List.of(1);
            var answer = quizAnswers(selectOptions(multipleChoiceQuestion, selectedOptionIndices));

            // When
            submit(handInWith(quizExercise, answer));

            // Then
            verifyMultipleChoiceSubmission(selectedOptionIndices, verifyQuizSubmission(answer, getSummary()));
        }

        private void verifyTextSubmission(TextExamSubmissionDTO answer, StudentExamForSummaryDTO submittedExam) {
            var submissionAfterExamSubmission = submission(firstExercise(submittedExam.exercises(), ExerciseType.TEXT));
            assertThat(submissionAfterExamSubmission.base().id()).isEqualTo(answer.id());
            assertThat(submissionAfterExamSubmission.textSubmission().text()).isEqualTo(answer.text());
            assertVersionedSubmission(answer);
            assertVersionedSubmission(submissionAfterExamSubmission);
        }

        private void verifyModelingSubmission(ModelingExamSubmissionDTO answer, StudentExamForSummaryDTO submittedExam) {
            var submissionAfterExamSubmission = submission(firstExercise(submittedExam.exercises(), ExerciseType.MODELING));
            assertThat(submissionAfterExamSubmission.base().id()).isEqualTo(answer.id());
            assertThat(submissionAfterExamSubmission.modelingSubmission().model()).isEqualTo(answer.model());
            assertThat(submissionAfterExamSubmission.modelingSubmission().explanationText()).isEqualTo(answer.explanationText());
            assertVersionedSubmission(answer);
            assertVersionedSubmission(submissionAfterExamSubmission);
        }

        private SubmissionForConductionDTO verifyQuizSubmission(QuizExamSubmissionDTO answer, StudentExamForSummaryDTO submittedExam) {
            var submissionAfterExamSubmission = submission(firstExercise(submittedExam.exercises(), ExerciseType.QUIZ));
            assertThat(submissionAfterExamSubmission.base().id()).isEqualTo(answer.id());
            assertVersionedSubmission(answer);
            assertVersionedSubmission(submissionAfterExamSubmission);
            return submissionAfterExamSubmission;
        }

        private void verifyDragAndDropSubmission(int dragItemIndex, int dropLocationIndex, SubmissionForConductionDTO submissionAfterExamSubmission) {
            var answerAfterSubmission = submittedAnswer(submissionAfterExamSubmission, dragAndDropQuestion, DragAndDropSubmittedAnswerAfterEvaluationDTO.class);
            assertThat(answerAfterSubmission.dragAndDropSubmittedAnswer().mappings()).singleElement().satisfies(mapping -> {
                assertThat(mapping.dragItemIndex()).isEqualTo(dragItemIndex);
                assertThat(mapping.dropLocationIndex()).isEqualTo(dropLocationIndex);
            });
        }

        private void verifyShortAnswerSubmission(String text, int spotIndex, SubmissionForConductionDTO submissionAfterExamSubmission) {
            var answerAfterSubmission = submittedAnswer(submissionAfterExamSubmission, shortAnswerQuestion, ShortAnswerSubmittedAnswerAfterEvaluationDTO.class);
            assertThat(answerAfterSubmission.shortAnswerSubmittedAnswer().submittedTexts()).singleElement().satisfies(submittedText -> {
                assertThat(submittedText.text()).isEqualTo(text);
                assertThat(submittedText.spot().id()).isEqualTo(spotId(shortAnswerQuestion, spotIndex));
            });
        }

        private void verifyMultipleChoiceSubmission(List<Integer> selectedOptionIndices, SubmissionForConductionDTO submissionAfterExamSubmission) {
            assertThat(selectedOptionIds(submissionAfterExamSubmission))
                    .containsAll(selectedOptionIndices.stream().map(index -> answerOptionId(multipleChoiceQuestion, index)).toList());
        }

        private List<Long> selectedOptionIds(SubmissionForConductionDTO quizSubmission) {
            var answer = submittedAnswer(quizSubmission, multipleChoiceQuestion, MultipleChoiceSubmittedAnswerAfterEvaluationDTO.class);
            return answer.multipleChoiceSubmittedAnswer().selectedOptions().stream().map(option -> option.answerOptionWithoutSolutionDTO().id()).toList();
        }

        private long participationId(ExamExerciseForConductionDTO exercise) {
            return participation(exercise).base().id();
        }

        private ObjectNode idRef(long id) {
            return objectMapper.createObjectNode().put("id", id);
        }

        private ObjectNode participationNode(long participationId, ArrayNode submissions) {
            ObjectNode participation = objectMapper.createObjectNode();
            participation.put("id", participationId);
            participation.set("submissions", submissions);
            return participation;
        }

        private ObjectNode exerciseNode(long exerciseId, ArrayNode participations) {
            ObjectNode exercise = objectMapper.createObjectNode();
            exercise.put("id", exerciseId);
            exercise.set("studentParticipations", participations);
            return exercise;
        }

        private ArrayNode arrayOf(ObjectNode... nodes) {
            ArrayNode array = objectMapper.createArrayNode();
            for (ObjectNode node : nodes) {
                array.add(node);
            }
            return array;
        }

        /**
         * Trap #4 + slim-path proof: post the actual slim {@code SubmitStudentExamDTO} wire shape (NOT a full entity),
         * then reload from fresh queries and assert every answer type persisted exactly. A silently-dropped field would
         * leave the persisted content unchanged and this test would fail.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testSubmitViaSlimDtoPersistsEveryAnswerTypeFromFreshQueries() throws Exception {
            long selectedOptionId = answerOptionId(multipleChoiceQuestion, 1);
            long dragItemId = dragItemId(dragAndDropQuestion, 0);
            long dropLocationId = dropLocationId(dragAndDropQuestion, 1);
            long spotId = spotId(shortAnswerQuestion, 0);

            ObjectNode mcAnswer = objectMapper.createObjectNode();
            mcAnswer.put("type", "multiple-choice");
            mcAnswer.set("quizQuestion", idRef(multipleChoiceQuestion.quizQuestionBaseDTO().id()));
            mcAnswer.set("selectedOptions", arrayOf(idRef(selectedOptionId)));

            ObjectNode dndMapping = objectMapper.createObjectNode();
            dndMapping.set("dragItem", idRef(dragItemId));
            dndMapping.set("dropLocation", idRef(dropLocationId));
            ObjectNode dndAnswer = objectMapper.createObjectNode();
            dndAnswer.put("type", "drag-and-drop");
            dndAnswer.set("quizQuestion", idRef(dragAndDropQuestion.quizQuestionBaseDTO().id()));
            dndAnswer.set("mappings", arrayOf(dndMapping));

            ObjectNode saText = objectMapper.createObjectNode();
            saText.put("text", "slim short answer");
            saText.set("spot", idRef(spotId));
            ObjectNode saAnswer = objectMapper.createObjectNode();
            saAnswer.put("type", "short-answer");
            saAnswer.set("quizQuestion", idRef(shortAnswerQuestion.quizQuestionBaseDTO().id()));
            saAnswer.set("submittedTexts", arrayOf(saText));

            ObjectNode textSubmissionNode = objectMapper.createObjectNode();
            textSubmissionNode.put("submissionExerciseType", "text");
            textSubmissionNode.put("id", textSubmissionId);
            textSubmissionNode.put("text", "slim text answer");

            ObjectNode modelingSubmissionNode = objectMapper.createObjectNode();
            modelingSubmissionNode.put("submissionExerciseType", "modeling");
            modelingSubmissionNode.put("id", modeSubmissionId);
            modelingSubmissionNode.put("model", "slim model");
            modelingSubmissionNode.put("explanationText", "slim explanation");

            ObjectNode quizSubmissionNode = objectMapper.createObjectNode();
            quizSubmissionNode.put("submissionExerciseType", "quiz");
            quizSubmissionNode.put("id", quizSubmissionId);
            quizSubmissionNode.set("submittedAnswers", arrayOf(mcAnswer, dndAnswer, saAnswer));

            ArrayNode exercises = arrayOf(exerciseNode(textExercise.base().id(), arrayOf(participationNode(participationId(textExercise), arrayOf(textSubmissionNode)))),
                    exerciseNode(modeExercise.base().id(), arrayOf(participationNode(participationId(modeExercise), arrayOf(modelingSubmissionNode)))),
                    exerciseNode(quizExercise.base().id(), arrayOf(participationNode(participationId(quizExercise), arrayOf(quizSubmissionNode)))));
            ObjectNode body = objectMapper.createObjectNode();
            body.put("id", studentExamForConduction.id());
            body.set("exercises", exercises);

            request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", body, HttpStatus.OK);

            // reload text + modeling from fresh repository queries
            TextSubmission reloadedText = (TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow();
            assertThat(reloadedText.getText()).isEqualTo("slim text answer");
            ModelingSubmission reloadedModeling = (ModelingSubmission) submissionRepository.findById(modeSubmissionId).orElseThrow();
            assertThat(reloadedModeling.getModel()).isEqualTo("slim model");
            assertThat(reloadedModeling.getExplanationText()).isEqualTo("slim explanation");

            // reload quiz answers via a fresh summary request and assert each answer type persisted
            var reloadedQuiz = submission(firstExercise(getSummary().exercises(), ExerciseType.QUIZ));
            assertThat(selectedOptionIds(reloadedQuiz)).containsExactly(selectedOptionId);
            var dnd = submittedAnswer(reloadedQuiz, dragAndDropQuestion, DragAndDropSubmittedAnswerAfterEvaluationDTO.class);
            assertThat(dnd.dragAndDropSubmittedAnswer().mappings()).singleElement().satisfies(mapping -> {
                assertThat(mapping.dragItem().id()).isEqualTo(dragItemId);
                assertThat(mapping.dropLocation().id()).isEqualTo(dropLocationId);
            });
            verifyShortAnswerSubmission("slim short answer", 0, reloadedQuiz);
        }

        /**
         * Trap #2: a stale client tab opened before the DTO rollout still posts the complete student exam. The properties
         * that the server does not read must not prevent the hand-in, and the changed answer must be stored.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testSubmitCompleteStudentExamOfStaleTabPersistsChangedText() throws Exception {
            ObjectNode submission = objectMapper.createObjectNode();
            submission.put("submissionExerciseType", "text");
            submission.put("id", textSubmissionId);
            submission.put("text", "answer of a stale tab");
            submission.put("submitted", true);
            submission.put("type", "MANUAL");
            submission.put("empty", false);
            submission.set("results", arrayOf());

            ObjectNode participation = participationNode(participationId(textExercise), arrayOf(submission));
            participation.put("type", "student");
            participation.put("initializationState", "INITIALIZED");
            participation.set("student", idRef(studentExamForConduction.user().id()));

            ObjectNode exercise = exerciseNode(textExercise.base().id(), arrayOf(participation));
            exercise.put("type", "text");
            exercise.put("title", "Text");
            exercise.put("maxPoints", 10.0);
            exercise.set("exerciseGroup", idRef(textExercise.base().exerciseGroup().id()));

            ObjectNode body = objectMapper.createObjectNode();
            body.put("id", studentExamForConduction.id());
            body.put("submitted", false);
            body.put("started", true);
            body.put("workingTime", 3600);
            body.put("ended", false);
            body.set("user", idRef(studentExamForConduction.user().id()));
            body.set("exam", idRef(exam1.getId()));
            body.set("examSessions", arrayOf());
            body.set("exercises", arrayOf(exercise));

            request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", body, HttpStatus.OK);

            assertThat(studentExamRepository.findById(studentExamForConduction.id()).orElseThrow().isSubmitted()).isTrue();
            assertThat(((TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow()).getText()).isEqualTo("answer of a stale tab");
        }

        /**
         * Trap #3: a raw body with explicit empty arrays (the shape a real client emits, which a DTO-serialized test
         * body would silently omit via {@code @JsonInclude(NON_EMPTY)}). The submit must return 200, mark the exam
         * submitted, and persist nothing — matching the early-return / skip semantics.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testSubmitViaSlimDtoWithExplicitEmptyExercisesArrayMarksSubmittedWithoutSaving() throws Exception {
            String originalText = ((TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow()).getText();

            ObjectNode body = objectMapper.createObjectNode();
            body.put("id", studentExamForConduction.id());
            body.set("exercises", objectMapper.createArrayNode());

            request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", body, HttpStatus.OK);

            assertThat(studentExamRepository.findById(studentExamForConduction.id()).orElseThrow().isSubmitted()).isTrue();
            assertThat(((TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow()).getText()).isEqualTo(originalText);
        }

        /**
         * Trap #3, nested variant: an exercise whose participation carries an explicit empty submissions array, and a
         * quiz submission with an explicit empty submittedAnswers array. Both must be handled without error (skip / empty
         * rebuild), the exam still marked submitted, and the untouched text submission preserved.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testSubmitViaSlimDtoWithExplicitEmptyNestedArraysIsSafe() throws Exception {
            String originalText = ((TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow()).getText();

            // text exercise participation with an explicit empty submissions array -> size != 1 -> skipped
            ObjectNode textParticipation = participationNode(participationId(textExercise), objectMapper.createArrayNode());
            // quiz submission with an explicit empty submittedAnswers array -> rebuilt as an empty answer set
            ObjectNode quizSubmissionNode = objectMapper.createObjectNode();
            quizSubmissionNode.put("submissionExerciseType", "quiz");
            quizSubmissionNode.put("id", quizSubmissionId);
            quizSubmissionNode.set("submittedAnswers", objectMapper.createArrayNode());

            ArrayNode exercises = arrayOf(exerciseNode(textExercise.base().id(), arrayOf(textParticipation)),
                    exerciseNode(quizExercise.base().id(), arrayOf(participationNode(participationId(quizExercise), arrayOf(quizSubmissionNode)))));
            ObjectNode body = objectMapper.createObjectNode();
            body.put("id", studentExamForConduction.id());
            body.set("exercises", exercises);

            request.postWithoutResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/student-exams/submit", body, HttpStatus.OK);

            assertThat(studentExamRepository.findById(studentExamForConduction.id()).orElseThrow().isSubmitted()).isTrue();
            assertThat(((TextSubmission) submissionRepository.findById(textSubmissionId).orElseThrow()).getText()).isEqualTo(originalText);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void genuineTestRunConductionBindsAudienceOwnerAndCurrentCourseRole() throws Exception {
        var owner = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var exam = examUtilService.addExamWithExerciseGroup(course1, true);
        var group = exam.getExerciseGroups().getFirst();
        var exercise = TextExerciseFactory.generateTextExerciseForExam(group);
        exerciseRepository.save(exercise);
        group.addExercise(exercise);
        var testRun = createTestRun(exam);
        userUtilService.changeUser(owner.getLogin());
        exam.setStartDate(ZonedDateTime.now().minusMinutes(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(1));
        examRepository.save(exam);
        String base = "/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId();
        String ordinary = base + "/student-exams/" + testRun.getId() + "/conduction";
        request.postWithResponseBody(ordinary + "/for-instructor", null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
        assertThat(studentExamRepository.findByIdElseThrow(testRun.getId()).isStarted()).isNotEqualTo(true);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(testRun.getId())).isZero();
        userUtilService.changeUser(TEST_PREFIX + "instructor2");
        request.performMvcRequest(post(base + "/test-runs/" + testRun.getId() + "/conduction")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorKey").value("userMismatch"));
        assertThat(studentExamRepository.findByIdElseThrow(testRun.getId()).isStarted()).isNotEqualTo(true);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(testRun.getId())).isZero();
        userUtilService.changeUser(owner.getLogin());
        userUtilService.unenrollUserFromCourse(owner, course1);
        userUtilService.enrollUserInCourse(owner, course1, CourseRole.STUDENT);
        request.postWithResponseBody(ordinary, null, StudentExamForConductionDTO.class, HttpStatus.FORBIDDEN);
        assertThat(studentExamRepository.findByIdElseThrow(testRun.getId()).isStarted()).isNotEqualTo(true);
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(testRun.getId())).isZero();
        userUtilService.enrollUserInCourse(owner, course1, CourseRole.INSTRUCTOR);
        var response = request.postWithResponseBody(ordinary, null, StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(response.testRun()).isTrue();
        assertThat(response.id()).isEqualTo(testRun.getId());
        assertThat(studentExamRepository.findByIdElseThrow(testRun.getId()).isStarted()).isTrue();
        assertThat(examSessionRepository.findExamSessionCountByStudentExamId(testRun.getId())).isOne();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRunCreatedWithoutWorkingTimeCanBeConducted() throws Exception {
        var exam = examUtilService.addExamWithExerciseGroup(course1, true);
        var group = exam.getExerciseGroups().getFirst();
        var exercise = TextExerciseFactory.generateTextExerciseForExam(group);
        exerciseRepository.save(exercise);
        group.addExercise(exercise);
        exam.setStartDate(ZonedDateTime.now().minusMinutes(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(1));
        examRepository.save(exam);
        String base = "/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId();
        ObjectNode body = objectMapper.createObjectNode().put("examId", exam.getId()).putNull("workingTime");
        body.putArray("exerciseIds").add(exercise.getId());
        var created = request.postWithResponseBody(base + "/test-runs", body, StudentExamDTO.class, HttpStatus.OK);
        var persisted = studentExamRepository.findByIdWithExercisesElseThrow(created.id());
        assertThat(persisted.isTestRun()).isTrue();
        assertThat(persisted.getWorkingTime()).isNull();
        assertThat(persisted.getExercises()).extracting(Exercise::getId).containsExactly(exercise.getId());
        assertThat(persisted.getUser().getId()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId());
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var response = request.postWithResponseBody(base + "/student-exams/" + created.id() + "/conduction", null, StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(response.id()).isEqualTo(created.id());
        assertThat(response.testRun()).isTrue();
        assertThat(response.exercises()).extracting(received -> received.base().id()).containsExactly(exercise.getId());
    }

    @Test
    void resultVisibilityRequiresKnownActiveTimeOrPublishedResults() {
        var exam = new Exam();
        exam.setStartDate(ZonedDateTime.now().minusMinutes(1));
        exam.setPublishResultsDate(ZonedDateTime.now().plusHours(1));
        var studentExam = new StudentExam();
        studentExam.setExam(exam);
        var participation = new ProgrammingExerciseStudentParticipation();
        assertThat(studentExam.isEnded()).isNull();
        assertThat(ExamService.shouldStudentSeeResult(studentExam, participation)).isFalse();
        studentExam.setWorkingTime(3600);
        assertThat(ExamService.shouldStudentSeeResult(studentExam, participation)).isTrue();
        studentExam.setWorkingTime(1);
        assertThat(ExamService.shouldStudentSeeResult(studentExam, participation)).isFalse();
        studentExam.setWorkingTime(null);
        exam.setPublishResultsDate(ZonedDateTime.now().minusMinutes(1));
        assertThat(ExamService.shouldStudentSeeResult(studentExam, participation)).isTrue();
    }

    private void assertBoundedPracticeEntryReads() {
        var reads = queryInterceptor.getStatements().stream().filter(sql -> sql.startsWith("select ") && !sql.contains(" from lti_platform_configuration ")).toList();
        assertThat(reads).hasSizeLessThanOrEqualTo(14);
        assertThat(reads).noneMatch(sql -> sql.contains(" join exam_user ") && sql.contains("student_image_path"));
        assertThat(reads).filteredOn(sql -> sql.contains(" from exam_user ")).hasSizeLessThanOrEqualTo(1);
    }

    private void assertBatchedExamAssessment() {
        var statements = queryInterceptor.getStatements();
        assertThat(statements).noneMatch(sql -> (sql.contains(" from exercise_group ") || sql.contains(" from jhi_user ")) && sql.endsWith(".id=?"));
        assertThat(statements).filteredOn(sql -> sql.contains(" from submission ") && (sql.contains(" for no key update") || sql.contains(" for update"))).hasSize(1);
        assertThat(statements).filteredOn(sql -> sql.startsWith("update submission ") && sql.contains("submitted=")).hasSize(1);
        assertThat(statements).filteredOn(sql -> sql.startsWith("update participation ") && sql.contains("initialization_state=")).hasSizeLessThanOrEqualTo(1);
        assertThat(statements).filteredOn(sql -> sql.contains(" from result ") && sql.contains(".submission_id in (") && sql.contains(".correction_round")).hasSize(1);
        assertThat(statements).filteredOn(sql -> sql.contains("select max(") && sql.contains(" from submission ")).hasSize(1);
    }
}
