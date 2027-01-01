package de.tum.cit.aet.artemis.quiz;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.dto.result.ResultAfterEvaluationWithSubmissionDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionFromStudentDTO;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.quiz.util.QuizSubmissionRequests;
import de.tum.cit.aet.artemis.quiz.web.QuizParticipationResource;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/**
 * Integration tests for {@link QuizParticipationResource}.
 * <p>
 * These tests guard the practice-vs-graded result lookup (issue #12955, PR #12972): practice participations use
 * unrated results, so the endpoint must not filter them out by {@code rated = true}, while graded participations must
 * still return only their rated result. Before the fix this endpoint had no test coverage, which is why the bug shipped.
 */
class QuizParticipationIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "quizparticipationtest";

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private QuizExerciseService quizExerciseService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ParticipationTestRepository participationRepository;

    @Autowired
    private JsonMapper objectMapper;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 0, 1);
    }

    @ParameterizedTest
    @CsvSource({ "false, false", "true, false", "true, true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void firstJoinAndRejoinBeforeSynchronizedQuizStarts(boolean persistedBatch, boolean scheduled) throws Exception {
        var quiz = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), QuizMode.SYNCHRONIZED);
        if (persistedBatch) {
            quiz.getQuizBatches().forEach(batch -> batch.setStartTime(scheduled ? ZonedDateTime.now().plusMinutes(10) : null));
        }
        else {
            quiz.setQuizBatches(Set.of());
        }
        quiz = quizExerciseService.save(quiz);
        String url = "/api/quiz/quiz-exercises/" + quiz.getId() + "/start-participation";

        queryInterceptor.startQueryCount();
        var first = request.postWithResponseBody(url, null, JsonNode.class, HttpStatus.OK);
        var reads = queryInterceptor.getStatements().stream().filter(sql -> sql.startsWith("select ")).toList();
        assertThat(reads).hasSizeLessThanOrEqualTo(7);
        assertThat(reads)
                .noneMatch(sql -> sql.contains(" quiz_question ") || sql.contains(" from quiz_batch ") || sql.contains(" from result ") || sql.contains(" from submission "));
        assertThat(first.path("quizQuestionsType").asString()).isEqualTo("before-quiz-start");
        assertThat(first.path("initializationState").asString()).isEqualTo("INITIALIZED");
        assertThat(first.path("exercise").has("quizQuestions")).isFalse();
        assertThat(first.at("/exercise/quizBatches").size()).isOne();
        assertThat(first.at("/exercise/quizBatches/0").has("id")).isEqualTo(persistedBatch);
        assertThat(first.at("/exercise/quizBatches/0").has("startTime")).isEqualTo(scheduled);
        assertThat(first.path("submissions").size()).isOne();
        assertThat(first.at("/submissions/0/id").asLong()).isPositive();
        assertThat(first.at("/submissions/0").has("submittedAnswers")).isFalse();

        var rejoin = request.postWithResponseBody(url, null, JsonNode.class, HttpStatus.OK);
        assertThat(rejoin.path("id")).isEqualTo(first.path("id"));
        assertThat(rejoin.path("student")).isEqualTo(first.path("student"));
        assertThat(rejoin.path("exercise")).isEqualTo(first.path("exercise"));
        assertThat(rejoin.path("submissions")).isEqualTo(first.path("submissions"));
        assertThat(rejoin.path("initializationState")).isEqualTo(first.path("initializationState"));
        assertThat(participationRepository.findByExerciseId(quiz.getId())).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejoinAfterSynchronizedQuizEndsRestoresGradedSubmission() throws Exception {
        var quiz = createEndedCourseQuiz();
        var participation = createParticipation(quiz, TEST_PREFIX + "student1", false);
        var submission = addSubmissionWithResult(participation, true, 80D, ZonedDateTime.now().minusMinutes(1));

        var rejoin = request.postWithResponseBody("/api/quiz/quiz-exercises/" + quiz.getId() + "/start-participation", null, JsonNode.class, HttpStatus.OK);

        assertThat(rejoin.path("quizQuestionsType").asString()).isEqualTo("after-quiz-end");
        assertThat(rejoin.at("/exercise/quizQuestions").size()).isEqualTo(3);
        assertThat(rejoin.at("/submissions/0/id").asLong()).isEqualTo(submission.getId());
        assertThat(rejoin.at("/submissions/0/results/0/score").asDouble()).isEqualTo(80D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejoinAfterSynchronizedQuizStartsRestoresAnswers() throws Exception {
        var quiz = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), QuizMode.SYNCHRONIZED);
        quiz.getQuizBatches().forEach(batch -> batch.setStartTime(null));
        quiz = quizExerciseService.save(quiz);
        String url = "/api/quiz/quiz-exercises/" + quiz.getId() + "/start-participation";
        var first = request.postWithResponseBody(url, null, JsonNode.class, HttpStatus.OK);

        quiz.getQuizBatches().forEach(batch -> batch.setStartTime(ZonedDateTime.now().minusSeconds(1)));
        quiz = quizExerciseService.save(quiz);
        var submission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quiz, 1, false, null);
        submission.setId(first.at("/submissions/0/id").asLong());
        var saved = request.postWithResponseBody("/api/quiz/exercises/" + quiz.getId() + "/submissions/live", QuizSubmissionRequests.of(submission), JsonNode.class, HttpStatus.OK);

        var rejoin = request.postWithResponseBody(url, null, JsonNode.class, HttpStatus.OK);
        assertThat(rejoin.path("quizQuestionsType").asString()).isEqualTo("live-quiz");
        assertThat(rejoin.at("/exercise/quizQuestions").size()).isEqualTo(3);
        assertThat(rejoin.at("/submissions/0/id")).isEqualTo(first.at("/submissions/0/id"));
        assertThat(rejoin.at("/submissions/0/submittedAnswers").size()).isEqualTo(3);
        assertThat(rejoin.at("/submissions/0/submittedAnswers").values()).containsExactlyInAnyOrderElementsOf(saved.path("submittedAnswers").values());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetParticipationResultForPracticeParticipationReturnsUnratedResult() throws Exception {
        QuizExercise quizExercise = createEndedCourseQuiz();
        StudentParticipation participation = createParticipation(quizExercise, TEST_PREFIX + "student1", true);
        addSubmissionWithResult(participation, false, 50D, ZonedDateTime.now().minusMinutes(1));

        String content = request.get(resultUrl(quizExercise, participation), HttpStatus.OK, String.class);
        JsonNode participationJson = objectMapper.readTree(content);
        assertThat(participationJson.get("quizQuestionsType").asString()).isEqualTo("after-quiz-end");

        JsonNode results = firstSubmissionResults(content);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).get("rated").asBoolean()).isFalse();
        assertThat(results.get(0).has("id")).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetParticipationResultForPracticeParticipationWithSubmissionIdReturnsUnratedResult() throws Exception {
        QuizExercise quizExercise = createEndedCourseQuiz();
        StudentParticipation participation = createParticipation(quizExercise, TEST_PREFIX + "student1", true);
        QuizSubmission submission = addSubmissionWithResult(participation, false, 50D, ZonedDateTime.now().minusMinutes(1));

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("submissionId", String.valueOf(submission.getId()));
        String content = request.get(resultUrl(quizExercise, participation), HttpStatus.OK, String.class, params);

        JsonNode results = firstSubmissionResults(content);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).get("rated").asBoolean()).isFalse();
        // a real (persisted) result is returned, not the empty fallback: the empty fallback also serializes rated=false
        // (primitive default) but carries no id/score, so these assertions are what actually guard against the bug.
        assertThat(results.get(0).has("id")).isTrue();
        assertThat(results.get(0).get("score").asDouble()).isEqualTo(50D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetParticipationResultForPracticeParticipationReturnsLatestAttempt() throws Exception {
        QuizExercise quizExercise = createEndedCourseQuiz();
        StudentParticipation participation = createParticipation(quizExercise, TEST_PREFIX + "student1", true);
        // an older and a newer practice attempt; the endpoint must return the most recent unrated result
        addSubmissionWithResult(participation, false, 40D, ZonedDateTime.now().minusMinutes(5));
        addSubmissionWithResult(participation, false, 80D, ZonedDateTime.now().minusMinutes(1));

        String content = request.get(resultUrl(quizExercise, participation), HttpStatus.OK, String.class);

        JsonNode results = firstSubmissionResults(content);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).get("rated").asBoolean()).isFalse();
        assertThat(results.get(0).get("score").asDouble()).isEqualTo(80D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetParticipationResultForGradedParticipationReturnsRatedResultIgnoringUnrated() throws Exception {
        QuizExercise quizExercise = createEndedCourseQuiz();
        StudentParticipation participation = createParticipation(quizExercise, TEST_PREFIX + "student1", false);
        QuizSubmission submission = new QuizSubmission();
        submission.setSubmitted(true);
        submission.setSubmissionDate(ZonedDateTime.now().minusMinutes(3));
        participationUtilService.addSubmission(participation, submission);
        // an (older) rated result plus a more recent unrated result on the same submission: graded must return the rated one
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusMinutes(2), submission, true, true, 90D);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusSeconds(30), submission, false, false, 10D);

        String content = request.get(resultUrl(quizExercise, participation), HttpStatus.OK, String.class);

        JsonNode results = firstSubmissionResults(content);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).get("rated").asBoolean()).isTrue();
        assertThat(results.get(0).get("score").asDouble()).isEqualTo(90D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSubmitForPracticeThenGetResultShowsUnratedResultWithAnswers() throws Exception {
        // End-to-end reproduction of the user-reported bug: submitting a practice attempt must yield a retrievable
        // result with submitted answers so the quiz view can render per-question correctness indicators.
        QuizExercise quizExercise = createEndedCourseQuiz();
        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        QuizSubmissionFromStudentDTO submissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        ResultAfterEvaluationWithSubmissionDTO practiceResult = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/practice", submissionDTO,
                ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.OK);
        assertThat(practiceResult).isNotNull();

        StudentParticipation participation = participationRepository.findByExerciseId(quizExercise.getId()).stream().map(StudentParticipation.class::cast)
                .filter(StudentParticipation::isTestRun).findFirst().orElseThrow();

        String content = request.get(resultUrl(quizExercise, participation), HttpStatus.OK, String.class);

        JsonNode json = objectMapper.readTree(content);
        JsonNode submissions = json.get("submissions");
        assertThat(submissions).isNotNull();
        assertThat(submissions).hasSize(1);
        JsonNode results = submissions.get(0).get("results");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).get("rated").asBoolean()).isFalse();
        // the empty fallback result also serializes rated=false, so assert a real persisted result is returned
        assertThat(results.get(0).has("id")).isTrue();
        assertThat(submissions.get(0).get("submittedAnswers").size()).isGreaterThan(0);
    }

    private QuizExercise createEndedCourseQuiz() {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(5), ZonedDateTime.now().minusMinutes(2),
                QuizMode.SYNCHRONIZED);
        quizExercise.setDuration(120);
        return quizExerciseService.save(quizExercise);
    }

    private StudentParticipation createParticipation(QuizExercise quizExercise, String login, boolean practice) {
        User student = userUtilService.getUserByLogin(login);
        StudentParticipation participation = new StudentParticipation();
        participation.setExercise(quizExercise);
        participation.setParticipant(student);
        participation.setInitializationState(InitializationState.FINISHED);
        participation.setInitializationDate(ZonedDateTime.now());
        participation.setPracticeMode(practice);
        return (StudentParticipation) participationRepository.save(participation);
    }

    private QuizSubmission addSubmissionWithResult(StudentParticipation participation, boolean rated, double score, ZonedDateTime completionDate) {
        QuizSubmission submission = new QuizSubmission();
        submission.setSubmitted(true);
        submission.setSubmissionDate(completionDate.minusSeconds(5));
        QuizSubmission savedSubmission = (QuizSubmission) participationUtilService.addSubmission(participation, submission);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, completionDate, savedSubmission, true, rated, score);
        return savedSubmission;
    }

    private String resultUrl(QuizExercise quizExercise, StudentParticipation participation) {
        return "/api/quiz/quiz-exercises/" + quizExercise.getId() + "/participations/" + participation.getId() + "/result";
    }

    private JsonNode firstSubmissionResults(String content) throws Exception {
        JsonNode json = objectMapper.readTree(content);
        JsonNode submissions = json.get("submissions");
        assertThat(submissions).isNotNull();
        assertThat(submissions).hasSize(1);
        return submissions.get(0).get("results");
    }
}
