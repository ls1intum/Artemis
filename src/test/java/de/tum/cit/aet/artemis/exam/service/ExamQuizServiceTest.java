package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.spy;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.repository.ExerciseGroupRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionBeforeEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.exception.QuizEvaluationException;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizExerciseTestRepository;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizSubmissionTestRepository;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizSubmissionRequests;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class ExamQuizServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "eqservicetest";

    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private StudentExamService studentExamService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private QuizSubmissionTestRepository quizSubmissionRepository;

    @Autowired
    private QuizExerciseTestRepository quizExerciseTestRepository;

    @Autowired
    private ExerciseGroupRepository exerciseGroupRepository;

    @Autowired
    private QuizExerciseService quizExerciseService;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    private QuizExercise quizExercise;

    private Course course;

    private Exam exam;

    private ExerciseGroup exerciseGroup;

    private static final int NUMBER_OF_STUDENTS = 6;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, 1, 0, 1);
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam = examUtilService.addExamWithExerciseGroup(course, true);
        exam.setStartDate(ZonedDateTime.now().minusHours(1));
        exam.setEndDate(ZonedDateTime.now().plusHours(1));
        exam.setWorkingTime(2 * 60 * 60);
        exam.setNumberOfExercisesInExam(1);
        exerciseGroup = exam.getExerciseGroups().getFirst();

        quizExercise = QuizExerciseFactory.createQuizForExam(exerciseGroup);
        exerciseGroup.addExercise(quizExercise);

        // Add an instructor who is not in the course
        userUtilService.createAndSaveUser(OTHER_PREFIX + "instructor6");

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void evaluateQuiz_asTutor_PreAuth_forbidden() throws Exception {
        evaluateQuiz_authorization_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void evaluateQuiz_asStudent_PreAuth_forbidden() throws Exception {
        evaluateQuiz_authorization_forbidden();
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor6", roles = "USER")
    void evaluateQuiz_asInstructorNotInCourse_forbidden() throws Exception {
        evaluateQuiz_authorization_forbidden();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void evaluateQuiz_authorization_forbidden() throws Exception {
        exam = examRepository.save(exam);
        exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
        quizExercise = quizExerciseService.save(quizExercise);

        request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(), Integer.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void evaluateQuiz_practiceExam_forbidden() throws Exception {
        exam.setExamMode(ExamMode.PRACTICE);
        exam.setEndDate(ZonedDateTime.now().minusMinutes(30));
        exam = examRepository.save(exam);
        exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
        quizExercise = quizExerciseService.save(quizExercise);

        request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(), Integer.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void evaluateQuiz_notOver_badRequest() throws Exception {
        exam = examRepository.save(exam);
        exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
        quizExercise = quizExerciseService.save(quizExercise);

        request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(), Integer.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void evaluateQuiz() throws Exception {
        prepareQuizSubmissions();

        queryInterceptor.startQueryCount();
        Integer numberOfEvaluatedExercises = request.postWithResponseBody(
                "/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(), Integer.class, HttpStatus.OK);

        assertThat(numberOfEvaluatedExercises).isEqualTo(1);

        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from quiz_question ") && sql.endsWith(".id=?"));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ") && sql.contains(" from submission ") && sql.contains("submitted_answer"))
                .hasSizeLessThanOrEqualTo(1);

        checkEvaluationResults(quizExercise);

        studentExamRepository.deleteAllInBatch(studentExamRepository.findByExamId(exam.getId()));

        // Make sure delete also works if so many objects have been created before
        request.delete("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam.getId());
        assertThat(examRepository.findById(exam.getId())).isEmpty();
        assertThat(quizExerciseTestRepository.findById(quizExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void evaluateQuizWithNoSubmissions() throws Exception {
        exam = examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, NUMBER_OF_STUDENTS);

        exerciseGroup.setExam(exam);
        exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
        exam.setExerciseGroups(List.of(exerciseGroup));
        quizExercise.setExerciseGroup(exerciseGroup);
        quizExercise = quizExerciseService.save(quizExercise);
        exerciseGroup.setExercises(Set.of(quizExercise));

        assertThat(studentExamService.generateStudentExams(exam)).hasSize(NUMBER_OF_STUDENTS);
        assertThat(studentExamRepository.findByExamId(exam.getId())).hasSize(NUMBER_OF_STUDENTS);

        // add participations with no submissions
        for (int i = 0; i < NUMBER_OF_STUDENTS; i++) {
            final var user = userUtilService.getUserByLogin(TEST_PREFIX + "student" + (i + 1));
            var participation = new StudentParticipation();
            participation.setExercise(quizExercise);
            participation.setParticipant(user);
            participation.setInitializationDate(ZonedDateTime.now());
            participation.setInitializationState(InitializationState.INITIALIZED);
            studentParticipationRepository.save(participation);
        }

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // All exams should be over before evaluation
        for (StudentExam studentExam : studentExamRepository.findByExamId(exam.getId())) {
            studentExam.setWorkingTime(0);
            studentExamRepository.save(studentExam);
        }

        Integer numberOfEvaluatedExercises = request.postWithResponseBody(
                "/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(), Integer.class, HttpStatus.OK);

        assertThat(numberOfEvaluatedExercises).isEqualTo(1);

        studentExamRepository.deleteAllInBatch(studentExamRepository.findByExamId(exam.getId()));

        // Make sure delete also works if so many objects have been created before
        request.delete("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam.getId());
        assertThat(examRepository.findById(exam.getId())).isEmpty();
        assertThat(quizExerciseTestRepository.findById(quizExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void evaluateQuizWithMultipleSubmissions() throws Exception {
        exam = examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, NUMBER_OF_STUDENTS);

        exerciseGroup.setExam(exam);
        exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
        exam.setExerciseGroups(List.of(exerciseGroup));
        quizExercise.setExerciseGroup(exerciseGroup);
        quizExercise = quizExerciseService.save(quizExercise);
        exerciseGroup.setExercises(Set.of(quizExercise));

        assertThat(studentExamService.generateStudentExams(exam)).hasSize(NUMBER_OF_STUDENTS);
        assertThat(studentExamRepository.findByExamId(exam.getId())).hasSize(NUMBER_OF_STUDENTS);
        assertThat(studentExamService.startExercises(exam.getId()).join()).isEqualTo(NUMBER_OF_STUDENTS);

        for (int i = 0; i < NUMBER_OF_STUDENTS; i++) {
            final var user = userUtilService.getUserByLogin(TEST_PREFIX + "student" + (i + 1));
            userUtilService.changeUser(user.getLogin());
            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i + 1, true, ZonedDateTime.now());
            request.put("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/exam", QuizSubmissionRequests.of(quizSubmission), HttpStatus.OK);

            // add another submission manually to trigger multiple submission branch of evaluateQuizSubmission
            final var studentParticipation = studentParticipationRepository.findWithEagerSubmissionsByExerciseIdAndStudentIdAndTestRun(quizExercise.getId(), user.getId(), false)
                    .orElseThrow();
            QuizSubmission quizSubmission2 = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i + 1, true, ZonedDateTime.now());
            quizSubmission2.setParticipation(studentParticipation);
            quizSubmissionRepository.save(quizSubmission2);
        }

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // All exams should be over before evaluation
        for (StudentExam studentExam : studentExamRepository.findByExamId(exam.getId())) {
            studentExam.setWorkingTime(0);
            studentExamRepository.save(studentExam);
        }

        Integer numberOfEvaluatedExercises = request.postWithResponseBody(
                "/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(), Integer.class, HttpStatus.OK);

        assertThat(numberOfEvaluatedExercises).isEqualTo(1);

        checkEvaluationResults(quizExercise);

        studentExamRepository.deleteAllInBatch(studentExamRepository.findByExamId(exam.getId()));

        // Make sure delete also works if so many objects have been created before
        request.delete("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam.getId());
        assertThat(examRepository.findById(exam.getId())).isEmpty();
        assertThat(quizExerciseTestRepository.findById(quizExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void evaluateQuiz_twice() throws Exception {
        prepareQuizSubmissions();

        Integer numberOfEvaluatedExercises = request.postWithResponseBody(
                "/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises", Optional.empty(), Integer.class, HttpStatus.OK);

        assertThat(numberOfEvaluatedExercises).isEqualTo(1);

        // Evaluate quiz twice
        numberOfEvaluatedExercises = request.postWithResponseBody("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId() + "/student-exams/evaluate-quiz-exercises",
                Optional.empty(), Integer.class, HttpStatus.OK);

        assertThat(numberOfEvaluatedExercises).isEqualTo(1);

        checkEvaluationResults(quizExercise);

        studentExamRepository.deleteAllInBatch(studentExamRepository.findByExamId(exam.getId()));

        // Make sure delete also works if so many objects have been created before
        request.delete("/api/exam/courses/" + course.getId() + "/exams/" + exam.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExamDeletion(exam.getId());
        assertThat(examRepository.findById(exam.getId())).isEmpty();
        assertThat(quizExerciseTestRepository.findById(quizExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void concurrentEvaluationsOfTheSameBatchCreateOneResultPerSubmission() throws Exception {
        prepareQuizSubmissions();
        var ids = quizSubmissionRepository.findEvaluationCandidates(quizExercise.getId());
        assertThat(ids).hasSize(NUMBER_OF_STUDENTS);
        var ready = new CyclicBarrier(2);
        Callable<Integer> evaluate = () -> {
            var quiz = quizExerciseTestRepository.findByIdWithQuestionsElseThrow(quizExercise.getId());
            ready.await(30, TimeUnit.SECONDS);
            return quizSubmissionRepository.evaluateBatch(quiz, ids);
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(evaluate);
            var second = executor.submit(evaluate);
            assertThat(List.of(first.get(60, TimeUnit.SECONDS), second.get(60, TimeUnit.SECONDS))).containsExactlyInAnyOrder(NUMBER_OF_STUDENTS, 0);
        }
        checkEvaluationResults(quizExercise);
        assertThat(quizSubmissionRepository.findEvaluationCandidates(quizExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void scoringFailureRollsBackTheEntireBatchBeforeRetry() throws Exception {
        prepareQuizSubmissions();
        var ids = quizSubmissionRepository.findEvaluationCandidates(quizExercise.getId());
        var quiz = quizExerciseTestRepository.findByIdWithQuestionsElseThrow(quizExercise.getId());
        var failingQuiz = spy(quiz);
        doCallRealMethod().doThrow(new IllegalArgumentException("Invalid answer")).when(failingQuiz).getScoreForSubmission(any(QuizSubmission.class));

        assertThatThrownBy(() -> quizSubmissionRepository.evaluateBatch(failingQuiz, ids)).isInstanceOf(QuizEvaluationException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(quizSubmissionRepository.findEvaluationCandidates(quiz.getId())).containsExactlyElementsOf(ids);
        assertThat(quizSubmissionRepository.evaluateBatch(quiz, ids)).isEqualTo(NUMBER_OF_STUDENTS);
        checkEvaluationResults(quiz);
    }

    private void prepareQuizSubmissions() throws Exception {
        exam = examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, NUMBER_OF_STUDENTS);

        exerciseGroup.setExam(exam);
        exerciseGroup = exerciseGroupRepository.save(exerciseGroup);
        exam.setExerciseGroups(List.of(exerciseGroup));
        quizExercise.setExerciseGroup(exerciseGroup);
        quizExercise = quizExerciseService.save(quizExercise);
        exerciseGroup.setExercises(Set.of(quizExercise));

        assertThat(studentExamService.generateStudentExams(exam)).hasSize(NUMBER_OF_STUDENTS);
        assertThat(studentExamRepository.findByExamId(exam.getId())).hasSize(NUMBER_OF_STUDENTS);
        assertThat(studentExamService.startExercises(exam.getId()).join()).isEqualTo(NUMBER_OF_STUDENTS);

        for (int i = 0; i < NUMBER_OF_STUDENTS; i++) {
            userUtilService.changeUser(TEST_PREFIX + "student" + (i + 1));
            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i + 1, true, ZonedDateTime.now());
            var saved = assertThatDb(() -> request.putWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/exam",
                    QuizSubmissionRequests.of(quizSubmission), QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK)).hasBeenCalledAtMostTimes(15);
            assertThat(saved.submittedAnswers()).hasSize(3);
            assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from quiz_question ") && sql.endsWith(".id=?"));
        }

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // All exams should be over before evaluation
        for (StudentExam studentExam : studentExamRepository.findByExamId(exam.getId())) {
            studentExam.setWorkingTime(0);
            studentExamRepository.save(studentExam);
        }
    }

    private void checkEvaluationResults(QuizExercise quizExercise) {
        var participations = studentParticipationRepository.findByExerciseIdAndTestRunWithEagerSubmissionsResult(quizExercise.getId(), false);
        assertThat(participations).hasSize(NUMBER_OF_STUDENTS);
        long resultCount = participations.stream().flatMap(participation -> participation.getSubmissions().stream()).flatMap(submission -> submission.getResults().stream())
                .count();
        assertThat(resultCount).isEqualTo(NUMBER_OF_STUDENTS);
        double questionScore = quizExercise.getQuizQuestions().stream().mapToDouble(question -> question.getPoints()).sum();
        assertThat(quizExercise.getMaxPoints()).isEqualTo(questionScore);
    }
}
