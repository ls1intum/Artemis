package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserDto;
import de.tum.cit.aet.artemis.account.service.user.UserService;
import de.tum.cit.aet.artemis.account.util.UserFactory;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.StudentDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.domain.SuspiciousSessionsAnalysisOptions;
import de.tum.cit.aet.artemis.exam.dto.ExamRegistrationResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUserDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.StudentExamForSummaryDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;
import de.tum.cit.aet.artemis.exam.service.ExamRegistrationService;
import de.tum.cit.aet.artemis.exam.service.ExamService;
import de.tum.cit.aet.artemis.exam.service.ExamSessionService;
import de.tum.cit.aet.artemis.exam.service.ExamSubmissionService;
import de.tum.cit.aet.artemis.exam.service.StudentExamService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.test_repository.TextSubmissionTestRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class ExamRegistrationIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "examregistrationtest";

    /** Student not enrolled in the test course; exercises the not-in-course branches. */
    private static final String OTHER_PREFIX = "examregistrationother";

    public static final String STUDENT_111 = TEST_PREFIX + "student111";

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ExamUserRepository examUserRepository;

    @Autowired
    private ExamRegistrationService examRegistrationService;

    @Autowired
    private ExamSessionService examSessionService;

    @Autowired
    private UserService userService;

    @Autowired
    private StudentExamService studentExamService;

    @Autowired
    private ExamService examService;

    @Autowired
    private ExamSubmissionService examSubmissionService;

    @Autowired
    private ExerciseDateService exerciseDateService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private TextSubmissionTestRepository textSubmissionRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    private Course course1;

    private Exam exam1;

    private Exam practiceExam1;

    private Exam practiceExamWithSupervisedSession1;

    private static final int NUMBER_OF_STUDENTS = 3;

    private static final int NUMBER_OF_TUTORS = 1;

    private static final int NUMBER_OF_EDITORS = 1;

    private static final int NUMBER_OF_INSTRUCTORS = 1;

    private User student1;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, NUMBER_OF_TUTORS, NUMBER_OF_EDITORS, NUMBER_OF_INSTRUCTORS);
        userUtilService.addUsers(OTHER_PREFIX, 1, 0, 0, 0); // outsider student — never enrolled in course

        course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        exam1 = examUtilService.addExam(course1);
        examUtilService.addExamChannel(exam1, "exam1 channel");
        practiceExam1 = examUtilService.addPracticeExam(course1);
        practiceExamWithSupervisedSession1 = examUtilService.addPracticeExamWithSupervisedSession(course1);
        examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);
        examUtilService.addStudentExamForPracticeExam(practiceExamWithSupervisedSession1, student1);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testIndividualGenerationReusesRealExamAndPreservesMultiplePracticeExamAttempts() {
        Exam exam = examUtilService.addActiveExamWithRegisteredUser(course1, student1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        StudentExam first = studentExamService.generateIndividualStudentExam(exam, student1);
        assertThat(studentExamService.generateIndividualStudentExam(exam, student1).getId()).isEqualTo(first.getId());
        assertThat(studentExamRepository.findByExamId(exam.getId())).hasSize(1);

        Exam practice = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var previous = studentExamRepository.findByExamIdAndUserId(practice.getId(), student1.getId()).orElseThrow();
        StudentExam attempt = studentExamService.generateIndividualStudentExam(practice, student1);
        assertThat(attempt.getId()).isNotEqualTo(previous.getId());
        assertThat(studentExamRepository.findByExamId(practice.getId())).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void individualAndBulkPracticeBonusIncludeTheSameLegacyAttempts(boolean supervised) {
        var practice = supervised ? practiceExamWithSupervisedSession1 : practiceExam1;
        var previous = studentExamRepository.findByExamIdAndUserId(practice.getId(), student1.getId()).orElseThrow();
        previous.setSubmitted(true);
        var latest = new StudentExam();
        latest.setExam(practice);
        latest.setUser(student1);
        latest.setSubmitted(true);
        var testRun = ExamFactory.generateExamTestRun(practice);
        testRun.setUser(student1);
        testRun.setSubmitted(true);
        var unfinished = ExamFactory.generateStudentExamForPracticeExam(practice);
        unfinished.setUser(student1);
        unfinished.setSubmitted(false);
        var other = ExamFactory.generateStudentExamForPracticeExam(practice);
        other.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        other.setSubmitted(true);
        List.of(previous, latest, testRun, unfinished, other).forEach(studentExamRepository::saveWithStartAndHandIn);

        var bulk = studentExamRepository.findAllWithoutTestRunsWithExercisesByExamId(practice.getId()).stream()
                .filter(attempt -> student1.equals(attempt.getUser()) && Boolean.TRUE.equals(attempt.isSubmitted())).toList();
        var individual = studentExamRepository.findSubmittedAttemptsForBonus(student1.getId(), practice.getId());
        assertThat(bulk).containsExactlyInAnyOrder(previous, latest);
        assertThat(individual).containsExactlyInAnyOrderElementsOf(bulk);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceAutosaveUsesTheAttemptAvailableForResumption() {
        var practice = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var exercise = practice.getExerciseGroups().getFirst().getExercises().iterator().next();
        var active = studentExamRepository.findByExamIdAndUserId(practice.getId(), student1.getId()).orElseThrow();
        active.setExercises(List.of(exercise));
        active.setSubmitted(false);
        var legacy = new StudentExam();
        legacy.setExam(practice);
        legacy.setUser(student1);
        legacy.setSubmitted(false);
        List.of(active, legacy).forEach(studentExamRepository::saveWithStartAndHandIn);

        assertThat(studentExamRepository.findStudentExamsForPracticeExamsByUserIdAndExamId(student1.getId(), practice.getId())).containsExactly(active);
        assertThat(examSubmissionService.findSubmissionGateForUser(student1, practice, exercise.getId())).hasValueSatisfying(gate -> {
            assertThat(gate.studentExamId()).isEqualTo(active.getId());
            assertThat(gate.containsRequestedExercise()).isTrue();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void supervisedAutosaveRespectsTheTransitionToPractice() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, false, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var legacy = new StudentExam();
        legacy.setExam(exam);
        legacy.setUser(student1);
        legacy.setSubmitted(false);
        legacy.addExercise(exercise);
        var original = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        studentExamRepository.delete(original);
        studentExamRepository.save(legacy);

        assertThat(examSubmissionService.findSubmissionGateForUser(student1, exam, exercise.getId())).hasValueSatisfying(gate -> {
            assertThat(gate.studentExamId()).isEqualTo(legacy.getId());
            assertThat(gate.containsRequestedExercise()).isTrue();
        });
        exam.setStartDate(ZonedDateTime.now().minusHours(3));
        examRepository.save(exam);
        assertThat(examSubmissionService.findSubmissionGateForUser(student1, exam, exercise.getId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void supervisedAutosaveAllowsTheOpenAttemptContainingTheExercise(boolean firstSubmitted) {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, false, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var first = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        first.setSubmitted(firstSubmitted);
        var open = ExamFactory.generateStudentExamForPracticeExam(exam);
        open.setUser(student1);
        open.setSubmitted(false);
        open.addExercise(exercise);
        var other = ExamFactory.generateStudentExamForPracticeExam(exam);
        other.setUser(student1);
        other.setSubmitted(false);
        List.of(first, open, other).forEach(studentExamRepository::saveWithStartAndHandIn);

        assertThat(examSubmissionService.findSubmissionGateForUser(student1, exam, exercise.getId())).hasValueSatisfying(gate -> {
            assertThat(gate.studentExamId()).isEqualTo(open.getId());
            assertThat(gate.isHandedIn()).isFalse();
            assertThat(gate.containsRequestedExercise()).isTrue();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void supervisedAutosaveUsesTheAttemptOwningTheLatestParticipation(boolean latestSubmitted) {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, false, false);
        var exercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var first = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        savePracticeAnswer(first, exercise, 0, "First", !latestSubmitted);
        var latest = ExamFactory.generateStudentExamForPracticeExam(exam);
        latest.setUser(student1);
        savePracticeAnswer(latest, exercise, 1, "Second", latestSubmitted);
        var other = ExamFactory.generateStudentExamForPracticeExam(exam);
        other.setUser(student1);
        other.setSubmitted(false);
        studentExamRepository.save(other);

        assertThat(examSubmissionService.isAllowedToSubmitDuringExam(exercise, student1, false)).isEqualTo(!latestSubmitted);
        assertThat(examSubmissionService.findSubmissionGateForUser(student1, exam, exercise.getId()))
                .hasValueSatisfying(gate -> assertThat(gate.studentExamId()).isEqualTo(latest.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamSetupReportsExhaustedAttemptsBeforeConductionStarts() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var first = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var exercise = exam.getExerciseGroups().get(1).getExercises().iterator().next();
        var open = ExamFactory.generateStudentExamForPracticeExam(exam);
        open.setUser(student1);
        open.addExercise(first);
        open.addExercise(exercise);
        studentExamRepository.save(open);
        for (int attempt = 0; attempt <= 255; attempt++) {
            var participation = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, exercise, student1);
            participation.setAttempt(attempt);
            studentParticipationRepository.save(participation);
        }

        assertThatThrownBy(() -> studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(open)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No free participation attempt");
        var linked = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(open.getId()).getStudentParticipations();
        assertThat(linked).singleElement().satisfies(participation -> assertThat(participation.getExercise().getId()).isEqualTo(first.getId()));

        var retained = studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student1.getId());
        studentParticipationRepository.delete(retained.getFirst());
        studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(open);

        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(first.getId(), student1.getId())).containsExactlyElementsOf(linked);
        assertThat(studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(open.getId()).getStudentParticipations())
                .extracting(participation -> participation.getExercise().getId()).containsExactlyInAnyOrder(first.getId(), exercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void concurrentPracticeStartsShareTheSameSubmissionTarget() throws Exception {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var exercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var open = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        open.setExercises(List.of(exercise));
        studentExamRepository.save(open);
        var startTogether = new CyclicBarrier(2);
        var prepare = preparePracticeAttempt(open.getId(), startTogether);

        try (ExecutorService executor = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2))) {
            var results = executor.invokeAll(List.of(prepare, prepare), 30, TimeUnit.SECONDS);
            var retainedId = results.getFirst().get();
            assertThat(results.getLast().get()).isEqualTo(retainedId);
            assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student1.getId())).hasSize(1);
            assertThat(studentParticipationRepository.findByIdWithSubmissionsElseThrow(retainedId).getSubmissions()).hasSize(1);
            assertThat(studentParticipationRepository.findLatestSubmitTargetByExerciseIdAndStudentId(exercise.getId(), student1.getId()).orElseThrow().id()).isEqualTo(retainedId);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void simultaneousPracticeRetakesReserveDistinctAttempts() throws Exception {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var first = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        first.setExercises(List.of(exercise));
        studentExamRepository.save(first);
        var second = ExamFactory.generateStudentExamForPracticeExam(exam);
        second.setUser(student1);
        second.addExercise(exercise);
        studentExamRepository.save(second);
        var startTogether = new CyclicBarrier(2);
        try (ExecutorService executor = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2))) {
            var results = executor.invokeAll(List.of(preparePracticeAttempt(first.getId(), startTogether), preparePracticeAttempt(second.getId(), startTogether)), 30,
                    TimeUnit.SECONDS);
            assertThat(results.getFirst().get()).isNotEqualTo(results.getLast().get());
        }
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student1.getId())).extracting(row -> row.getAttempt()).containsExactlyInAnyOrder(0,
                1);
    }

    private Callable<Long> preparePracticeAttempt(long studentExamId, CyclicBarrier startTogether) {
        return () -> {
            var attempt = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(studentExamId);
            attempt.setUser(student1);
            startTogether.await(10, TimeUnit.SECONDS);
            studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(attempt);
            return attempt.getStudentParticipations().iterator().next().getId();
        };
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void bulkPreparationKeepsTheParticipationAlreadyInUseForPracticeAutosave() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var exercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var open = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        savePracticeAnswer(open, exercise, 0, "Already saved", false);
        var retained = open.getStudentParticipations().iterator().next();

        studentExamService.startExercises(exam.getId()).join();

        assertThat(studentParticipationRepository.findLatestSubmitTargetByExerciseIdAndStudentId(exercise.getId(), student1.getId()).orElseThrow().id())
                .isEqualTo(retained.getId());
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student1.getId())).containsExactly(retained);
        assertThat(studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(open.getId()).getStudentParticipations()).containsExactly(retained);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceSetupPreservesWorkLinkedDuringProvisioning() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var exercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var open = ExamFactory.generateStudentExamForPracticeExam(exam);
        open.setUser(student1);
        open.addExercise(exercise);
        studentExamRepository.save(open);
        var concurrent = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(open.getId());

        // Commit a second preparation after the first has inserted attempt zero but before it writes its links.
        var participationService = ReflectionTestUtils.getField(studentExamService, "participationService");
        var submissions = (SubmissionRepository) ReflectionTestUtils.getField(participationService, "submissionRepository");
        var interleaved = mock(SubmissionRepository.class, delegatesTo(submissions));
        doAnswer(call -> {
            savePracticeAnswer(concurrent, exercise, 1, "Already saved", false);
            return submissions.initializeSubmission(call.getArgument(0), exercise, null);
        }).when(interleaved).initializeSubmission(any(), same(exercise), isNull());
        ReflectionTestUtils.setField(participationService, "submissionRepository", interleaved);
        try {
            studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(open);
        }
        finally {
            ReflectionTestUtils.setField(participationService, "submissionRepository", submissions);
        }

        var savedId = concurrent.getStudentParticipations().iterator().next().getId();
        assertThat(open.getStudentParticipations()).extracting(participation -> participation.getId()).containsExactly(savedId);
        var stored = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(open.getId());
        assertThat(stored.getStudentParticipations()).extracting(participation -> participation.getId()).containsExactly(savedId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void retryReplacesOnlyTheLinkToAnIncompletePracticeParticipation() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var incomplete = studentParticipationRepository.save(ParticipationFactory.generateStudentParticipation(InitializationState.UNINITIALIZED, exercise, student1));
        var open = ExamFactory.generateStudentExamForPracticeExam(exam);
        open.setUser(student1);
        open.addExercise(exercise);
        open.setStudentParticipations(Set.of(incomplete));
        studentExamRepository.save(open);

        // A failed initial submission rolls back the new participation and preserves the old link.
        var participationService = ReflectionTestUtils.getField(studentExamService, "participationService");
        var submissions = (SubmissionRepository) ReflectionTestUtils.getField(participationService, "submissionRepository");
        var failing = mock(SubmissionRepository.class, delegatesTo(submissions));
        var failure = new IllegalStateException("Could not initialize submission");
        doThrow(failure).when(failing).initializeSubmission(any(), same(exercise), isNull());
        ReflectionTestUtils.setField(participationService, "submissionRepository", failing);
        try {
            assertThatThrownBy(() -> studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(open)).hasRootCause(failure);
        }
        finally {
            ReflectionTestUtils.setField(participationService, "submissionRepository", submissions);
        }
        assertThat(studentParticipationRepository.findByExerciseIdAndStudentId(exercise.getId(), student1.getId())).containsExactly(incomplete);

        studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(open);

        var linked = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(open.getId()).getStudentParticipations();
        assertThat(linked).singleElement().satisfies(participation -> {
            assertThat(participation.getId()).isNotEqualTo(incomplete.getId());
            assertThat(submissions.existsByParticipationId(participation.getId())).isTrue();
            assertThat(participation.isAtLeastInitialized()).isTrue();
        });
        assertThat(studentParticipationRepository.existsById(incomplete.getId())).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void supervisedStartCreatesItsOwnParticipationAfterAnEarlierHandIn() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, false, false);
        var exercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var closed = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        savePracticeAnswer(closed, exercise, 0, "Previous answer", true);
        var open = ExamFactory.generateStudentExamForPracticeExam(exam);
        open.setUser(student1);
        open.setSubmitted(false);
        open.addExercise(exercise);
        studentExamRepository.save(open);

        assertThat(examSubmissionService.isAllowedToSubmitDuringExam(exercise, student1, false)).isFalse();
        studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(open);
        studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(open);
        var linked = studentExamRepository.findByIdWithExercisesAndStudentParticipationsElseThrow(open.getId()).getStudentParticipations();
        assertThat(linked).hasSize(1).doesNotContainAnyElementsOf(closed.getStudentParticipations());
        assertThat(examSubmissionService.isAllowedToSubmitDuringExam(exercise, student1, false)).isTrue();
        assertThat(studentExamRepository.findAttemptIdForLatestParticipation(student1.getId(), exam.getId(), exercise.getId())).contains(open.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void supervisedAutosaveRejectsWorkOfAClosedAttemptThatNoOtherAttemptCanTakeOver() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, false, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var closed = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        closed.setSubmitted(true);
        closed.setExercises(List.of(exercise));
        var active = ExamFactory.generateStudentExamForPracticeExam(exam);
        active.setUser(student1);
        active.setSubmitted(false);
        active.addExercise(exercise);
        var participation = studentParticipationRepository.save(ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise, student1));
        List.of(closed, active).forEach(studentExamRepository::saveWithStartAndHandIn);
        assertThat(examSubmissionService.isAllowedToSubmitDuringExam(exercise, student1, false)).isFalse();

        closed.setStudentParticipations(Set.of(participation));
        studentExamRepository.save(closed);
        active.setStudentParticipations(Set.of(participation));
        assertThatThrownBy(() -> studentExamRepository.saveAndFlush(active)).as("a participation belongs to one attempt").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> examSubmissionService.checkSubmissionAllowanceElseThrow(exercise, student1)).isInstanceOf(AccessForbiddenException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void supervisedAutosaveDoesNotLetAnExpiredLegacyAttemptMaskAnEligibleStart() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, false, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var active = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        active.setExercises(List.of(exercise));
        active.setSubmitted(false);
        var expired = new StudentExam();
        expired.setExam(exam);
        expired.setUser(student1);
        expired.setSubmitted(false);
        expired.setWorkingTime(60);
        expired.addExercise(exercise);
        List.of(active, expired).forEach(studentExamRepository::saveWithStartAndHandIn);

        assertThat(examSubmissionService.isAllowedToSubmitDuringExam(exercise, student1, false)).isTrue();
        assertThat(examSubmissionService.findSubmissionGateForUser(student1, exam, exercise.getId()))
                .hasValueSatisfying(gate -> assertThat(gate.studentExamId()).isEqualTo(active.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void assessmentPreparesUnlinkedProgrammingWorkForTheOnlyUnsubmittedSupervisedAttempt() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, true, false);
        var exercise = (ProgrammingExercise) exam.getExerciseGroups().getLast().getExercises().iterator().next();
        var attempt = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        attempt.setSubmitted(false);
        attempt.setExercises(List.of(exercise));
        studentExamRepository.saveWithStartAndHandIn(attempt);
        var participation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, exercise, student1);
        studentParticipationRepository.save(participation);

        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        assertThat(studentExamService.assessUnsubmittedStudentExams(exam, instructor)).containsExactly(attempt);
        var saved = studentParticipationRepository.findByIdWithLatestSubmissionsResultsFeedbackElseThrow(participation.getId());
        assertThat(saved.getSubmissions()).singleElement().satisfies(submission -> assertThat(submission.getLatestResult()).isNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void assessmentFinishesTheOnlySupervisedAttemptWhenTheParticipationLinkIsMissing() {
        var exam = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExamWithSupervisedSession1, false, false);
        var exercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var attempt = studentExamRepository.findByExamIdAndUserId(exam.getId(), student1.getId()).orElseThrow();
        attempt.setSubmitted(true);
        attempt.setExercises(List.of(exercise));
        studentExamRepository.saveWithStartAndHandIn(attempt);
        // Preparation can stop after the participation and submission were saved, before linking them to the attempt.
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise, student1);
        studentParticipationRepository.save(participation);
        var answer = ParticipationFactory.generateTextSubmission("", Language.ENGLISH, false);
        answer.setParticipation(participation);
        textSubmissionRepository.save(answer);

        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        assertThat(studentExamService.assessEmptySubmissionsOfStudentExams(exam, instructor, Set.of())).containsExactly(attempt);
        assertThat(studentParticipationRepository.findByIdElseThrow(participation.getId()).getInitializationState()).isEqualTo(InitializationState.FINISHED);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void practiceAssessmentKeepsRetakesOfTheSameExerciseSeparate(boolean submitted) {
        var practice = examUtilService.addTextModelingProgrammingExercisesToExam(practiceExam1, false, false);
        var exercise = (TextExercise) practice.getExerciseGroups().getFirst().getExercises().iterator().next();
        var first = studentExamRepository.findByExamIdAndUserId(practice.getId(), student1.getId()).orElseThrow();
        var legacy = new StudentExam();
        legacy.setExam(practice);
        legacy.setUser(student1);
        savePracticeAnswer(first, exercise, 0, "Original submission", true);
        savePracticeAnswer(legacy, exercise, 1, submitted ? "" : "Saved but never handed in", submitted);

        assertThat(studentExamRepository.findWithExercisesByUserIdAndExamId(student1.getId(), practice.getId(), false)).contains(first);
        assertThat(studentExamRepository.findByExerciseIdAndUserId(exercise.getId(), student1.getId())).contains(first);

        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var unsubmitted = studentExamService.assessUnsubmittedStudentExams(practice, instructor);
        assertThat(unsubmitted).isEqualTo(submitted ? Set.of() : Set.of(legacy));
        var assessed = studentExamService.assessEmptySubmissionsOfStudentExams(practice, instructor, unsubmitted);
        assertThat(assessed).isEqualTo(submitted ? Set.of(first, legacy) : Set.of(first));
        var original = studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(first).getFirst();
        assertThat(original.getInitializationState()).isEqualTo(InitializationState.FINISHED);
        var retake = studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(legacy).getFirst();
        assertThat(retake.getInitializationState()).isEqualTo(submitted ? InitializationState.FINISHED : InitializationState.INITIALIZED);
        // Practice exams have no correction rounds.
        assertThat(original.findLatestSubmission().orElseThrow().getLatestResult()).isNull();
        assertThat(retake.findLatestSubmission().orElseThrow().getLatestResult()).isNull();
    }

    private void savePracticeAnswer(StudentExam attempt, TextExercise exercise, int attemptNumber, String text, boolean submitted) {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, exercise, student1);
        participation.setAttempt(attemptNumber);
        studentParticipationRepository.save(participation);
        var answer = ParticipationFactory.generateTextSubmission(text, Language.ENGLISH, true);
        answer.setParticipation(participation);
        textSubmissionRepository.save(answer);
        attempt.setSubmitted(submitted);
        attempt.setExercises(List.of(exercise));
        attempt.setStudentParticipations(Set.of(participation));
        studentExamRepository.saveWithStartAndHandIn(attempt);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void concurrentIndividualGenerationReturnsTheSameAttemptAndExercises() throws Exception {
        Exam exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam1, false, false);
        var startTogether = new CyclicBarrier(2);
        Callable<StudentExam> generate = () -> {
            startTogether.await(10, TimeUnit.SECONDS);
            return studentExamService.generateIndividualStudentExam(exam, student1);
        };

        try (ExecutorService executor = new DelegatingSecurityContextExecutorService(Executors.newFixedThreadPool(2))) {
            var results = executor.invokeAll(List.of(generate, generate), 30, TimeUnit.SECONDS);
            StudentExam first = results.getFirst().get();
            StudentExam second = results.getLast().get();
            assertThat(first.getId()).isEqualTo(second.getId());
            assertThat(first.getExercises()).hasSize(exam.getNumberOfExercisesInExam()).containsExactlyElementsOf(second.getExercises());
            assertThat(studentExamRepository.findByExamId(exam.getId())).containsExactly(first);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void generationRetriesTheRolledBackBatchWithoutReplacingTheConcurrentAttempt() {
        Exam exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam1, false, false);
        exam = examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, NUMBER_OF_STUDENTS);
        // Another request already generated the middle student's exam before this batch could insert it.
        User second = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        StudentExam existing = studentExamService.generateIndividualStudentExam(exam, second);
        var generated = studentExamService.generateStudentExams(exam);

        // The management client uses the full response size to decide whether to warn before deleting existing attempts.
        var third = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        assertThat(generated).extracting(se -> se.getUser().getId()).containsExactlyInAnyOrder(student1.getId(), second.getId(), third.getId());
        assertThat(generated).contains(existing);
        assertThat(studentExamService.generateStudentExams(exam)).containsExactlyInAnyOrderElementsOf(generated);
        assertThat(studentExamService.generateMissingStudentExams(exam)).isEmpty();
        assertThat(studentExamRepository.findByExamId(exam.getId())).containsExactlyInAnyOrderElementsOf(generated);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void generationPropagatesAnInvalidExamModeEvenIfTheStudentAlreadyHasAnAttempt() {
        Exam exam = examUtilService.addActiveExamWithRegisteredUser(course1, student1);
        Exam withExercises = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        withExercises.setExamMode(ExamMode.PRACTICE);

        assertThatThrownBy(() -> studentExamService.generateStudentExams(withExercises)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_student_exam_mode");
        assertThat(studentExamRepository.findByExamId(exam.getId())).singleElement().satisfies(attempt -> assertThat(attempt.getExamMode()).isEqualTo(ExamMode.REAL));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void legacyNullTestRunCountsAsARealAttemptAndInstructorRunsCanRepeat() {
        Exam exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam1, false, false);
        exam = examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, 1);
        var legacy = new StudentExam();
        legacy.setExam(exam);
        legacy.setUser(student1);
        studentExamRepository.save(legacy);
        for (int i = 0; i < 2; i++) {
            var testRun = ExamFactory.generateExamTestRun(exam);
            testRun.setUser(student1);
            studentExamRepository.save(testRun);
        }
        assertThat(studentExamRepository.findAllByExamId_AndTestRunIsTrue(exam.getId())).hasSize(2);
        assertThat(studentExamService.generateMissingStudentExams(exam)).isEmpty();
        assertThat(studentExamService.generateIndividualStudentExam(exam, student1)).isEqualTo(legacy);
        var duplicate = ExamFactory.generateStudentExam(exam);
        duplicate.setUser(student1);
        assertThatThrownBy(() -> studentExamRepository.save(duplicate)).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_student_exam_real");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void legacyAttemptRetainedByGenerationRemainsVisibleThroughGradingAndUnregistration(Boolean submitted) {
        Exam exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam1, false, false);
        var exercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        exam = examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, 1);
        var legacy = new StudentExam();
        legacy.setExam(exam);
        legacy.setUser(student1);
        legacy.setSubmitted(submitted);
        legacy.setWorkingTime(exam.getWorkingTime());
        legacy.addExercise(exercise);
        studentExamRepository.save(legacy);
        var testRun = ExamFactory.generateExamTestRun(exam);
        testRun.setUser(student1);
        studentExamRepository.save(testRun);

        long examId = exam.getId();
        assertThat(studentExamService.generateMissingStudentExams(exam)).isEmpty();
        assertThat(examRepository.countGeneratedStudentExamsByExamWithoutTestRuns(examId)).isOne();

        // A legacy row without a student cannot be graded or contribute to a student's session analysis.
        var unassigned = new StudentExam();
        unassigned.setExam(exam);
        unassigned.setSubmitted(false);
        studentExamRepository.save(unassigned);
        for (var attempt : List.of(legacy, testRun, unassigned)) {
            examSessionService.startExamSession(attempt, "first", null, null, null);
            examSessionService.startExamSession(attempt, "second", null, null, null);
        }
        var options = new SuspiciousSessionsAnalysisOptions(false, false, false, true, false);
        assertThat(examSessionService.retrieveAllSuspiciousExamSessionsByExamId(examId, options, Optional.empty())).singleElement()
                .satisfies(group -> assertThat(group.examSessions()).hasSize(2).allMatch(session -> session.studentExam().id() == legacy.getId()));
        assertThat(examService.calculateExamScores(examId).studentResults()).extracting(result -> result.userId()).containsExactly(student1.getId());
        assertThat(studentExamRepository.findAllUnsubmittedWithExercisesByExamId(examId)).containsExactly(legacy);
        assertThat(studentExamRepository.findStudentExamSummariesByExamId(examId)).containsExactly(StudentExamDTO.of(legacy));
        var summaries = studentExamRepository.findSummaryByExamIdAndUserIds(examId, List.of(student1.getId()));
        assertThat(summaries).extracting(summary -> summary.studentExamId()).containsExactly(legacy.getId());

        var answer = ParticipationFactory.generateTextSubmission("Saved but never handed in", Language.ENGLISH, false);
        textExerciseUtilService.saveTextSubmission(exercise, answer, student1.getLogin());
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        assertThat(studentExamService.assessUnsubmittedStudentExams(exam, instructor)).containsExactly(legacy);
        var participation = studentParticipationRepository.findByStudentIdAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(student1.getId(), List.of(exercise))
                .getFirst();
        assertThat(participation.findLatestSubmission().orElseThrow().getLatestResult().getScore()).isZero();
        assertThat(studentExamRepository.findByExerciseIdAndUserId(exercise.getId(), student1.getId())).contains(legacy);
        assertThat(exerciseDateService.getIndividualDueDate(exercise, participation)).isCloseTo(exam.getStartDate().plusSeconds(legacy.getWorkingTime()),
                within(1, ChronoUnit.SECONDS));

        examRegistrationService.unregisterStudentFromExam(exam, false, student1);
        assertThat(studentExamRepository.existsById(legacy.getId())).isFalse();
        assertThat(studentExamRepository.existsById(testRun.getId())).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void retainedLegacyAttemptCanBeMarkedSubmittedOnlyByAnInstructorAfterTheExam() throws Exception {
        var start = ZonedDateTime.now().minusHours(2);
        exam1.setVisibleDate(start.minusMinutes(10));
        exam1.setStartDate(start);
        exam1.setEndDate(start.plusHours(1));
        var exam = examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 1);
        var legacy = new StudentExam();
        legacy.setExam(exam);
        legacy.setUser(student1);
        legacy.setWorkingTime(3600);
        legacy.setStartedAndStartDate(start);
        studentExamRepository.save(legacy);
        assertThat(studentExamService.generateMissingStudentExams(exam)).isEmpty();

        String url = "/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/student-exams/" + legacy.getId();
        userUtilService.changeUser(student1.getLogin());
        request.get(url + "/summary", HttpStatus.FORBIDDEN, StudentExamForSummaryDTO.class);
        request.put(url + "/toggle-to-submitted", null, HttpStatus.FORBIDDEN);
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.put(url + "/toggle-to-unsubmitted", null, HttpStatus.BAD_REQUEST);
        request.put(url + "/toggle-to-submitted", null, HttpStatus.OK);
        assertThat(studentExamRepository.findByIdElseThrow(legacy.getId()).isSubmitted()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void unregisterAllRemovesUnassignedAttemptsAndPreservesTestRuns(boolean deleteParticipations) {
        var exam = examUtilService.registerUsersForExamAndSaveExam(exam1, TEST_PREFIX, 1);
        var unassigned = new StudentExam();
        unassigned.setExam(exam);
        unassigned.setTestRun(false);
        var testRun = ExamFactory.generateExamTestRun(exam);
        testRun.setUser(student1);
        studentExamRepository.saveAll(List.of(unassigned, testRun));

        examRegistrationService.unregisterAllStudentFromExam(exam, deleteParticipations);

        assertThat(studentExamRepository.findAllWithExercisesByExamId(exam.getId())).containsExactly(testRun);
        assertThat(examRepository.countGeneratedStudentExamsByExamWithoutTestRuns(exam.getId())).isZero();
        assertThat(examUserRepository.findUserIdsByExamId(exam.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegistrationPropagatesInvalidExerciseGroupFailure() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        exam.setStartDate(ZonedDateTime.now().plusHours(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(2));
        examRepository.save(exam);
        var existing = examUtilService.addStudentExamWithUser(exam, student1);
        // A new mandatory group without an exercise is an incomplete instructor configuration.
        // Generating the new student's exam must surface the failure rather than report pending success.
        ExamFactory.generateExerciseGroupWithTitle(true, exam, "Empty mandatory group");
        exam.setNumberOfExercisesInExam(exam.getNumberOfExercisesInExam() + 1);
        examRepository.save(exam);
        var student = new StudentDTO(OTHER_PREFIX + "student1", "", "", "", "");

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students", List.of(student), HttpStatus.INTERNAL_SERVER_ERROR, null);

        assertThat(studentExamRepository.findByExamId(exam.getId())).extracting(StudentExam::getId).containsExactly(existing.getId());
        assertThat(examUserRepository.findUserIdsByExamId(exam.getId())).contains(userUtilService.getUserByLogin(OTHER_PREFIX + "student1").getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegistrationRejectedAfterExamEnd() throws Exception {
        exam1.setStartDate(ZonedDateTime.now().minusHours(2));
        exam1.setEndDate(ZonedDateTime.now().minusMinutes(1));
        examRepository.save(exam1);
        var student = new StudentDTO(OTHER_PREFIX + "student1", "", "", "", "");
        String base = "/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId();
        request.postWithoutLocation(base + "/students", List.of(student), HttpStatus.BAD_REQUEST, null);
        request.postWithoutLocation(base + "/register-course-students", null, HttpStatus.BAD_REQUEST, null);
        assertThat(examUserRepository.findAllByExamId(exam1.getId())).isEmpty();
        assertThat(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(userUtilService.getUserByLogin(OTHER_PREFIX + "student1").getId(), course1.getId(),
                CourseRole.STUDENT)).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegistrationGeneratesMissingExamsBeforeStart() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        exam.setStartDate(ZonedDateTime.now().plusHours(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(2));
        examRepository.save(exam);
        var existing = examUtilService.addStudentExamWithUser(exam, student1);
        var student = new StudentDTO(OTHER_PREFIX + "student1", "", "", "", "");
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students", List.of(student), HttpStatus.OK, null);
        var initialIds = studentExamRepository.findByExamId(exam.getId()).stream().map(StudentExam::getId).toList();
        assertThat(initialIds).hasSize(2).contains(existing.getId());
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students", List.of(student), HttpStatus.OK, null);
        assertThat(studentExamRepository.findByExamId(exam.getId())).extracting(StudentExam::getId).containsExactlyInAnyOrderElementsOf(initialIds);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testBulkRegistrationGeneratesMissingExamsBeforeStart() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        exam.setStartDate(ZonedDateTime.now().plusHours(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(2));
        examRepository.save(exam);
        var existing = examUtilService.addStudentExamWithUser(exam, student1);
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/register-course-students", null, HttpStatus.OK, null);
        assertThat(studentExamRepository.findUserIdsWithStudentExamsForExam(exam.getId()))
                .containsExactlyInAnyOrderElementsOf(examUserRepository.findUserIdsByExamId(exam.getId()));
        var initialIds = studentExamRepository.findByExamId(exam.getId()).stream().map(StudentExam::getId).toList();
        assertThat(initialIds).contains(existing.getId());
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/register-course-students", null, HttpStatus.OK, null);
        assertThat(studentExamRepository.findByExamId(exam.getId())).extracting(StudentExam::getId).containsExactlyInAnyOrderElementsOf(initialIds);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegistrationPreparesExercisesBeforeStartAfterProgressCacheExpires() throws Exception {
        Exam exam = examUtilService.addActiveExamWithRegisteredUser(course1, student1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        exam.setStartDate(ZonedDateTime.now().plusHours(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(2));
        examRepository.save(exam);
        studentExamRepository.deleteAll(studentExamRepository.findByExamId(exam.getId()));
        studentExamService.generateStudentExams(exam);
        studentExamService.startExercises(exam.getId()).join();
        studentExamService.invalidateExerciseStartStatus(exam.getId());
        var student = new StudentDTO(OTHER_PREFIX + "student1", "", "", "", "");
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students", List.of(student), HttpStatus.OK, null);
        long examId = exam.getId();
        long expectedParticipations = 2L * exam.getNumberOfExercisesInExam();
        await().untilAsserted(() -> assertThat(studentParticipationRepository.countInitializedParticipationsForExamIgnoreTestRuns(examId)).isEqualTo(expectedParticipations));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegistrationRechecksPreparationThatCompletesWhileResolvingStudents() throws Exception {
        Exam exam = examUtilService.addActiveExamWithRegisteredUser(course1, student1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        exam.setStartDate(ZonedDateTime.now().plusHours(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(2));
        examRepository.save(exam);
        long examId = exam.getId();
        studentExamRepository.deleteAll(studentExamRepository.findByExamId(examId));
        studentExamService.generateMissingStudentExams(exam);
        assertThat(studentExamService.getExerciseStartStatusOfExam(examId)).isEmpty();
        String login = TEST_PREFIX + "fastprepstudent";
        var ldapStudent = new LdapUserDto().firstName("Fast").lastName("Preparation").login(login).registrationNumber("79870122").email(login + "@tum.de");
        doAnswer(invocation -> {
            // Registration has begun, but user resolution can take long enough for a first preparation to finish.
            studentExamService.startExercises(examId).join();
            studentExamService.invalidateExerciseStartStatus(examId);
            return Optional.of(ldapStudent);
        }).when(ldapUserService).findByLogin(login);

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + examId + "/students", List.of(new StudentDTO(login, "", "", "", "")), HttpStatus.OK, null);

        var generated = studentExamRepository.findWithExercisesByUserIdAndExamId(userUtilService.getUserByLogin(login).getId(), examId, false).orElseThrow();
        int expectedExercises = exam.getNumberOfExercisesInExam();
        await().untilAsserted(() -> assertThat(studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(generated)).hasSize(expectedExercises));
    }

    /**
     * Another request registers one student of the list while this one resolves the others, so that this request does not see that registration when it decides who to
     * create. The unique constraint rejects its insert of that student, which must not keep the other students out of the exam.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterUsersInExam_studentRegisteredAtTheSameTimeDoesNotFailTheOthers() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        examUtilService.addExamChannel(exam, "concurrent-registration");
        User raced = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        User other = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User onlyInOtherImport = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        String ldapLogin = TEST_PREFIX + "ldapstudent";
        var ldapStudent = new LdapUserDto().firstName("Ldap").lastName("Student").login(ldapLogin).registrationNumber("79870123").email(ldapLogin + "@tum.de");
        var registeredFirst = new ExamUser();
        registeredFirst.setExam(exam);
        registeredFirst.setUser(raced);
        registeredFirst.setDidCheckName(true);
        registeredFirst.setPlannedSeat("11");
        var otherRegistration = new ExamUser();
        otherRegistration.setExam(exam);
        otherRegistration.setUser(onlyInOtherImport);
        doAnswer(invocation -> {
            // The other import registers an overlapping student and one absent from this list after this request loaded the exam.
            examUserRepository.saveAll(List.of(registeredFirst, otherRegistration));
            return Optional.of(ldapStudent);
        }).when(ldapUserService).findByLogin(ldapLogin);

        var racedRow = new ExamUserDTO(raced.getLogin(), "", "", "", "", "", "101", "", false, false, false, false, "", null, null, null, null, null, null, null);
        var otherRow = new ExamUserDTO(other.getLogin(), "", "", "", "", "", "", "", false, false, false, false, "", null, null, null, null, null, null, null);
        var ldapRow = new ExamUserDTO(ldapLogin, "", "", "", "", "", "", "", false, false, false, false, "", null, null, null, null, null, null, null);

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students", List.of(racedRow, otherRow, ldapRow), HttpStatus.OK, null);

        var registrations = examUserRepository.findAllByExamId(exam.getId());
        assertThat(registrations).as("every student is registered, once").extracting(registration -> registration.getUser().getLogin()).containsExactlyInAnyOrder(raced.getLogin(),
                other.getLogin(), ldapLogin, onlyInOtherImport.getLogin());
        assertThat(registrations).extracting(ExamUser::getId).contains(registeredFirst.getId(), otherRegistration.getId());
        assertThat(examUserRepository.findByExamIdAndUserId(exam.getId(), raced.getId()).orElseThrow())
                .as("the import updates the room and preserves the existing seat and attendance check").satisfies(registration -> {
                    assertThat(registration.getPlannedRoom()).isEqualTo("101");
                    assertThat(registration.getPlannedSeat()).isEqualTo("11");
                    assertThat(registration.getDidCheckName()).as("the attendance check of the student is not reset").isTrue();
                });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void repeatedCourseRegistrationDoesNotWriteExistingStudents() {
        var firstRequest = examRepository.findByIdElseThrow(exam1.getId());
        var secondRequest = examRepository.findByIdElseThrow(exam1.getId());
        queryInterceptor.startQueryCount();
        examRegistrationService.addAllStudentsOfCourseToExam(firstRequest);
        assertBatchedRegistrationReads();
        var registeredUserIds = examUserRepository.findUserIdsByExamId(exam1.getId());
        assertThat(registeredUserIds).hasSizeGreaterThan(1);

        queryInterceptor.startQueryCount();
        examRegistrationService.addAllStudentsOfCourseToExam(secondRequest);

        assertBatchedRegistrationReads();
        // The second request checks current registration IDs even though it loaded the exam before the first request.
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("insert into exam_user "));
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("update exam_user "));
        assertThat(examUserRepository.findUserIdsByExamId(exam1.getId())).isEqualTo(registeredUserIds);
    }

    /**
     * Two imports of the same list enroll the same students in the course at the same time. Whoever inserts second hits the unique constraint on user, course and role, which
     * must not fail the enrollment of the students that are left.
     */
    @Test
    void testAddUsersToCourse_concurrentRequestsEnrollEveryUserOnce() throws Exception {
        List<User> users = userUtilService.addUsers(TEST_PREFIX + "bulk", 300, 0, 0, 0);
        Course notEnrolledCourse = courseUtilService.addEmptyCourse();
        var startTogether = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<Void> enroll = () -> {
                startTogether.await();
                userService.addUsersToCourse(users, notEnrolledCourse, CourseRole.STUDENT);
                return null;
            };
            // Both requests must succeed, whichever of them inserts a user first
            for (Future<Void> result : executor.invokeAll(List.of(enroll, enroll))) {
                result.get();
            }
        }

        assertThat(userCourseRoleTestRepository.findByCourse_IdAndRole(notEnrolledCourse.getId(), CourseRole.STUDENT)).hasSize(users.size());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterUserInExam_addedToCourseStudentsGroup() throws Exception {
        int studentCountBefore = userCourseRoleTestRepository.findByCourse_IdAndRole(course1.getId(), CourseRole.STUDENT).size();
        var student = new StudentDTO(OTHER_PREFIX + "student1", "", "", "", "");
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/students", List.of(student), HttpStatus.OK, null);
        assertThat(userCourseRoleTestRepository.findByCourse_IdAndRole(course1.getId(), CourseRole.STUDENT)).as("student was enrolled in course as STUDENT via UCR")
                .hasSize(studentCountBefore + 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterUsersInExam_duplicateRowsForSameUserCreateSingleExamUser() throws Exception {
        // A repeated CSV row must update the student's registration without violating the database constraint.
        Exam exam = examUtilService.addExam(course1);
        examUtilService.addExamChannel(exam, "duplicate-rows-channel");
        String login = OTHER_PREFIX + "student1";
        User student = userUtilService.getUserByLogin(login);

        var firstRow = new ExamUserDTO(login, "", "", "", "", "", "101", "11", false, false, false, false, "", null, null, null, null, null, null, null);
        // Second row repeats the user with a new room but a blank seat: the last non-blank value wins per field.
        var secondRow = new ExamUserDTO(login, "", "", "", "", "", "202", "", false, false, false, false, "", null, null, null, null, null, null, null);

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students", List.of(firstRow, secondRow), HttpStatus.OK, null);

        Exam storedExam = examRepository.findWithExamUsersById(exam.getId()).orElseThrow();
        assertThat(storedExam.getExamUsers()).as("the duplicated user is registered exactly once").hasSize(1);
        // Would throw IncorrectResultSizeDataAccessException if duplicates had been persisted.
        ExamUser examUser = examUserRepository.findByExamIdAndUserId(exam.getId(), student.getId()).orElseThrow();
        assertThat(examUser.getPlannedRoom()).as("last non-blank room wins").isEqualTo("202");
        assertThat(examUser.getPlannedSeat()).as("blank seat in the later row does not clear the earlier one").isEqualTo("11");
        assertThat(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(student.getId(), course1.getId(), CourseRole.STUDENT)).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterUserInExam_studentExamGenerated() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        exam = examUtilService.addTextModelingProgrammingExercisesToExam(exam, false, false);
        exam.setStartDate(ZonedDateTime.now().minusMinutes(3));
        examRepository.save(exam);

        Set<StudentExam> studentExamsBefore = studentExamRepository.findByExamId(exam.getId());
        assertThat(studentExamsBefore).isEmpty();

        var student = new StudentDTO(OTHER_PREFIX + "student1", "", "", "", "");
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students", List.of(student), HttpStatus.OK, null);

        Set<StudentExam> studentExamsAfter = studentExamRepository.findByExamId(exam.getId());
        assertThat(studentExamsAfter).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentToExam_practiceExam() throws Exception {
        var student = new StudentDTO(OTHER_PREFIX + "student1", "", "", "", "");
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/students", List.of(student), HttpStatus.FORBIDDEN, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRemoveStudentToExam_practiceExam() throws Exception {
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/students/" + OTHER_PREFIX + "student1", HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentToSupervisedSessionExam() throws Exception {
        var student = new StudentDTO(TEST_PREFIX + "student42", "", "", "", "");
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession1.getId() + "/students", List.of(student), HttpStatus.OK,
                null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRemoveStudentFromSupervisedSessionExam() throws Exception {
        var student = new StudentDTO(TEST_PREFIX + "student1", "", "", "", "");
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession1.getId() + "/students", List.of(student), HttpStatus.OK,
                null);
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession1.getId() + "/students/" + TEST_PREFIX + "student1", HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterUsersInExam() throws Exception {
        var savedExam = examUtilService.addExam(course1);

        List<String> registrationNumbers = Arrays.asList("1111111", "1111112", "1111113");
        List<User> students = userUtilService.setRegistrationNumberOfStudents(registrationNumbers, TEST_PREFIX);

        User student1 = students.getFirst();
        User student2 = students.get(1);
        User student3 = students.get(2);

        var registrationNumber3WithTypo = "1111113" + "0";
        var registrationNumber4WithTypo = "1111115" + "1";
        var registrationNumber99 = "1111199";
        var registrationNumber111 = "1111100";
        var emptyRegistrationNumber = "";

        // mock the ldap service
        doReturn(Optional.empty()).when(ldapUserService).findByRegistrationNumber(registrationNumber3WithTypo);
        doReturn(Optional.empty()).when(ldapUserService).findByRegistrationNumber(emptyRegistrationNumber);
        doReturn(Optional.empty()).when(ldapUserService).findByRegistrationNumber(registrationNumber4WithTypo);

        var ldapUser111Dto = new LdapUserDto().registrationNumber(registrationNumber111).firstName(STUDENT_111).lastName(STUDENT_111).login(STUDENT_111)
                .email(STUDENT_111 + "@tum.de");
        doReturn(Optional.of(ldapUser111Dto)).when(ldapUserService).findByRegistrationNumber(registrationNumber111);

        userUtilService.createAndSaveUser("student99"); // not registered for the course
        userUtilService.setRegistrationNumberOfUserAndSave("student99", registrationNumber99);

        User student99 = userTestRepository.findOneWithAuthoritiesByLogin("student99").orElseThrow();
        assertThat(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(student99.getId(), course1.getId(), CourseRole.STUDENT)).isFalse();

        var examUserDtoStudent1 = new StudentDTO(TEST_PREFIX + "student1", "", "", "", "");
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId() + "/students", List.of(examUserDtoStudent1),
                ExamRegistrationResultDTO.class, HttpStatus.OK);
        var examUserDtoNonExisting = new StudentDTO("nonExistingStudent", "", "", "", "");
        var nonExistingResult = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId() + "/students", List.of(examUserDtoNonExisting),
                ExamRegistrationResultDTO.class, HttpStatus.OK);
        assertThat(nonExistingResult.notFoundStudents()).hasSize(1);

        Exam storedExam = examRepository.findWithExamUsersById(savedExam.getId()).orElseThrow();
        ExamUser examUserStudent1 = examUserRepository.findByExamIdAndUserId(storedExam.getId(), student1.getId()).orElseThrow();
        assertThat(storedExam.getExamUsers()).containsExactly(examUserStudent1);

        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId() + "/students/" + TEST_PREFIX + "student1", HttpStatus.OK);
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId() + "/students/nonExistingStudent", HttpStatus.NOT_FOUND);
        storedExam = examRepository.findWithExamUsersById(savedExam.getId()).orElseThrow();
        assertThat(storedExam.getExamUsers()).isEmpty();

        var studentDto1 = UserFactory.generateStudentDTOWithRegistrationNumber(student1.getRegistrationNumber());
        var studentDto2 = UserFactory.generateStudentDTOWithRegistrationNumber(student2.getRegistrationNumber());
        var studentDto3 = new StudentDTO(student3.getLogin(), null, null, registrationNumber3WithTypo, null); // explicit typo, should be a registration failure later
        var studentDto4 = UserFactory.generateStudentDTOWithRegistrationNumber(registrationNumber4WithTypo); // explicit typo, should fall back to login name later
        var studentDto10 = UserFactory.generateStudentDTOWithRegistrationNumber(null); // completely empty

        var studentDto99 = new StudentDTO(student99.getLogin(), null, null, registrationNumber99, null);
        var studentDto111 = new StudentDTO(null, null, null, registrationNumber111, null);

        // Add a student with login but empty registration number
        var studentsToRegister = List.of(studentDto1, studentDto2, studentDto3, studentDto4, studentDto99, studentDto111, studentDto10);

        // now we register all these students for the exam.
        // all students get registered if they can be found in the LDAP
        ExamRegistrationResultDTO result = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId() + "/students", studentsToRegister,
                ExamRegistrationResultDTO.class, HttpStatus.OK);
        assertThat(result.notFoundStudents()).extracting(ExamUserDTO::registrationNumber).containsExactlyInAnyOrder(registrationNumber4WithTypo, null);
        assertThat(result.rejectedStaffUsers()).isNullOrEmpty();
        // TODO check audit events stored properly

        storedExam = examRepository.findWithExamUsersById(savedExam.getId()).orElseThrow();

        // now a new user student101 should exist
        var student111 = userUtilService.getUserByLogin(STUDENT_111);

        var examUser1 = examUserRepository.findByExamIdAndUserId(storedExam.getId(), student1.getId()).orElseThrow();
        var examUser2 = examUserRepository.findByExamIdAndUserId(storedExam.getId(), student2.getId()).orElseThrow();
        var examUser3 = examUserRepository.findByExamIdAndUserId(storedExam.getId(), student3.getId()).orElseThrow();
        var examUser99 = examUserRepository.findByExamIdAndUserId(storedExam.getId(), student99.getId()).orElseThrow();
        var examUser111 = examUserRepository.findByExamIdAndUserId(storedExam.getId(), student111.getId()).orElseThrow();

        assertThat(storedExam.getExamUsers()).containsExactlyInAnyOrder(examUser1, examUser2, examUser3, examUser99, examUser111);

        for (var examUser : storedExam.getExamUsers()) {
            // all registered users must have access to the course
            assertThat(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(examUser.getUser().getId(), course1.getId(), CourseRole.STUDENT)).isTrue();
        }

        // Make sure delete also works if so many objects have been created before
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(savedExam.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterLDAPUsersInExam() throws Exception {
        var savedExam = examUtilService.addExam(course1);
        String student100 = TEST_PREFIX + "student100";
        String student200 = TEST_PREFIX + "student200";
        String student300 = TEST_PREFIX + "student300";

        // setup mocks
        var ldapUser1Dto = new LdapUserDto().firstName(student100).lastName(student100).login(student100).registrationNumber("100000").email(student100 + "@tum.de");
        doReturn(Optional.of(ldapUser1Dto)).when(ldapUserService).findByLogin(student100);

        var ldapUser2Dto = new LdapUserDto().firstName(student200).lastName(student200).login(student200).registrationNumber("200000").email(student200 + "@tum.de");
        doReturn(Optional.of(ldapUser2Dto)).when(ldapUserService).findByAnyEmail(student200 + "@tum.de");

        var ldapUser3Dto = new LdapUserDto().firstName(student300).lastName(student300).login(student300).registrationNumber("3000000").email(student300 + "@tum.de");
        doReturn(Optional.of(ldapUser3Dto)).when(ldapUserService).findByRegistrationNumber("3000000");

        // user with login
        StudentDTO dto1 = new StudentDTO(student100, student100, student100, null, null);
        // user with email
        StudentDTO dto2 = new StudentDTO(null, student200, student200, null, student200 + "@tum.de");
        // user with registration number
        StudentDTO dto3 = new StudentDTO(null, student300, student300, "3000000", null);
        // user without anything
        StudentDTO dto4 = new StudentDTO(null, null, null, null, null);

        ExamRegistrationResultDTO result = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId() + "/students",
                List.of(dto1, dto2, dto3, dto4), ExamRegistrationResultDTO.class, HttpStatus.OK);
        assertThat(result.notFoundStudents()).extracting(ExamUserDTO::registrationNumber).containsExactly(dto4.registrationNumber());
        assertThat(result.rejectedStaffUsers()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentsToExam_practiceExam() throws Exception {
        userUtilService.setRegistrationNumberOfUserAndSave(TEST_PREFIX + "student1", "1111111");

        StudentDTO studentDto1 = UserFactory.generateStudentDTOWithRegistrationNumber("1111111");
        List<StudentDTO> studentDTOS = List.of(studentDto1);
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/students", studentDTOS, ExamRegistrationResultDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentsToSupervisedSessionExam() throws Exception {
        userUtilService.setRegistrationNumberOfUserAndSave(TEST_PREFIX + "student1", "1111111");

        StudentDTO studentDto1 = UserFactory.generateStudentDTOWithRegistrationNumber("1111111");
        List<StudentDTO> studentDTOS = List.of(studentDto1);
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession1.getId() + "/students", studentDTOS,
                ExamRegistrationResultDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentsToSupervisedSessionExam_supervisedSessionEnded() throws Exception {
        userUtilService.setRegistrationNumberOfUserAndSave(TEST_PREFIX + "student1", "1111111");

        practiceExamWithSupervisedSession1.setStartDate(ZonedDateTime.now().minusHours(2));
        practiceExamWithSupervisedSession1.setEndDate(ZonedDateTime.now().minusHours(1));
        practiceExamWithSupervisedSession1.setWorkingTime(3600);
        examRepository.save(practiceExamWithSupervisedSession1);

        StudentDTO studentDto1 = UserFactory.generateStudentDTOWithRegistrationNumber("1111111");
        List<StudentDTO> studentDTOS = List.of(studentDto1);
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession1.getId() + "/students", studentDTOS,
                ExamRegistrationResultDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRemoveAllStudentsFromExam_practiceExam() throws Exception {
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/students", HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRemoveAllStudentsFromSupervisedSessionExam() throws Exception {
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession1.getId() + "/students", HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteStudentThatDoesNotExist() throws Exception {
        Exam exam = examUtilService.setupExamWithExerciseGroupsExercisesRegisteredStudents(TEST_PREFIX, course1, 1);
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students/nonExistingStudent", HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddAllRegisteredUsersToExam() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        Channel channel = examUtilService.addExamChannel(exam, "testchannel");

        // Remove student99 if they were accidentally enrolled by the prefix-based enrollment from a
        // previous @BeforeEach run (2nd-run persistence bug), so the baseline count is predictable.
        // Use addStudent (not createAndSaveUser) so student99 gets ROLE_USER authority — the
        // findAllByCourseIdAndCourseRolesInWithAuthorities query requires a LEFT JOIN FETCH on authorities.
        userUtilService.addStudent(TEST_PREFIX + "student99"); // not registered for the course
        User student99 = userUtilService.getUserByLogin(TEST_PREFIX + "student99");
        userUtilService.unenrollUserFromCourse(student99, course1);

        int numberOfStudentsInCourse = userCourseRoleTestRepository.findByCourse_IdAndRole(course1.getId(), CourseRole.STUDENT).size();

        userUtilService.enrollUserInCourse(student99, course1, CourseRole.STUDENT);
        userUtilService.setRegistrationNumberOfUserAndSave(student99, "1234");
        assertThat(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(student99.getId(), course1.getId(), CourseRole.STUDENT)).isTrue();

        var examUser99 = examUserRepository.findByExamIdAndUserId(exam.getId(), student99.getId());
        assertThat(examUser99).isEmpty();

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/register-course-students", null, HttpStatus.OK, null);

        exam = examRepository.findWithExamUsersById(exam.getId()).orElseThrow();
        examUser99 = examUserRepository.findByExamIdAndUserId(exam.getId(), student99.getId());

        // the course students + our custom student99
        assertThat(exam.getExamUsers()).hasSize(numberOfStudentsInCourse + 1);
        assertThat(exam.getExamUsers()).contains(examUser99.orElseThrow());
        verify(examAccessService).checkCourseAndExamAccessForInstructorElseThrow(course1.getId(), exam.getId());

        Channel channelFromDB = channelRepository.findChannelByExamId(exam.getId());
        assertThat(channelFromDB).isNotNull();
        assertThat(channelFromDB.getExam()).isEqualTo(exam);
        assertThat(channelFromDB.getName()).isEqualTo(channel.getName());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterCourseStudents_practiceExam() throws Exception {
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/register-course-students", null, HttpStatus.BAD_REQUEST, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterCourseStudents_supervisedSessionExam() throws Exception {
        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExamWithSupervisedSession1.getId() + "/register-course-students", null,
                HttpStatus.OK, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testIsUserRegisteredForExam() {
        var examUser = new ExamUser();
        examUser.setExam(exam1);
        examUser.setUser(student1);
        examUser = examUserRepository.save(examUser);
        exam1.addExamUser(examUser);
        final var exam = examRepository.save(exam1);
        final var isUserRegistered = examRegistrationService.isUserRegisteredForExam(exam.getId(), student1.getId());
        final var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        assertThat(isUserRegistered).isTrue();
        assertThat(examRegistrationService.isUserRegisteredForExam(exam.getId(), instructor.getId())).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterPlainStudentToExam_successful() throws Exception {
        var examUserDtoStudent1 = new StudentDTO(TEST_PREFIX + "student1", "", "", "", "");
        request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + exam1.getId() + "/students", List.of(examUserDtoStudent1),
                ExamRegistrationResultDTO.class, HttpStatus.OK);

        Exam storedExam = examRepository.findWithExamUsersById(exam1.getId()).orElseThrow();
        ExamUser examUser = examUserRepository.findByExamIdAndUserId(storedExam.getId(), student1.getId()).orElseThrow();

        assertThat(storedExam.getExamUsers()).contains(examUser);
    }

    // ExamRegistration Service - checkRegistrationOrRegisterStudentToPracticeExam
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckRegistrationOrRegisterStudentToPracticeExam_noPracticeExam() {
        assertThatThrownBy(
                () -> examRegistrationService.checkRegistrationOrRegisterStudentToPracticeExam(course1, exam1.getId(), userUtilService.getUserByLogin(TEST_PREFIX + "student1")))
                .isInstanceOf(BadRequestAlertException.class);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "student1", roles = "USER")
    void testCheckRegistrationOrRegisterStudentToPracticeExam_studentNotPartOfCourse() {
        assertThatThrownBy(
                () -> examRegistrationService.checkRegistrationOrRegisterStudentToPracticeExam(course1, exam1.getId(), userUtilService.getUserByLogin(OTHER_PREFIX + "student1")))
                .isInstanceOf(BadRequestAlertException.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckRegistrationOrRegisterStudentToPracticeExam_successfulRegistration() {
        Exam practiceExam = ExamFactory.generatePracticeExam(course1);
        practiceExam = examRepository.save(practiceExam);
        var examUser = new ExamUser();
        examUser.setExam(practiceExam);
        examUser.setUser(student1);
        examUser = examUserRepository.save(examUser);
        practiceExam.addExamUser(examUser);
        practiceExam = examRepository.save(practiceExam);
        examRegistrationService.checkRegistrationOrRegisterStudentToPracticeExam(course1, practiceExam.getId(), student1);
        Exam practiceExamReloaded = examRepository.findByIdWithExamUsersElseThrow(practiceExam.getId());
        assertThat(practiceExamReloaded.getExamUsers()).contains(examUser);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCheckRegistrationOrRegisterStudentToPracticeExam_concurrentRequestsRegisterTheStudentOnce() throws Exception {
        Exam practiceExam = examRepository.save(ExamFactory.generatePracticeExam(course1));
        var startTogether = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Callable<Void> register = () -> {
                startTogether.await();
                examRegistrationService.checkRegistrationOrRegisterStudentToPracticeExam(course1, practiceExam.getId(), student1);
                return null;
            };
            // Both requests of the same student must succeed, even if the second one inserts its row after the first one
            for (Future<Void> result : executor.invokeAll(List.of(register, register))) {
                result.get();
            }
        }

        assertThat(examUserRepository.findAllByExamId(practiceExam.getId())).hasSize(1);
        assertThat(examRegistrationService.isUserRegisteredForExam(practiceExam.getId(), student1.getId())).isTrue();
    }

    @Test
    void testExamUserIsUniquePerExamAndStudent() {
        var registration = new ExamUser();
        registration.setExam(exam1);
        registration.setUser(student1);
        examUserRepository.save(registration);

        var duplicate = new ExamUser();
        duplicate.setExam(exam1);
        duplicate.setUser(student1);
        assertThatThrownBy(() -> examUserRepository.save(duplicate)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(examUserRepository.findAllByExamId(exam1.getId())).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterStaffInExam_rejectedButRealStudentRegistered() throws Exception {
        var savedExam = examUtilService.addExam(course1);

        userUtilService.setRegistrationNumberOfUserAndSave(TEST_PREFIX + "student1", "2000001");
        userUtilService.setRegistrationNumberOfUserAndSave(TEST_PREFIX + "editor1", "2000002");
        userUtilService.setRegistrationNumberOfUserAndSave(TEST_PREFIX + "tutor1", "2000003");

        var studentDto = UserFactory.generateStudentDTOWithRegistrationNumber("2000001");
        var editorDto = UserFactory.generateStudentDTOWithRegistrationNumber("2000002");
        var tutorDto = UserFactory.generateStudentDTOWithRegistrationNumber("2000003");

        ExamRegistrationResultDTO result = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + savedExam.getId() + "/students",
                List.of(studentDto, editorDto, tutorDto), ExamRegistrationResultDTO.class, HttpStatus.OK);

        assertThat(result.rejectedStaffUsers()).extracting(ExamUserDTO::registrationNumber).containsExactlyInAnyOrder("2000002", "2000003");
        assertThat(result.notFoundStudents()).isNullOrEmpty();

        Exam storedExam = examRepository.findWithExamUsersById(savedExam.getId()).orElseThrow();
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var editor = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        assertThat(examUserRepository.findByExamIdAndUserId(storedExam.getId(), student.getId())).isPresent();
        assertThat(examUserRepository.findByExamIdAndUserId(storedExam.getId(), editor.getId())).isEmpty();
        assertThat(examUserRepository.findByExamIdAndUserId(storedExam.getId(), tutor.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRegisterCourseStudents_doesNotRegisterStaff() throws Exception {
        Exam exam = examUtilService.addExam(course1);
        examUtilService.addExamChannel(exam, "staff-filter-channel");

        // user holding BOTH the STUDENT and the EDITOR course role, so the student lookup returns them but they must be rejected as staff
        User dualRole = userUtilService.createAndSaveUser(TEST_PREFIX + "dualrole");
        userUtilService.enrollUserInCourse(dualRole, course1, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(dualRole, course1, CourseRole.EDITOR);

        request.postWithoutLocation("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/register-course-students", null, HttpStatus.OK, null);

        exam = examRepository.findWithExamUsersById(exam.getId()).orElseThrow();
        assertThat(examUserRepository.findByExamIdAndUserId(exam.getId(), dualRole.getId())).isEmpty();

        // a normal course student is still registered
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(examUserRepository.findByExamIdAndUserId(exam.getId(), student1.getId())).isPresent();
    }

    private void assertBatchedRegistrationReads() {
        var reads = queryInterceptor.getStatements().stream().filter(sql -> sql.startsWith("select ") && !sql.contains(" from lti_platform_configuration ")).toList();
        assertThat(reads).hasSizeLessThanOrEqualTo(10);
        assertThat(reads).filteredOn(sql -> sql.contains(" from exam_user ")).hasSize(1);
        assertThat(reads).noneMatch(sql -> sql.contains(" from jhi_user ") && sql.contains(".id=?"));
    }
}
