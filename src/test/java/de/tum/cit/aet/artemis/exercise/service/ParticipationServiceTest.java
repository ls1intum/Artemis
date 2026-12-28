package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import java.net.URISyntaxException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.AdditionalAnswers;
import org.mockito.MockitoAnnotations;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.web.ResultResource;
import de.tum.cit.aet.artemis.buildagent.util.BuildJobUtilService;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participant;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDueDateUpdateDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationNameExportDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseParticipationUtilService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationJenkinsLocalVCTest;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionRequestDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionResponseDTO;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class ParticipationServiceTest extends AbstractSpringIntegrationJenkinsLocalVCTest {

    private static final String TEST_PREFIX = "participationservice";

    // Fixed instead of relative to now, so a failure reproduces with the same dates.
    private static final ZonedDateTime FIXED_EXERCISE_DUE_DATE = ZonedDateTime.parse("2200-01-10T12:00:00Z");

    private static final long PARTICIPATION_ID_THAT_DOES_NOT_EXIST = Long.MAX_VALUE;

    @Autowired
    private ParticipationService participationService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private UserTestRepository userRepository;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private ResultService resultService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ProgrammingExerciseParticipationUtilService programmingExerciseParticipationUtilService;

    @Autowired
    private ExerciseUtilService exerciseUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private BuildJobUtilService buildJobUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    private ProgrammingExercise programmingExercise;

    private AutoCloseable closeable;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 3, 0, 0, 1);
        Course course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        this.programmingExercise = ExerciseUtilService.findProgrammingExerciseWithTitle(course.getExercises(), "Programming");
        programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(programmingExercise);
        // TODO: is this actually needed?
        closeable = MockitoAnnotations.openMocks(this);
        jenkinsRequestMockProvider.enableMockingOfRequests();
    }

    @AfterEach
    void tearDown() throws Exception {
        jenkinsRequestMockProvider.reset();
        if (closeable != null) {
            closeable.close();
        }
    }

    /**
     * Test for methods of {@link ParticipationService} used by {@link ResultResource#createResultForExternalSubmission(Long, String, Result)}.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateParticipationForExternalSubmission() throws Exception {
        Optional<User> student = userRepository.findOneWithAuthoritiesByLogin(TEST_PREFIX + "student1");
        participationUtilService.mockCreationOfExerciseParticipation(false, null, programmingExercise, uriService, versionControlService, continuousIntegrationService);

        StudentParticipation participation = participationService.createParticipationWithEmptySubmissionIfNotExisting(programmingExercise, student.orElseThrow(),
                SubmissionType.EXTERNAL);
        assertThat(participation).isNotNull();
        assertThat(participation.getSubmissions()).hasSize(1);
        assertThat(participation.getStudent()).contains(student.get());
        ProgrammingSubmission programmingSubmission = (ProgrammingSubmission) participation.findLatestSubmission().orElseThrow();
        assertThat(programmingSubmission.getType()).isEqualTo(SubmissionType.EXTERNAL);
        assertThat(programmingSubmission.getResults()).isNullOrEmpty(); // results are not added in the invoked method above
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void externalSubmissionPreservesAnExistingExamTestRun() {
        var exercise = examUtilService.addCourseExamExerciseGroupWithOneTextExercise();
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var testRun = participationService.startExercise(exercise, user, true, true);
        assertThat(testRun.getAttempt()).isZero();

        var graded = participationService.createParticipationWithEmptySubmissionIfNotExisting(exercise, user, SubmissionType.EXTERNAL);

        assertThat(graded.getAttempt()).isEqualTo(1);
        assertThat(graded.isTestRun()).isFalse();
        assertThat(graded.findLatestSubmission().orElseThrow().getType()).isEqualTo(SubmissionType.EXTERNAL);
        assertThat(participationService.findOneByExerciseAndParticipantAndTestRun(exercise, user, true)).contains(testRun);
        assertThat(participationService.findOneGradedByExerciseAndParticipant(exercise, user)).contains(graded);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobsForResultsOfParticipation() throws Exception {
        User student = userRepository.findOneWithAuthoritiesByLogin(TEST_PREFIX + "student1").orElseThrow();
        StudentParticipation participation = setupParticipation(programmingExercise, student, SubmissionType.EXTERNAL);

        Map<Long, String> resultBuildJobMap = resultService.getLogsAvailabilityForResults(participation.getId());
        assertThat(resultBuildJobMap).hasSize(1);
        assertThat(participation).isNotNull();
        assertThat(participation.getSubmissions()).hasSize(1);
        assertThat(participation.getStudent()).contains(student);
        ProgrammingSubmission programmingSubmission = (ProgrammingSubmission) participation.findLatestSubmission().orElseThrow();
        assertThat(programmingSubmission.getType()).isEqualTo(SubmissionType.EXTERNAL);
        assertThat(programmingSubmission.getResults()).hasSize(1);
    }

    @NonNull
    private StudentParticipation setupParticipation(ProgrammingExercise programmingExercise, User student, SubmissionType external) throws URISyntaxException {
        participationUtilService.mockCreationOfExerciseParticipation(false, null, programmingExercise, uriService, versionControlService, continuousIntegrationService);
        StudentParticipation participation = participationService.createParticipationWithEmptySubmissionIfNotExisting(programmingExercise, student, external);
        Submission submission = participation.getSubmissions().iterator().next();
        Result result = participationUtilService.addResultToSubmission(participation, submission);
        buildJobUtilService.addBuildJobForParticipationId(participation.getId(), programmingExercise.getId(), result);
        return participation;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetBuildJobsForResultsOfExamParticipation() throws Exception {
        User student = userRepository.findOneWithAuthoritiesByLogin(TEST_PREFIX + "student1").orElseThrow();
        ProgrammingExercise examExercise = programmingExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneProgrammingExercise(TEST_PREFIX);
        programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(examExercise);
        StudentParticipation participation = setupParticipation(examExercise, student, SubmissionType.INSTRUCTOR);

        Map<Long, String> resultBuildJobMap = resultService.getLogsAvailabilityForResults(participation.getId());
        assertThat(resultBuildJobMap).hasSize(1);
        assertThat(participation).isNotNull();
        assertThat(participation.getSubmissions()).hasSize(1);
        assertThat(participation.getStudent()).contains(student);
        ProgrammingSubmission programmingSubmission = (ProgrammingSubmission) participation.findLatestSubmission().orElseThrow();
        assertThat(programmingSubmission.getType()).isEqualTo(SubmissionType.INSTRUCTOR);
        assertThat(programmingSubmission.getResults()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void canStartExerciseWithPracticeParticipationAfterDueDateChange() throws URISyntaxException {
        User participant = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        participationUtilService.mockCreationOfExerciseParticipation(false, null, programmingExercise, uriService, versionControlService, continuousIntegrationService);

        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(1));
        exerciseUtilService.updateExerciseDueDate(programmingExercise.getId(), ZonedDateTime.now().minusHours(1));
        StudentParticipation practiceParticipation = participationService.startPracticeMode(programmingExercise, participant, Optional.empty(), false);

        programmingExercise.setDueDate(ZonedDateTime.now().plusHours(1));
        exerciseUtilService.updateExerciseDueDate(programmingExercise.getId(), ZonedDateTime.now().plusHours(1));
        StudentParticipation studentParticipationReceived = participationService.startExercise(programmingExercise, participant, true);

        programmingExercise = programmingExerciseRepository.findWithAllParticipationsById(programmingExercise.getId()).orElseThrow();

        assertThat(studentParticipationReceived.getId()).isNotEqualTo(practiceParticipation.getId());
        assertThat(programmingExercise.getStudentParticipations()).hasSize(2);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(value = ExerciseType.class, names = { "PROGRAMMING", "TEXT" })
    void testStartExercise_newParticipation(ExerciseType exerciseType) {
        Course course;
        if (exerciseType == ExerciseType.PROGRAMMING) {
            course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
            setUpProgrammingExerciseMocks();
        }
        else {
            course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        }
        Exercise exercise = course.getExercises().iterator().next();
        Participant participant = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        StudentParticipation studentParticipationReceived = participationService.startExercise(exercise, participant, true);

        assertThat(studentParticipationReceived.getExercise()).isEqualTo(exercise);
        assertThat(studentParticipationReceived.getStudent()).isPresent();
        assertThat(studentParticipationReceived.getStudent().get()).isEqualTo(participant);
        // Acceptance range, initializationDate is to be set to now()
        assertThat(studentParticipationReceived.getInitializationDate()).isAfterOrEqualTo(ZonedDateTime.now().minusSeconds(10));
        assertThat(studentParticipationReceived.getInitializationDate()).isBeforeOrEqualTo(ZonedDateTime.now().plusSeconds(10));
        assertThat(studentParticipationReceived.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void reusesGradedParticipationWithLegacyNullTestRun() throws Exception {
        var exercise = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX).getExercises().iterator().next();
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var graded = new StudentParticipation();
        graded.setAttempt(1);
        graded.setParticipant(student);
        graded.setExercise(exercise);
        graded.setInitializationState(InitializationState.INITIALIZED);
        ReflectionTestUtils.setField(graded, "testRun", null);
        studentParticipationRepository.saveAndFlush(graded);

        assertThat(participationService.startExercise(exercise, student, true, false).getId()).isEqualTo(graded.getId());
        var target = participationService.findSubmitTargetByExerciseAndStudent(exercise, student).orElseThrow();
        assertThat(target.id()).isEqualTo(graded.getId());
        assertThat(target.testRun()).isFalse();
        assertThat(participationService.findOnePracticeByExerciseAndParticipant(exercise, student)).isEmpty();

        var saved = request.putWithResponseBody("/api/text/exercises/" + exercise.getId() + "/text-submissions",
                new TextSubmissionRequestDTO(null, "Autosaved answer", Language.ENGLISH, false), TextSubmissionResponseDTO.class, HttpStatus.OK);
        assertThat(saved.participation().id()).isEqualTo(graded.getId());
        assertThat(saved.text()).isEqualTo("Autosaved answer");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void startAndSubmissionPreferExplicitGradedParticipationOverNewerLegacyRow() {
        var exercise = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX).getExercises().iterator().next();
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var graded = participationService.startExercise(exercise, student, true, false);
        var legacy = new StudentParticipation();
        legacy.setParticipant(student);
        legacy.setExercise(exercise);
        legacy.setAttempt(1);
        legacy.setInitializationState(InitializationState.INITIALIZED);
        ReflectionTestUtils.setField(legacy, "testRun", null);
        studentParticipationRepository.saveAndFlush(legacy);

        assertThat(participationService.startExercise(exercise, student, true, false).getId()).isEqualTo(graded.getId());
        assertThat(participationService.findSubmitTargetByExerciseAndStudent(exercise, student).orElseThrow().id()).isEqualTo(graded.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void coursePracticeSkipsAnAttemptAlreadyUsedByGradedWork() {
        var exercise = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX).getExercises().iterator().next();
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var graded = new StudentParticipation();
        graded.setParticipant(student);
        graded.setExercise(exercise);
        graded.setAttempt(1);
        graded.setInitializationState(InitializationState.FINISHED);
        studentParticipationRepository.saveAndFlush(graded);

        var practice = participationService.startPracticeMode(exercise, student, Optional.of(graded), false);

        assertThat(practice.isPracticeMode()).isTrue();
        assertThat(practice.getAttempt()).isNotEqualTo(graded.getAttempt());
        assertThat(participationService.startPracticeMode(exercise, student, Optional.of(graded), false).getId()).isEqualTo(practice.getId());
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student.getId())).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamSkipsTheRepositoryLeftBehindAtAnAvailableAttempt() {
        var exercise = programmingExerciseUtilService.addCourseExamExerciseGroupWithOneProgrammingExercise("Attempt rollover", "PRACATTEMPT", false);
        exercise.getExam().setExamMode(ExamMode.PRACTICE);
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        setUpProgrammingExerciseMocks();
        var previous = (ProgrammingExerciseStudentParticipation) participationService.startExercise(exercise, student, false);
        var originalRepository = previous.getVcsRepositoryUri();
        assertThat(previous.getAttempt()).isZero();

        // Simulate a free slot at zero with a published repository, and one retained attempt at the limit.
        previous.setAttempt(255);
        previous.setRepositoryUri((String) null);
        previous.setInitializationState(InitializationState.FINISHED);
        studentParticipationRepository.saveAndFlush(previous);

        var next = (ProgrammingExerciseStudentParticipation) participationService.startExercise(exercise, student, false);

        assertThat(next.getAttempt()).isEqualTo(1);
        assertThat(next.getRepositoryUri()).isNotNull().isNotEqualTo(originalRepository.toString());
        assertThat(versionControlService.isValidGitRepository(originalRepository)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({ "PRACTICE,1,2", "PRACTICE_WITH_SUPERVISED_SESSION,1,2", "PRACTICE,255,0", "PRACTICE_WITH_SUPERVISED_SESSION,255,0" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamReservesTheNextAttemptBeforeInsertingEvenWithGaps(ExamMode mode, int retained, int expected) {
        var exercise = examUtilService.addCourseExamExerciseGroupWithOneTextExercise();
        exercise.getExam().setExamMode(mode);
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        StudentParticipation previous = new StudentParticipation();
        previous.setParticipant(student);
        previous.setExercise(exercise);
        previous.setAttempt(retained);
        previous.setInitializationState(InitializationState.FINISHED);
        studentParticipationRepository.saveAndFlush(previous);

        var next = participationService.startExercise(exercise, student, false);

        assertThat(next.getAttempt()).isEqualTo(expected);
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student.getId())).extracting(StudentParticipation::getAttempt)
                .containsExactlyInAnyOrder(retained, expected);
    }

    @ParameterizedTest
    @EnumSource(value = InitializationState.class, names = { "UNINITIALIZED", "INITIALIZED", "FINISHED" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStartExercise_overlappingStartOfTheSameSideReusesTheParticipationOfTheFirst(InitializationState state) {
        Course course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        Exercise exercise = course.getExercises().iterator().next();
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        // The first request may have advanced to a different state since the second request checked for an existing participation.
        StudentParticipation firstStart = new StudentParticipation();
        firstStart.setParticipant(instructor);
        firstStart.setExercise(exercise);
        firstStart.setTestRun(true);
        firstStart.setAttempt(0);
        firstStart.setInitializationState(state);
        long firstStartId = studentParticipationRepository.saveAndFlush(firstStart).getId();

        // The second start must collide with the row of the first on the unique attempt and take that row over. Taking the next free attempt instead would let it
        // insert a second participation of the same side, and the lookup of that side returns exactly one.
        ReflectionTestUtils.invokeMethod(participationService, "createParticipationOrFetchConcurrentlyCreatedOne", exercise, instructor, true, 0);

        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), instructor.getId()))
                .as("the overlapping start created no participation of its own").singleElement()
                .satisfies(participation -> assertThat(participation.getId()).isEqualTo(firstStartId));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testStartExercise_simultaneousStartOfATeammateKeepsOneParticipation() {
        Course course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        Exercise exercise = course.getExercises().iterator().next();
        exercise.setMode(ExerciseMode.TEAM);
        exercise = exerciseRepository.save(exercise);
        Set<User> members = Set.of(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        Team team = teamUtilService.createTeam(members, userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), exercise, "simultaneous");
        StudentParticipation firstStart = participationService.startExercise(exercise, team, true);

        // The teammate passed the lookup before the first start was stored, so this start goes on to create a participation as well.
        ReflectionTestUtils.invokeMethod(participationService, "createParticipationOrFetchConcurrentlyCreatedOne", exercise, team, false, 0);

        // A second participation of the team would make every request for the course dashboard of its members fail.
        assertThat(studentParticipationRepository.findByExerciseId(exercise.getId())).singleElement()
                .satisfies(participation -> assertThat(participation.getId()).isEqualTo(firstStart.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStartExercise_examParticipationIsNotInitializedBeforeItsSubmissionExists() {
        Exercise exercise = examUtilService.addCourseExamExerciseGroupWithOneTextExercise();
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        // Nothing but the insert has happened yet. The exam preparation repeats a failed start only while the participation is not initialized.
        StudentParticipation created = ReflectionTestUtils.invokeMethod(participationService, "createNewParticipation", exercise, student, false, 0);

        assertThat(created.getInitializationState()).isEqualTo(InitializationState.UNINITIALIZED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStartExercise_newTestRunParticipationIsStoredOnItsSideFromTheFirstInsert() {
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        StudentParticipation gradedParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "instructor1");

        // Nothing but the insert has happened yet, which is the state a test run setup that fails during its repository copy leaves behind. A retry looks for the
        // participation of its own side, so the row has to be on that side already. Stored as a graded one, it would not be found again and the retry would insert a
        // second one, and the graded lookup of the instructor would return two rows.
        StudentParticipation created = ReflectionTestUtils.invokeMethod(participationService, "createNewParticipation", programmingExercise, instructor, true, 1);

        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(programmingExercise.getId(), instructor.getId(), true))
                .as("the new participation is found by the lookup of the test run side")
                .hasValueSatisfying(participation -> assertThat(participation.getId()).isEqualTo(created.getId()));
        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(programmingExercise.getId(), instructor.getId(), false))
                .as("and the graded participation is still the only one of its side")
                .hasValueSatisfying(participation -> assertThat(participation.getId()).isEqualTo(gradedParticipation.getId()));
        assertThat(created.getAttempt()).as("it does not collide with the attempt of the graded participation").isNotEqualTo(gradedParticipation.getAttempt());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testStartExercise_startOfTheOtherSideThatInsertedFirstIsNotAFailure() {
        Course course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        Exercise exercise = course.getExercises().iterator().next();
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        // A graded start has inserted its participation, but has not got further than that
        StudentParticipation gradedStart = new StudentParticipation();
        gradedStart.setParticipant(instructor);
        gradedStart.setExercise(exercise);
        gradedStart.setTestRun(false);
        gradedStart.setAttempt(0);
        gradedStart.setInitializationState(InitializationState.INITIALIZED);
        long gradedStartId = studentParticipationRepository.saveAndFlush(gradedStart).getId();

        // The test run start read the attempts of the other side before that insert, so it still picks the attempt that the graded start took
        var attemptLookups = new AtomicInteger();
        Object repository = ReflectionTestUtils.getField(participationService, "studentParticipationRepository");
        var delegate = AdditionalAnswers.delegatesTo(repository);
        var repositoryThatReadBeforeTheInsert = mock(StudentParticipationRepository.class, invocation -> {
            if (invocation.getMethod().getName().equals("findAttemptsByExerciseIdAndStudentIdAndTestRun") && attemptLookups.getAndIncrement() == 0) {
                return Set.of();
            }
            return delegate.answer(invocation);
        });
        ReflectionTestUtils.setField(participationService, "studentParticipationRepository", repositoryThatReadBeforeTheInsert);
        try {
            // Its insert collides with the row of the graded start, which is not a participation of its own side. It has to pick the attempt again instead of failing.
            ReflectionTestUtils.invokeMethod(participationService, "createParticipationOrFetchConcurrentlyCreatedOne", exercise, instructor, true, 0);
        }
        finally {
            ReflectionTestUtils.setField(participationService, "studentParticipationRepository", repository);
        }

        assertThat(attemptLookups).as("the attempt was picked a second time").hasValue(2);
        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), instructor.getId(), true))
                .as("the test run start has a participation of its own side").hasValueSatisfying(participation -> assertThat(participation.getAttempt()).isNotZero());
        assertThat(studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(exercise.getId(), instructor.getId(), false))
                .as("and the graded start keeps its own").hasValueSatisfying(participation -> assertThat(participation.getId()).isEqualTo(gradedStartId));
    }

    private void setUpProgrammingExerciseMocks() {
        doReturn("fake-build-plan-id").when(continuousIntegrationService).copyBuildPlan(any(), anyString(), any(), anyString(), anyString(), anyBoolean());
        doNothing().when(continuousIntegrationService).configureBuildPlan(any(ProgrammingExerciseParticipation.class));
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @ValueSource(booleans = { true, false })
    void testStartPracticeMode(boolean useGradedParticipation) throws URISyntaxException {
        exerciseUtilService.updateExerciseDueDate(programmingExercise.getId(), ZonedDateTime.now().minusMinutes(2));
        User participant = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Result gradedResult = participationUtilService.addProgrammingParticipationWithResultForExercise(programmingExercise, TEST_PREFIX + "student1");

        participationUtilService.mockCreationOfExerciseParticipation(useGradedParticipation, gradedResult, programmingExercise, uriService, versionControlService,
                continuousIntegrationService);

        StudentParticipation studentParticipationReceived = participationService.startPracticeMode(programmingExercise, participant,
                Optional.of((StudentParticipation) gradedResult.getSubmission().getParticipation()), useGradedParticipation);

        assertThat(studentParticipationReceived.isPracticeMode()).isTrue();
        assertThat(studentParticipationReceived.getExercise()).isEqualTo(programmingExercise);
        assertThat(studentParticipationReceived.getStudent()).isPresent();
        assertThat(studentParticipationReceived.getStudent().get()).isEqualTo(participant);
        // Acceptance range, initializationDate is to be set to now()
        assertThat(studentParticipationReceived.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDates_returnsOnlyTheParticipationsWhoseDueDateActuallyChanged() {
        ZonedDateTime exerciseDueDate = FIXED_EXERCISE_DUE_DATE;
        programmingExercise.setDueDate(exerciseDueDate);
        programmingExerciseRepository.save(programmingExercise);

        var unchanged = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        var moved = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student2");

        // The first keeps the due date it already has, the second is pushed back by a day.
        var unchangedUpdate = new StudentParticipation();
        unchangedUpdate.setId(unchanged.getId());
        unchangedUpdate.setIndividualDueDate(unchanged.getIndividualDueDate());
        var movedUpdate = new StudentParticipation();
        movedUpdate.setId(moved.getId());
        ZonedDateTime laterDueDate = exerciseDueDate.plusDays(1);
        movedUpdate.setIndividualDueDate(laterDueDate);

        List<StudentParticipation> changed = participationService.updateIndividualDueDates(programmingExercise, List.of(unchangedUpdate, movedUpdate));

        assertThat(changed).as("only the participation whose due date changed is returned").hasSize(1);
        assertThat(changed.getFirst().getId()).isEqualTo(moved.getId());
        assertThat(changed.getFirst().getIndividualDueDate()).as("the new individual due date is applied").isNotNull();
        assertThat(changed.getFirst().getIndividualDueDate().toInstant()).isEqualTo(laterDueDate.toInstant());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDates_clearsDatesThatWouldFallBeforeTheExerciseDueDate() {
        ZonedDateTime exerciseDueDate = FIXED_EXERCISE_DUE_DATE;
        programmingExercise.setDueDate(exerciseDueDate);
        programmingExerciseRepository.save(programmingExercise);

        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        participation.setIndividualDueDate(exerciseDueDate.plusDays(3));
        studentParticipationRepository.save(participation);

        // An individual due date before the exercise due date is not allowed and has to be cleared instead of stored.
        var tooEarly = new StudentParticipation();
        tooEarly.setId(participation.getId());
        tooEarly.setIndividualDueDate(exerciseDueDate.minusDays(1));

        List<StudentParticipation> changed = participationService.updateIndividualDueDates(programmingExercise, List.of(tooEarly));

        assertThat(changed).as("clearing the individual due date is a change").hasSize(1);
        assertThat(changed.getFirst().getIndividualDueDate()).as("an individual due date before the exercise due date is removed").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDates_clearsEveryDateWhenTheExerciseHasNoDueDate() {
        programmingExercise.setDueDate(null);
        programmingExerciseRepository.save(programmingExercise);

        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        participation.setIndividualDueDate(FIXED_EXERCISE_DUE_DATE.plusDays(5));
        studentParticipationRepository.save(participation);

        var update = new StudentParticipation();
        update.setId(participation.getId());
        update.setIndividualDueDate(FIXED_EXERCISE_DUE_DATE.plusDays(7));

        List<StudentParticipation> changed = participationService.updateIndividualDueDates(programmingExercise, List.of(update));

        assertThat(changed).as("an exercise without a due date cannot carry individual due dates").hasSize(1);
        assertThat(changed.getFirst().getIndividualDueDate()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDates_ignoresParticipationsThatDoNotExist() {
        programmingExercise.setDueDate(FIXED_EXERCISE_DUE_DATE);
        programmingExerciseRepository.save(programmingExercise);

        var unknown = new StudentParticipation();
        unknown.setId(Long.MAX_VALUE);
        unknown.setIndividualDueDate(FIXED_EXERCISE_DUE_DATE.plusDays(3));

        List<StudentParticipation> changed = participationService.updateIndividualDueDates(programmingExercise, List.of(unknown));

        assertThat(changed).as("an unknown participation id is skipped rather than failing the update").isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getParticipationNamesForExport_forIndividualExercise_returnsStudentNameAndLogin() {
        participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        User student = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");

        var names = assertThatDb(() -> participationService.getParticipationNamesForExport(programmingExercise)).hasBeenCalledTimes(1);

        assertThat(names).as("one entry per participation").hasSize(1);
        assertThat(names.getFirst().participantName()).as("the student name is exported").isEqualTo(student.getName());
        assertThat(names.getFirst().participantIdentifier()).as("the student login identifies the participation").isEqualTo(student.getLogin());
        assertThat(names.getFirst().teamStudentNames()).as("an individual participation has no team members").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getParticipationNamesForExport_usesLoginForMissingNamesAndPreservesParticipations() {
        var student = userUtilService.createAndSaveUser(TEST_PREFIX + "nameless");
        student.setFirstName(null);
        student.setLastName(" ");
        userRepository.save(student);
        participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, student.getLogin());
        participationUtilService.createAndSavePracticeParticipationForExercise(programmingExercise, student.getLogin());

        var names = assertThatDb(() -> participationService.getParticipationNamesForExport(programmingExercise)).hasBeenCalledTimes(1);

        var expected = new ParticipationNameExportDTO(student.getLogin(), student.getLogin(), null);
        assertThat(names).containsExactly(expected, expected);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getParticipationNamesForExport_keepsEmptyTeamsAndSortsMembersPerParticipation() {
        var exercise = makeExerciseATeamExercise();
        var instructor = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "instructor1");
        var first = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        var second = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student2");
        var team = teamUtilService.createTeam(Set.of(first, second), instructor, exercise, "members");
        var emptyTeam = teamUtilService.createTeam(Set.of(), instructor, exercise, "empty");
        participationUtilService.addTeamParticipationForExercise(exercise, team.getId());
        participationUtilService.addTeamParticipationForExercise(exercise, emptyTeam.getId());

        var names = assertThatDb(() -> participationService.getParticipationNamesForExport(exercise)).hasBeenCalledTimes(1);

        assertThat(names).containsExactlyInAnyOrder(
                new ParticipationNameExportDTO(team.getName(), team.getShortName(), List.of(first.getName(), second.getName()).stream().sorted().toList()),
                new ParticipationNameExportDTO(emptyTeam.getName(), emptyTeam.getShortName(), List.of()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findParticipationsForExercise_describesAnIndividualParticipationWithItsStudentAndSubmissionCount() {
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        participationUtilService.addSubmission(participation, new ProgrammingSubmission());
        participationUtilService.addSubmission(participation, new ProgrammingSubmission());
        User student = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");

        var page = participationService.findParticipationsForExercise(programmingExercise, new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "id", "", "ALL"), Set.of(), null,
                null);

        assertThat(page.getContent()).as("the participation is listed").hasSize(1);
        var dto = page.getContent().getFirst();
        assertThat(dto.participationId()).isEqualTo(participation.getId());
        assertThat(dto.participantName()).as("an individual participation is described by its student").isEqualTo(student.getName());
        assertThat(dto.participantIdentifier()).isEqualTo(student.getLogin());
        assertThat(dto.studentId()).isEqualTo(student.getId());
        assertThat(dto.studentLogin()).isEqualTo(student.getLogin());
        assertThat(dto.submissionCount()).as("both submissions are counted").isEqualTo(2);
        assertThat(dto.teamId()).as("an individual participation has no team").isNull();
        assertThat(dto.teamStudents()).isNull();
        assertThat(dto.repositoryUri()).as("the repository of the participation is reported").isNotBlank();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findParticipationsForExercise_keepsManualDraftWarningDuringARebuild() {
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, new ProgrammingSubmission());
        Result scored = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, FIXED_EXERCISE_DUE_DATE.minusMinutes(10), submission, false, true, 40.0);
        participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, null, submission, false, false, 0D);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, null, submission, false, false, 0D);

        var page = participationService.findParticipationsForExercise(programmingExercise, new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "id", "", "ALL"), Set.of(), null,
                null);

        var row = page.getContent().getFirst();
        assertThat(row.lastResultIsManual()).as("the instructor must confirm a rebuild over a draft").isTrue();
        assertThat(row.resultId()).as("the score still belongs to the completed result").isEqualTo(scored.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findParticipationsForExercise_reportsTheScoreOfTheLatestResult() {
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, new ProgrammingSubmission());
        // A submission can be assessed more than once, for instance after a complaint. The participation view has to show what counts now, not what counted first.
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, FIXED_EXERCISE_DUE_DATE.minusMinutes(10), submission, false, true, 40.0);
        Result latestResult = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, FIXED_EXERCISE_DUE_DATE.minusMinutes(1), submission, true, true, 85.0);
        User student = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");

        var page = participationService.findParticipationsForExercise(programmingExercise, new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "id", "", "ALL"), Set.of(), null,
                null);

        assertThat(page.getContent()).as("the participation is listed").hasSize(1);
        var dto = page.getContent().getFirst();
        assertThat(dto.participationId()).isEqualTo(participation.getId());
        assertThat(dto.participantName()).as("the score row names the student").isEqualTo(student.getName());
        assertThat(dto.submissionCount()).as("the submission is counted").isEqualTo(1);
        assertThat(dto.score()).as("the score of the newest result is reported, not the one it replaced").isEqualTo(85.0);
        assertThat(dto.resultId()).as("the reported score belongs to the newest result").isEqualTo(latestResult.getId());
        assertThat(dto.successful()).as("the newest result decides whether the participation passed").isTrue();
        assertThat(dto.assessmentType()).as("the assessment type of the newest result is reported").isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        assertThat(dto.submissionId()).isEqualTo(submission.getId());
    }

    /**
     * Every method that describes a participation has a branch of its own for team exercises, and none of them is
     * reached by an individual participation: a team is named by its short name rather than a login, and its members
     * have to be loaded and reported alongside it.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void teamParticipation_isDescribedByItsTeamAndItsMembers() {
        ProgrammingExercise teamExercise = makeExerciseATeamExercise();
        Team team = teamUtilService.createTeam(
                Set.of(userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1"), userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student2")),
                userRepository.getUserByLoginElseThrow(TEST_PREFIX + "instructor1"), teamExercise, "team1");
        var participation = participationUtilService.addTeamParticipationForExercise(teamExercise, team.getId());
        participationUtilService.addSubmission(participation, new ProgrammingSubmission());

        var managementPage = participationService.findParticipationsForExercise(teamExercise, new PagedSearchDTO(0, 20, SortingOrder.ASCENDING, "id", "", "ALL"), Set.of(), null,
                null);

        assertThat(managementPage.getContent()).as("the team participation is listed").hasSize(1);
        var managementDto = managementPage.getContent().getFirst();
        assertThat(managementDto.participantName()).as("a team participation is named after the team").isEqualTo(team.getName());
        assertThat(managementDto.participantIdentifier()).as("the team short name identifies the participation").isEqualTo(team.getShortName());
        assertThat(managementDto.teamId()).isEqualTo(team.getId());
        assertThat(managementDto.teamStudents()).as("the members of the team are reported with name and login").extracting(UserNameAndLoginDTO::login)
                .containsExactlyInAnyOrder(TEST_PREFIX + "student1", TEST_PREFIX + "student2");
        assertThat(managementDto.studentId()).as("a team participation has no single student").isNull();
        assertThat(managementDto.studentLogin()).isNull();

        var exportNames = participationService.getParticipationNamesForExport(teamExercise);
        assertThat(exportNames).hasSize(1);
        assertThat(exportNames.getFirst().participantIdentifier()).as("the export identifies the participation by the team short name").isEqualTo(team.getShortName());
        assertThat(exportNames.getFirst().teamStudentNames()).as("the export names the members of the team")
                .contains(userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1").getName());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void initializeTeamParticipations_loadsTheMembersOfEveryTeamInOneGo() {
        ProgrammingExercise teamExercise = makeExerciseATeamExercise();
        Team team = teamUtilService.createTeam(Set.of(userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1")),
                userRepository.getUserByLoginElseThrow(TEST_PREFIX + "instructor1"), teamExercise, "team1");
        participationUtilService.addTeamParticipationForExercise(teamExercise, team.getId());
        // Read the participation without its team students, which is the state the callers of this method are in.
        List<StudentParticipation> participations = new ArrayList<>(studentParticipationRepository.findByExerciseId(teamExercise.getId()));

        participationService.initializeTeamParticipations(participations);

        assertThat(participations).hasSize(1);
        assertThat(((Team) participations.getFirst().getParticipant()).getStudents()).as("the members of the team are loaded").extracting(User::getLogin)
                .containsExactly(TEST_PREFIX + "student1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void initializeTeamParticipations_withoutATeamParticipation_queriesNothing() throws Exception {
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");

        // The method exists to load the students of many teams in one query. For a list without a single team there is nothing to load, and it must not go to the database
        // at all - a query per participation here is what it was written to avoid.
        assertThatDb(() -> {
            participationService.initializeTeamParticipations(List.of(participation));
            return participation;
        }).hasBeenCalledTimes(0);

        assertThat(participation.getParticipant()).as("an individual participation is left untouched").isInstanceOf(User.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findOneByExerciseAndParticipant_findsTheGradedAndThePracticeParticipationSeparately() {
        var gradedParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        var practiceParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student2");
        practiceParticipation.setPracticeMode(true);
        studentParticipationRepository.save(practiceParticipation);
        User gradedStudent = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        User practiceStudent = userRepository.getUserByLoginElseThrow(TEST_PREFIX + "student2");

        assertThat(participationService.findOneByExerciseAndStudentAnyState(programmingExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1")))
                .as("the participation is found by login").map(StudentParticipation::getId).contains(gradedParticipation.getId());
        assertThat(participationService.findOneGradedByExerciseAndParticipant(programmingExercise, gradedStudent)).as("the graded participation is found")
                .map(StudentParticipation::getId).contains(gradedParticipation.getId());
        assertThat(participationService.findOneGradedByExerciseAndParticipant(programmingExercise, practiceStudent)).as("a practice participation is not a graded one").isEmpty();
        assertThat(participationService.findOnePracticeByExerciseAndParticipant(programmingExercise, practiceStudent)).as("the practice participation is found")
                .map(StudentParticipation::getId).contains(practiceParticipation.getId());
        assertThat(participationService.findOnePracticeByExerciseAndParticipant(programmingExercise, gradedStudent)).as("a graded participation is not a practice one").isEmpty();
        assertThat(participationService.findOneByExerciseAndStudentWithEagerSubmissionsAnyState(programmingExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1")))
                .as("the participation is found with its submissions").map(StudentParticipation::getId).contains(gradedParticipation.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findOneByExerciseAndStudentLoginAnyStateWithEagerResultsElseThrow_withoutAParticipation_saysWhichStudentAndExercise() {
        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(
                () -> participationUtilService.findOneByExerciseAndStudentWithEagerResultsElseThrow(programmingExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student3")))
                .withMessageContaining(String.valueOf(programmingExercise.getId())).withMessageContaining(TEST_PREFIX + "student3");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findExerciseParticipationWithLatestSubmissionAndResultElseThrow_withoutAParticipation_throws() {
        assertThatExceptionOfType(EntityNotFoundException.class)
                .isThrownBy(() -> participationService.findExerciseParticipationWithLatestSubmissionAndResultElseThrow(PARTICIPATION_ID_THAT_DOES_NOT_EXIST));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIndividualDueDatesFromDTOs_appliesTheDatesOfTheGivenParticipations() {
        exerciseUtilService.updateExerciseDueDate(programmingExercise.getId(), FIXED_EXERCISE_DUE_DATE);
        Exercise exercise = programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId());
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");
        ZonedDateTime extendedDueDate = FIXED_EXERCISE_DUE_DATE.plusDays(2);

        List<StudentParticipation> changed = participationService.updateIndividualDueDatesFromDTOs(exercise,
                List.of(new ParticipationDueDateUpdateDTO(participation.getId(), exercise.getId(), extendedDueDate),
                        new ParticipationDueDateUpdateDTO(PARTICIPATION_ID_THAT_DOES_NOT_EXIST, exercise.getId(), extendedDueDate)));

        assertThat(changed).as("only the participation whose due date changed is reported, an unknown id is skipped").hasSize(1);
        assertThat(changed.getFirst().getId()).isEqualTo(participation.getId());
        assertThat(changed.getFirst().getIndividualDueDate()).as("the extension is applied").isEqualTo(extendedDueDate);
    }

    /** Turns the programming exercise of this test into a team exercise, which is a property of the exercise rather than of the participation. */
    private ProgrammingExercise makeExerciseATeamExercise() {
        programmingExercise.setMode(ExerciseMode.TEAM);
        return programmingExerciseRepository.save(programmingExercise);
    }
}
