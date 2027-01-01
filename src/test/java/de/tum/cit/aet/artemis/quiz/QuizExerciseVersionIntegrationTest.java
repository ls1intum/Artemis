package de.tum.cit.aet.artemis.quiz;

import static de.tum.cit.aet.artemis.exercise.util.ExerciseVersionUtilService.zonedDateTimeBiPredicate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.http.HttpStatus.OK;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.JsonNode;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVersion;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseVersionUtilService;
import de.tum.cit.aet.artemis.quiz.domain.AnswerOption;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizAction;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.ScoringType;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseDatesDTO;

/**
 * Integration tests for exercise versioning on QuizExercise operations.
 */
class QuizExerciseVersionIntegrationTest extends AbstractQuizExerciseIntegrationTest {

    private static final String TEST_PREFIX = "quizexerciseversion";

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @Autowired
    private ExerciseVersionService exerciseVersionService;

    @Autowired
    private ExerciseVersionUtilService exerciseVersionUtilService;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuizExercise_createsExerciseVersion() throws Exception {
        QuizExercise createdExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);

        assertThat(createdExercise).isNotNull();

        exerciseVersionUtilService.verifyExerciseVersionCreated(createdExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuizExerciseForExam_createsExerciseVersion() throws Exception {
        QuizExercise createdExercise = createQuizOnServerForExam();

        assertThat(createdExercise).isNotNull();

        exerciseVersionUtilService.verifyExerciseVersionCreated(createdExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportQuizExercise_createsExerciseVersion() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));
        quizExerciseService.save(quizExercise);

        QuizExercise changedQuiz = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertThat(changedQuiz).isNotNull();
        changedQuiz.setTitle("New title");

        QuizExercise createdExercise = importQuizExerciseWithFiles(changedQuiz, List.of(), HttpStatus.CREATED);
        assertThat(createdExercise).isNotNull();

        exerciseVersionUtilService.verifyExerciseVersionCreated(createdExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExercise_createsExerciseVersion() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setQuizQuestions(quizExercise.getQuizQuestions().stream().filter(question -> !(question instanceof DragAndDropQuestion)).toList());
        quizExercise.setDuration(3600);
        quizExercise = createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, false);

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(quizExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);

        ExerciseVersionUtilService.updateExercise(quizExercise);
        MultipleChoiceQuestion question = (MultipleChoiceQuestion) new MultipleChoiceQuestion().title("MC").score(4d).text("Q1");

        question.setScoringType(ScoringType.ALL_OR_NOTHING);
        question.getAnswerOptions().add(new AnswerOption().text("A").hint("H1").explanation("E1").isCorrect(true));
        question.getAnswerOptions().add(new AnswerOption().text("B").hint("H2").explanation("E2").isCorrect(false));
        question.setExplanation("Explanation");
        question.copyQuestionId();

        quizExercise.addQuestion(question);
        quizExercise.setMaxPoints(quizExercise.getOverallQuizPoints());
        quizExercise.setGradingInstructions(null);
        QuizExercise updatedExercise = updateQuizExerciseWithFiles(quizExercise, null, OK);
        assertThat(updatedExercise).isNotNull();

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(updatedExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);

        // Verify that a new version was created (different from the original)
        assertThat(originalVersion.getId()).isNotEqualTo(newVersion.getId());
        assertThat(originalVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(newVersion.getExerciseSnapshot());
    }

    @ParameterizedTest
    @EnumSource(value = QuizAction.class, names = { "START_NOW", "END_NOW", "SET_VISIBLE" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformActionForQuizExercise_createsExerciseVersion(QuizAction action) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        switch (action) {
            case START_NOW:
                quizExercise.setQuizMode(QuizMode.SYNCHRONIZED);
                break;
            case END_NOW:
                quizExercise.setQuizMode(QuizMode.INDIVIDUAL);
                break;
            case SET_VISIBLE:
                quizExercise.setReleaseDate(ZonedDateTime.now().plusHours(10));
                break;
            default:
                return;
        }
        quizExerciseTestRepository.save(quizExercise);
        exerciseVersionService.createExerciseVersion(quizExercise);

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(quizExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);

        ExerciseVersionUtilService.updateExercise(quizExercise);

        QuizExerciseDatesDTO updatedExercise = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/" + action.getValue(), null,
                QuizExerciseDatesDTO.class, OK);
        assertThat(updatedExercise).isNotNull();

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(quizExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);

        // Verify that a new version was created (different from the original)
        assertThat(originalVersion.getId()).isNotEqualTo(newVersion.getId());
        assertThat(originalVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(newVersion.getExerciseSnapshot());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluationWithoutCategories_createsExerciseVersion(boolean isExamQuiz) throws Exception {
        QuizExercise quiz = isExamQuiz ? quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2))
                : quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2), QuizMode.SYNCHRONIZED);
        exerciseVersionService.createExerciseVersion(quiz);
        quiz.setTitle("Updated title");
        quiz.setCategories(null);

        reevalQuizExerciseWithFiles(quiz, quiz.getId(), List.of(), OK);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(quiz.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);
        assertThat(newVersion.getExerciseSnapshot().title()).isEqualTo("Updated title");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluationWithTitleAndCategories_createsExerciseVersion() throws Exception {
        QuizExercise quiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2),
                QuizMode.SYNCHRONIZED);
        exerciseVersionService.createExerciseVersion(quiz);
        quiz.setTitle("Updated title");
        quiz.setCategories(Set.of("{\"category\":\"Week 2\",\"color\":\"#6ae8ac\"}"));

        reevalQuizExerciseWithFiles(quiz, quiz.getId(), List.of(), OK);

        var snapshot = exerciseVersionUtilService.verifyExerciseVersionCreated(quiz.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ).getExerciseSnapshot();
        assertThat(snapshot.title()).isEqualTo(quiz.getTitle());
        assertThat(snapshot.categories()).isEqualTo(quiz.getCategories());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseSnapshot_returnsEveryQuestionWithItsSolution() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExerciseTestRepository.save(quizExercise);
        exerciseVersionService.createExerciseVersion(quizExercise);
        ExerciseVersion version = exerciseVersionUtilService.verifyExerciseVersionCreated(quizExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.QUIZ);

        // Reads plain JSON: the records would also accept an answer whose keys differ from the ones that the specification names.
        JsonNode snapshot = request.get("/api/exercise/exercises/" + quizExercise.getId() + "/versions/" + version.getId(), OK, JsonNode.class);

        assertThat(snapshot.at("/quizData/quizQuestions")).hasSize(3);

        JsonNode multipleChoice = questionData(snapshot, "multipleChoiceQuestionWithSolutionDTO");
        assertThat(multipleChoice.path("singleChoice").booleanValue()).isFalse();
        assertThat(multipleChoice.path("answerOptions")).extracting(option -> option.path("text").stringValue(), option -> option.path("isCorrect").booleanValue())
                .containsExactly(tuple("A", true), tuple("B", false));

        JsonNode dragAndDrop = questionData(snapshot, "dragAndDropQuestionWithSolutionDTO");
        assertThat(dragAndDrop.propertyNames()).contains("dropLocations", "dragItems");
        // The second and the fourth drag item have a picture instead of a text.
        assertThat(dragAndDrop.path("correctMappings"))
                .extracting(mapping -> mapping.at("/dragItem/text").asString("picture"), mapping -> mapping.at("/dropLocation/posX").doubleValue())
                .containsExactlyInAnyOrder(tuple("D1", 10d), tuple("picture", 20d), tuple("D3", 30d), tuple("picture", 40d));

        JsonNode shortAnswer = questionData(snapshot, "shortAnswerQuestionWithMappingDTO");
        assertThat(shortAnswer.propertyNames()).contains("spots", "solutions");
        assertThat(shortAnswer.path("correctMappings")).extracting(mapping -> mapping.at("/solution/text").stringValue(), mapping -> mapping.at("/spot/spotNr").intValue())
                .containsExactlyInAnyOrder(tuple("is", 0), tuple("long", 2));
    }

    private static JsonNode questionData(JsonNode snapshot, String key) {
        return snapshot.at("/quizData/quizQuestions").valueStream().filter(question -> question.has(key)).findFirst().orElseThrow().path(key);
    }
}
