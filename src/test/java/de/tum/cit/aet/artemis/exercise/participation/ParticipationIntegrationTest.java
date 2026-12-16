package de.tum.cit.aet.artemis.exercise.participation;

import static de.tum.cit.aet.artemis.core.util.TestResourceUtils.HalfSecond;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.errors.LargeObjectException;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.assessment.service.GradingScaleService;
import de.tum.cit.aet.artemis.assessment.util.GradingScaleUtilService;
import de.tum.cit.aet.artemis.athena.AbstractAthenaTest;
import de.tum.cit.aet.artemis.atlas.profile.util.LearnerProfileUtilService;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDueDateUpdateDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationManagementDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationNameExportDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationSubmissionDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationSubmissionResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationUpdateDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationDeletionService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseUtilService;
import de.tum.cit.aet.artemis.localci.service.LocalVCLocalCITestService;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseFactory;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.exception.VersionControlException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.StudentGitTokenRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseParticipationUtilService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseTestService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSpot;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedText;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchJoinDTO;
import de.tum.cit.aet.artemis.quiz.service.QuizBatchService;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizSubmissionTestRepository;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.TextParticipationDTO;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class ParticipationIntegrationTest extends AbstractAthenaTest {

    private static final String TEST_PREFIX = "participationintegration";

    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    private static final String OTHER_STUDENT_LOGIN = OTHER_PREFIX + "student42";

    private static final String OTHER_TUTOR_LOGIN = OTHER_PREFIX + "tutor42";

    private static final String OTHER_INSTRUCTOR_LOGIN = OTHER_PREFIX + "instructor42";

    @Autowired
    private StudentParticipationTestRepository participationRepo;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private FeatureToggleService featureToggleService;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private ParticipationService participationService;

    @Autowired
    private StudentGitTokenRepository studentGitTokenRepository;

    @Autowired
    private ParticipationDeletionService participationDeletionService;

    @Autowired
    private QuizBatchService quizBatchService;

    @Autowired
    private ProgrammingExerciseTestService programmingExerciseTestService;

    @Autowired
    private ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    @Autowired
    private GradingScaleService gradingScaleService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private LocalVCLocalCITestService localVCLocalCITestService;

    @Autowired
    private ProgrammingExerciseParticipationUtilService programmingExerciseParticipationUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private GradingScaleUtilService gradingScaleUtilService;

    @Autowired
    private FileUploadExerciseUtilService fileUploadExerciseUtilService;

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamTestRepository examTestRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private QuizSubmissionTestRepository quizSubmissionRepository;

    @Autowired
    private LearnerProfileUtilService learnerProfileUtilService;

    @Autowired
    private PageableSearchUtilService pageableSearchUtilService;

    @Captor
    private ArgumentCaptor<Result> resultCaptor;

    private Course course;

    private ModelingExercise modelingExercise;

    private TextExercise textExercise;

    private ProgrammingExercise programmingExercise;

    @BeforeEach
    void initTestData() throws Exception {
        super.initTestCase();
        resultCaptor = ArgumentCaptor.forClass(Result.class);
        userUtilService.addUsers(TEST_PREFIX, 4, 1, 1, 1);
        learnerProfileUtilService.createLearnerProfilesForUsers(TEST_PREFIX);

        course = courseUtilService.addEnrolledCourseWithModelingAndTextExercise(TEST_PREFIX);

        // Add users that are not in the course/exercise
        userUtilService.createAndSaveUser(OTHER_STUDENT_LOGIN);
        userUtilService.createAndSaveUser(OTHER_TUTOR_LOGIN);
        userUtilService.createAndSaveUser(OTHER_INSTRUCTOR_LOGIN);
        for (Exercise exercise : course.getExercises()) {
            if (exercise instanceof ModelingExercise) {
                modelingExercise = (ModelingExercise) exercise;
            }
            if (exercise instanceof TextExercise) {
                textExercise = (TextExercise) exercise;
            }
        }
        modelingExercise.setTitle("UML Class Diagram");
        exerciseRepository.save(modelingExercise);

        programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), course);
        programmingExercise = exerciseRepository.save(programmingExercise);
        // The configuration is a row of its own that names the exercise, so it is written once the exercise exists.
        programmingExerciseBuildConfigRepository.saveForExercise(ProgrammingExerciseFactory.generateGradleBuildConfig(), programmingExercise);
        course.addExercises(programmingExercise);
        course = courseRepository.save(course);

        doReturn("Success").when(continuousIntegrationService).copyBuildPlan(any(), any(), any(), any(), any(), anyBoolean());

        doNothing().when(continuousIntegrationService).configureBuildPlan(any());

        programmingExerciseTestService.setup(this, versionControlService);
    }

    @AfterEach
    void tearDown() throws Exception {
        Mockito.reset(programmingMessagingService);

        featureToggleService.enableFeature(Feature.ProgrammingExercises);
        programmingExerciseTestService.tearDown();
        RepositoryExportTestUtil.cleanupTrackedRepositories();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInModelingExercise() throws Exception {
        URI location = request.post("/api/exercise/exercises/" + modelingExercise.getId() + "/participations", null, HttpStatus.CREATED);

        StudentParticipationDTO participation = request.get(location.getPath(), HttpStatus.OK, StudentParticipationDTO.class);
        assertThat(participation.student()).as("Student got set").isNotNull();
        assertThat(participation.participantIdentifier()).as("Correct student got set").isEqualTo(TEST_PREFIX + "student1");
        Participation storedParticipation = participationRepo
                .findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(modelingExercise.getId(), userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId(), false)
                .orElseThrow();
        assertThat(storedParticipation.getSubmissions()).as("submission was initialized").hasSize(1);
        assertThat(storedParticipation.getSubmissions().iterator().next().getClass()).as("submission is of type modeling submission").isEqualTo(ModelingSubmission.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2")
    void participateInTextExercise() throws Exception {
        URI location = request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.CREATED);

        StudentParticipationDTO participation = request.get(location.getPath(), HttpStatus.OK, StudentParticipationDTO.class);
        assertThat(participation.student()).as("Student got set").isNotNull();
        assertThat(participation.participantIdentifier()).as("Correct student got set").isEqualTo(TEST_PREFIX + "student2");
        Participation storedParticipation = participationRepo
                .findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(textExercise.getId(), userUtilService.getUserByLogin(TEST_PREFIX + "student2").getId(), false)
                .orElseThrow();
        assertThat(storedParticipation.getSubmissions()).as("submission was initialized").hasSize(1);
        assertThat(storedParticipation.getSubmissions().iterator().next().getClass()).as("submission is of type text submission").isEqualTo(TextSubmission.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTeamExerciseIncludesAllTeamMembers() throws Exception {
        var exercise = createTextExerciseForTeam();
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var team = createTeamForExercise(student1, exercise);
        team.addStudents(student2);
        team = teamRepository.save(team);
        addTeamToExercise(team, exercise);

        var participation = request.postWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations", null, StudentParticipationDTO.class,
                HttpStatus.CREATED);

        assertThat(participation.team()).isNotNull();
        assertThat(participation.team().students()).extracting(UserNameDTO::id).containsExactlyInAnyOrder(student1.getId(), student2.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateTwiceInModelingExercise_sameParticipation() throws Exception {
        var participation1 = request.post("/api/exercise/exercises/" + modelingExercise.getId() + "/participations", null, HttpStatus.CREATED);
        var participation2 = request.post("/api/exercise/exercises/" + modelingExercise.getId() + "/participations", null, HttpStatus.CREATED);
        assertThat(participation1).isEqualTo(participation2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateTwiceInTextExercise_sameParticipation() throws Exception {
        var participation1 = request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.CREATED);
        var participation2 = request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.CREATED);
        assertThat(participation1).isEqualTo(participation2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2")
    void participateInTextExercise_releaseDateNotReached() throws Exception {
        textExercise.setReleaseDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(textExercise);
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2")
    void participateInTextExercise_noReleaseDateStartDateNotReached() throws Exception {
        textExercise.setReleaseDate(null);
        textExercise.setStartDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(textExercise);
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2")
    void participateInTextExercise_releaseDateReachedStartDateNotReached() throws Exception {
        textExercise.setReleaseDate(ZonedDateTime.now().minusMinutes(1));
        textExercise.setStartDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(textExercise);
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1")
    void participateInTextExercise_releaseDateReachedStartDateNotReachedAsTutor() throws Exception {
        textExercise.setReleaseDate(ZonedDateTime.now().minusMinutes(1));
        textExercise.setStartDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(textExercise);
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.CREATED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExercise_releaseDateReachedStartDateReached() throws Exception {
        textExercise.setReleaseDate(ZonedDateTime.now().minusMinutes(2));
        textExercise.setStartDate(ZonedDateTime.now().minusMinutes(1));
        exerciseRepository.save(textExercise);
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.CREATED);
    }

    @Test
    @WithMockUser(username = OTHER_STUDENT_LOGIN)
    void participateInTextExercise_notStudentInCourse() throws Exception {
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExerciseAsStudentBeforeDueDatePassed() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(textExercise);

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation).isNotNull();
        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(participation.student().getId()).isEqualTo(user.getId());
        assertThat(participation.submissions()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExerciseAsStudentDueDatePassed() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(2));
        exerciseRepository.save(textExercise);

        request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    private StudentExam addExerciseToOwnStudentExam(TextExercise examExercise, String studentLogin) {
        StudentExam studentExam = examUtilService.addStudentExamWithUser(examExercise.getExam(), studentLogin);
        studentExam.setExercises(new ArrayList<>(List.of(examExercise)));
        return studentExamRepository.save(studentExam);
    }

    /**
     * Students can start participations during the working time of the exam.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExerciseAsStudentBeforeNormalDueDatePassed() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(examTextExercise.getExam());
        addExerciseToOwnStudentExam(examTextExercise, TEST_PREFIX + "student1");

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(participation).isNotNull();
        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(participation.student().getId()).isEqualTo(user.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExercise_retryReturnsExistingSubmissionContent() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(examTextExercise.getExam());
        addExerciseToOwnStudentExam(examTextExercise, TEST_PREFIX + "student1");

        StudentParticipationDTO initialParticipation = request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        TextSubmission existingSubmission = (TextSubmission) submissionRepository.findAllByParticipationId(initialParticipation.id()).getFirst();
        existingSubmission.setText("Existing exam answer");
        existingSubmission.setLanguage(Language.ENGLISH);
        submissionRepository.saveAndFlush(existingSubmission);

        StudentParticipationDTO retriedParticipation = request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(retriedParticipation.id()).isEqualTo(initialParticipation.id());
        assertThat(retriedParticipation.submissions()).singleElement().satisfies(submission -> {
            assertThat(submission.id()).isEqualTo(existingSubmission.getId());
            assertThat(submission.text()).isEqualTo("Existing exam answer");
            assertThat(submission.language()).isEqualTo(Language.ENGLISH);
        });
    }

    /**
     * Students cannot start participations after the working time of the exam.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExerciseAsStudentAfterNormalDueDatePassed() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().minusHours(1));
        examTestRepository.save(examTextExercise.getExam());
        // the exercise is part of the own student exam, so the end of the working time is what refuses the request
        addExerciseToOwnStudentExam(examTextExercise, TEST_PREFIX + "student1");

        request.postAndExpectError("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN,
                "dueDateOver.participationInPracticeMode");
    }

    /**
     * Students cannot start participations before the working time of the exam began.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExerciseAsStudentAfterBeforeStartDatePassed() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().plusHours(1));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().plusHours(2));
        examTestRepository.save(examTextExercise.getExam());

        request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    /**
     * Students might have individual working time on exams. If the normal working time is over,
     * but the individual working time is still ongoing, the student should be able to start a participation.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExerciseAsStudentAfterNormalDueDatePassedWithOngoingIndividualWorkingTime() throws Exception {
        String studentLogin = TEST_PREFIX + "student1";
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().minusHours(1));
        examTestRepository.save(examTextExercise.getExam());

        StudentExam studentExam = examUtilService.addStudentExamWithUser(examTextExercise.getExam(), studentLogin);
        int threeHours = 3 * 60 * 60;
        studentExam.setWorkingTime(threeHours);
        studentExam.setExercises(new ArrayList<>(List.of(examTextExercise)));
        studentExamRepository.save(studentExam);

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation).isNotNull();
        User user = userUtilService.getUserByLogin(studentLogin);
        assertThat(participation.student().getId()).isEqualTo(user.getId());
    }

    /**
     * If the individual working time has expired, the student should NOT be able to start a participation.
     *
     * @see #participateInTextExerciseAsStudentAfterNormalDueDatePassedWithOngoingIndividualWorkingTime
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInTextExerciseAsStudentAfterNormalDueDatePassedWithExpiredIndividualWorkingTime() throws Exception {
        String studentLogin = TEST_PREFIX + "student1";
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(3));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().minusHours(1));
        examTestRepository.save(examTextExercise.getExam());

        StudentExam studentExam = examUtilService.addStudentExamWithUser(examTextExercise.getExam(), studentLogin);
        int twoHours = 2 * 60 * 60;
        studentExam.setWorkingTime(twoHours);
        // the exercise is part of the own student exam, so the end of the individual working time is what refuses the request
        studentExam.setExercises(new ArrayList<>(List.of(examTextExercise)));
        studentExamRepository.save(studentExam);

        request.postAndExpectError("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN,
                "dueDateOver.participationInPracticeMode");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInProgrammingExercise_featureDisabled() throws Exception {
        featureToggleService.disableFeature(Feature.ProgrammingExercises);
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);

        // Reset
        featureToggleService.enableFeature(Feature.ProgrammingExercises);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceProgrammingExercise_featureDisabled() throws Exception {
        featureToggleService.disableFeature(Feature.ProgrammingExercises);
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice", null, HttpStatus.SERVICE_UNAVAILABLE);

        // Reset
        featureToggleService.enableFeature(Feature.ProgrammingExercises);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInProgrammingExercise_dueDatePassed() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(2));
        exerciseRepository.save(programmingExercise);
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void participateInProgrammingExerciseAsStudentDueDatePassed() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(2));

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        prepareMocksForProgrammingExercise();
        mockConnectorRequestsForStartParticipation(programmingExercise, TEST_PREFIX + "student1", Set.of(user), true);

        request.postWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void participateInProgrammingExerciseAsEditorDueDatePassed() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(2));

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        prepareMocksForProgrammingExercise();
        mockConnectorRequestsForStartParticipation(programmingExercise, TEST_PREFIX + "editor1", Set.of(user), true);

        request.postWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceProgrammingExercise_beforeDatePassed() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(programmingExercise);
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInProgrammingTeamExercise_withoutAssignedTeam() throws Exception {
        programmingExercise.setMode(ExerciseMode.TEAM);
        exerciseRepository.save(programmingExercise);
        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceProgrammingExercise_successful() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(programmingExercise);

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        prepareMocksForProgrammingExercise();

        mockConnectorRequestsForStartPractice(programmingExercise, TEST_PREFIX + "student1");

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(participation).isNotNull();
        assertThat(participation.testRun()).isTrue();
        assertThat(participation.student().getId()).isEqualTo(user.getId());
        assertThat(participation.repositoryUri()).isNotBlank();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInProgrammingExercise_successful() throws Exception {

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        prepareMocksForProgrammingExercise();
        mockConnectorRequestsForStartParticipation(programmingExercise, TEST_PREFIX + "student1", Set.of(user), true);

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(participation).isNotNull();
        assertThat(participation.testRun()).isFalse();
        assertThat(participation.student().getId()).isEqualTo(user.getId());
        assertThat(participation.repositoryUri()).isNotBlank();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceProgrammingTeamExercise_successful() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExercise.setMode(ExerciseMode.TEAM);
        programmingExercise = exerciseRepository.save(programmingExercise);

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        prepareMocksForProgrammingExercise();
        var team = createTeamForExercise(user, programmingExercise);
        programmingExercise = (ProgrammingExercise) addTeamToExercise(team, programmingExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForProgrammingExercise(programmingExercise, team);
        var teamParticipationState = teamParticipation.getInitializationState();

        mockConnectorRequestsForStartPractice(programmingExercise, TEST_PREFIX + "student1");

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation).isNotNull();
        assertThat(participation.testRun()).isTrue();
        assertThat(participation.team()).isNull();
        assertThat(participation.student().getId()).isEqualTo(user.getId());
        assertThat(participation.repositoryUri()).isNotBlank();
        assertThat(participation.id()).isNotEqualTo(teamParticipation.getId());
        assertTeamParticipationUnchanged(teamParticipation.getId(), teamParticipationState);

        // the student pushes to the practice repository with a token of the practice participation, and the practice participation is the only one with a token of the student
        assertThat(studentGitTokenRepository.findByUserIdAndParticipationId(user.getId(), participation.id())).as("a token is created for the practice participation").isPresent();
        assertThat(studentGitTokenRepository.findByUserIdAndParticipationId(user.getId(), teamParticipation.getId()))
                .as("practice does not create a token for the team's participation").isEmpty();
        assertThat(participation.repositoryUri()).as("the practice repository is not the team's repository").isNotEqualTo(teamParticipation.getRepositoryUri());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceProgrammingTeamExercise_withoutTeam_successful() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExercise.setMode(ExerciseMode.TEAM);
        programmingExercise = exerciseRepository.save(programmingExercise);

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        prepareMocksForProgrammingExercise();
        mockConnectorRequestsForStartPractice(programmingExercise, TEST_PREFIX + "student1");

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation.testRun()).isTrue();
        assertThat(participation.student().getId()).isEqualTo(user.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceProgrammingTeamExercise_useGradedParticipation_badRequest() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        programmingExercise.setMode(ExerciseMode.TEAM);
        programmingExercise = exerciseRepository.save(programmingExercise);
        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        prepareMocksForProgrammingExercise();
        var team = createTeamForExercise(user, programmingExercise);
        programmingExercise = (ProgrammingExercise) addTeamToExercise(team, programmingExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForProgrammingExercise(programmingExercise, team);
        var teamParticipationState = teamParticipation.getInitializationState();

        request.post("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/practice?useGradedParticipation=true", null, HttpStatus.BAD_REQUEST);

        assertTeamParticipationUnchanged(teamParticipation.getId(), teamParticipationState);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_successful() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(textExercise);

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(participation).isNotNull();
        assertThat(participation.testRun()).isTrue();
        assertThat(participationRepo.findByIdElseThrow(participation.id()).getAttempt()).isEqualTo(1);

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(participation.student().getId()).isEqualTo(user.getId());

        List<Submission> submissions = submissionRepository.findAllByParticipationId(participation.id());
        assertThat(submissions).hasSize(1);
        Submission submission = submissions.getFirst();
        assertThat(submission.getParticipation().getId()).isEqualTo(participation.id());
        assertThat(submission).isInstanceOf(TextSubmission.class);
        assertThat(((TextSubmission) submission).getText()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceModelingExercise_successful() throws Exception {
        modelingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(modelingExercise);

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(participation).isNotNull();
        assertThat(participation.testRun()).isTrue();
        assertThat(participationRepo.findByIdElseThrow(participation.id()).getAttempt()).isEqualTo(1);

        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(participation.student().getId()).isEqualTo(user.getId());

        List<Submission> submissions = submissionRepository.findAllByParticipationId(participation.id());
        assertThat(submissions).hasSize(1);
        Submission submission = submissions.getFirst();
        assertThat(submission.getParticipation().getId()).isEqualTo(participation.id());
        assertThat(submission).isInstanceOf(ModelingSubmission.class);
        assertThat(((ModelingSubmission) submission).getModel()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_beforeDueDatePassed() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(textExercise);
        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceFileUploadExercise_notImplemented() throws Exception {
        List<FileUploadExercise> fileUploadExercises = fileUploadExerciseUtilService.createEnrolledFileUploadExercisesWithCourse(TEST_PREFIX);
        FileUploadExercise fileUploadExercise = exerciseRepository.save(fileUploadExercises.getFirst());
        fileUploadExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(fileUploadExercise);
        request.post("/api/exercise/exercises/" + fileUploadExercise.getId() + "/participations/practice", null, HttpStatus.NOT_IMPLEMENTED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void startGradedTextExercise_afterPracticeParticipationExists() throws Exception {
        // First start a practice participation
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(textExercise);

        StudentParticipationDTO practiceParticipation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(practiceParticipation.testRun()).isTrue();

        // Now reset due date and start a graded participation — should not return the
        // practice one
        textExercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(textExercise);

        URI location = request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, HttpStatus.CREATED);
        StudentParticipationDTO gradedParticipation = request.get(location.getPath(), HttpStatus.OK, StudentParticipationDTO.class);

        assertThat(gradedParticipation).isNotNull();
        assertThat(gradedParticipation.testRun()).isFalse();
        assertThat(gradedParticipation.id()).isNotEqualTo(practiceParticipation.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceModelingExercise_beforeDueDatePassed() throws Exception {
        modelingExercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exerciseRepository.save(modelingExercise);
        request.post("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_alreadyExists_reusesParticipation() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(textExercise);

        StudentParticipationDTO firstParticipation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(firstParticipation.testRun()).isTrue();

        // Starting practice mode again should return the same participation
        StudentParticipationDTO secondParticipation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(secondParticipation.id()).isEqualTo(firstParticipation.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_examExercise_notAllowed() throws Exception {
        Exam exam = ExamFactory.generateExamWithExerciseGroup(course, false);
        exam = examRepository.save(exam);
        ExerciseGroup exerciseGroup = exam.getExerciseGroups().getFirst();
        TextExercise examTextExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        examTextExercise = exerciseRepository.save(examTextExercise);
        request.post("/api/exercise/exercises/" + examTextExercise.getId() + "/participations/practice", null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_teamExercise_successful() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = exerciseRepository.save(textExercise);
        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(user, textExercise);
        textExercise = (TextExercise) addTeamToExercise(team, textExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(textExercise, team.getId());
        var teamParticipationState = teamParticipation.getInitializationState();

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation.testRun()).isTrue();
        assertThat(participation.team()).isNull();
        assertThat(participation.student().getId()).isEqualTo(user.getId());
        assertThat(participation.id()).isNotEqualTo(teamParticipation.getId());
        assertThat(participationRepo.findByIdElseThrow(participation.id()).getAttempt()).isEqualTo(1);
        assertThat(submissionRepository.findAllByParticipationId(participation.id())).hasSize(1);
        assertTeamParticipationUnchanged(teamParticipation.getId(), teamParticipationState);

        // starting again reuses the individual practice participation
        StudentParticipationDTO second = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(second.id()).isEqualTo(participation.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_teamExercise_withoutTeam_successful() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setMode(ExerciseMode.TEAM);
        exerciseRepository.save(textExercise);

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation.testRun()).isTrue();
        assertThat(participation.student().getId()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_teamExercise_useGradedParticipation_badRequest() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = exerciseRepository.save(textExercise);
        var team = createTeamForExercise(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), textExercise);
        textExercise = (TextExercise) addTeamToExercise(team, textExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(textExercise, team.getId());
        var teamParticipationState = teamParticipation.getInitializationState();

        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice?useGradedParticipation=true", null, HttpStatus.BAD_REQUEST);

        assertTeamParticipationUnchanged(teamParticipation.getId(), teamParticipationState);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTextExercise_teamExercise_beforeTeamDueDateExtensionOver_forbidden() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = exerciseRepository.save(textExercise);
        var team = createTeamForExercise(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), textExercise);
        textExercise = (TextExercise) addTeamToExercise(team, textExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(textExercise, team.getId());
        teamParticipation.setIndividualDueDate(ZonedDateTime.now().plusHours(2));
        participationRepo.save(teamParticipation);

        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceModelingExercise_teamExercise_successful() throws Exception {
        modelingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        modelingExercise.setMode(ExerciseMode.TEAM);
        modelingExercise = exerciseRepository.save(modelingExercise);
        User user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(user, modelingExercise);
        modelingExercise = (ModelingExercise) addTeamToExercise(team, modelingExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(modelingExercise, team.getId());
        var teamParticipationState = teamParticipation.getInitializationState();

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation.testRun()).isTrue();
        assertThat(participation.team()).isNull();
        assertThat(participation.student().getId()).isEqualTo(user.getId());
        assertThat(participation.id()).isNotEqualTo(teamParticipation.getId());
        assertThat(submissionRepository.findAllByParticipationId(participation.id())).hasSize(1);
        assertTeamParticipationUnchanged(teamParticipation.getId(), teamParticipationState);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTeamExercise_examExercise_stillExcluded() throws Exception {
        Exam exam = examRepository.save(ExamFactory.generateExamWithExerciseGroup(course, false));
        TextExercise examTextExercise = TextExerciseFactory.generateTextExerciseForExam(exam.getExerciseGroups().getFirst());
        examTextExercise.setMode(ExerciseMode.TEAM);
        examTextExercise = exerciseRepository.save(examTextExercise);
        // the error key pins the guard that rejects the request, so another guard cannot satisfy the status by accident
        request.postAndExpectError("/api/exercise/exercises/" + examTextExercise.getId() + "/participations/practice", null, HttpStatus.BAD_REQUEST,
                "dueDateOver.notAvailableInExam");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceFileUploadTeamExercise_unsupportedExerciseType_notImplemented() throws Exception {
        List<FileUploadExercise> fileUploadExercises = fileUploadExerciseUtilService.createEnrolledFileUploadExercisesWithCourse(TEST_PREFIX);
        FileUploadExercise fileUploadExercise = fileUploadExercises.getFirst();
        fileUploadExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        fileUploadExercise.setMode(ExerciseMode.TEAM);
        fileUploadExercise = exerciseRepository.save(fileUploadExercise);

        // a file upload exercise is still not supported, the removed team check was not the only reason for a 501
        request.postAndExpectError("/api/exercise/exercises/" + fileUploadExercise.getId() + "/participations/practice", null, HttpStatus.NOT_IMPLEMENTED,
                "dueDateOver.unsupportedExerciseType");
        assertNoPracticeParticipation(fileUploadExercise, TEST_PREFIX + "student1");
    }

    /**
     * Practice of a team exercise before the working period of the team is over: the exercise due date has not passed yet.
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ExerciseType.class, names = { "TEXT", "MODELING", "PROGRAMMING" })
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTeamExercise_beforeDueDate_forbidden(ExerciseType type) throws Exception {
        var setup = prepareTeamExerciseWithTeamParticipation(type, ZonedDateTime.now().plusHours(1), null);

        request.post("/api/exercise/exercises/" + setup.exercise().getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);

        assertNoPracticeParticipation(setup.exercise(), TEST_PREFIX + "student1");
        assertTeamParticipationUnchanged(setup.teamParticipation().getId(), setup.teamParticipation().getInitializationState());
    }

    /**
     * The exercise due date is over, but the team has an extension that is still running: the team keeps working, so nobody of the team may practice yet.
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ExerciseType.class, names = { "MODELING", "PROGRAMMING" })
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTeamExercise_beforeTeamDueDateExtensionOver_forbidden(ExerciseType type) throws Exception {
        var setup = prepareTeamExerciseWithTeamParticipation(type, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(2));

        request.post("/api/exercise/exercises/" + setup.exercise().getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);

        assertNoPracticeParticipation(setup.exercise(), TEST_PREFIX + "student1");
    }

    /**
     * The extension of the team is over as well, so practice is available, and it is the student's own participation, not the team's.
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ExerciseType.class, names = { "TEXT", "MODELING" })
    @WithMockUser(username = TEST_PREFIX + "student1")
    void practiceTeamExercise_afterTeamDueDateExtensionOver_successful(ExerciseType type) throws Exception {
        var setup = prepareTeamExerciseWithTeamParticipation(type, ZonedDateTime.now().minusHours(3), ZonedDateTime.now().minusMinutes(30));

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + setup.exercise().getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation.testRun()).isTrue();
        assertThat(participation.team()).isNull();
        assertThat(participation.id()).isNotEqualTo(setup.teamParticipation().getId());
        assertThat(participationRepo.findByIdElseThrow(setup.teamParticipation().getId()).getIndividualDueDate()).as("the extension of the team is not changed by practice")
                .isCloseTo(setup.teamParticipation().getIndividualDueDate(), within(1, ChronoUnit.SECONDS));
    }

    /**
     * The extension belongs to the team and therefore holds back every member of it, not only the one who got the extension from the instructor.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student2")
    void practiceTextExercise_teamExercise_extensionOfTheTeamAppliesToEveryMember_forbidden() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = exerciseRepository.save(textExercise);
        var team = createTeamForExercise(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), textExercise);
        team.addStudents(userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        team = teamRepository.save(team);
        textExercise = (TextExercise) addTeamToExercise(team, textExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(textExercise, team.getId());
        teamParticipation.setIndividualDueDate(ZonedDateTime.now().plusHours(2));
        participationRepo.save(teamParticipation);

        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);

        assertNoPracticeParticipation(textExercise, TEST_PREFIX + "student2");
    }

    /**
     * The extension of another team must not hold back a student who is not part of that team.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student3")
    void practiceTextExercise_teamExercise_extensionOfAnotherTeamDoesNotApply_successful() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = exerciseRepository.save(textExercise);
        var team = createTeamForExercise(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), textExercise);
        textExercise = (TextExercise) addTeamToExercise(team, textExercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(textExercise, team.getId());
        teamParticipation.setIndividualDueDate(ZonedDateTime.now().plusHours(2));
        participationRepo.save(teamParticipation);

        StudentParticipationDTO participation = request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null,
                StudentParticipationDTO.class, HttpStatus.CREATED);

        assertThat(participation.testRun()).isTrue();
        assertThat(participation.student().getId()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "student3").getId());
    }

    /**
     * Practice of a team exercise needs the student to be part of the course, like any other participation.
     */
    @Test
    @WithMockUser(username = OTHER_STUDENT_LOGIN)
    void practiceTextExercise_teamExercise_notEnrolledInCourse_forbidden() throws Exception {
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = exerciseRepository.save(textExercise);

        request.post("/api/exercise/exercises/" + textExercise.getId() + "/participations/practice", null, HttpStatus.FORBIDDEN);

        assertNoPracticeParticipation(textExercise, OTHER_STUDENT_LOGIN);
    }

    private void assertNoPracticeParticipation(Exercise exercise, String login) {
        assertThat(participationRepo.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), userUtilService.getUserByLogin(login).getId(), true))
                .as("a rejected request must not create the practice participation").isEmpty();
    }

    private record TeamExerciseSetup(Exercise exercise, StudentParticipation teamParticipation) {
    }

    /**
     * Turns the exercise of the given type into a team exercise with the given due date, creates a team of student1 and the team's graded participation.
     *
     * @param type                  the exercise type
     * @param dueDate               the due date of the exercise
     * @param teamIndividualDueDate the extension of the team participation, or null
     * @return the exercise and the team's participation
     */
    private TeamExerciseSetup prepareTeamExerciseWithTeamParticipation(ExerciseType type, ZonedDateTime dueDate, ZonedDateTime teamIndividualDueDate) throws Exception {
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Exercise exercise = switch (type) {
            case TEXT -> textExercise;
            case MODELING -> modelingExercise;
            case PROGRAMMING -> programmingExercise;
            default -> throw new IllegalArgumentException("unsupported type " + type);
        };
        if (type == ExerciseType.PROGRAMMING) {
            prepareMocksForProgrammingExercise();
            exercise = programmingExercise;
        }
        exercise.setDueDate(dueDate);
        exercise.setMode(ExerciseMode.TEAM);
        exercise = exerciseRepository.save(exercise);
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);
        StudentParticipation teamParticipation = type == ExerciseType.PROGRAMMING
                ? participationUtilService.addTeamParticipationForProgrammingExercise((ProgrammingExercise) exercise, team)
                : participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        if (teamIndividualDueDate != null) {
            teamParticipation.setIndividualDueDate(teamIndividualDueDate);
            teamParticipation = participationRepo.save(teamParticipation);
        }
        return new TeamExerciseSetup(exercise, teamParticipation);
    }

    private void assertTeamParticipationUnchanged(long teamParticipationId, InitializationState expectedState) {
        var reloaded = participationRepo.findByIdElseThrow(teamParticipationId);
        assertThat(reloaded.getInitializationState()).as("practice must never change the team's graded participation").isEqualTo(expectedState);
        assertThat(reloaded.isPracticeMode()).isFalse();
    }

    private void prepareMocksForProgrammingExercise() throws Exception {
        programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(programmingExercise);
        jenkinsRequestMockProvider.enableMockingOfRequests();
        // Create actual LocalVC repositories for template, solution, and tests
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
    }

    /**
     * Creates a student participation with a real LocalVC repository for the given exercise.
     * The repository is automatically tracked for cleanup in @AfterEach.
     *
     * @param exercise the programming exercise
     * @return the saved participation with a valid repository URI
     */
    private ProgrammingExerciseStudentParticipation createParticipationWithRepository(ProgrammingExercise exercise) throws Exception {
        var participation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INACTIVE, exercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        RepositoryExportTestUtil.seedStudentRepositoryForParticipation(localVCLocalCITestService, participation);
        return participationRepo.save(participation);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteParticipation() throws Exception {
        Submission submissionWithResult = participationUtilService.addSubmission(modelingExercise, new ModelingSubmission(), TEST_PREFIX + "student1");
        participationUtilService.addSubmission((StudentParticipation) submissionWithResult.getParticipation(), new ModelingSubmission());
        Long participationId = submissionWithResult.getParticipation().getId();
        participationUtilService.addResultToSubmission(submissionWithResult, null);

        // Participation should now exist.
        assertThat(participationRepo.existsById(participationId)).isTrue();
        // There should be a submission and result assigned to the participation.
        assertThat(submissionRepository.findAllByParticipationId(participationId)).hasSize(2);
        assertThat(resultRepository.findBySubmissionParticipationIdOrderByCompletionDateDesc(participationId)).hasSize(1);

        request.delete("/api/exercise/participations/" + participationId, HttpStatus.OK);
        Optional<StudentParticipation> participation = participationRepo.findById(participationId);
        // Participation should now be gone.
        assertThat(participation).isEmpty();
        // Make sure that also the submission and result were deleted.
        assertThat(submissionRepository.findAllByParticipationId(participationId)).isEmpty();
        assertThat(resultRepository.findBySubmissionParticipationIdOrderByCompletionDateDesc(participationId)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteSubmissionWithoutResult() throws Exception {
        Submission submissionWithoutResult = participationUtilService.addSubmission(modelingExercise, new ModelingSubmission(), TEST_PREFIX + "student1");
        participationUtilService.addSubmission((StudentParticipation) submissionWithoutResult.getParticipation(), submissionWithoutResult);
        Long participationId = submissionWithoutResult.getParticipation().getId();

        // Participation should now exist.
        assertThat(participationRepo.existsById(participationId)).isTrue();

        // There should be a submission and no result assigned to the participation.
        assertThat(submissionRepository.findAllByParticipationId(participationId)).hasSize(1);
        assertThat(resultRepository.findBySubmissionParticipationIdOrderByCompletionDateDesc(participationId)).isEmpty();

        request.delete("/api/exercise/participations/" + participationId, HttpStatus.OK);
        Optional<StudentParticipation> participation = participationRepo.findById(participationId);
        // Participation should now be gone.
        assertThat(participation).isEmpty();
        // Make sure that the submission is deleted.
        assertThat(submissionRepository.findAllByParticipationId(participationId)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteResultWithoutSubmission() throws Exception {
        StudentParticipation studentParticipation = participationUtilService.createAndSaveParticipationForExercise(modelingExercise, TEST_PREFIX + "student1");
        participationUtilService.addSubmission(studentParticipation, new ModelingSubmission());
        participationUtilService.addResultToSubmission(null, null, studentParticipation.findLatestSubmission().orElseThrow());
        Long participationId = studentParticipation.getId();

        // Participation should now exist.
        assertThat(participationRepo.existsById(participationId)).isTrue();

        assertThat(submissionRepository.findAllByParticipationId(participationId)).hasSize(1);
        assertThat(resultRepository.findBySubmissionParticipationIdOrderByCompletionDateDesc(participationId)).hasSize(1);

        request.delete("/api/exercise/participations/" + participationId, HttpStatus.OK);
        Optional<StudentParticipation> participation = participationRepo.findById(participationId);
        // Participation should now be gone.
        assertThat(participation).isEmpty();
        // Make sure that the result is deleted.
        assertThat(resultRepository.findBySubmissionParticipationIdOrderByCompletionDateDesc(participationId)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteParticipation_notFound() throws Exception {
        request.delete("/api/exercise/participations/" + -1, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestProgrammingFeedbackSuccess_forAutomaticallyAssessedExercise() throws Exception {
        // Formative feedback only depends on the course setting, not on how the exercise is graded
        setupAthenaForExercise(programmingExercise);
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming");

        var participation = createParticipationWithRepository(programmingExercise);

        Result testResult = participationUtilService.createSubmissionAndResult(participation, 60, false);
        testResult.getSubmission().setSubmitted(true);
        submissionRepository.save(testResult.getSubmission());

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(programmingMessagingService, timeout(2000).times(2)).notifyUserAboutNewResult(resultCaptor.capture(), any());

        Result invokedResult = resultCaptor.getAllValues().getLast();
        assertThat(invokedResult.isAthenaBased()).isTrue();
        assertThat(invokedResult.isSuccessful()).isTrue();
        assertThat(invokedResult.getFeedbacks()).hasSize(1);
        // the AI feedback keeps the score of the tests, so requesting it does not change the student's grade
        assertThat(invokedResult.getScore()).isEqualTo(60.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestProgrammingFeedbackIfARequestAlreadySent_withAthenaSuccess() throws Exception {

        var course = programmingExercise.getCourseViaExerciseGroupOrCourseMember();
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setFormativeFeedbackEnabled(true);
        course.setAthenaConfig(athenaConfig);
        this.courseUtilService.saveWithConfigurations(course);

        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        this.programmingExercise = exerciseRepository.save(programmingExercise);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming");

        var participation = createParticipationWithRepository(programmingExercise);

        Result result1 = participationUtilService.createSubmissionAndResult(participation, 100, false);
        result1.getSubmission().setSubmitted(true);
        submissionRepository.save(result1.getSubmission());
        Result result2 = participationUtilService.addResultToSubmission(participation, result1.getSubmission());
        result2.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        result2.setSuccessful(null);
        result2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(result2);

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(programmingMessagingService, timeout(2000).times(2)).notifyUserAboutNewResult(resultCaptor.capture(), any());

        Result invokedResult = resultCaptor.getAllValues().getLast();
        assertThat(invokedResult).isNotNull();
        assertThat(invokedResult.getId()).isNotNull();
        assertThat(invokedResult.isSuccessful()).isTrue();
        assertThat(invokedResult.isAthenaBased()).isTrue();
        assertThat(invokedResult.getFeedbacks()).hasSize(1);
        assertThat(invokedResult.getFeedbacks().iterator().next().getReference()).isEqualTo("file:client.cpp_line:3-4");
        // Athena supplies -1 credit for an exercise worth 5 points; this score is independent of the build result.
        assertThat(invokedResult.getScore()).isEqualTo(-20.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestFeedback_feedbackRequestAlreadySent() throws Exception {
        var course = programmingExercise.getCourseViaExerciseGroupOrCourseMember();
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setFormativeFeedbackEnabled(true);
        course.setAthenaConfig(athenaConfig);
        courseUtilService.saveWithConfigurations(course);

        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);

        var participation = createParticipationWithRepository(programmingExercise);

        Result result1 = participationUtilService.createSubmissionAndResult(participation, 100, false);
        result1.getSubmission().setSubmitted(true);
        submissionRepository.save(result1.getSubmission());
        Result result2 = participationUtilService.addResultToSubmission(participation, result1.getSubmission());
        result2.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        result2.setCompletionDate(ZonedDateTime.now().plusMinutes(5));
        resultRepository.save(result2);

        request.putAndExpectError("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "feedbackRequestAlreadySent");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestProgrammingFeedbackSuccess_withAthenaSuccess() throws Exception {

        var course = programmingExercise.getCourseViaExerciseGroupOrCourseMember();
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setFormativeFeedbackEnabled(true);
        course.setAthenaConfig(athenaConfig);
        this.courseUtilService.saveWithConfigurations(course);

        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        this.programmingExercise = exerciseRepository.save(programmingExercise);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming");

        var participation = createParticipationWithRepository(programmingExercise);

        Result result1 = participationUtilService.createSubmissionAndResult(participation, 100, false);
        result1.getSubmission().setSubmitted(true);
        submissionRepository.save(result1.getSubmission());
        Result result2 = participationUtilService.addResultToSubmission(participation, result1.getSubmission());
        result2.setAssessmentType(AssessmentType.AUTOMATIC);
        result2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(result2);

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(programmingMessagingService, timeout(2000).times(2)).notifyUserAboutNewResult(resultCaptor.capture(), any());

        Result invokedResult = resultCaptor.getAllValues().getLast();
        assertThat(invokedResult).isNotNull();
        assertThat(invokedResult.getId()).isNotNull();
        assertThat(invokedResult.isSuccessful()).isTrue();
        assertThat(invokedResult.isAthenaBased()).isTrue();
        assertThat(invokedResult.getFeedbacks()).hasSize(1);
        // Athena supplies -1 credit for an exercise worth 5 points; this score is independent of the build result.
        assertThat(invokedResult.getScore()).isEqualTo(-20.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestProgrammingFeedbackWithSubmittedSubmissionWithoutResult() throws Exception {
        setupAthenaForExercise(programmingExercise);
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming");

        var participation = createParticipationWithRepository(programmingExercise);
        participationUtilService.addSubmission(participation, ParticipationFactory.generateProgrammingSubmission(true));

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        var submissions = submissionRepository.findAllByParticipationId(participation.getId());
        assertThat(submissions).hasSize(1);

        verify(programmingMessagingService, timeout(2000).times(2)).notifyUserAboutNewResult(resultCaptor.capture(), any());

        Result invokedResult = resultCaptor.getAllValues().getLast();
        assertThat(invokedResult).isNotNull();
        assertThat(invokedResult.getId()).isNotNull();
        assertThat(invokedResult.isSuccessful()).isTrue();
        assertThat(invokedResult.isAthenaBased()).isTrue();
        assertThat(invokedResult.getFeedbacks()).hasSize(1);
        // Athena supplies -1 credit for an exercise worth 5 points; this score is independent of the build result.
        assertThat(invokedResult.getScore()).isEqualTo(-20.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestTextFeedbackSuccess_withAthenaSuccess() throws Exception {

        var textCourse = textExercise.getCourseViaExerciseGroupOrCourseMember();
        var textAthenaConfig = new CourseAthenaConfig();
        textAthenaConfig.setCourse(textCourse);
        textAthenaConfig.setFormativeFeedbackEnabled(true);
        textCourse.setAthenaConfig(textAthenaConfig);
        this.courseUtilService.saveWithConfigurations(textCourse);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text");

        var textParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));

        participationRepo.save(textParticipation);

        Result resultText1 = participationUtilService.createSubmissionAndResult(textParticipation, 100, true);
        TextSubmission submission = (TextSubmission) resultText1.getSubmission();
        submission.setText("some random text");
        submission.setSubmitted(true);
        Result resultText2 = participationUtilService.addResultToSubmission(textParticipation, submission);
        resultText2.setSuccessful(true);
        resultText2.setAssessmentType(AssessmentType.MANUAL);
        resultText2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(resultText2);

        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + textParticipation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(resultWebsocketService, timeout(2000).times(2)).broadcastNewResult(any(), resultCaptor.capture());

        Result invokedTextResult = resultCaptor.getAllValues().get(1);
        assertThat(invokedTextResult).isNotNull();
        assertThat(invokedTextResult.getId()).isNotNull();
        assertThat(invokedTextResult.isSuccessful()).isTrue();
        assertThat(invokedTextResult.isAthenaBased()).isTrue();
        assertThat(invokedTextResult.getFeedbacks()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestTextFeedbackSuccess_withAthenaSuccess_onTeamExerciseUsesRequestingUsersSelection() throws Exception {
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.setAiSelectionDecision(student1, AiSelectionDecision.LOCAL_AI);
        userTestRepository.save(student1);

        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        userUtilService.setAiSelectionDecision(student2, AiSelectionDecision.NO_AI);
        userTestRepository.save(student2);

        var teamExercise = (TextExercise) createTextExerciseForTeam();
        var teamCourse = teamExercise.getCourseViaExerciseGroupOrCourseMember();
        var teamAthenaConfig = new CourseAthenaConfig();
        teamAthenaConfig.setCourse(teamCourse);
        teamAthenaConfig.setFormativeFeedbackEnabled(true);
        teamCourse.setAthenaConfig(teamAthenaConfig);
        courseUtilService.saveWithConfigurations(teamCourse);

        teamExercise = exerciseRepository.save(teamExercise);

        var team = createTeamForExercise(student1, teamExercise);
        team.addStudents(student2);
        team = teamRepository.save(team);
        addTeamToExercise(team, teamExercise);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        var participation = participationUtilService.addTeamParticipationForExercise(teamExercise, team.getId());
        var submission = ParticipationFactory.generateTextSubmission("some random text", Language.ENGLISH, true);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        participationUtilService.addResultToSubmission(AssessmentType.MANUAL, ZonedDateTime.now(), submission);

        request.putWithResponseBody("/api/exercise/exercises/" + teamExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(resultWebsocketService, timeout(2000).times(2)).broadcastNewResult(any(), resultCaptor.capture());

        Result invokedTextResult = resultCaptor.getAllValues().get(1);
        assertThat(invokedTextResult).isNotNull();
        assertThat(invokedTextResult.getId()).isNotNull();
        assertThat(invokedTextResult.isSuccessful()).isTrue();
        assertThat(invokedTextResult.isAthenaBased()).isTrue();
        assertThat(invokedTextResult.getFeedbacks()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestProgrammingFeedbackSuccess_withAthenaSuccess_onTeamExerciseUsesRequestingUsersSelection() throws Exception {
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.setAiSelectionDecision(student1, AiSelectionDecision.LOCAL_AI);
        userTestRepository.save(student1);

        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        userUtilService.setAiSelectionDecision(student2, AiSelectionDecision.NO_AI);
        userTestRepository.save(student2);

        var teamExercise = createProgrammingExerciseForTeam();
        var teamCourse = teamExercise.getCourseViaExerciseGroupOrCourseMember();
        var teamAthenaConfig = new CourseAthenaConfig();
        teamAthenaConfig.setCourse(teamCourse);
        teamAthenaConfig.setFormativeFeedbackEnabled(true);
        teamCourse.setAthenaConfig(teamAthenaConfig);
        courseUtilService.saveWithConfigurations(teamCourse);

        teamExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, teamExercise);
        teamExercise = exerciseRepository.save(teamExercise);

        var team = createTeamForExercise(student1, teamExercise);
        team.addStudents(student2);
        team = teamRepository.save(team);
        addTeamToExercise(team, teamExercise);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        var participation = participationUtilService.addTeamParticipationForProgrammingExercise(teamExercise, team);
        Result result1 = participationUtilService.createSubmissionAndResult(participation, 100, false);
        result1.getSubmission().setSubmitted(true);
        submissionRepository.save(result1.getSubmission());
        Result result2 = participationUtilService.addResultToSubmission(participation, result1.getSubmission());
        result2.setAssessmentType(AssessmentType.AUTOMATIC);
        result2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(result2);

        request.putWithResponseBody("/api/exercise/exercises/" + teamExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(programmingMessagingService, timeout(2000).times(2)).notifyUserAboutNewResult(resultCaptor.capture(), any());

        Result invokedResult = resultCaptor.getAllValues().getLast();
        assertThat(invokedResult).isNotNull();
        assertThat(invokedResult.getId()).isNotNull();
        assertThat(invokedResult.isSuccessful()).isTrue();
        assertThat(invokedResult.isAthenaBased()).isTrue();
        assertThat(invokedResult.getFeedbacks()).hasSize(1);
        // Athena supplies -1 credit for an exercise worth 5 points; this score is independent of the build result.
        assertThat(invokedResult.getScore()).isEqualTo(-20.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestModelingFeedbackSuccess_withAthenaSuccess() throws Exception {

        var modelingCourse = modelingExercise.getCourseViaExerciseGroupOrCourseMember();
        var modelingAthenaConfig = new CourseAthenaConfig();
        modelingAthenaConfig.setCourse(modelingCourse);
        modelingAthenaConfig.setFormativeFeedbackEnabled(true);
        modelingCourse.setAthenaConfig(modelingAthenaConfig);
        this.courseUtilService.saveWithConfigurations(modelingCourse);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling");

        var modelingParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, modelingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));

        participationRepo.save(modelingParticipation);

        Result resultModeling1 = participationUtilService.createSubmissionAndResult(modelingParticipation, 100, true);
        ModelingSubmission submission = (ModelingSubmission) resultModeling1.getSubmission();
        submission.setModel("some random model");
        submission.setSubmitted(true);
        Result resultModeling2 = participationUtilService.addResultToSubmission(modelingParticipation, resultModeling1.getSubmission());
        resultModeling2.setAssessmentType(AssessmentType.MANUAL);
        resultModeling2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(resultModeling2);

        request.putWithResponseBody("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/" + modelingParticipation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(resultWebsocketService, timeout(2000).times(2)).broadcastNewResult(any(), resultCaptor.capture());

        Result invokedModelingResult = resultCaptor.getAllValues().get(1);
        assertThat(invokedModelingResult).isNotNull();
        assertThat(invokedModelingResult.getId()).isNotNull();
        assertThat(invokedModelingResult.isAthenaBased()).isTrue();
        assertThat(invokedModelingResult.getFeedbacks()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestModelingFeedbackSuccess_withAthenaSuccess_onTeamExerciseUsesRequestingUsersSelection() throws Exception {
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.setAiSelectionDecision(student1, AiSelectionDecision.LOCAL_AI);
        userTestRepository.save(student1);

        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        userUtilService.setAiSelectionDecision(student2, AiSelectionDecision.NO_AI);
        userTestRepository.save(student2);

        var teamExercise = createModelingExerciseForTeam();
        var teamCourse = teamExercise.getCourseViaExerciseGroupOrCourseMember();
        var teamAthenaConfig = new CourseAthenaConfig();
        teamAthenaConfig.setCourse(teamCourse);
        teamAthenaConfig.setFormativeFeedbackEnabled(true);
        teamCourse.setAthenaConfig(teamAthenaConfig);
        courseUtilService.saveWithConfigurations(teamCourse);

        teamExercise = exerciseRepository.save(teamExercise);

        var team = createTeamForExercise(student1, teamExercise);
        team.addStudents(student2);
        team = teamRepository.save(team);
        addTeamToExercise(team, teamExercise);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        var participation = participationUtilService.addTeamParticipationForExercise(teamExercise, team.getId());
        var submission = new ModelingSubmission();
        submission.setModel("some random model");
        submission.setSubmitted(true);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
        participationUtilService.addResultToSubmission(AssessmentType.MANUAL, ZonedDateTime.now(), submission);

        request.putWithResponseBody("/api/exercise/exercises/" + teamExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(resultWebsocketService, timeout(2000).times(2)).broadcastNewResult(any(), resultCaptor.capture());

        Result invokedModelingResult = resultCaptor.getAllValues().get(1);
        assertThat(invokedModelingResult).isNotNull();
        assertThat(invokedModelingResult.getId()).isNotNull();
        assertThat(invokedModelingResult.isSuccessful()).isTrue();
        assertThat(invokedModelingResult.isAthenaBased()).isTrue();
        assertThat(invokedModelingResult.getFeedbacks()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestProgrammingFeedbackSuccess_withAthenaFailure() throws Exception {

        var course = programmingExercise.getCourseViaExerciseGroupOrCourseMember();
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setFormativeFeedbackEnabled(true);
        course.setAthenaConfig(athenaConfig);
        this.courseUtilService.saveWithConfigurations(course);

        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        this.programmingExercise = exerciseRepository.save(programmingExercise);
        this.athenaRequestMockProvider.mockGetFeedbackSuggestionsWithFailure("programming");

        var participation = createParticipationWithRepository(programmingExercise);

        Result result1 = participationUtilService.createSubmissionAndResult(participation, 100, false);
        result1.getSubmission().setSubmitted(true);
        submissionRepository.save(result1.getSubmission());
        Result result2 = participationUtilService.addResultToSubmission(participation, result1.getSubmission());
        result2.setAssessmentType(AssessmentType.AUTOMATIC);
        result2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(result2);

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(programmingMessagingService, timeout(2000).times(2)).notifyUserAboutNewResult(resultCaptor.capture(), any());

        Result invokedResult = resultCaptor.getAllValues().getFirst();
        assertThat(invokedResult).isNotNull();
        assertThat(invokedResult.getId()).isNotNull();
        assertThat(invokedResult.isSuccessful()).isFalse();
        assertThat(invokedResult.isAthenaBased()).isTrue();
        assertThat(invokedResult.getFeedbacks()).hasSize(0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestTextFeedbackSuccess_withAthenaFailure() throws Exception {

        var textCourse = textExercise.getCourseViaExerciseGroupOrCourseMember();
        var textAthenaConfig = new CourseAthenaConfig();
        textAthenaConfig.setCourse(textCourse);
        textAthenaConfig.setFormativeFeedbackEnabled(true);
        textCourse.setAthenaConfig(textAthenaConfig);
        this.courseUtilService.saveWithConfigurations(textCourse);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsWithFailure("text");

        var textParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));

        participationRepo.save(textParticipation);

        Result resultText1 = participationUtilService.createSubmissionAndResult(textParticipation, 100, false);
        TextSubmission submission = (TextSubmission) resultText1.getSubmission();
        submission.setText("some random text");
        submission.setSubmitted(true);
        Result resultText2 = participationUtilService.addResultToSubmission(textParticipation, resultText1.getSubmission());
        resultText2.setAssessmentType(AssessmentType.MANUAL);
        resultText2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(resultText2);

        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + textParticipation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(resultWebsocketService, timeout(2000).times(2)).broadcastNewResult(any(), resultCaptor.capture());

        Result invokedTextResult = resultCaptor.getAllValues().getFirst();
        assertThat(invokedTextResult).isNotNull();
        assertThat(invokedTextResult.isAthenaBased()).isTrue();
        assertThat(invokedTextResult.getFeedbacks()).hasSize(0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestModelingFeedbackSuccess_withAthenaFailure() throws Exception {

        var modelingCourse = modelingExercise.getCourseViaExerciseGroupOrCourseMember();
        var modelingAthenaConfig = new CourseAthenaConfig();
        modelingAthenaConfig.setCourse(modelingCourse);
        modelingAthenaConfig.setFormativeFeedbackEnabled(true);
        modelingCourse.setAthenaConfig(modelingAthenaConfig);
        this.courseUtilService.saveWithConfigurations(modelingCourse);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsWithFailure("modeling");

        var modelingParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, modelingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));

        participationRepo.save(modelingParticipation);

        Result resultModeling1 = participationUtilService.createSubmissionAndResult(modelingParticipation, 100, false);
        ModelingSubmission submission = (ModelingSubmission) resultModeling1.getSubmission();
        submission.setModel("some random model");
        submission.setSubmitted(true);
        Result resultModeling2 = participationUtilService.addResultToSubmission(modelingParticipation, resultModeling1.getSubmission());
        resultModeling2.setAssessmentType(AssessmentType.MANUAL);
        resultModeling2.setCompletionDate(ZonedDateTime.now());
        resultRepository.save(resultModeling2);

        request.putWithResponseBody("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/" + modelingParticipation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        verify(resultWebsocketService, timeout(2000).times(2)).broadcastNewResult(any(), resultCaptor.capture());

        Result invokedModelingResult = resultCaptor.getAllValues().getFirst();
        assertThat(invokedModelingResult).isNotNull();
        assertThat(invokedModelingResult.isAthenaBased()).isTrue();
        assertThat(invokedModelingResult.getFeedbacks()).hasSize(0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumeProgrammingExerciseParticipation() throws Exception {
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);

        var participation = createParticipationWithRepository(programmingExercise);

        var updatedParticipation = request.putWithResponseBody(
                "/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/resume-programming-participation", null,
                StudentParticipationDTO.class, HttpStatus.OK);
        assertThat(updatedParticipation.initializationState()).isEqualTo(InitializationState.INITIALIZED);
        assertThat(updatedParticipation.repositoryUri()).isEqualTo(participation.getRepositoryUri());
        assertThat(updatedParticipation.submissions()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumeProgrammingExerciseTeamParticipationIncludesAllTeamMembers() throws Exception {
        var exercise = createProgrammingExerciseForTeam();
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, exercise);
        exercise = exerciseRepository.save(exercise);

        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var team = createTeamForExercise(student1, exercise);
        team.addStudents(student2);
        team = teamRepository.save(team);
        addTeamToExercise(team, exercise);

        var participation = participationUtilService.addTeamParticipationForProgrammingExercise(exercise, team);
        participation.setInitializationState(InitializationState.INACTIVE);
        participation = participationRepo.save(participation);

        var updatedParticipation = request.putWithResponseBody(
                "/api/exercise/exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/resume-programming-participation", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(updatedParticipation.team()).isNotNull();
        assertThat(updatedParticipation.team().students()).extracting(UserNameDTO::id).containsExactlyInAnyOrder(student1.getId(), student2.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumeProgrammingExerciseParticipation_rejectsExistingExerciseMismatch(boolean requestedExerciseIsExam) throws Exception {
        var examExercise = programmingExerciseUtilService.addEnrolledCourseExamExerciseGroupWithProgrammingExerciseAndExamDates(ZonedDateTime.now().minusMinutes(10),
                ZonedDateTime.now().minusMinutes(5), ZonedDateTime.now().plusHours(2), ZonedDateTime.now().plusHours(3), TEST_PREFIX + "student1", 7200, TEST_PREFIX);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, examExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
        examExercise = exerciseRepository.save(examExercise);
        var originalExercise = requestedExerciseIsExam ? programmingExercise : examExercise;
        var requestedExercise = requestedExerciseIsExam ? examExercise : programmingExercise;
        var participation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INACTIVE, originalExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        var studentRepository = RepositoryExportTestUtil.seedStudentRepositoryForParticipation(localVCLocalCITestService, participation);
        participation = participationRepo.save(participation);
        long originalParticipationId = participation.getId();
        String originalRepositoryUri = participation.getRepositoryUri();
        String originalBuildPlanId = participation.getBuildPlanId();
        var answerFile = studentRepository.workingCopyPath().resolve("student-answer.txt");
        FileUtils.writeStringToFile(answerFile.toFile(), "The original student's answer", StandardCharsets.UTF_8);
        String originalHead = studentRepository.workingCopy().getRepository().resolve("HEAD").name();
        Mockito.clearInvocations(continuousIntegrationService);

        request.put("/api/exercise/exercises/" + requestedExercise.getId() + "/participations/" + originalParticipationId + "/resume-programming-participation", null,
                HttpStatus.BAD_REQUEST);

        var persisted = (ProgrammingExerciseStudentParticipation) participationRepo.findById(originalParticipationId).orElseThrow();
        assertThat(persisted.getExercise().getId()).isEqualTo(originalExercise.getId());
        assertThat(persisted.getId()).isEqualTo(originalParticipationId);
        assertThat(persisted.getInitializationState()).isEqualTo(InitializationState.INACTIVE);
        assertThat(persisted.getRepositoryUri()).isEqualTo(originalRepositoryUri);
        assertThat(persisted.getBuildPlanId()).isEqualTo(originalBuildPlanId);
        assertThat(participationRepo.findByExerciseId(requestedExercise.getId())).isEmpty();
        assertThat(Files.readString(answerFile)).isEqualTo("The original student's answer");
        assertThat(studentRepository.workingCopy().getRepository().resolve("HEAD").name()).isEqualTo(originalHead);
        verify(continuousIntegrationService, never()).copyBuildPlan(any(), any(), any(), any(), any(), anyBoolean());
        verify(continuousIntegrationService, never()).configureBuildPlan(any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumeProgrammingExerciseParticipation_wrongExerciseId() throws Exception {
        var participation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(participation);
        request.putWithResponseBody("/api/exercise/exercises/10000/participations/" + participation.getId() + "/resume-programming-participation", null,
                ProgrammingExerciseStudentParticipation.class, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumeProgrammingExerciseParticipation_forbidden() throws Exception {
        var exercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(2), ZonedDateTime.now().minusDays(1), course);
        exercise = exerciseRepository.save(exercise);
        var participation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INACTIVE, exercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(participation);
        request.putWithResponseBody("/api/exercise/exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/resume-programming-participation", null,
                ProgrammingExerciseStudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateParticipation() throws Exception {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation.setPresentationScore(1.);
        participation = participationRepo.save(participation);
        var dto = new ParticipationUpdateDTO(participation.getId(), textExercise.getId(), null);
        var actualParticipation = request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto, StudentParticipationDTO.class,
                HttpStatus.OK);
        assertThat(actualParticipation).as("The participation was updated").isNotNull();
        assertThat(actualParticipation.presentationScore()).as("Presentation score was set to null").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateParticipation_notStored() throws Exception {
        var dto = new ParticipationUpdateDTO(-1L, textExercise.getId(), null);
        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto, StudentParticipation.class, HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = { "id", "exerciseId" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateParticipationRejectsMissingRequiredField(String missingField) throws Exception {
        Long participationId = missingField.equals("id") ? null : 1L;
        Long exerciseId = missingField.equals("exerciseId") ? null : textExercise.getId();
        var dto = new ParticipationUpdateDTO(participationId, exerciseId, null);

        request.put("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto, HttpStatus.BAD_REQUEST);
    }

    // Helper method to create a ParticipationUpdateDTO from a StudentParticipation
    private ParticipationUpdateDTO toUpdateDTO(StudentParticipation participation) {
        return new ParticipationUpdateDTO(participation.getId(), participation.getExercise().getId(), participation.getPresentationScore());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateParticipation_presentationScoreMoreThan0() throws Exception {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation = participationRepo.save(participation);
        var dto = new ParticipationUpdateDTO(participation.getId(), textExercise.getId(), 2.);
        var actualParticipation = request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto, StudentParticipationDTO.class,
                HttpStatus.OK);
        assertThat(actualParticipation).as("The participation was updated").isNotNull();
        assertThat(actualParticipation.presentationScore()).as("Presentation score was set to 1").isEqualTo(1.);
    }

    @ParameterizedTest
    @CsvSource({ "-42,true", "42,false", "420,true" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateParticipation_gradedPresentation(double input, boolean isBadRequest) throws Exception {
        Course course = textExercise.getCourseViaExerciseGroupOrCourseMember();
        course.setPresentationScore(0);
        courseRepository.save(course);

        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, 50, 100 }, true, 1, Optional.empty(), course, 2, 20.);
        gradingScaleService.saveGradingScale(gradingScale);

        StudentParticipation participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation = participationRepo.save(participation);

        var dto = new ParticipationUpdateDTO(participation.getId(), textExercise.getId(), input);

        if (isBadRequest) {
            StudentParticipation actualParticipation = request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto,
                    StudentParticipation.class, HttpStatus.BAD_REQUEST);
            assertThat(actualParticipation).as("The participation was not updated").isNull();
        }
        else {
            StudentParticipationDTO actualParticipation = request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto,
                    StudentParticipationDTO.class, HttpStatus.OK);
            assertThat(actualParticipation).as("The participation was updated").isNotNull();
            assertThat(actualParticipation.presentationScore()).as("Presentation score was set to " + input).isEqualTo(input);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateParticipation_exceedingPresentationNumber() throws Exception {
        Course course = textExercise.getCourseViaExerciseGroupOrCourseMember();
        course.setPresentationScore(0);
        courseRepository.save(course);

        GradingScale gradingScale = gradingScaleUtilService.generateGradingScale(2, new double[] { 0, 50, 100 }, true, 1, Optional.empty(), course, 1, 20.);
        gradingScaleService.saveGradingScale(gradingScale);

        StudentParticipation participation1 = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation1 = participationRepo.save(participation1);
        participationUtilService.createSubmissionAndResult(participation1, 50, true);

        // SHOULD ADD FIRST PRESENTATION GRADE
        var dto1 = new ParticipationUpdateDTO(participation1.getId(), textExercise.getId(), 100.0);

        var actualParticipation1 = request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto1, StudentParticipationDTO.class,
                HttpStatus.OK);
        assertThat(actualParticipation1).as("The participation was updated").isNotNull();
        assertThat(actualParticipation1.presentationScore()).as("Presentation score was set to 100").isEqualTo(100.0);

        // SHOULD UPDATE FIRST PRESENTATION GRADE
        var dto1Update = new ParticipationUpdateDTO(participation1.getId(), textExercise.getId(), 80.0);

        actualParticipation1 = request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", dto1Update, StudentParticipationDTO.class,
                HttpStatus.OK);
        assertThat(actualParticipation1).as("The participation was updated").isNotNull();
        assertThat(actualParticipation1.presentationScore()).as("Presentation score was set to 80").isEqualTo(80.0);

        // SHOULD NOT ADD SECOND PRESENTATION GRADE
        StudentParticipation participation2 = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, modelingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation2 = participationRepo.save(participation2);

        var dto2 = new ParticipationUpdateDTO(participation2.getId(), modelingExercise.getId(), 100.0);

        request.putWithResponseBody("/api/exercise/exercises/" + modelingExercise.getId() + "/participations", dto2, StudentParticipation.class, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = OTHER_TUTOR_LOGIN, roles = "USER")
    void updateParticipation_notTutorInCourse(boolean mismatchedExercise) throws Exception {
        var foreignCourse = courseUtilService.addEmptyCourse();
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(OTHER_TUTOR_LOGIN), foreignCourse, CourseRole.TEACHING_ASSISTANT);
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation.setPresentationScore(1.);
        participation = participationRepo.save(participation);
        long requestedExerciseId = mismatchedExercise ? modelingExercise.getId() : textExercise.getId();
        var dto = new ParticipationUpdateDTO(participation.getId(), requestedExerciseId, null);
        request.putWithResponseBody("/api/exercise/exercises/" + requestedExerciseId + "/participations", dto, StudentParticipation.class, HttpStatus.FORBIDDEN);

        var unchanged = participationRepo.findByIdElseThrow(participation.getId());
        assertThat(unchanged.getExercise().getId()).isEqualTo(textExercise.getId());
        assertThat(unchanged.getPresentationScore()).isEqualTo(1.);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updateParticipation_rejectsStoredExerciseMismatch() throws Exception {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation.setPresentationScore(1.);
        participation = participationRepo.save(participation);
        var dto = new ParticipationUpdateDTO(participation.getId(), modelingExercise.getId(), null);

        request.putAndExpectError("/api/exercise/exercises/" + modelingExercise.getId() + "/participations", dto, HttpStatus.CONFLICT, "noidmatch");

        var unchanged = participationRepo.findByIdElseThrow(participation.getId());
        assertThat(unchanged.getExercise().getId()).isEqualTo(textExercise.getId());
        assertThat(unchanged.getPresentationScore()).isEqualTo(1.);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateExamExercise() throws Exception {
        final FileUploadExercise exercise = fileUploadExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneFileUploadExercise(TEST_PREFIX, false);
        StudentParticipation participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation = participationRepo.save(participation);
        participation.setIndividualDueDate(ZonedDateTime.now().plusDays(3));

        final var participationsToUpdate = new DueDateUpdateDTOList(participation);
        request.putAndExpectError("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()), participationsToUpdate,
                HttpStatus.BAD_REQUEST, "examexercise");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateQuizExercise() throws Exception {
        final Course course = quizExerciseUtilService.addEnrolledCourseWithOneQuizExercise("Title", TEST_PREFIX);
        final QuizExercise exercise = (QuizExercise) course.getExercises().stream().findFirst().orElseThrow();
        StudentParticipation participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation = participationRepo.save(participation);
        participation.setIndividualDueDate(ZonedDateTime.now().plusDays(3));

        final var participationsToUpdate = new DueDateUpdateDTOList(participation);
        request.putAndExpectError("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()), participationsToUpdate,
                HttpStatus.BAD_REQUEST, "quizexercise");
    }

    @ParameterizedTest
    @ValueSource(strings = { "id", "exerciseId" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateRejectsMissingRequiredField(String missingField) throws Exception {
        Long participationId = missingField.equals("id") ? null : 1L;
        Long exerciseId = missingField.equals("exerciseId") ? null : textExercise.getId();
        var dto = new ParticipationDueDateUpdateDTO(participationId, exerciseId, null);

        request.put("/api/exercise/exercises/" + textExercise.getId() + "/participations/update-individual-due-date", List.of(dto), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateOk() throws Exception {
        final var course = fileUploadExerciseUtilService.addEnrolledCourseWithFileUploadExercise(TEST_PREFIX);
        var exercise = (FileUploadExercise) course.getExercises().stream().findAny().orElseThrow();
        exercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exercise = exerciseRepository.save(exercise);

        var submission = fileUploadExerciseUtilService.addFileUploadSubmission(exercise, ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student1");
        submission.getParticipation().setIndividualDueDate(ZonedDateTime.now().plusDays(1));

        final var participationsToUpdate = new DueDateUpdateDTOList((StudentParticipation) submission.getParticipation());
        final var response = request.putWithResponseBodyList("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()),
                participationsToUpdate, StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(response).hasSize(1);
        assertThat(response.getFirst().individualDueDate()).isCloseTo(submission.getParticipation().getIndividualDueDate(), HalfSecond());

        verify(programmingExerciseScheduleService, never()).updateScheduling(any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateProgrammingExercise() throws Exception {
        final var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var exercise = (ProgrammingExercise) course.getExercises().stream().findAny().orElseThrow();
        exercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exercise = exerciseRepository.save(exercise);

        final var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        participation.setIndividualDueDate(ZonedDateTime.now().plusHours(20));

        // due date before exercise due date ⇒ should be ignored
        final var participation2 = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student2");
        participation2.setIndividualDueDate(ZonedDateTime.now().plusHours(1));

        final var participationsToUpdate = new DueDateUpdateDTOList(participation, participation2);
        final var response = request.putWithResponseBodyList("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()),
                participationsToUpdate, StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(response).hasSize(1);
        assertThat(response.getFirst().individualDueDate()).isCloseTo(participation.getIndividualDueDate(), HalfSecond());

        verify(programmingExerciseScheduleService).updateScheduling(exercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateUnchanged() throws Exception {
        final var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var exercise = (ProgrammingExercise) course.getExercises().stream().findAny().orElseThrow();
        exercise.setDueDate(ZonedDateTime.now().plusHours(2));
        exercise = exerciseRepository.save(exercise);

        final var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        final var participationsToUpdate = new DueDateUpdateDTOList(participation);
        final var response = request.putWithResponseBodyList("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()),
                participationsToUpdate, StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(response).isEmpty();
        verify(programmingExerciseScheduleService, never()).updateScheduling(exercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateNoExerciseDueDate() throws Exception {
        final var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var exercise = (ProgrammingExercise) course.getExercises().stream().findAny().orElseThrow();
        exercise.setDueDate(null);
        exercise = exerciseRepository.save(exercise);

        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        participation.setIndividualDueDate(ZonedDateTime.now().plusHours(4));

        final var participationsToUpdate = new DueDateUpdateDTOList(participation);
        final var response = request.putWithResponseBodyList("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()),
                participationsToUpdate, StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(response).isEmpty(); // individual due date should remain null
        verify(programmingExerciseScheduleService, never()).updateScheduling(exercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateProgrammingExerciseIndividualDueDateInFuture() throws Exception {
        final var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var exercise = (ProgrammingExercise) course.getExercises().stream().findAny().orElseThrow();
        exercise.setDueDate(ZonedDateTime.now().minusHours(4));
        exercise = exerciseRepository.save(exercise);

        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        participation.setIndividualDueDate(ZonedDateTime.now().plusHours(6));
        participation = participationRepo.save(participation);

        participation.setIndividualDueDate(ZonedDateTime.now().plusHours(2));

        final var participationsToUpdate = new DueDateUpdateDTOList(participation);
        final var response = request.putWithResponseBodyList("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()),
                participationsToUpdate, StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(response).hasSize(1);
        verify(programmingExerciseScheduleService).updateScheduling(exercise);
        // make sure the student repo is unlocked as the due date is in the future
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateProgrammingExerciseIndividualDueDateInPast() throws Exception {
        final var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        var exercise = (ProgrammingExercise) course.getExercises().stream().findAny().orElseThrow();
        exercise.setDueDate(ZonedDateTime.now().minusHours(4));
        exercise = exerciseRepository.save(exercise);

        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student1");
        participation.setIndividualDueDate(ZonedDateTime.now().plusHours(4));
        participation = participationRepo.save(participation);

        participation.setIndividualDueDate(ZonedDateTime.now().minusHours(2));

        final var participationsToUpdate = new DueDateUpdateDTOList(participation);
        final var response = request.putWithResponseBodyList("/api/exercise/exercises/%d/participations/update-individual-due-date".formatted(exercise.getId()),
                participationsToUpdate, StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(response).hasSize(1);
        verify(programmingExerciseScheduleService).updateScheduling(exercise);
    }

    /**
     * Wrapper for a list of ParticipationDueDateUpdateDTO to avoid type erasure issues in tests.
     */
    private static class DueDateUpdateDTOList extends ArrayList<ParticipationDueDateUpdateDTO> {

        public DueDateUpdateDTOList(StudentParticipation... participations) {
            for (StudentParticipation participation : participations) {
                this.add(ParticipationDueDateUpdateDTO.of(participation));
            }
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationWithLatestResult() throws Exception {
        // The assessment due date is in the past, so the completed results are released and the student may see them.
        textExercise.setAssessmentDueDate(ZonedDateTime.now().minusHours(3));
        exerciseRepository.save(textExercise);
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true));
        var firstResult = participationUtilService.addResultToSubmission(null, ZonedDateTime.now().minusHours(2), participation.findLatestSubmission().orElseThrow());
        var latestResult = ParticipationFactory.generateResult(true, 70D);
        latestResult.submission(submission).setCompletionDate(ZonedDateTime.now().minusHours(1));
        latestResult.setExerciseId(textExercise.getId());
        latestResult = resultRepository.save(latestResult);
        // Saving the result is enough: the result owns the foreign key to its submission. This used to need a save of
        // the submission as well, because the results were an ordered list whose position column was only written when
        // the collection was flushed, so a result saved through its own repository kept the column's default of 0 and
        // collided with the first result. That made this test fail non-deterministically.
        submission.addResult(latestResult);

        var actualParticipation = request.get("/api/exercise/participations/" + participation.getId() + "/with-latest-result", HttpStatus.OK, StudentParticipationDTO.class);

        assertThat(actualParticipation).isNotNull();
        assertThat(actualParticipation.submissions()).as("Only latest submission is returned").extracting(ParticipationSubmissionDTO::id).containsExactly(submission.getId());
        assertThat(actualParticipation.submissions().getFirst().results()).as("All results of the latest submission are returned").extracting(ParticipationSubmissionResultDTO::id)
                .containsExactlyInAnyOrder(firstResult.getId(), latestResult.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationWithLatestResult_hidesPreliminaryManualResult() throws Exception {
        // The assessment due date is in the future, so a completed manual result is not released yet and its score must not leak through this generic endpoint either.
        textExercise.setAssessmentDueDate(ZonedDateTime.now().plusHours(3));
        exerciseRepository.save(textExercise);
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true));
        var manualResult = ParticipationFactory.generateResult(true, 88D);
        manualResult.submission(submission).setCompletionDate(ZonedDateTime.now().minusHours(1));
        manualResult.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        manualResult.setExerciseId(textExercise.getId());
        manualResult = resultRepository.save(manualResult);
        submission.addResult(manualResult);

        var actualParticipation = request.get("/api/exercise/participations/" + participation.getId() + "/with-latest-result", HttpStatus.OK, StudentParticipationDTO.class);

        assertThat(actualParticipation).isNotNull();
        var resultIds = actualParticipation.submissions() == null ? List.<Long>of()
                : actualParticipation.submissions().stream()
                        .flatMap(currentSubmission -> currentSubmission.results() == null ? Stream.empty() : currentSubmission.results().stream())
                        .map(ParticipationSubmissionResultDTO::id).toList();
        assertThat(resultIds).as("The score of a not-yet-released manual result must not leak via with-latest-result").doesNotContain(manualResult.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationWithLatestResult_showsAutomaticAthenaResultBeforeAssessmentDueDate() throws Exception {
        // Athena automatic feedback is shown to students before the assessment due date, so it must stay visible here even though the due date has not passed.
        textExercise.setAssessmentDueDate(ZonedDateTime.now().plusHours(3));
        exerciseRepository.save(textExercise);
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true));
        var athenaResult = ParticipationFactory.generateResult(true, 10D);
        athenaResult.submission(submission).setCompletionDate(ZonedDateTime.now().minusHours(1));
        athenaResult.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
        athenaResult.setExerciseId(textExercise.getId());
        athenaResult = resultRepository.save(athenaResult);
        submission.addResult(athenaResult);

        var actualParticipation = request.get("/api/exercise/participations/" + participation.getId() + "/with-latest-result", HttpStatus.OK, StudentParticipationDTO.class);

        assertThat(actualParticipation).isNotNull();
        var resultIds = actualParticipation.submissions() == null ? List.<Long>of()
                : actualParticipation.submissions().stream()
                        .flatMap(currentSubmission -> currentSubmission.results() == null ? Stream.empty() : currentSubmission.results().stream())
                        .map(ParticipationSubmissionResultDTO::id).toList();
        assertThat(resultIds).as("Athena automatic feedback stays visible before the assessment due date").contains(athenaResult.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getLatestResultWithFeedbacks_hidesUnpublishedTextExamResult() throws Exception {
        // The latest-result-with-feedbacks endpoint also serves non-programming participations, so an unpublished text exam result must stay hidden there as well.
        String studentLogin = TEST_PREFIX + "student1";
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        Exam exam = examTextExercise.getExam();
        exam.setStartDate(ZonedDateTime.now().minusHours(2));
        exam.setEndDate(ZonedDateTime.now().minusHours(1));
        exam.setPublishResultsDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(exam);
        User student = userUtilService.getUserByLogin(studentLogin);
        StudentExam studentExam = examUtilService.addStudentExamWithUser(exam, student);
        studentExam.setExercises(List.of(examTextExercise));
        studentExamRepository.save(studentExam);
        StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, studentLogin);
        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true));
        var result = ParticipationFactory.generateResult(true, 88D);
        result.submission(submission).setCompletionDate(ZonedDateTime.now().minusMinutes(30));
        result.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        result.setExerciseId(examTextExercise.getId());
        result = resultRepository.save(result);
        submission.addResult(result);

        String url = "/api/programming/programming-exercise-participations/" + participation.getId() + "/latest-result-with-feedbacks";
        assertThat(request.get(url, HttpStatus.OK, Result.class)).as("An unpublished text exam result must not leak via latest-result-with-feedbacks").isNull();

        // Once the exam results are published, the result becomes visible through the same endpoint.
        exam.setPublishResultsDate(ZonedDateTime.now().minusMinutes(1));
        examTestRepository.save(exam);
        var publishedResult = request.get(url, HttpStatus.OK, Result.class);
        assertThat(publishedResult).isNotNull();
        assertThat(publishedResult.getId()).isEqualTo(result.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getSubmissionOfParticipation() throws Exception {
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var submission1 = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true));
        var submission2 = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("text2", Language.ENGLISH, true));
        var submissions = request.getList("/api/exercise/participations/" + participation.getId() + "/submissions", HttpStatus.OK, Submission.class);
        assertThat(submissions).contains(submission1, submission2);
    }

    @ParameterizedTest
    @CsvSource({ "false,false", "false,true", "true,false", "true,true" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void cleanupBuildPlan(boolean practiceMode, boolean afterDueDate) throws Exception {
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        participation.setPracticeMode(practiceMode);
        participationRepo.save(participation);
        if (afterDueDate) {
            programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
            exerciseRepository.save(programmingExercise);
        }
        jenkinsRequestMockProvider.enableMockingOfRequests();
        mockDeleteBuildPlan(programmingExercise.getProjectKey(), participation.getBuildPlanId(), false);
        var actualParticipation = request.putWithResponseBody("/api/exercise/participations/" + participation.getId() + "/cleanup-build-plan", null, StudentParticipationDTO.class,
                HttpStatus.OK);
        assertThat(actualParticipation.id()).isEqualTo(participation.getId());
        assertThat(actualParticipation.initializationState()).isEqualTo(!practiceMode && afterDueDate ? InitializationState.FINISHED : InitializationState.INACTIVE);
        assertThat(actualParticipation.buildPlanId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipation() throws Exception {
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var actualParticipation = request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.OK, TextParticipationDTO.class);
        assertThat(actualParticipation.id()).isEqualTo(participation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationForTeamExercise() throws Exception {
        var now = ZonedDateTime.now();
        var exercise = TextExerciseFactory.generateTextExercise(now.minusDays(2), now.plusDays(2), now.plusDays(4), course);
        exercise.setMode(ExerciseMode.TEAM);
        exercise = exerciseRepository.save(exercise);

        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        var team = createTeamForExercise(student, exercise);

        var teams = new HashSet<Team>();
        teams.add(team);
        exercise.setTeams(teams);
        exercise = exerciseRepository.save(exercise);

        var participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var actualParticipation = request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.OK, TextParticipationDTO.class);
        assertThat(actualParticipation.id()).isEqualTo(participation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationsOfStudentInTeamExercise_includesTheStudentsOwnPracticeParticipation() {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var practiceParticipation = participationUtilService.createAndSavePracticeParticipationForExercise(exercise, TEST_PREFIX + "student1");

        var participations = participationService.findByExerciseAndStudentIdWithSubmissionsAndResults(exercise, student.getId());
        assertThat(participations).extracting(StudentParticipation::getId).containsExactlyInAnyOrder(teamParticipation.getId(), practiceParticipation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationsOfStudentInTeamExercise_loadsSubmissionsAndResultsOfTheTeamAndOfThePracticeParticipation() {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var teamSubmission = participationUtilService.addSubmission(teamParticipation, ParticipationFactory.generateTextSubmission("team text", Language.ENGLISH, true));
        participationUtilService.addResultToSubmission(teamSubmission, AssessmentType.MANUAL);
        var practiceParticipation = participationUtilService.createAndSavePracticeParticipationForExercise(exercise, TEST_PREFIX + "student1");
        var practiceSubmission = participationUtilService.addSubmission(practiceParticipation,
                ParticipationFactory.generateTextSubmission("practice text", Language.ENGLISH, true));
        participationUtilService.addResultToSubmission(practiceSubmission, AssessmentType.MANUAL);

        var participations = participationService.findByExerciseAndStudentIdWithSubmissionsAndResults(exercise, student.getId());

        assertThat(participations).as("every participation is returned once").extracting(StudentParticipation::getId).doesNotHaveDuplicates()
                .containsExactlyInAnyOrder(teamParticipation.getId(), practiceParticipation.getId());
        for (var participation : participations) {
            assertThat(Hibernate.isInitialized(participation.getSubmissions())).as("the submissions of participation " + participation.getId() + " are loaded").isTrue();
            assertThat(participation.getSubmissions()).hasSize(1);
            assertThat(Hibernate.isInitialized(participation.getSubmissions().iterator().next().getResults())).as("the results are loaded").isTrue();
            assertThat(participation.getSubmissions().iterator().next().getResults()).hasSize(1);
        }
        assertThat(participations).filteredOn(StudentParticipation::isPracticeMode).extracting(StudentParticipation::getId).containsExactly(practiceParticipation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationsOfStudentInTeamExercise_withoutTeam_returnsOnlyThePracticeParticipation() {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var practiceParticipation = participationUtilService.createAndSavePracticeParticipationForExercise(exercise, TEST_PREFIX + "student1");
        // the practice participation of a teammate is not the student's
        participationUtilService.createAndSavePracticeParticipationForExercise(exercise, TEST_PREFIX + "student2");

        var participations = participationService.findByExerciseAndStudentIdWithSubmissionsAndResults(exercise, student.getId());

        assertThat(participations).extracting(StudentParticipation::getId).containsExactly(practiceParticipation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationsOfStudentInTeamExercise_doesNotReturnThePracticeParticipationOfATeammate() {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        team.addStudents(userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        team = teamRepository.save(team);
        exercise = addTeamToExercise(team, exercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        participationUtilService.createAndSavePracticeParticipationForExercise(exercise, TEST_PREFIX + "student2");

        var participations = participationService.findByExerciseAndStudentIdWithSubmissionsAndResults(exercise, student.getId());

        assertThat(participations).as("the practice work of a teammate is private").extracting(StudentParticipation::getId).containsExactly(teamParticipation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void participationPagesBindCourseAndExamKinds() throws Exception {
        var examExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        var courseExercise = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX).getExercises().iterator().next();
        String examUrl = "/api/exercise/exercises/" + examExercise.getId() + "/participations/page";
        String courseUrl = "/api/exercise/exercises/" + courseExercise.getId() + "/participations/page";
        request.getList(examUrl, HttpStatus.FORBIDDEN, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All")));
        request.getList(examUrl + "/for-exam", HttpStatus.OK, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All")));
        request.getList(courseUrl, HttpStatus.OK, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All")));
        request.getList(courseUrl + "/for-exam", HttpStatus.FORBIDDEN, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All")));
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.unenrollUserFromCourseByRole(user, examExercise.getExam().getCourse(), CourseRole.INSTRUCTOR);
        request.getList(examUrl + "/for-exam", HttpStatus.FORBIDDEN, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All")));
        userUtilService.enrollUserInCourse(user, examExercise.getExam().getCourse(), CourseRole.TEACHING_ASSISTANT);
        request.getList(examUrl, HttpStatus.FORBIDDEN, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All")));
        request.getList(examUrl + "/for-exam", HttpStatus.FORBIDDEN, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All")));
    }

    /**
     * A practice participation of a team exercise is a shape that did not exist before: a participation of a student, without a team, in a team exercise. The participation
     * management lists it next to the participation of the team, while the name export is organized by team and lists the participations of the teams only.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getParticipationsOfTeamExercise_asInstructor_withAPracticeParticipation_listsItInTheManagementButNotInTheNameExport() throws Exception {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);
        var teamParticipation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var practiceParticipation = participationUtilService.createAndSavePracticeParticipationForExercise(exercise, TEST_PREFIX + "student1");

        var search = new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All");
        var page = request.getList("/api/exercise/exercises/" + exercise.getId() + "/participations/page", HttpStatus.OK, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(search));

        assertThat(page).extracting(ParticipationManagementDTO::participationId).containsExactly(teamParticipation.getId(), practiceParticipation.getId());
        assertThat(page.getFirst().teamId()).isEqualTo(team.getId());
        assertThat(page.getFirst().testRun()).isFalse();
        assertThat(page.getLast().teamId()).isNull();
        assertThat(page.getLast().studentLogin()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(page.getLast().testRun()).isTrue();

        var names = request.getList("/api/exercise/exercises/" + exercise.getId() + "/participations/names", HttpStatus.OK, ParticipationNameExportDTO.class);
        assertThat(names).extracting(ParticipationNameExportDTO::participantIdentifier).containsExactly(team.getShortName());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationByExerciseAndStudentIdForTeam() throws Exception {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);

        var participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var actualParticipation = request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.OK, TextParticipationDTO.class);
        assertThat(actualParticipation.id()).isEqualTo(participation.getId());

        var participations = participationService.findByExerciseAndStudentIdWithSubmissionsAndResults(exercise, student.getId());
        assertThat(participations).hasSize(1);
        assertThat(participations.getFirst().getId()).isEqualTo(participation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationByExerciseAndStudentLoginAnyStateWithEagerResultsForTeam() throws Exception {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);

        var participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var actualParticipation = request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.OK, TextParticipationDTO.class);
        assertThat(actualParticipation.id()).isEqualTo(participation.getId());

        var dbParticipation = participationUtilService.findOneByExerciseAndStudentWithEagerResultsElseThrow(exercise, student);
        assertThat(dbParticipation).isNotNull();
        assertThat(dbParticipation.getId()).isEqualTo(participation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getParticipationByExerciseAndStudentLoginAnyStateForTeam() throws Exception {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);

        var participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var actualParticipation = request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.OK, TextParticipationDTO.class);
        assertThat(actualParticipation.id()).isEqualTo(participation.getId());

        var participations = participationService.findOneByExerciseAndStudentAnyState(exercise, student);
        assertThat(participations).isPresent();
        assertThat(participations.get().getId()).isEqualTo(participation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void deleteAllByTeamId() throws Exception {
        var exercise = createTextExerciseForTeam();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = createTeamForExercise(student, exercise);
        exercise = addTeamToExercise(team, exercise);

        var participation = participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        var actualParticipation = request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.OK, TextParticipationDTO.class);
        assertThat(actualParticipation.id()).isEqualTo(participation.getId());

        participationDeletionService.deleteAllByTeamId(team.getId());

        var participations = participationRepo.findByTeamId(team.getId());
        assertThat(participations).isEmpty();
    }

    private Exercise createTextExerciseForTeam() {
        var now = ZonedDateTime.now();
        var exercise = TextExerciseFactory.generateTextExercise(now.minusDays(2), now.plusDays(2), now.plusDays(4), course);
        exercise.setMode(ExerciseMode.TEAM);
        return exerciseRepository.save(exercise);
    }

    private ProgrammingExercise createProgrammingExerciseForTeam() {
        var now = ZonedDateTime.now();
        var exercise = ProgrammingExerciseFactory.generateProgrammingExercise(now.minusDays(2), now.plusDays(2), course);
        exercise.setMode(ExerciseMode.TEAM);
        var savedExercise = exerciseRepository.save(exercise);
        programmingExerciseBuildConfigRepository.saveForExercise(ProgrammingExerciseFactory.generateGradleBuildConfig(), savedExercise);
        return savedExercise;
    }

    private ModelingExercise createModelingExerciseForTeam() {
        var now = ZonedDateTime.now();
        var exercise = ModelingExerciseFactory.generateModelingExercise(now.minusDays(2), now.plusDays(2), now.plusDays(4), DiagramType.ClassDiagram, course);
        exercise.setMode(ExerciseMode.TEAM);
        return exerciseRepository.save(exercise);
    }

    private Team createTeamForExercise(User student, Exercise exercise) {
        var team = new Team();
        team.setShortName(TEST_PREFIX + "createTeamForExercise");
        team.addStudents(student);
        team.setExercise(exercise);
        return teamRepository.save(team);
    }

    private Exercise addTeamToExercise(Team team, Exercise exercise) {
        var teams = new HashSet<Team>();
        teams.add(team);
        exercise.setTeams(teams);
        return exerciseRepository.save(exercise);
    }

    @ParameterizedTest
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testCheckQuizParticipation(QuizMode quizMode) {
        QuizExercise quizExercise = QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().minusMinutes(10), ZonedDateTime.now().minusMinutes(8), quizMode, course);
        quizExercise.addQuestion(QuizExerciseFactory.createShortAnswerQuestion());
        quizExercise.setDuration(600);
        quizExercise = exerciseRepository.save(quizExercise);

        ShortAnswerQuestion saQuestion = (ShortAnswerQuestion) quizExercise.getQuizQuestions().getFirst();
        List<ShortAnswerSpot> spots = saQuestion.getSpots();
        ShortAnswerSubmittedAnswer submittedAnswer = new ShortAnswerSubmittedAnswer();
        submittedAnswer.setQuizQuestion(saQuestion);

        ShortAnswerSubmittedText text = new ShortAnswerSubmittedText();
        text.setSpot(spots.getFirst());
        text.setText("test");
        submittedAnswer.addSubmittedTexts(text);

        QuizSubmission quizSubmission = new QuizSubmission();
        quizSubmission.addSubmittedAnswers(submittedAnswer);
        quizSubmission.submitted(true);
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);

        var actualParticipation = participationUtilService.findOneByExerciseAndStudentWithEagerResultsElseThrow(quizExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        actualParticipation = participationService.findExerciseParticipationWithLatestSubmissionAndResultElseThrow(actualParticipation.getId());
        var actualResults = participationUtilService.getResultsForParticipation(actualParticipation);

        assertThat(actualResults).hasSize(1);

        var actualSubmission = (QuizSubmission) actualParticipation.getSubmissions().iterator().next();
        assertThat(actualSubmission.isSubmitted()).isTrue();

        // reload submission to avoid lazy loading issues
        actualSubmission = quizSubmissionRepository.findWithEagerSubmittedAnswersById(actualSubmission.getId());
        var actualSubmittedAnswers = actualSubmission.getSubmittedAnswers();
        assertThat(actualSubmittedAnswers).hasSize(1);

        var actualSubmittedAnswer = (ShortAnswerSubmittedAnswer) actualSubmittedAnswers.iterator().next();
        assertThat(actualSubmittedAnswer.getQuizQuestion()).isEqualTo(saQuestion);
        assertThat(actualSubmittedAnswer.getSubmittedTexts().stream().findFirst().isPresent()).isTrue();

        var actualSubmittedAnswerText = actualSubmittedAnswer.getSubmittedTexts().iterator().next();
        assertThat(actualSubmittedAnswerText.getText()).isEqualTo("test");
        assertThat(actualSubmittedAnswerText.isIsCorrect()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenRequestFeedbackForExam_thenFail() throws Exception {

        Exam examWithExerciseGroups = ExamFactory.generateExamWithExerciseGroup(course, false);
        examRepository.save(examWithExerciseGroups);
        var exerciseGroup1 = examWithExerciseGroups.getExerciseGroups().getFirst();
        programmingExercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(exerciseGroup1);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
        course.addExercises(programmingExercise);
        course = courseRepository.save(course);

        var participation = createParticipationWithRepository(programmingExercise);

        var submission = participationUtilService.addSubmission(participation, new ProgrammingSubmission());

        var result = ParticipationFactory.generateResult(true, 100).submission(submission);
        result.setCompletionDate(ZonedDateTime.now());
        result.setExerciseId(programmingExercise.getId());
        resultRepository.save(result);

        request.putAndExpectError("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "feedbackRequest.notAvailableInExam");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenFeedbackRequestedAndRateLimitExceeded_thenFail() throws Exception {
        var course = programmingExercise.getCourseViaExerciseGroupOrCourseMember();
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setFormativeFeedbackEnabled(true);
        course.setAthenaConfig(athenaConfig);
        courseUtilService.saveWithConfigurations(course);

        programmingExercise.setDueDate(ZonedDateTime.now().plusDays(100));
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);

        var participation = createParticipationWithRepository(programmingExercise);

        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateProgrammingSubmission(true));

        var result = ParticipationFactory.generateResult(true, 100).submission(submission);
        result.setCompletionDate(ZonedDateTime.now());
        result.setExerciseId(programmingExercise.getId());
        resultRepository.save(result);

        // generate 20 athena results
        for (int i = 0; i < 20; i++) {
            var athenaResult = ParticipationFactory.generateResult(false, 100).submission(submission);
            athenaResult.setCompletionDate(ZonedDateTime.now());
            athenaResult.setAssessmentType(AssessmentType.AUTOMATIC_ATHENA);
            athenaResult.setExerciseId(programmingExercise.getId());
            submission.addResult(athenaResult);
            resultRepository.save(athenaResult);
        }
        submissionRepository.save(submission);

        request.putAndExpectError("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "maxAthenaResultsReached");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenTextFeedbackRequestedAndNoSubmission_thenFail() throws Exception {
        var textParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(textParticipation);

        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + textParticipation.getId() + "/request-feedback", null,
                StudentParticipation.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenTextFeedbackRequestedAndNoSubmittedSubmission_thenFail() throws Exception {
        var textParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(textParticipation);

        TextSubmission submission = new TextSubmission();
        submission.setParticipation(textParticipation);
        submissionRepository.save(submission);

        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + textParticipation.getId() + "/request-feedback", null,
                StudentParticipation.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenTextFeedbackRequestedAndSubmissionEmpty_thenFail() throws Exception {
        var textParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(textParticipation);

        TextSubmission submission = new TextSubmission();
        submission.setParticipation(textParticipation);

        submission.setText("");
        submission.setSubmitted(true);
        submissionRepository.save(submission);

        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + textParticipation.getId() + "/request-feedback", null,
                StudentParticipation.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenModelingFeedbackRequestedAndSubmissionEmpty_thenFail() throws Exception {
        var modelingParticipation = ParticipationFactory.generateStudentParticipation(InitializationState.INACTIVE, modelingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(modelingParticipation);

        ModelingSubmission submission = new ModelingSubmission();
        submission.setParticipation(modelingParticipation);

        submission.setModel("");
        submission.setSubmitted(true);
        submissionRepository.save(submission);

        request.putWithResponseBody("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/" + modelingParticipation.getId() + "/request-feedback", null,
                StudentParticipation.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenTextFeedbackRequestedAfterDueDateWithPracticeParticipation_thenSucceed() throws Exception {
        setupAthenaForExercise(textExercise);
        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(textExercise);

        var practiceParticipation = participationRepo
                .save(ParticipationFactory.generatePracticeStudentParticipation(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1")));
        var submission = ParticipationFactory.generateTextSubmission("some practice text", Language.ENGLISH, true);
        submission.setParticipation(practiceParticipation);
        submissionRepository.save(submission);
        participationUtilService.addResultToSubmission(AssessmentType.MANUAL, ZonedDateTime.now(), submission);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text");

        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + practiceParticipation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenModelingFeedbackRequestedAfterDueDateWithPracticeParticipation_thenSucceed() throws Exception {
        setupAthenaForExercise(modelingExercise);
        modelingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(modelingExercise);

        var practiceParticipation = participationRepo
                .save(ParticipationFactory.generatePracticeStudentParticipation(modelingExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1")));
        var submission = ParticipationFactory.generateModelingSubmission("some practice model", true);
        submission.setParticipation(practiceParticipation);
        submissionRepository.save(submission);
        participationUtilService.addResultToSubmission(AssessmentType.MANUAL, ZonedDateTime.now(), submission);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling");

        request.putWithResponseBody("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/" + practiceParticipation.getId() + "/request-feedback", null,
                StudentParticipationDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenFeedbackRequestedAfterDueDateOnGradedParticipation_thenFail() throws Exception {
        var course = textExercise.getCourseViaExerciseGroupOrCourseMember();
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setFormativeFeedbackEnabled(true);
        course.setAthenaConfig(athenaConfig);
        courseUtilService.saveWithConfigurations(course);

        textExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseRepository.save(textExercise);

        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(participation);

        var submission = ParticipationFactory.generateTextSubmission("some text", Language.ENGLISH, true);
        submission.setParticipation(participation);
        submissionRepository.save(submission);

        request.putAndExpectError("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "dueDateOver.feedbackRequestAfterDueDate");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenFeedbackRequestedForOtherStudentsParticipation_thenFail() throws Exception {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        participationRepo.save(participation);

        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenFeedbackRequestedForParticipationNotBelongingToExercise_thenFail() throws Exception {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(participation);

        request.putAndExpectError("/api/exercise/exercises/" + modelingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "participationExerciseMismatch");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenFeedbackRequestedForNonExistentParticipation_thenFail() throws Exception {
        request.putWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + 999999L + "/request-feedback", null, StudentParticipation.class,
                HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenFeedbackRequestedForQuizExercise_thenFail() throws Exception {
        var quizExercise = QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1), QuizMode.INDIVIDUAL, course);
        quizExercise = exerciseRepository.save(quizExercise);

        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, quizExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(participation);

        request.putAndExpectError("/api/exercise/exercises/" + quizExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "feedbackRequest.unsupportedExerciseType");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void whenFeedbackRequestedForFileUploadExercise_thenFail() throws Exception {
        List<FileUploadExercise> fileUploadExercises = fileUploadExerciseUtilService.createEnrolledFileUploadExercisesWithCourse(TEST_PREFIX);
        FileUploadExercise fileUploadExercise = exerciseRepository.save(fileUploadExercises.getFirst());

        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, fileUploadExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participationRepo.save(participation);

        request.putAndExpectError("/api/exercise/exercises/" + fileUploadExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "feedbackRequest.unsupportedExerciseType");
    }

    private void setupAthenaForExercise(Exercise exercise) {
        var exerciseCourse = exercise.getCourseViaExerciseGroupOrCourseMember();
        var exerciseAthenaConfig = new CourseAthenaConfig();
        exerciseAthenaConfig.setCourse(exerciseCourse);
        exerciseAthenaConfig.setFormativeFeedbackEnabled(true);
        exerciseCourse.setAthenaConfig(exerciseAthenaConfig);
        courseUtilService.saveWithConfigurations(exerciseCourse);
    }

    /**
     * The exercise has to be part of the student exam of the requesting user.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInExamTextExerciseNotPartOfOwnStudentExamForbidden() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(examTextExercise.getExam());

        // no student exam at all
        request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);

        // a student exam that does not contain the exercise
        examUtilService.addStudentExamWithUser(examTextExercise.getExam(), TEST_PREFIX + "student1");
        request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    /**
     * A student exam that was already handed in cannot be used to start a participation.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInExamTextExerciseAfterStudentExamSubmittedForbidden() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(examTextExercise.getExam());
        StudentExam studentExam = addExerciseToOwnStudentExam(examTextExercise, TEST_PREFIX + "student1");
        studentExam.setSubmitted(true);
        studentExam.setSubmissionDate(ZonedDateTime.now().minusMinutes(5));
        studentExamRepository.save(studentExam);

        request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    /**
     * An instructor conducts an exam test run with a student exam of their own that is marked as test run. Without it the instructor is treated like any other user.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void participateInExamTextExerciseAsInstructorOnlyWithOwnTestRun() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(examTextExercise.getExam());
        String url = "/api/exercise/exercises/" + examTextExercise.getId() + "/participations";

        // no test run yet
        request.postWithResponseBody(url, null, StudentParticipation.class, HttpStatus.FORBIDDEN);

        StudentExam testRun = ExamFactory.generateExamTestRun(examTextExercise.getExam());
        testRun.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        testRun.addExercise(examTextExercise);
        studentExamRepository.save(testRun);

        StudentParticipationDTO participation = request.postWithResponseBody(url, null, StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(participation.student().getId()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId());
    }

    /**
     * A test run belongs to the instructor who created it: a test run of another instructor does not open the exercise for anybody else.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInExamTextExerciseWithTestRunOfAnotherUserForbidden() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        examTextExercise.getExam().setStartDate(ZonedDateTime.now().minusHours(2));
        examTextExercise.getExam().setEndDate(ZonedDateTime.now().plusHours(1));
        examTestRepository.save(examTextExercise.getExam());
        StudentExam testRun = ExamFactory.generateExamTestRun(examTextExercise.getExam());
        testRun.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        testRun.addExercise(examTextExercise);
        studentExamRepository.save(testRun);

        request.postWithResponseBody("/api/exercise/exercises/" + examTextExercise.getId() + "/participations", null, StudentParticipation.class, HttpStatus.FORBIDDEN);
    }

    /**
     * A test exam can be attempted several times: only the attempt that was not handed in yet can be used to start a participation.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInPracticeExamTextExerciseOnlyWithAnAttemptThatWasNotHandedIn() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        Exam practiceExam = examTextExercise.getExam();
        practiceExam.setExamMode(ExamMode.PRACTICE);
        practiceExam.setStartDate(ZonedDateTime.now().minusHours(2));
        practiceExam.setEndDate(ZonedDateTime.now().plusHours(1));
        practiceExam.setWorkingTime(60 * 60);
        examTestRepository.save(practiceExam);
        String url = "/api/exercise/exercises/" + examTextExercise.getId() + "/participations";

        StudentExam firstAttempt = examUtilService.addStudentExamForPracticeExam(practiceExam, TEST_PREFIX + "student1");
        firstAttempt.setExercises(new ArrayList<>(List.of(examTextExercise)));
        firstAttempt.setStartedAndStartDate(ZonedDateTime.now().minusHours(1));
        firstAttempt.setSubmitted(true);
        firstAttempt.setSubmissionDate(ZonedDateTime.now().minusMinutes(30));
        studentExamRepository.save(firstAttempt);

        // the only attempt was handed in already
        request.postWithResponseBody(url, null, StudentParticipation.class, HttpStatus.FORBIDDEN);

        StudentExam secondAttempt = examUtilService.addStudentExamForPracticeExam(practiceExam, TEST_PREFIX + "student1");
        secondAttempt.setExercises(new ArrayList<>(List.of(examTextExercise)));
        secondAttempt.setStartedAndStartDate(ZonedDateTime.now().minusMinutes(5));
        studentExamRepository.save(secondAttempt);

        StudentParticipationDTO participation = request.postWithResponseBody(url, null, StudentParticipationDTO.class, HttpStatus.CREATED);
        assertThat(participation.student().getId()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testStartParticipationForExamProgrammingExerciseAsTutorNotAllowed() throws Exception {
        Exam exam = ExamFactory.generateExamWithExerciseGroup(course, false);
        exam = examRepository.save(exam);
        ExerciseGroup exerciseGroup = exam.getExerciseGroups().getFirst();
        ProgrammingExercise examExercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(exerciseGroup);
        examExercise = exerciseRepository.save(examExercise);

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/exercise/exercises/" + examExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN, null);
        assertThat(response.getContentAsString()).contains("Assignment repositories are not allowed for exam exercises. Please use the Test Run feature instead");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInProgrammingExercise_repositoryContainsTooLargeFiles_internalServerError() throws Exception {
        prepareMocksForProgrammingExercise();
        doThrow(new VersionControlException("copy failed", new LargeObjectException())).when(uriService).getRepositorySlugFromRepositoryUri(any());

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null,
                HttpStatus.INTERNAL_SERVER_ERROR, null);

        assertThat(response.getContentAsString()).contains("repository contains files that are too large");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInProgrammingExercise_versionControlFails_internalServerError() throws Exception {
        prepareMocksForProgrammingExercise();
        doThrow(new VersionControlException("copy failed")).when(uriService).getRepositorySlugFromRepositoryUri(any());

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null,
                HttpStatus.INTERNAL_SERVER_ERROR, null);

        assertThat(response.getContentAsString()).contains("the exercise repositories are not accessible");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInProgrammingExercise_unexpectedFailure_internalServerError() throws Exception {
        prepareMocksForProgrammingExercise();
        doThrow(new IllegalStateException("unexpected")).when(uriService).getRepositorySlugFromRepositoryUri(any());

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", null,
                HttpStatus.INTERNAL_SERVER_ERROR, null);

        assertThat(response.getContentAsString()).contains("Failed to start exercise participation.");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void participateInFileUploadExercise_dueDatePassed_forbiddenWithoutPracticeMode() throws Exception {
        List<FileUploadExercise> fileUploadExercises = fileUploadExerciseUtilService.createEnrolledFileUploadExercisesWithCourse(TEST_PREFIX);
        FileUploadExercise fileUploadExercise = fileUploadExercises.getFirst();
        fileUploadExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        fileUploadExercise = exerciseRepository.save(fileUploadExercise);

        // file upload exercises have no practice mode, so the error key differs from the one of the other exercise types
        request.postAndExpectError("/api/exercise/exercises/" + fileUploadExercise.getId() + "/participations", null, HttpStatus.FORBIDDEN, "dueDateOver.noParticipationPossible");
    }

    /**
     * Creates a programming participation of the student with an own repository, in the given state and mode.
     */
    private ProgrammingExerciseStudentParticipation createStudentParticipation(ProgrammingExercise exercise, InitializationState state, boolean practiceMode) throws Exception {
        var participation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(state, exercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation.setPracticeMode(practiceMode);
        RepositoryExportTestUtil.seedStudentRepositoryForParticipation(localVCLocalCITestService, participation);
        return participationRepo.save(participation);
    }

    private InitializationState initializationStateOf(Long participationId) {
        return participationRepo.findByIdElseThrow(participationId).getInitializationState();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumePracticeParticipation_finishesTheGradedParticipation() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
        var graded = participationRepo.save(ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1")));
        var practice = createStudentParticipation(programmingExercise, InitializationState.INACTIVE, true);

        var resumed = request.putWithResponseBody(
                "/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + practice.getId() + "/resume-programming-participation", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(resumed.id()).isEqualTo(practice.getId());
        assertThat(resumed.testRun()).isTrue();
        assertThat(initializationStateOf(practice.getId())).isEqualTo(InitializationState.INITIALIZED);
        assertThat(initializationStateOf(graded.getId())).as("the graded participation is finished once the practice participation is active")
                .isEqualTo(InitializationState.FINISHED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumePracticeParticipation_deactivatesTheGradedParticipationWhenThePracticeParticipationWasNotInactive() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
        var graded = participationRepo.save(ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1")));
        var practice = createStudentParticipation(programmingExercise, InitializationState.FINISHED, true);

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + practice.getId() + "/resume-programming-participation", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(initializationStateOf(practice.getId())).isEqualTo(InitializationState.INITIALIZED);
        assertThat(initializationStateOf(graded.getId())).isEqualTo(InitializationState.INACTIVE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumeGradedParticipation_finishesThePracticeParticipation() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().plusDays(1));
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
        var graded = createStudentParticipation(programmingExercise, InitializationState.INACTIVE, false);
        var practice = participationRepo.save(ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1")));
        practice.setPracticeMode(true);
        practice = participationRepo.save(practice);

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + graded.getId() + "/resume-programming-participation", null,
                StudentParticipationDTO.class, HttpStatus.OK);

        assertThat(initializationStateOf(graded.getId())).isEqualTo(InitializationState.INITIALIZED);
        assertThat(initializationStateOf(practice.getId())).isEqualTo(InitializationState.FINISHED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void resumePracticeParticipation_beforeTheDueDate_forbidden() throws Exception {
        programmingExercise.setDueDate(ZonedDateTime.now().plusDays(1));
        programmingExercise = exerciseRepository.save(programmingExercise);
        var practice = createStudentParticipation(programmingExercise, InitializationState.INACTIVE, true);

        request.putWithResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + practice.getId() + "/resume-programming-participation", null,
                StudentParticipationDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestFeedback_programmingExercisesDisabled_serviceUnavailable() throws Exception {
        setupAthenaForExercise(programmingExercise);
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exerciseRepository.save(programmingExercise);
        var participation = participationRepo.save(ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise,
                userUtilService.getUserByLogin(TEST_PREFIX + "student1")));

        featureToggleService.disableFeature(Feature.ProgrammingExercises);
        try {
            request.putAndExpectError("/api/exercise/exercises/" + programmingExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                    HttpStatus.SERVICE_UNAVAILABLE, "feedbackRequest.programmingExercisesDisabled");
        }
        finally {
            featureToggleService.enableFeature(Feature.ProgrammingExercises);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void requestFeedback_withoutSubmission_badRequest() throws Exception {
        setupAthenaForExercise(textExercise);
        var participation = participationRepo
                .save(ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1")));

        request.putAndExpectError("/api/exercise/exercises/" + textExercise.getId() + "/participations/" + participation.getId() + "/request-feedback", null,
                HttpStatus.BAD_REQUEST, "noSubmissionExists");
    }

    @Nested
    @Isolated
    class ParticipationIntegrationIsolatedTest {

        @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        @EnumSource(QuizMode.class)
        void getParticipation_quizExerciseStartedAndSubmissionAllowed(QuizMode quizMode) throws Exception {
            var quizEx = QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().minusMinutes(1), ZonedDateTime.now().plusMinutes(5), quizMode, course).duration(360);
            quizEx = exerciseRepository.save(quizEx);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizEx.getId() + "/start-participation", null, StudentParticipation.class, HttpStatus.OK);

            if (quizMode != QuizMode.SYNCHRONIZED) {
                var batch = quizBatchService.save(QuizExerciseFactory.generateQuizBatch(quizEx, ZonedDateTime.now().minusSeconds(10)));
                request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizEx.getId() + "/join", new QuizBatchJoinDTO(batch.getPassword()), QuizBatch.class, HttpStatus.OK);
            }
            var participation = request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizEx.getId() + "/start-participation", null, StudentParticipation.class,
                    HttpStatus.OK);
            assertThat(participation.getExercise()).as("Participation contains exercise").isEqualTo(quizEx);
            var participationFromServer = participationUtilService.findOneByExerciseAndStudentWithEagerResultsElseThrow(quizEx,
                    userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
            assertThat(participationUtilService.getResultsForParticipation(participation)).as("No result was added to the participation").hasSize(0);
            assertThat(participationFromServer.getInitializationState()).as("Participation was initialized").isEqualTo(InitializationState.INITIALIZED);
        }
    }

    @ParameterizedTest
    @CsvSource({ "tutor1,false", "tutor1,true", "editor1,false", "editor1,true" })
    void anonymousParticipationLists(String staffLogin, boolean teamMode) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + staffLogin);
        var participation = createParticipationForAnonymityTest(teamMode);
        String url = "/api/exercise/exercises/" + participation.getExercise().getId() + "/participations/";
        var search = new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "participationId", "", "All");
        var management = request.getList(url + "page", HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(management).hasSize(1);
        assertThat(management.getFirst().participationId()).isEqualTo(participation.getId());
        assertThat(management.getFirst())
                .extracting("participantName", "participantIdentifier", "studentId", "studentLogin", "teamId", "teamStudents", "repositoryUri", "buildPlanId").containsOnlyNulls();
        assertThat(management.getFirst().submissionCount()).isEqualTo(1);
        assertThat(management.getFirst().submissionId()).isNotNull();
        assertThat(participationRepo.findByIdWithEagerTeamStudentsElseThrow(participation.getId()).getParticipant()).as("masking never removes the stored participant").isNotNull();
    }

    @ParameterizedTest
    @CsvSource({ "page,student1,id", "page,'',participantName", "page,'',participantIdentifier", "page,'',buildPlanId" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void anonymousParticipationListsRejectIdentityQueries(String endpoint, String searchTerm, String sortedColumn) throws Exception {
        var participation = createParticipationForAnonymityTest(false);
        var search = new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, sortedColumn, searchTerm, "All");
        request.getList("/api/exercise/exercises/" + participation.getExercise().getId() + "/participations/" + endpoint, HttpStatus.FORBIDDEN, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(search));
    }

    @ParameterizedTest
    @CsvSource({ "tutor1,false", "tutor1,true", "editor1,false", "editor1,true" })
    void anonymousParticipationDirectLookup(String staffLogin, boolean teamMode) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + staffLogin);
        var participation = createParticipationForAnonymityTest(teamMode);
        for (String suffix : List.of("", "/with-latest-result")) {
            var dto = request.get("/api/exercise/participations/" + participation.getId() + suffix, HttpStatus.OK, StudentParticipationDTO.class);
            assertThat(dto.id()).isEqualTo(participation.getId());
            assertThat(dto).extracting("participantName", "participantIdentifier", "student", "team", "repositoryUri", "buildPlanId", "branch").containsOnlyNulls();
            if (!suffix.isEmpty()) {
                assertThat(dto.submissions()).hasSize(1);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "student1", "instructor1" })
    void anonymousParticipationKeepsOwnerAndInstructorDetails(String login) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + login);
        var participation = createParticipationForAnonymityTest(false);
        var dto = request.get("/api/exercise/participations/" + participation.getId(), HttpStatus.OK, StudentParticipationDTO.class);
        assertThat(dto.participantIdentifier()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(dto.student()).isNotNull();
        assertThat(dto.repositoryUri()).isEqualTo(participation.getRepositoryUri());
        assertThat(dto.buildPlanId()).isEqualTo(participation.getBuildPlanId());
    }

    @ParameterizedTest
    @ValueSource(strings = { "tutor1", "editor1" })
    void anonymousParticipationUpdate(String login) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + login);
        var participation = createParticipationForAnonymityTest(false);
        var update = new ParticipationUpdateDTO(participation.getId(), programmingExercise.getId(), null);
        var response = request.putWithoutResponseBody("/api/exercise/exercises/" + programmingExercise.getId() + "/participations", update, HttpStatus.OK);
        var dto = JsonObjectMapper.get().readValue(response.getContentAsString(), StudentParticipationDTO.class);
        assertThat(dto).extracting("participantName", "participantIdentifier", "student", "team", "repositoryUri", "buildPlanId", "branch").containsOnlyNulls();
        assertThat(response.getHeader("X-artemisApp-params")).isEqualTo(participation.getId().toString());
    }

    @ParameterizedTest
    @CsvSource({ "AUTOMATIC,-1,false", "AUTOMATIC,1,false", "SEMI_AUTOMATIC,1,false", "SEMI_AUTOMATIC,-1,true", "MANUAL,-1,true", "SEMI_AUTOMATIC,0,false" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void programmingSupportVisibilityFollowsAssessmentAndDeadline(AssessmentType assessmentType, int dueDateOffset, boolean anonymous) throws Exception {
        var participation = createParticipationForAnonymityTest(false);
        var exercise = participation.getProgrammingExercise();
        exercise.setAssessmentType(assessmentType);
        exercise.setDueDate(dueDateOffset == 0 ? null : ZonedDateTime.now().plusDays(dueDateOffset));
        exerciseRepository.save(exercise);
        String url = "/api/exercise/exercises/" + exercise.getId() + "/participations/";
        var search = new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "participationId", "", "All");
        var page = request.getList(url + "page", HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(page).hasSize(1);
        assertThat(page.getFirst().repositoryUri()).isEqualTo(anonymous ? null : participation.getRepositoryUri());
        assertThat(page.getFirst().participantIdentifier()).isEqualTo(anonymous ? null : participation.getParticipantIdentifier());
        var direct = request.get("/api/exercise/participations/" + participation.getId(), HttpStatus.OK, StudentParticipationDTO.class);
        assertThat(direct.repositoryUri()).isEqualTo(anonymous ? null : participation.getRepositoryUri());
        var identitySearch = new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "participantName", TEST_PREFIX + "student1", "All");
        request.getList(url + "page", anonymous ? HttpStatus.FORBIDDEN : HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(identitySearch));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void courseQuizParticipantsAreVisibleToTutors() throws Exception {
        final Course course = quizExerciseUtilService.addEnrolledCourseWithOneQuizExercise("Quiz", TEST_PREFIX);
        final QuizExercise quiz = (QuizExercise) course.getExercises().stream().findFirst().orElseThrow();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var participation = participationRepo.save(ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, quiz, student));
        String url = "/api/exercise/exercises/" + quiz.getId() + "/participations/";

        var search = new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "participantName", student.getLogin(), "All");
        var page = request.getList(url + "page", HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));

        assertThat(page).hasSize(1);
        assertThat(page.getFirst().participationId()).isEqualTo(participation.getId());
        assertThat(page.getFirst().participantName()).isEqualTo(student.getName());
        assertThat(page.getFirst().participantIdentifier()).isEqualTo(student.getLogin());
        var direct = request.get("/api/exercise/participations/" + participation.getId(), HttpStatus.OK, StudentParticipationDTO.class);
        assertThat(direct.participantName()).isEqualTo(student.getName());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void examQuizParticipantsStayAnonymousForTutors() throws Exception {
        final QuizExercise quiz = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(3), ZonedDateTime.now().minusHours(2));
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var participation = participationRepo.save(ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, quiz, student));

        var direct = request.get("/api/exercise/participations/" + participation.getId(), HttpStatus.OK, StudentParticipationDTO.class);
        assertThat(direct).extracting("participantName", "participantIdentifier", "student", "team").containsOnlyNulls();
    }

    private ProgrammingExerciseStudentParticipation createParticipationForAnonymityTest(boolean teamMode) {
        ProgrammingExerciseStudentParticipation participation;
        if (teamMode) {
            var exercise = createProgrammingExerciseForTeam();
            var team = createTeamForExercise(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), exercise);
            participation = participationUtilService.addTeamParticipationForProgrammingExercise(exercise, team);
        }
        else {
            participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        }
        var exercise = participation.getProgrammingExercise();
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        exerciseRepository.save(exercise);
        participationUtilService.addSubmission(participation, new ProgrammingSubmission());
        assertThat(participation.getRepositoryUri()).isNotBlank();
        return participation;
    }

    // --------------------------------------------------
    // Paginated participation endpoint tests
    // --------------------------------------------------

    @Nested
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    class PaginatedParticipationEndpoints {

        private String managementUrl;

        @BeforeEach
        void setupParticipations() {
            managementUrl = "/api/exercise/exercises/" + textExercise.getId() + "/participations/page";
        }

        private PagedSearchDTO buildParticipationSearch(String searchTerm, String filterProp, String sortedColumn, SortingOrder order) {
            return new PagedSearchDTO(0, 50, order, sortedColumn, searchTerm, filterProp);
        }

        @Test
        void getParticipationsPage_combinesCategoriesAndKeepsAlternativesWithinCategory() throws Exception {
            var manualSuccess = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var automaticSuccess = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var manualFailure = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student3");
            var practice = participationUtilService.createAndSavePracticeParticipationForExercise(textExercise, TEST_PREFIX + "student4");
            for (var participation : List.of(manualSuccess, automaticSuccess, manualFailure, practice)) {
                var result = participationUtilService.createSubmissionAndResult(participation, participation == manualFailure ? 30 : 100, true);
                result.setSuccessful(participation != manualFailure);
                result.setAssessmentType(participation == automaticSuccess ? AssessmentType.AUTOMATIC : AssessmentType.MANUAL);
                resultRepository.save(result);
            }

            var search = buildParticipationSearch("", "Successful, Manual,Manual,NoPracticeMode", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(manualSuccess.getId());

            search = buildParticipationSearch("", "Successful,Unsuccessful,Manual,NoPracticeMode", "id", SortingOrder.ASCENDING);
            results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(manualSuccess.getId(), manualFailure.getId());

            search = new PagedSearchDTO(0, 1, SortingOrder.ASCENDING, "id", "", "Successful,Unsuccessful,Manual,Automatic,NoPracticeMode");
            var page = request.performMvcRequest(MockMvcRequestBuilders.get(managementUrl).params(searchMappingWithScoreRange(search, 50, 100))).andExpect(status().isOk())
                    .andReturn();
            assertThat(page.getResponse().getHeader("X-Total-Count")).isEqualTo("2");
            results = request.getObjectMapper().readValue(page.getResponse().getContentAsString(),
                    request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, ParticipationManagementDTO.class));
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(manualSuccess.getId());
        }

        @Test
        void getParticipationsPage_rejectsUnknownFilterInCombination() throws Exception {
            var search = buildParticipationSearch("", "Successful, Unknown", "id", SortingOrder.ASCENDING);
            request.performMvcRequest(MockMvcRequestBuilders.get(managementUrl).params(pageableSearchUtilService.searchMapping(search))).andExpect(status().isBadRequest());
        }

        @Test
        void getParticipationsPage_filterSuccessful() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var r1 = participationUtilService.createSubmissionAndResult(p1, 100, true);
            r1.setSuccessful(true);
            r1.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var r2 = participationUtilService.createSubmissionAndResult(p2, 30, true);
            r2.setSuccessful(false);
            r2.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r2);

            var search = buildParticipationSearch("", "Successful", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student1");
        }

        @Test
        void getParticipationsPage_filterUnsuccessful() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var r1 = participationUtilService.createSubmissionAndResult(p1, 100, true);
            r1.setSuccessful(true);
            r1.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var r2 = participationUtilService.createSubmissionAndResult(p2, 30, true);
            r2.setSuccessful(false);
            r2.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r2);

            var search = buildParticipationSearch("", "Unsuccessful", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student2");
        }

        @Test
        void getParticipationsPage_filterManualAssessment() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var r1 = participationUtilService.createSubmissionAndResult(p1, 80, true);
            r1.setAssessmentType(AssessmentType.MANUAL);
            resultRepository.save(r1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var r2 = participationUtilService.createSubmissionAndResult(p2, 50, true);
            r2.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r2);

            var search = buildParticipationSearch("", "Manual", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student1");

            r1.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
            resultRepository.save(r1);
            var manualResults = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(manualResults).isEmpty();
            var semiAutomaticSearch = buildParticipationSearch("", "SemiAutomatic", "id", SortingOrder.ASCENDING);
            var semiAutomaticResults = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class,
                    pageableSearchUtilService.searchMapping(semiAutomaticSearch));
            assertThat(semiAutomaticResults).extracting(ParticipationManagementDTO::participationId).containsExactly(p1.getId());
        }

        @Test
        void getParticipationsPage_filterSemiAutomaticModelingAssessment() throws Exception {
            var participation = participationUtilService.createAndSaveParticipationForExercise(modelingExercise, TEST_PREFIX + "student1");
            var result = participationUtilService.createSubmissionAndResult(participation, 80, true);
            result.addFeedback(new Feedback().type(FeedbackType.AUTOMATIC).credits(1.0));
            result.determineAssessmentType();
            assertThat(result.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
            resultRepository.save(result);

            var url = "/api/exercise/exercises/" + modelingExercise.getId() + "/participations/page";
            var search = buildParticipationSearch("", "SemiAutomatic", "id", SortingOrder.ASCENDING);
            var results = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(participation.getId());
            assertThat(results.getFirst().assessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
            for (var filter : List.of("Manual", "Automatic")) {
                var exclusiveSearch = buildParticipationSearch("", filter, "id", SortingOrder.ASCENDING);
                var excluded = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(exclusiveSearch));
                assertThat(excluded).isEmpty();
            }
        }

        @Test
        void getParticipationsPage_filterAutomatic() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var r1 = participationUtilService.createSubmissionAndResult(p1, 80, true);
            r1.setAssessmentType(AssessmentType.MANUAL);
            resultRepository.save(r1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var r2 = participationUtilService.createSubmissionAndResult(p2, 50, true);
            r2.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r2);

            var search = buildParticipationSearch("", "Automatic", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student2");
        }

        @Test
        void getParticipationsPage_intersectsGradedManualAndLockedProgrammingFilters() throws Exception {
            var lockedManual = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
            var ungradedManual = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student2");
            var lockedAutomatic = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student3");
            var completedManual = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student4");
            Result lockedManualResult = null;
            for (var participation : List.of(lockedManual, ungradedManual, lockedAutomatic, completedManual)) {
                var result = participationUtilService.createSubmissionAndResult(participation, 80, participation != ungradedManual);
                result.setAssessmentType(participation == lockedAutomatic ? AssessmentType.AUTOMATIC : AssessmentType.MANUAL);
                if (participation != completedManual) {
                    result.setCompletionDate(null);
                    result.setAssessor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
                }
                result = resultRepository.save(result);
                if (participation == lockedManual) {
                    lockedManualResult = result;
                }
            }
            var url = "/api/exercise/exercises/" + programmingExercise.getId() + "/participations/page";
            var gradedSearch = buildParticipationSearch("", "Graded", "id", SortingOrder.ASCENDING);
            var graded = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(gradedSearch));
            assertThat(graded).extracting(ParticipationManagementDTO::participationId).containsExactlyInAnyOrder(lockedManual.getId(), lockedAutomatic.getId(),
                    completedManual.getId());
            for (var filter : List.of("Manual,Locked,Graded", "Manual,Locked,NoPracticeMode,Graded")) {
                var search = buildParticipationSearch("", filter, "id", SortingOrder.ASCENDING);
                var results = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
                assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(lockedManual.getId());
            }
            assertThat(lockedManualResult).isNotNull();
            lockedManualResult.setRated(false);
            resultRepository.save(lockedManualResult);
            var search = buildParticipationSearch("", "Manual,Locked,Graded", "id", SortingOrder.ASCENDING);
            var empty = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(empty).isEmpty();
        }

        @Test
        void getParticipationsPage_filterLocked() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var r1 = participationUtilService.createSubmissionAndResult(p1, 80, true);
            r1.setCompletionDate(null);
            r1.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var r2 = participationUtilService.createSubmissionAndResult(p2, 50, true);
            r2.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r2);

            var search = buildParticipationSearch("", "Locked", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student1");
        }

        @Test
        void getParticipationsPage_scoreRangeFilter() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var r1 = participationUtilService.createSubmissionAndResult(p1, 80, true);
            r1.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var r2 = participationUtilService.createSubmissionAndResult(p2, 30, true);
            r2.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r2);

            var search = new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All");
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, searchMappingWithScoreRange(search, 50, 100));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student1");
        }

        private StudentParticipation createParticipationWithLatestUntypedResult() {
            var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var automatic = participationUtilService.createSubmissionAndResult(participation, 50, true);
            automatic.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(automatic);
            participationUtilService.addResultToSubmission(null, ZonedDateTime.now(), automatic.getSubmission(), true, true, 80);
            participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, ZonedDateTime.now(), automatic.getSubmission(), true, true, 100);
            return participation;
        }

        @ParameterizedTest
        @CsvSource({ "50,60,0", "80,90,1", "90,100,0" })
        void getParticipationsPage_scoreRangeUsesLatestUntypedResult(int lower, int upper, int expectedCount) throws Exception {
            var participation = createParticipationWithLatestUntypedResult();
            var search = new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All");

            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, searchMappingWithScoreRange(search, lower, upper));

            assertThat(results).hasSize(expectedCount).allSatisfy(row -> {
                assertThat(row.participationId()).isEqualTo(participation.getId());
                assertThat(row.score()).isEqualTo(80D);
            });
        }

        @ParameterizedTest
        @EnumSource(SortingOrder.class)
        void getParticipationsPage_scoreSortUsesLatestUntypedResult(SortingOrder order) throws Exception {
            var participation = createParticipationWithLatestUntypedResult();
            var other = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var result = participationUtilService.createSubmissionAndResult(other, 70, true);
            result.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(result);
            var search = buildParticipationSearch("", "All", "score", order);

            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));

            var expectedIds = order == SortingOrder.ASCENDING ? List.of(other.getId(), participation.getId()) : List.of(participation.getId(), other.getId());
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactlyElementsOf(expectedIds);
        }

        @Test
        void getParticipationsPage_sortByParticipantNameAsc() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");

            var search = buildParticipationSearch("", "All", "participantIdentifier", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(2);
            assertThat(results.get(0).participationId()).isEqualTo(p1.getId());
            assertThat(results.get(1).participationId()).isEqualTo(p2.getId());
        }

        @Test
        void getParticipationsPage_sortByParticipantNameDesc() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");

            var search = buildParticipationSearch("", "All", "participantIdentifier", SortingOrder.DESCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(2);
            assertThat(results.get(0).participationId()).isEqualTo(p2.getId());
            assertThat(results.get(1).participationId()).isEqualTo(p1.getId());
        }

        @Test
        void getParticipationsPage_sortByScore() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var r1 = participationUtilService.createSubmissionAndResult(p1, 30, true);
            r1.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var r2 = participationUtilService.createSubmissionAndResult(p2, 90, true);
            r2.setAssessmentType(AssessmentType.AUTOMATIC);
            resultRepository.save(r2);

            var search = buildParticipationSearch("", "All", "score", SortingOrder.DESCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(2);
            assertThat(results.get(0).participationId()).isEqualTo(p2.getId());
            assertThat(results.get(1).participationId()).isEqualTo(p1.getId());
        }

        @Test
        void getParticipationsPage_noFilter() throws Exception {
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");

            var search = buildParticipationSearch("", "All", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(2);
        }

        @Test
        void getParticipationsPage_searchByStudentLogin() throws Exception {
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");

            var search = buildParticipationSearch("student2", "All", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student2");
        }

        @Test
        void getParticipationsPage_filterNoSubmissions() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            participationUtilService.createSubmissionAndResult(p1, 50, true);

            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");

            var opened = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student3");
            var initial = new TextSubmission();
            initial.setSubmitted(false);
            participationUtilService.addSubmission(opened, initial);

            var search = buildParticipationSearch("", "NoSubmissions", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(2);
            assertThat(results).extracting(ParticipationManagementDTO::participationId).contains(opened.getId());
            assertThat(results).extracting(ParticipationManagementDTO::participantIdentifier).anyMatch(login -> login.contains("student2"));

            var validSearch = buildParticipationSearch("", "ValidSubmissions", "id", SortingOrder.ASCENDING);
            var validResults = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(validSearch));
            assertThat(validResults).extracting(ParticipationManagementDTO::participationId).containsExactly(p1.getId());
        }

        @Test
        void getParticipationsPage_validProgrammingSubmissionsExcludeFailedAndPendingBuilds() throws Exception {
            var exercise = programmingExercise;
            var valid = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student1");
            var failed = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student2");
            var pending = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student3");
            participationUtilService.createSubmissionAndResult(valid, 80, true);
            var failedResult = participationUtilService.createSubmissionAndResult(failed, 0, true);
            var failedSubmission = (ProgrammingSubmission) failedResult.getSubmission();
            failedSubmission.setBuildFailed(true);
            submissionRepository.save(failedSubmission);
            var pendingSubmission = new ProgrammingSubmission();
            pendingSubmission.setSubmissionDate(ZonedDateTime.now().minusMinutes(10));
            participationUtilService.addSubmission(pending, pendingSubmission);
            var url = "/api/exercise/exercises/" + exercise.getId() + "/participations/page";
            var search = buildParticipationSearch("", "ValidSubmissions", "id", SortingOrder.ASCENDING);
            var results = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(valid.getId());

            var missing = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student4");
            search = buildParticipationSearch("", "Failed,NoSubmissions", "id", SortingOrder.ASCENDING);
            results = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(pending.getId(), missing.getId());
        }

        @Test
        void getParticipationsPage_filterGradedQuizParticipations() throws Exception {
            var course = quizExerciseUtilService.addEnrolledCourseWithOneQuizExercise("Graded filter", TEST_PREFIX);
            var quiz = ExerciseUtilService.getFirstExerciseWithType(course, QuizExercise.class);
            var graded = participationUtilService.createAndSaveParticipationForExercise(quiz, TEST_PREFIX + "student1");
            var ungraded = participationUtilService.createAndSaveParticipationForExercise(quiz, TEST_PREFIX + "student2");
            var missingResult = participationUtilService.createAndSaveParticipationForExercise(quiz, TEST_PREFIX + "student3");
            participationUtilService.createSubmissionAndResult(graded, 80, true);
            participationUtilService.createSubmissionAndResult(ungraded, 80, false);
            var url = "/api/exercise/exercises/" + quiz.getId() + "/participations/page";
            var search = buildParticipationSearch("", "Graded", "id", SortingOrder.ASCENDING);
            var results = request.getList(url, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).extracting(ParticipationManagementDTO::participationId).containsExactly(graded.getId());
        }

        @Test
        void getParticipationsPage_filterNoPracticeMode() throws Exception {
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");

            var practiceParticipation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            practiceParticipation.setTestRun(true);
            participationRepo.save(practiceParticipation);

            var search = buildParticipationSearch("", "NoPracticeMode", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(1);
            assertThat(results.getFirst().participantIdentifier()).contains("student1");
        }

        @Test
        void getParticipationsPage_sortByInitializationDateDesc() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            p1.setInitializationDate(ZonedDateTime.now().minusDays(2));
            participationRepo.save(p1);

            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            p2.setInitializationDate(ZonedDateTime.now().minusDays(1));
            participationRepo.save(p2);

            var search = buildParticipationSearch("", "All", "initializationDate", SortingOrder.DESCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(2);
            assertThat(results.get(0).participationId()).isEqualTo(p2.getId());
            assertThat(results.get(1).participationId()).isEqualTo(p1.getId());
        }

        @Test
        void getParticipationsPage_sortByParticipantIdentifierAsc() throws Exception {
            var p1 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var p2 = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");

            var search = buildParticipationSearch("", "All", "participantIdentifier", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).hasSize(2);
            assertThat(results.get(0).participationId()).isEqualTo(p1.getId());
            assertThat(results.get(1).participationId()).isEqualTo(p2.getId());
        }

        @Test
        void getParticipationsPage_pagination() throws Exception {
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student3");

            var page0 = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class,
                    pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 2, SortingOrder.ASCENDING, "id", "", "All")));
            assertThat(page0).hasSize(2);

            var page1 = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class,
                    pageableSearchUtilService.searchMapping(new PagedSearchDTO(1, 2, SortingOrder.ASCENDING, "id", "", "All")));
            assertThat(page1).hasSize(1);
        }

        @Test
        void getParticipationsPage_emptyResult() throws Exception {
            var search = buildParticipationSearch("nonexistentstudent", "All", "id", SortingOrder.ASCENDING);
            var results = request.getList(managementUrl, HttpStatus.OK, ParticipationManagementDTO.class, pageableSearchUtilService.searchMapping(search));
            assertThat(results).isEmpty();
        }

    }

    /**
     * The participation management of a team exercise lists the participations of the teams and the practice participations of single students. A practice participation has a
     * student, no team and testRun set, so every search, sort and filter of the list must keep it next to the rows that have a team.
     * <p>
     * Rows, in the order of their ids: the participation of the team "aardvark squad" (students 1 and 2), the participation of the team "zebra squad" (student 3), the practice
     * participations of student 1 (member of the aardvark team), student 3 (member of the zebra team) and student 4 (no team). The graded individual participation of student 2
     * must never be listed.
     */
    @Nested
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    class TeamExercisePracticeManagement {

        private static final String ALPHA_SHORT_NAME = TEST_PREFIX + "alpha";

        private static final String ZULU_SHORT_NAME = TEST_PREFIX + "zulu";

        private Exercise teamExercise;

        private Team alphaTeam;

        private Team zuluTeam;

        private StudentParticipation alphaParticipation;

        private StudentParticipation zuluParticipation;

        private StudentParticipation practiceOfStudent1;

        private StudentParticipation practiceOfStudent3;

        private StudentParticipation practiceOfStudent4;

        private StudentParticipation gradedOfStudent2;

        private String managementUrl;

        @BeforeEach
        void setupTeamExercise() {
            teamExercise = createTextExerciseForTeam();
            managementUrl = "/api/exercise/exercises/" + teamExercise.getId() + "/participations/page";

            alphaTeam = createTeam("aardvark squad", ALPHA_SHORT_NAME, "student1", "student2");
            zuluTeam = createTeam("zebra squad", ZULU_SHORT_NAME, "student3");

            alphaParticipation = participationUtilService.addTeamParticipationForExercise(teamExercise, alphaTeam.getId());
            zuluParticipation = participationUtilService.addTeamParticipationForExercise(teamExercise, zuluTeam.getId());
            practiceOfStudent1 = participationUtilService.createAndSavePracticeParticipationForExercise(teamExercise, TEST_PREFIX + "student1");
            practiceOfStudent3 = participationUtilService.createAndSavePracticeParticipationForExercise(teamExercise, TEST_PREFIX + "student3");
            practiceOfStudent4 = participationUtilService.createAndSavePracticeParticipationForExercise(teamExercise, TEST_PREFIX + "student4");
            gradedOfStudent2 = participationUtilService.createAndSaveParticipationForExercise(teamExercise, TEST_PREFIX + "student2");
        }

        private Team createTeam(String name, String shortName, String... studentLogins) {
            var team = new Team();
            team.setName(name);
            team.setShortName(shortName);
            team.setExercise(teamExercise);
            for (String login : studentLogins) {
                team.addStudents(userUtilService.getUserByLogin(TEST_PREFIX + login));
            }
            return teamRepository.save(team);
        }

        private List<Long> allIdsById() {
            return List.of(alphaParticipation.getId(), zuluParticipation.getId(), practiceOfStudent1.getId(), practiceOfStudent3.getId(), practiceOfStudent4.getId());
        }

        private record Listing(List<ParticipationManagementDTO> rows, String total) {

            List<Long> ids() {
                return rows.stream().map(ParticipationManagementDTO::participationId).toList();
            }
        }

        private Listing list(PagedSearchDTO search) throws Exception {
            MvcResult result = request.performMvcRequest(MockMvcRequestBuilders.get(managementUrl).params(pageableSearchUtilService.searchMapping(search)))
                    .andExpect(status().isOk()).andReturn();
            List<ParticipationManagementDTO> rows = request.getObjectMapper().readValue(result.getResponse().getContentAsString(),
                    request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, ParticipationManagementDTO.class));
            return new Listing(rows, result.getResponse().getHeader("X-Total-Count"));
        }

        private Listing list(String searchTerm, String filterProp, String sortedColumn, SortingOrder order) throws Exception {
            return list(new PagedSearchDTO(0, 50, order, sortedColumn, searchTerm, filterProp));
        }

        private ParticipationManagementDTO row(Listing listing, StudentParticipation participation) {
            return listing.rows().stream().filter(dto -> dto.participationId() == participation.getId()).findFirst().orElseThrow();
        }

        @Test
        void listsTheTeamParticipationsAndThePracticeParticipationsOfStudents() throws Exception {
            var listing = list("", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).containsExactlyElementsOf(allIdsById());
            assertThat(listing.ids()).as("a graded participation of a student is never part of a team exercise's list").doesNotContain(gradedOfStudent2.getId());
            assertThat(listing.total()).isEqualTo("5");
            assertThat(listing.rows()).extracting(ParticipationManagementDTO::testRun).containsExactly(false, false, true, true, true);
        }

        @Test
        void practiceRowsCarryTheStudentAndNoTeam() throws Exception {
            var listing = list("", "All", "id", SortingOrder.ASCENDING);

            var practice = row(listing, practiceOfStudent1);
            assertThat(practice.testRun()).isTrue();
            assertThat(practice.studentId()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId());
            assertThat(practice.studentLogin()).isEqualTo(TEST_PREFIX + "student1");
            assertThat(practice.participantIdentifier()).isEqualTo(TEST_PREFIX + "student1");
            assertThat(practice.participantName()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "student1").getName());
            assertThat(practice.teamId()).isNull();
            assertThat(practice.teamStudents()).isNullOrEmpty();
            assertThat(practice.initializationDate()).isNotNull();
            assertThat(practice.submissionCount()).isZero();

            var practiceWithoutTeam = row(listing, practiceOfStudent4);
            assertThat(practiceWithoutTeam.studentLogin()).isEqualTo(TEST_PREFIX + "student4");
            assertThat(practiceWithoutTeam.participantName()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "student4").getName());
            assertThat(practiceWithoutTeam.teamId()).isNull();
            assertThat(practiceWithoutTeam.testRun()).isTrue();
        }

        @Test
        void teamRowsKeepTheirTeamAndHaveNoStudent() throws Exception {
            var listing = list("", "All", "id", SortingOrder.ASCENDING);

            var alpha = row(listing, alphaParticipation);
            assertThat(alpha.testRun()).isFalse();
            assertThat(alpha.teamId()).isEqualTo(alphaTeam.getId());
            assertThat(alpha.participantName()).isEqualTo("aardvark squad");
            assertThat(alpha.participantIdentifier()).isEqualTo(ALPHA_SHORT_NAME);
            assertThat(alpha.studentId()).isNull();
            assertThat(alpha.studentLogin()).isNull();
            assertThat(alpha.teamStudents()).extracting(UserNameAndLoginDTO::login).containsExactlyInAnyOrder(TEST_PREFIX + "student1", TEST_PREFIX + "student2");

            var zulu = row(listing, zuluParticipation);
            assertThat(zulu.teamId()).isEqualTo(zuluTeam.getId());
            assertThat(zulu.participantName()).isEqualTo("zebra squad");
            assertThat(zulu.teamStudents()).extracting(UserNameAndLoginDTO::login).containsExactly(TEST_PREFIX + "student3");
        }

        @Test
        void searchByStudentLoginFindsThePracticeRowAndTheTeamOfTheStudent() throws Exception {
            var listing = list("student1", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).as("the practice participation of student 1 and the participation of the team student 1 belongs to")
                    .containsExactly(alphaParticipation.getId(), practiceOfStudent1.getId());
            assertThat(listing.total()).isEqualTo("2");
        }

        @Test
        void searchByTheLoginOfAStudentWithoutTeamFindsOnlyThePracticeRow() throws Exception {
            var listing = list("student4", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).containsExactly(practiceOfStudent4.getId());
            assertThat(listing.total()).isEqualTo("1");
            assertThat(listing.rows().getFirst().studentLogin()).isEqualTo(TEST_PREFIX + "student4");
        }

        @Test
        void searchByStudentNameFindsThePracticeRow() throws Exception {
            var listing = list(userUtilService.getUserByLogin(TEST_PREFIX + "student4").getName(), "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).containsExactly(practiceOfStudent4.getId());
        }

        @Test
        void searchByAStudentWhoseOnlyParticipationIsGradedNeverFindsTheGradedParticipation() throws Exception {
            var listing = list("student2", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).as("student 2 is a member of the aardvark team and has no practice participation").containsExactly(alphaParticipation.getId());
            assertThat(listing.ids()).doesNotContain(gradedOfStudent2.getId());
        }

        @Test
        void searchByTeamNameFindsTheTeamRowOnly() throws Exception {
            var listing = list("aardvark", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).containsExactly(alphaParticipation.getId());
            assertThat(listing.rows().getFirst().teamId()).isEqualTo(alphaTeam.getId());
        }

        @Test
        void searchByTeamShortNameFindsTheTeamRowOnly() throws Exception {
            var listing = list("ZULU", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).as("the search is case insensitive").containsExactly(zuluParticipation.getId());
        }

        @Test
        void searchWithSeveralTermsFindsTeamRowsAndPracticeRows() throws Exception {
            var listing = list("aardvark, student4", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).containsExactly(alphaParticipation.getId(), practiceOfStudent4.getId());
            assertThat(listing.total()).isEqualTo("2");
        }

        @Test
        void searchWithoutAMatchIsEmpty() throws Exception {
            var listing = list("nonexistentparticipant", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.rows()).isEmpty();
            assertThat(listing.total()).isEqualTo("0");
        }

        @Test
        void searchWithSortingByNameKeepsEveryMatchingRow() throws Exception {
            var listing = list("student", "All", "participantName", SortingOrder.DESCENDING);

            assertThat(listing.ids()).as("every team with a member and every practice participation matches the login prefix, mixed rows sorted by their name")
                    .containsExactly(zuluParticipation.getId(), practiceOfStudent4.getId(), practiceOfStudent3.getId(), practiceOfStudent1.getId(), alphaParticipation.getId());
        }

        @Test
        void sortByParticipantNameOrdersTeamNamesAndStudentNamesTogether() throws Exception {
            var ascending = list("", "All", "participantName", SortingOrder.ASCENDING);
            var descending = list("", "All", "participantName", SortingOrder.DESCENDING);

            var expected = List.of(alphaParticipation.getId(), practiceOfStudent1.getId(), practiceOfStudent3.getId(), practiceOfStudent4.getId(), zuluParticipation.getId());
            assertThat(ascending.ids()).containsExactlyElementsOf(expected);
            assertThat(ascending.total()).isEqualTo("5");
            assertThat(descending.ids()).containsExactlyElementsOf(expected.reversed());
            assertThat(descending.total()).isEqualTo("5");
        }

        @Test
        void sortByParticipantIdentifierOrdersTeamShortNamesAndLoginsTogether() throws Exception {
            var ascending = list("", "All", "participantIdentifier", SortingOrder.ASCENDING);
            var descending = list("", "All", "participantIdentifier", SortingOrder.DESCENDING);

            var expected = List.of(alphaParticipation.getId(), practiceOfStudent1.getId(), practiceOfStudent3.getId(), practiceOfStudent4.getId(), zuluParticipation.getId());
            assertThat(ascending.ids()).containsExactlyElementsOf(expected);
            assertThat(descending.ids()).containsExactlyElementsOf(expected.reversed());
            assertThat(descending.total()).isEqualTo("5");
        }

        @Test
        void sortByTestRunPutsThePracticeRowsAfterTheTeamRows() throws Exception {
            var ascending = list("", "All", "testRun", SortingOrder.ASCENDING);
            var descending = list("", "All", "testRun", SortingOrder.DESCENDING);

            assertThat(ascending.ids()).containsExactly(alphaParticipation.getId(), zuluParticipation.getId(), practiceOfStudent1.getId(), practiceOfStudent3.getId(),
                    practiceOfStudent4.getId());
            assertThat(descending.ids()).containsExactly(practiceOfStudent1.getId(), practiceOfStudent3.getId(), practiceOfStudent4.getId(), alphaParticipation.getId(),
                    zuluParticipation.getId());
        }

        @Test
        void sortBySubmissionCountCountsThePracticeRowsToo() throws Exception {
            participationUtilService.addSubmission(practiceOfStudent3, new TextSubmission());
            participationUtilService.addSubmission(practiceOfStudent3, new TextSubmission());
            participationUtilService.addSubmission(zuluParticipation, new TextSubmission());

            var ascending = list("", "All", "submissionCount", SortingOrder.ASCENDING);
            var descending = list("", "All", "submissionCount", SortingOrder.DESCENDING);

            assertThat(ascending.ids()).containsExactly(alphaParticipation.getId(), practiceOfStudent1.getId(), practiceOfStudent4.getId(), zuluParticipation.getId(),
                    practiceOfStudent3.getId());
            assertThat(descending.ids()).containsExactly(practiceOfStudent3.getId(), zuluParticipation.getId(), alphaParticipation.getId(), practiceOfStudent1.getId(),
                    practiceOfStudent4.getId());
            assertThat(row(ascending, practiceOfStudent3).submissionCount()).isEqualTo(2);
            assertThat(row(ascending, zuluParticipation).submissionCount()).isEqualTo(1);
        }

        @Test
        void sortByInitializationDateOrdersTeamRowsAndPracticeRowsTogether() throws Exception {
            var now = ZonedDateTime.now();
            setInitializationDate(practiceOfStudent4, now.minusDays(5));
            setInitializationDate(alphaParticipation, now.minusDays(4));
            setInitializationDate(practiceOfStudent1, now.minusDays(3));
            setInitializationDate(zuluParticipation, now.minusDays(2));
            setInitializationDate(practiceOfStudent3, now.minusDays(1));

            var ascending = list("", "All", "initializationDate", SortingOrder.ASCENDING);

            assertThat(ascending.ids()).containsExactly(practiceOfStudent4.getId(), alphaParticipation.getId(), practiceOfStudent1.getId(), zuluParticipation.getId(),
                    practiceOfStudent3.getId());
        }

        private void setInitializationDate(StudentParticipation participation, ZonedDateTime date) {
            participation.setInitializationDate(date);
            participationRepo.save(participation);
        }

        @ParameterizedTest
        @EnumSource(SortingOrder.class)
        void everySortableColumnKeepsEveryRow(SortingOrder order) throws Exception {
            for (String column : List.of("id", "participationId", "participantName", "participantIdentifier", "submissionCount", "initializationState", "buildPlanId",
                    "initializationDate", "individualDueDate", "presentationScore", "testRun", "unknownColumn")) {
                var listing = list("", "All", column, order);

                assertThat(listing.ids()).as("sorted by %s, %s", column, order).containsExactlyInAnyOrderElementsOf(allIdsById());
                assertThat(listing.total()).as("total sorted by %s, %s", column, order).isEqualTo("5");
            }
        }

        @Test
        void filterNoPracticeModeLeavesTheTeamRowsOnly() throws Exception {
            var listing = list("", "NoPracticeMode", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).containsExactly(alphaParticipation.getId(), zuluParticipation.getId());
            assertThat(listing.total()).isEqualTo("2");
        }

        @Test
        void filterNoSubmissionsAppliesToTeamRowsAndPracticeRows() throws Exception {
            assertThat(list("", "NoSubmissions", "id", SortingOrder.ASCENDING).ids()).containsExactlyElementsOf(allIdsById());

            for (var participation : List.of(practiceOfStudent3, zuluParticipation)) {
                var submission = new TextSubmission();
                submission.setSubmitted(true);
                participationUtilService.addSubmission(participation, submission);
            }

            var listing = list("", "NoSubmissions", "id", SortingOrder.ASCENDING);
            assertThat(listing.ids()).containsExactly(alphaParticipation.getId(), practiceOfStudent1.getId(), practiceOfStudent4.getId());
            assertThat(listing.total()).isEqualTo("3");
        }

        @Test
        void filterFailedListsNothingForAnExerciseWithoutBuilds() throws Exception {
            var listing = list("", "Failed", "id", SortingOrder.ASCENDING);

            assertThat(listing.rows()).isEmpty();
            assertThat(listing.total()).isEqualTo("0");
        }

        @Test
        void filterAndSearchAndSortCombine() throws Exception {
            for (var participation : List.of(practiceOfStudent3, zuluParticipation)) {
                var submission = new TextSubmission();
                submission.setSubmitted(true);
                participationUtilService.addSubmission(participation, submission);
            }

            var listing = list("student", "NoSubmissions", "participantName", SortingOrder.DESCENDING);

            assertThat(listing.ids()).containsExactly(practiceOfStudent4.getId(), practiceOfStudent1.getId(), alphaParticipation.getId());
            assertThat(listing.total()).isEqualTo("3");
        }

        @Test
        void paginationTotalCountsTeamRowsAndPracticeRows() throws Exception {
            var firstPage = list(new PagedSearchDTO(0, 2, SortingOrder.ASCENDING, "participantName", "", "All"));
            var secondPage = list(new PagedSearchDTO(1, 2, SortingOrder.ASCENDING, "participantName", "", "All"));
            var thirdPage = list(new PagedSearchDTO(2, 2, SortingOrder.ASCENDING, "participantName", "", "All"));

            assertThat(firstPage.rows()).hasSize(2);
            assertThat(secondPage.rows()).hasSize(2);
            assertThat(thirdPage.rows()).hasSize(1);
            assertThat(List.of(firstPage.total(), secondPage.total(), thirdPage.total())).containsOnly("5");
            var all = new ArrayList<Long>();
            all.addAll(firstPage.ids());
            all.addAll(secondPage.ids());
            all.addAll(thirdPage.ids());
            assertThat(all).as("the pages are disjoint and cover every row, ordered by name").containsExactly(alphaParticipation.getId(), practiceOfStudent1.getId(),
                    practiceOfStudent3.getId(), practiceOfStudent4.getId(), zuluParticipation.getId());
        }

        @Test
        void paginationOfASearchCountsTheMatchingRowsOnly() throws Exception {
            var firstPage = list(new PagedSearchDTO(0, 1, SortingOrder.ASCENDING, "id", "student", "All"));
            var secondPage = list(new PagedSearchDTO(1, 1, SortingOrder.ASCENDING, "id", "student", "All"));

            assertThat(firstPage.total()).isEqualTo("5");
            assertThat(secondPage.total()).isEqualTo("5");
            assertThat(firstPage.ids()).containsExactly(alphaParticipation.getId());
            assertThat(secondPage.ids()).containsExactly(zuluParticipation.getId());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void tutorsSeeTheRowsWithoutAnyIdentity() throws Exception {
            var listing = list("", "All", "id", SortingOrder.ASCENDING);

            assertThat(listing.ids()).containsExactlyElementsOf(allIdsById());
            assertThat(listing.total()).isEqualTo("5");
            assertThat(listing.rows()).allSatisfy(dto -> {
                assertThat(dto.participantName()).isNull();
                assertThat(dto.participantIdentifier()).isNull();
                assertThat(dto.studentId()).isNull();
                assertThat(dto.studentLogin()).isNull();
                assertThat(dto.teamId()).isNull();
                assertThat(dto.teamStudents()).isNullOrEmpty();
                assertThat(dto.buildPlanId()).isNull();
                assertThat(dto.repositoryUri()).isNull();
            });
            assertThat(listing.rows()).extracting(ParticipationManagementDTO::testRun).containsExactly(false, false, true, true, true);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void tutorsMayNotSearchOrSortByIdentity() throws Exception {
            for (var search : List.of(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "student4", "All"),
                    new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "participantName", "", "All"),
                    new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "participantIdentifier", "", "All"))) {
                request.performMvcRequest(MockMvcRequestBuilders.get(managementUrl).params(pageableSearchUtilService.searchMapping(search))).andExpect(status().isForbidden());
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void studentsMayNotListTheParticipations() throws Exception {
            request.performMvcRequest(
                    MockMvcRequestBuilders.get(managementUrl).params(pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All"))))
                    .andExpect(status().isForbidden());
        }

        @Test
        @WithMockUser(username = OTHER_INSTRUCTOR_LOGIN, roles = "USER")
        void instructorsOfAnotherCourseMayNotListTheParticipations() throws Exception {
            request.performMvcRequest(
                    MockMvcRequestBuilders.get(managementUrl).params(pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All"))))
                    .andExpect(status().isForbidden());
        }

        @Test
        void anIndividualExerciseStillListsTheParticipationsOfStudentsOnly() throws Exception {
            var graded = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
            var practice = participationUtilService.createAndSavePracticeParticipationForExercise(textExercise, TEST_PREFIX + "student2");
            var individualUrl = "/api/exercise/exercises/" + textExercise.getId() + "/participations/page";

            var result = request.getList(individualUrl, HttpStatus.OK, ParticipationManagementDTO.class,
                    pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "participantName", "", "All")));

            assertThat(result).extracting(ParticipationManagementDTO::participationId).containsExactly(graded.getId(), practice.getId());
            assertThat(result).extracting(ParticipationManagementDTO::studentLogin).containsExactly(TEST_PREFIX + "student1", TEST_PREFIX + "student2");
            assertThat(result).extracting(ParticipationManagementDTO::testRun).containsExactly(false, true);
            assertThat(result).extracting(ParticipationManagementDTO::teamId).containsOnlyNulls();

            var searched = request.getList(individualUrl, HttpStatus.OK, ParticipationManagementDTO.class,
                    pageableSearchUtilService.searchMapping(new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "student2", "NoSubmissions")));
            assertThat(searched).extracting(ParticipationManagementDTO::participationId).containsExactly(practice.getId());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDateIgnoresForeignParticipation() throws Exception {
        var allowedCourse = fileUploadExerciseUtilService.addEnrolledCourseWithFileUploadExercise(TEST_PREFIX);
        var allowed = (FileUploadExercise) allowedCourse.getExercises().iterator().next();
        var foreignCourse = fileUploadExerciseUtilService.addEnrolledCourseWithFileUploadExercise(TEST_PREFIX);
        var foreign = (FileUploadExercise) foreignCourse.getExercises().iterator().next();
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), foreignCourse);
        ZonedDateTime oldDate = ZonedDateTime.now().plusDays(2).withNano(0);
        ZonedDateTime newDate = oldDate.plusDays(1);
        allowed.setDueDate(oldDate.minusDays(1));
        foreign.setDueDate(oldDate.minusDays(1));
        exerciseRepository.save(allowed);
        exerciseRepository.save(foreign);
        var ownParticipation = (StudentParticipation) fileUploadExerciseUtilService
                .addFileUploadSubmission(allowed, ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student1").getParticipation();
        var foreignParticipation = (StudentParticipation) fileUploadExerciseUtilService
                .addFileUploadSubmission(foreign, ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student1").getParticipation();
        ownParticipation.setIndividualDueDate(oldDate);
        foreignParticipation.setIndividualDueDate(oldDate);
        participationRepo.saveAll(List.of(ownParticipation, foreignParticipation));
        var updates = List.of(new ParticipationDueDateUpdateDTO(ownParticipation.getId(), allowed.getId(), newDate),
                new ParticipationDueDateUpdateDTO(foreignParticipation.getId(), allowed.getId(), newDate));
        var response = request.putWithResponseBodyList("/api/exercise/exercises/" + allowed.getId() + "/participations/update-individual-due-date", updates,
                StudentParticipationDTO.class, HttpStatus.OK);
        assertThat(response).extracting(StudentParticipationDTO::id).containsExactly(ownParticipation.getId());
        assertThat(participationRepo.findByIdElseThrow(ownParticipation.getId()).getIndividualDueDate().toInstant()).isEqualTo(newDate.toInstant());
        var unchanged = participationRepo.findByIdElseThrow(foreignParticipation.getId());
        assertThat(unchanged.getIndividualDueDate().toInstant()).isEqualTo(oldDate.toInstant());
        assertThat(unchanged.getExercise().getId()).isEqualTo(foreign.getId());
    }

    private LinkedMultiValueMap<String, String> searchMappingWithScoreRange(PagedSearchDTO search, int scoreRangeLower, int scoreRangeUpper) {
        var params = pageableSearchUtilService.searchMapping(search);
        params.add("scoreRangeLower", String.valueOf(scoreRangeLower));
        params.add("scoreRangeUpper", String.valueOf(scoreRangeUpper));
        return params;
    }
}
