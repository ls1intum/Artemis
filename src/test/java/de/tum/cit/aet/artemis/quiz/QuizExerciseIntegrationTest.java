package de.tum.cit.aet.artemis.quiz;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static de.tum.cit.aet.artemis.core.config.Constants.MAX_QUIZ_EXPLANATION_LENGTH;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExerciseNotInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertQuizExerciseExistsInWeaviate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.byLessThan;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.http.HttpStatus.ACCEPTED;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.OK;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyRequestDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRepository;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinuteAspect;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.core.util.PublicFileUrl;
import de.tum.cit.aet.artemis.core.util.RateLimitTestUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVariantGroup;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.TeamAssignmentConfig;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseVariantGroupRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDeletionService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseIntegrationTestService;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExerciseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateService;
import de.tum.cit.aet.artemis.quiz.domain.AnswerOption;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ScoringType;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerMapping;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSolution;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSpot;
import de.tum.cit.aet.artemis.quiz.dto.DragItemDTO;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchDTO;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchJoinDTO;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchWithPasswordDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseDatesDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseDetailsDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForCourseDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForSearchDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForStudentResponseDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseWithQuestionsDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseWithoutQuestionsDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.UpdateQuizExerciseDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.DragAndDropQuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionBeforeEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizBatchRepository;
import de.tum.cit.aet.artemis.quiz.repository.QuizQuestionRepository;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizSubmissionTestRepository;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizSubmissionRequests;

class QuizExerciseIntegrationTest extends AbstractQuizExerciseIntegrationTest {

    private static final String TEST_PREFIX = "quizexerciseintegration";

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @Autowired
    private LimitRequestsPerMinuteAspect requestLimitAspect;

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private CompetencyRepository competencyRepository;

    @Autowired
    private QuizSubmissionTestRepository quizSubmissionTestRepository;

    @Autowired
    private QuizBatchRepository quizBatchRepository;

    @Autowired

    private TeamRepository teamRepository;

    @Autowired
    private QuizQuestionRepository quizQuestionRepository;

    @Autowired
    private ExerciseVariantGroupRepository exerciseVariantGroupRepository;

    @Autowired
    private ExerciseIntegrationTestService exerciseIntegrationTestService;

    @Autowired
    private ExerciseService exerciseService;

    @Autowired
    private ExerciseDeletionService exerciseDeletionService;

    @Autowired
    private JsonMapper objectMapper;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private PageableSearchUtilService pageableSearchUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired(required = false)
    private WeaviateService weaviateService;

    @Autowired(required = false)
    private SearchableEntityWeaviateService searchableEntityWeaviateService;

    private static List<Arguments> testPerformJoin_args() {
        var now = ZonedDateTime.now();
        var longPast = now.minusHours(4);
        var past = now.minusMinutes(30);
        var future = now.plusMinutes(30);
        var longFuture = now.plusHours(4);

        var batchLongPast = new QuizBatch();
        batchLongPast.setStartTime(longPast);
        batchLongPast.setPassword("12345678");
        var batchPast = new QuizBatch();
        batchPast.setStartTime(past);
        batchPast.setPassword("12345678");
        var batchFuture = new QuizBatch();
        batchFuture.setStartTime(future);
        batchFuture.setPassword("12345678");

        return List.of(Arguments.of(QuizMode.SYNCHRONIZED, future, null, null, null, FORBIDDEN, FORBIDDEN), // start in future
                Arguments.of(QuizMode.SYNCHRONIZED, past, null, null, null, BAD_REQUEST, OK), // synchronized
                Arguments.of(QuizMode.SYNCHRONIZED, past, null, null, "12345678", BAD_REQUEST, OK), // synchronized
                Arguments.of(QuizMode.SYNCHRONIZED, longPast, past, null, null, FORBIDDEN, OK), // due date passed
                Arguments.of(QuizMode.INDIVIDUAL, future, null, null, null, FORBIDDEN, FORBIDDEN), // start in future
                Arguments.of(QuizMode.INDIVIDUAL, longPast, null, null, null, OK, OK), Arguments.of(QuizMode.INDIVIDUAL, longPast, longFuture, null, null, OK, OK),
                Arguments.of(QuizMode.INDIVIDUAL, longPast, future, null, null, OK, OK), // NOTE: reduced working time because of due date
                Arguments.of(QuizMode.INDIVIDUAL, longPast, past, null, null, FORBIDDEN, OK), // after due date
                Arguments.of(QuizMode.BATCHED, future, null, null, null, FORBIDDEN, FORBIDDEN), // start in future
                Arguments.of(QuizMode.BATCHED, longPast, null, null, null, BAD_REQUEST, OK), // no pw
                Arguments.of(QuizMode.BATCHED, longPast, longFuture, null, null, BAD_REQUEST, OK), // no pw
                Arguments.of(QuizMode.BATCHED, longPast, future, null, null, BAD_REQUEST, OK), // no pw
                Arguments.of(QuizMode.BATCHED, longPast, past, null, null, FORBIDDEN, OK), // after due date
                Arguments.of(QuizMode.BATCHED, longPast, null, batchLongPast, null, BAD_REQUEST, OK), // no pw
                Arguments.of(QuizMode.BATCHED, longPast, null, batchPast, null, BAD_REQUEST, OK), // no pw
                Arguments.of(QuizMode.BATCHED, longPast, null, batchFuture, null, BAD_REQUEST, OK), // no pw
                Arguments.of(QuizMode.BATCHED, longPast, null, batchLongPast, "87654321", BAD_REQUEST, OK), // wrong pw
                Arguments.of(QuizMode.BATCHED, longPast, null, batchPast, "87654321", BAD_REQUEST, OK), // wrong pw
                Arguments.of(QuizMode.BATCHED, longPast, null, batchFuture, "87654321", BAD_REQUEST, OK), // wrong pw
                Arguments.of(QuizMode.BATCHED, longPast, null, batchLongPast, "12345678", BAD_REQUEST, OK), // batch done
                Arguments.of(QuizMode.BATCHED, longPast, null, batchPast, "12345678", OK, OK), // NOTE: reduced working time because batch had already started
                Arguments.of(QuizMode.BATCHED, longPast, null, batchFuture, "12345678", OK, OK));
    }

    @BeforeEach
    void init() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testCreateQuizExercise(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, quizMode);
        createdQuizAssert(quizExercise);
        checkCreatedFiles(quizExercise);
        assertQuizExerciseExistsInWeaviate(weaviateService, quizExercise);
        exerciseUtilService.assertHasPermanentConfigurations(quizExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuizExercise_withCompetencyLinks() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setDuration(3600);
        Course course = quizExercise.getCourseViaExerciseGroupOrCourseMember();
        Competency competency = competencyUtilService.createCompetency(course);
        quizExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, quizExercise, 1.0)));

        QuizExercise createdQuiz = createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, true);

        // Verify questions are properly stored (exercise_id FK must be set)
        assertThat(createdQuiz.getQuizQuestions()).as("Quiz questions were saved with competency links").hasSize(3);
        for (QuizQuestion question : createdQuiz.getQuizQuestions()) {
            assertThat(question.getId()).as("Question has a database ID").isNotNull();
            if (question instanceof MultipleChoiceQuestion mc) {
                assertThat(mc.getAnswerOptions()).as("MC answer options saved").isNotEmpty();
            }
            else if (question instanceof DragAndDropQuestion dnd) {
                assertThat(dnd.getDragItems()).as("DnD drag items saved").isNotEmpty();
                assertThat(dnd.getDropLocations()).as("DnD drop locations saved").isNotEmpty();
                assertThat(dnd.getCorrectMappings()).as("DnD correct mappings saved").isNotEmpty();
            }
            else if (question instanceof ShortAnswerQuestion sa) {
                assertThat(sa.getSpots()).as("SA spots saved").isNotEmpty();
                assertThat(sa.getSolutions()).as("SA solutions saved").isNotEmpty();
                assertThat(sa.getCorrectMappings()).as("SA correct mappings saved").isNotEmpty();
            }
        }

        // Verify the quiz can be loaded from DB with all data (this catches exercise_id = NULL issues)
        QuizExercise loadedQuiz = quizExerciseTestRepository.findWithEagerQuestionsAndCompetenciesAndBatchesAndGradingCriteriaById(createdQuiz.getId()).orElseThrow();
        assertThat(loadedQuiz.getQuizQuestions()).as("Questions loadable from DB after creation with competencies").hasSize(3);
        // Verify competency links are saved
        assertThat(loadedQuiz.getCompetencyLinks()).as("Competency links saved").hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({ "false,255,CREATED", "false,256,BAD_REQUEST", "true,255,CREATED", "true,256,BAD_REQUEST" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuizExercise_DragItemTextLength(boolean examQuiz, int textLength, HttpStatus expectedStatus) throws Exception {
        QuizExercise quizExercise;
        if (examQuiz) {
            ExerciseGroup exerciseGroup = examUtilService.createAndSaveActiveExerciseGroup(createEmptyCourse(), true);
            quizExercise = QuizExerciseFactory.createQuizForExam(exerciseGroup);
            quizExercise.setDuration(3600);
        }
        else {
            quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        }
        String text = "a".repeat(textLength);
        textDragItem(quizExercise).setText(text);

        QuizExercise createdQuiz = createQuizExerciseWithFiles(quizExercise, expectedStatus, true);
        if (expectedStatus == HttpStatus.CREATED) {
            assertThat(textDragItem(createdQuiz).getText()).isEqualTo(text);
        }
    }

    @ParameterizedTest
    @CsvSource({ "255,OK", "256,BAD_REQUEST" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExercise_DragItemTextLength(int textLength, HttpStatus expectedStatus) throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        String originalText = textDragItem(quizExercise).getText();
        String text = "a".repeat(textLength);
        textDragItem(quizExercise).setText(text);

        updateQuizExerciseWithFiles(quizExercise, List.of(), expectedStatus);

        QuizExerciseDetailsDTO reloadedQuiz = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId(), OK, QuizExerciseDetailsDTO.class);
        assertThat(textDragItem(reloadedQuiz).text()).isEqualTo(expectedStatus == OK ? text : originalText);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void omittedQuestionsStayAbsentInADetachedQuiz() throws Exception {
        var quiz = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        var detached = quizExerciseTestRepository.findByIdElseThrow(quiz.getId());
        assertThat(detached.quizQuestionsIfLoaded()).isNull();
        var loaded = quizExerciseTestRepository.findByIdWithQuestionsElseThrow(quiz.getId());
        assertThat(loaded.quizQuestionsIfLoaded()).containsExactlyElementsOf(quiz.getQuizQuestions());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reorderQuestionsPreservesIdsAndBulkLoadOrder() throws Exception {
        var quiz = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        var reordered = quiz.getQuizQuestions().reversed();
        assertThat(reordered).hasSizeGreaterThan(1);
        var ids = reordered.stream().map(QuizQuestion::getId).toList();
        quiz.setQuizQuestions(reordered);

        updateQuizExerciseWithFiles(quiz, List.of(), OK);

        var reloaded = quizExerciseTestRepository.findByIdWithQuestionsElseThrow(quiz.getId());
        assertThat(reloaded.getQuizQuestions()).extracting(QuizQuestion::getId).containsExactlyElementsOf(ids);
        assertThat(quizQuestionRepository.findAllByExerciseIds(Set.of(quiz.getId()))).extracting(QuizQuestion::getId).containsExactlyElementsOf(ids);
    }

    @ParameterizedTest
    @CsvSource({ "255,OK", "256,BAD_REQUEST" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReevaluateQuizExercise_DragItemTextLength(int textLength, HttpStatus expectedStatus) throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));
        quizExerciseService.endQuiz(quizExercise);
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);
        String originalText = textDragItem(quizExercise).getText();
        String text = "a".repeat(textLength);
        textDragItem(quizExercise).setText(text);

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), expectedStatus);

        QuizExerciseDetailsDTO reloadedQuiz = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId(), OK, QuizExerciseDetailsDTO.class);
        assertThat(textDragItem(reloadedQuiz).text()).isEqualTo(expectedStatus == OK ? text : originalText);
    }

    private static DragItem textDragItem(QuizExercise quizExercise) {
        return quizExercise.getQuizQuestions().stream().filter(DragAndDropQuestion.class::isInstance).map(DragAndDropQuestion.class::cast)
                .flatMap(question -> question.getDragItems().stream()).filter(item -> item.getPictureFilePath() == null).findFirst().orElseThrow();
    }

    private static DragItemDTO textDragItem(QuizExerciseDetailsDTO quizExercise) {
        return quizExercise.quizQuestions().stream().filter(DragAndDropQuizQuestionWithSolutionDTO.class::isInstance).flatMap(question -> dragItems(question).stream())
                .filter(item -> item.pictureFilePath() == null).findFirst().orElseThrow();
    }

    private static List<DragItemDTO> dragItems(QuizQuestionWithSolutionDTO question) {
        return ((DragAndDropQuizQuestionWithSolutionDTO) question).dragAndDropQuestionWithSolutionDTO().dragAndDropQuestionWithoutSolutionDTO().dragItems();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuizExerciseForExam() throws Exception {
        QuizExercise quizExercise = createQuizOnServerForExam();
        createdQuizAssert(quizExercise);
        checkCreatedFiles(quizExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizExerciseForExamBadRequestOtherOperations() throws Exception {
        QuizExercise quizExercise = createQuizOnServerForExam();

        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/add-batch", null, QuizBatchWithPasswordDTO.class, BAD_REQUEST);
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO("1234"), QuizBatchDTO.class, HttpStatus.BAD_REQUEST);
        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-now", null, QuizExerciseDatesDTO.class, HttpStatus.BAD_REQUEST);
    }

    /**
     * The question id is only known after the insert, so the drag-and-drop file paths are written with a placeholder that {@code DragAndDropQuestion.afterCreate()} fills in. That
     * fixup has to reach the row rather than only the response body: a client that reloads the page reads the stored value. This covers the background path (a plain column) and
     * the drag item paths (inside the {@code content} JSON column, whose dirty check compares serialized values, so the callback has to replace the value rather than edit it).
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuizExerciseStoresOnlyTheFilenameOfDragAndDropImages() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);

        QuizExercise reloaded = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertThat(reloaded).isNotNull();
        List<DragAndDropQuestion> questions = reloaded.getQuizQuestions().stream().filter(DragAndDropQuestion.class::isInstance).map(DragAndDropQuestion.class::cast).toList();
        assertThat(questions).isNotEmpty();
        boolean anyPictureChecked = false;
        for (DragAndDropQuestion question : questions) {
            // What is stored is a filename; the question-scoped URL is assembled on the way out and never reaches the column.
            assertThat(question.getBackgroundFilePath()).doesNotContain("/");
            assertThat(question.servedBackgroundFilePath()).isEqualTo("drag-and-drop/questions/%d/backgrounds/%s".formatted(question.getId(), question.getBackgroundFilePath()));
            for (DragItem dragItem : question.getDragItems()) {
                if (dragItem.getPictureFilePath() == null) {
                    continue;
                }
                assertThat(dragItem.getPictureFilePath()).doesNotContain("/");
                anyPictureChecked = true;
            }
        }
        assertThat(anyPictureChecked).as("at least one drag item with a picture was checked").isTrue();
    }

    private void checkCreatedFiles(QuizExercise quizExercise) throws Exception {
        List<DragAndDropQuestion> questions = quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).map(q -> (DragAndDropQuestion) q).toList();
        for (DragAndDropQuestion question : questions) {
            if (question.getBackgroundFilePath() == null) {
                continue;
            }
            checkCreatedFile(question.servedBackgroundFilePath());
            for (DragItem dragItem : question.getDragItems()) {
                if (dragItem.getPictureFilePath() == null) {
                    continue;
                }
                // A drag item stores only its filename; the client assembles the question-scoped URL from the two ids it already has, which is what this rebuilds.
                checkCreatedFile(new PublicFileUrl.DragItem(question.getId(), dragItem.getId(), dragItem.getPictureFilePath()).clientPath());
            }
        }
    }

    private void checkCreatedFile(String path) throws Exception {
        MediaType mediaType = path.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG;
        String requestUrl = "%s%s".formatted(ARTEMIS_FILE_PATH_PREFIX, path);
        MvcResult result = request.performMvcRequest(get(requestUrl)).andExpect(status().isOk()).andExpect(content().contentType(mediaType)).andReturn();
        byte[] image = result.getResponse().getContentAsByteArray();
        assertThat(image).isNotEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createQuizExercise_InvalidDates_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizBatches().forEach(batch -> batch.setStartTime(ZonedDateTime.now()));

        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testUpdateQuizExercise(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, quizMode);
        QuizExercise updatedQuizExercise = updateQuizAndAssert(quizExercise);
        assertQuizExerciseExistsInWeaviate(weaviateService, updatedQuizExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_NoQuestions_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setQuizQuestions(List.of());
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_MissingTitle_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setTitle(null);
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_EmptyTitle_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setTitle("");
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_MissingScoringType_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        for (QuizQuestion question : quizExercise.getQuizQuestions()) {
            question.setScoringType(null);
        }
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_DnD_MissingTempID_badRequest() throws Exception {
        // Creating a quiz with a new drag item (id=null) is now valid - the DTO layer
        // generates tempIDs automatically. This test verifies that creation succeeds.
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().ifPresent(q -> {
            DragAndDropQuestion dnd = (DragAndDropQuestion) q;
            dnd.getDragItems().getFirst().setId(null);
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_DnD_EmptyDropLocations_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().ifPresent(q -> {
            DragAndDropQuestion dnd = (DragAndDropQuestion) q;
            dnd.setDropLocations(List.of());
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_DnD_EmptyDragItems_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().ifPresent(q -> {
            DragAndDropQuestion dnd = (DragAndDropQuestion) q;
            dnd.setDragItems(List.of());
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_DnD_EmptyCorrectMappings_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().ifPresent(q -> {
            DragAndDropQuestion dnd = (DragAndDropQuestion) q;
            dnd.setCorrectMappings(Set.of());
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_SA_EmptySpots_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof ShortAnswerQuestion).findFirst().ifPresent(q -> {
            ShortAnswerQuestion sa = (ShortAnswerQuestion) q;
            sa.setSpots(List.of());
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_SA_EmptySolutions_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof ShortAnswerQuestion).findFirst().ifPresent(q -> {
            ShortAnswerQuestion sa = (ShortAnswerQuestion) q;
            sa.setSolutions(List.of());
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_SA_EmptyCorrectMappings_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof ShortAnswerQuestion).findFirst().ifPresent(q -> {
            ShortAnswerQuestion sa = (ShortAnswerQuestion) q;
            sa.setCorrectMappings(Set.of());
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_SA_MissingTempID_badRequest() throws Exception {
        // Creating a quiz with a new spot (id=null) is now valid - the DTO layer
        // generates tempIDs automatically. This test verifies that creation succeeds.
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof ShortAnswerQuestion).findFirst().ifPresent(q -> {
            ShortAnswerQuestion sa = (ShortAnswerQuestion) q;
            sa.getSpots().getFirst().setId(null);
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_MC_EmptyAnswerOptions_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof MultipleChoiceQuestion).findFirst().ifPresent(q -> {
            MultipleChoiceQuestion mc = (MultipleChoiceQuestion) q;
            mc.setAnswerOptions(List.of());
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuiz_MC_MissingAnswerText_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizQuestions().stream().filter(q -> q instanceof MultipleChoiceQuestion).findFirst().ifPresent(q -> {
            MultipleChoiceQuestion mc = (MultipleChoiceQuestion) q;
            mc.getAnswerOptions().getFirst().setText(null);
        });
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExerciseForExam() throws Exception {
        QuizExercise quizExercise = createQuizOnServerForExam();
        updateQuizAndAssert(quizExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExercise_SingleChoiceMC_AllOrNothing() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);

        // multiple correct answers are not allowed
        MultipleChoiceQuestion mc = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        mc.setSingleChoice(true);
        mc.getAnswerOptions().get(1).setIsCorrect(true);

        updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(value = ScoringType.class, names = { "PROPORTIONAL_WITHOUT_PENALTY", "PROPORTIONAL_WITH_PENALTY" })
    void testUpdateQuizExercise_SingleChoiceMC_badRequest(ScoringType scoringType) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);

        MultipleChoiceQuestion mc = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        mc.setSingleChoice(true);
        mc.setScoringType(scoringType);

        updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.BAD_REQUEST);
    }

    /**
     * A variant group owns the shared timeline of its members, but this endpoint applies the request's dates straight onto
     * the managed entity — so without a server-side guard a stale client or a direct request could desynchronize a member
     * from its group and change when students can take the quiz. The dates are incidental among many other fields here, so
     * the server overwrites them from the group rather than rejecting: the rest of the edit still lands.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExerciseCannotChangeVariantGroupTimeline() throws Exception {
        // Truncated to milliseconds: the database column's precision would otherwise round these differently than the
        // in-memory values hold them, and the assertions below compare the two.
        ZonedDateTime groupRelease = ZonedDateTime.now().plusHours(5).truncatedTo(ChronoUnit.MILLIS);
        ZonedDateTime groupDue = ZonedDateTime.now().plusDays(2).truncatedTo(ChronoUnit.MILLIS);
        // Only individual-mode quizzes can be variant group members.
        QuizExercise quizExercise = createQuizOnServer(groupRelease, groupDue, QuizMode.INDIVIDUAL);

        ExerciseVariantGroup group = new ExerciseVariantGroup();
        group.setTitle("Loop variants");
        group.setReleaseDate(groupRelease);
        // A variant group belongs to a course, which the database now requires.
        group.setCourse(quizExercise.getCourseViaExerciseGroupOrCourseMember());
        group.setDueDate(groupDue);
        quizExercise.setExerciseVariantGroup(exerciseVariantGroupRepository.save(group));
        quizExerciseTestRepository.save(quizExercise);

        // Try to move the shared dates, alongside a change the group does not own.
        quizExercise.setTitle("Renamed variant");
        quizExercise.setReleaseDate(groupRelease.plusDays(1));
        quizExercise.setDueDate(groupDue.plusDays(1));

        QuizExercise updated = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        assertThat(updated.getReleaseDate().toInstant()).as("the group's release date wins over the request's").isEqualTo(groupRelease.toInstant());
        assertThat(updated.getDueDate().toInstant()).as("the group's due date wins over the request's").isEqualTo(groupDue.toInstant());
        assertThat(updated.getTitle()).as("the rest of the update still applies").isEqualTo("Renamed variant");
    }

    // The set-visible guard for group members is covered by ExerciseVariantGroupIntegrationTest.

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateQuizExercise_invalidDates_badRequest() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.getQuizBatches().forEach(batch -> batch.setStartTime(ZonedDateTime.now()));
        updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testUpdateQuizExercise_partialTitleUpdate(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, quizMode);
        Integer originalDuration = quizExercise.getDuration();

        quizExercise.setTitle("Patched Title");

        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK, null);

        // Assert title changed, other fields unchanged
        assertThat(updatedQuizExercise.getTitle()).isEqualTo("Patched Title");
        assertThat(updatedQuizExercise.getDuration()).isEqualTo(originalDuration);
        assertThat(updatedQuizExercise.getQuizMode()).isEqualTo(quizMode);
        assertThat(updatedQuizExercise.getQuizQuestions()).hasSameSizeAs(quizExercise.getQuizQuestions());
    }

    /** The common start only exists in synchronized mode. In the other modes, a start that is left behind would lock the quiz as soon as it passes. */
    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(value = QuizMode.class, mode = EnumSource.Mode.EXCLUDE, names = "SYNCHRONIZED")
    void testUpdateQuizExercise_leavingSynchronizedModeRemovesCommonStart(QuizMode newMode) throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        assertThat(quizExercise.getQuizBatches()).hasSize(1);

        quizExercise.setQuizMode(newMode);
        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        assertThat(updatedQuizExercise.getQuizMode()).isEqualTo(newMode);
        assertThat(updatedQuizExercise.getQuizBatches()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExercise_addNewQuestion() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        int originalQuestionCount = quizExercise.getQuizQuestions().size();

        // Create a new question to add
        MultipleChoiceQuestion newQuestion = QuizExerciseFactory.createMultipleChoiceQuestion();
        newQuestion.setTitle("New MC Question");
        quizExercise.addQuestion(newQuestion);

        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK, null);

        // Assert new question added
        assertThat(updatedQuizExercise.getQuizQuestions()).hasSize(originalQuestionCount + 1);
        assertThat(updatedQuizExercise.getQuizQuestions().stream().anyMatch(q -> q.getTitle().equals("New MC Question"))).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExercise_updateDragAndDropBackgroundFile() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        String newBackgroundFilePath = "updatedBackground.png";

        // Find DnD question and update background path
        DragAndDropQuestion dndQuestion = (DragAndDropQuestion) quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().orElseThrow();
        dndQuestion.setBackgroundFilePath(newBackgroundFilePath);

        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(newBackgroundFilePath), OK, null);

        // Assert background file updated
        DragAndDropQuestion updatedDnd = (DragAndDropQuestion) updatedQuizExercise.getQuizQuestions().stream().filter(q -> q.getId().equals(dndQuestion.getId())).findFirst()
                .orElseThrow();
        assertThat(updatedDnd.getBackgroundFilePath()).contains(newBackgroundFilePath);
        // Verify file exists
        checkCreatedFile(updatedDnd.servedBackgroundFilePath());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExercise_startedQuizStructuralChange_forbidden() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusHours(1), null, QuizMode.SYNCHRONIZED);

        // Attempt to add a new question after start
        MultipleChoiceQuestion newQuestion = QuizExerciseFactory.createMultipleChoiceQuestion();
        quizExercise.addQuestion(newQuestion);

        updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.FORBIDDEN, null);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testDeleteQuizExercise(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, quizMode);

        assertThat(quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId())).as("Exercise is created correctly").isNotNull();
        request.delete("/api/quiz/quiz-exercises/" + quizExercise.getId(), ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(quizExercise.getId());
        assertThat(quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId())).as("Exercise is deleted correctly").isNull();
        assertExerciseNotInWeaviate(weaviateService, quizExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteQuizExerciseWithChannel() throws Exception {
        Course course = quizExerciseUtilService.addEnrolledCourseWithOneQuizExercise("Title", TEST_PREFIX);
        QuizExercise quizExercise = (QuizExercise) course.getExercises().stream().findFirst().orElseThrow();
        Channel exerciseChannel = conversationUtilService.addChannelToExercise(quizExercise);

        request.delete("/api/quiz/quiz-exercises/" + quizExercise.getId(), ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(quizExercise.getId());

        Optional<Channel> exerciseChannelAfterDelete = channelRepository.findById(exerciseChannel.getId());
        assertThat(exerciseChannelAfterDelete).isEmpty();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testDeleteQuizExerciseWithSubmittedAnswers(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now(), ZonedDateTime.now().plusMinutes(1), quizMode);
        assertThat(quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId())).as("Exercise is created correctly").isNotNull();

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, null);
        quizSubmission.submitted(true);
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);

        // Quiz submissions are now in database
        assertThat(quizSubmissionTestRepository.findByParticipation_Exercise_Id(quizExercise.getId())).hasSize(1);

        request.delete("/api/quiz/quiz-exercises/" + quizExercise.getId(), ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(quizExercise.getId());
        assertThat(quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId())).as("Exercise is deleted correctly").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteQuizExerciseViaSharedDeletionPathRemovesDragAndDropImages() throws Exception {
        // Regression test for the drag-and-drop image cleanup: course, exam and exercise-group deletions delete quizzes through the shared ExerciseDeletionService, not through the
        // QuizExerciseDeletionResource REST endpoint. Since the former @PostRemove file-lifecycle callbacks were dropped when drag items moved into the question JSON column, the
        // image files must be removed by the shared deletion path; otherwise these bulk deletions would leak every drag-and-drop image.
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);

        List<Path> imageFiles = collectDragAndDropImageFiles(quizExercise);
        assertThat(imageFiles).as("The quiz has drag-and-drop image files on disk").isNotEmpty();
        assertThat(imageFiles).as("All drag-and-drop image files exist before deletion").allMatch(Files::exists);

        // delete via the shared deletion path (as used by course/exam/exercise-group deletion), bypassing the REST endpoint
        exerciseDeletionService.delete(quizExercise.getId(), false);

        assertThat(quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId())).as("Exercise is deleted correctly").isNull();
        assertThat(imageFiles).as("Drag-and-drop image files are removed by the shared deletion path").noneMatch(Files::exists);
    }

    private List<Path> collectDragAndDropImageFiles(QuizExercise quizExercise) {
        List<Path> imageFiles = new ArrayList<>();
        for (QuizQuestion question : quizExercise.getQuizQuestions()) {
            if (question instanceof DragAndDropQuestion dragAndDropQuestion) {
                if (dragAndDropQuestion.getBackgroundFilePath() != null) {
                    imageFiles.add(new FileSystemLocation.DragAndDropBackground(dragAndDropQuestion.getBackgroundFilePath()).path());
                }
                for (DragItem dragItem : dragAndDropQuestion.getDragItems()) {
                    if (dragItem.getPictureFilePath() != null) {
                        imageFiles.add(new FileSystemLocation.DragItem(dragItem.getPictureFilePath()).path());
                    }
                }
            }
        }
        return imageFiles;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateRunningQuizExercise() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), null, QuizMode.SYNCHRONIZED);

        MultipleChoiceQuestion mc = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        mc.getAnswerOptions().removeFirst();
        mc.getAnswerOptions().add(new AnswerOption().text("C").hint("H3").explanation("E3").isCorrect(true));

        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.FORBIDDEN);
        assertThat(updatedQuizExercise).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateEndedQuizExercise() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(2), ZonedDateTime.now().minusHours(1),
                QuizMode.SYNCHRONIZED);

        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.FORBIDDEN);
        assertThat(updatedQuizExercise).isNull();

        var exercisePart = new MockMultipartFile("exercise", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsBytes(UpdateQuizExerciseDTO.of(quizExercise)));
        request.performMvcRequest(MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/quiz/quiz-exercises/" + quizExercise.getId()).file(exercisePart))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("error.quizEndedBeforeSaving"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateExamQuizExerciseAfterExamStarted() throws Exception {
        QuizExercise quizExercise = createQuizOnServerForExamWithStartedExam();

        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.FORBIDDEN);
        assertThat(updatedQuizExercise).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateExamQuizExerciseAfterExamEnded() throws Exception {
        QuizExercise quizExercise = createQuizOnServerForExamWithEndedExam();

        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.FORBIDDEN);
        assertThat(updatedQuizExercise).isNull();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testGetQuizExercise(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, quizMode);

        QuizExerciseDetailsDTO details = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId(), OK, QuizExerciseDetailsDTO.class);
        checkQuizExercises(quizExercise, details);
        QuizExerciseWithoutQuestionsDTO quizExerciseGet = details.quizExercise();

        // Start Date picker at Quiz Edit page should be populated correctly
        if (quizMode == QuizMode.SYNCHRONIZED) {
            assertThat(quizExerciseGet.quizBatches()).isNotEmpty();
        }

        // get all exercises for a course
        List<QuizExerciseForCourseDTO> allQuizExercisesForCourse = request
                .getList("/api/quiz/courses/" + quizExercise.getCourseViaExerciseGroupOrCourseMember().getId() + "/quiz-exercises", OK, QuizExerciseForCourseDTO.class);
        assertThat(allQuizExercisesForCourse).hasSize(1);
        QuizExerciseForCourseDTO fromServer = allQuizExercisesForCourse.getFirst();
        assertThat(fromServer.id()).isEqualTo(quizExerciseGet.id());
        assertThat(fromServer.title()).isEqualTo(quizExerciseGet.title());
        assertThat(fromServer.quizMode()).isEqualTo(quizMode);
        assertThat(fromServer.duration()).isEqualTo(quizExerciseGet.duration());
        assertThat(fromServer.maxPoints()).isEqualTo(quizExerciseGet.maxPoints());
        assertThat(fromServer.releaseDate()).isEqualTo(quizExerciseGet.releaseDate());
        assertThat(fromServer.isEditable()).isTrue();
        assertThat(fromServer.includedInOverallScore()).isEqualTo(quizExerciseGet.includedInOverallScore());
        assertThat(fromServer.startDate()).isEqualTo(quizExerciseGet.startDate());
        assertThat(fromServer.dueDate()).isEqualTo(quizExerciseGet.dueDate());
        assertThat(fromServer.quizStarted()).isEqualTo(quizExerciseGet.quizStarted());
        assertThat(fromServer.quizEnded()).isEqualTo(quizExerciseGet.quizEnded());
        assertThat(fromServer.hasDragAndDropQuestions()).isEqualTo(details.quizQuestions().stream().anyMatch(DragAndDropQuizQuestionWithSolutionDTO.class::isInstance));
        if (quizMode == QuizMode.SYNCHRONIZED) {
            assertThat(fromServer.quizBatches()).hasSameSizeAs(quizExerciseGet.quizBatches());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCourseListRespectsBatchOwnershipAndGlobalEditability() throws Exception {
        var quiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.BATCHED);
        long courseId = quiz.getCourseViaExerciseGroupOrCourseMember().getId();
        long userId = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId();
        var own = new QuizBatch();
        own.setQuizExercise(quiz);
        own.setCreator(userId);
        own.setPassword("visible");
        own.setStartTime(ZonedDateTime.now().plusMinutes(15));
        var other = new QuizBatch();
        other.setQuizExercise(quiz);
        other.setCreator(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1").getId());
        other.setStartTime(ZonedDateTime.now().minusMinutes(1));
        other.setPassword("hidden");
        quizBatchRepository.saveAll(List.of(own, other));

        var rows = assertThatDb(() -> quizExerciseTestRepository.findCourseListRows(courseId)).hasBeenCalledTimes(1);
        assertThat(rows).allMatch(row -> row.firstBatchStart().isBefore(ZonedDateTime.now()));
        var visible = assertThatDb(() -> quizBatchRepository.findVisibleForCourseList(courseId, userId)).hasBeenCalledTimes(1);
        assertThat(visible).extracting(QuizExerciseForCourseDTO.BatchRowDTO::password).containsExactly("visible");
        var item = request.get("/api/quiz/courses/" + courseId + "/quiz-exercises", OK, JsonNode.class).get(0);
        assertThat(item.path("isEditable").asBoolean(true)).isFalse();
        assertThat(item.path("quizBatches")).hasSize(1);
        var batch = item.path("quizBatches").get(0);
        assertThat(batch.path("password").asString()).isEqualTo("visible");
        assertThat(batch.path("started").asBoolean(true)).isFalse();
        assertThat(batch.path("ended").asBoolean(true)).isFalse();
    }

    /**
     * Reads the quiz with the record that holds the fields of all variants of {@link QuizExerciseForStudentResponseDTO}, so that questions and solutions sent too early are
     * noticed.
     */
    private QuizExerciseWithSolutionDTO getQuizExerciseForStudent(QuizExercise quizExercise) throws Exception {
        return request.get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-student", OK, QuizExerciseWithSolutionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSynchronizedQuizExercise_asStudent() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), null, QuizMode.SYNCHRONIZED);
        QuizBatch batch = quizBatchRepository.findFirstByQuizExercise(quizExercise).orElseThrow();

        batch.setStartTime(ZonedDateTime.now().plusHours(5));
        quizBatchRepository.save(batch);
        queryInterceptor.startQueryCount();
        QuizExerciseWithSolutionDTO notStarted = getQuizExerciseForStudent(quizExercise);
        assertThat(notStarted.quizQuestions()).isNullOrEmpty();
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("quiz_question "));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from quiz_batch ")).singleElement()
                .satisfies(sql -> assertThat(sql).doesNotContain(".password", " join exercise "));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from jhi_user ")).hasSize(1);

        batch.setStartTime(ZonedDateTime.now().minusMinutes(1));
        quizBatchRepository.save(batch);
        QuizExerciseWithSolutionDTO started = getQuizExerciseForStudent(quizExercise);
        assertThat(started.quizQuestions()).hasSize(3).extracting(QuizQuestionWithSolutionDTO::explanation).containsOnlyNulls();

        quizExercise.setDueDate(ZonedDateTime.now().minusSeconds(1));
        quizExerciseTestRepository.save(quizExercise);
        queryInterceptor.startQueryCount();
        QuizExerciseWithSolutionDTO ended = getQuizExerciseForStudent(quizExercise);
        assertThat(ended.quizQuestions()).hasSize(3).extracting(QuizQuestionWithSolutionDTO::explanation).containsOnly("Explanation");
        assertThat(ended.quizQuestions()).extracting(question -> question.quizQuestionBaseDTO().id())
                .containsExactlyElementsOf(quizExercise.getQuizQuestions().stream().map(QuizQuestion::getId).toList());
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from quiz_question ")).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetIndividualQuizExerciseWithOwnStartTime_asStudent() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), null, QuizMode.INDIVIDUAL);
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, OK);
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(null), QuizBatchDTO.class, OK);

        QuizExerciseWithSolutionDTO quizExerciseForStudent = getQuizExerciseForStudent(quizExercise);
        assertThat(quizExerciseForStudent.quizExerciseWithoutQuestionsDTO().quizBatches()).singleElement().satisfies(batch -> assertThat(batch.startTime()).isNotNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSynchronizedQuizExerciseWithoutQuizBatch_asStudent() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(4), null, QuizMode.SYNCHRONIZED);
        quizBatchRepository.deleteAll(quizBatchRepository.findAllByQuizExercise(quizExercise));

        QuizExerciseWithSolutionDTO quizExerciseForStudent = getQuizExerciseForStudent(quizExercise);
        assertThat(quizExerciseForStudent.quizExerciseWithoutQuestionsDTO().quizBatches()).hasSize(1);
        assertThat(quizExerciseForStudent.quizQuestions()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetQuizExercisesForExam() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(4), ZonedDateTime.now().plusHours(4));
        long examId = quizExercise.getExerciseGroup().getExam().getId();
        quizExercise.setCategories(Set.of("algebra", "geometry"));
        quizExerciseTestRepository.save(quizExercise);

        List<QuizExerciseForCourseDTO> quizExercises = request.getList("/api/quiz/exams/" + examId + "/quiz-exercises", OK, QuizExerciseForCourseDTO.class);
        assertThat(quizExercises).as("Quiz exercise was retrieved").hasSize(1);
        assertThat(quizExercise.getId()).as("Quiz exercise with the right id was retrieved").isEqualTo(quizExercises.getFirst().id());
        var item = quizExercises.getFirst();
        assertThat(item.isEditable()).isFalse();
        assertThat(item.quizStarted()).isFalse();
        assertThat(item.quizBatches()).isNull();
        assertThat(item.categories()).containsExactlyInAnyOrder("algebra", "geometry");
        assertThat(assertThatDb(() -> quizExerciseTestRepository.findExamListRows(examId)).hasBeenCalledTimes(1)).extracting(QuizExerciseForCourseDTO.QuizRowDTO::id)
                .containsOnly(quizExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetQuizExercisesForExam_withoutDuration() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(4), ZonedDateTime.now().plusHours(4));
        // only course quizzes need a duration, exam quizzes use the working time of the exam
        quizExercise.setDuration(null);
        quizExerciseTestRepository.save(quizExercise);

        List<QuizExerciseForCourseDTO> quizExercises = request.getList("/api/quiz/exams/" + quizExercise.getExerciseGroup().getExam().getId() + "/quiz-exercises", OK,
                QuizExerciseForCourseDTO.class);

        assertThat(quizExercises).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(quizExercise.getId());
            assertThat(item.duration()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExamQuizExercise() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(10));

        QuizExerciseDetailsDTO quizExerciseGet = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-exam", OK, QuizExerciseDetailsDTO.class);
        checkQuizExercises(quizExercise, quizExerciseGet);

        assertThat(quizExerciseGet.quizExercise().id()).as("Quiz exercise with the right id was retrieved").isEqualTo(quizExercise.getId());
        assertThat(quizExerciseGet.quizExercise().quizBatches()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetExamQuizExercise_asTutor_forbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(10));
        request.get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-exam", FORBIDDEN, QuizExerciseDetailsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorSearchTermMatchesId() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().minusHours(2),
                QuizMode.INDIVIDUAL);
        long exerciseId = quizExercise.getId();

        var searchTerm = pageableSearchUtilService.configureSearch(String.valueOf(exerciseId));
        SearchResultPageDTO<QuizExerciseForSearchDTO> searchResult = request.getSearchResult("/api/quiz/quiz-exercises", OK, QuizExerciseForSearchDTO.class,
                pageableSearchUtilService.searchMapping(searchTerm));

        QuizExerciseForSearchDTO match = searchResult.getResultsOnPage().stream().filter(quiz -> quiz.id() == exerciseId).findFirst().orElseThrow();
        assertThat(match.type()).isEqualTo("quiz");
        assertThat(match.course()).isNotNull();
        assertThat(match.course().title()).isEqualTo(quizExercise.getCourseViaExerciseGroupOrCourseMember().getTitle());
        assertThat(match.exerciseGroup()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSearchDTOShapeForExamQuiz() throws Exception {
        QuizExercise examQuiz = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().minusHours(2));
        long examQuizId = examQuiz.getId();

        var searchTerm = pageableSearchUtilService.configureSearch(String.valueOf(examQuizId));
        SearchResultPageDTO<QuizExerciseForSearchDTO> searchResult = request.getSearchResult("/api/quiz/quiz-exercises", OK, QuizExerciseForSearchDTO.class,
                pageableSearchUtilService.searchMapping(searchTerm));

        QuizExerciseForSearchDTO match = searchResult.getResultsOnPage().stream().filter(quiz -> quiz.id() == examQuizId).findFirst().orElseThrow();
        assertThat(match.type()).isEqualTo("quiz");
        assertThat(match.course()).isNull();
        assertThat(match.exerciseGroup()).isNotNull();
        assertThat(match.exerciseGroup().exam()).isNotNull();
        assertThat(match.exerciseGroup().exam().course()).isNotNull();
        assertThat(match.exerciseGroup().exam().course().title()).isEqualTo(examQuiz.getCourseViaExerciseGroupOrCourseMember().getTitle());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCourseAndExamFiltersAsInstructor() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(2), ZonedDateTime.now().minusHours(1),
                QuizMode.SYNCHRONIZED);
        QuizExercise examQuizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().minusHours(2));

        String searchTerm = "very unique quiz title";
        quizExerciseUtilService.renameAndSaveQuiz(quizExercise, searchTerm);
        quizExerciseUtilService.renameAndSaveQuiz(examQuizExercise, searchTerm + "-Morpork");

        exerciseIntegrationTestService.testCourseAndExamFilters("/api/quiz/quiz-exercises", searchTerm);

        long userId = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId();
        var search = pageableSearchUtilService.configureSearch(searchTerm);
        search.setPageSize(2);
        var page = assertThatDb(() -> quizExerciseService.getAllOnPageWithSize(search, true, true, userId)).hasBeenCalledAtMostTimes(2);
        assertThat(page.getResultsOnPage()).extracting(QuizExerciseForSearchDTO::id).containsExactlyInAnyOrder(quizExercise.getId(), examQuizExercise.getId());
        assertThat(page.getNumberOfPages()).isOne();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRejectExerciseSearchWithoutSortedColumn() throws Exception {
        request.performMvcRequest(get("/api/quiz/quiz-exercises").param("page", "0").param("pageSize", "20").param("sortingOrder", "ASCENDING").param("searchTerm", "quiz"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateQuizQuestionWithMoreSolutions() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2), QuizMode.SYNCHRONIZED);
        QuizQuestion question = quizExercise.getQuizQuestions().get(2);

        if (question instanceof ShortAnswerQuestion shortAnswerQuestion) {
            // demonstrate that the initial shortAnswerQuestion has 2 correct mappings and 2 solutions
            assertThat(shortAnswerQuestion.getCorrectMappings()).hasSize(2);
            assertThat(shortAnswerQuestion.getSolutions()).hasSize(2);

            // add a solution with a mapping onto spot number 0 (addSolution mints a fresh question-scoped id so the mapping can reference it by id)
            ShortAnswerSolution newSolution = new ShortAnswerSolution();
            newSolution.setText("text");
            shortAnswerQuestion.addSolution(newSolution);
            ShortAnswerMapping newMapping = new ShortAnswerMapping();
            newMapping.setInvalid(false);
            newMapping.setSolution(newSolution);
            newMapping.setSpot(shortAnswerQuestion.getSpots().getFirst());
            shortAnswerQuestion.addCorrectMapping(newMapping);
            var questions = new ArrayList<>(quizExercise.getQuizQuestions());
            questions.set(2, shortAnswerQuestion);
            quizExercise.setQuizQuestions(questions);
        }
        // PUT Request with the newly modified quizExercise
        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);
        QuizExercise updatedQuizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());
        // Check that the updatedQuizExercise is equal to the modified quizExercise with special focus on the newly added solution and mapping
        assertThat(updatedQuizExercise).isEqualTo(quizExercise);
        ShortAnswerQuestion receivedShortAnswerQuestion = (ShortAnswerQuestion) updatedQuizExercise.getQuizQuestions().get(2);
        assertThat(receivedShortAnswerQuestion.getSolutions()).hasSize(3);
        assertThat(receivedShortAnswerQuestion.getCorrectMappings()).hasSize(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateShortAnswerSolutionTextChangeIsPersisted() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2), QuizMode.SYNCHRONIZED);
        ShortAnswerQuestion shortAnswerQuestion = (ShortAnswerQuestion) quizExercise.getQuizQuestions().get(2);

        // the student fills every spot with the original solution text, so the short answer question is fully correct before the edit
        QuizSubmission quizSubmission = new QuizSubmission();
        quizSubmission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(shortAnswerQuestion, true));
        quizSubmission.submitted(true);
        quizSubmission.submissionDate(ZonedDateTime.now().minusHours(3));
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        double scoreBeforeReEvaluation = quizExercise.getScoreForSubmission(quizSubmission);
        participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, scoreBeforeReEvaluation, true);
        assertThat(scoreBeforeReEvaluation).isPositive();

        ShortAnswerSolution editedSolution = shortAnswerQuestion.getSolutions().getFirst();
        editedSolution.setText("corrected solution");

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);

        QuizExercise updatedQuizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());
        ShortAnswerQuestion updatedQuestion = (ShortAnswerQuestion) updatedQuizExercise.getQuizQuestions().get(2);
        assertThat(updatedQuestion.findSolutionById(editedSolution.getId()).getText()).isEqualTo("corrected solution");

        // the submitted original text no longer matches the edited solution, so the stored result must be graded against the new text
        var reEvaluatedResult = resultRepository.findDistinctBySubmissionId(quizSubmission.getId()).orElseThrow();
        assertThat(reEvaluatedResult.getScore()).isLessThan(scoreBeforeReEvaluation);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReevaluate_DragItemRemoved() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusSeconds(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));
        quizExerciseService.endQuiz(quizExercise);
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        int numberOfParticipants = 5;
        userUtilService.addStudents(TEST_PREFIX, 2, 6);
        var now = ZonedDateTime.now();
        for (int i = 1; i <= numberOfParticipants; i++) {
            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i, true, now.minusHours(3));
            participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student" + i);
            participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);
        }

        DragAndDropQuestion dndQuestion = (DragAndDropQuestion) quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().orElseThrow();
        dndQuestion.getDragItems().removeFirst(); // Remove first drag item
        dndQuestion.getCorrectMappings().removeIf(mapping -> mapping.getDragItem() == null);

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);
        QuizExerciseDetailsDTO reevaluatedQuiz = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId(), OK, QuizExerciseDetailsDTO.class);

        QuizQuestionWithSolutionDTO updatedDnd = reevaluatedQuiz.quizQuestions().stream().filter(question -> question.quizQuestionBaseDTO().id().equals(dndQuestion.getId()))
                .findFirst().orElseThrow();
        assertThat(dragItems(updatedDnd)).hasSize(dndQuestion.getDragItems().size());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReevaluate_DragItemSetInvalid() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusSeconds(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));
        quizExerciseService.endQuiz(quizExercise);
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        int numberOfParticipants = 5;
        userUtilService.addStudents(TEST_PREFIX, 2, 6);
        var now = ZonedDateTime.now();
        for (int i = 1; i <= numberOfParticipants; i++) {
            QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, i, true, now.minusHours(3));
            participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student" + i);
            participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);
        }

        quizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());

        DragAndDropQuestion dndQuestion = (DragAndDropQuestion) quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().orElseThrow();
        dndQuestion.getDragItems().getFirst().setInvalid(true);

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);
        QuizExerciseDetailsDTO reevaluatedQuiz = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId(), OK, QuizExerciseDetailsDTO.class);

        QuizQuestionWithSolutionDTO updatedDnd = reevaluatedQuiz.quizQuestions().stream().filter(question -> question.quizQuestionBaseDTO().id().equals(dndQuestion.getId()))
                .findFirst().orElseThrow();
        assertThat(dragItems(updatedDnd).getFirst().invalid()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReevaluateStatistics_DragItemNeitherPictureNorText() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusSeconds(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));
        quizExerciseService.endQuiz(quizExercise);
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        DragAndDropQuestion dndQuestion = (DragAndDropQuestion) quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().orElseThrow();
        dndQuestion.getDragItems().getFirst().setText(null);
        dndQuestion.getDragItems().getFirst().setPictureFilePath(null);

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReevaluateStatistics_DragItemBothPictureAndText() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusSeconds(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));
        quizExerciseService.endQuiz(quizExercise);
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        DragAndDropQuestion dndQuestion = (DragAndDropQuestion) quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().orElseThrow();
        dndQuestion.getDragItems().getFirst().setText("Invalid text");
        dndQuestion.getDragItems().getFirst().setPictureFilePath("invalid/path.jpg");

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reevaluationReplacesAnUploadedPictureAndCorrectsItsDropLocation() throws Exception {
        QuizExercise quiz = createQuizOnServer(ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2), QuizMode.SYNCHRONIZED);
        DragAndDropQuestion question = (DragAndDropQuestion) quiz.getQuizQuestions().stream().filter(DragAndDropQuestion.class::isInstance).findFirst().orElseThrow();
        DragItem picture = question.getDragItems().get(1);
        Path oldPicture = new FileSystemLocation.DragItem(picture.getPictureFilePath()).path();
        assertThat(oldPicture).isRegularFile();
        DragAndDropMapping oldMapping = question.getCorrectMappings().stream().filter(mapping -> mapping.getDragItem().getId().equals(picture.getId())).findFirst().orElseThrow();
        DropLocation oldLocation = oldMapping.getDropLocation();
        DropLocation correctedLocation = question.getDropLocations().getFirst();
        DropLocation removedLocation = question.getDropLocations().getLast();
        oldLocation.setInvalid(true);
        question.removeDropLocation(removedLocation);
        question.removeCorrectMapping(oldMapping);
        question.addCorrectMapping(new DragAndDropMapping().dragItem(picture).dropLocation(correctedLocation));
        question.setScoringType(ScoringType.PROPORTIONAL_WITHOUT_PENALTY);
        byte[] bytes = { 1, 2, 3 };
        var replacement = new MockMultipartFile("files", "corrected.png", MediaType.IMAGE_PNG_VALUE, bytes);
        picture.setPictureFilePath(replacement.getOriginalFilename());

        reevalQuizExerciseWithFiles(quiz, quiz.getId(), List.of(replacement), OK);

        QuizExercise savedQuiz = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quiz.getId());
        DragAndDropQuestion saved = (DragAndDropQuestion) savedQuiz.getQuizQuestions().stream().filter(q -> q.getId().equals(question.getId())).findFirst().orElseThrow();
        assertThat(saved.getScoringType()).isEqualTo(ScoringType.PROPORTIONAL_WITHOUT_PENALTY);
        assertThat(saved.getDropLocations()).extracting(DropLocation::getId).doesNotContain(removedLocation.getId());
        assertThat(saved.getDropLocations()).filteredOn(location -> location.getId().equals(oldLocation.getId())).singleElement().matches(DropLocation::isInvalid);
        assertThat(saved.getCorrectMappings()).filteredOn(mapping -> mapping.getDragItem().getId().equals(picture.getId())).singleElement().satisfies(mapping -> {
            assertThat(mapping.getDropLocation().getId()).isEqualTo(correctedLocation.getId());
            String filename = mapping.getDragItem().getPictureFilePath();
            assertThat(filename).endsWith("_corrected.png").doesNotContain("/");
            assertThat(new FileSystemLocation.DragItem(filename).path()).hasBinaryContent(bytes);
        });
        assertThat(oldPicture).doesNotExist();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateQuizExercise_CopyExistingBackground() throws Exception {
        // Create and save initial quiz with DnD background
        QuizExercise initialQuiz = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        DragAndDropQuestion initialDnd = (DragAndDropQuestion) initialQuiz.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().orElseThrow();
        String existingBgPath = initialDnd.getBackgroundFilePath();

        QuizExercise newQuiz = importQuizExerciseWithFiles(initialQuiz, List.of(), HttpStatus.CREATED);

        DragAndDropQuestion savedDnd = (DragAndDropQuestion) newQuiz.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).findFirst().orElseThrow();
        String newBgPath = savedDnd.getBackgroundFilePath();
        assertThat(newBgPath).isNotEqualTo(existingBgPath);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEvaluateQuizKeepsResult() throws Exception {
        var quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2),
                QuizMode.SYNCHRONIZED);
        var quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now().minusHours(3));
        var submission = participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        submission = participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, quizExercise.getScoreForSubmission(quizSubmission), true);
        assertThat(submission.getResults()).hasSize(1);

        request.postWithoutResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/evaluate", null, OK);

        var newResult = resultRepository.findDistinctBySubmissionId(submission.getId());
        assertThat(newResult).isPresent();
        assertThat(newResult.get()).isEqualTo(submission.getFirstResult());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEvaluateQuizCreatesResult() throws Exception {
        var quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2),
                QuizMode.SYNCHRONIZED);
        var quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now().minusHours(3));
        var submission = participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        assertThat(submission.getResults()).isEmpty();

        request.postWithoutResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/evaluate", null, OK);

        var newResult = resultRepository.findDistinctBySubmissionId(submission.getId());
        assertThat(newResult).isPresent();
    }

    /**
     * Exam quizzes never have a due date, so the end of the quiz is the end of the exam. The Evaluate button is offered on the quiz page once the exam is over, so it has to work.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEvaluateExamQuizAfterExamEndedCreatesResult() throws Exception {
        var quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2));
        var quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now().minusHours(3));
        var submission = participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        assertThat(submission.getResults()).isEmpty();

        request.postWithoutResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/evaluate", null, OK);

        assertThat(resultRepository.findDistinctBySubmissionId(submission.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEvaluateExamQuizWhileExamRunningIsRejected() throws Exception {
        var quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1));
        var quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now().minusMinutes(10));
        var submission = participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");

        request.postWithoutResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/evaluate", null, BAD_REQUEST);

        assertThat(resultRepository.findDistinctBySubmissionId(submission.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEvaluateExamQuizWithWorkingTimeExtensionStillRunningIsRejected() throws Exception {
        var quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2));
        var quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now().minusHours(3));
        var submission = participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        // the exam window is over, but this student still has an hour left because of an individual working time extension
        examUtilService.addStudentExamWithUserAndWorkingTime(quizExercise.getExerciseGroup().getExam(), TEST_PREFIX + "student1", 6 * 60 * 60);

        request.postWithoutResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/evaluate", null, BAD_REQUEST);

        assertThat(resultRepository.findDistinctBySubmissionId(submission.getId())).isEmpty();
    }

    /**
     * A test exam has no common end: each attempt is evaluated when it is handed in. Evaluating all of them would also score attempts that are still open or abandoned.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEvaluatePracticeExamQuizIsRejected() throws Exception {
        var quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2), true);
        var quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now().minusHours(3));
        var submission = participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");

        request.postWithoutResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/evaluate", null, BAD_REQUEST);

        assertThat(resultRepository.findDistinctBySubmissionId(submission.getId())).isEmpty();
    }

    /**
     * The client offers the Evaluate button only when the server reports that the evaluation is accepted.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExamQuizReportsWhetherItCanBeEvaluated() throws Exception {
        var endedExamQuiz = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2));
        var runningExamQuiz = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1));
        var endedPracticeExamQuiz = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2), true);
        var endedCourseQuiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2),
                QuizMode.SYNCHRONIZED);
        var runningCourseQuiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1),
                QuizMode.SYNCHRONIZED);

        assertThat(canBeEvaluated(endedExamQuiz)).as("exam over").isTrue();
        assertThat(canBeEvaluated(runningExamQuiz)).as("exam still running").isFalse();
        assertThat(canBeEvaluated(endedPracticeExamQuiz)).as("test exam").isFalse();
        assertThat(canBeEvaluated(endedCourseQuiz)).as("course quiz over").isTrue();
        assertThat(canBeEvaluated(runningCourseQuiz)).as("course quiz still running").isFalse();
    }

    private boolean canBeEvaluated(QuizExercise quizExercise) throws Exception {
        JsonNode details = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId() + (quizExercise.isExamExercise() ? "/for-exam" : ""), OK, JsonNode.class);
        return details.path("canBeEvaluated").asBoolean(false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testAddAndStartQuizBatch() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.BATCHED);

        QuizBatchWithPasswordDTO batch = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/add-batch", null, QuizBatchWithPasswordDTO.class, OK);
        String startUrl = "/api/quiz/quiz-batches/" + batch.quizBatchDTO().id() + "/start-batch";
        request.put(startUrl, null, OK);
        var started = quizBatchRepository.findByIdElseThrow(batch.quizBatchDTO().id());
        assertThat(started.isStarted()).isTrue();

        request.put(startUrl, null, OK);
        assertThat(quizBatchRepository.findByIdElseThrow(batch.quizBatchDTO().id()).getStartTime()).isEqualTo(started.getStartTime());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testAddAndStartQuizBatch_AsStudentNotAllowed() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.BATCHED);

        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/add-batch", null, QuizBatchWithPasswordDTO.class, FORBIDDEN);
        request.put("/api/quiz/quiz-batches/" + null + "/start-batch", null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformStartNow() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));

        QuizExerciseDatesDTO updatedQuizExercise = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-now", null, QuizExerciseDatesDTO.class,
                OK);

        var updatedStartDate = updatedQuizExercise.startDate();
        assertThat(updatedStartDate).isNotNull();
        long millis = ChronoUnit.MILLIS.between(updatedStartDate, ZonedDateTime.now());
        // actually the two dates should be "exactly" the same, but for the sake of slow CI testing machines and to prevent flaky tests, we live with the following rule
        assertThat(millis).isCloseTo(0, byLessThan(2000L));
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(value = QuizMode.class, names = { "SYNCHRONIZED" }, mode = EnumSource.Mode.EXCLUDE)
    void testPerformStartNow_invalidMode(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, quizMode);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));

        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-now", null, QuizExerciseDatesDTO.class, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testPerformSetVisible(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), null, quizMode);
        // we expect a bad request because the quiz is already visible
        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/set-visible", null, QuizExerciseDatesDTO.class, HttpStatus.BAD_REQUEST);
        quizExercise.setReleaseDate(ZonedDateTime.now().plusDays(1));
        quizExerciseService.save(quizExercise);

        QuizExerciseDatesDTO updatedQuizExercise = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/set-visible", null,
                QuizExerciseDatesDTO.class, OK);
        assertThat(updatedQuizExercise.releaseDate().isBefore(ZonedDateTime.now())).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformStartNow_updatesWeaviate() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        // Persist the release date change, since the dispatcher re-derives the entity from the database at dispatch time
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));
        quizExerciseService.save(quizExercise);

        // Insert the exercise into Weaviate first
        if (searchableEntityWeaviateService != null) {
            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(quizExercise));
            assertQuizExerciseExistsInWeaviate(weaviateService, quizExercise);
        }

        QuizExerciseDatesDTO updatedQuizExercise = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-now", null, QuizExerciseDatesDTO.class,
                OK);

        // Verify that the dates were updated
        assertThat(updatedQuizExercise.startDate()).isNotNull();
        assertThat(updatedQuizExercise.dueDate()).isNotNull();

        // Verify the updated dates
        QuizExercise reloadedQuizExercise = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertQuizExerciseExistsInWeaviate(weaviateService, reloadedQuizExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformSetVisible_updatesWeaviate() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusDays(1), null, QuizMode.SYNCHRONIZED);

        // Insert the exercise into Weaviate first
        if (searchableEntityWeaviateService != null) {
            searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(quizExercise));

            assertQuizExerciseExistsInWeaviate(weaviateService, quizExercise);
        }

        QuizExerciseDatesDTO updatedQuizExercise = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/set-visible", null,
                QuizExerciseDatesDTO.class, OK);

        // Verify that the release date was updated to now
        assertThat(updatedQuizExercise.releaseDate()).isNotNull();
        assertThat(updatedQuizExercise.releaseDate().isBefore(ZonedDateTime.now())).isTrue();

        // Wait for async Weaviate update to complete and verify the updated dates
        QuizExercise reloadedQuizExercise = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertQuizExerciseExistsInWeaviate(weaviateService, reloadedQuizExercise);
    }

    /**
     * Regression tests for the production incident on 2026-04-23 where clicking "Start Quiz Now" on a quiz with open
     * student tabs produced {@code ObjectNotFoundException: AnswerOption with id 'N'} on every subsequent submit. The
     * root cause was the handler re-persisting the full quiz graph via {@code saveAndFlush}, which - combined with
     * {@code @OneToMany + @OrderColumn + orphanRemoval=true} on {@code MultipleChoiceQuestion.answerOptions} and its
     * DnD/SA siblings - DELETE+INSERTed every option / drag item / drop location / short-answer spot row with fresh
     * primary keys. These tests pin the fix: lifecycle actions must now go through targeted UPDATE queries that leave
     * the child PKs untouched.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformStartNowPreservesChildIds() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setReleaseDate(ZonedDateTime.now().minusHours(5));
        quizExerciseService.save(quizExercise);

        ChildIdSnapshot before = snapshotChildIds(quizExercise.getId());

        QuizExerciseDatesDTO startNowResponse = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-now", null, QuizExerciseDatesDTO.class,
                OK);

        ChildIdSnapshot after = snapshotChildIds(quizExercise.getId());
        assertChildIdsUnchanged(before, after, "START_NOW");
        // START_NOW must actually start the quiz - the synchronized batch's startTime must be persisted. Without this
        // assertion, a regression that skipped the batch INSERT (e.g. invoking an UPDATE query on a transient batch
        // whose id is null) would slip through the child-id-preservation check.
        assertThat(startNowResponse.startDate()).as("START_NOW must persist a batch startTime").isNotNull();
        assertThat(ChronoUnit.MILLIS.between(startNowResponse.startDate(), ZonedDateTime.now())).isCloseTo(0L, byLessThan(2000L));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void genericLifecycleDispatcherRejectsNonCanonicalEndNowWithoutChangingDates() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1),
                QuizMode.BATCHED);
        var dueDate = quizExerciseTestRepository.findByIdElseThrow(quizExercise.getId()).getDueDate().toInstant();
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        request.put("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/END_NOW", null, BAD_REQUEST);
        assertThat(quizExerciseTestRepository.findByIdElseThrow(quizExercise.getId()).getDueDate().toInstant()).isEqualTo(dueDate);
    }

    @ParameterizedTest
    @ValueSource(strings = { "student1", "tutor1", "editor1" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformEndNowRequiresInstructorWithoutMutation(String login) throws Exception {
        QuizExercise quiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), QuizMode.BATCHED);
        var dueDate = quizExerciseTestRepository.findByIdElseThrow(quiz.getId()).getDueDate().toInstant();
        long submissions = quizSubmissionTestRepository.count();
        long results = resultRepository.count();
        userUtilService.changeUser(TEST_PREFIX + login);
        request.put("/api/quiz/quiz-exercises/" + quiz.getId() + "/end-now", null, FORBIDDEN);
        assertThat(quizExerciseTestRepository.findByIdElseThrow(quiz.getId()).getDueDate().toInstant()).isEqualTo(dueDate);
        assertThat(quizSubmissionTestRepository.count()).isEqualTo(submissions);
        assertThat(resultRepository.count()).isEqualTo(results);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformEndNowPreservesChildIds() throws Exception {
        // END_NOW rejects synchronized quizzes; use BATCHED to exercise the end-now path.
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1),
                QuizMode.BATCHED);

        ChildIdSnapshot before = snapshotChildIds(quizExercise.getId());

        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/end-now", null, QuizExerciseDatesDTO.class, OK);

        ChildIdSnapshot after = snapshotChildIds(quizExercise.getId());
        assertChildIdsUnchanged(before, after, "END_NOW");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testPerformSetVisiblePreservesChildIds() throws Exception {
        // set-visible rejects quizzes that are already visible; use a future release date.
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusDays(1), null, QuizMode.SYNCHRONIZED);

        ChildIdSnapshot before = snapshotChildIds(quizExercise.getId());

        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/set-visible", null, QuizExerciseDatesDTO.class, OK);

        ChildIdSnapshot after = snapshotChildIds(quizExercise.getId());
        assertChildIdsUnchanged(before, after, "SET_VISIBLE");
    }

    private record ChildIdSnapshot(Set<Long> answerOptionIds, Set<Long> dragItemIds, Set<Long> dropLocationIds, Set<Long> shortAnswerSpotIds, Set<Long> shortAnswerSolutionIds) {
    }

    private ChildIdSnapshot snapshotChildIds(Long quizExerciseId) {
        QuizExercise loaded = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExerciseId);
        Set<Long> answerOptionIds = loaded.getQuizQuestions().stream().filter(MultipleChoiceQuestion.class::isInstance).map(MultipleChoiceQuestion.class::cast)
                .flatMap(mc -> mc.getAnswerOptions().stream()).map(AnswerOption::getId).collect(Collectors.toSet());
        Set<Long> dragItemIds = loaded.getQuizQuestions().stream().filter(DragAndDropQuestion.class::isInstance).map(DragAndDropQuestion.class::cast)
                .flatMap(dnd -> dnd.getDragItems().stream()).map(DragItem::getId).collect(Collectors.toSet());
        Set<Long> dropLocationIds = loaded.getQuizQuestions().stream().filter(DragAndDropQuestion.class::isInstance).map(DragAndDropQuestion.class::cast)
                .flatMap(dnd -> dnd.getDropLocations().stream()).map(DropLocation::getId).collect(Collectors.toSet());
        Set<Long> shortAnswerSpotIds = loaded.getQuizQuestions().stream().filter(ShortAnswerQuestion.class::isInstance).map(ShortAnswerQuestion.class::cast)
                .flatMap(sa -> sa.getSpots().stream()).map(ShortAnswerSpot::getId).collect(Collectors.toSet());
        Set<Long> shortAnswerSolutionIds = loaded.getQuizQuestions().stream().filter(ShortAnswerQuestion.class::isInstance).map(ShortAnswerQuestion.class::cast)
                .flatMap(sa -> sa.getSolutions().stream()).map(ShortAnswerSolution::getId).collect(Collectors.toSet());
        return new ChildIdSnapshot(answerOptionIds, dragItemIds, dropLocationIds, shortAnswerSpotIds, shortAnswerSolutionIds);
    }

    private void assertChildIdsUnchanged(ChildIdSnapshot before, ChildIdSnapshot after, String action) {
        // isNotEmpty() guards against silent loss of coverage: if the quiz fixture were ever trimmed to a subset of
        // question types, an empty-equals-empty assertion would pass even though the corresponding bug-class arm is
        // no longer exercised. We want to know if that happens, since the original incident (#12584) regenerated ids
        // across all four child collection types.
        assertThat(after.answerOptionIds()).as("%s regenerated AnswerOption ids (see #12584)", action).isEqualTo(before.answerOptionIds()).isNotEmpty();
        assertThat(after.dragItemIds()).as("%s regenerated DragItem ids", action).isEqualTo(before.dragItemIds()).isNotEmpty();
        assertThat(after.dropLocationIds()).as("%s regenerated DropLocation ids", action).isEqualTo(before.dropLocationIds()).isNotEmpty();
        assertThat(after.shortAnswerSpotIds()).as("%s regenerated ShortAnswerSpot ids", action).isEqualTo(before.shortAnswerSpotIds()).isNotEmpty();
        assertThat(after.shortAnswerSolutionIds()).as("%s regenerated ShortAnswerSolution ids", action).isEqualTo(before.shortAnswerSolutionIds()).isNotEmpty();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @MethodSource(value = "testPerformJoin_args")
    void testPerformJoin(QuizMode quizMode, ZonedDateTime release, ZonedDateTime due, QuizBatch batch, String password, HttpStatus resultJoin, HttpStatus resultStart)
            throws Exception {
        QuizExercise quizExercise = createQuizOnServer(release, due, quizMode);
        if (batch != null) {
            quizExerciseUtilService.setQuizBatchExerciseAndSave(batch, quizExercise);
        }
        // switch to student
        userUtilService.changeUser(TEST_PREFIX + "student1");

        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, resultStart);
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(password), QuizBatchDTO.class, resultJoin);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testCannotPerformJoinTwice(QuizMode quizMode) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), ZonedDateTime.now().plusMinutes(2),
                quizMode);
        QuizBatch batch = new QuizBatch();
        batch.setStartTime(ZonedDateTime.now().minusMinutes(1));
        batch.setPassword("1234");
        quizExerciseUtilService.setQuizBatchExerciseAndSave(batch, quizExercise);
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, HttpStatus.OK);

        if (quizMode != QuizMode.SYNCHRONIZED) {
            request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO("1234"), QuizBatchDTO.class, HttpStatus.OK);
        }
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO("1234"), QuizBatchDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testJoiningTooOftenIsRejected() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusMinutes(2), ZonedDateTime.now().plusMinutes(2),
                QuizMode.BATCHED);
        QuizBatch batch = new QuizBatch();
        batch.setStartTime(ZonedDateTime.now().minusMinutes(1));
        batch.setPassword("12345678");
        quizExerciseUtilService.setQuizBatchExerciseAndSave(batch, quizExercise);
        String joinUrl = "/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join";

        RateLimitTestUtil.withRateLimits(requestLimitAspect, properties -> properties.setQuizBatchJoinRequestsPerMinute(2), () -> {
            request.postWithResponseBody(joinUrl, new QuizBatchJoinDTO("00000001"), QuizBatchDTO.class, HttpStatus.BAD_REQUEST);
            request.postWithResponseBody(joinUrl, new QuizBatchJoinDTO("00000002"), QuizBatchDTO.class, HttpStatus.BAD_REQUEST);
            // once the budget is used up, further attempts are refused before the batch password is compared
            request.postWithResponseBody(joinUrl, new QuizBatchJoinDTO("12345678"), QuizBatchDTO.class, HttpStatus.TOO_MANY_REQUESTS);
        });
    }

    /**
     * test non-editors can't create quiz exercises
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateQuizExerciseAsNonEditorForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusDays(5), null, QuizMode.SYNCHRONIZED);

        createQuizExerciseWithFiles(quizExercise, FORBIDDEN, true);
        assertThat(quizExercise.getCourseViaExerciseGroupOrCourseMember().getExercises()).isEmpty();
    }

    /**
     * test non-tutors can't get all quiz exercises
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllQuizExercisesAsNonTutorForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(1), null, QuizMode.SYNCHRONIZED);

        request.getList("/api/quiz/courses/" + quizExercise.getCourseViaExerciseGroupOrCourseMember().getId() + "/quiz-exercises", FORBIDDEN, QuizExerciseForCourseDTO.class);
    }

    /**
     * test non-editors can't perform start-now, set-visible or open-for-practice on quiz exercises
     */
    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    @ValueSource(strings = { "start-now", "set-visible" })
    void testPerformPutActionAsNonEditorForbidden(String action) throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusDays(1), null, QuizMode.SYNCHRONIZED);

        request.put("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/" + action, null, FORBIDDEN);
    }

    /**
     * test non-tutors can't see the exercise if it is not set to visible
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testViewQuizExerciseAsNonTutorNotVisibleForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusDays(1), null, QuizMode.SYNCHRONIZED);

        request.get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-student", FORBIDDEN, QuizExerciseForStudentResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testViewExamQuizOutsideOfTheExamForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(4), ZonedDateTime.now().plusHours(4));

        request.get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-student", FORBIDDEN, QuizExerciseForStudentResponseDTO.class);
    }

    /**
     * test non-instructors can't delete an exercise
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testDeleteQuizExerciseAsNonInstructorForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(1), null, QuizMode.SYNCHRONIZED);

        request.delete("/api/quiz/quiz-exercises/" + quizExercise.getId(), FORBIDDEN);
    }

    /**
     * test non-tutors not in course can't access a quiz exercise
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetQuizExerciseForNonTutorNotInCourseForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(4), null, QuizMode.SYNCHRONIZED);
        User student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.removeUserFromAllCourses(student1);

        request.get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-student", FORBIDDEN, QuizExerciseForStudentResponseDTO.class);
    }

    /**
     * test non-instructors in this course can't re-evaluate quiz exercises
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testReEvaluateQuizAsNonInstructorForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(2), ZonedDateTime.now().minusDays(1),
                QuizMode.SYNCHRONIZED);

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), FORBIDDEN);
    }

    /**
     * test unfinished exam cannot be re-evaluated
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUnfinishedExamReEvaluateBadRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(2), ZonedDateTime.now().plusDays(2));

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), HttpStatus.BAD_REQUEST);
    }

    /**
     * test non-editor can't update quiz exercise
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testUpdateQuizExerciseAsNonEditorForbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusDays(2), ZonedDateTime.now().minusHours(1),
                QuizMode.SYNCHRONIZED);
        quizExercise.setTitle("New Title");

        updateQuizExerciseWithFiles(quizExercise, List.of(), FORBIDDEN);
    }

    /**
     * test quiz exercise can't be edited to be invalid
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testUpdateQuizExerciseInvalidBadRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2),
                QuizMode.SYNCHRONIZED);
        assertThat(quizExercise.isValid()).isTrue();

        // make the exercise invalid by setting a negative duration
        // Note: null title does not propagate through the DTO due to @JsonInclude(NON_EMPTY),
        // so we use duration instead which is always sent as a non-null value
        quizExercise.setDuration(-1);
        assertThat(quizExercise.isValid()).isFalse();
        updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.BAD_REQUEST);
    }

    /**
     * test update quiz exercise with notificationText
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizExerciseWithNotificationText() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);

        updateMultipleChoice(quizExercise);
        var params = new LinkedMultiValueMap<String, String>();
        params.add("notificationText", "NotificationTextTEST!");

        updateQuizExerciseWithFiles(quizExercise, List.of(), OK, params);
        // TODO check if notifications arrived correctly
    }

    /*
     * test that an instructor cannot edit a quiz exercise after a submission has been made
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCannotEditQuizAfterSubmission() throws Exception {
        // Create a quiz exercise in individual mode
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), QuizMode.INDIVIDUAL);
        final long courseId = quizExercise.getCourseViaExerciseGroupOrCourseMember().getId();
        final Long quizExerciseId = quizExercise.getId();

        List<QuizExerciseForCourseDTO> quizzesBefore = request.getList("/api/quiz/courses/" + courseId + "/quiz-exercises", OK, QuizExerciseForCourseDTO.class);
        QuizExerciseForCourseDTO dtoBefore = quizzesBefore.stream().filter(q -> q.id() == quizExerciseId).findFirst().orElseThrow();
        assertThat(dtoBefore.isEditable()).isTrue();

        // Perform a structural edit before any submissions (should succeed)
        quizExercise.setTitle("New Title");
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        // Switch to student to create a submission
        userUtilService.changeUser(TEST_PREFIX + "student1");

        // Start participation
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, OK);

        // Join batch for INDIVIDUAL mode
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(null), QuizBatchDTO.class, OK);

        // Create and submit a quiz submission
        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, false, null);
        request.postWithResponseBody("/api/quiz/exercises/" + quizExercise.getId() + "/submissions/live?submit=true", QuizSubmissionRequests.of(quizSubmission),
                QuizSubmissionBeforeEvaluationDTO.class, OK);

        // Switch back to instructor
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        List<QuizExerciseForCourseDTO> quizzesAfter = request.getList("/api/quiz/courses/" + courseId + "/quiz-exercises", OK, QuizExerciseForCourseDTO.class);
        QuizExerciseForCourseDTO dtoAfter = quizzesAfter.stream().filter(q -> q.id() == quizExerciseId).findFirst().orElseThrow();
        assertThat(dtoAfter.isEditable()).isFalse();

        // Attempt another structural edit after submission (should fail with 403 because batch has started)
        updateMultipleChoice(quizExercise);
        updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.FORBIDDEN);
    }

    /**
     * test that an instructor cannot edit a quiz exercise after the due date has passed
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizWithDueDateInPast() throws Exception {
        // Create a quiz exercise with due date in the past
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusHours(2), ZonedDateTime.now().minusHours(1), QuizMode.SYNCHRONIZED);
        long courseId = quizExercise.getCourseViaExerciseGroupOrCourseMember().getId();

        // Call the quiz-exercises API
        List<QuizExerciseForCourseDTO> quizzes = request.getList("/api/quiz/courses/" + courseId + "/quiz-exercises", OK, QuizExerciseForCourseDTO.class);

        // Find the DTO for the created quiz
        QuizExerciseForCourseDTO dto = quizzes.stream().filter(q -> q.id() == quizExercise.getId()).findFirst().orElseThrow();

        // Assert the quiz is in the list and due date is in the past
        assertThat(dto.dueDate()).isBefore(ZonedDateTime.now());

        // Assert isEditable is false for ended quiz
        assertThat(dto.isEditable()).isFalse();
    }

    /**
     * test that categories are included in QuizExerciseForCourseDTO
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizExerciseForCourseDTOIncludesCategories() throws Exception {
        // Create a quiz exercise with future release date (so it can be updated)
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(1), ZonedDateTime.now().plusHours(2), QuizMode.SYNCHRONIZED);

        // Add categories to the quiz
        quizExercise.setCategories(new java.util.HashSet<>(Set.of("category1", "category2")));
        QuizExercise updatedQuizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        long courseId = updatedQuizExercise.getCourseViaExerciseGroupOrCourseMember().getId();
        long quizExerciseId = updatedQuizExercise.getId();

        // Call the quiz-exercises API
        List<QuizExerciseForCourseDTO> quizzes = request.getList("/api/quiz/courses/" + courseId + "/quiz-exercises", OK, QuizExerciseForCourseDTO.class);

        // Find the DTO for the created quiz
        QuizExerciseForCourseDTO dto = quizzes.stream().filter(q -> q.id() == quizExerciseId).findFirst().orElseThrow();

        // Assert categories are included in the DTO
        assertThat(dto.categories()).isNotNull();
        assertThat(dto.categories()).hasSize(2);
        assertThat(dto.categories()).containsExactlyInAnyOrder("category1", "category2");
    }

    /**
     * test create and update quiz exercise with competency
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateAndUpdateQuizWithCompetency() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), QuizMode.INDIVIDUAL);
        Course quizCourse = quizExercise.getCourseViaExerciseGroupOrCourseMember();

        // Create a simple course competency
        var competencyRequest = new CourseCompetencyRequestDTO(null, "Test Competency", "This is a test competency", null, 1, null, false);
        long competencyId = request
                .postWithResponseBody("/api/atlas/courses/" + quizCourse.getId() + "/competencies", competencyRequest, CourseCompetencyResponseDTO.class, HttpStatus.CREATED).id();
        Competency competency = competencyRepository.findByIdElseThrow(competencyId);

        // Update the quiz exercise
        quizExercise.setTitle("Updated Quiz Title");
        quizExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, quizExercise, 0.25)));
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        // Get the quiz exercise as instructor and verify competency link
        request.performMvcRequest(get("/api/quiz/quiz-exercises/" + quizExercise.getId())).andExpect(status().isOk()).andExpect(jsonPath("$.competencyLinks.length()").value(1))
                .andExpect(jsonPath("$.competencyLinks[0].competency.id").value(competencyId)).andExpect(jsonPath("$.competencyLinks[0].weight").value(0.25));
        request.restoreSecurityContext();

        Competency fakeCompetency = new Competency();
        fakeCompetency.setId(999999L);
        quizExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(fakeCompetency, quizExercise, 0.25)));
        updateQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateBatchedQuizExercise_keepsExistingBatchJoinable() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusMinutes(5), ZonedDateTime.now().plusHours(1), QuizMode.BATCHED);

        QuizBatchWithPasswordDTO batch = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/add-batch", null, QuizBatchWithPasswordDTO.class, OK);

        quizExercise.setTitle("Updated batched quiz title");
        QuizExercise updatedQuiz = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        assertThat(updatedQuiz.getQuizBatches()).extracting(QuizBatch::getId).contains(batch.quizBatchDTO().id());

        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + updatedQuiz.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, OK);
        QuizBatchDTO joinedBatch = request.postWithResponseBody("/api/quiz/quiz-exercises/" + updatedQuiz.getId() + "/join", new QuizBatchJoinDTO(batch.password()),
                QuizBatchDTO.class, OK);

        assertThat(joinedBatch.id()).isEqualTo(batch.quizBatchDTO().id());
        QuizSubmission submission = quizSubmissionTestRepository.findByParticipation_Exercise_Id(updatedQuiz.getId()).stream().findFirst().orElseThrow();
        assertThat(submission.getQuizBatch()).isEqualTo(batch.quizBatchDTO().id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateQuizWithChangedCompetency_usesOriginalCompetenciesForProgressUpdate() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1), QuizMode.INDIVIDUAL);
        Course quizCourse = quizExercise.getCourseViaExerciseGroupOrCourseMember();

        Competency originalCompetency = competencyUtilService.createCompetency(quizCourse);
        Competency replacementCompetency = competencyUtilService.createCompetency(quizCourse);

        quizExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(originalCompetency, quizExercise, 0.25)));
        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);
        clearInvocations(competencyProgressApi);

        AtomicReference<Set<Long>> originalCompetencyIds = new AtomicReference<>();
        AtomicReference<Set<Long>> updatedCompetencyIds = new AtomicReference<>();
        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Set<Long> capturedOriginalIds = invocation.getArgument(0, ExerciseProgressSnapshotDTO.class).weights().keySet();
            LearningObject updatedLearningObject = invocation.getArgument(1);

            originalCompetencyIds.set(capturedOriginalIds);
            updatedCompetencyIds.set(updatedLearningObject.getCompetencyLinks().stream().map(link -> link.getCompetency().getId()).collect(Collectors.toSet()));
            return null;
        }).when(competencyProgressApi).updateProgressForUpdatedExerciseAsync(any(), any());

        quizExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(replacementCompetency, quizExercise, 0.5)));
        updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        verify(competencyProgressApi, timeout(1000).times(1)).updateProgressForUpdatedExerciseAsync(any(), any());
        assertThat(originalCompetencyIds.get()).containsExactly(originalCompetency.getId());
        assertThat(updatedCompetencyIds.get()).containsExactly(replacementCompetency.getId());
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(value = QuizMode.class, names = { "INDIVIDUAL", "BATCHED" })
    void testGetQuizExerciseForStudent_NotJoined_NonSynchronized(QuizMode quizMode) throws Exception {
        // Create quiz not started
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusMinutes(5), null, quizMode);

        // Add batch
        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/add-batch", null, QuizBatchWithPasswordDTO.class, OK);

        // Get as student - no join, so no batch
        userUtilService.changeUser(TEST_PREFIX + "student1");
        MvcResult result = request.performMvcRequest(get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-student")).andExpect(status().isOk()).andReturn();
        String content = result.getResponse().getContentAsString();

        JsonNode json = objectMapper.readTree(content);
        assertThat(json.get("quizQuestionsType").asString()).isEqualTo("before-quiz-start");
        assertThat(json.has("quizQuestions")).isFalse();

        QuizExerciseWithoutQuestionsDTO dto = objectMapper.readValue(content, QuizExerciseWithoutQuestionsDTO.class);
        assertThat(dto.id()).isEqualTo(quizExercise.getId());
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(QuizMode.class)
    void testGetQuizExerciseForStudent_Ended(QuizMode quizMode) throws Exception {
        // Create ended quiz
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusMinutes(15), ZonedDateTime.now().minusMinutes(5), quizMode);

        // If mode is SYNCHRONIZED, end the quiz
        if (quizMode == QuizMode.SYNCHRONIZED) {
            quizExerciseService.endQuiz(quizExercise);
            quizExerciseService.save(quizExercise);
        }

        // Get
        userUtilService.changeUser(TEST_PREFIX + "student1");
        MvcResult result = request.performMvcRequest(get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-student")).andExpect(status().isOk()).andReturn();
        String content = result.getResponse().getContentAsString();

        JsonNode json = objectMapper.readTree(content);
        assertThat(json.get("quizQuestionsType").asString()).isEqualTo("after-quiz-end");
        assertThat(json.has("quizQuestions")).isTrue();
        assertThat(json.get("quizQuestions")).hasSize(3);

        // Assume first MC, check has isCorrect
        JsonNode mc = json.get("quizQuestions").get(0);
        JsonNode ao = mc.get("answerOptions").get(0);
        assertThat(ao.has("isCorrect")).isTrue();
        assertThat(ao.get("isCorrect").isBoolean()).isTrue();

        QuizExerciseWithSolutionDTO dto = objectMapper.readValue(content, QuizExerciseWithSolutionDTO.class);
        assertThat(dto.quizQuestions()).hasSize(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetQuizExerciseForStudent_Active_Individual_StartedParticipation() throws Exception {
        // Create active individual quiz
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().minusMinutes(5), ZonedDateTime.now().plusMinutes(5), QuizMode.BATCHED);

        // As instructor, add and start batch
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        QuizBatchWithPasswordDTO batch = request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/add-batch", null, QuizBatchWithPasswordDTO.class, OK);
        request.put("/api/quiz/quiz-batches/" + batch.quizBatchDTO().id() + "/start-batch", null, OK);

        // As student, join batch
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, OK);
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/join", new QuizBatchJoinDTO(batch.password()), QuizBatchDTO.class, OK);

        // Start participation
        request.postWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-participation", null, StudentQuizParticipationDTO.class, OK);

        // Get for-student
        MvcResult result = request.performMvcRequest(get("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/for-student")).andExpect(status().isOk()).andReturn();
        String content = result.getResponse().getContentAsString();

        JsonNode json = objectMapper.readTree(content);
        assertThat(json.get("quizQuestionsType").asString()).isEqualTo("live-quiz");
        assertThat(json.has("quizQuestions")).isTrue();
        assertThat(json.get("quizQuestions")).hasSize(3);

        // Check no solutions, e.g. MC no isCorrect
        JsonNode mc = json.get("quizQuestions").get(0);
        JsonNode ao = mc.get("answerOptions").get(0);
        assertThat(ao.has("isCorrect")).isFalse();

        QuizExerciseWithQuestionsDTO dto = objectMapper.readValue(content, QuizExerciseWithQuestionsDTO.class);
        assertThat(dto.quizQuestions()).hasSize(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testQuizWithGradingCriterion() throws Exception {
        // Create a quiz exercise
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);

        // Create a grading criterion
        GradingCriterion criterion = new GradingCriterion();
        criterion.setTitle("Test Criterion");
        criterion.setExercise(quizExercise);

        // Create a grading instruction
        GradingInstruction instruction = new GradingInstruction();
        instruction.setCredits(2.0);
        instruction.setGradingScale("Good");
        instruction.setInstructionDescription("Use this for testing");
        instruction.setFeedback("Test feedback");
        instruction.setUsageCount(0);
        instruction.setGradingCriterion(criterion);

        criterion.setStructuredGradingInstructions(Set.of(instruction));

        // Set grading criteria to the quiz
        quizExercise.setGradingCriteria(Set.of(criterion));
        quizExercise = quizExerciseService.save(quizExercise);

        // Fetch the quiz exercise
        QuizExerciseDetailsDTO fetchedQuiz = request.get("/api/quiz/quiz-exercises/" + quizExercise.getId(), OK, QuizExerciseDetailsDTO.class);

        // Verify the grading criterion is in the response
        assertThat(fetchedQuiz.gradingCriteria()).hasSize(1);
        GradingCriterionDTO fetchedCriterion = fetchedQuiz.gradingCriteria().getFirst();
        assertThat(fetchedCriterion.title()).isEqualTo("Test Criterion");
        assertThat(fetchedCriterion.structuredGradingInstructions()).hasSize(1);
        GradingInstructionDTO fetchedInstruction = fetchedCriterion.structuredGradingInstructions().getFirst();
        assertThat(fetchedInstruction.credits()).isEqualTo(2.0);
        assertThat(fetchedInstruction.gradingScale()).isEqualTo("Good");
        assertThat(fetchedInstruction.instructionDescription()).isEqualTo("Use this for testing");
        assertThat(fetchedInstruction.feedback()).isEqualTo("Test feedback");
    }

    /**
     * test import quiz exercise to same course and check if fields are correctly set for import
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importQuizExerciseToSameCourse() throws Exception {
        ZonedDateTime now = ZonedDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, now.plusHours(2), null, QuizMode.SYNCHRONIZED);
        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));
        quizExerciseService.save(quizExercise);

        QuizExercise changedQuiz = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertThat(changedQuiz).isNotNull();
        changedQuiz.setTitle("New title");
        changedQuiz.setReleaseDate(now);

        QuizExercise importedExercise = importQuizExerciseWithFiles(changedQuiz, List.of(), HttpStatus.CREATED);

        assertThat(importedExercise.getId()).as("Imported exercise has different id").isNotEqualTo(quizExercise.getId());
        assertThat(importedExercise.getTitle()).as("Imported exercise has updated title").isEqualTo("New title");
        assertThat(importedExercise.getReleaseDate().toInstant()).as("Imported exercise has updated release data").isEqualTo(now.toInstant());
        assertThat(importedExercise.getCourseViaExerciseGroupOrCourseMember().getId()).as("Imported exercise has same course")
                .isEqualTo(quizExercise.getCourseViaExerciseGroupOrCourseMember().getId());
        assertThat(importedExercise.getCourseViaExerciseGroupOrCourseMember()).isEqualTo(quizExercise.getCourseViaExerciseGroupOrCourseMember());
        assertThat(importedExercise.getQuizQuestions()).as("Imported exercise has same number of questions").hasSameSizeAs(quizExercise.getQuizQuestions());
    }

    /**
     * test import quiz exercise to a different course
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importQuizExerciseFromCourseToCourse() throws Exception {
        ZonedDateTime now = ZonedDateTime.now();
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, now.plusHours(2), null, QuizMode.SYNCHRONIZED);
        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));
        quizExerciseService.save(quizExercise);

        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        quizExercise.setCourse(course);

        QuizExercise importedExercise = importQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.CREATED);
        assertThat(importedExercise.getCourseViaExerciseGroupOrCourseMember()).as("Quiz was imported for different course").isEqualTo(course);
        assertQuizFieldsPreserved(quizExercise, importedExercise);
    }

    /**
     * test import quiz exercise from a course to an exam
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importQuizExerciseFromCourseToExam() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(2), null, QuizMode.SYNCHRONIZED);
        ExerciseGroup exerciseGroup = examUtilService.createAndSaveActiveExerciseGroup(createEmptyCourse(), true);
        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));
        quizExerciseService.save(quizExercise);
        quizExerciseUtilService.emptyOutQuizExercise(quizExercise);
        quizExercise.setExerciseGroup(exerciseGroup);

        QuizExercise importedExercise = importQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.CREATED);
        assertThat(importedExercise.getExerciseGroup()).as("Quiz was imported for different exercise group").isEqualTo(exerciseGroup);
        assertQuizFieldsPreserved(quizExercise, importedExercise);
    }

    /**
     * test import quiz exercise to exam with invalid roles
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void importQuizExerciseFromCourseToExam_forbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(2), null, QuizMode.SYNCHRONIZED);
        ExerciseGroup exerciseGroup = examUtilService.createAndSaveActiveExerciseGroup(createEmptyCourse(), true);

        quizExerciseUtilService.emptyOutQuizExercise(quizExercise);
        quizExercise.setExerciseGroup(exerciseGroup);

        importQuizExerciseWithFiles(quizExercise, List.of(), FORBIDDEN);
    }

    /**
     * test import quiz exercise from exam to course
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importQuizExerciseFromExamToCourse() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now(), ZonedDateTime.now().plusDays(1));
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));
        quizExerciseService.save(quizExercise);
        quizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());
        // The request body describes the destination, which is a course exercise: it names the course and no exercise
        // group. The source stays an exam exercise, because a stored exercise has exactly one of the two.
        quizExercise.setExerciseGroup(null);
        quizExercise.setCourse(course);

        QuizExercise importedExercise = importQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.CREATED);
        assertThat(importedExercise.getCourseViaExerciseGroupOrCourseMember()).isEqualTo(course);
        assertQuizFieldsPreserved(quizExercise, importedExercise);
    }

    /**
     * test import quiz exercise from exam to course with invalid roles
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void importQuizExerciseFromExamToCourse_forbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2));

        quizExercise.setExerciseGroup(null);
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        quizExercise.setCourse(course1);

        importQuizExerciseWithFiles(quizExercise, List.of(), FORBIDDEN);
    }

    /**
     * test import quiz exercise from one exam to a different exam
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importQuizExerciseFromExamToExam() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.createAndSaveActiveExerciseGroup(createEmptyCourse(), true);
        QuizExercise quizExercise = QuizExerciseFactory.createQuizForExam(exerciseGroup);
        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));
        quizExerciseService.save(quizExercise);

        QuizExercise importedExercise = importQuizExerciseWithFiles(quizExercise, List.of(), HttpStatus.CREATED);
        assertThat(importedExercise.getExerciseGroup()).as("Quiz was imported for different exercise group").isEqualTo(exerciseGroup);
        assertQuizFieldsPreserved(quizExercise, importedExercise);
    }

    /**
     * test import quiz exercise with changed team mode
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportQuizExercise_individual_modeChange() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(2), null, QuizMode.SYNCHRONIZED);
        quizExercise.setMode(ExerciseMode.TEAM);
        var teamAssignmentConfig = new TeamAssignmentConfig();
        teamAssignmentConfig.setMinTeamSize(1);
        teamAssignmentConfig.setMaxTeamSize(10);

        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));

        quizExercise = quizExerciseService.save(quizExercise);
        exerciseUtilService.saveTeamAssignmentConfig(quizExercise, teamAssignmentConfig);
        var team = new Team();
        team.setShortName(TEST_PREFIX + "testImportQuizExercise_individual_modeChange");
        teamRepository.save(quizExercise, team);

        QuizExercise changedQuiz = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertThat(changedQuiz).isNotNull();

        changedQuiz.setMode(ExerciseMode.INDIVIDUAL);
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        changedQuiz.setCourse(course);

        changedQuiz = importQuizExerciseWithFiles(changedQuiz, List.of(), HttpStatus.CREATED);

        assertThat(changedQuiz.getCourseViaExerciseGroupOrCourseMember().getId()).isEqualTo(course.getId());
        assertThat(changedQuiz.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(exerciseUtilService.teamAssignmentConfigOf(changedQuiz.getId()).getMaxTeamSize()).as("an individual quiz does not take over the team sizes").isEqualTo(1);
        assertThat(teamRepository.findAllByExerciseId(changedQuiz.getId())).isEmpty();

        quizExercise = quizExerciseTestRepository.findByIdElseThrow(quizExercise.getId());
        assertThat(quizExercise.getMode()).isEqualTo(ExerciseMode.TEAM);
        assertThat(teamRepository.findAllByExerciseId(quizExercise.getId())).hasSize(1);
    }

    /**
     * test import quiz exercise with changed quiz mode
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportQuizExerciseChangeQuizMode() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(2), null, QuizMode.SYNCHRONIZED);
        quizExerciseService.handleDndQuizFileCreation(quizExercise,
                List.of(new MockMultipartFile("files", "dragItemImage2.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes()),
                        new MockMultipartFile("files", "dragItemImage4.png", MediaType.IMAGE_PNG_VALUE, "dragItemImage".getBytes())));
        quizExerciseService.save(quizExercise);

        QuizExercise changedQuiz = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertThat(changedQuiz).isNotNull();
        changedQuiz.setQuizMode(QuizMode.INDIVIDUAL);

        QuizExercise importedExercise = importQuizExerciseWithFiles(changedQuiz, List.of(), HttpStatus.CREATED);

        assertThat(importedExercise.getId()).as("Imported exercise has different id").isNotEqualTo(quizExercise.getId());
        assertThat(importedExercise.getQuizMode()).as("Imported exercise has different quiz mode").isEqualTo(QuizMode.INDIVIDUAL);
        exerciseUtilService.assertHasPermanentConfigurations(importedExercise.getId());
    }

    /**
     * test redundant actions performed on quiz exercises will result in bad request
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRedundantActionsBadRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), null, QuizMode.SYNCHRONIZED);

        // set-visible
        assertThat(quizExercise.isVisibleToStudents()).isTrue();
        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/set-visible", null, QuizExerciseDatesDTO.class, HttpStatus.BAD_REQUEST);

        // start-now
        assertThat(quizExercise.isQuizStarted()).isTrue();
        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/start-now", null, QuizExerciseDatesDTO.class, HttpStatus.BAD_REQUEST);

        // misspelled request
        request.putWithResponseBody("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/lorem-ipsum", null, QuizExerciseDatesDTO.class, HttpStatus.BAD_REQUEST);
    }

    /**
     * test that a quiz question with an explanation within valid length can be created
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testMultipleChoiceQuizExplanationLength_Valid() throws Exception {
        int validityThreshold = MAX_QUIZ_EXPLANATION_LENGTH;
        QuizExercise quizExercise = createMultipleChoiceQuizExercise();

        MultipleChoiceQuestion question = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        question.setExplanation("0".repeat(validityThreshold));

        createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, true);
    }

    /**
     * test that a quiz question with an explanation without valid length can't be created
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testMultipleChoiceQuizExplanationLength_Invalid() throws Exception {
        int validityThreshold = MAX_QUIZ_EXPLANATION_LENGTH;
        QuizExercise quizExercise = createMultipleChoiceQuizExercise();

        MultipleChoiceQuestion question = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        question.setExplanation("0".repeat(validityThreshold + 1));

        createQuizExerciseWithFiles(quizExercise, HttpStatus.INTERNAL_SERVER_ERROR, true);
    }

    /**
     * test that a quiz question with an option with an explanation with valid length can be created
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testMultipleChoiceQuizOptionExplanationLength_Valid() throws Exception {
        int validityThreshold = MAX_QUIZ_EXPLANATION_LENGTH;
        QuizExercise quizExercise = createMultipleChoiceQuizExercise();

        MultipleChoiceQuestion question = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        question.getAnswerOptions().getFirst().setExplanation("0".repeat(validityThreshold));

        createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, true);
    }

    /**
     * test that a quiz question with an option with an explanation without valid length can't be created
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testMultipleChoiceQuizOptionExplanationLength_Invalid() throws Exception {
        int validityThreshold = MAX_QUIZ_EXPLANATION_LENGTH;
        QuizExercise quizExercise = createMultipleChoiceQuizExercise();

        MultipleChoiceQuestion question = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        question.getAnswerOptions().getFirst().setExplanation("0".repeat(validityThreshold + 1));

        // The explanation length limit is now enforced by @Size on the answer-option create DTO (the answer option is stored in the quiz_question.content JSON column, which has no
        // per-field length constraint), so an over-long explanation is rejected as a 400 Bad Request rather than surfacing as a 500 from a database column-length violation.
        createQuizExerciseWithFiles(quizExercise, HttpStatus.BAD_REQUEST, true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReset() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(2), null, QuizMode.SYNCHRONIZED);

        for (QuizQuestion quizQuestion : quizExercise.getQuizQuestions()) {
            quizQuestion.setInvalid(true);
        }
        request.delete("/api/exercise/exercises/" + quizExercise.getId() + "/reset", OK);

        quizExercise = quizExerciseTestRepository.findOneWithQuestionsAndCategoriesAndBatches(quizExercise.getId());
        assertThat(quizExercise).isNotNull();
        assertThat(quizExercise.getReleaseDate()).as("Quiz Question is released").isBeforeOrEqualTo(ZonedDateTime.now());
        assertThat(quizExercise.getDueDate()).as("Quiz Question due date has been set to null").isNull();
        assertThat(quizExercise.getQuizBatches()).as("Quiz Question batches has been set to empty").isEmpty();

        for (QuizQuestion quizQuestion : quizExercise.getQuizQuestions()) {
            assertThat(quizQuestion.isInvalid()).as("Quiz Question invalid flag has been set to false").isFalse();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createQuizExercise_dragAndDrop_withoutBackgroundFile() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setDuration(3600);
        createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createQuizExercise_withoutDragAndDrop() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setQuizQuestions(quizExercise.getQuizQuestions().stream().filter(question -> !(question instanceof DragAndDropQuestion)).toList());
        quizExercise.setDuration(3600);
        createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateQuizExercise_withoutDragAndDrop() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setQuizQuestions(quizExercise.getQuizQuestions().stream().filter(question -> !(question instanceof DragAndDropQuestion)).toList());
        quizExercise.setDuration(3600);
        quizExercise = createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, false);
        updateQuizExerciseWithFiles(quizExercise, null, OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateQuizExercise_dragAndDrop_withoutFileArrayProvided() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        updateQuizExerciseWithFiles(quizExercise, null, OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateQuizExercise_dragAndDrop_withFileChanges() throws Exception {
        QuizExercise quizExercise = createQuizOnServer(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        String newBackgroundFilePath = "newBackgroundFile.png";
        String newPictureFilePath = "newPictureFile.jpg";

        List<DragAndDropQuestion> dragAndDropQuestions = quizExercise.getQuizQuestions().stream().filter(q -> q instanceof DragAndDropQuestion).map(q -> (DragAndDropQuestion) q)
                .toList();
        DragAndDropQuestion question = dragAndDropQuestions.getFirst();
        question.setBackgroundFilePath(newBackgroundFilePath);
        DragItem item = question.getDragItems().get(1);
        item.setPictureFilePath(newPictureFilePath);

        updateQuizExerciseWithFiles(quizExercise, List.of(newBackgroundFilePath, newPictureFilePath), OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFilterForCourseDashboard_QuizSubmissionButNoParticipation() {
        Course course = quizExerciseUtilService.addEnrolledCourseWithOneQuizExercise("Title", TEST_PREFIX);
        QuizExercise quizExercise = (QuizExercise) course.getExercises().stream().findFirst().get();

        QuizSubmission quizSubmission = QuizExerciseFactory.generateSubmissionForThreeQuestions(quizExercise, 1, true, ZonedDateTime.now());
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");

        exerciseService.filterExerciseForCourseDashboard(quizExercise, Set.of((StudentParticipation) quizSubmission.getParticipation()), true);

        assertThat(quizExercise.getStudentParticipations()).hasSize(1);
        assertThat(quizExercise.getStudentParticipations()).containsExactlyInAnyOrder((StudentParticipation) quizSubmission.getParticipation());
    }

    private void createdQuizAssert(QuizExercise quizExercise) throws Exception {
        // General assertions
        assertThat(quizExercise.getQuizQuestions()).as("Quiz questions were saved").hasSize(3);
        assertThat(quizExercise.getDuration()).as("Quiz duration was correctly set").isEqualTo(3600);
        assertThat(quizExercise.getDifficulty()).as("Quiz difficulty was correctly set").isEqualTo(DifficultyLevel.MEDIUM);

        // Quiz type specific assertions
        for (QuizQuestion question : quizExercise.getQuizQuestions()) {
            if (question instanceof MultipleChoiceQuestion multipleChoiceQuestion) {
                assertThat(multipleChoiceQuestion.getAnswerOptions()).as("Multiple choice question answer options were saved").hasSize(2);
                assertThat(multipleChoiceQuestion.getTitle()).as("Multiple choice question title is correct").isEqualTo("MC");
                assertThat(multipleChoiceQuestion.getText()).as("Multiple choice question text is correct").isEqualTo("Q1");
                assertThat(multipleChoiceQuestion.getPoints()).as("Multiple choice question score is correct").isEqualTo(4);

                List<AnswerOption> answerOptions = multipleChoiceQuestion.getAnswerOptions();
                assertThat(answerOptions.getFirst().getText()).as("Text for answer option is correct").isEqualTo("A");
                assertThat(answerOptions.getFirst().getHint()).as("Hint for answer option is correct").isEqualTo("H1");
                assertThat(answerOptions.getFirst().getExplanation()).as("Explanation for answer option is correct").isEqualTo("E1");
                assertThat(answerOptions.getFirst().isIsCorrect()).as("Is correct for answer option is correct").isTrue();
                assertThat(answerOptions.get(1).getText()).as("Text for answer option is correct").isEqualTo("B");
                assertThat(answerOptions.get(1).getHint()).as("Hint for answer option is correct").isEqualTo("H2");
                assertThat(answerOptions.get(1).getExplanation()).as("Explanation for answer option is correct").isEqualTo("E2");
                assertThat(answerOptions.get(1).isIsCorrect()).as("Is correct for answer option is correct").isFalse();
            }
            else if (question instanceof DragAndDropQuestion dragAndDropQuestion) {
                assertThat(dragAndDropQuestion.getDropLocations()).as("Drag and drop question drop locations were saved").hasSize(4);
                assertThat(dragAndDropQuestion.getDragItems()).as("Drag and drop question drag items were saved").hasSize(4);
                assertThat(dragAndDropQuestion.getTitle()).as("Drag and drop question title is correct").isEqualTo("DnD");
                assertThat(dragAndDropQuestion.getText()).as("Drag and drop question text is correct").isEqualTo("Q2");
                assertThat(dragAndDropQuestion.getPoints()).as("Drag and drop question score is correct").isEqualTo(3);

                List<DropLocation> dropLocations = dragAndDropQuestion.getDropLocations();
                assertThat(dropLocations.getFirst().getPosX()).as("Pos X for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.getFirst().getPosY()).as("Pos Y for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.getFirst().getWidth()).as("Width for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.getFirst().getHeight()).as("Height for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.getFirst().getId()).isNotNull();
                assertThat(dropLocations.get(1).getPosX()).as("Pos X for drop location is correct").isEqualTo(20);
                assertThat(dropLocations.get(1).getPosY()).as("Pos Y for drop location is correct").isEqualTo(20);
                assertThat(dropLocations.get(1).getWidth()).as("Width for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(1).getHeight()).as("Height for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(1).getId()).isNotNull();
                assertThat(dropLocations.get(2).getPosX()).as("Pos X for drop location is correct").isEqualTo(30);
                assertThat(dropLocations.get(2).getPosY()).as("Pos Y for drop location is correct").isEqualTo(30);
                assertThat(dropLocations.get(2).getWidth()).as("Width for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(2).getHeight()).as("Height for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(2).getId()).isNotNull();
                assertThat(dropLocations.get(3).getPosX()).as("Pos X for drop location is correct").isEqualTo(40);
                assertThat(dropLocations.get(3).getPosY()).as("Pos Y for drop location is correct").isEqualTo(40);
                assertThat(dropLocations.get(3).getWidth()).as("Width for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(3).getHeight()).as("Height for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(3).getId()).isNotNull();

                List<DragItem> dragItems = dragAndDropQuestion.getDragItems();
                assertThat(dragItems.getFirst().getText()).as("Text for drag item is correct").isEqualTo("D1");
                assertThat(dragItems.getFirst().getPictureFilePath()).as("Picture file path for drag item is correct").isNull();
                assertThat(dragItems.get(1).getText()).as("Text for drag item is correct").isNull();
                assertThat(dragItems.get(1).getPictureFilePath()).as("Picture file path for drag item is correct").isNotEmpty();
                assertThat(dragItems.get(2).getText()).as("Text for drag item is correct").isEqualTo("D3");
                assertThat(dragItems.get(2).getPictureFilePath()).as("Picture file path for drag item is correct").isNull();
                assertThat(dragItems.get(3).getText()).as("Text for drag item is correct").isNull();
                assertThat(dragItems.get(3).getPictureFilePath()).as("Picture file path for drag item is correct").isNotEmpty();

                // The column holds a filename; the question-scoped path the client requests is assembled from it and the question id.
                assertThat(dragAndDropQuestion.getBackgroundFilePath()).doesNotContain("/");
                assertThat(dragAndDropQuestion.servedBackgroundFilePath()).startsWith("drag-and-drop/questions/%d/backgrounds/".formatted(dragAndDropQuestion.getId()));
                String requestUrl = "%s%s".formatted(ARTEMIS_FILE_PATH_PREFIX, dragAndDropQuestion.servedBackgroundFilePath());
                assertThat(request.get(requestUrl, OK, byte[].class)).isNotEmpty();

                for (DragItem dragItem : dragItems) {
                    if (dragItem.getPictureFilePath() != null) {
                        // A drag item stores only its filename; the client assembles the question-scoped URL from the two ids it already has, which is what this rebuilds.
                        assertThat(dragItem.getPictureFilePath()).doesNotContain("/");
                        String pictureUrl = new PublicFileUrl.DragItem(dragAndDropQuestion.getId(), dragItem.getId(), dragItem.getPictureFilePath()).clientPath();
                        assertThat(request.get("%s%s".formatted(ARTEMIS_FILE_PATH_PREFIX, pictureUrl), OK, byte[].class)).isNotEmpty();
                    }
                }
            }
            else if (question instanceof ShortAnswerQuestion shortAnswerQuestion) {
                assertThat(shortAnswerQuestion.getSpots()).as("Short answer question spots were saved").hasSize(2);
                assertThat(shortAnswerQuestion.getSolutions()).as("Short answer question solutions were saved").hasSize(2);
                assertThat(shortAnswerQuestion.getTitle()).as("Short answer question title is correct").isEqualTo("SA");
                assertThat(shortAnswerQuestion.getText()).as("Short answer question text is correct").isEqualTo("This is a long answer text");
                assertThat(shortAnswerQuestion.getPoints()).as("Short answer question score is correct").isEqualTo(2);

                List<ShortAnswerSpot> spots = shortAnswerQuestion.getSpots();
                assertThat(spots.getFirst().getSpotNr()).as("Spot nr for spot is correct").isZero();
                assertThat(spots.getFirst().getWidth()).as("Width for spot is correct").isEqualTo(1);
                assertThat(spots.get(1).getSpotNr()).as("Spot nr for spot is correct").isEqualTo(2);
                assertThat(spots.get(1).getWidth()).as("Width for spot is correct").isEqualTo(2);

                List<ShortAnswerSolution> solutions = shortAnswerQuestion.getSolutions();
                assertThat(solutions.getFirst().getText()).as("Text for solution is correct").isEqualTo("is");
                assertThat(solutions.get(1).getText()).as("Text for solution is correct").isEqualTo("long");
            }
        }
    }

    private QuizExercise updateQuizAndAssert(QuizExercise quizExercise) throws Exception {
        updateMultipleChoice(quizExercise);

        quizExercise = updateQuizExerciseWithFiles(quizExercise, List.of(), OK);

        // Quiz type specific assertions
        for (QuizQuestion question : quizExercise.getQuizQuestions()) {
            if (question instanceof MultipleChoiceQuestion multipleChoiceQuestion) {
                assertThat(multipleChoiceQuestion.getAnswerOptions()).as("Multiple choice question answer options were saved").hasSize(3);
                assertThat(multipleChoiceQuestion.getTitle()).as("Multiple choice question title is correct").isEqualTo("MC");
                assertThat(multipleChoiceQuestion.getText()).as("Multiple choice question text is correct").isEqualTo("Q1");
                assertThat(multipleChoiceQuestion.getPoints()).as("Multiple choice question score is correct").isEqualTo(4);

                List<AnswerOption> answerOptions = multipleChoiceQuestion.getAnswerOptions();
                assertThat(answerOptions.getFirst().getText()).as("Text for answer option is correct").isEqualTo("B");
                assertThat(answerOptions.getFirst().getHint()).as("Hint for answer option is correct").isEqualTo("H2");
                assertThat(answerOptions.getFirst().getExplanation()).as("Explanation for answer option is correct").isEqualTo("E2");
                assertThat(answerOptions.getFirst().isIsCorrect()).as("Is correct for answer option is correct").isFalse();
                assertThat(answerOptions.get(1).getText()).as("Text for answer option is correct").isEqualTo("C");
                assertThat(answerOptions.get(1).getHint()).as("Hint for answer option is correct").isEqualTo("H3");
                assertThat(answerOptions.get(1).getExplanation()).as("Explanation for answer option is correct").isEqualTo("E3");
                assertThat(answerOptions.get(1).isIsCorrect()).as("Is correct for answer option is correct").isTrue();
                assertThat(answerOptions.get(2).getText()).as("Text for answer option is correct").isEqualTo("D");
                assertThat(answerOptions.get(2).getHint()).as("Hint for answer option is correct").isEqualTo("H4");
                assertThat(answerOptions.get(2).getExplanation()).as("Explanation for answer option is correct").isEqualTo("E4");
                assertThat(answerOptions.get(2).isIsCorrect()).as("Is correct for answer option is correct").isTrue();
            }
            else if (question instanceof DragAndDropQuestion dragAndDropQuestion) {
                assertThat(dragAndDropQuestion.getDropLocations()).as("Drag and drop question drop locations were saved").hasSize(3);
                assertThat(dragAndDropQuestion.getDragItems()).as("Drag and drop question drag items were saved").hasSize(3);
                assertThat(dragAndDropQuestion.getTitle()).as("Drag and drop question title is correct").isEqualTo("DnD");
                assertThat(dragAndDropQuestion.getText()).as("Drag and drop question text is correct").isEqualTo("Q2");
                assertThat(dragAndDropQuestion.getPoints()).as("Drag and drop question score is correct").isEqualTo(3);

                List<DropLocation> dropLocations = dragAndDropQuestion.getDropLocations();
                assertThat(dropLocations.getFirst().getPosX()).as("Pos X for drop location is correct").isEqualTo(20);
                assertThat(dropLocations.getFirst().getPosY()).as("Pos Y for drop location is correct").isEqualTo(20);
                assertThat(dropLocations.getFirst().getWidth()).as("Width for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.getFirst().getHeight()).as("Height for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(1).getPosX()).as("Pos X for drop location is correct").isEqualTo(30);
                assertThat(dropLocations.get(1).getPosY()).as("Pos Y for drop location is correct").isEqualTo(30);
                assertThat(dropLocations.get(1).getWidth()).as("Width for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(1).getHeight()).as("Height for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(2).getPosX()).as("Pos X for drop location is correct").isEqualTo(40);
                assertThat(dropLocations.get(2).getPosY()).as("Pos Y for drop location is correct").isEqualTo(40);
                assertThat(dropLocations.get(2).getWidth()).as("Width for drop location is correct").isEqualTo(10);
                assertThat(dropLocations.get(2).getHeight()).as("Height for drop location is correct").isEqualTo(10);

                List<DragItem> dragItems = dragAndDropQuestion.getDragItems();
                assertThat(dragItems.getFirst().getText()).as("Text for drag item is correct").isNull();
                assertThat(dragItems.getFirst().getPictureFilePath()).as("Picture file path for drag item is correct").isNotEmpty();
                assertThat(dragItems.get(1).getText()).as("Text for drag item is correct").isEqualTo("D3");
                assertThat(dragItems.get(1).getPictureFilePath()).as("Picture file path for drag item is correct").isNull();
                assertThat(dragItems.get(2).getText()).as("Text for drag item is correct").isNull();
                assertThat(dragItems.get(2).getPictureFilePath()).as("Picture file path for drag item is correct").isNotEmpty();
            }
            else if (question instanceof ShortAnswerQuestion shortAnswerQuestion) {
                assertThat(shortAnswerQuestion.getSpots()).as("Short answer question spots were saved").hasSize(1);
                assertThat(shortAnswerQuestion.getSolutions()).as("Short answer question solutions were saved").hasSize(1);
                assertThat(shortAnswerQuestion.getTitle()).as("Short answer question title is correct").isEqualTo("SA");
                assertThat(shortAnswerQuestion.getText()).as("Short answer question text is correct").isEqualTo("This is a long answer text");
                assertThat(shortAnswerQuestion.getPoints()).as("Short answer question score is correct").isEqualTo(2);

                List<ShortAnswerSpot> spots = shortAnswerQuestion.getSpots();
                assertThat(spots.getFirst().getSpotNr()).as("Spot nr for spot is correct").isEqualTo(2);
                assertThat(spots.getFirst().getWidth()).as("Width for spot is correct").isEqualTo(2);

                List<ShortAnswerSolution> solutions = shortAnswerQuestion.getSolutions();
                assertThat(solutions.getFirst().getText()).as("Text for solution is correct").isEqualTo("long");
            }
        }
        return quizExercise;
    }

    private void updateMultipleChoice(QuizExercise quizExercise) {
        MultipleChoiceQuestion mc = (MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst();
        mc.getAnswerOptions().removeFirst();
        mc.getAnswerOptions().add(new AnswerOption().text("C").hint("H3").explanation("E3").isCorrect(true));
        mc.getAnswerOptions().add(new AnswerOption().text("D").hint("H4").explanation("E4").isCorrect(true));

        DragAndDropQuestion dnd = (DragAndDropQuestion) quizExercise.getQuizQuestions().get(1);
        DropLocation removedDropLocation = dnd.getDropLocations().removeFirst();
        DragItem removedDragItem = dnd.getDragItems().removeFirst();
        // Remove any mapping that references the removed drag item or drop location to keep the graph consistent.
        // (correctMappings is a Set; iteration order is not guaranteed across loads, so we filter by reference equality
        // instead of relying on positional removeFirst.)
        dnd.getCorrectMappings().removeIf(m -> m.getDragItem() == removedDragItem || m.getDropLocation() == removedDropLocation);

        ShortAnswerQuestion sa = (ShortAnswerQuestion) quizExercise.getQuizQuestions().get(2);
        ShortAnswerSpot removedSpot = sa.getSpots().removeFirst();
        ShortAnswerSolution removedSolution = sa.getSolutions().removeFirst();
        sa.getCorrectMappings().removeIf(m -> m.getSpot() == removedSpot || m.getSolution() == removedSolution);
    }

    private QuizExercise createMultipleChoiceQuizExercise() {
        Course course = quizExerciseUtilService.createAndSaveCourse(ZonedDateTime.now().minusDays(1), null, Set.of());
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        QuizExercise quizExercise = QuizExerciseFactory.generateQuizExercise(ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED, course);
        MultipleChoiceQuestion question = (MultipleChoiceQuestion) new MultipleChoiceQuestion().title("MC").score(4d).text("Q1");

        question.setScoringType(ScoringType.ALL_OR_NOTHING);
        question.getAnswerOptions().add(new AnswerOption().text("A").hint("H1").explanation("E1").isCorrect(true));
        question.getAnswerOptions().add(new AnswerOption().text("B").hint("H2").explanation("E2").isCorrect(false));
        question.setExplanation("Explanation");
        question.copyQuestionId();

        quizExercise.addQuestion(question);
        quizExercise.setMaxPoints(quizExercise.getOverallQuizPoints());
        quizExercise.setGradingInstructions(null);

        return quizExercise;
    }

    /**
     * Check that the general information of two exercises is equal.
     */
    private void checkQuizExercises(QuizExercise quizExercise, QuizExerciseDetailsDTO details) {
        QuizExerciseWithoutQuestionsDTO quizExercise2 = details.quizExercise();
        assertThat(quizExercise.getQuizQuestions()).as("Same amount of questions saved").hasSameSizeAs(details.quizQuestions());
        assertThat(quizExercise.getTitle()).as("Title saved correctly").isEqualTo(quizExercise2.title());
        assertThat(quizExercise.getMaxPoints()).as("Max score saved correctly").isEqualTo(quizExercise2.maxPoints());
        assertThat(quizExercise.getDuration()).as("Duration saved correctly").isEqualTo(quizExercise2.duration());
        assertThat(quizExercise.getType()).as("Type saved correctly").isEqualTo(quizExercise2.type());
    }

    private void assertQuizFieldsPreserved(QuizExercise source, QuizExercise imported) {
        assertThat(imported.isRandomizeQuestionOrder()).as("randomizeQuestionOrder must be preserved").isEqualTo(source.isRandomizeQuestionOrder());
        assertThat(imported.getQuizMode()).as("quizMode must be preserved").isEqualTo(source.getQuizMode());
        assertThat(imported.getDuration()).as("duration must be preserved").isEqualTo(source.getDuration());
        assertThat(imported.getDifficulty()).as("difficulty must be preserved").isEqualTo(source.getDifficulty());
        assertThat(imported.getMaxPoints()).as("maxPoints must be preserved").isEqualTo(source.getMaxPoints());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getQuizExercise_routesEnforceKindAndCurrentDatabaseRoles() throws Exception {
        var examExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(1));
        var courseExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), null, QuizMode.SYNCHRONIZED);
        var examCourse = examExercise.getExerciseGroup().getExam().getCourse();
        String courseUrl = "/api/quiz/quiz-exercises/" + courseExercise.getId();
        String examUrl = "/api/quiz/quiz-exercises/" + examExercise.getId();
        var courseResponse = request.get(courseUrl, HttpStatus.OK, QuizExerciseDetailsDTO.class);
        assertThat(courseResponse.exerciseGroup()).isNull();
        request.get(courseUrl + "/for-exam", HttpStatus.FORBIDDEN, QuizExerciseDetailsDTO.class);
        request.get(examUrl, HttpStatus.FORBIDDEN, QuizExerciseDetailsDTO.class);
        request.get(examUrl + "/for-exam", HttpStatus.FORBIDDEN, QuizExerciseDetailsDTO.class);

        var editor = userUtilService.addEditorToCourse(TEST_PREFIX + "tutor1", examCourse);
        request.get(examUrl, HttpStatus.FORBIDDEN, QuizExerciseDetailsDTO.class);
        var response = request.get(examUrl + "/for-exam", HttpStatus.OK, QuizExerciseDetailsDTO.class);
        assertThat(response.exerciseGroup()).as("detail payload retains the exam source context").isNotNull();
        assertThat(response.exerciseGroup().id()).isEqualTo(examExercise.getExerciseGroup().getId());
        assertThat(response.exerciseGroup().exam().id()).isEqualTo(examExercise.getExerciseGroup().getExam().getId());
        assertThat(response.exerciseGroup().exam().course().id()).isEqualTo(examCourse.getId());
        userUtilService.unenrollUserFromCourse(editor, examCourse);
        userUtilService.addEditorToCourse(TEST_PREFIX + "tutor1", courseExercise.getCourseViaExerciseGroupOrCourseMember());
        request.get(examUrl, HttpStatus.FORBIDDEN, QuizExerciseDetailsDTO.class);
        request.get(examUrl + "/for-exam", HttpStatus.FORBIDDEN, QuizExerciseDetailsDTO.class);
        request.get(courseUrl + "/for-exam", HttpStatus.FORBIDDEN, QuizExerciseDetailsDTO.class);
        request.get(courseUrl, HttpStatus.OK, QuizExerciseDetailsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportQuizExercise() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        quizExercise.setDuration(3600);
        quizExercise.setCategories(Set.of("{\"category\":\"export\"}"));
        quizExercise = createQuizExerciseWithFiles(quizExercise, HttpStatus.CREATED, true);
        var dragAndDropQuestion = quizExercise.getQuizQuestions().stream().filter(DragAndDropQuestion.class::isInstance).map(DragAndDropQuestion.class::cast).findFirst()
                .orElseThrow();
        String backgroundFileName = new FileSystemLocation.DragAndDropBackground(dragAndDropQuestion.getBackgroundFilePath()).path().getFileName().toString();

        var export = exerciseUtilService.readExerciseExport(request.getFile("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/export", OK));

        assertThat(export.details()).containsEntry("type", "quiz").containsKey("categories").containsKey("quizQuestions");
        assertThat(export.entries()).containsKey("images-for-drag-and-drop-question-" + dragAndDropQuestion.getId() + "/" + backgroundFileName);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testExportQuizExercise_asEditor_forbidden() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().plusHours(5), null, QuizMode.SYNCHRONIZED);
        request.getFile("/api/quiz/quiz-exercises/" + quizExercise.getId() + "/export", FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateChangedTitleAndCategories_keepsResults() throws Exception {
        QuizExercise quizExercise = createEndedQuizWithResult(42D);
        List<Long> questionIds = quizExercise.getQuizQuestions().stream().map(QuizQuestion::getId).toList();
        Set<String> categories = Set.of("{\"category\":\"Week 2\",\"color\":\"#6ae8ac\"}", "{\"category\":\"Recap\",\"color\":\"#1b97ca\"}");
        quizExercise.setTitle("Corrected title");
        quizExercise.setCategories(categories);

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);

        QuizExercise updatedQuizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());
        assertThat(updatedQuizExercise.getTitle()).isEqualTo("Corrected title");
        assertThat(updatedQuizExercise.getCategories()).containsExactlyInAnyOrderElementsOf(categories);
        assertThat(updatedQuizExercise.getQuizQuestions()).extracting(QuizQuestion::getId).containsExactlyElementsOf(questionIds);
        // The stored score does not match the answers, so a recalculation would replace it.
        assertThat(resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId())).extracting(Result::getScore).containsExactly(42D);
    }

    private static Stream<Arguments> changesThatAffectResults() {
        return Stream.of(change("inclusion in the overall score", quiz -> quiz.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_AS_BONUS)),
                change("deleted question", quiz -> quiz.setQuizQuestions(new ArrayList<>(quiz.getQuizQuestions().subList(1, 3)))),
                change("invalid question", quiz -> quiz.getQuizQuestions().getFirst().setInvalid(true)),
                change("scoring type", quiz -> quiz.getQuizQuestions().getFirst().setScoringType(ScoringType.PROPORTIONAL_WITHOUT_PENALTY)),
                change("correct answer", quiz -> firstAnswerOption(quiz).setIsCorrect(!firstAnswerOption(quiz).isIsCorrect())),
                change("invalid answer", quiz -> firstAnswerOption(quiz).setInvalid(true)),
                change("invalid drop location", quiz -> ((DragAndDropQuestion) quiz.getQuizQuestions().get(1)).getDropLocations().getFirst().setInvalid(true)),
                change("solution text", quiz -> shortAnswerQuestion(quiz).getSolutions().getFirst().setText("other solution")),
                change("similarity", quiz -> shortAnswerQuestion(quiz).setSimilarityValue(shortAnswerQuestion(quiz).getSimilarityValue() - 5)),
                change("letter case", quiz -> shortAnswerQuestion(quiz).setMatchLetterCase(!shortAnswerQuestion(quiz).getMatchLetterCase())));
    }

    private static Arguments change(String name, Consumer<QuizExercise> change) {
        return Arguments.of(Named.of(name, change));
    }

    private static AnswerOption firstAnswerOption(QuizExercise quizExercise) {
        return ((MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst()).getAnswerOptions().getFirst();
    }

    private static ShortAnswerQuestion shortAnswerQuestion(QuizExercise quizExercise) {
        return (ShortAnswerQuestion) quizExercise.getQuizQuestions().get(2);
    }

    @ParameterizedTest
    @MethodSource("changesThatAffectResults")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateChangeThatAffectsResults_recalculatesResults(Consumer<QuizExercise> change) throws Exception {
        QuizExercise quizExercise = createEndedQuizWithResult(42D);
        change.accept(quizExercise);

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);

        assertThat(resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId())).hasSize(1).extracting(Result::getScore).doesNotContain(42D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateLetterCase_usesNewSettingForResults() throws Exception {
        QuizExercise quizExercise = createEndedQuizWithResult(42D);
        // The answers of the student now differ from the solutions only in the letter case.
        shortAnswerQuestion(quizExercise).getSolutions().forEach(solution -> solution.setText(solution.getText().toUpperCase(Locale.ROOT)));

        assertThat(scoreAfterReEvaluatingLetterCase(quizExercise, true)).isLessThan(100D);
        assertThat(scoreAfterReEvaluatingLetterCase(quizExercise, false)).isEqualTo(100D);
        assertThat(scoreAfterReEvaluatingLetterCase(quizExercise, true)).isLessThan(100D);
    }

    private double scoreAfterReEvaluatingLetterCase(QuizExercise quizExercise, boolean matchLetterCase) throws Exception {
        shortAnswerQuestion(quizExercise).setMatchLetterCase(matchLetterCase);
        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);
        return resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId()).getFirst().getScore();
    }

    private static Stream<Arguments> tooLongTexts() {
        return Stream.of(change("category", quiz -> quiz.setCategories(Set.of("a".repeat(256)))), change("quiz title", quiz -> quiz.setTitle("a".repeat(256))),
                change("multiple choice title", quiz -> quiz.getQuizQuestions().getFirst().setTitle("a".repeat(256))),
                change("multiple choice text", quiz -> quiz.getQuizQuestions().getFirst().setText("a".repeat(5001))),
                change("multiple choice hint", quiz -> quiz.getQuizQuestions().getFirst().setHint("a".repeat(256))),
                change("multiple choice explanation", quiz -> quiz.getQuizQuestions().getFirst().setExplanation("a".repeat(2001))),
                change("drag and drop title", quiz -> quiz.getQuizQuestions().get(1).setTitle("a".repeat(256))),
                change("drag and drop text", quiz -> quiz.getQuizQuestions().get(1).setText("a".repeat(5001))),
                change("drag and drop hint", quiz -> quiz.getQuizQuestions().get(1).setHint("a".repeat(256))),
                change("drag and drop explanation", quiz -> quiz.getQuizQuestions().get(1).setExplanation("a".repeat(2001))),
                change("short answer title", quiz -> shortAnswerQuestion(quiz).setTitle("a".repeat(256))),
                change("short answer text", quiz -> shortAnswerQuestion(quiz).setText("a".repeat(5001))));
    }

    @ParameterizedTest
    @MethodSource("tooLongTexts")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateWithTooLongText_keepsAnswersAndResults(Consumer<QuizExercise> change) throws Exception {
        QuizExercise quizExercise = createEndedQuizWithResult(42D);
        change.accept(quizExercise);
        // Deleting an answer option requires a recalculation, which would replace the score and the answer.
        ((MultipleChoiceQuestion) quizExercise.getQuizQuestions().getFirst()).getAnswerOptions().removeFirst();

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), BAD_REQUEST);

        Result result = resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId()).getFirst();
        assertThat(result.getScore()).isEqualTo(42D);
        assertThat(quizSubmissionTestRepository.findWithEagerSubmittedAnswersById(result.getSubmission().getId()).getSubmittedAnswers()).hasSize(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateWithEmptyCategories_removesAllCategories() throws Exception {
        QuizExercise quizExercise = createEndedQuizWithResult(42D);
        quizExercise.setCategories(Set.of("Week 1"));
        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);
        assertThat(quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId()).getCategories()).containsExactly("Week 1");

        // The DTO leaves an empty set out of its JSON, which keeps the categories. The client sends an empty array to remove them.
        reevalQuizExercise(quizExercise.getId(), "{\"type\":\"re-evaluate\",\"categories\":[]}", OK);

        assertThat(quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId()).getCategories()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateOnlyCategories_keepsCorrectionsOfAnotherInstructor() throws Exception {
        QuizExercise quizExercise = createEndedQuizWithResult(42D);
        boolean correctedValue = !firstAnswerOption(quizExercise).isIsCorrect();
        firstAnswerOption(quizExercise).setIsCorrect(correctedValue);
        quizExercise.setTitle("Corrected title");
        quizExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_AS_BONUS);
        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);
        List<Double> correctedScores = resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId()).stream().map(Result::getScore).toList();

        reevalQuizExercise(quizExercise.getId(), "{\"type\":\"re-evaluate\",\"categories\":[\"Week 1\"]}", OK);

        QuizExercise updatedQuizExercise = quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());
        assertThat(updatedQuizExercise.getCategories()).containsExactly("Week 1");
        assertThat(updatedQuizExercise.getTitle()).isEqualTo("Corrected title");
        assertThat(updatedQuizExercise.getIncludedInOverallScore()).isEqualTo(IncludedInOverallScore.INCLUDED_AS_BONUS);
        assertThat(updatedQuizExercise.getQuizQuestions()).hasSize(3);
        assertThat(firstAnswerOption(updatedQuizExercise).isIsCorrect()).isEqualTo(correctedValue);
        assertThat(resultRepository.findByExerciseIdOrderByCompletionDateAsc(quizExercise.getId())).extracting(Result::getScore).containsExactlyElementsOf(correctedScores);
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"type\":\"re-evaluate\",\"title\":\" \"}", "{\"type\":\"re-evaluate\",\"quizQuestions\":[]}", "{\"categories\":[]}" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateWithBlankTitleOrWithoutQuestionsOrWithoutType_badRequest(String json) throws Exception {
        QuizExercise quizExercise = createEndedQuizWithResult(42D);
        reevalQuizExercise(quizExercise.getId(), json, BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateCategories_quizNotEnded_badRequest() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(1), ZonedDateTime.now().plusHours(1),
                QuizMode.SYNCHRONIZED);
        quizExercise.setCategories(Set.of("Week 1"));

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), BAD_REQUEST);

        assertThat(quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId()).getCategories()).doesNotContain("Week 1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateCategories_examQuiz_ignored() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2));
        quizExercise.setCategories(Set.of("Week 1"));

        reevalQuizExerciseWithFiles(quizExercise, quizExercise.getId(), List.of(), OK);

        assertThat(quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId()).getCategories()).doesNotContain("Week 1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateIndividualQuiz_omitsStudentBatches() throws Exception {
        QuizExercise quiz = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2),
                QuizMode.INDIVIDUAL);
        QuizBatch batch = new QuizBatch();
        batch.setStartTime(ZonedDateTime.now().minusHours(4));
        quizExerciseUtilService.setQuizBatchExerciseAndSave(batch, quiz);

        reevalQuizExercise(quiz.getId(), "{\"type\":\"re-evaluate\",\"title\":\"Corrected title\"}", OK).andExpect(jsonPath("$.quizBatches").doesNotExist());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateExamQuiz_returnsEndedQuiz() throws Exception {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledExamQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2));

        reevalQuizExercise(quizExercise.getId(), "{\"type\":\"re-evaluate\",\"title\":\"Corrected title\"}", OK).andExpect(jsonPath("$.title").value("Corrected title"))
                .andExpect(jsonPath("$.quizEnded").value(true));
    }

    private ResultActions reevalQuizExercise(long quizExerciseId, String json, HttpStatus expectedStatus) throws Exception {
        var builder = MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/quiz/quiz-exercises/" + quizExerciseId)
                .file(new MockMultipartFile("exercise", "", MediaType.APPLICATION_JSON_VALUE, json.getBytes(StandardCharsets.UTF_8)));
        ResultActions resultActions = request.performMvcRequest(builder).andExpect(status().is(expectedStatus.value()));
        request.restoreSecurityContext();
        return resultActions;
    }

    private QuizExercise createEndedQuizWithResult(double score) {
        QuizExercise quizExercise = quizExerciseUtilService.createAndSaveEnrolledQuiz(TEST_PREFIX, ZonedDateTime.now().minusHours(5), ZonedDateTime.now().minusHours(2),
                QuizMode.SYNCHRONIZED);
        QuizSubmission quizSubmission = new QuizSubmission();
        quizExercise.getQuizQuestions().forEach(question -> quizSubmission.addSubmittedAnswers(QuizExerciseFactory.generateSubmittedAnswerFor(question, true)));
        quizSubmission.submitted(true);
        quizSubmission.submissionDate(ZonedDateTime.now().minusHours(3));
        participationUtilService.addSubmission(quizExercise, quizSubmission, TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(quizSubmission, AssessmentType.AUTOMATIC, null, score, true);
        return quizExerciseTestRepository.findByIdWithQuestionsAndCategoriesAndBatchesElseThrow(quizExercise.getId());
    }
}
