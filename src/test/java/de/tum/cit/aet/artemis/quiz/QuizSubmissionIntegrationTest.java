package de.tum.cit.aet.artemis.quiz;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topic;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import jakarta.persistence.EntityManagerFactory;

import javax.sql.DataSource;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.AdditionalAnswers;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.dto.PagedSearchDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationManagementDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionVersionRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.quiz.domain.AnswerOption;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ScoringType;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSpot;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedText;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.compare.DnDMapping;
import de.tum.cit.aet.artemis.quiz.domain.compare.SAMapping;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchDTO;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchJoinDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseReEvaluateDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationWithQuestionsDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationWithSolutionsDTO;
import de.tum.cit.aet.artemis.quiz.dto.result.ResultAfterEvaluationWithSubmissionDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionBeforeEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionFromStudentDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromStudentDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedTextFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromStudentDTO;
import de.tum.cit.aet.artemis.quiz.exception.QuizSubmissionException;
import de.tum.cit.aet.artemis.quiz.service.QuizBatchService;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;
import de.tum.cit.aet.artemis.quiz.service.QuizSubmissionService;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizExerciseTestRepository;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizSubmissionTestRepository;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.quiz.util.QuizSubmissionRequests;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import liquibase.changelog.ChangeLogParameters;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;

class QuizSubmissionIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "quizsubmissiontest";

    private static final Logger log = LoggerFactory.getLogger(QuizSubmissionIntegrationTest.class);

    private static final int NUMBER_OF_STUDENTS = 4;

    private static final int NUMBER_OF_TUTORS = 1;

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private QuizExerciseService quizExerciseService;

    @Autowired
    private QuizExerciseTestRepository quizExerciseTestRepository;

    @Autowired
    private QuizSubmissionTestRepository quizSubmissionTestRepository;

    @Autowired
    private ResultTestRepository resultTestRepository;

    @Autowired
    private ParticipationTestRepository participationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private QuizBatchService quizBatchService;

    @Autowired
    private QuizSubmissionService quizSubmissionService;

    @Autowired
    private ParticipationService participationService;

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    ParticipationUtilService participationUtilService;

    @Autowired
    private ResultTestRepository resultRepository;

    @Autowired
    private PageableSearchUtilService pageableSearchUtilService;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private SubmissionVersionRepository submissionVersionRepository;

    @Autowired
    private JsonMapper objectMapper;

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, NUMBER_OF_TUTORS, 0, 1);
    }

    /**
     * The index that limits a participation to one open quiz submission exists on PostgreSQL only, MySQL support is deprecated and its run skips these cases.
     */
    private void assumePostgres() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assumeTrue(connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
    }

    @AfterEach
    @Override
    protected void resetSpyBeans() {
        super.resetSpyBeans();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testQuizSubmit_CalculateScore() {
        QuizExercise quizExercise = setupQuizExerciseParameters();
        quizExercise = quizExerciseService.save(quizExercise);

        QuizSubmission quizSubmission;

        // only half of the students submit
        for (int i = 1; i <= NUMBER_OF_STUDENTS / 2; i++) {
            quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i, false, null);
            quizSubmission.setSubmitted(true);
            participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student" + i);
            participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);
        }

        // check first half of the submissions
        assertThat(submissionRepository.countByExerciseIdSubmitted(quizExercise.getId())).isEqualTo(NUMBER_OF_STUDENTS / 2);

        for (int i = NUMBER_OF_STUDENTS / 2 + 1; i <= NUMBER_OF_STUDENTS; i++) {
            quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i, false, null);
            quizSubmission.setSubmitted(true);
            participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student" + i);
            participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);
        }

        // all submission are saved to the database
        assertThat(submissionRepository.countByExerciseIdSubmitted(quizExercise.getId())).isEqualTo(NUMBER_OF_STUDENTS);

        double questionScore = quizExercise.getQuizQuestions().stream().map(QuizQuestion::getPoints).reduce(0.0, Double::sum);
        assertThat(quizExercise.getMaxPoints()).isEqualTo(questionScore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testQuizSubmit_partial_points() {
        QuizExercise quizExercise = setupQuizExerciseParameters();
        // force getting partial points
        quizExercise.getQuizQuestions().getFirst().setScoringType(ScoringType.PROPORTIONAL_WITHOUT_PENALTY);
        quizExercise.getQuizQuestions().get(1).score(1d);
        quizExercise.getQuizQuestions().get(2).score(1d);
        quizExercise = quizExerciseService.save(quizExercise);

        MultipleChoiceQuestion mcQuestion = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        DragAndDropQuestion dndQuestion = (DragAndDropQuestion) quizExercise.getQuizQuestions().get(1);
        ShortAnswerQuestion saQuestion = (ShortAnswerQuestion) quizExercise.getQuizQuestions().get(2);

        List<QuizSubmission> submissions = new ArrayList<>();

        QuizSubmission student1Submission = new QuizSubmission();

        // student 1 achieves 1/4 points for the DnD question
        setupDragAndDropSubmission(dndQuestion, student1Submission, 1);
        // and 0.5 points for the SA question
        setupShortAnswerSubmission(saQuestion, student1Submission, 1);

        // in total, student 1 achieves 0.75 points -> rounded to 1 point
        student1Submission.submitted(true);
        student1Submission.submissionDate(null);
        submissions.add(student1Submission);

        QuizSubmission student2Submission = new QuizSubmission();

        // student 2 achieves 1/4 points for the DnD question
        setupDragAndDropSubmission(dndQuestion, student2Submission, 1);

        // in total, student 2 achieves 0.25 points -> rounded to 0 points
        student2Submission.submitted(true);
        student2Submission.submissionDate(null);
        submissions.add(student2Submission);

        QuizSubmission student3Submission = new QuizSubmission();
        var correctAnswerOption = mcQuestion.getAnswerOptions().stream().filter(AnswerOption::isIsCorrect).findFirst().orElseThrow();

        MultipleChoiceSubmittedAnswer student3mcAnswer = new MultipleChoiceSubmittedAnswer();
        student3mcAnswer.setQuizQuestion(mcQuestion);
        student3mcAnswer.addSelectedOptions(correctAnswerOption);

        // student 3 achieves 4 points for the MC question
        student3Submission.addSubmittedAnswers(student3mcAnswer);

        // and 1 point for the DnD question
        setupDragAndDropSubmission(dndQuestion, student3Submission, 3);
        // and 1 point for the SA question
        setupShortAnswerSubmission(saQuestion, student3Submission, 2);

        // in total, student 3 achieves 6 points
        student3Submission.submitted(true);
        student3Submission.submissionDate(null);
        submissions.add(student3Submission);

        for (int i = 0; i < 3; i++) {
            participationUtilService.addSubmission(quizExercise, submissions.get(i), TEST_PREFIX + "student" + (i + 1));
            participationUtilService.addResultToSubmission(submissions.get(i), AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(submissions.get(i)), true);
        }

        QuizExercise savedQuizExercise = quizExercise;
        List<Long> roundedScores = submissions.stream().map(savedQuizExercise::getScoreForSubmission)
                .map(score -> Math.round(savedQuizExercise.getOverallQuizPoints() * score / 100.0)).toList();
        assertThat(roundedScores).containsExactly(1L, 0L, 6L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldBackfillLegacyCompletionDateThroughMigrationWhenCalculatingStatisticsOnDemand() throws Exception {
        QuizExercise quizExercise = quizExerciseService.save(setupQuizExerciseParameters());
        ZonedDateTime submissionDate = ZonedDateTime.now().minusDays(1);
        QuizSubmission quizSubmission = createScoredSubmission(quizExercise, true, submissionDate);
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        Result legacyResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, null, quizSubmission, true, true, 100);
        resultRepository.flush();
        assertThat(legacyResult.getCompletionDate()).isNull();

        String pointStatisticsPath = "/api/quiz/quiz-exercises/" + quizExercise.getId() + "/statistics/points";
        JsonNode statisticsBeforeMigration = request.get(pointStatisticsPath, HttpStatus.OK, JsonNode.class).path("quizPointStatistic");
        assertThat(statisticsBeforeMigration.path("participantsRated").asInt()).isZero();

        executeResultCompletionDateBackfill();

        JsonNode statisticsAfterMigration = request.get(pointStatisticsPath, HttpStatus.OK, JsonNode.class).path("quizPointStatistic");
        assertThat(statisticsAfterMigration.path("participantsRated").asInt()).isOne();
        JsonNode fullPointCounter = findNodeByDouble(statisticsAfterMigration.path("pointCounters"), "points", quizExercise.getOverallQuizPoints());
        assertThat(fullPointCounter.path("ratedCounter").asInt()).isOne();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldUseLatestResultPerRatingAndTreatNullRatedAsUnratedWhenCalculatingStatisticsOnDemand() throws Exception {
        QuizExercise quizExercise = quizExerciseService.save(setupQuizExerciseParameters());
        ZonedDateTime tiedCompletionDate = ZonedDateTime.now().minusMinutes(1);

        QuizSubmission supersededSubmission = createScoredSubmission(quizExercise, false, tiedCompletionDate);
        participationUtilService.addSubmission(quizExercise, supersededSubmission, TEST_PREFIX + "student1");
        Result supersededResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, tiedCompletionDate, supersededSubmission, true, false, 0);

        QuizSubmission latestSubmission = createScoredSubmission(quizExercise, true, tiedCompletionDate);
        participationUtilService.addSubmission((StudentParticipation) supersededSubmission.getParticipation(), latestSubmission);
        Result latestResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, tiedCompletionDate, latestSubmission, true, false, 100);
        assertThat(latestResult.getId()).isGreaterThan(supersededResult.getId());

        QuizSubmission newerUnscoredSubmission = createScoredSubmission(quizExercise, false, tiedCompletionDate.plusSeconds(3));
        participationUtilService.addSubmission((StudentParticipation) latestSubmission.getParticipation(), newerUnscoredSubmission);
        Result newerUnscoredResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, tiedCompletionDate.plusSeconds(3), newerUnscoredSubmission, true,
                false, 0);
        newerUnscoredResult.score(null);
        resultRepository.saveAndFlush(newerUnscoredResult);

        QuizSubmission nullRatedSubmission = createScoredSubmission(quizExercise, false, tiedCompletionDate.plusSeconds(1));
        participationUtilService.addSubmission(quizExercise, nullRatedSubmission, TEST_PREFIX + "student2");
        Result nullRatedResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, tiedCompletionDate.plusSeconds(1), nullRatedSubmission, true, false, 0);
        assertThat(resultRepository.setRatedToNull(nullRatedResult.getId())).isOne();

        QuizSubmission ratedSubmission = createScoredSubmission(quizExercise, true, tiedCompletionDate.plusSeconds(2));
        participationUtilService.addSubmission(quizExercise, ratedSubmission, TEST_PREFIX + "student3");
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, tiedCompletionDate.plusSeconds(2), ratedSubmission, true, true, 100);

        QuizSubmission unansweredSubmission = new QuizSubmission();
        unansweredSubmission.setSubmitted(true);
        unansweredSubmission.setSubmissionDate(tiedCompletionDate.plusSeconds(3));
        participationUtilService.addSubmission(quizExercise, unansweredSubmission, TEST_PREFIX + "student4");
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, tiedCompletionDate.plusSeconds(3), unansweredSubmission, true, true, 0);

        String statisticsPath = "/api/quiz/quiz-exercises/" + quizExercise.getId() + "/statistics";
        JsonNode pointResponse = request.get(statisticsPath + "/points", HttpStatus.OK, JsonNode.class);
        JsonNode pointStatistic = pointResponse.path("quizPointStatistic");
        assertThat(pointStatistic.path("participantsRated").asInt()).isEqualTo(2);
        assertThat(pointStatistic.path("participantsUnrated").asInt()).isEqualTo(2);

        JsonNode zeroPointCounter = findNodeByDouble(pointStatistic.path("pointCounters"), "points", 0);
        assertThat(zeroPointCounter.path("ratedCounter").asInt()).isOne();
        assertThat(zeroPointCounter.path("unRatedCounter").asInt()).isOne();
        JsonNode fullPointCounter = findNodeByDouble(pointStatistic.path("pointCounters"), "points", quizExercise.getOverallQuizPoints());
        assertThat(fullPointCounter.path("ratedCounter").asInt()).isOne();
        assertThat(fullPointCounter.path("unRatedCounter").asInt()).isOne();

        MultipleChoiceQuestion multipleChoiceQuestion = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        JsonNode overviewResponse = request.get(statisticsPath + "/overview", HttpStatus.OK, JsonNode.class);
        assertThat(overviewResponse.path("participantsRated").asInt()).isEqualTo(2);
        JsonNode overviewQuestionStatistic = findNodeByLong(overviewResponse.path("quizQuestions"), "id", multipleChoiceQuestion.getId()).path("quizQuestionStatistic");
        assertThat(overviewQuestionStatistic.path("participantsRated").asInt()).isOne();
        assertThat(overviewQuestionStatistic.path("participantsUnrated").asInt()).isEqualTo(2);
        assertThat(overviewQuestionStatistic.path("ratedCorrectCounter").asInt()).isOne();
        assertThat(overviewQuestionStatistic.path("unRatedCorrectCounter").asInt()).isOne();

        JsonNode questionResponse = request.get(statisticsPath + "/questions/" + multipleChoiceQuestion.getId(), HttpStatus.OK, JsonNode.class);
        JsonNode questionStatistic = questionResponse.path("quizQuestionStatistic");
        AnswerOption correctAnswer = multipleChoiceQuestion.getAnswerOptions().stream().filter(AnswerOption::isIsCorrect).findFirst().orElseThrow();
        AnswerOption incorrectAnswer = multipleChoiceQuestion.getAnswerOptions().stream().filter(answer -> !answer.isIsCorrect()).findFirst().orElseThrow();
        JsonNode correctAnswerCounter = findNodeByLong(questionStatistic.path("answerCounters"), "answerId", correctAnswer.getId());
        assertThat(correctAnswerCounter.path("ratedCounter").asInt()).isOne();
        assertThat(correctAnswerCounter.path("unRatedCounter").asInt()).isOne();
        JsonNode incorrectAnswerCounter = findNodeByLong(questionStatistic.path("answerCounters"), "answerId", incorrectAnswer.getId());
        assertThat(incorrectAnswerCounter.path("ratedCounter").asInt()).isZero();
        assertThat(incorrectAnswerCounter.path("unRatedCounter").asInt()).isOne();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldIncludeCoursePracticeAndExcludeExamTestRunsWhenCalculatingStatisticsOnDemand() throws Exception {
        ZonedDateTime completionDate = ZonedDateTime.now().minusMinutes(1);
        QuizExercise coursePracticeQuizExercise = quizExerciseService.save(setupQuizExerciseParameters());
        QuizSubmission coursePracticeSubmission = createScoredSubmission(coursePracticeQuizExercise, true, completionDate);
        participationUtilService.addSubmission(coursePracticeQuizExercise, coursePracticeSubmission, TEST_PREFIX + "student1");
        StudentParticipation coursePracticeParticipation = (StudentParticipation) coursePracticeSubmission.getParticipation();
        coursePracticeParticipation.setTestRun(true);
        participationRepository.saveAndFlush(coursePracticeParticipation);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, completionDate, coursePracticeSubmission, true, true, 100);

        String courseStatisticsPath = "/api/quiz/quiz-exercises/" + coursePracticeQuizExercise.getId() + "/statistics";
        JsonNode coursePointStatistic = request.get(courseStatisticsPath + "/points", HttpStatus.OK, JsonNode.class).path("quizPointStatistic");
        assertThat(coursePointStatistic.path("participantsRated").asInt()).isOne();
        JsonNode courseOverview = request.get(courseStatisticsPath + "/overview", HttpStatus.OK, JsonNode.class);
        assertThat(courseOverview.path("participantsRated").asInt()).isOne();
        MultipleChoiceQuestion courseQuestion = (MultipleChoiceQuestion) coursePracticeQuizExercise.getQuizQuestions().getFirst();
        JsonNode courseQuestionStatistic = request.get(courseStatisticsPath + "/questions/" + courseQuestion.getId(), HttpStatus.OK, JsonNode.class).path("quizQuestionStatistic");
        assertThat(courseQuestionStatistic.path("participantsRated").asInt()).isOne();
        AnswerOption correctCourseAnswer = courseQuestion.getAnswerOptions().stream().filter(AnswerOption::isIsCorrect).findFirst().orElseThrow();
        JsonNode correctCourseAnswerCounter = findNodeByLong(courseQuestionStatistic.path("answerCounters"), "answerId", correctCourseAnswer.getId());
        assertThat(correctCourseAnswerCounter.path("ratedCounter").asInt()).isOne();

        ExerciseGroup exerciseGroup = examUtilService.addExerciseGroupWithExamAndCourse(true);
        userUtilService.addInstructorToCourse(TEST_PREFIX + "instructor1", exerciseGroup.getExam().getCourse());
        QuizExercise examQuizExercise = quizExerciseService.save(QuizExerciseFactory.createQuizForExam(exerciseGroup));
        QuizSubmission examQuizSubmission = createScoredSubmission(examQuizExercise, true, completionDate);
        participationUtilService.addSubmission(examQuizExercise, examQuizSubmission, TEST_PREFIX + "instructor1");
        StudentParticipation testRunParticipation = (StudentParticipation) examQuizSubmission.getParticipation();
        testRunParticipation.setTestRun(true);
        participationRepository.saveAndFlush(testRunParticipation);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, completionDate, examQuizSubmission, true, true, 100);

        String examStatisticsPath = "/api/quiz/quiz-exercises/" + examQuizExercise.getId() + "/statistics";
        JsonNode pointStatistic = request.get(examStatisticsPath + "/points", HttpStatus.OK, JsonNode.class).path("quizPointStatistic");
        assertThat(pointStatistic.path("participantsRated").asInt()).isZero();
        assertThat(pointStatistic.path("participantsUnrated").asInt()).isZero();
        for (JsonNode pointCounter : pointStatistic.path("pointCounters")) {
            assertThat(pointCounter.path("ratedCounter").asInt()).isZero();
            assertThat(pointCounter.path("unRatedCounter").asInt()).isZero();
        }

        MultipleChoiceQuestion examQuestion = (MultipleChoiceQuestion) examQuizExercise.getQuizQuestions().getFirst();
        JsonNode overviewResponse = request.get(examStatisticsPath + "/overview", HttpStatus.OK, JsonNode.class);
        assertThat(overviewResponse.path("participantsRated").asInt()).isZero();
        assertThat(overviewResponse.path("participantsUnrated").asInt()).isZero();
        JsonNode overviewQuestionStatistic = findNodeByLong(overviewResponse.path("quizQuestions"), "id", examQuestion.getId()).path("quizQuestionStatistic");
        assertThat(overviewQuestionStatistic.path("participantsRated").asInt()).isZero();
        assertThat(overviewQuestionStatistic.path("participantsUnrated").asInt()).isZero();
        assertThat(overviewQuestionStatistic.path("ratedCorrectCounter").asInt()).isZero();
        assertThat(overviewQuestionStatistic.path("unRatedCorrectCounter").asInt()).isZero();

        JsonNode questionStatistic = request.get(examStatisticsPath + "/questions/" + examQuestion.getId(), HttpStatus.OK, JsonNode.class).path("quizQuestionStatistic");
        assertThat(questionStatistic.path("participantsRated").asInt()).isZero();
        assertThat(questionStatistic.path("participantsUnrated").asInt()).isZero();
        for (JsonNode answerCounter : questionStatistic.path("answerCounters")) {
            assertThat(answerCounter.path("ratedCounter").asInt()).isZero();
            assertThat(answerCounter.path("unRatedCounter").asInt()).isZero();
        }
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student4", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizSubmitLiveMode_forbidden_notActive(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createQuiz(ZonedDateTime.now().plusSeconds(20), ZonedDateTime.now().plusSeconds(30), quizMode);
        quizExercise.setDuration(10);
        quizExercise = quizExerciseService.save(quizExercise);

        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.FORBIDDEN);
    }

    /**
     * A quiz of an exam is conducted through the exam, so the participation of a course quiz cannot be started for it, whoever asks and at any time.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testQuizStartParticipation_examQuiz_badRequest() throws Exception {
        QuizExercise examQuiz = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(30), ZonedDateTime.now().plusHours(1));

        request.postWithResponseBody("/api/quiz/quiz-exercises/" + examQuiz.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(participationRepository.findByExerciseId(examQuiz.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejoinRespectsAssignedBatchWhenAnotherBatchHasStarted() throws Exception {
        var quiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(1), ZonedDateTime.now().plusHours(1), QuizMode.SYNCHRONIZED);
        var assignedBatch = quizBatchService.save(QuizExerciseFactory.generateQuizBatch(quiz, ZonedDateTime.now().plusMinutes(10)));
        var submission = new QuizSubmission();
        submission.setQuizBatch(assignedBatch.getId());
        participationUtilService.addSubmission(quiz, submission, TEST_PREFIX + "student1");

        var rejoin = request.postWithResponseBody("/api/quiz/quiz-exercises/" + quiz.getId() + "/start-participation", null, JsonNode.class, HttpStatus.OK);

        assertThat(rejoin.at("/exercise/quizBatches/0/id").asLong()).isEqualTo(assignedBatch.getId());
        assertThat(rejoin.path("quizQuestionsType").asString()).isEqualTo("before-quiz-start");
        assertThat(rejoin.path("exercise").has("quizQuestions")).isFalse();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource
    void testQuizStartParticipationCorrectDataWhileActive_asStudent(QuizMode quizMode) throws Exception {
        var quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(20), ZonedDateTime.now().plusHours(1), quizMode);
        quizExercise.setDuration(500);
        quizExercise = exerciseRepository.save(quizExercise);

        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

        if (quizMode != QuizMode.SYNCHRONIZED) {
            var batch = quizBatchService.save(QuizExerciseFactory.generateQuizBatch(quizExercise, ZonedDateTime.now().minusSeconds(10)));
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(batch.getPassword()), QuizBatchDTO.class,
                    HttpStatus.OK);
        }
        queryInterceptor.startQueryCount();
        var participation = request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class,
                HttpStatus.OK);

        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from result "));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from quiz_batch ")).hasSize(1);

        assertThat(participation).isInstanceOfSatisfying(StudentQuizParticipationWithQuestionsDTO.class, live -> {
            assertThat(live.quizQuestionsType()).isEqualTo("live-quiz");
            assertThat(live.exercise().quizQuestions()).extracting(question -> question.quizQuestionBaseDTO().type()).containsExactly("multiple-choice", "drag-and-drop",
                    "short-answer");
        });

        request.performMvcRequest(post("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation")).andExpect(status().isOk())
                .andExpect(jsonPath("$..explanation").doesNotExist()).andExpect(jsonPath("$..isCorrect").doesNotExist()).andExpect(jsonPath("$..correctMappings").doesNotExist());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testQuizSubmitEmptyQuizInLiveMode() throws Exception {
        int invalidExerciseId = -1;

        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now().minusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setDuration(350);
        quizExercise.getQuizBatches().forEach(batch -> batch.setStartTime(ZonedDateTime.now().minusMinutes(5)));
        quizExerciseService.save(quizExercise);

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, ZonedDateTime.now());

        // submit quiz more times than the allowed number of attempts
        request.postWithResponseBody("/api/quiz/exercises/" + invalidExerciseId + "/submissions/live", QuizSubmissionRequests.of(quizSubmission),
                QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizSubmitPractice(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(10), ZonedDateTime.now().minusSeconds(8), quizMode);
        quizExercise.setDuration(2);
        quizExerciseService.save(quizExercise);

        // at the beginning there are no submissions and participants
        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExercise.getId())).isEmpty();
        assertThat(participationRepository.findByExerciseId(quizExercise.getId())).isEmpty();

        // submit 10 times for 10 different students
        for (int i = 1; i <= NUMBER_OF_STUDENTS; i++) {
            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i, true, null);
            userUtilService.changeUser(TEST_PREFIX + "student" + i);

            QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
            queryInterceptor.startQueryCount();
            ResultAfterEvaluationWithSubmissionDTO receivedResult = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/practice",
                    quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.OK);
            assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from assessment_note ") || sql.contains(" from feedback "));
            assertThat(receivedResult.resultAfterEvaluationDTO().id()).isNotNull();
            assertThat(receivedResult.resultAfterEvaluationDTO().rated()).isFalse();
            assertThat(submissionOf(receivedResult).submittedAnswers()).hasSameSizeAs(quizSubmission.getSubmittedAnswers());
        }

        // all submission are saved to the database
        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExercise.getId())).hasSize(NUMBER_OF_STUDENTS);
        assertThat(participationRepository.findByExerciseId(quizExercise.getId())).hasSize(NUMBER_OF_STUDENTS);
        // exactly one result per submission: the submission is saved with the result already attached, so the cascade
        // and the explicit save of the result must not each write a row of their own
        assertThat(resultTestRepository.findAllBySubmissionParticipationExerciseId(quizExercise.getId())).hasSize(NUMBER_OF_STUDENTS);

    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizPracticeWithUninitializedLiveParticipation(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(10), ZonedDateTime.now().minusSeconds(8), quizMode);
        quizExercise.setDuration(2);
        quizExerciseService.save(quizExercise);
        var liveParticipation = new StudentParticipation();
        liveParticipation.setExercise(quizExercise);
        liveParticipation.setParticipant(userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow());
        liveParticipation.setInitializationState(InitializationState.UNINITIALIZED);
        liveParticipation.setAttempt(0);
        liveParticipation.setPracticeMode(false);
        liveParticipation = participationRepository.saveAndFlush(liveParticipation);

        // A live-start request has inserted its row but has not finished initializing it yet.
        for (int attempt = 0; attempt < 2; attempt++) {
            QuizSubmission submission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
            ResultAfterEvaluationWithSubmissionDTO result = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/practice",
                    QuizSubmissionFromStudentDTO.of(submission), ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.OK);
            assertThat(submissionOf(result).submitted()).isTrue();
        }

        var participations = participationRepository.findByExerciseId(quizExercise.getId());
        assertThat(participations).hasSize(2);
        var storedLive = participations.stream().filter(participation -> !participation.isPracticeMode()).findFirst().orElseThrow();
        assertThat(storedLive.getId()).isEqualTo(liveParticipation.getId());
        assertThat(storedLive.getInitializationState()).isEqualTo(InitializationState.UNINITIALIZED);
        assertThat(((StudentParticipation) storedLive).getAttempt()).isZero();
        var practice = participations.stream().filter(participation -> participation.isPracticeMode()).map(StudentParticipation.class::cast).findFirst().orElseThrow();
        assertThat(practice.getId()).isNotEqualTo(liveParticipation.getId());
        assertThat(practice.getAttempt()).isEqualTo(1);
        assertThat(practice.getInitializationState()).isEqualTo(InitializationState.INITIALIZED);
        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExercise.getId())).hasSize(2);
        assertThat(resultTestRepository.findAllBySubmissionParticipationExerciseId(quizExercise.getId())).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testExerciseScoresDurationIsNotDerivedFromPracticeAttempts() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(10), ZonedDateTime.now().minusSeconds(8),
                QuizMode.SYNCHRONIZED);
        quizExercise.setDuration(2);
        quizExerciseService.save(quizExercise);

        // a graded participation is a single attempt that started 30 minutes ago and was submitted 25 minutes ago
        var gradedSubmission = new QuizSubmission();
        gradedSubmission.submitted(true);
        participationUtilService.addSubmission(quizExercise, gradedSubmission, TEST_PREFIX + "student2");
        var gradedParticipation = gradedSubmission.getParticipation();
        gradedParticipation.setInitializationDate(ZonedDateTime.now().minusMinutes(30));
        participationRepository.save(gradedParticipation);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusMinutes(25), gradedSubmission);

        // the student practices the quiz twice, the practice participation is reused for every attempt
        for (int attempt = 1; attempt <= 2; attempt++) {
            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
            request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/practice", QuizSubmissionFromStudentDTO.of(quizSubmission),
                    ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.OK);
        }
        var practiceParticipation = participationRepository.findByExerciseId(quizExercise.getId()).stream().filter(participation -> participation.isPracticeMode()).findFirst()
                .orElseThrow();
        // the participation was created with the first attempt, an hour before the second one
        practiceParticipation.setInitializationDate(ZonedDateTime.now().minusHours(1));
        participationRepository.save(practiceParticipation);

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        var search = new PagedSearchDTO(0, 50, SortingOrder.ASCENDING, "id", "", "All");
        var scores = request.getList("/api/exercise/exercises/" + quizExercise.getId() + "/participations/page", HttpStatus.OK, ParticipationManagementDTO.class,
                pageableSearchUtilService.searchMapping(search));

        assertThat(scores).hasSize(2);
        var gradedScore = scores.stream().filter(score -> !score.testRun()).findFirst().orElseThrow();
        assertThat(gradedScore.durationInSeconds()).as("a graded attempt shows the time between its start and its submission").isBetween(299L, 301L);
        // the start of a single practice attempt is not recorded, so the time since the first attempt must not be shown as the duration of the last one
        var practiceScore = scores.stream().filter(ParticipationManagementDTO::testRun).findFirst().orElseThrow();
        assertThat(practiceScore.submissionCount()).isEqualTo(2);
        assertThat(practiceScore.durationInSeconds()).as("the duration of the latest practice attempt is unknown").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testQuizSubmitPractice_badRequest() throws Exception {
        QuizExercise quizExerciseServer = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(4), ZonedDateTime.now().minusSeconds(2),
                QuizMode.SYNCHRONIZED);
        quizExerciseServer.setDuration(2);
        quizExerciseService.save(quizExerciseServer);

        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExerciseServer.getId())).isEmpty();

        QuizSubmission quizSubmission = new QuizSubmission();
        for (var question : quizExerciseServer.getQuizQuestions()) {
            for (int i = 1; i <= 10; i++) {
                var answer = QuizExerciseFactory.generateSubmittedAnswerFor(question, i % 2 == 0);
                quizSubmission.addSubmittedAnswers(answer);
                // also remove once
                quizSubmission.removeSubmittedAnswers(answer);
                quizSubmission.addSubmittedAnswers(answer);
            }
        }
        quizSubmission.setSubmitted(true);
        // quiz not open for practice --> bad request expected
        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        ResultAfterEvaluationWithSubmissionDTO result = request.postWithResponseBody("/api/quiz/exercises/" + quizExerciseServer.getId() + "/submissions/practice",
                quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(result).isNull();
        verifyNoWebsocketMessageForExercise(quizExerciseServer);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testQuizSubmitPractice_accessForbidden_exam() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addExerciseGroupWithExamAndCourse(true);
        QuizExercise quizExerciseServer = QuizExerciseFactory.createQuizForExam(exerciseGroup);
        quizExerciseService.save(quizExerciseServer);

        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExerciseServer.getId())).isEmpty();

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExerciseServer, 1, true, null);
        // exam quiz not open for practice --> bad request expected
        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        ResultAfterEvaluationWithSubmissionDTO result = request.postWithResponseBody("/api/quiz/exercises/" + quizExerciseServer.getId() + "/submissions/practice",
                quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.FORBIDDEN);
        assertThat(result).isNull();
        verifyNoWebsocketMessageForExercise(quizExerciseServer);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testQuizSubmitPreview_forbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createQuiz(ZonedDateTime.now().minusSeconds(4), null, QuizMode.SYNCHRONIZED);
        quizExerciseService.save(quizExercise);
        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        request.queryWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/preview", quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testQuizSubmitPractice_forbidden() throws Exception {
        // createCourse() enrolls only no-prefix users; TEST_PREFIX + "student1" has no UCR entry → FORBIDDEN
        Course course = courseUtilService.createCourse();
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now().minusSeconds(4), null, QuizMode.SYNCHRONIZED);
        quizExerciseService.save(quizExercise);
        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/practice", quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.FORBIDDEN);
        verifyNoWebsocketMessageForExercise(quizExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testQuizSubmitPreview_forbidden_otherTa() throws Exception {
        // createCourse() enrolls only no-prefix users; TEST_PREFIX + "tutor1" has no UCR entry → FORBIDDEN
        Course course = courseUtilService.createCourse();
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now().minusSeconds(4), null, QuizMode.SYNCHRONIZED);
        quizExerciseService.save(quizExercise);
        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        request.queryWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/preview", quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizSubmitPreview_badRequest_noQuiz() throws Exception {
        request.queryWithResponseBody("/api/quiz/exercises/" + 11223344 + "/submissions/preview",
                new QuizSubmissionFromStudentDTO(Set.of(new MultipleChoiceSubmittedAnswerFromStudentDTO(1L, Set.of(1L)))), ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizSubmitPractice_badRequest_noQuiz() throws Exception {
        request.postWithResponseBody("/api/quiz/exercises/" + 11223344 + "/submissions/practice",
                new QuizSubmissionFromStudentDTO(Set.of(new MultipleChoiceSubmittedAnswerFromStudentDTO(1L, Set.of(1L)))), ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizSubmitPreview_badRequest_withoutAnswers() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(4), null, QuizMode.SYNCHRONIZED);
        quizExercise = quizExerciseService.save(quizExercise);
        request.queryWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/preview", new QuizSubmissionFromStudentDTO(null),
                ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizSubmitPreview(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(4), null, quizMode);
        quizExerciseService.save(quizExercise);

        int numberOfParticipants = 10;

        for (int i = 1; i <= numberOfParticipants; i++) {
            QuizSubmission quizSubmission = new QuizSubmission();
            for (var question : quizExercise.getQuizQuestions()) {
                quizSubmission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(question, i % 2 == 0));
            }
            QuizSubmissionFromStudentDTO dto = QuizSubmissionFromStudentDTO.of(quizSubmission);
            ResultAfterEvaluationWithSubmissionDTO receivedResult = request.queryWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/preview", dto,
                    ResultAfterEvaluationWithSubmissionDTO.class, HttpStatus.OK);
            assertThat(submissionOf(receivedResult).submittedAnswers()).hasSameSizeAs(quizSubmission.getSubmittedAnswers());
        }

        // in the preview the submission will not be saved to the database
        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExercise.getId())).isEmpty();

    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizSubmitPractice_badRequest_missingSubmittedAnswer(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(10), ZonedDateTime.now().minusSeconds(8), quizMode);
        quizExercise.setDuration(2);
        quizExerciseService.save(quizExercise);

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        // remove one of the submitted answers
        SubmittedAnswer answerToRemove = quizSubmission.getSubmittedAnswers().iterator().next();
        quizSubmission.removeSubmittedAnswers(answerToRemove);

        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/practice", quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.BAD_REQUEST);

        verifyNoWebsocketMessageForExercise(quizExercise);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizSubmitPreview_badRequest_missingSubmittedAnswer(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(4), null, quizMode);
        quizExerciseService.save(quizExercise);

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        // remove one of the submitted answers
        SubmittedAnswer answerToRemove = quizSubmission.getSubmittedAnswers().iterator().next();
        quizSubmission.removeSubmittedAnswers(answerToRemove);

        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        request.queryWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/preview", quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.BAD_REQUEST);

        verifyNoWebsocketMessageForExercise(quizExercise);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizSubmitPractice_badRequest_duplicateSubmittedAnswer(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(10), ZonedDateTime.now().minusSeconds(8), quizMode);
        quizExercise.setDuration(2);
        quizExerciseService.save(quizExercise);

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        // duplicate one of the submitted answers by adding another for the same question
        QuizQuestion questionToDuplicate = quizExercise.getQuizQuestions().getFirst();
        SubmittedAnswer extraAnswer = QuizExerciseFactory.generateSubmittedAnswerFor(questionToDuplicate, true);
        quizSubmission.addSubmittedAnswers(extraAnswer);

        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/practice", quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.BAD_REQUEST);

        verifyNoWebsocketMessageForExercise(quizExercise);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testQuizSubmitPreview_badRequest_duplicateSubmittedAnswer(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(4), null, quizMode);
        quizExerciseService.save(quizExercise);

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        // duplicate one of the submitted answers by adding another for the same question
        QuizQuestion questionToDuplicate = quizExercise.getQuizQuestions().getFirst();
        SubmittedAnswer extraAnswer = QuizExerciseFactory.generateSubmittedAnswerFor(questionToDuplicate, true);
        quizSubmission.addSubmittedAnswers(extraAnswer);

        QuizSubmissionFromStudentDTO quizSubmissionDTO = QuizSubmissionFromStudentDTO.of(quizSubmission);
        request.queryWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/preview", quizSubmissionDTO, ResultAfterEvaluationWithSubmissionDTO.class,
                HttpStatus.BAD_REQUEST);

        verifyNoWebsocketMessageForExercise(quizExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizSubmitScheduledAndDeleted() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        String publishQuizPath = "/topic/courses/" + course.getId() + "/quizExercises";
        log.debug("// Creating the quiz exercise 2s in the future");
        var initialReleaseDate = ZonedDateTime.now().plusSeconds(2);
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now(), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizBatches().forEach(batch -> batch.setStartTime(initialReleaseDate));
        quizExercise.duration(60);

        // also schedules the quiz
        log.debug("// Saving the quiz initially");
        quizExercise = quizExerciseService.save(quizExercise);
        checkQuizNotStarted(publishQuizPath);

        MvcResult startParticipationResponse = request.performMvcRequest(post("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation"))
                .andExpect(status().isOk()).andReturn();
        JsonNode startParticipationJson = objectMapper.readTree(startParticipationResponse.getResponse().getContentAsString());
        assertThat(startParticipationJson.get("quizQuestionsType").asString()).isEqualTo("before-quiz-start");

        // check that submission fails
        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live", QuizSubmissionRequests.of(quizSubmission),
                QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(submissionRepository.countByExerciseIdSubmitted(quizExercise.getId())).isZero();

        // reschedule
        log.debug("// Rescheduling the quiz to now");
        quizExercise.getQuizBatches().forEach(batch -> batch.setStartTime(ZonedDateTime.now()));
        quizExercise = quizExerciseService.save(quizExercise);

        // check that quiz and quiz batches have started
        log.debug("// Check that the quiz has started");
        assertThat(quizExercise.isQuizStarted()).isTrue();
        assertThat(quizExercise.getQuizBatches()).allMatch(QuizBatch::isStarted);

        // save submissions
        for (int i = 1; i <= 2; i++) {
            quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i, false, null);
            participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student" + i);
            participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);
        }

        // set the quiz end to now and ...
        log.debug("// End the quiz and delete it");
        quizExercise = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertThat(quizExercise).isNotNull();
        quizExercise.setDuration((int) Duration.between(quizExercise.getReleaseDate(), ZonedDateTime.now()).getSeconds() - Constants.QUIZ_GRACE_PERIOD_IN_SECONDS);
        quizExercise = exerciseRepository.saveAndFlush(quizExercise);

        // ...delete the quiz
        request.delete("/api/quiz/quiz-exercises/" + quizExercise.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(quizExercise.getId());

        QuizExercise finalQuizExercise = quizExercise;
        await().until(() -> exerciseRepository.findById(finalQuizExercise.getId()).isEmpty());

        // no submissions left
        assertThat(submissionRepository.countByExerciseIdSubmitted(quizExercise.getId())).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student4", roles = "USER")
    void testQuizScoringTypes() throws IOException {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now().minusMinutes(1), null, QuizMode.SYNCHRONIZED);
        quizExercise.duration(60);
        quizExercise = quizExerciseService.save(quizExercise);
        quizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());

        QuizSubmission quizSubmission = new QuizSubmission();
        for (var question : quizExercise.getQuizQuestions()) {
            quizSubmission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerForQuizWithCorrectAndFalseAnswers(question));
        }
        quizSubmission.submitted(true);
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student4");
        participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);

        QuizExerciseReEvaluateDTO dto = QuizExerciseFactory.generateReEvaluationWithSameScoring(quizExercise);
        quizExerciseService.reEvaluate(dto, quizExercise, List.of());
        assertThat(quizSubmissionTestRepository.findByQuizExerciseId(quizExercise.getId())).isPresent();

        List<Result> results = resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId());
        assertThat(results).hasSize(1);
        var result = results.getFirst();

        assertThat(result.getScore()).isEqualTo(11.1);

        quizSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(result.getSubmission().getId());
        for (SubmittedAnswer submittedAnswer : quizSubmission.getSubmittedAnswers()) {
            // MC submitted answers 0 points as one correct and one false -> ALL_OR_NOTHING
            // or
            // DND submitted answers 0 points as one correct and two false -> PROPORTIONAL_WITH_PENALTY
            if (submittedAnswer instanceof MultipleChoiceSubmittedAnswer || submittedAnswer instanceof DragAndDropSubmittedAnswer) {
                assertThat(submittedAnswer.getScoreInPoints()).isZero();
            } // SA submitted answers 1 points as one correct and one false -> PROPORTIONAL_WITHOUT_PENALTY
            else if (submittedAnswer instanceof ShortAnswerSubmittedAnswer) {
                assertThat(submittedAnswer.getScoreInPoints()).isEqualTo(1D);
            }
        }
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @EnumSource(ScoringType.class)
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testQuizScoringType(ScoringType scoringType) throws IOException {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now().minusMinutes(1), null, QuizMode.SYNCHRONIZED);
        quizExercise.duration(60);
        quizExercise.setQuizQuestions(quizExercise.getQuizQuestions().stream().peek(quizQuestion -> quizQuestion.setScoringType(scoringType)).toList());
        quizExercise = quizExerciseService.save(quizExercise);
        quizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());

        QuizSubmission quizSubmission = new QuizSubmission();
        for (var question : quizExercise.getQuizQuestions()) {
            quizSubmission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerForQuizWithCorrectAndFalseAnswers(question));
        }
        quizSubmission.submitted(true);
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student3");
        participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);

        QuizExerciseReEvaluateDTO dto = QuizExerciseFactory.generateReEvaluationWithSameScoring(quizExercise);
        quizExerciseService.reEvaluate(dto, quizExercise, List.of());
        assertThat(submissionRepository.countByExerciseIdSubmitted(quizExercise.getId())).isEqualTo(1);

        List<Result> results = resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId());
        assertThat(results).hasSize(1);
        var result = results.getFirst();

        double expectedScore = switch (scoringType) {
            case ALL_OR_NOTHING, PROPORTIONAL_WITH_PENALTY -> 0;
            case PROPORTIONAL_WITHOUT_PENALTY -> 41.7;
        };
        assertThat(result.getScore()).isEqualTo(expectedScore);
    }

    /**
     * Regression test for <a href="https://github.com/ls1intum/Artemis/issues/12574">#12574</a>: after submitting an MC quiz and
     * retrieving the submission through the endpoints used on page refresh, every selected answer option must be returned for every
     * question. Also verifies that {@link QuizExerciseService#reEvaluate} — which recomputes {@code scoreInPoints} based on
     * {@code selectedOptions} — observes the full selection, otherwise the stored per-question score would drop to zero.
     * <p>
     * Previously, refresh-path queries relied on Hibernate's EAGER fetch for {@code MultipleChoiceSubmittedAnswer.selectedOptions},
     * which was not reliably initialized when the polymorphic {@code submittedAnswers} collection was loaded alongside a join-table
     * {@code ManyToMany} that was then cached in the Hibernate second-level cache, leading to different options appearing deselected
     * across refreshes and (once re-evaluation read the same partial state) the stored score flipping between 0 and its true value.
     * That cache has since been disabled cluster-wide, but the explicit fetch this test guards is what makes the result deterministic.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMultipleChoiceSelectedOptionsFullyLoadedAfterSubmission() throws IOException {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now().minusMinutes(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.duration(60);
        MultipleChoiceQuestion builtMcQuestion = quizExercise.getQuizQuestions().stream().filter(MultipleChoiceQuestion.class::isInstance).map(MultipleChoiceQuestion.class::cast)
                .findFirst().orElseThrow();
        // The default MC question has only one correct option, but the bug manifests with multiple correct options loaded into a Set.
        // Add extra correct options so a fully-correct selection across several rows exercises the ManyToMany fetch we are fixing.
        builtMcQuestion.getAnswerOptions().add(new AnswerOption().text("C").hint("H3").explanation("E3").isCorrect(true));
        builtMcQuestion.getAnswerOptions().add(new AnswerOption().text("D").hint("H4").explanation("E4").isCorrect(true));
        quizExercise = quizExerciseService.save(quizExercise);
        quizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());

        MultipleChoiceQuestion mcQuestion = quizExercise.getQuizQuestions().stream().filter(MultipleChoiceQuestion.class::isInstance).map(MultipleChoiceQuestion.class::cast)
                .findFirst().orElseThrow();
        // Pick only correct options so ALL_OR_NOTHING scoring awards full points — that lets us also assert re-evaluation reads the full selection.
        List<AnswerOption> correctOptions = mcQuestion.getAnswerOptions().stream().filter(AnswerOption::isIsCorrect).toList();
        assertThat(correctOptions).hasSizeGreaterThan(1);
        Set<Long> expectedSelectedOptionIds = correctOptions.stream().map(AnswerOption::getId).collect(Collectors.toSet());

        MultipleChoiceSubmittedAnswer mcSubmittedAnswer = new MultipleChoiceSubmittedAnswer();
        mcSubmittedAnswer.setQuizQuestion(mcQuestion);
        correctOptions.forEach(mcSubmittedAnswer::addSelectedOptions);

        QuizSubmission quizSubmission = new QuizSubmission();
        quizSubmission.addSubmittedAnswers(mcSubmittedAnswer);
        quizSubmission.submitted(true);
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        Submission submissionWithResult = participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null,
                quizExercise.getScoreForSubmission(quizSubmission), true);
        Result result = submissionWithResult.getFirstResult();

        QuizSubmission loadedByResult = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByResultId(result.getId()).orElseThrow();
        assertLoadedSubmissionHasAllSelectedOptions(loadedByResult, mcQuestion.getId(), expectedSelectedOptionIds);

        // simulate a second refresh hitting the other repository path used when a specific submissionId is provided
        QuizSubmission loadedById = quizSubmissionTestRepository.findWithEagerResultAndFeedbackById(quizSubmission.getId()).orElseThrow();
        assertLoadedSubmissionHasAllSelectedOptions(loadedById, mcQuestion.getId(), expectedSelectedOptionIds);

        // re-evaluation recomputes scoreInPoints from selectedOptions via ScoringStrategyMultipleChoiceAllOrNothing.
        // If any correct option is missing from the loaded set the score collapses to zero, so asserting that all fully-correct
        // MC answers receive the full score exercises the evaluation read path.
        QuizExerciseReEvaluateDTO dto = QuizExerciseFactory.generateReEvaluationWithSameScoring(quizExercise);
        quizExerciseService.reEvaluate(dto, quizExercise, List.of());
        List<Result> results = resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId());
        assertThat(results).hasSize(1);
        QuizSubmission reEvaluatedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(results.getFirst().getSubmission().getId());
        MultipleChoiceSubmittedAnswer reEvaluatedMcAnswer = reEvaluatedSubmission.getSubmittedAnswers().stream().filter(MultipleChoiceSubmittedAnswer.class::isInstance)
                .map(MultipleChoiceSubmittedAnswer.class::cast).findFirst().orElseThrow();
        assertThat(reEvaluatedMcAnswer.getScoreInPoints()).isEqualTo(mcQuestion.getPoints());
    }

    private void assertLoadedSubmissionHasAllSelectedOptions(QuizSubmission loaded, long mcQuestionId, Set<Long> expectedSelectedOptionIds) {
        MultipleChoiceSubmittedAnswer loadedMcAnswer = loaded.getSubmittedAnswers().stream().filter(MultipleChoiceSubmittedAnswer.class::isInstance)
                .map(MultipleChoiceSubmittedAnswer.class::cast).filter(mcSa -> mcSa.getQuizQuestion() != null && mcSa.getQuizQuestion().getId().equals(mcQuestionId)).findFirst()
                .orElseThrow();
        Set<Long> actualSelectedOptionIds = loadedMcAnswer.getSelectedOptions().stream().map(AnswerOption::getId).collect(Collectors.toSet());
        assertThat(actualSelectedOptionIds).containsExactlyInAnyOrderElementsOf(expectedSelectedOptionIds);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteQuizResult_asInstructor() throws Exception {
        QuizExercise quizExercise = quizExerciseService.save(setupQuizExerciseParameters());
        Submission quizSubmission = createSubmittedQuizSubmissionWithResult(quizExercise, TEST_PREFIX + "student1");
        Result result = quizSubmission.getLatestResult();
        Map<Long, SubmittedAnswerFromStudentDTO> answersBeforeDeletion = persistedAnswers(quizSubmission.getId());

        request.delete(quizResultPath(quizSubmission, result), HttpStatus.OK);

        assertThat(resultRepository.findById(result.getId())).isEmpty();
        assertThat(persistedAnswers(quizSubmission.getId())).as("deleting the result preserves the student's answers and selections").usingRecursiveComparison()
                .ignoringCollectionOrder().isEqualTo(answersBeforeDeletion);
        // open statistics pages reload when they are notified
        verify(websocketMessagingService, timeout(5000)).sendMessage(topic("/topic/statistic/" + quizExercise.getId()), eq(quizExercise.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateRemovingAnsweredQuestion_afterDeletingTheOnlyResult() throws Exception {
        QuizExercise quizExercise = quizExerciseService.save(setupQuizExerciseParameters());
        Submission quizSubmission = createSubmittedQuizSubmissionWithResult(quizExercise, TEST_PREFIX + "student1");
        request.delete(quizResultPath(quizSubmission, quizSubmission.getLatestResult()), HttpStatus.OK);

        QuizExercise originalQuizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndBatchesElseThrow(quizExercise.getId());
        long removedQuestionId = originalQuizExercise.getQuizQuestions().getFirst().getId();
        assertThat(answeredQuestionIds(quizSubmission.getId())).as("the submission answers the question that is removed").contains(removedQuestionId);
        QuizExerciseReEvaluateDTO allQuestions = QuizExerciseReEvaluateDTO.of(originalQuizExercise);
        QuizExerciseReEvaluateDTO withoutFirstQuestion = new QuizExerciseReEvaluateDTO(allQuestions.title(), allQuestions.includedInOverallScore(),
                allQuestions.randomizeQuestionOrder(), allQuestions.quizQuestions().subList(1, allQuestions.quizQuestions().size()), allQuestions.categories());

        quizExerciseService.reEvaluate(withoutFirstQuestion, originalQuizExercise, List.of());

        QuizExercise reEvaluatedQuizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndBatchesElseThrow(quizExercise.getId());
        assertThat(reEvaluatedQuizExercise.getQuizQuestions()).extracting(QuizQuestion::getId).doesNotContain(removedQuestionId);
        assertThat(answeredQuestionIds(quizSubmission.getId())).as("the answer to the removed question is removed with it").isNotEmpty().doesNotContain(removedQuestionId);
    }

    /**
     * Whether a short answer text is correct is stored inside the selection of the answer. If the re-evaluation does not change the points of the answer, it is the only change to
     * its row and has to be saved nevertheless.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateShortAnswer_savesCorrectnessThatDoesNotChangeThePoints() throws Exception {
        QuizExercise quizExercise = setupQuizExerciseParameters();
        quizExercise.getQuizQuestions().get(2).setScoringType(ScoringType.ALL_OR_NOTHING);
        quizExercise = quizExerciseService.save(quizExercise);
        ShortAnswerQuestion question = (ShortAnswerQuestion) quizExercise.getQuizQuestions().get(2);
        ShortAnswerSpot acceptedSpot = question.getSpots().getFirst();
        ShortAnswerSpot wrongSpot = question.getSpots().get(1);

        ShortAnswerSubmittedAnswer answer = new ShortAnswerSubmittedAnswer();
        answer.setQuizQuestion(question);
        answer.addSubmittedTexts(submittedText(acceptedSpot, "accepted later"));
        answer.addSubmittedTexts(submittedText(wrongSpot, "still wrong"));
        QuizSubmission quizSubmission = new QuizSubmission();
        quizSubmission.addSubmittedAnswers(answer);
        quizSubmission.submitted(true);
        quizSubmission.calculateAndUpdateScores(quizExercise.getQuizQuestions());
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, 0D, true);
        ShortAnswerSubmittedAnswer gradedAnswer = storedShortAnswer(quizSubmission.getId());
        assertThat(gradedAnswer.getScoreInPoints()).isZero();
        assertThat(correctnessBySpotId(gradedAnswer)).containsOnly(Map.entry(acceptedSpot.getId(), false), Map.entry(wrongSpot.getId(), false));

        QuizExercise changedQuizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndBatchesElseThrow(quizExercise.getId());
        ShortAnswerQuestion changedQuestion = (ShortAnswerQuestion) changedQuizExercise.getQuizQuestions().get(2);
        changedQuestion.getCorrectSolutionForSpot(acceptedSpot).iterator().next().setText("accepted later");
        quizExerciseService.reEvaluate(QuizExerciseReEvaluateDTO.of(changedQuizExercise), quizExerciseTestRepository.findByIdWithQuestionsAndBatchesElseThrow(quizExercise.getId()),
                List.of());

        ShortAnswerSubmittedAnswer reEvaluatedAnswer = storedShortAnswer(quizSubmission.getId());
        assertThat(reEvaluatedAnswer.getScoreInPoints()).as("one text is still wrong, so the points stay the same").isZero();
        assertThat(correctnessBySpotId(reEvaluatedAnswer)).containsOnly(Map.entry(acceptedSpot.getId(), true), Map.entry(wrongSpot.getId(), false));
    }

    private static ShortAnswerSubmittedText submittedText(ShortAnswerSpot spot, String text) {
        ShortAnswerSubmittedText submittedText = new ShortAnswerSubmittedText();
        submittedText.setSpot(spot);
        submittedText.setText(text);
        return submittedText;
    }

    private ShortAnswerSubmittedAnswer storedShortAnswer(long submissionId) {
        return (ShortAnswerSubmittedAnswer) quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(submissionId).getSubmittedAnswers().iterator().next();
    }

    private static Map<Long, Boolean> correctnessBySpotId(ShortAnswerSubmittedAnswer answer) {
        return answer.getSubmittedTexts().stream().collect(Collectors.toMap(text -> text.getSpot().getId(), ShortAnswerSubmittedText::isIsCorrect));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testDeleteQuizResult_asTutor_forbidden() throws Exception {
        Submission quizSubmission = createSubmittedQuizSubmissionWithResult(quizExerciseService.save(setupQuizExerciseParameters()), TEST_PREFIX + "student1");
        Result result = quizSubmission.getLatestResult();

        request.delete(quizResultPath(quizSubmission, result), HttpStatus.FORBIDDEN);

        assertThat(resultRepository.findById(result.getId())).isPresent();
    }

    private Submission createSubmittedQuizSubmissionWithResult(QuizExercise quizExercise, String login) {
        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        participationUtilService.addSubmission(quizExercise, quizSubmission, login);
        return participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);
    }

    private Map<Long, SubmittedAnswerFromStudentDTO> persistedAnswers(long submissionId) {
        return quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(submissionId).getSubmittedAnswers().stream()
                .collect(Collectors.toMap(SubmittedAnswer::getId, SubmittedAnswerFromStudentDTO::of));
    }

    private Set<Long> answeredQuestionIds(long submissionId) {
        return quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(submissionId).getSubmittedAnswers().stream().map(answer -> answer.getQuizQuestion().getId())
                .collect(Collectors.toSet());
    }

    private static String quizResultPath(Submission quizSubmission, Result result) {
        return "/api/quiz/participations/" + quizSubmission.getParticipation().getId() + "/quiz-submissions/" + quizSubmission.getId() + "/results/" + result.getId();
    }

    private List<MultipartFile> generateMultipartFilesFromQuizExercise(QuizExercise quizExercise) {
        return quizExercise.getQuizQuestions().stream().filter(quizQuestion -> quizQuestion instanceof DragAndDropQuestion).map(quizQuestion -> (DragAndDropQuestion) quizQuestion)
                .flatMap(quizQuestion -> {
                    var list = new ArrayList<MultipartFile>();
                    if (quizQuestion.getBackgroundFilePath() != null) {
                        list.add(new MockMultipartFile("files", quizQuestion.getBackgroundFilePath(), MediaType.IMAGE_PNG_VALUE, "test".getBytes()));
                    }
                    list.addAll(quizQuestion.getDragItems().stream().filter(dragItem -> dragItem.getPictureFilePath() != null)
                            .map(dragItem -> new MockMultipartFile("files", dragItem.getPictureFilePath(), MediaType.IMAGE_PNG_VALUE, "test".getBytes())).toList());
                    return list.stream();
                }).toList();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @ValueSource(booleans = { true, false })
    void submitExercise_shortAnswer_tooLarge(boolean tooLarge) throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizExercise quizExercise = QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().minusSeconds(5), ZonedDateTime.now().plusSeconds(10), QuizMode.SYNCHRONIZED,
                course);
        quizExercise.addQuestion(QuizExerciseFactory.createShortAnswerQuestion());
        quizExercise.setDuration(10);
        quizExercise = quizExerciseService.save(quizExercise);

        ShortAnswerQuestion saQuestion = (ShortAnswerQuestion) quizExercise.getQuizQuestions().getFirst();
        ShortAnswerSubmittedAnswer submittedAnswer = new ShortAnswerSubmittedAnswer();
        submittedAnswer.setQuizQuestion(saQuestion);
        List<ShortAnswerSpot> spots = saQuestion.getSpots();

        ShortAnswerSubmittedText text = new ShortAnswerSubmittedText();
        text.setSpot(spots.getFirst());
        char[] chars = new char[(int) (Constants.MAX_QUIZ_SHORT_ANSWER_TEXT_LENGTH + (tooLarge ? 1 : 0))];
        Arrays.fill(chars, 'a');
        text.setText(new String(chars));
        submittedAnswer.addSubmittedTexts(text);

        QuizSubmission quizSubmission = new QuizSubmission();
        quizSubmission.addSubmittedAnswers(submittedAnswer);
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

        request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live", QuizSubmissionRequests.of(quizSubmission),
                QuizSubmissionBeforeEvaluationDTO.class, tooLarge ? HttpStatus.BAD_REQUEST : HttpStatus.OK);
    }

    private void checkQuizNotStarted(String path) {
        // check that quiz has not started now
        log.debug("// Check that the quiz has not started and submissions are not allowed");
        verify(websocketMessagingService, never()).sendMessage(topic(path), any());
    }

    private QuizSubmission createScoredSubmission(QuizExercise quizExercise, boolean correct, ZonedDateTime submissionDate) {
        QuizSubmission submission = new QuizSubmission();
        submission.setSubmitted(true);
        submission.setSubmissionDate(submissionDate);
        quizExercise.getQuizQuestions().stream().map(question -> QuizExerciseFactory.generateSubmittedAnswerFor(question, correct)).forEach(submission::addSubmittedAnswers);
        submission.calculateAndUpdateScores(quizExercise.getQuizQuestions());
        return submission;
    }

    private void executeResultCompletionDateBackfill() throws Exception {
        String changeLogPath = "config/liquibase/history/v10/20260827174007_changelog.xml";
        try (Connection connection = dataSource.getConnection(); ClassLoaderResourceAccessor resourceAccessor = new ClassLoaderResourceAccessor()) {
            var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
            var changeLog = ChangeLogParserFactory.getInstance().getParser(changeLogPath, resourceAccessor).parse(changeLogPath, new ChangeLogParameters(database),
                    resourceAccessor);
            String changeSetId = "20260827174007-00-backfill-result-completion-date-" + database.getShortName();
            var changeSet = changeLog.getChangeSets().stream().filter(candidate -> candidate.getId().equals(changeSetId)).findFirst().orElseThrow();
            changeSet.execute(changeLog, database);
        }
    }

    /** Reads the submission of the result with the public record that it contains, as its own record is not visible outside of its package. */
    private QuizSubmissionAfterEvaluationDTO submissionOf(ResultAfterEvaluationWithSubmissionDTO result) {
        return jsonMapper.convertValue(result.submission(), QuizSubmissionAfterEvaluationDTO.class);
    }

    private JsonNode withStaleSelection(QuizSubmission submission, SubmittedAnswer answer, String field, Object staleSelection) {
        JsonNode payload = jsonMapper.valueToTree(QuizSubmissionRequests.of(submission));
        for (JsonNode submittedAnswer : payload.path("submittedAnswers")) {
            if (submittedAnswer.path("quizQuestion").path("id").asLong() == answer.getQuizQuestion().getId()) {
                // Mutate the wire payload after serialization: entity getters intentionally filter unresolved references.
                ArrayNode selections = (ArrayNode) submittedAnswer.path(field);
                selections.add(jsonMapper.valueToTree(staleSelection));
                return payload;
            }
        }
        throw new AssertionError("Submitted answer missing from serialized quiz submission");
    }

    private static JsonNode findNodeByLong(JsonNode nodes, String fieldName, long value) {
        for (JsonNode node : nodes) {
            if (node.hasNonNull(fieldName) && node.path(fieldName).asLong() == value) {
                return node;
            }
        }
        throw new AssertionError("No node with " + fieldName + "=" + value);
    }

    private static JsonNode findNodeByDouble(JsonNode nodes, String fieldName, double value) {
        for (JsonNode node : nodes) {
            if (node.hasNonNull(fieldName) && Double.compare(node.path(fieldName).asDouble(), value) == 0) {
                return node;
            }
        }
        throw new AssertionError("No node with " + fieldName + "=" + value);
    }

    private void setupShortAnswerSubmission(ShortAnswerQuestion saQuestion, QuizSubmission submission, int amountOfCorrectAnswers) {
        ShortAnswerSubmittedAnswer submittedAnswer = new ShortAnswerSubmittedAnswer();
        submittedAnswer.setQuizQuestion(saQuestion);
        List<ShortAnswerSpot> spots = saQuestion.getSpots();

        for (int i = 0; i < amountOfCorrectAnswers; i++) {
            ShortAnswerSubmittedText text = new ShortAnswerSubmittedText();
            text.setSpot(spots.get(i));
            var correctSolution = saQuestion.getCorrectSolutionForSpot(spots.get(i)).iterator().next().getText();
            text.setText(correctSolution);
            submittedAnswer.addSubmittedTexts(text);
        }

        submission.addSubmittedAnswers(submittedAnswer);
    }

    private void setupDragAndDropSubmission(DragAndDropQuestion dndQuestion, QuizSubmission submission, int amountOfCorrectAnswers) {
        List<DragItem> dragItems = dndQuestion.getDragItems();
        List<DropLocation> dropLocations = dndQuestion.getDropLocations();

        DragAndDropSubmittedAnswer submittedDndAnswer = new DragAndDropSubmittedAnswer();
        submittedDndAnswer.setQuizQuestion(dndQuestion);

        for (int i = 0; i < amountOfCorrectAnswers; i++) {
            submittedDndAnswer.addMappings(new DragAndDropMapping().dragItem(dragItems.get(i)).dropLocation(dropLocations.get(i)));
        }

        submission.addSubmittedAnswers(submittedDndAnswer);
    }

    private QuizExercise setupQuizExerciseParameters() {
        Course course = quizExerciseUtilService.addEnrolledCourseWithOneQuizExercise("Title", TEST_PREFIX);
        QuizExercise quizExercise = QuizExerciseFactory.createQuiz(course, ZonedDateTime.now(), null, QuizMode.SYNCHRONIZED);
        quizExercise.duration(240);
        return quizExercise;
    }

    private void verifyNoWebsocketMessageForExercise(QuizExercise exercise) {
        String topic = "/topic/exercise/" + exercise.getId() + "/newResults";
        verify(websocketMessagingService, never()).sendMessage(topic(topic), any());
        verify(websocketMessagingService, never()).sendMessageToUser(any(), userTopic(topic), any());
    }

    @Nested
    @Isolated
    class QuizSubmitLiveModeIsolatedTest {

        @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        @EnumSource(QuizMode.class)
        void testQuizSubmitLiveMode(QuizMode quizMode) throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, quizMode);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            // at the beginning there are no submissions and no participants
            assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExercise.getId())).isEmpty();
            assertThat(participationRepository.findByExerciseId(quizExercise.getId())).isEmpty();

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            if (quizMode != QuizMode.SYNCHRONIZED) {
                var batch = quizBatchService.save(QuizExerciseFactory.generateQuizBatch(quizExercise, ZonedDateTime.now().minusSeconds(10)));
                request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(batch.getPassword()), QuizBatchDTO.class,
                        HttpStatus.OK);

                // quizExerciseUtilService.joinQuizBatch(quizExercise, batch, TEST_PREFIX + "student1");
            }

            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);

            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    QuizSubmissionRequests.of(quizSubmission), QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);
            // check whether submission flag was updated
            assertThat(updatedSubmission.submitted()).isTrue();
            // check whether all answers were submitted properly
            assertThat(updatedSubmission.submittedAnswers()).hasSameSizeAs(quizSubmission.getSubmittedAnswers());
            // check whether submission date was set
            assertThat(updatedSubmission.submissionDate()).isNotNull();
        }

        /**
         * A student who changes an answer and submits right after: the save and the submit reach the server together. Both of them replace the answers of the
         * submission, and used to insert theirs side by side, so that the submission held several answers to a question and any of them could be scored.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizSubmitLiveMode_saveAndSubmitTogether_keepOneAnswerPerQuestion() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            var payload = QuizSubmissionRequests.of(QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null));
            long exerciseId = quizExercise.getId();

            int requests = 8;
            var executor = Executors.newFixedThreadPool(requests);
            var start = new CountDownLatch(1);
            try {
                // the last request is the submit, the ones before it are saves
                var futures = new ArrayList<Future<?>>();
                for (int i = 0; i < requests; i++) {
                    boolean submit = i == requests - 1;
                    futures.add(executor.submit(() -> {
                        start.await();
                        try {
                            quizSubmissionService.saveSubmissionForLiveMode(exerciseId, payload, student, submit);
                        }
                        catch (QuizSubmissionException e) {
                            // a save that comes after the submit is rejected, as the quiz has been submitted
                            assertThat(submit).isFalse();
                            assertThat(e).hasMessage("You have already submitted the quiz");
                        }
                        return null;
                    }));
                }
                start.countDown();
                for (var future : futures) {
                    future.get(30, TimeUnit.SECONDS);
                }
            }
            finally {
                executor.shutdownNow();
            }

            var submission = quizSubmissionTestRepository
                    .findWithEagerSubmittedAnswersByParticipationId(participationRepository.findByExerciseId(exerciseId).iterator().next().getId()).getFirst();
            assertThat(submission.isSubmitted()).isTrue();
            assertThat(submission.getSubmittedAnswers()).hasSameSizeAs(payload.submittedAnswers());
            assertThat(submission.getSubmittedAnswers().stream().map(answer -> answer.getQuizQuestion().getId())).doesNotHaveDuplicates();
        }

        /**
         * A student who already has two submissions for a quiz, as left by an earlier start that raced: the requests of the student work on the oldest one instead
         * of failing with a non-unique result, and the saved answers end up there.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student4", roles = "USER")
        void testQuizWithTwoSubmissions_usesTheOldestOne() throws Throwable {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student4");
            var participation = participationRepository.findByExerciseId(quizExercise.getId()).iterator().next();
            QuizSubmission oldest = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst();
            QuizSubmission newer = new QuizSubmission();
            newer.setParticipation(participation);
            // A participation has at most one open submission, so the second one is stored as a submitted one
            newer.setSubmitted(true);
            newer = quizSubmissionTestRepository.save(newer);
            assertThat(newer.getId()).isGreaterThan(oldest.getId());

            assertThat(quizSubmissionTestRepository.findByExerciseIdAndStudentLogin(quizExercise.getId(), student.getLogin())).get().extracting(QuizSubmission::getId)
                    .isEqualTo(oldest.getId());

            var payload = QuizSubmissionRequests.of(QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null));
            quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), payload, student, false);

            assertThat(quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(oldest.getId()).getSubmittedAnswers()).hasSameSizeAs(payload.submittedAnswers());
            assertThat(quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(newer.getId()).getSubmittedAnswers()).isEmpty();
        }

        /**
         * The live save and the batch join work on the submission of the graded participation. A practice submission of the same student, even an older one, belongs to
         * a participation of its own and is not taken for it.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testFindByExerciseIdAndStudentLogin_ignoresAnOlderPracticeSubmission() {
            QuizExercise quizExercise = quizExerciseService.save(setupQuizExerciseParameters());
            String login = TEST_PREFIX + "student2";
            participationUtilService.addSubmission(quizExercise, new QuizSubmission(), login);
            StudentParticipation practiceParticipation = (StudentParticipation) participationRepository.findByExerciseId(quizExercise.getId()).iterator().next();
            practiceParticipation.setTestRun(true);
            practiceParticipation.setAttempt(1);
            participationRepository.saveAndFlush(practiceParticipation);
            QuizSubmission graded = (QuizSubmission) participationUtilService.addSubmission(quizExercise, new QuizSubmission(), login);
            assertThat(graded.getParticipation().getId()).isNotEqualTo(practiceParticipation.getId());

            assertThat(quizSubmissionTestRepository.findByExerciseIdAndStudentLogin(quizExercise.getId(), login)).get().extracting(QuizSubmission::getId).isEqualTo(graded.getId());
        }

        /**
         * A participation has at most one submission that is not submitted yet. This is what keeps two starts of the same quiz, which a client posts together on a page
         * load, from leaving the student with two submissions to answer in. Submitted submissions are not limited, as every attempt in practice mode is one.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testOpenQuizSubmissionsOfOneParticipation_onlyOneIsAllowed() throws SQLException {
            assumePostgres();
            QuizExercise quizExercise = quizExerciseService.save(setupQuizExerciseParameters());
            String login = TEST_PREFIX + "student1";
            QuizSubmission first = (QuizSubmission) participationUtilService.addSubmission(quizExercise, new QuizSubmission(), login);
            StudentParticipation participation = (StudentParticipation) first.getParticipation();

            QuizSubmission second = new QuizSubmission();
            second.setParticipation(participation);
            assertThatThrownBy(() -> quizSubmissionTestRepository.save(second)).as("a second open submission in the participation")
                    .isInstanceOf(DataIntegrityViolationException.class);

            QuizSubmission otherStudentsSubmission = (QuizSubmission) participationUtilService.addSubmission(quizExercise, new QuizSubmission(), TEST_PREFIX + "student2");
            assertThat(otherStudentsSubmission.getId()).as("an open submission of another participation").isNotNull();

            first.setSubmitted(true);
            quizSubmissionTestRepository.save(first);
            QuizSubmission afterSubmit = new QuizSubmission();
            afterSubmit.setParticipation(participation);
            afterSubmit = quizSubmissionTestRepository.save(afterSubmit);
            assertThat(afterSubmit.getId()).as("an open submission once the first one is submitted").isNotNull();

            QuizSubmission practiceAttempt = new QuizSubmission();
            practiceAttempt.setParticipation(participation);
            practiceAttempt.setSubmitted(true);
            assertThat(quizSubmissionTestRepository.save(practiceAttempt).getId()).as("any number of submitted submissions").isNotNull();
        }

        /**
         * Two starts of a quiz that overlap: the second one passed the check for a submission before the first one inserted it, and its own insert is refused by the
         * database. It has to hand back the participation with the submission of the first start instead of failing, as the student that triggered it did nothing
         * wrong, and the participation must still have the one submission. The participation of the second start was read before the submission existed, so the
         * submission can only be on it if the second start took it over.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testStartExercise_startThatLosesTheRaceForTheSubmissionTakesTheOneOfTheWinner() throws SQLException {
            assumePostgres();
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            final QuizExercise savedQuizExercise = quizExerciseService.save(quizExercise);
            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
            // The first start has created the participation, but not yet its submission
            StudentParticipation participation = participationService.startExercise(savedQuizExercise, student, false);
            assertThat(submissionRepository.findAllByParticipationId(participation.getId())).isEmpty();

            // The second start has read the participation and now checks for the submission. It finds none, and only after that the first start inserts its own.
            var checks = new AtomicInteger();
            Object repository = ReflectionTestUtils.getField(participationService, "submissionRepository");
            var delegate = AdditionalAnswers.delegatesTo(repository);
            var repositoryOfTheLosingStart = mock(SubmissionRepository.class, invocation -> {
                if (invocation.getMethod().getName().equals("existsByParticipationId") && checks.getAndIncrement() == 0) {
                    Object found = delegate.answer(invocation);
                    QuizSubmission submissionOfTheFirstStart = new QuizSubmission();
                    submissionOfTheFirstStart.setParticipation(participation);
                    quizSubmissionTestRepository.save(submissionOfTheFirstStart);
                    return found;
                }
                return delegate.answer(invocation);
            });
            ReflectionTestUtils.setField(participationService, "submissionRepository", repositoryOfTheLosingStart);
            StudentParticipation secondStart;
            try {
                secondStart = participationService.startExercise(savedQuizExercise, student, true);
            }
            finally {
                ReflectionTestUtils.setField(participationService, "submissionRepository", repository);
            }

            assertThat(checks.get()).as("the second start did try to create a submission of its own and was refused").isGreaterThan(1);
            var stored = submissionRepository.findAllByParticipationId(participation.getId());
            assertThat(stored).as("the participation still has the one submission").hasSize(1);
            assertThat(secondStart.getId()).isEqualTo(participation.getId());
            assertThat(secondStart.getSubmissions()).as("and the second start hands back the submission of the first").singleElement()
                    .satisfies(submission -> assertThat(submission.getId()).isEqualTo(stored.getFirst().getId()));
        }

        /**
         * A refused insert is only the lost race of two starts when the participation of a quiz holds a submission afterwards. Any other violation has another cause and has to
         * reach the caller instead of being taken for a start that lost the race.
         */
        @Test
        void testInitializeSubmission_violationThatIsNoLostRaceReachesTheCaller() {
            var participation = new StudentParticipation();
            participation.setId(1L);
            var refusedInsert = new DataIntegrityViolationException("refused");

            Object repository = ReflectionTestUtils.getField(participationService, "submissionRepository");
            var noSubmissionInTheWay = mock(SubmissionRepository.class, invocation -> {
                if (invocation.getMethod().getName().equals("initializeSubmission")) {
                    throw refusedInsert;
                }
                return false;
            });
            ReflectionTestUtils.setField(participationService, "submissionRepository", noSubmissionInTheWay);
            try {
                assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(participationService, "initializeSubmissionUnlessCreatedConcurrently", participation, new QuizExercise()))
                        .as("a quiz without any submission was not refused because of another start").isSameAs(refusedInsert);

                var submissionInTheWay = mock(SubmissionRepository.class, invocation -> {
                    if (invocation.getMethod().getName().equals("initializeSubmission")) {
                        throw refusedInsert;
                    }
                    return true;
                });
                ReflectionTestUtils.setField(participationService, "submissionRepository", submissionInTheWay);
                assertThatThrownBy(
                        () -> ReflectionTestUtils.invokeMethod(participationService, "initializeSubmissionUnlessCreatedConcurrently", participation, mock(Exercise.class)))
                        .as("only a quiz has the constraint, so for any other exercise the violation is not a lost race").isSameAs(refusedInsert);
            }
            finally {
                ReflectionTestUtils.setField(participationService, "submissionRepository", repository);
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void liveGradingLoadsTwoBatchesAndPublishesThePersistedResults() {
            // Cross the 50-student boundary with all three question types, including a timed-out last student.
            String prefix = "livegradingbatch";
            int students = 51;
            userUtilService.addUsers(prefix, students, 0, 0, 1);
            var now = ZonedDateTime.now().withNano(0);
            var quiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(prefix, now.minusHours(1), now.minusMinutes(1), QuizMode.SYNCHRONIZED);
            var submissionIds = new ArrayList<Long>();
            for (int i = 1; i <= students; i++) {
                var submission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quiz, i, i != students, now.minusMinutes(2));
                participationUtilService.addSubmission(quiz, submission, prefix + "student" + i);
                submissionIds.add(submission.getId());
            }

            queryInterceptor.startQueryCount();
            quizSubmissionService.calculateAllResults(quiz.getId());
            var reads = queryInterceptor.getStatements().stream().filter(sql -> sql.startsWith("select ")).toList();
            assertThat(reads).hasSizeLessThanOrEqualTo(10);
            assertThat(reads).filteredOn(sql -> sql.contains(" join submitted_answer ")).hasSize(2);
            assertThat(reads).noneMatch(sql -> sql.contains(" from jhi_user ") || sql.contains(" from submitted_answer "));

            var users = ArgumentCaptor.forClass(String.class);
            var messages = ArgumentCaptor.forClass(StudentQuizParticipationWithSolutionsDTO.class);
            verify(websocketMessagingService, times(students)).sendMessageToUser(users.capture(), userTopic("/topic/exercise/" + quiz.getId() + "/participation"),
                    messages.capture());
            var solution = messages.getValue().exercise();
            var stored = quizSubmissionTestRepository.findLiveSubmissionsForGrading(quiz.getId(), submissionIds);
            assertThat(stored).hasSize(students);
            var exercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quiz.getId());
            for (int i = 0; i < students; i++) {
                var submission = stored.get(i);
                var participation = (StudentParticipation) submission.getParticipation();
                assertThat(users.getAllValues().get(i)).isEqualTo(prefix + "student" + (i + 1));
                assertThat(participation.getInitializationState()).isEqualTo(InitializationState.FINISHED);
                assertThat(submission.isSubmitted()).isTrue();
                assertThat(submission.getType()).isEqualTo(i == students - 1 ? SubmissionType.TIMEOUT : SubmissionType.MANUAL);
                if (submission.getType() == SubmissionType.MANUAL) {
                    assertThat(submission.getSubmissionDate()).isEqualTo(now.minusMinutes(2));
                }
                else {
                    assertThat(submission.getSubmissionDate()).isAfterOrEqualTo(now);
                }
                assertThat(submission.getSubmittedAnswers()).hasSize(3)
                        .allSatisfy(answer -> assertThat(answer.getScoreInPoints()).isEqualTo(answer.getQuizQuestion().scoreForAnswer(answer)));
                assertThat(submission.getScoreInPoints()).isEqualTo(submission.getScoreInPoints(exercise.getQuizQuestions()));
                var expected = new Result();
                expected.setSubmission(submission);
                expected.evaluateQuizSubmission(exercise);
                assertThat(submission.getResults()).singleElement().satisfies(result -> {
                    assertThat(result.getScore()).isEqualTo(expected.getScore());
                    assertThat(result.isRated()).isTrue();
                    assertThat(result.getAssessmentType()).isEqualTo(AssessmentType.AUTOMATIC);
                    assertThat(result.getCompletionDate()).isEqualTo(submission.getSubmissionDate());
                });
                // Compare with the regular post-quiz projection built independently from reloaded data.
                participation.setExercise(exercise);
                participation.setSubmissions(Set.of(submission));
                var message = messages.getAllValues().get(i);
                assertThat(message.exercise()).isSameAs(solution);
                // Timeout timestamps are generated during grading and stored with millisecond precision.
                assertThat(message).usingRecursiveComparison().withEqualsForType((a, b) -> Duration.between(a, b).abs().toMillis() == 0, ZonedDateTime.class)
                        .isEqualTo(StudentQuizParticipationWithSolutionsDTO.of(participation));
            }
        }

        /**
         * The result calculation after the quiz grades the submission the student saved, the oldest one, and sends the student that one only: the client shows the
         * first submission of the pushed participation, which must be the one that has the result.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
        void testCalculateAllResults_withTwoSubmissions_gradesAndSendsTheOldestOne() throws Throwable {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
            var participation = participationRepository.findByExerciseId(quizExercise.getId()).iterator().next();
            QuizSubmission oldest = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst();
            QuizSubmission newer = new QuizSubmission();
            newer.setParticipation(participation);
            // A participation has at most one open submission, so the second one is stored as a submitted one
            newer.setSubmitted(true);
            quizSubmissionTestRepository.save(newer);
            var payload = QuizSubmissionRequests.of(QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null));
            quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), payload, student, false);

            quizSubmissionService.calculateAllResults(quizExercise.getId());

            var sent = ArgumentCaptor.forClass(StudentQuizParticipationWithSolutionsDTO.class);
            verify(websocketMessagingService, timeout(5000)).sendMessageToUser(eq(student.getLogin()), userTopic("/topic/exercise/" + quizExercise.getId() + "/participation"),
                    sent.capture());
            assertThat(sent.getValue().submissions()).singleElement().satisfies(submission -> {
                assertThat(submission.id()).isEqualTo(oldest.getId());
                assertThat(submission.results()).hasSize(1);
            });
        }

        /**
         * Saving again writes to the stored answers instead of replacing them: an answer to a question that is still answered keeps its row, so nothing is deleted and
         * inserted for it, and only the answer to a question that is not answered any more goes.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizSaveLiveMode_updatesTheStoredAnswersInPlace() throws Throwable {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);
            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            long exerciseId = quizExercise.getId();
            long unansweredQuestionId = quizExercise.getQuizQuestions().get(2).getId();

            var firstPayload = QuizSubmissionRequests.of(QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null));
            quizSubmissionService.saveSubmissionForLiveMode(exerciseId, firstPayload, student, false);
            var answerIdsBefore = storedAnswerIdByQuestionId(exerciseId);

            // the second save changes the answers and leaves the third question unanswered
            var changedSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 12, false, null);
            changedSubmission.getSubmittedAnswers().removeIf(answer -> answer.getQuizQuestion().getId().equals(unansweredQuestionId));
            var secondPayload = QuizSubmissionRequests.of(changedSubmission);
            quizSubmissionService.saveSubmissionForLiveMode(exerciseId, secondPayload, student, false);
            var answerIdsAfter = storedAnswerIdByQuestionId(exerciseId);

            assertThat(answerIdsBefore).hasSize(3);
            assertThat(answerIdsAfter).as("the answers to the questions that are still answered keep their rows").hasSize(2).containsAllEntriesOf(
                    answerIdsBefore.entrySet().stream().filter(entry -> entry.getKey() != unansweredQuestionId).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
            assertThat(answerIdsAfter).as("and the answer to the question that is not answered any more is gone").doesNotContainKey(unansweredQuestionId);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void concurrentExamSavesWithDisjointAnswersKeepOneCompleteSnapshot() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);
            long exerciseId = quizExercise.getId();
            var participation = participationRepository.findByExerciseId(exerciseId).iterator().next();
            long storedSubmissionId = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst().getId();
            QuizExercise exercise = quizExercise;
            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");

            // All three requests replace the same initially empty submission. No pair conflicts on a question id.
            var start = new CountDownLatch(1);
            var ready = new CountDownLatch(3);
            try (var executor = Executors.newFixedThreadPool(3)) {
                var futures = new ArrayList<Future<?>>();
                for (var question : exercise.getQuizQuestions()) {
                    var snapshot = QuizExerciseFactory.generateSubmissionForThreeQuestions(exercise, 1, true, ZonedDateTime.now());
                    snapshot.setId(storedSubmissionId);
                    snapshot.getSubmittedAnswers().removeIf(answer -> !answer.getQuizQuestion().getId().equals(question.getId()));
                    assertThat(snapshot.getSubmittedAnswers()).hasSize(1);
                    futures.add(executor.submit(() -> {
                        ready.countDown();
                        start.await(10, TimeUnit.SECONDS);
                        quizSubmissionService.saveSubmissionForExamMode(exercise, snapshot, student, null);
                        return null;
                    }));
                }
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                for (var future : futures) {
                    future.get(30, TimeUnit.SECONDS);
                }
            }

            var stored = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst();
            assertThat(stored.getSubmittedAnswers()).hasSize(1);
        }

        /**
         * The exam mode marks every save as submitted and lets the student save again, so unlike the live mode it must not reject a save of a submitted submission. It
         * still has to keep one answer per question when saves arrive together.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizExamModeSave_savesTogether_keepOneAnswerPerQuestion() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);
            long exerciseId = quizExercise.getId();
            var participation = participationRepository.findByExerciseId(exerciseId).iterator().next();
            long storedSubmissionId = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst().getId();
            QuizExercise exercise = quizExercise;
            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");

            int requests = 4;
            var executor = Executors.newFixedThreadPool(requests);
            var start = new CountDownLatch(1);
            try {
                var futures = new ArrayList<Future<?>>();
                for (int i = 0; i < requests; i++) {
                    futures.add(executor.submit(() -> {
                        var saved = QuizExerciseFactory.generateSubmissionForThreeQuestions(exercise, 1, true, ZonedDateTime.now());
                        saved.setId(storedSubmissionId);
                        start.await();
                        // All four saves start with the same three questions and must succeed.
                        quizSubmissionService.saveSubmissionForExamMode(exercise, saved, student, null);
                        return null;
                    }));
                }
                start.countDown();
                for (var future : futures) {
                    future.get(30, TimeUnit.SECONDS);
                }
            }
            finally {
                executor.shutdownNow();
            }

            var answers = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst().getSubmittedAnswers();
            assertThat(answers).hasSize(3);
            assertThat(answers.stream().map(answer -> answer.getQuizQuestion().getId())).doesNotHaveDuplicates();

            // A later autosave updates one existing selection and clears the other two, without replacing the retained row.
            var before = storedAnswerIdByQuestionId(exerciseId);
            var freshQuiz = quizExerciseTestRepository.findByIdWithQuestionsElseThrow(exerciseId);
            var changed = QuizExerciseFactory.generateSubmissionForThreeQuestions(freshQuiz, 2, true, ZonedDateTime.now());
            changed.setId(storedSubmissionId);
            changed.getSubmittedAnswers().removeIf(answer -> !(answer instanceof MultipleChoiceSubmittedAnswer));
            var selection = (MultipleChoiceSubmittedAnswer) changed.getSubmittedAnswers().iterator().next();
            queryInterceptor.startQueryCount();
            quizSubmissionService.saveSubmissionForExamMode(freshQuiz, changed, student, null);
            assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.startsWith("insert into submitted_answer ") || sql.contains(" from quiz_question "));
            var persisted = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst().getSubmittedAnswers();
            assertThat(persisted).singleElement().isInstanceOfSatisfying(MultipleChoiceSubmittedAnswer.class, answer -> {
                assertThat(answer.getId()).isEqualTo(before.get(selection.getQuizQuestion().getId()));
                assertThat(answer.toSelectedIds()).isEqualTo(selection.toSelectedIds());
            });
        }

        /**
         * The server keeps one answer per question, and the database refuses a second one as well, so that no writer can store it by mistake.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizSubmission_secondAnswerToAQuestionIsRefusedByTheDatabase() throws Throwable {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);
            var student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            var payload = QuizSubmissionRequests.of(QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null));
            quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), payload, student, false);
            var participationId = participationRepository.findByExerciseId(quizExercise.getId()).iterator().next().getId();
            var submission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participationId).getFirst();
            var answeredQuestion = submission.getSubmittedAnswers().iterator().next().getQuizQuestion();

            submission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(answeredQuestion, true));

            assertThatThrownBy(() -> quizSubmissionTestRepository.save(submission)).isInstanceOf(DataIntegrityViolationException.class);
        }

        private Map<Long, Long> storedAnswerIdByQuestionId(long exerciseId) {
            var participationId = participationRepository.findByExerciseId(exerciseId).iterator().next().getId();
            return quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participationId).getFirst().getSubmittedAnswers().stream()
                    .collect(Collectors.toMap(answer -> answer.getQuizQuestion().getId(), SubmittedAnswer::getId));
        }

        @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
        @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
        @EnumSource(QuizMode.class)
        void testQuizSubmitLiveMode_badRequest_alreadySubmitted(QuizMode quizMode) throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusSeconds(5), ZonedDateTime.now().plusSeconds(10), quizMode);
            quizExercise.setDuration(10);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            if (quizMode != QuizMode.SYNCHRONIZED) {
                var batch = quizBatchService.save(QuizExerciseFactory.generateQuizBatch(quizExercise, ZonedDateTime.now().minusSeconds(5)));
                request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(batch.getPassword()), QuizBatchDTO.class,
                        HttpStatus.OK);
            }

            // create a submission for the first time
            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now());
            // submit quiz for the second time, expected status = BAD_REQUEST
            request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true", QuizSubmissionRequests.of(quizSubmission),
                    QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);
            request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true", QuizSubmissionRequests.of(quizSubmission),
                    QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.BAD_REQUEST);
        }

        /**
         * Regression test for #12584: a stale client-side AnswerOption id (e.g. from a tab opened before the quiz was re-imported) used to abort the whole live save with
         * {@code ObjectNotFoundException} because Hibernate's merge cascade couldn't resolve the reference. The DTO conversion now silently drops unknown references during
         * the request → entity build step.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testQuizSubmitLiveMode_ignoresStaleAnswerOptionIds() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);

            // Corrupt the MC submitted answer: inject an AnswerOption whose id does not exist in the database. Before #12584 this caused the save to fail with
            // ObjectNotFoundException; now it must be silently dropped and the remaining valid selections must still be persisted.
            MultipleChoiceSubmittedAnswer mcAnswer = quizSubmission.getSubmittedAnswers().stream().filter(MultipleChoiceSubmittedAnswer.class::isInstance)
                    .map(MultipleChoiceSubmittedAnswer.class::cast).findFirst().orElseThrow();
            int validSelectionCount = mcAnswer.getSelectedOptions().size();
            JsonNode payload = withStaleSelection(quizSubmission, mcAnswer, "selectedOptions", Map.of("id", Long.MAX_VALUE));

            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    payload, QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);

            assertThat(updatedSubmission.submitted()).isTrue();
            QuizSubmission storedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(updatedSubmission.id());
            MultipleChoiceSubmittedAnswer persistedMcAnswer = storedSubmission.getSubmittedAnswers().stream().filter(MultipleChoiceSubmittedAnswer.class::isInstance)
                    .map(MultipleChoiceSubmittedAnswer.class::cast).findFirst().orElseThrow();
            assertThat(persistedMcAnswer.toSelectedIds()).hasSize(validSelectionCount).doesNotContain(Long.MAX_VALUE);
        }

        /**
         * Lenient DTO conversion drops the entire submitted answer when its quizQuestion id no longer matches a question
         * on the server-side quiz, instead of failing the whole submit. The other valid answers must still be persisted.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testQuizSubmitLiveMode_dropsAnswerWithStaleQuizQuestionId() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);
            int validAnswerCount = quizSubmission.getSubmittedAnswers().size() - 1;

            // Repoint one answer's question to a non-existent id; the conversion must silently drop this answer.
            ShortAnswerSubmittedAnswer saAnswer = quizSubmission.getSubmittedAnswers().stream().filter(ShortAnswerSubmittedAnswer.class::isInstance)
                    .map(ShortAnswerSubmittedAnswer.class::cast).findFirst().orElseThrow();
            ShortAnswerQuestion staleQuestion = new ShortAnswerQuestion();
            staleQuestion.setId(Long.MAX_VALUE);
            saAnswer.setQuizQuestion(staleQuestion);

            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    QuizSubmissionRequests.of(quizSubmission), QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);

            assertThat(updatedSubmission.submitted()).isTrue();
            assertThat(updatedSubmission.submittedAnswers()).hasSize(validAnswerCount);
            QuizSubmission storedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(updatedSubmission.id());
            assertThat(storedSubmission.getSubmittedAnswers()).hasSize(validAnswerCount).noneMatch(ShortAnswerSubmittedAnswer.class::isInstance);
        }

        /**
         * Lenient DTO conversion drops a submitted answer when its runtime type does not match the question's type
         * (e.g. a multiple-choice answer payload bound to a short-answer question). Other valid answers survive.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testQuizSubmitLiveMode_dropsAnswerWithMismatchedType() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);
            int validAnswerCount = quizSubmission.getSubmittedAnswers().size() - 1;

            // Pair a multiple-choice answer with a short-answer question id; type mismatch must drop the answer.
            MultipleChoiceSubmittedAnswer mcAnswer = quizSubmission.getSubmittedAnswers().stream().filter(MultipleChoiceSubmittedAnswer.class::isInstance)
                    .map(MultipleChoiceSubmittedAnswer.class::cast).findFirst().orElseThrow();
            QuizQuestion saQuestion = quizExercise.getQuizQuestions().stream().filter(ShortAnswerQuestion.class::isInstance).findFirst().orElseThrow();
            mcAnswer.setQuizQuestion(saQuestion);

            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    QuizSubmissionRequests.of(quizSubmission), QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);

            assertThat(updatedSubmission.submitted()).isTrue();
            assertThat(updatedSubmission.submittedAnswers()).hasSize(validAnswerCount);
            QuizSubmission storedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(updatedSubmission.id());
            // Specifically the multiple-choice answer must be dropped (the one whose runtime type didn't match its
            // re-pointed question); the drag-and-drop and short-answer answers must remain.
            assertThat(storedSubmission.getSubmittedAnswers()).hasSize(validAnswerCount).noneMatch(MultipleChoiceSubmittedAnswer.class::isInstance)
                    .anyMatch(DragAndDropSubmittedAnswer.class::isInstance).anyMatch(ShortAnswerSubmittedAnswer.class::isInstance);
        }

        /**
         * Lenient DTO conversion drops a single drag-and-drop mapping whose dragItem id no longer resolves on the
         * server-side question, instead of failing the whole submit. The other valid mappings on the same answer
         * (and the other answers) survive.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testQuizSubmitLiveMode_ignoresStaleDragItemIds() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);

            // Inject a mapping whose dragItem id does not exist; it must be silently dropped while existing valid
            // mappings on the same answer are preserved.
            DragAndDropSubmittedAnswer dndAnswer = quizSubmission.getSubmittedAnswers().stream().filter(DragAndDropSubmittedAnswer.class::isInstance)
                    .map(DragAndDropSubmittedAnswer.class::cast).findFirst().orElseThrow();
            DragAndDropQuestion dndQuestion = (DragAndDropQuestion) dndAnswer.getQuizQuestion();
            int validMappingCount = dndAnswer.getMappings().size();
            JsonNode payload = withStaleSelection(quizSubmission, dndAnswer, "mappings",
                    Map.of("dragItem", Map.of("id", Long.MAX_VALUE), "dropLocation", Map.of("id", dndQuestion.getDropLocations().getFirst().getId())));

            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    payload, QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);

            assertThat(updatedSubmission.submitted()).isTrue();
            QuizSubmission storedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(updatedSubmission.id());
            DragAndDropSubmittedAnswer persistedDndAnswer = storedSubmission.getSubmittedAnswers().stream().filter(DragAndDropSubmittedAnswer.class::isInstance)
                    .map(DragAndDropSubmittedAnswer.class::cast).findFirst().orElseThrow();
            assertThat(persistedDndAnswer.toDnDMapping()).hasSize(validMappingCount).extracting(DnDMapping::dragItemId).doesNotContain(Long.MAX_VALUE);
        }

        /**
         * Symmetric to {@code testQuizSubmitLiveMode_ignoresStaleDragItemIds}: the lenient DTO conversion must also drop
         * a single drag-and-drop mapping whose dropLocation id no longer resolves on the server-side question, instead
         * of failing the whole submit.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testQuizSubmitLiveMode_ignoresStaleDropLocationIds() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);

            DragAndDropSubmittedAnswer dndAnswer = quizSubmission.getSubmittedAnswers().stream().filter(DragAndDropSubmittedAnswer.class::isInstance)
                    .map(DragAndDropSubmittedAnswer.class::cast).findFirst().orElseThrow();
            DragAndDropQuestion dndQuestion = (DragAndDropQuestion) dndAnswer.getQuizQuestion();
            int validMappingCount = dndAnswer.getMappings().size();
            JsonNode payload = withStaleSelection(quizSubmission, dndAnswer, "mappings",
                    Map.of("dragItem", Map.of("id", dndQuestion.getDragItems().getFirst().getId()), "dropLocation", Map.of("id", Long.MAX_VALUE)));

            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    payload, QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);

            assertThat(updatedSubmission.submitted()).isTrue();
            QuizSubmission storedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(updatedSubmission.id());
            DragAndDropSubmittedAnswer persistedDndAnswer = storedSubmission.getSubmittedAnswers().stream().filter(DragAndDropSubmittedAnswer.class::isInstance)
                    .map(DragAndDropSubmittedAnswer.class::cast).findFirst().orElseThrow();
            assertThat(persistedDndAnswer.toDnDMapping()).hasSize(validMappingCount).extracting(DnDMapping::dropLocationId).doesNotContain(Long.MAX_VALUE);
        }

        /**
         * Lenient DTO conversion drops a single short-answer submitted text whose spot id no longer resolves on the
         * server-side question, instead of failing the whole submit. The other valid texts on the same answer survive.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testQuizSubmitLiveMode_ignoresStaleSpotIds() throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);

            ShortAnswerSubmittedAnswer saAnswer = quizSubmission.getSubmittedAnswers().stream().filter(ShortAnswerSubmittedAnswer.class::isInstance)
                    .map(ShortAnswerSubmittedAnswer.class::cast).findFirst().orElseThrow();
            int validTextCount = saAnswer.getSubmittedTexts().size();
            JsonNode payload = withStaleSelection(quizSubmission, saAnswer, "submittedTexts", Map.of("spot", Map.of("id", Long.MAX_VALUE), "text", "text-with-stale-spot-id"));

            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    payload, QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);

            assertThat(updatedSubmission.submitted()).isTrue();
            QuizSubmission storedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(updatedSubmission.id());
            ShortAnswerSubmittedAnswer persistedSaAnswer = storedSubmission.getSubmittedAnswers().stream().filter(ShortAnswerSubmittedAnswer.class::isInstance)
                    .map(ShortAnswerSubmittedAnswer.class::cast).findFirst().orElseThrow();
            assertThat(persistedSaAnswer.toSAMappings()).hasSize(validTextCount).extracting(SAMapping::spotId).doesNotContain(Long.MAX_VALUE);
        }

        /**
         * End-to-end correctness check: a complete live submit (with a correct answer to every question) must be persisted exactly as the
         * student submitted, scored correctly per question, and produce the expected total score.
         * <p>
         * This is the round-trip "happy path" assertion that complements the lenient-conversion edge cases — if the DTO conversion ever
         * silently drops, mis-routes, or duplicates an answer, this test catches it because each question's persisted answer is checked
         * against the expected selection / mapping / text.
         */
        @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        @EnumSource(QuizMode.class)
        void testQuizSubmitLiveMode_persistsAllAnswerTypesCorrectly(QuizMode quizMode) throws Exception {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, quizMode);
            quizExercise.setDuration(600);
            quizExercise = quizExerciseService.save(quizExercise);

            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);
            if (quizMode != QuizMode.SYNCHRONIZED) {
                var batch = quizBatchService.save(QuizExerciseFactory.generateQuizBatch(quizExercise, ZonedDateTime.now().minusSeconds(10)));
                request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(batch.getPassword()), QuizBatchDTO.class,
                        HttpStatus.OK);
            }

            // Build a fully correct submission for all three question types and capture the expected per-question selections so we can
            // assert the persisted state matches them exactly (not just by count).
            QuizSubmission quizSubmission = new QuizSubmission();
            for (var question : quizExercise.getQuizQuestions()) {
                var correctAnswer = QuizExerciseFactory.generateSubmittedAnswerFor(question, true);
                quizSubmission.addSubmittedAnswers(correctAnswer);
            }
            QuizSubmissionBeforeEvaluationDTO updatedSubmission = request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true",
                    QuizSubmissionRequests.of(quizSubmission), QuizSubmissionBeforeEvaluationDTO.class, HttpStatus.OK);

            assertThat(updatedSubmission.submitted()).as("submitted flag must be flipped server-side").isTrue();
            assertThat(updatedSubmission.submissionDate()).as("submission date must be assigned server-side").isNotNull();
            assertThat(updatedSubmission.submittedAnswers()).as("server must persist exactly one answer per question type").hasSize(quizExercise.getQuizQuestions().size());

            // For each question, verify the persisted answer matches what the student submitted (selections, mappings, or texts).
            // This catches any DTO-conversion regression where an answer is silently dropped, mis-typed, or attached to the wrong question.
            QuizSubmission storedSubmission = quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(updatedSubmission.id());
            for (var question : quizExercise.getQuizQuestions()) {
                SubmittedAnswer persistedAnswer = storedSubmission.getSubmittedAnswerForQuestion(question);
                assertThat(persistedAnswer).as("an answer must be persisted for every question (id=%s)", question.getId()).isNotNull();
                if (question instanceof MultipleChoiceQuestion mcQuestion) {
                    var expectedCorrectIds = mcQuestion.getAnswerOptions().stream().filter(opt -> Boolean.TRUE.equals(opt.isIsCorrect())).map(AnswerOption::getId)
                            .collect(Collectors.toSet());
                    var persistedSelectedIds = ((MultipleChoiceSubmittedAnswer) persistedAnswer).toSelectedIds();
                    assertThat(persistedSelectedIds).as("MC: persisted selected option ids must match the correct ones the student picked").isEqualTo(expectedCorrectIds);
                }
                else if (question instanceof DragAndDropQuestion) {
                    var persistedMappings = ((DragAndDropSubmittedAnswer) persistedAnswer).getMappings();
                    var persistedPairs = persistedMappings.stream().map(m -> Map.entry(m.getDragItem().getId(), m.getDropLocation().getId())).collect(Collectors.toSet());
                    var expectedPairs = ((DragAndDropQuestion) question).getCorrectMappings().stream().map(m -> Map.entry(m.getDragItem().getId(), m.getDropLocation().getId()))
                            .collect(Collectors.toSet());
                    assertThat(persistedPairs).as("DnD: persisted (dragItem, dropLocation) id pairs must match the correct mappings").isEqualTo(expectedPairs);
                }
                else if (question instanceof ShortAnswerQuestion saQuestion) {
                    var persistedTexts = ((ShortAnswerSubmittedAnswer) persistedAnswer).getSubmittedTexts();
                    var persistedSpotIds = persistedTexts.stream().map(t -> t.getSpot().getId()).collect(Collectors.toSet());
                    var expectedSpotIds = saQuestion.getSpots().stream().map(ShortAnswerSpot::getId).collect(Collectors.toSet());
                    assertThat(persistedSpotIds).as("SA: persisted submitted-text spot ids must cover every spot the student answered").isEqualTo(expectedSpotIds);
                    persistedTexts.forEach(t -> assertThat(t.getText()).as("SA: each persisted text must be non-blank (lifted from the request body)").isNotBlank());
                }
            }
        }

        /**
         * A client always sends all answers of the quiz. Only the row of the answer that the student changed may be written, and its new content must be stored.
         */
        @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        @ValueSource(classes = { MultipleChoiceQuestion.class, DragAndDropQuestion.class, ShortAnswerQuestion.class })
        void testQuizSaveLiveMode_writesOnlyTheChangedAnswer(Class<? extends QuizQuestion> changedQuestionType) throws Throwable {
            QuizExercise quizExercise = startQuiz(createActiveQuiz());
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            QuizSubmission firstSubmission = new QuizSubmission();
            QuizSubmission changedSubmission = new QuizSubmission();
            for (QuizQuestion question : quizExercise.getQuizQuestions()) {
                firstSubmission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(question, false));
                changedSubmission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(question, changedQuestionType.isInstance(question)));
            }
            quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), livePayload(firstSubmission), student, false);
            assertThat(contentByQuestionId(storedSubmission(quizExercise))).isEqualTo(contentByQuestionId(firstSubmission)).isNotEqualTo(contentByQuestionId(changedSubmission));

            RowUpdates updates = countUpdates(() -> quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), livePayload(changedSubmission), student, false));

            assertThat(updates).isEqualTo(new RowUpdates(1, 1));
            assertThat(contentByQuestionId(storedSubmission(quizExercise))).isEqualTo(contentByQuestionId(changedSubmission));
        }

        /**
         * The clients send an empty text for a blank field. The stored JSON omits it, which must not make the answer look changed.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizSaveLiveMode_unchangedAnswersAreNotWritten() throws Throwable {
            QuizExercise quizExercise = startQuiz(createActiveQuiz());
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            QuizSubmission submission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);
            quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), withOneBlankShortAnswerText(livePayload(submission)), student, false);
            ZonedDateTime firstSubmissionDate = storedSubmission(quizExercise).getSubmissionDate();

            RowUpdates updates = countUpdates(
                    () -> quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), withOneBlankShortAnswerText(livePayload(submission)), student, false));

            assertThat(updates).isEqualTo(new RowUpdates(0, 1));
            assertThat(storedSubmission(quizExercise).getSubmissionDate().toInstant()).isAfter(firstSubmissionDate.toInstant());
        }

        /**
         * From 11 mappings or texts on, a HashSet of these objects has an unpredictable order, because they all have the same hash code. If the server reordered them, the
         * unchanged
         * answers would look changed.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizSaveLiveMode_unchangedLargeAnswersAreNotWritten() throws Throwable {
            int size = 15;
            QuizExercise unsavedQuizExercise = createActiveQuiz();
            DragAndDropQuestion unsavedDragAndDropQuestion = (DragAndDropQuestion) unsavedQuizExercise.getQuizQuestions().get(1);
            while (unsavedDragAndDropQuestion.getDropLocations().size() < size) {
                unsavedDragAndDropQuestion.addDropLocation(new DropLocation().posX(10D).posY(10D).height(10D).width(10D));
                unsavedDragAndDropQuestion.addDragItem(new DragItem().text("item"));
            }
            ShortAnswerQuestion unsavedShortAnswerQuestion = (ShortAnswerQuestion) unsavedQuizExercise.getQuizQuestions().get(2);
            while (unsavedShortAnswerQuestion.getSpots().size() < size) {
                unsavedShortAnswerQuestion.addSpot(new ShortAnswerSpot().spotNr(unsavedShortAnswerQuestion.getSpots().size() + 1).width(1));
            }
            QuizExercise quizExercise = startQuiz(unsavedQuizExercise);
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");

            DragAndDropQuestion dragAndDropQuestion = (DragAndDropQuestion) quizExercise.getQuizQuestions().get(1);
            DragAndDropSubmittedAnswer dragAndDropAnswer = new DragAndDropSubmittedAnswer();
            dragAndDropAnswer.setQuizQuestion(dragAndDropQuestion);
            IntStream.range(0, size).forEach(i -> dragAndDropAnswer
                    .addMappings(new DragAndDropMapping().dragItem(dragAndDropQuestion.getDragItems().get(i)).dropLocation(dragAndDropQuestion.getDropLocations().get(i))));
            ShortAnswerQuestion shortAnswerQuestion = (ShortAnswerQuestion) quizExercise.getQuizQuestions().get(2);
            ShortAnswerSubmittedAnswer shortAnswer = new ShortAnswerSubmittedAnswer();
            shortAnswer.setQuizQuestion(shortAnswerQuestion);
            shortAnswerQuestion.getSpots().forEach(spot -> shortAnswer.addSubmittedTexts(submittedText(spot, "text " + spot.getId())));
            QuizSubmission submission = new QuizSubmission().addSubmittedAnswers(dragAndDropAnswer).addSubmittedAnswers(shortAnswer);
            // Serialized once, because serializing the entity again would already change the order. The client sends its answers in the same order every time.
            String clientJson = jsonMapper.writeValueAsString(QuizSubmissionRequests.of(submission));
            quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(), jsonMapper.readValue(clientJson, QuizSubmissionFromLiveClientDTO.class), student, false);
            assertThat(contentByQuestionId(storedSubmission(quizExercise))).isEqualTo(contentByQuestionId(submission));

            RowUpdates updates = countUpdates(() -> quizSubmissionService.saveSubmissionForLiveMode(quizExercise.getId(),
                    jsonMapper.readValue(clientJson, QuizSubmissionFromLiveClientDTO.class), student, false));

            assertThat(updates).isEqualTo(new RowUpdates(0, 1));
        }

        /**
         * An autosave without changes writes no answers, but it is still a save: it updates the submission date and adds a version.
         */
        @ParameterizedTest
        @ValueSource(booleans = { false, true })
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizExamModeSave_unchangedAnswersAreNotWritten(boolean blank) throws Throwable {
            QuizExercise quizExercise = startQuiz(createActiveQuiz());
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            QuizSubmission submission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);
            var payload = blank ? withOneBlankShortAnswerText(livePayload(submission)) : livePayload(submission);
            long submissionId = storedSubmission(quizExercise).getId();
            saveForExam(quizExercise, payload, submissionId, student);
            await().untilAsserted(() -> assertThat(submissionVersionRepository.findVersionRowsBySubmissionId(submissionId)).hasSize(1));
            ZonedDateTime firstSubmissionDate = storedSubmission(quizExercise).getSubmissionDate();

            RowUpdates updates = countUpdates(() -> saveForExam(quizExercise, payload, submissionId, student));

            assertThat(updates).isEqualTo(new RowUpdates(0, 1));
            assertThat(storedSubmission(quizExercise).getSubmissionDate().toInstant()).isAfter(firstSubmissionDate.toInstant());
            await().untilAsserted(() -> assertThat(submissionVersionRepository.findVersionRowsBySubmissionId(submissionId)).hasSize(2));
        }

        /**
         * The exam timeline shows a version in the view of the student, so it needs the chosen elements, but never what would have been correct.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizExamModeSave_versionContainsTheAnswersWithoutTheSolutions() throws Throwable {
            QuizExercise quizExercise = startQuiz(createActiveQuiz());
            User student = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
            QuizSubmission submission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);
            long submissionId = storedSubmission(quizExercise).getId();

            saveForExam(quizExercise, livePayload(submission), submissionId, student);

            await().untilAsserted(() -> assertThat(submissionVersionRepository.findVersionRowsBySubmissionId(submissionId)).hasSize(1));
            String content = submissionVersionRepository.findVersionRowsBySubmissionId(submissionId).getFirst().content();
            assertThat(content).doesNotContain("isCorrect", "correctMappings", "solutions");
            Map<Long, JsonNode> answers = new HashMap<>();
            jsonMapper.readTree(content).forEach(answer -> answers.put(answer.at("/quizQuestion/id").asLong(), answer));
            assertThat(answers).hasSize(3);
            for (SubmittedAnswer expected : submission.getSubmittedAnswers()) {
                JsonNode answer = answers.get(expected.getQuizQuestion().getId());
                switch (expected) {
                    case MultipleChoiceSubmittedAnswer multipleChoice -> {
                        assertThat(answer.path("type").asString()).isEqualTo("multiple-choice");
                        assertThat(answer.path("selectedOptions")).extracting(option -> option.path("id").asLong())
                                .containsExactlyInAnyOrderElementsOf(multipleChoice.toSelectedIds());
                    }
                    case DragAndDropSubmittedAnswer dragAndDrop -> {
                        assertThat(answer.path("type").asString()).isEqualTo("drag-and-drop");
                        assertThat(answer.path("mappings"))
                                .extracting(mapping -> tuple(mapping.at("/dragItem/id").asLong(), mapping.at("/dragItem/text").asString(), mapping.at("/dropLocation/id").asLong()))
                                .containsExactlyInAnyOrderElementsOf(dragAndDrop.getMappings().stream().map(mapping -> tuple(mapping.getDragItem().getId(),
                                        Objects.requireNonNullElse(mapping.getDragItem().getText(), ""), mapping.getDropLocation().getId())).toList());
                    }
                    case ShortAnswerSubmittedAnswer shortAnswer -> {
                        assertThat(answer.path("type").asString()).isEqualTo("short-answer");
                        assertThat(answer.path("submittedTexts")).extracting(text -> tuple(text.at("/spot/id").asLong(), text.path("text").asString()))
                                .containsExactlyInAnyOrderElementsOf(shortAnswer.getSubmittedTexts().stream().map(text -> tuple(text.getSpot().getId(), text.getText())).toList());
                    }
                    default -> throw new AssertionError("Unexpected answer " + expected);
                }
            }
        }

        /**
         * An autosave that is still running when the student hands in the exam may change an answer the hand-in would leave unwritten, because it matches the row it read. The
         * hand-in has to wait for the autosave, so that all stored answers are the ones it sent.
         */
        @Test
        @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
        void testQuizExamModeSave_handInWaitsForRunningAutosave() throws Exception {
            // the wait for the lock is observed through a system function of PostgreSQL
            assumePostgres();
            QuizExercise quizExercise = startQuiz(createActiveQuiz());
            long submissionId = storedSubmission(quizExercise).getId();
            quizSubmissionTestRepository.saveUpdatingStoredAnswers(examSubmission(quizExercise, submissionId, Set.of()));
            // compared to the stored answers, the autosave changes only the short answer and the hand-in only the multiple choice answer
            QuizSubmission autosave = examSubmission(quizExercise, submissionId, Set.of(ShortAnswerQuestion.class));
            QuizSubmission handIn = examSubmission(quizExercise, submissionId, Set.of(MultipleChoiceQuestion.class));
            var expectedContent = contentByQuestionId(handIn);

            try (var executor = Executors.newSingleThreadExecutor()) {
                Future<?> runningHandIn = new TransactionTemplate(transactionManager).execute(status -> {
                    quizSubmissionTestRepository.saveUpdatingStoredAnswers(autosave);
                    quizSubmissionTestRepository.flush();
                    int autosaveSession = new JdbcTemplate(dataSource).queryForObject("SELECT pg_backend_pid()", Integer.class);
                    Future<?> future = executor.submit(() -> quizSubmissionTestRepository.saveUpdatingStoredAnswers(handIn));
                    await("the hand-in waits for the autosave").until(() -> isBlockingAnotherSession(autosaveSession));
                    return future;
                });
                runningHandIn.get(30, TimeUnit.SECONDS);
            }

            assertThat(contentByQuestionId(storedSubmission(quizExercise))).isEqualTo(expectedContent);
        }

        /**
         * Uses a connection of its own, because PostgreSQL shows a transaction the same list of sessions on every read.
         */
        private boolean isBlockingAnotherSession(int session) throws SQLException {
            try (Connection connection = dataSource.getConnection();
                    var statement = connection.prepareStatement("SELECT EXISTS (SELECT 1 FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid)))")) {
                statement.setInt(1, session);
                try (var result = statement.executeQuery()) {
                    return result.next() && result.getBoolean(1);
                }
            }
        }

        private QuizSubmission examSubmission(QuizExercise quizExercise, long submissionId, Set<Class<? extends QuizQuestion>> changedQuestionTypes) {
            QuizSubmission submission = new QuizSubmission();
            for (QuizQuestion question : quizExercise.getQuizQuestions()) {
                submission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(question, changedQuestionTypes.contains(question.getClass())));
            }
            QuizSubmission submissionFromClient = quizSubmissionService.buildSubmissionFromLiveClientDTO(livePayload(submission), quizExercise);
            submissionFromClient.setId(submissionId);
            submissionFromClient.setSubmitted(true);
            submissionFromClient.setSubmissionDate(ZonedDateTime.now());
            submissionFromClient.setParticipation(participationRepository.findByExerciseId(quizExercise.getId()).iterator().next());
            return submissionFromClient;
        }

        private QuizExercise createActiveQuiz() {
            QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), null, QuizMode.SYNCHRONIZED);
            quizExercise.setDuration(600);
            return quizExercise;
        }

        private QuizExercise startQuiz(QuizExercise unsavedQuizExercise) throws Exception {
            QuizExercise quizExercise = quizExerciseService.save(unsavedQuizExercise);
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);
            return quizExercise;
        }

        private QuizSubmissionFromLiveClientDTO livePayload(QuizSubmission submission) {
            return QuizSubmissionRequests.of(submission);
        }

        private QuizSubmissionFromLiveClientDTO withOneBlankShortAnswerText(QuizSubmissionFromLiveClientDTO payload) {
            Set<SubmittedAnswerFromLiveClientDTO> answers = payload.submittedAnswers().stream().map(answer -> {
                if (!(answer instanceof ShortAnswerSubmittedAnswerFromLiveClientDTO shortAnswer)) {
                    return answer;
                }
                long blankSpotId = shortAnswer.submittedTexts().stream().mapToLong(text -> text.spot().id()).min().orElseThrow();
                return new ShortAnswerSubmittedAnswerFromLiveClientDTO(shortAnswer.quizQuestion(), shortAnswer.submittedTexts().stream()
                        .map(text -> text.spot().id() == blankSpotId ? new ShortAnswerSubmittedTextFromLiveClientDTO("", text.spot()) : text).collect(Collectors.toSet()));
            }).collect(Collectors.toSet());
            return new QuizSubmissionFromLiveClientDTO(payload.id(), answers);
        }

        private void saveForExam(QuizExercise quizExercise, QuizSubmissionFromLiveClientDTO payload, long submissionId, User student) {
            QuizSubmission submissionFromClient = quizSubmissionService.buildSubmissionFromLiveClientDTO(payload, quizExercise);
            submissionFromClient.setId(submissionId);
            quizSubmissionService.saveSubmissionForExamMode(quizExercise, submissionFromClient, student, null);
        }

        private QuizSubmission storedSubmission(QuizExercise quizExercise) {
            var participation = participationRepository.findByExerciseId(quizExercise.getId()).iterator().next();
            return quizSubmissionTestRepository.findWithEagerSubmittedAnswersByParticipationId(participation.getId()).getFirst();
        }

        private static Map<Long, Set<?>> contentByQuestionId(QuizSubmission submission) {
            return submission.getSubmittedAnswers().stream().collect(Collectors.toMap(answer -> answer.getQuizQuestion().getId(), answer -> switch (answer) {
                case MultipleChoiceSubmittedAnswer multipleChoiceAnswer -> multipleChoiceAnswer.toSelectedIds();
                case DragAndDropSubmittedAnswer dragAndDropAnswer -> dragAndDropAnswer.toDnDMapping();
                case ShortAnswerSubmittedAnswer shortAnswer -> shortAnswer.toSAMappings();
                default -> throw new IllegalArgumentException("Unknown answer type " + answer);
            }));
        }

        /**
         * The number of rows an operation updates. A count of the SQL statements does not show it, because Hibernate batches the updates of several rows into one statement.
         */
        private record RowUpdates(long answers, long submissions) {
        }

        private RowUpdates countUpdates(Executable operation) throws Throwable {
            var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
            statistics.setStatisticsEnabled(true);
            statistics.clear();
            try {
                operation.execute();
                long answers = Stream.of(MultipleChoiceSubmittedAnswer.class, DragAndDropSubmittedAnswer.class, ShortAnswerSubmittedAnswer.class)
                        .mapToLong(answerType -> statistics.getEntityStatistics(answerType.getName()).getUpdateCount()).sum();
                return new RowUpdates(answers, statistics.getEntityStatistics(QuizSubmission.class.getName()).getUpdateCount());
            }
            finally {
                statistics.setStatisticsEnabled(false);
            }
        }
    }
}
