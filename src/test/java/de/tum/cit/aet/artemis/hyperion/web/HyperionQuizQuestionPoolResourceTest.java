package de.tum.cit.aet.artemis.hyperion.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseFactory;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolBuildTrigger;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolFigureDescription;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Category;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Range;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterVerdictDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolDeletionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitRelevanceDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolProgressDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolReviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolToggleDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolFigureDescriptionRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolService;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.repository.TextUnitRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.AttachmentVideoUnitTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

class HyperionQuizQuestionPoolResourceTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String GENERATOR_MODEL = "local-generator";

    private static final String JUDGE_MODEL = "local-judge";

    private static final String TEST_PREFIX = "hyperionquizpool";

    /**
     * The first competency has a text unit and a slide-deck unit, the second a text unit: three lecture units, each with the default
     * twelve single-choice questions split 20/50/30 over the difficulties, give nine cells holding two, six and four items.
     */
    private static final int EXPECTED_ITEMS = 36;

    private static final int EXPECTED_CELLS = 9;

    private static final int EXPECTED_ITEMS_OF_FIRST_COMPETENCY = 24;

    /** A phrase on the first slide of the test deck, which must reach the generation prompt through the PDF text extraction. */
    private static final String SLIDE_DECK_PHRASE = "Control Structures";

    private static final Pattern NUMBER_OF_QUESTIONS = Pattern.compile("Number of Questions: (\\d+)");

    private static final Pattern QUESTION_TYPE = Pattern.compile("Question Type: ([a-z-]+)");

    private static final Pattern CORRECT_OPTIONS = Pattern.compile("question (\\d+): exactly (\\d+)");

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private HyperionQuizQuestionPoolService poolService;

    @Autowired
    private FeatureToggleService featureToggleService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private AttachmentVideoUnitTestRepository attachmentVideoUnitRepository;

    @Autowired
    private TextUnitRepository textUnitRepository;

    @Autowired
    private HyperionQuizQuestionPoolBuildService buildService;

    @Autowired
    private QuizQuestionPoolItemRepository itemRepository;

    @Autowired
    private QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    @Autowired
    private QuizQuestionPoolFigureDescriptionRepository figureDescriptionRepository;

    private long courseId;

    private Competency firstCompetency;

    private LectureUnit firstTextUnit;

    private LectureUnit slideDeckUnit;

    private final AtomicInteger questionCounter = new AtomicInteger();

    private final AtomicBoolean generationFails = new AtomicBoolean(false);

    private final AtomicInteger generationDelayMillis = new AtomicInteger();

    private final AtomicBoolean slideDeckReachedThePrompt = new AtomicBoolean(false);

    @BeforeEach
    void setupTestData() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);

        Course course = CourseFactory.generateMinimalCourse();
        course.setTitle("Hyperion Pool Test Course");
        course = courseRepository.save(course);
        courseId = course.getId();
        firstCompetency = competencyUtilService.createCompetency(course, "1");
        Competency secondCompetency = competencyUtilService.createCompetency(course, "2");
        Lecture lecture = lectureUtilService.createLecture(course);
        firstTextUnit = lectureUtilService.createTextUnit(lecture);
        AttachmentVideoUnit slideDeck = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture, 1, true);
        slideDeck.setName("Control structures slides");
        slideDeck = attachmentVideoUnitRepository.save(slideDeck);
        slideDeckUnit = slideDeck;
        LectureUnit secondTextUnit = lectureUtilService.createTextUnit(lecture);
        competencyUtilService.linkLectureUnitToCompetency(firstCompetency, firstTextUnit);
        competencyUtilService.linkLectureUnitToCompetency(firstCompetency, slideDeck);
        competencyUtilService.linkLectureUnitToCompetency(secondCompetency, secondTextUnit);

        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), course, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"), course, CourseRole.TEACHING_ASSISTANT);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "editor1"), course, CourseRole.EDITOR);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), course, CourseRole.INSTRUCTOR);

        questionCounter.set(0);
        generationFails.set(false);
        generationDelayMillis.set(0);
        slideDeckReachedThePrompt.set(false);
        mockModel();
        when(quizQuestionPoolModelService.isConfigured()).thenReturn(true);
        // each preset's client carries its model as default option, as the clients of LlmClientService do
        when(quizQuestionPoolModelService.generatorChatClient())
                .thenReturn(ChatClient.builder(azureOpenAiChatModel).defaultOptions(ChatOptions.builder().model(GENERATOR_MODEL)).build());
        when(quizQuestionPoolModelService.judgeChatClient()).thenReturn(ChatClient.builder(azureOpenAiChatModel).defaultOptions(ChatOptions.builder().model(JUDGE_MODEL)).build());
        when(quizQuestionPoolModelService.generatorModel()).thenReturn(GENERATOR_MODEL);
        when(quizQuestionPoolModelService.judgeModel()).thenReturn(JUDGE_MODEL);
        featureToggleService.enableFeature(Feature.SmartQuizzes);
    }

    @AfterEach
    void resetTestState() {
        reset(azureOpenAiChatModel);
        featureToggleService.disableFeature(Feature.SmartQuizzes);
    }

    /**
     * Answers generation prompts with the requested number of questions, the last of every batch titled so the filter rejects it, and
     * filter prompts with a verdict that rejects exactly those questions. Generation throws while {@link #generationFails} is set.
     */
    private void mockModel() {
        doAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String system = text(prompt, SystemMessage.class);
            String user = text(prompt, UserMessage.class);
            if (system.startsWith("You are a strict reviewer")) {
                return response(verdict(user.contains("Title: Reject") ? 1.0 : user.contains("Title: Flag") ? 0.2 : 0.0));
            }
            if (generationFails.get()) {
                throw new RuntimeException("model unavailable");
            }
            if (generationDelayMillis.get() > 0) {
                Thread.sleep(generationDelayMillis.get());
            }
            if (user.contains(SLIDE_DECK_PHRASE)) {
                slideDeckReachedThePrompt.set(true);
            }
            Matcher count = NUMBER_OF_QUESTIONS.matcher(user);
            Matcher type = QUESTION_TYPE.matcher(user);
            assertThat(count.find()).isTrue();
            assertThat(type.find()).isTrue();
            int number = Integer.parseInt(count.group(1));
            Map<Integer, Integer> correctCounts = new HashMap<>();
            Matcher correct = CORRECT_OPTIONS.matcher(user);
            while (correct.find()) {
                correctCounts.put(Integer.parseInt(correct.group(1)) - 1, Integer.parseInt(correct.group(2)));
            }
            StringBuilder questions = new StringBuilder();
            for (int index = 0; index < number; index++) {
                if (index > 0) {
                    questions.append(",");
                }
                int id = questionCounter.incrementAndGet();
                String prefix = index == number - 1 ? "Reject " : index == 0 ? "Flag " : "";
                questions.append(question(type.group(1), prefix + "Q" + id, correctCounts.getOrDefault(index, 1)));
            }
            return response("{ \"questions\": [" + questions + "] }");
        }).when(azureOpenAiChatModel).call(any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldBlockPoolAccessAndBuildsWhenSmartQuizzesAreDisabled() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String poolUrl = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";

        featureToggleService.disableFeature(Feature.SmartQuizzes);
        request.get(poolUrl + "/progress", HttpStatus.FORBIDDEN, QuizQuestionPoolProgressDTO.class);
        request.performMvcRequest(post(poolUrl + "/build")).andExpect(status().isForbidden());

        featureToggleService.enableFeature(Feature.SmartQuizzes);
        assertThat(request.get(poolUrl + "/progress", HttpStatus.OK, QuizQuestionPoolProgressDTO.class).total()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRefuseToBuildWithoutAConfiguredModel() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        when(quizQuestionPoolModelService.isConfigured()).thenReturn(false);

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isServiceUnavailable());

        QuizQuestionPoolProgressDTO progress = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/progress", HttpStatus.OK, QuizQuestionPoolProgressDTO.class);
        assertThat(progress.modelConfigured()).isFalse();
        assertThat(progress.total()).isZero();
        verify(azureOpenAiChatModel, never()).call(any(Prompt.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldBuildThePoolForInstructor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.started").value(true)).andExpect(jsonPath("$.enqueued").value(EXPECTED_ITEMS));
        awaitBuild();

        QuizQuestionPoolProgressDTO progress = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/progress", HttpStatus.OK, QuizQuestionPoolProgressDTO.class);
        assertThat(progress.modelConfigured()).isTrue();
        assertThat(progress.total()).isEqualTo(EXPECTED_ITEMS);
        assertThat(progress.judged()).isEqualTo(EXPECTED_ITEMS);
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(azureOpenAiChatModel, atLeastOnce()).call(prompts.capture());
        assertThat(prompts.getAllValues()).extracting(prompt -> prompt.getOptions().getModel()).containsOnly(GENERATOR_MODEL, JUDGE_MODEL);
        assertThat(progress.accepted()).isEqualTo(EXPECTED_ITEMS - EXPECTED_CELLS);
        assertThat(progress.rejected()).isEqualTo(EXPECTED_CELLS);
        assertThat(progress.toGenerate()).isZero();
        assertThat(progress.toJudge()).isZero();
        assertThat(progress.failed()).isZero();
        assertThat(questionCounter.get()).as("the rejected question of every cell is generated three times before it is kept").isEqualTo(EXPECTED_ITEMS + 2 * EXPECTED_CELLS);

        QuizQuestionPoolPageDTO firstPage = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        assertThat(firstPage.totalCount()).isEqualTo(EXPECTED_ITEMS);
        assertThat(firstPage.competencies()).hasSize(2);
        List<QuizQuestionPoolItemDTO> items = firstPage.items();
        assertThat(items).hasSize(EXPECTED_ITEMS);
        assertThat(items).allSatisfy(item -> {
            assertThat(item.state()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
            assertThat(item.question()).isNotNull();
            assertThat(item.question().options()).hasSize(4);
            assertThat(item.question().type()).isEqualTo(item.questionType());
            assertThat(item.decision()).isNotNull();
            assertThat(item.decision().verdicts()).hasSize(5);
            assertThat(item.competencyTitle()).isNotBlank();
            assertThat(item.lectureUnitId()).isNotNull();
            assertThat(item.lectureUnitName()).isNotBlank();
        });
        assertThat(items).filteredOn(item -> item.decision().accepted()).hasSize(EXPECTED_ITEMS - EXPECTED_CELLS);
        assertThat(items.stream().map(QuizQuestionPoolItemDTO::lectureUnitId).distinct()).hasSize(3);
        assertThat(slideDeckReachedThePrompt).isTrue();

        List<QuizQuestionPoolItemDTO> ofFirstCompetency = request
                .get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?competencyId=" + firstCompetency.getId(), HttpStatus.OK, QuizQuestionPoolPageDTO.class)
                .items();
        assertThat(ofFirstCompetency).hasSize(EXPECTED_ITEMS_OF_FIRST_COMPETENCY);
        assertThat(ofFirstCompetency).allMatch(item -> item.competencyId().equals(firstCompetency.getId()));
        assertThat(ofFirstCompetency.stream().map(QuizQuestionPoolItemDTO::lectureUnitId).distinct()).hasSize(2);

        QuizQuestionPoolPageDTO secondPage = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?page=1&size=10", HttpStatus.OK,
                QuizQuestionPoolPageDTO.class);
        assertThat(secondPage.totalCount()).isEqualTo(EXPECTED_ITEMS);
        assertThat(secondPage.items()).hasSize(10);
        assertThat(secondPage.items()).containsExactlyElementsOf(items.subList(10, 20));

        QuizQuestionPoolPageDTO flagged = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?flagged=true", HttpStatus.OK,
                QuizQuestionPoolPageDTO.class);
        assertThat(flagged.totalCount()).as("the first question of every cell has a factual-error severity of 0.2, which flags but passes the gate").isEqualTo(EXPECTED_CELLS);
        assertThat(flagged.items()).allSatisfy(item -> {
            assertThat(item.flagged()).isTrue();
            assertThat(item.decision().accepted()).isTrue();
            assertThat(item.decision().verdicts()).filteredOn(QuizQuestionFilterVerdictDTO::flagged).hasSize(1);
        });
        assertThat(items).filteredOn(item -> Boolean.TRUE.equals(item.flagged())).hasSize(EXPECTED_CELLS);

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.started").value(true)).andExpect(jsonPath("$.enqueued").value(0));
        awaitBuild();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldServeThePendingFlaggedQuestionsFirstAndStoreMissingFlags() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        awaitBuild();
        List<QuizQuestionPoolItemDTO> flagged = request
                .get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?flagged=true", HttpStatus.OK, QuizQuestionPoolPageDTO.class).items();
        assertThat(flagged).hasSize(EXPECTED_CELLS);
        for (QuizQuestionPoolItemDTO item : flagged.subList(0, EXPECTED_CELLS - 2)) {
            request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.id() + "/review",
                    new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.APPROVED), QuizQuestionPoolItemDTO.class, HttpStatus.OK);
        }
        QuizQuestionPoolItem unflagged = itemRepository.findByIdElseThrow(flagged.getLast().id());
        unflagged.setFlagged(null);
        itemRepository.save(unflagged);

        QuizQuestionPoolPageDTO firstPage = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?flagged=true&size=2", HttpStatus.OK,
                QuizQuestionPoolPageDTO.class);

        assertThat(firstPage.totalCount()).as("the item without a stored flag is flagged again on access").isEqualTo(EXPECTED_CELLS);
        assertThat(firstPage.pendingCount()).isEqualTo(2);
        assertThat(firstPage.items()).extracting(QuizQuestionPoolItemDTO::reviewState).containsOnly(QuizQuestionReviewState.PENDING);
        assertThat(itemRepository.findByIdElseThrow(unflagged.getId()).getFlagged()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRefillTheDeletedPlaceOfACellWithANewIndex() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        awaitBuild();
        QuizQuestionPoolItem first = itemRepository.findAll().stream().filter(item -> item.getCourse().getId() == courseId && item.getItemIndex() == 0).findFirst().orElseThrow();

        request.delete("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + first.getId(), HttpStatus.NO_CONTENT);
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.enqueued").value(1));
        awaitBuild();

        assertThat(poolService.getProgress(courseId).total()).isEqualTo(EXPECTED_ITEMS);
        assertThat(itemRepository.findAll()).filteredOn(item -> item.getCourse().getId() == courseId && item.getCompetencyId().equals(first.getCompetencyId())
                && item.getLectureUnitId().equals(first.getLectureUnitId()) && item.getQuestionType() == first.getQuestionType() && item.getDifficulty() == first.getDifficulty())
                .extracting(QuizQuestionPoolItem::getItemIndex).doesNotHaveDuplicates().doesNotContain(0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldReviveItemsAfterTransientGenerationFailures() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        generationFails.set(true);

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        awaitBuild();

        // A generator that fails every call stops the build after a few calls instead of using up the attempts of every item: the items it tried failed, the others still wait.
        QuizQuestionPoolProgressDTO failed = poolService.getProgress(courseId);
        assertThat(failed.failed()).isPositive().isLessThan(EXPECTED_ITEMS);
        assertThat(failed.toGenerate()).isPositive();
        assertThat(failed.judged()).isZero();
        assertThat(failed.lastBuild()).isNotNull();
        assertThat(failed.lastBuild().failure()).isNotNull();

        generationFails.set(false);
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.enqueued").value(0));
        awaitBuild();

        QuizQuestionPoolProgressDTO recovered = poolService.getProgress(courseId);
        assertThat(recovered.failed()).isZero();
        assertThat(recovered.judged()).isEqualTo(EXPECTED_ITEMS);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldReturnBadRequestWhenCourseHasNoCompetencies() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        Course empty = CourseFactory.generateMinimalCourse();
        empty.setTitle("Hyperion Pool Empty Course");
        empty = courseRepository.save(empty);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), empty, CourseRole.INSTRUCTOR);

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", empty.getId())).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRecordTheBuildAndListTheLectureUnits() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        awaitBuild();

        QuizQuestionPoolProgressDTO progress = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/progress", HttpStatus.OK, QuizQuestionPoolProgressDTO.class);
        assertThat(progress.lastBuild()).isNotNull();
        assertThat(progress.lastBuild().trigger()).isEqualTo(QuizQuestionPoolBuildTrigger.MANUAL);
        assertThat(progress.lastBuild().finishedAt()).isNotNull();
        assertThat(progress.lastBuild().enqueued()).isEqualTo(EXPECTED_ITEMS);
        assertThat(progress.lastBuild().generated()).as("every cell's rejected question is generated three times").isEqualTo(EXPECTED_ITEMS + 2 * EXPECTED_CELLS);
        assertThat(progress.lastBuild().judged()).isEqualTo(EXPECTED_ITEMS);
        assertThat(progress.lastBuild().accepted()).isEqualTo(EXPECTED_ITEMS - EXPECTED_CELLS);
        assertThat(progress.lastBuild().rejected()).isEqualTo(EXPECTED_CELLS);
        assertThat(progress.lastBuild().failed()).isZero();
        assertThat(progress.lastBuild().failure()).isNull();

        List<QuizQuestionPoolLectureUnitDTO> units = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units", HttpStatus.OK,
                QuizQuestionPoolLectureUnitDTO.class);
        assertThat(units).hasSize(3);
        assertThat(units).filteredOn(unit -> unit.competencyId().equals(firstCompetency.getId())).hasSize(2);
        assertThat(units).allSatisfy(unit -> {
            assertThat(unit.questionCount()).isEqualTo(EXPECTED_ITEMS / 3);
            assertThat(unit.approvedCount()).isZero();
            assertThat(unit.excluded()).isFalse();
            assertThat(unit.materialChanged()).isFalse();
            assertThat(unit.lastBuiltAt()).isNotNull();
            assertThat(unit.lectureUnitName()).isNotBlank();
            assertThat(unit.lectureTitle()).isNotBlank();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldReplaceUnreviewedAndFlagApprovedQuestionsWhenMaterialChanges() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        awaitBuild();
        List<QuizQuestionPoolItemDTO> before = questionsOfUnit(firstTextUnit.getId());
        assertThat(before).hasSize(EXPECTED_ITEMS / 3);
        QuizQuestionPoolItemDTO approved = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + before.getFirst().id() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.APPROVED), QuizQuestionPoolItemDTO.class, HttpStatus.OK);

        TextUnit changed = textUnitRepository.findByIdElseThrow(firstTextUnit.getId());
        changed.setContent("Loops repeat a block of statements while a condition holds.");
        textUnitRepository.save(changed);
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.enqueued").value(EXPECTED_ITEMS / 3));
        awaitBuild();

        List<QuizQuestionPoolItemDTO> after = questionsOfUnit(firstTextUnit.getId());
        assertThat(after).hasSize(EXPECTED_ITEMS / 3 + 1);
        assertThat(after).filteredOn(QuizQuestionPoolItemDTO::materialChanged).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(approved.id());
            assertThat(item.reviewState()).isEqualTo(QuizQuestionReviewState.APPROVED);
        });
        assertThat(after).filteredOn(item -> !item.materialChanged()).allMatch(item -> before.stream().noneMatch(old -> old.id().equals(item.id())));
        List<QuizQuestionPoolLectureUnitDTO> units = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units", HttpStatus.OK,
                QuizQuestionPoolLectureUnitDTO.class);
        assertThat(units).filteredOn(unit -> unit.lectureUnitId().equals(firstTextUnit.getId())).singleElement().satisfies(unit -> {
            assertThat(unit.materialChanged()).isTrue();
            assertThat(unit.approvedCount()).isEqualTo(1);
            assertThat(unit.questionCount()).isEqualTo(EXPECTED_ITEMS / 3 + 1);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldExcludeAndIncludeALectureUnitForInstructor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        awaitBuild();

        QuizQuestionPoolLectureUnitRelevanceDTO excluded = request.putWithResponseBody(
                "/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units/" + slideDeckUnit.getId() + "/relevance",
                new QuizQuestionPoolLectureUnitRelevanceDTO(true), QuizQuestionPoolLectureUnitRelevanceDTO.class, HttpStatus.OK);
        assertThat(excluded.excluded()).isTrue();
        assertThat(questionsOfUnit(slideDeckUnit.getId())).isEmpty();
        assertThat(request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units", HttpStatus.OK, QuizQuestionPoolLectureUnitDTO.class))
                .filteredOn(unit -> unit.lectureUnitId().equals(slideDeckUnit.getId())).singleElement().satisfies(unit -> assertThat(unit.excluded()).isTrue());
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class))
                .isEqualTo(new QuizQuestionPoolPlanDTO(EXPECTED_ITEMS - EXPECTED_ITEMS / 3, 0));

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.enqueued").value(0));
        awaitBuild();
        assertThat(questionsOfUnit(slideDeckUnit.getId())).isEmpty();

        request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units/" + slideDeckUnit.getId() + "/relevance",
                new QuizQuestionPoolLectureUnitRelevanceDTO(false), QuizQuestionPoolLectureUnitRelevanceDTO.class, HttpStatus.OK);
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class))
                .isEqualTo(new QuizQuestionPoolPlanDTO(EXPECTED_ITEMS, EXPECTED_ITEMS / 3));
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.enqueued").value(EXPECTED_ITEMS / 3));
        awaitBuild();
        assertThat(questionsOfUnit(slideDeckUnit.getId())).hasSize(EXPECTED_ITEMS / 3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRejectRelevanceOfAUnitOutsideTheCourse() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        Course other = CourseFactory.generateMinimalCourse();
        other.setTitle("Hyperion Pool Other Course");
        other = courseRepository.save(other);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), other, CourseRole.INSTRUCTOR);

        request.put("/api/hyperion/courses/" + other.getId() + "/quiz-question-pool/lecture-units/" + firstTextUnit.getId() + "/relevance",
                new QuizQuestionPoolLectureUnitRelevanceDTO(true), HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnForbiddenForEditorOnRelevance() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units/" + firstTextUnit.getId() + "/relevance",
                new QuizQuestionPoolLectureUnitRelevanceDTO(true), HttpStatus.FORBIDDEN);
        assertThat(request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units", HttpStatus.OK, QuizQuestionPoolLectureUnitDTO.class)).hasSize(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRejectASecondBuildWhileTheLeaseIsHeld() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String leaseToken = buildService.tryStart(courseId);
        assertThat(leaseToken).isNotNull();
        try {
            request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isConflict());
            assertThat(poolService.getProgress(courseId).running()).isTrue();
        }
        finally {
            buildService.release(courseId, leaseToken);
        }
        assertThat(poolService.getProgress(courseId).running()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldEnqueueNothingWhenNoLectureUnitIsLinked() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        Course unlinked = CourseFactory.generateMinimalCourse();
        unlinked.setTitle("Hyperion Pool Unlinked Course");
        unlinked = courseRepository.save(unlinked);
        competencyUtilService.createCompetency(unlinked, "3");
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), unlinked, CourseRole.INSTRUCTOR);

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", unlinked.getId())).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.started").value(true)).andExpect(jsonPath("$.enqueued").value(0));
        long unlinkedId = unlinked.getId();
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(200)).until(() -> !poolService.getProgress(unlinkedId).running());

        assertThat(poolService.getProgress(unlinkedId).total()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnBuild() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnForbiddenForEditorOnBuild() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldPlanThePoolWithoutCreatingItemsAndCountWhatTheNextBuildAdds() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        QuizQuestionPoolPlanDTO before = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class);
        assertThat(before).isEqualTo(new QuizQuestionPoolPlanDTO(EXPECTED_ITEMS, EXPECTED_ITEMS));
        assertThat(poolService.getProgress(courseId).total()).isZero();

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        awaitBuild();

        QuizQuestionPoolPlanDTO after = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class);
        assertThat(after).isEqualTo(new QuizQuestionPoolPlanDTO(EXPECTED_ITEMS, 0));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnProgressAndQuestionsForEditor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        QuizQuestionPoolProgressDTO progress = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/progress", HttpStatus.OK, QuizQuestionPoolProgressDTO.class);
        assertThat(progress.total()).isZero();
        assertThat(progress.running()).isFalse();
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).items()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnForbiddenForStudentOnProgress() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "student1");

        request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/progress", HttpStatus.FORBIDDEN, QuizQuestionPoolProgressDTO.class);
        request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.FORBIDDEN, QuizQuestionPoolPageDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldStoreTheAnalysisOfALectureUnitOnlyOnTheMaterialItWasMadeFrom() {
        QuizQuestionPoolLectureUnit poolUnit = new QuizQuestionPoolLectureUnit();
        poolUnit.setCourse(courseRepository.findByIdElseThrow(courseId));
        poolUnit.setLectureUnitId(firstTextUnit.getId());
        poolUnit.setFingerprint("text:current");
        lectureUnitRepository.save(poolUnit);
        long unitId = firstTextUnit.getId();
        QuizQuestionPoolScreening screening = new QuizQuestionPoolScreening(List.of(new Range("l1", "l1", Category.TITLE, "The title.")));
        ZonedDateTime now = ZonedDateTime.now();

        // a build that read the material before it changed stores nothing on the record of the current material
        assertThat(lectureUnitRepository.updateScreening(courseId, unitId, "text:earlier", screening, now)).isZero();
        assertThat(lectureUnitRepository.updateTestablePages(courseId, unitId, "text:earlier", List.of(1), now)).isZero();
        QuizQuestionPoolLectureUnit untouched = lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, unitId).orElseThrow();
        assertThat(untouched.getScreening()).isNull();
        assertThat(untouched.getTestablePages()).isNull();

        assertThat(lectureUnitRepository.updateScreening(courseId, unitId, "text:current", screening, now)).isEqualTo(1);
        assertThat(lectureUnitRepository.updateTestablePages(courseId, unitId, "text:current", List.of(1), now)).isEqualTo(1);
        QuizQuestionPoolLectureUnit stored = lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, unitId).orElseThrow();
        assertThat(stored.getScreening()).isEqualTo(screening);
        assertThat(stored.getTestablePages()).containsExactly(1);

        // the material changes: the record takes the new fingerprint and loses the analysis of the earlier material in one statement
        assertThat(lectureUnitRepository.replaceMaterial(courseId, unitId, "text:changed", now)).isEqualTo(1);
        QuizQuestionPoolLectureUnit cleared = lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, unitId).orElseThrow();
        assertThat(cleared.getScreening()).isNull();
        assertThat(cleared.getTestablePages()).isNull();
        assertThat(cleared.getFingerprint()).isEqualTo("text:changed");
        assertThat(lectureUnitRepository.updateScreening(courseId, unitId, "text:current", screening, now)).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldKeepTheFigureDescriptionsOfALectureUnitOnlyForTheMaterialItsRecordNames() {
        Course course = courseRepository.findByIdElseThrow(courseId);
        long unitId = slideDeckUnit.getId();
        QuizQuestionPoolLectureUnit poolUnit = new QuizQuestionPoolLectureUnit();
        poolUnit.setCourse(course);
        poolUnit.setLectureUnitId(unitId);
        poolUnit.setFingerprint("video:current");
        lectureUnitRepository.save(poolUnit);
        figureDescriptionRepository.save(new QuizQuestionPoolFigureDescription(course, unitId, "video:current", 1, List.of("A loop runs three times.")));
        figureDescriptionRepository.save(new QuizQuestionPoolFigureDescription(course, unitId, "video:current", 2, List.of()));
        // a page that a build which read the material before it changed described after the change
        figureDescriptionRepository.save(new QuizQuestionPoolFigureDescription(course, unitId, "video:earlier", 1, List.of("An old figure.")));

        // a build reads back only the pages of the material it read
        assertThat(figureDescriptionRepository.findAllByMaterial(courseId, unitId, "video:current"))
                .extracting(QuizQuestionPoolFigureDescription::getPageNumber, QuizQuestionPoolFigureDescription::getSentences)
                .containsExactlyInAnyOrder(tuple(1, List.of("A loop runs three times.")), tuple(2, List.of()));

        // only the pages of other material than the one the record names are deleted
        assertThat(figureDescriptionRepository.deleteAllOfOtherMaterial(courseId, unitId)).isOne();
        assertThat(figureDescriptionRepository.findAllByMaterial(courseId, unitId, "video:earlier")).isEmpty();
        assertThat(figureDescriptionRepository.findAllByMaterial(courseId, unitId, "video:current")).hasSize(2);

        // the material changes, and then the pages of the earlier material go as well
        lectureUnitRepository.replaceMaterial(courseId, unitId, "video:changed", ZonedDateTime.now());
        assertThat(figureDescriptionRepository.deleteAllOfOtherMaterial(courseId, unitId)).isEqualTo(2);
        assertThat(figureDescriptionRepository.findAllByMaterial(courseId, unitId, "video:current")).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldClaimAnItemOnlyWithItsCurrentVersion() {
        QuizQuestionPoolItem item = savePendingItem(courseId);
        ZonedDateTime now = ZonedDateTime.now();

        assertThat(itemRepository.claim(item.getId(), QuizQuestionPoolItemState.PENDING, QuizQuestionPoolItemState.GENERATING, now, item.getVersion() + 1)).isZero();
        assertThat(itemRepository.claim(item.getId(), QuizQuestionPoolItemState.PENDING, QuizQuestionPoolItemState.GENERATING, now, item.getVersion())).isEqualTo(1);

        QuizQuestionPoolItem claimed = itemRepository.findByIdElseThrow(item.getId());
        assertThat(claimed.getState()).isEqualTo(QuizQuestionPoolItemState.GENERATING);
        assertThat(claimed.getVersion()).isEqualTo(item.getVersion() + 1);
        assertThat(claimed.getClaimedAt()).isNotNull();
        assertThat(itemRepository.claim(item.getId(), QuizQuestionPoolItemState.PENDING, QuizQuestionPoolItemState.GENERATING, now, item.getVersion())).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldReadAndUpdateSettingsForInstructor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        HyperionCourseSettingsDTO defaults = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(defaults).isEqualTo(new HyperionCourseSettingsDTO(false, 12, false, 12, 1, 4, 20, 50, 30, false, false, false));

        HyperionCourseSettingsDTO updated = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 30, true, 10, 1, 4, 25, 50, 25, null, null, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(updated).isEqualTo(new HyperionCourseSettingsDTO(true, 30, true, 10, 1, 4, 25, 50, 25, false, false, false));

        HyperionCourseSettingsDTO reloaded = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(reloaded).isEqualTo(updated);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldSetStudentAccessAndOvernightGenerationIndependentlyOfPoolSettings() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        QuizQuestionPoolToggleDTO enabled = new QuizQuestionPoolToggleDTO(true);
        request.put(pool + "/student-practice", enabled, HttpStatus.NO_CONTENT);
        assertThat(request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class).poolGenerationEnabled()).isFalse();
        request.put(pool + "/overnight-generation", enabled, HttpStatus.NO_CONTENT);

        // A form opened before the changes saves its generation parameters. Its student access field must be ignored.
        HyperionCourseSettingsDTO form = new HyperionCourseSettingsDTO(null, 30, true, 10, 1, 4, 25, 50, 25, false, false, false);
        HyperionCourseSettingsDTO stored = request.putWithResponseBody(pool + "/settings", form, HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(stored).isEqualTo(new HyperionCourseSettingsDTO(true, 30, true, 10, 1, 4, 25, 50, 25, false, false, true));

        request.put(pool + "/student-practice", new QuizQuestionPoolToggleDTO(false), HttpStatus.NO_CONTENT);
        assertThat(request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class))
                .isEqualTo(new HyperionCourseSettingsDTO(true, 30, true, 10, 1, 4, 25, 50, 25, false, false, false));
        request.put(pool + "/overnight-generation", new QuizQuestionPoolToggleDTO(false), HttpStatus.NO_CONTENT);
        assertThat(request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class))
                .isEqualTo(new HyperionCourseSettingsDTO(false, 30, true, 10, 1, 4, 25, 50, 25, false, false, false));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRequireAnExplicitSwitchValue() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        request.put(pool + "/student-practice", Map.of(), HttpStatus.BAD_REQUEST);
        request.put(pool + "/overnight-generation", Map.of(), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRejectSettingsOutsideTheAllowedRange() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/hyperion/courses/{courseId}/quiz-question-pool/settings", courseId)
                .contentType(MediaType.APPLICATION_JSON).content(
                        "{ \"poolGenerationEnabled\": true, \"singleChoiceQuestionsPerLectureUnit\": 0, \"multipleChoiceEnabled\": false, \"multipleChoiceQuestionsPerLectureUnit\": 12, "
                                + "\"multipleChoiceMinCorrectOptions\": 1, \"multipleChoiceMaxCorrectOptions\": 4, "
                                + "\"easyPercent\": 20, \"mediumPercent\": 50, \"hardPercent\": 30 }"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRejectACorrectOptionRangeThatIsOutOfOrder() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", new HyperionCourseSettingsDTO(true, 12, true, 12, 3, 2, 20, 50, 30, null, null, null),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldCancelARunningBuildAndDropThePendingItems() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        generationDelayMillis.set(1500);

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted());
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build/cancel", courseId)).andExpect(status().isAccepted());
        awaitBuild();

        QuizQuestionPoolProgressDTO progress = poolService.getProgress(courseId);
        assertThat(progress.running()).isFalse();
        assertThat(progress.toGenerate()).isZero();
        assertThat(progress.total()).isLessThan(EXPECTED_ITEMS);
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build/cancel", courseId)).andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnCancel() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build/cancel", courseId)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRejectADifficultyMixThatDoesNotAddUpToOneHundredPercent() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", new HyperionCourseSettingsDTO(true, 12, false, 12, 1, 4, 30, 50, 30, null, null, null),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnForbiddenForEditorOnSettings() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", HttpStatus.FORBIDDEN, HyperionCourseSettingsDTO.class);
        QuizQuestionPoolToggleDTO enabled = new QuizQuestionPoolToggleDTO(true);
        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/student-practice", enabled, HttpStatus.FORBIDDEN);
        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/overnight-generation", enabled, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRecordReviewDecisionsForEditor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveJudgedItem(courseId);

        QuizQuestionPoolItemDTO approved = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.getId() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.APPROVED), QuizQuestionPoolItemDTO.class, HttpStatus.OK);
        assertThat(approved.reviewState()).isEqualTo(QuizQuestionReviewState.APPROVED);
        assertThat(approved.competencyTitle()).isNotBlank();

        QuizQuestionPoolItemDTO excluded = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.getId() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.EXCLUDED), QuizQuestionPoolItemDTO.class, HttpStatus.OK);
        assertThat(excluded.reviewState()).isEqualTo(QuizQuestionReviewState.EXCLUDED);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.EXCLUDED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldDrawApprovedQuestionsForEditorAndRotateThroughThePool() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem first = saveApprovedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 1);
        QuizQuestionPoolItem second = saveApprovedItem(QuizQuestionGenerationType.MULTIPLE_CHOICE, 1);
        QuizQuestionPoolItem third = saveApprovedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 2);
        savePendingItem(courseId);
        QuizQuestionPoolSelectionRequestDTO requestBody = new QuizQuestionPoolSelectionRequestDTO(List.of(firstCompetency.getId()), null, 2, null, null);

        QuizQuestionPoolSelectionDTO firstDraw = request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select", requestBody,
                QuizQuestionPoolSelectionDTO.class, HttpStatus.OK);

        assertThat(firstDraw.requested()).isEqualTo(2);
        assertThat(firstDraw.questions()).extracting(QuizQuestionPoolItemDTO::id).containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(firstDraw.questions()).allSatisfy(question -> {
            assertThat(question.question()).isNotNull();
            assertThat(question.competencyTitle()).isNotBlank();
            assertThat(question.lectureUnitName()).isNotBlank();
        });
        assertThat(itemRepository.findByIdElseThrow(first.getId()).getSelectionCount()).isEqualTo(1);
        assertThat(itemRepository.findByIdElseThrow(third.getId()).getSelectionCount()).isZero();

        QuizQuestionPoolSelectionDTO secondDraw = request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select", requestBody,
                QuizQuestionPoolSelectionDTO.class, HttpStatus.OK);

        assertThat(secondDraw.questions()).extracting(QuizQuestionPoolItemDTO::id).contains(third.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldCountTheQuestionsADrawMayTakePerCell() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        saveApprovedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 1);
        saveApprovedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 2);
        saveApprovedItem(QuizQuestionGenerationType.MULTIPLE_CHOICE, 3);
        QuizQuestionPoolItem changed = saveApprovedItem(QuizQuestionGenerationType.MULTIPLE_CHOICE, 4);
        changed.setMaterialChanged(true);
        itemRepository.save(changed);
        savePendingItem(courseId);

        List<QuizQuestionPoolSelectionCandidateDTO> candidates = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/selection-candidates", HttpStatus.OK,
                QuizQuestionPoolSelectionCandidateDTO.class);

        assertThat(candidates).containsExactlyInAnyOrder(
                new QuizQuestionPoolSelectionCandidateDTO(firstCompetency.getId(), firstTextUnit.getId(), QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM,
                        2),
                new QuizQuestionPoolSelectionCandidateDTO(firstCompetency.getId(), firstTextUnit.getId(), QuizQuestionGenerationType.MULTIPLE_CHOICE, QuizQuestionDifficulty.MEDIUM,
                        1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnSelectionCandidates() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/selection-candidates", HttpStatus.FORBIDDEN, QuizQuestionPoolSelectionCandidateDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldDrawUnreviewedQuestionsOnlyWhenTheFilterAcceptedThemWithoutAFlag() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem approved = saveApprovedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 1);
        QuizQuestionPoolItem unreviewed = saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 2, QuizQuestionReviewState.PENDING, true, false);
        QuizQuestionPoolItem approvedDespiteRejection = saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 3, QuizQuestionReviewState.APPROVED, false, false);
        saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 4, QuizQuestionReviewState.PENDING, true, true);
        saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 5, QuizQuestionReviewState.PENDING, false, false);
        saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 6, QuizQuestionReviewState.EXCLUDED, true, false);

        List<QuizQuestionPoolSelectionCandidateDTO> candidates = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/selection-candidates", HttpStatus.OK,
                QuizQuestionPoolSelectionCandidateDTO.class);
        QuizQuestionPoolSelectionDTO draw = request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select",
                new QuizQuestionPoolSelectionRequestDTO(List.of(firstCompetency.getId()), null, 10, null, null), QuizQuestionPoolSelectionDTO.class, HttpStatus.OK);

        assertThat(candidates).containsExactly(new QuizQuestionPoolSelectionCandidateDTO(firstCompetency.getId(), firstTextUnit.getId(), QuizQuestionGenerationType.SINGLE_CHOICE,
                QuizQuestionDifficulty.MEDIUM, 3));
        assertThat(draw.questions()).extracting(QuizQuestionPoolItemDTO::id).containsExactlyInAnyOrder(approved.getId(), unreviewed.getId(), approvedDespiteRejection.getId());
    }

    @Test
    void shouldKeepAnExclusionMadeWhileADrawIsRecorded() {
        QuizQuestionPoolItem item = saveApprovedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 1);
        QuizQuestionPoolItem drawn = itemRepository.findByIdElseThrow(item.getId());
        itemRepository.updateReviewState(item.getId(), QuizQuestionReviewState.EXCLUDED, ZonedDateTime.now());

        itemRepository.recordSelection(List.of(drawn.getId()), ZonedDateTime.now());

        QuizQuestionPoolItem stored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(stored.getReviewState()).isEqualTo(QuizQuestionReviewState.EXCLUDED);
        assertThat(stored.getSelectionCount()).isEqualTo(1);
        assertThat(stored.getLastSelectedAt()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldNameCompetenciesWithoutEligibleQuestionsOnDraw() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        savePendingItem(courseId);

        QuizQuestionPoolSelectionDTO draw = request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select",
                new QuizQuestionPoolSelectionRequestDTO(List.of(firstCompetency.getId()), null, 5, null, null), QuizQuestionPoolSelectionDTO.class, HttpStatus.OK);

        assertThat(draw.questions()).isNullOrEmpty();
        assertThat(draw.competencyIdsWithoutQuestions()).containsExactly(firstCompetency.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRejectADrawWithoutCompetenciesOrCount() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select", new QuizQuestionPoolSelectionRequestDTO(List.of(), null, 5, null, null),
                QuizQuestionPoolSelectionDTO.class, HttpStatus.BAD_REQUEST);
        request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select",
                new QuizQuestionPoolSelectionRequestDTO(List.of(firstCompetency.getId()), null, 0, null, null), QuizQuestionPoolSelectionDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnDraw() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select",
                new QuizQuestionPoolSelectionRequestDTO(List.of(firstCompetency.getId()), null, 5, null, null), QuizQuestionPoolSelectionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldNotReviewAQuestionOfAnotherCourse() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveJudgedItem(courseId);
        Course other = CourseFactory.generateMinimalCourse();
        other.setTitle("Hyperion Pool Other Course");
        other = courseRepository.save(other);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "editor1"), other, CourseRole.EDITOR);

        request.putWithResponseBody("/api/hyperion/courses/" + other.getId() + "/quiz-question-pool/questions/" + item.getId() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.APPROVED), QuizQuestionPoolItemDTO.class, HttpStatus.NOT_FOUND);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRejectAReviewOfAQuestionThatIsNotJudgedYet() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = savePendingItem(courseId);

        request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.getId() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.APPROVED), QuizQuestionPoolItemDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldDeleteASingleQuestionForInstructor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        QuizQuestionPoolItem item = saveJudgedItem(courseId);

        request.delete("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.getId(), HttpStatus.NO_CONTENT);

        assertThat(itemRepository.findById(item.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldNotDeleteAQuestionOfAnotherCourse() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        QuizQuestionPoolItem item = saveJudgedItem(courseId);
        Course other = CourseFactory.generateMinimalCourse();
        other.setTitle("Hyperion Pool Other Course");
        other = courseRepository.save(other);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), other, CourseRole.INSTRUCTOR);

        request.delete("/api/hyperion/courses/" + other.getId() + "/quiz-question-pool/questions/" + item.getId(), HttpStatus.NOT_FOUND);

        assertThat(itemRepository.findById(item.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldDeleteTheQuestionsOfOneCompetencyAndThenTheWholePool() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        saveJudgedItem(courseId);
        savePendingItem(courseId, firstCompetency.getId(), 1);
        QuizQuestionPoolItem ofOtherCompetency = savePendingItem(courseId, firstCompetency.getId() + 1, 0);

        LinkedMultiValueMap<String, String> ofFirst = new LinkedMultiValueMap<>();
        ofFirst.add("competencyId", String.valueOf(firstCompetency.getId()));
        QuizQuestionPoolDeletionDTO deleted = request.delete("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", ofFirst, null,
                QuizQuestionPoolDeletionDTO.class, HttpStatus.OK);
        assertThat(deleted.deleted()).isEqualTo(2);
        assertThat(itemRepository.findById(ofOtherCompetency.getId())).isPresent();

        QuizQuestionPoolDeletionDTO rest = request.delete("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", new LinkedMultiValueMap<>(), null,
                QuizQuestionPoolDeletionDTO.class, HttpStatus.OK);
        assertThat(rest.deleted()).isEqualTo(1);
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).totalCount()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnForbiddenForEditorOnDelete() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveJudgedItem(courseId);

        request.delete("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.getId(), HttpStatus.FORBIDDEN);
        request.delete("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.FORBIDDEN);
        assertThat(itemRepository.findById(item.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnReview() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        QuizQuestionPoolItem item = saveJudgedItem(courseId);

        request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.getId() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.APPROVED), QuizQuestionPoolItemDTO.class, HttpStatus.FORBIDDEN);
    }

    private QuizQuestionPoolItem saveJudgedItem(long ownerCourseId) {
        QuizQuestionPoolItem item = savePendingItem(ownerCourseId);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        return itemRepository.save(item);
    }

    private QuizQuestionPoolItem savePendingItem(long ownerCourseId) {
        return savePendingItem(ownerCourseId, firstCompetency.getId(), 0);
    }

    private QuizQuestionPoolItem savePendingItem(long ownerCourseId, long competencyId, int itemIndex) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setCourse(courseRepository.findByIdElseThrow(ownerCourseId));
        item.setCompetencyId(competencyId);
        item.setLectureUnitId(firstTextUnit.getId());
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(QuizQuestionGenerationType.SINGLE_CHOICE);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setItemIndex(itemIndex);
        return itemRepository.save(item);
    }

    private QuizQuestionPoolItem saveApprovedItem(QuizQuestionGenerationType type, int index) {
        return saveJudgedItem(type, index, QuizQuestionReviewState.APPROVED, true, false);
    }

    private QuizQuestionPoolItem saveJudgedItem(QuizQuestionGenerationType type, int index, QuizQuestionReviewState reviewState, boolean accepted, boolean flagged) {
        QuizQuestionPoolItem item = savePendingItem(courseId);
        item.setQuestionType(type);
        item.setItemIndex(index);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setReviewState(reviewState);
        item.setAccepted(accepted);
        item.setFlagged(flagged);
        item.setQuestion(new GeneratedQuizQuestionDTO(type, "Question " + index, "What about " + index + "?",
                List.of(new GeneratedQuizAnswerOptionDTO("A", true, null, null), new GeneratedQuizAnswerOptionDTO("B", false, null, null)), null, "Because."));
        return itemRepository.save(item);
    }

    private List<QuizQuestionPoolItemDTO> questionsOfUnit(Long lectureUnitId) throws Exception {
        QuizQuestionPoolPageDTO page = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?size=" + HyperionQuizQuestionPoolService.MAX_PAGE_SIZE,
                HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        return page.items() == null ? List.of() : page.items().stream().filter(item -> item.lectureUnitId().equals(lectureUnitId)).toList();
    }

    private void awaitBuild() {
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(200)).until(() -> !poolService.getProgress(courseId).running());
    }

    private static String text(Prompt prompt, Class<? extends Message> type) {
        return prompt.getInstructions().stream().filter(type::isInstance).map(Message::getText).findFirst().orElse("");
    }

    private static ChatResponse response(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }

    /** A question whose first {@code correctCount} options are correct. */
    private static String question(String type, String title, int correctCount) {
        return """
                { "type": "%s", "title": "%s", "questionText": "Which statement about %s holds?",
                  "options": [ { "text": "First claim", "correct": %s }, { "text": "Second claim", "correct": %s },
                               { "text": "Third claim", "correct": %s }, { "text": "Fourth claim", "correct": %s } ],
                  "explanation": "Because the marked claims follow from the material." }
                """.formatted(type, title, title, correctCount >= 1, correctCount >= 2, correctCount >= 3, correctCount >= 4);
    }

    private static String verdict(double factualError) {
        return """
                { "rationale": "checked", "modes": [
                  { "mode": "FACTUAL_ERROR", "severity": %s, "triggered": false, "justification": "a" },
                  { "mode": "AMBIGUOUS_CORRECT_ANSWER", "severity": 0.0, "triggered": false, "justification": "b" },
                  { "mode": "OFF_TOPIC", "severity": 0.0, "triggered": false, "justification": "c" },
                  { "mode": "NEAR_DUPLICATE", "severity": 0.9, "triggered": false, "justification": "d" },
                  { "mode": "ILL_FORMED_DISTRACTORS", "severity": 0.0, "triggered": false, "justification": "e" } ] }
                """.formatted(factualError);
    }
}
