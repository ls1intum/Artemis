package de.tum.cit.aet.artemis.exam;

import static java.time.ZonedDateTime.now;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUpdateDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.service.ExamService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamUserTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationDeletionService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseParticipationUtilService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

class PracticeExamIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "testexamintegration";

    /** Student not enrolled in either test course; exercises the wrong-course branches. */
    private static final String OTHER_PREFIX = "testexamintegrationother";

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private ExamUserTestRepository examUserRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    ChannelRepository channelRepository;

    @Autowired
    private ExamService examService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ProgrammingExerciseParticipationUtilService programmingExerciseParticipationUtilService;

    @Autowired
    private ResultTestRepository resultRepository;

    @Autowired
    private ParticipationService participationService;

    @Autowired
    private StudentParticipationTestRepository participationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ParticipationDeletionService participationDeletionService;

    private Course course1;

    private Course course2;

    private Exam practiceExam1;

    private static final int NUMBER_OF_STUDENTS = 1;

    private static final int NUMBER_OF_TUTORS = 1;

    private User student1;

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void practiceScoresLoadRepeatedAttemptsTogether() {
        var exam = examUtilService.addExerciseGroupsAndExercisesToExam(practiceExam1, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var attempts = new ArrayList<Long>();
        var participations = new ArrayList<Long>();
        var answers = List.of("", "\t\n\u2003", "\u00a0", "answer");
        for (int i = 0; i < answers.size(); i++) {
            var participation = participationService.startExercise(exercise, student1, true, false);
            var text = (TextSubmission) participation.findLatestSubmission().orElseThrow();
            text.setText(answers.get(i));
            submissionRepository.save(text);
            var attempt = examUtilService.addStudentExamForPracticeExam(exam, student1);
            attempt.setExercises(List.of(exercise));
            attempt.setStudentParticipations(Set.of(participation));
            studentExamRepository.save(attempt);
            attempts.add(attempt.getId());
            participations.add(participation.getId());
        }
        var rows = participationRepository.findPracticeExamSubmissionScores(attempts);
        assertThat(rows).hasSize(4).allSatisfy(row -> {
            assertThat(row.participationId()).isEqualTo(participations.get(attempts.indexOf(row.attemptId())));
            assertThat(row.submissionId()).isNotNull();
            assertThat(row.hasText()).isEqualTo(!answers.get(attempts.indexOf(row.attemptId())).isBlank());
        });
        queryInterceptor.startQueryCount();
        assertThat(examService.calculateExamScores(exam.getId()).studentResults()).hasSizeGreaterThanOrEqualTo(4);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("student_exam_participation") && sql.contains("submission_date")).hasSize(1);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = AssessmentType.class, names = { "AUTOMATIC", "SEMI_AUTOMATIC" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorAndStudentSeeTheSameGradeOfAProgrammingExercise(@Nullable AssessmentType storedType) throws Exception {
        var exam = examUtilService.addExerciseGroupsAndExercisesToExam(practiceExam1, false);
        var exerciseGroup = exam.getExerciseGroups().getFirst();
        exerciseGroup.setExercises(new HashSet<>());
        var newExercise = ProgrammingExerciseFactory.generateProgrammingExerciseForExam(exerciseGroup);
        newExercise.setAssessmentType(storedType);
        var exercise = programmingExerciseParticipationUtilService.storeWithParticipations(newExercise, ProgrammingExerciseFactory.generateDefaultBuildConfig());
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, student1.getLogin());
        var newSubmission = new ProgrammingSubmission();
        newSubmission.setSubmitted(true);
        newSubmission.setSubmissionDate(ZonedDateTime.now());
        var submission = programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(exercise, newSubmission, student1.getLogin(), TEST_PREFIX + "instructor1",
                AssessmentType.AUTOMATIC, true);
        resultRepository.save(submission.getLatestResult().rated(true));
        var attempt = examUtilService.addStudentExamForPracticeExam(exam, student1);
        attempt.setExercises(List.of(exercise));
        attempt.setStudentParticipations(Set.of(participation));
        attempt.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(attempt);
        String url = "/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/student-exams/" + attempt.getId();

        var gradeForInstructor = request.get(url, HttpStatus.OK, StudentExamWithGradeDTO.class);
        userUtilService.changeUser(student1.getLogin());
        var gradeForStudent = request.get(url + "/grade-summary", HttpStatus.OK, StudentExamWithGradeDTO.class);

        // a practice exam counts only the exercises that are assessed automatically, which is the default if no type is stored
        double expectedPoints = storedType == AssessmentType.SEMI_AUTOMATIC ? 0 : exercise.getMaxPoints() / 2;
        assertThat(gradeForInstructor.studentResult().overallPointsAchieved()).isEqualTo(expectedPoints);
        assertThat(gradeForStudent.studentResult().overallPointsAchieved()).isEqualTo(expectedPoints);
        assertThat(gradeForInstructor.achievedPointsPerExercise()).isEqualTo(gradeForStudent.achievedPointsPerExercise());
        assertThat(gradeForInstructor.maxPoints()).isEqualTo(gradeForStudent.maxPoints());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingAParticipationRemovesItFromItsAttempt() {
        var exam = examUtilService.addExerciseGroupsAndExercisesToExam(practiceExam1, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var deleted = participationService.startExercise(exercise, student1, true, false);
        var kept = participationService.startExercise(exercise, student1, true, false);
        var attempt = examUtilService.addStudentExamForPracticeExam(exam, student1);
        attempt.setStudentParticipations(Set.of(deleted, kept));
        studentExamRepository.save(attempt);

        participationDeletionService.delete(deleted.getId());

        assertThat(studentExamRepository.findWithStudentParticipationsById(attempt.getId()).orElseThrow().getStudentParticipations()).containsExactly(kept);
        assertThat(studentExamRepository.isSubmitted(deleted.getId())).isEmpty();
    }

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, NUMBER_OF_TUTORS, 0, 1);
        userUtilService.addUsers(OTHER_PREFIX, 1, 0, 0, 0); // outsider student — never enrolled in either course

        course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);

        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        practiceExam1 = examUtilService.addPracticeExam(course1);
        examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void restartingPracticeExerciseFinishesOnlyPreviousAttemptsAndReturnsTheNewSubmission() {
        var exam = examUtilService.addExerciseGroupsAndExercisesToExam(practiceExam1, false);
        var exercise = exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        var first = participationService.startExercise(exercise, student1, true, false);
        var second = participationService.startExercise(exercise, student1, true, false);
        var testRun = participationService.startExercise(exercise, student1, true, true);

        assertThat(first.getAttempt()).isZero();
        assertThat(second.getAttempt()).isOne();
        assertThat(testRun.getAttempt()).isEqualTo(2);
        assertThat(second.getSubmissions()).singleElement().satisfies(submission -> {
            assertThat(submission.getId()).isNotNull();
            assertThat(submission.getParticipation().getId()).isEqualTo(second.getId());
        });
        assertThat(participationRepository.findByIdElseThrow(first.getId()).getInitializationState()).isEqualTo(InitializationState.FINISHED);
        assertThat(participationRepository.findByIdElseThrow(second.getId()).getInitializationState()).isEqualTo(InitializationState.FINISHED);
        var savedTestRun = participationRepository.findByIdElseThrow(testRun.getId());
        assertThat(savedTestRun.isTestRun()).isTrue();
        assertThat(savedTestRun.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGenerateStudentExams_practiceExam() throws Exception {
        request.postListWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/generate-student-exams", Optional.empty(),
                StudentExamDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGenerateMissingStudentExams_practiceExam() throws Exception {
        request.postListWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/generate-missing-student-exams", Optional.empty(),
                StudentExamDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGenerateStudentExams_practiceExam_asStudent_forbidden() throws Exception {
        // the 400 for test exams is reserved for instructors, otherwise anyone could tell test exams from real ones
        request.postListWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/generate-student-exams", Optional.empty(),
                StudentExamDTO.class, HttpStatus.FORBIDDEN);
        request.postListWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/generate-missing-student-exams", Optional.empty(),
                StudentExamDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEvaluateQuizExercises_practiceExam() throws Exception {
        request.post("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePracticeExam_asInstructor() throws Exception {
        // Test the creation of a test exam
        Exam examA = ExamFactory.generatePracticeExam(course1);
        URI examUri = request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examA), HttpStatus.CREATED);
        ExamDTO savedExam = request.get(String.valueOf(examUri), HttpStatus.OK, ExamDTO.class);

        Channel channelFromDB = channelRepository.findChannelByExamId(savedExam.id());
        assertThat(channelFromDB).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePracticeExam_asInstructor_failsWithVisibleDateEqualsStartDate() throws Exception {
        Exam examB = ExamFactory.generatePracticeExam(course1);
        examB.setVisibleDate(examB.getStartDate());
        request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examB), HttpStatus.BAD_REQUEST);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePracticeExam_asInstructor_badRequestWithWorkingTimeGreaterThanWorkingWindow() throws Exception {
        // Test for bad request, where workingTime is greater than difference between StartDate and EndDate
        Exam examC = ExamFactory.generatePracticeExam(course1);
        examC.setWorkingTime(5000);
        request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examC), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePracticeExam_asInstructor_badRequestWithWorkingTimeSetToZero() throws Exception {
        // Test for bad request, if the working time is 0
        Exam examD = ExamFactory.generatePracticeExam(course1);
        examD.setWorkingTime(0);
        request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examD), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePracticeExam_asInstructor_attendanceCheckTurnedOn() throws Exception {
        // Test for bad request if the attendance check is turned on
        Exam examD = ExamFactory.generatePracticeExam(course1);
        examD.setExamWithAttendanceCheck(true);
        request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examD), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePracticeExam_asInstructor_practiceExam_CorrectionRoundViolation() throws Exception {
        Exam exam = ExamFactory.generatePracticeExam(course1);
        exam.setNumberOfCorrectionRoundsInExam(1);
        request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(exam), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePracticeExam_asInstructor_realExam_CorrectionRoundViolation() throws Exception {
        Exam exam = ExamFactory.generateExam(course1);
        exam.setNumberOfCorrectionRoundsInExam(0);
        request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(exam), HttpStatus.BAD_REQUEST);

        exam.setNumberOfCorrectionRoundsInExam(3);
        request.post("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(exam), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdatePracticeExam_asInstructor_withExamModeChanged() throws Exception {
        // The Exam-Mode should not be changeable with a PUT / update operation, a CONFLICT should be returned instead
        // Case 1: test exam should be updated to real exam
        Exam examA = ExamFactory.generatePracticeExam(course1);
        ExamDTO responseA = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examA), ExamDTO.class, HttpStatus.CREATED);
        Exam createdExamA = examRepository.findByIdElseThrow(responseA.id());
        createdExamA.setNumberOfCorrectionRoundsInExam(1);
        createdExamA.setExamMode(ExamMode.REAL);
        request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(createdExamA), ExamDTO.class, HttpStatus.CONFLICT);

        // Case 2: real exam should be updated to test exam
        Exam examB = ExamFactory.generatePracticeExam(course1);
        examB.setNumberOfCorrectionRoundsInExam(1);
        examB.setExamMode(ExamMode.REAL);
        ExamDTO responseB = request.postWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(examB), ExamDTO.class, HttpStatus.CREATED);
        Exam createdExamB = examRepository.findByIdElseThrow(responseB.id());
        createdExamB.setExamMode(ExamMode.PRACTICE);
        createdExamB.setNumberOfCorrectionRoundsInExam(0);
        request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams", ExamUpdateDTO.of(createdExamB), ExamDTO.class, HttpStatus.CONFLICT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteStudentForPracticeExam_badRequest() throws Exception {
        // Create an exam with registered students
        Exam exam = examUtilService.setupExamWithExerciseGroupsExercisesRegisteredStudents(TEST_PREFIX, course1, 1);
        exam.setExamMode(ExamMode.PRACTICE);
        examRepository.save(exam);

        // Remove student1 from the exam
        request.delete("/api/exam/courses/" + course1.getId() + "/exams/" + exam.getId() + "/students/" + TEST_PREFIX + "student1", HttpStatus.BAD_REQUEST);
    }

    // ExamResource - getStudentExamForPracticeExamForStart
    @Test
    @WithMockUser(username = OTHER_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForStart_notRegisteredInCourse() throws Exception {
        request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/own-student-exam", null, String.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForStart_notVisible() throws Exception {
        practiceExam1.setVisibleDate(now().plusMinutes(60));
        practiceExam1 = examRepository.save(practiceExam1);

        request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/own-student-exam", null, StudentExamForConductionDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForStart_tooEarly() throws Exception {
        Exam practiceExam = examUtilService.addPracticeExam(course2);
        practiceExam.setStartDate(now().plusMinutes(10));
        practiceExam = examRepository.save(practiceExam);
        // the request fails because the exam start is 10 min in the future
        request.putWithResponseBody("/api/exam/courses/" + course2.getId() + "/exams/" + practiceExam.getId() + "/own-student-exam", null, StudentExamForConductionDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForStart_ExamDoesNotBelongToCourse() throws Exception {
        Exam practiceExam = examUtilService.addPracticeExam(course2);
        practiceExam.setStartDate(now().plusMinutes(4));
        practiceExam = examRepository.save(practiceExam);
        request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam.getId() + "/own-student-exam", null, StudentExamForConductionDTO.class,
                HttpStatus.CONFLICT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForStart_fetchExam_successful() throws Exception {
        var practiceExam = examUtilService.addPracticeExam(course2);
        practiceExam = examRepository.save(practiceExam);
        var examUser = new ExamUser();
        examUser.setExam(practiceExam);
        examUser.setUser(student1);
        examUser = examUserRepository.save(examUser);
        practiceExam.addExamUser(examUser);
        examRepository.save(practiceExam);
        var studentExam5 = examUtilService.addStudentExamForPracticeExam(practiceExam, student1);
        StudentExamForConductionDTO studentExamReceived = request.putWithResponseBody(
                "/api/exam/courses/" + course2.getId() + "/exams/" + practiceExam.getId() + "/own-student-exam", null, StudentExamForConductionDTO.class, HttpStatus.OK);
        assertThat(studentExamReceived.id()).isEqualTo(studentExam5.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForStart_ExamEnded() throws Exception {
        practiceExam1.setEndDate(ZonedDateTime.now().minusHours(5));
        examRepository.save(practiceExam1);

        request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/own-student-exam", null, StudentExamForConductionDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStudentExamForPracticeExamForStart_MultipleUnfinishedAttempts() throws Exception {
        examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);
        examUtilService.addStudentExamForPracticeExam(practiceExam1, student1);

        request.putWithResponseBody("/api/exam/courses/" + course1.getId() + "/exams/" + practiceExam1.getId() + "/own-student-exam", null, StudentExamForConductionDTO.class,
                HttpStatus.INTERNAL_SERVER_ERROR);
    }

    /**
     * Tests that students see their first correction points when the second correction is incomplete.
     * This test prevents Issue #4793
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testStudentSeesFirstCorrectionPointsWhenSecondCorrectionIncomplete() {
        // Setup test data
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Exam exam = examUtilService.setupExamWithTwoCorrectionRounds();
        ProgrammingExercise programmingExercise = examUtilService.setupProgrammingExerciseWithSecondCorrection(exam);
        StudentExam studentExam = examUtilService.setupStudentExamWithSubmission(exam, programmingExercise, student);
        participationUtilService.setupSubmissionWithTwoResults(programmingExercise, student);

        StudentExamWithGradeDTO studentGrade = examService.getStudentExamGradesForOwnerSummary(studentExam, true);
        assertThat(studentGrade).isNotNull();
        assertThat(studentGrade.studentExam().user().id()).isEqualTo(student.getId());
        // Verify the student sees the correct points from the first correction (8.0), not 0
        assertThat(studentGrade.studentResult().overallPointsAchieved()).isEqualTo(8.0);
    }
}
