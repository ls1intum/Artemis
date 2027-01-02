package de.tum.cit.aet.artemis.hyperion.web;

import static de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType.MULTIPLE_CHOICE;
import static de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType.SINGLE_CHOICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.commons.io.FileUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MimeTypeUtils;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseFactory;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionFailureMode;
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
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterDecisionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterVerdictDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolDeletionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolEditDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolEditOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemRowDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitRelevanceDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPendingUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolProgressDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolQuestionSectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolRevertDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolReviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolReviewedDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSetupMaterialDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolStudentPracticeDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolTestedLinesDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolToggleDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolUnlinkedUnitDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolFigureDescriptionRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionCourseSettingsService;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionChecks;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolScheduleService;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolService;
import de.tum.cit.aet.artemis.hyperion.service.QuizQuestionPoolModelTestSupport;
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
     * The single-choice questions per 10 slides the test course plans with, multiple-choice questions being off. A text unit has one paragraph,
     * which counts as its one slide, and gets one call of ten questions; the deck has between 101 and 200 slides with text and gets two calls of
     * ten, rounded up from its slides times this number divided by 10.
     */
    private static final int QUESTIONS_PER_TEN_SLIDES = 1;

    /** The questions of each text unit: one generation call. */
    private static final int TEXT_UNIT_ITEMS = 10;

    /** The questions of the slide deck: two generation calls, one per page range. */
    private static final int SLIDE_DECK_ITEMS = 20;

    /**
     * The first competency has a text unit and a slide-deck unit, the second a text unit, and every unit's questions are split 20/50/30 over
     * the difficulties.
     */
    private static final int EXPECTED_ITEMS = 2 * TEXT_UNIT_ITEMS + SLIDE_DECK_ITEMS;

    /**
     * The mocked generator writes the first question of every call so that the filter repairs it and the last one so that the filter rejects it. A text unit is
     * one section: its ten questions go out in one call, whose rejected question leaves the section one short, so it is generated twice more
     * on its own and then kept rejected. The slide deck has enough lines for two sections of ten questions, and each section's rejected
     * question is generated twice more as well.
     */
    private static final int EXPECTED_REJECTED = 4;

    /** The first question of each of the four calls of ten questions. */
    private static final int EXPECTED_REPAIRED = 4;

    /** Every kept rejected question is generated three times. */
    private static final int EXPECTED_GENERATED = EXPECTED_ITEMS + 2 * EXPECTED_REJECTED;

    private static final int EXPECTED_ITEMS_OF_FIRST_COMPETENCY = TEXT_UNIT_ITEMS + SLIDE_DECK_ITEMS;

    /** The rejected questions of the first competency: one of its text unit and one of each of the two sections of its slide deck. */
    private static final int REJECTED_OF_FIRST_COMPETENCY = 3;

    /** The rejected questions of the slide deck, one per section. */
    private static final int REJECTED_OF_SLIDE_DECK = 2;

    /** A phrase on the first slide of the test deck, which must reach the generation prompt through the PDF text extraction. */
    private static final String SLIDE_DECK_PHRASE = "Control Structures";

    private static final Pattern NUMBER_OF_QUESTIONS = Pattern.compile("Number of Questions: (\\d+)");

    private static final Pattern QUESTION_TYPE = Pattern.compile("Question Types: ([a-z-]+)");

    private static final Pattern CORRECT_OPTIONS = Pattern.compile("question (\\d+): exactly (\\d+)");

    /** A question of a filter prompt: its position and its title. */
    private static final Pattern FILTERED_QUESTION = Pattern.compile("### Q(\\d+): .*\\n\\n\\*\\*Title:\\*\\* (.*)");

    /** The letters of the options a question of a filter prompt marks correct, as the filter's solution names them. */
    private static final Pattern KEYED_CORRECT = Pattern.compile("\\*\\*Keyed correct:\\*\\* (.*)");

    /** The first line of the page range a generation prompt asks for, when it is a slide line such as {@code p14.1}. */
    private static final Pattern FIRST_SLIDE_LINE_OF_RANGE = Pattern.compile("\\(lines \\[(p\\d+\\.\\d+)\\] to \\[");

    /** The lecture unit of a generation prompt, as its material block names it. */
    private static final Pattern PROMPT_UNIT = Pattern.compile("Lecture: .*, Unit: (.*)\\n");

    /** The page of a slide line such as {@code p14.1}. */
    private static final Pattern SLIDE_PAGE = Pattern.compile("p(\\d+)\\.");

    /** The pages of the test deck. */
    private static final int SLIDE_DECK_PAGES = 102;

    /** What the figure on the first page of the test deck shows, as the mocked generator describes it; the other pages show nothing more. */
    private static final String FIGURE_SENTENCE = "A loop runs its body again while its condition holds.";

    /** The question text of {@link #edit}. */
    private static final String EDITED_TEXT = "Which statement about a `while` loop holds?";

    /** The version an edit names until {@link #putEdit} or {@link #expectDefect} sends it on the version of the item that is stored then. */
    private static final long ANY_VERSION = -1L;

    /** The option texts of {@link #edit}, which pass the checks of a generated question. */
    private static final List<String> EDITED_OPTIONS = List.of("It repeats its body while its condition holds", "It runs its body exactly once",
            "It checks its condition only after the last run", "It needs a recursive call to repeat");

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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    @Autowired
    private HyperionCourseSettingsService settingsService;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private DistributedDataProvider distributedDataProvider;

    @Autowired
    private QuizQuestionPoolFigureDescriptionRepository figureDescriptionRepository;

    private long courseId;

    private Competency firstCompetency;

    private Competency secondCompetency;

    private LectureUnit secondTextUnit;

    private LectureUnit firstTextUnit;

    private AttachmentVideoUnit slideDeckUnit;

    private final AtomicInteger questionCounter = new AtomicInteger();

    private final AtomicBoolean generationFails = new AtomicBoolean(false);

    private final AtomicInteger generationDelayMillis = new AtomicInteger();

    private final AtomicBoolean slideDeckReachedThePrompt = new AtomicBoolean(false);

    private final AtomicInteger screeningCalls = new AtomicInteger();

    private final AtomicInteger figureCalls = new AtomicInteger();

    private final AtomicInteger figureCallsWithoutImage = new AtomicInteger();

    @BeforeEach
    void setupTestData() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);

        Course course = CourseFactory.generateMinimalCourse();
        course.setTitle("Hyperion Pool Test Course");
        course = courseRepository.save(course);
        courseId = course.getId();
        firstCompetency = competencyUtilService.createCompetency(course, "1");
        secondCompetency = competencyUtilService.createCompetency(course, "2");
        Lecture lecture = lectureUtilService.createLecture(course);
        firstTextUnit = lectureUtilService.createTextUnit(lecture);
        AttachmentVideoUnit slideDeck = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture, 1, true);
        slideDeck.setName("Control structures slides");
        slideDeck = attachmentVideoUnitRepository.save(slideDeck);
        slideDeckUnit = slideDeck;
        secondTextUnit = lectureUtilService.createTextUnit(lecture);
        competencyUtilService.linkLectureUnitToCompetency(firstCompetency, firstTextUnit);
        competencyUtilService.linkLectureUnitToCompetency(firstCompetency, slideDeck);
        competencyUtilService.linkLectureUnitToCompetency(secondCompetency, secondTextUnit);
        settingsService.updateSettings(courseId, defaults -> new HyperionCourseSettings(false, QUESTIONS_PER_TEN_SLIDES, false,
                HyperionCourseSettings.DEFAULT_QUESTIONS_PER_TEN_SLIDES, 1, 4, 20, 50, 30, false, false, false));

        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), course, CourseRole.STUDENT);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"), course, CourseRole.TEACHING_ASSISTANT);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "editor1"), course, CourseRole.EDITOR);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), course, CourseRole.INSTRUCTOR);

        questionCounter.set(0);
        generationFails.set(false);
        generationDelayMillis.set(0);
        slideDeckReachedThePrompt.set(false);
        screeningCalls.set(0);
        figureCalls.set(0);
        figureCallsWithoutImage.set(0);
        mockModel();
        when(quizQuestionPoolModelService.isConfigured()).thenReturn(true);
        // the pool's calls run through a real model service whose presets reach the test chat model, each preset's client and options
        // carrying its model, as those of LlmClientService do
        LlmClientService llmClientService = mock(LlmClientService.class);
        when(llmClientService.chatClient("generator")).thenReturn(ChatClient.builder(azureOpenAiChatModel).defaultOptions(ChatOptions.builder().model(GENERATOR_MODEL)).build());
        when(llmClientService.chatClient("judge")).thenReturn(ChatClient.builder(azureOpenAiChatModel).defaultOptions(ChatOptions.builder().model(JUDGE_MODEL)).build());
        when(llmClientService.structuredOutputOptions(eq("generator"), anyString())).thenAnswer(_ -> ChatOptions.builder().model(GENERATOR_MODEL));
        when(llmClientService.structuredOutputOptions(eq("judge"), anyString())).thenAnswer(_ -> ChatOptions.builder().model(JUDGE_MODEL));
        QuizQuestionPoolModelTestSupport.routeCallsTo(quizQuestionPoolModelService, llmClientService);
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
     * filter prompts with a verdict that rejects exactly those questions. Every question of a slide range names the range's first line as the
     * line it tests, and also the description of the figure on page 1 when the prompt shows it. Generation throws while {@link #generationFails}
     * is set. A screening sets nothing aside, so that the only line of a text unit stays a line to test. A figure description call describes
     * the figure on page 1 of the deck with {@link #FIGURE_SENTENCE} and finds nothing more on the other pages.
     */
    private void mockModel() {
        doAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            String system = text(prompt, SystemMessage.class);
            String user = text(prompt, UserMessage.class);
            if (system.startsWith("You check generated exam questions")) {
                return response(verdicts(user));
            }
            if (system.startsWith("You prepare lecture material")) {
                screeningCalls.incrementAndGet();
                return response("{ \"ranges\": [] }");
            }
            if (system.startsWith("You describe the figures on lecture slides")) {
                figureCalls.incrementAndGet();
                var media = ((UserMessage) prompt.getUserMessage()).getMedia();
                if (media.size() != 1 || !MimeTypeUtils.IMAGE_JPEG.equals(media.getFirst().getMimeType()) || media.getFirst().getDataAsByteArray()[0] != (byte) 0xFF) {
                    figureCallsWithoutImage.incrementAndGet();
                }
                return response(user.contains("Page 1 of the slides") ? "{ \"sentences\": [ \"" + FIGURE_SENTENCE + "\" ] }" : "{ \"sentences\": [] }");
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
            Matcher firstSlideLine = FIRST_SLIDE_LINE_OF_RANGE.matcher(user);
            String testedLine = firstSlideLine.find() ? "\"" + firstSlideLine.group(1) + "\"" : "";
            if (user.contains("[p1.i1] " + FIGURE_SENTENCE)) {
                testedLine += ", \"p1.i1\"";
            }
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
                questions.append(question(type.group(1), prefix + "Q" + id, correctCounts.getOrDefault(index, 1), testedLine));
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
        assertThat(screeningCalls.get()).as("every lecture unit is screened once").isEqualTo(3);
        assertThat(lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, firstTextUnit.getId()).map(QuizQuestionPoolLectureUnit::getScreening))
                .contains(new QuizQuestionPoolScreening(List.of()));
        assertThat(lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, slideDeckUnit.getId()).map(QuizQuestionPoolLectureUnit::getScreening))
                .contains(new QuizQuestionPoolScreening(List.of()));
        assertThat(progress.accepted()).isEqualTo(EXPECTED_ITEMS - EXPECTED_REJECTED);
        assertThat(progress.rejected()).isEqualTo(EXPECTED_REJECTED);
        assertThat(progress.toGenerate()).isZero();
        assertThat(progress.toJudge()).isZero();
        assertThat(progress.failed()).isZero();
        assertThat(questionCounter.get()).as("a rejected question is generated again, alone, on the section it left short").isEqualTo(EXPECTED_GENERATED);

        List<QuizQuestionPoolItem> stored = itemRepository.findAll().stream().filter(item -> item.getCourse().getId() == courseId).toList();
        assertThat(stored).hasSize(EXPECTED_ITEMS).allSatisfy(item -> {
            assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.FILTERED);
            assertThat(item.getDecision()).isNotNull();
            assertThat(item.getDecision().verdicts()).hasSize(7);
        });
        assertThat(stored).filteredOn(item -> !item.getDecision().accepted()).hasSize(EXPECTED_REJECTED);
        assertThat(stored).as("the first question of every call of several questions is repaired and stored in its repaired form")
                .filteredOn(item -> Boolean.TRUE.equals(item.getDecision().repaired())).hasSize(EXPECTED_REPAIRED).allSatisfy(item -> {
                    assertThat(item.getDecision().accepted()).isTrue();
                    assertThat(item.getQuestion().title()).startsWith("Repaired ");
                    assertThat(item.getDecision().verdicts()).filteredOn(verdict -> verdict.justification() != null && !verdict.justification().isEmpty())
                            .extracting(QuizQuestionFilterVerdictDTO::mode).containsExactly(QuizQuestionFailureMode.EXPLANATION);
                });

        // the list shows the pool: the questions the filter accepted, but not those it rejected
        QuizQuestionPoolPageDTO firstPage = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        assertThat(firstPage.totalCount()).isEqualTo(EXPECTED_ITEMS - EXPECTED_REJECTED);
        assertThat(firstPage.competencies()).hasSize(2);
        List<QuizQuestionPoolItemDTO> items = firstPage.items();
        assertThat(items).extracting(QuizQuestionPoolItemDTO::id)
                .containsExactlyInAnyOrderElementsOf(stored.stream().filter(item -> item.getDecision().accepted()).map(QuizQuestionPoolItem::getId).toList());
        assertThat(items).allSatisfy(item -> {
            assertThat(item.question()).isNotNull();
            assertThat(item.question().options()).hasSize(4);
            assertThat(item.question().type()).isEqualTo(item.questionType());
            assertThat(item.competencies()).singleElement().satisfies(competency -> assertThat(competency.title()).isNotBlank());
            assertThat(item.lectureUnitId()).isNotNull();
            assertThat(item.lectureUnitName()).isNotBlank();
        });
        assertThat(items.stream().map(QuizQuestionPoolItemDTO::lectureUnitId).distinct()).hasSize(3);
        assertThat(slideDeckReachedThePrompt).isTrue();
        assertThat(items).as("the questions of the deck name the pages they test and the PDF to show them in")
                .filteredOn(item -> item.lectureUnitId().equals(slideDeckUnit.getId())).isNotEmpty().allSatisfy(item -> {
                    assertThat(item.testedPages()).isNotEmpty().allSatisfy(page -> assertThat(page).isBetween(1, SLIDE_DECK_PAGES));
                    assertThat(item.slidesLink()).endsWith(".pdf");
                    assertThat(item.lectureTitle()).isNotBlank();
                });
        assertThat(items).as("the questions of a text unit have no pages").filteredOn(item -> !item.lectureUnitId().equals(slideDeckUnit.getId()))
                .allSatisfy(item -> assertThat(item.testedPages()).isNullOrEmpty());
        // a question written for an earlier version of the deck names pages of that version, so it shows none of the stored PDF
        long outdatedId = items.stream().filter(item -> item.lectureUnitId().equals(slideDeckUnit.getId())).findFirst().orElseThrow().id();
        QuizQuestionPoolItem outdated = itemRepository.findByIdElseThrow(outdatedId);
        // the mark is written only through the repository's queries, so the item has no setter for it
        ReflectionTestUtils.setField(outdated, "materialChanged", true);
        itemRepository.save(outdated);
        assertThat(questionsOfUnit(slideDeckUnit.getId())).filteredOn(item -> item.id().equals(outdatedId)).singleElement().satisfies(item -> {
            assertThat(item.testedPages()).isNullOrEmpty();
            assertThat(item.slidesLink()).isNull();
        });

        List<QuizQuestionPoolItemDTO> ofFirstCompetency = request
                .get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?competencyIds=" + firstCompetency.getId(), HttpStatus.OK, QuizQuestionPoolPageDTO.class)
                .items();
        assertThat(ofFirstCompetency).hasSize(EXPECTED_ITEMS_OF_FIRST_COMPETENCY - REJECTED_OF_FIRST_COMPETENCY);
        assertThat(ofFirstCompetency).allMatch(item -> item.competencies().stream().anyMatch(competency -> competency.id().equals(firstCompetency.getId())));
        assertThat(ofFirstCompetency.stream().map(QuizQuestionPoolItemDTO::lectureUnitId).distinct()).hasSize(2);

        QuizQuestionPoolPageDTO secondPage = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?page=1&size=10", HttpStatus.OK,
                QuizQuestionPoolPageDTO.class);
        assertThat(secondPage.totalCount()).isEqualTo(EXPECTED_ITEMS - EXPECTED_REJECTED);
        assertThat(secondPage.items()).hasSize(10);
        assertThat(secondPage.items()).containsExactlyElementsOf(items.subList(10, 20));

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.started").value(true)).andExpect(jsonPath("$.enqueued").value(0));
        awaitBuild();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldListAndUseAQuestionTheFilterAcceptedWithAVerdictAboveZero() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        QuizQuestionPoolItem flagged = withFlaggedDecision(saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 0, QuizQuestionReviewState.PENDING, true));

        QuizQuestionPoolPageDTO page = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        List<QuizQuestionPoolSelectionCandidateDTO> candidates = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/selection-candidates", HttpStatus.OK,
                QuizQuestionPoolSelectionCandidateDTO.class);

        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(flagged.getId());
            assertThat(item.reviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
        });
        assertThat(candidates).containsExactly(new QuizQuestionPoolSelectionCandidateDTO(flagged.getId(), firstCompetency.getId(), firstTextUnit.getId(),
                QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionDifficulty.MEDIUM));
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

        QuizQuestionPoolProgressDTO progress = poolService.getProgress(courseId);
        // the second build also gives up the questions the filter rejected in both builds, which keep their places
        assertThat(progress.total() + progress.givenUp()).isEqualTo(EXPECTED_ITEMS);
        assertThat(itemRepository.findAll())
                .filteredOn(item -> item.getCourse().getId() == courseId && item.getLectureUnitId().equals(first.getLectureUnitId())
                        && item.getQuestionType() == first.getQuestionType() && item.getDifficulty() == first.getDifficulty())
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
    void shouldRetryAQuestionThatEndedABuildWithoutAUsableOneOnceAndThenGiveItUpForGood() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        build();
        // the filter rejects the last question of every call, so the text unit ends its first build with one rejected question
        QuizQuestionPoolItem rejected = itemsOfUnit(firstTextUnit.getId()).stream().filter(item -> Boolean.FALSE.equals(item.getAccepted())).findFirst().orElseThrow();
        assertThat(rejected.getFailedBuilds()).isEqualTo(1);
        QuizQuestionPoolProgressDTO first = poolService.getProgress(courseId);
        assertThat(first.toRetry()).as("the rejected questions are tried again").isPositive();
        assertThat(first.accepted() + first.toRetry()).as("generated and next build add up to the planned questions").isEqualTo(first.total());

        // the second build gives the rejected question fresh attempts; its single questions are rejected again, so it is given up
        build(0);
        QuizQuestionPoolItem givenUp = itemRepository.findById(rejected.getId()).orElseThrow();
        assertThat(givenUp.getState()).isEqualTo(QuizQuestionPoolItemState.ABANDONED);
        assertThat(givenUp.getFailedBuilds()).isEqualTo(2);
        assertThat(givenUp.getQuestion()).as("a question of the fresh attempts").isNotEqualTo(rejected.getQuestion());
        QuizQuestionPoolProgressDTO second = poolService.getProgress(courseId);
        assertThat(second.givenUp()).isPositive();
        assertThat(second.total()).as("a given-up question leaves the planned ones").isEqualTo(first.total() - second.givenUp());
        assertThat(second.accepted() + second.toRetry()).isEqualTo(second.total());
        assertThat(second.toRetry()).as("the pool is complete").isZero();
        assertThat(plan().missing()).as("a given-up question keeps its place").isZero();

        // a third build neither revives nor plans it again
        build(0);
        assertThat(itemRepository.findById(rejected.getId()).orElseThrow().getState()).isEqualTo(QuizQuestionPoolItemState.ABANDONED);
        assertThat(questionsOfUnit(firstTextUnit.getId())).noneMatch(question -> question.id().equals(rejected.getId()));
    }

    @Test
    void shouldGiveItemsThatFailedForGoodFreshAttemptsOnlyBeforeTheirSecondFailedBuild() {
        ZonedDateTime now = ZonedDateTime.now();
        QuizQuestionPoolItem noQuestion = failedItem(1, QuizQuestionPoolItemState.FAILED_GENERATION, "NO_VALID_QUESTION:CONSPICUOUS_LENGTH", 1);
        QuizQuestionPoolItem callFailed = failedItem(2, QuizQuestionPoolItemState.FAILED_GENERATION, "CALL_FAILED", 0);
        QuizQuestionPoolItem uncheckable = inPool(savePendingItem(courseId, firstCompetency.getId(), 3));
        uncheckable.setState(QuizQuestionPoolItemState.FAILED_FILTER);
        uncheckable.setAccepted(null);
        uncheckable.setFailure("COMPETENCY_MISSING");
        uncheckable.setFilterAttempts(1);
        uncheckable = itemRepository.save(uncheckable);
        QuizQuestionPoolItem secondTime = failedItem(4, QuizQuestionPoolItemState.FAILED_GENERATION, "NO_VALID_QUESTION:BLANK_TEXT", 2);
        QuizQuestionPoolItem abandoned = failedItem(5, QuizQuestionPoolItemState.ABANDONED, "NO_VALID_QUESTION:BLANK_TEXT", 2);

        assertThat(itemRepository.reviveFailedForGoodToGenerate(courseId, "CALL_FAILED", "FILTER_UNUSABLE", 2, now)).isEqualTo(1);
        assertThat(itemRepository.reviveFailedForGoodToJudge(courseId, "FILTER_UNUSABLE", 2, now)).isEqualTo(1);

        assertThat(itemRepository.findById(noQuestion.getId()).orElseThrow()).satisfies(item -> {
            assertThat(item.getState()).isEqualTo(QuizQuestionPoolItemState.PENDING);
            assertThat(item.getGenerationAttempts()).isZero();
            assertThat(item.getFailure()).isNull();
            assertThat(item.getFailedBuilds()).as("counted when it fails again").isEqualTo(1);
        });
        assertThat(itemRepository.findById(uncheckable.getId()).orElseThrow()).satisfies(item -> {
            assertThat(item.getState()).as("checked again with its question").isEqualTo(QuizQuestionPoolItemState.GENERATED);
            assertThat(item.getQuestion()).isNotNull();
            assertThat(item.getFilterAttempts()).isZero();
        });
        assertThat(itemRepository.findById(callFailed.getId()).orElseThrow().getState()).as("revived by the retry of failed calls instead")
                .isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
        assertThat(itemRepository.findById(secondTime.getId()).orElseThrow().getState()).isEqualTo(QuizQuestionPoolItemState.FAILED_GENERATION);
        assertThat(itemRepository.findById(abandoned.getId()).orElseThrow().getState()).isEqualTo(QuizQuestionPoolItemState.ABANDONED);
    }

    /** An item of the first text unit in the given state and failure, after the given builds without a usable question. */
    /** Clears the competencies of the item, as a failed generation does. */
    private QuizQuestionPoolItem withoutCompetencies(QuizQuestionPoolItem item) {
        item.setCompetencyIds(Set.of());
        return itemRepository.save(item);
    }

    private QuizQuestionPoolItem failedItem(int index, QuizQuestionPoolItemState state, String failure, int failedBuilds) {
        QuizQuestionPoolItem item = savePendingItem(courseId, firstCompetency.getId(), index);
        item.setState(state);
        item.setFailure(failure);
        item.setGenerationAttempts(3);
        item.setFailedBuilds(failedBuilds);
        return itemRepository.save(item);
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
        assertThat(progress.lastBuild().generated()).as("a rejected question is generated again, alone, on the section it left short").isEqualTo(EXPECTED_GENERATED);
        assertThat(progress.lastBuild().judged()).isEqualTo(EXPECTED_ITEMS);
        assertThat(progress.lastBuild().accepted()).isEqualTo(EXPECTED_ITEMS - EXPECTED_REJECTED);
        assertThat(progress.lastBuild().rejected()).isEqualTo(EXPECTED_REJECTED);
        assertThat(progress.lastBuild().failed()).isZero();
        assertThat(progress.lastBuild().failure()).isNull();

        List<QuizQuestionPoolLectureUnitDTO> units = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units", HttpStatus.OK,
                QuizQuestionPoolLectureUnitDTO.class);
        assertThat(units).hasSize(3);
        assertThat(units).filteredOn(unit -> unit.competencyId().equals(firstCompetency.getId())).hasSize(2);
        assertThat(units).allSatisfy(unit -> {
            assertThat(unit.questionCount()).isEqualTo(unit.lectureUnitId().equals(slideDeckUnit.getId()) ? SLIDE_DECK_ITEMS : TEXT_UNIT_ITEMS);
            assertThat(unit.excluded()).isFalse();
            assertThat(unit.lectureUnitName()).isNotBlank();
            assertThat(unit.lectureTitle()).isNotBlank();
        });
        assertThat(units).filteredOn(unit -> unit.lectureUnitId().equals(slideDeckUnit.getId())).singleElement().satisfies(unit -> {
            // the questions of each of the deck's two page ranges test the range's first line, and the filter accepts all but one of them
            assertThat(unit.slidesWithQuestions()).isEqualTo(2);
            assertThat(unit.testableSlides()).isBetween(2, SLIDE_DECK_PAGES);
        });
        assertThat(units).filteredOn(unit -> !unit.lectureUnitId().equals(slideDeckUnit.getId())).hasSize(2).allSatisfy(unit -> {
            assertThat(unit.slidesWithQuestions()).isNull();
            assertThat(unit.testableSlides()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldReplaceTheQuestionsOfAUnitWhoseMaterialChangedButKeepAnEditedAndAReviewedOne() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        build();
        List<QuizQuestionPoolItemDTO> before = questionsOfUnit(firstTextUnit.getId());
        assertThat(before).as("the unit's questions but the one the filter rejected").hasSize(TEXT_UNIT_ITEMS - 1);
        QuizQuestionPoolItemDTO accepted = before.getFirst();
        QuizQuestionPoolItemDTO excluded = before.get(1);
        QuizQuestionPoolItemDTO reviewed = before.get(2);
        // a question the pool gave up goes with the others, which gives its place a fresh start
        QuizQuestionPoolItem givenUp = itemsOfUnit(firstTextUnit.getId()).stream().filter(item -> Boolean.FALSE.equals(item.getAccepted())).findFirst().orElseThrow();
        givenUp.setState(QuizQuestionPoolItemState.ABANDONED);
        givenUp.setFailedBuilds(2);
        itemRepository.save(givenUp);
        review(excluded.id(), QuizQuestionReviewState.EXCLUDED);
        assertThat(questionsOfUnit(firstTextUnit.getId())).filteredOn(item -> item.reviewState() == QuizQuestionReviewState.EXCLUDED).singleElement()
                .satisfies(item -> assertThat(item.id()).isEqualTo(excluded.id()));
        putEdit(accepted.id(), edit("Edited before the change", 0));
        markReviewed(reviewed.id(), true);
        withTestedLines(itemRepository.findByIdElseThrow(reviewed.id()), "l1");

        TextUnit changed = textUnitRepository.findByIdElseThrow(firstTextUnit.getId());
        changed.setContent("Loops repeat a block of statements while a condition holds.");
        textUnitRepository.save(changed);
        // the edited and the reviewed question stay in their cells and count towards the cells' targets
        build(TEXT_UNIT_ITEMS - 2);

        List<QuizQuestionPoolItemDTO> after = questionsOfUnit(firstTextUnit.getId());
        assertThat(itemRepository.findById(givenUp.getId())).isEmpty();
        assertThat(after).as("the edited and the reviewed question and the new ones the filter accepted; the excluded question goes with the others").hasSize(TEXT_UNIT_ITEMS - 1);
        assertThat(after).filteredOn(item -> item.id().equals(accepted.id())).singleElement().satisfies(item -> {
            assertThat(item.question().title()).isEqualTo("Edited before the change");
            assertThat(item.editedAt()).isNotNull();
            assertThat(item.materialChanged()).isTrue();
        });
        // the reviewed question stays as it was, tagged as written for the earlier material, and its review, which vouched for it against that
        // material, is removed
        assertThat(after).filteredOn(item -> item.id().equals(reviewed.id())).singleElement().satisfies(item -> {
            assertThat(item.question()).isEqualTo(reviewed.question());
            assertThat(item.editedAt()).isNull();
            assertThat(item.reviewedAt()).isNull();
            assertThat(item.materialChanged()).isTrue();
        });
        assertThat(after).filteredOn(item -> !item.id().equals(accepted.id()) && !item.id().equals(reviewed.id())).as("the other questions are generated anew")
                .allMatch(item -> before.stream().noneMatch(old -> old.id().equals(item.id()))).allSatisfy(item -> {
                    assertThat(item.editedAt()).isNull();
                    assertThat(item.materialChanged()).isFalse();
                    assertThat(item.reviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
                });
        assertThat(lectureUnit(firstTextUnit.getId()).questionCount()).isEqualTo(TEXT_UNIT_ITEMS);
        assertThat(select(List.of(firstTextUnit.getId()), TEXT_UNIT_ITEMS).questions()).as("the edited and the reviewed question stay in use")
                .anySatisfy(item -> assertThat(item.id()).isEqualTo(accepted.id())).anySatisfy(item -> assertThat(item.id()).isEqualTo(reviewed.id()));

        // a new review confirms the question for the current material: it clears the tag, and the lines of the earlier material go with it
        QuizQuestionPoolItemDTO confirmed = markReviewed(reviewed.id(), true);
        assertThat(confirmed.reviewedAt()).isNotNull();
        assertThat(confirmed.materialChanged()).isFalse();
        assertThat(itemRepository.findByIdElseThrow(reviewed.id()).isMaterialChanged()).isFalse();
        assertThat(itemRepository.findByIdElseThrow(reviewed.id()).getTestedLines()).isNull();
        // removing the mark again does not bring the tag back
        assertThat(markReviewed(reviewed.id(), false).materialChanged()).isFalse();

        // the original can be restored, and since it was generated from the earlier material, it stays marked as written for that material
        QuizQuestionPoolItemDTO reverted = revert(accepted.id());
        assertThat(reverted.question()).isEqualTo(accepted.question());
        assertThat(reverted.editedAt()).isNull();
        assertThat(reverted.materialChanged()).isTrue();
        assertThat(questionsOfUnit(firstTextUnit.getId())).filteredOn(item -> item.id().equals(accepted.id())).singleElement()
                .satisfies(item -> assertThat(item.materialChanged()).isTrue());

        // a new edit is written against the current material and clears the mark, and the lines of the earlier material go with it
        QuizQuestionPoolItem outdated = itemRepository.findByIdElseThrow(accepted.id());
        outdated.setTestedLines(List.of("l1"));
        itemRepository.save(outdated);
        QuizQuestionPoolItemDTO edited = putEdit(accepted.id(), edit("Edited after the change", 0));
        assertThat(edited.editedAt()).isNotNull();
        assertThat(edited.materialChanged()).isFalse();
        assertThat(itemRepository.findByIdElseThrow(accepted.id()).isMaterialChanged()).isFalse();
        assertThat(itemRepository.findByIdElseThrow(accepted.id()).getTestedLines()).isNull();

        // the original is still the one written for the earlier material: reverting the confirmed and reviewed edit tags it again and removes the
        // review, which vouched for the edited question
        assertThat(markReviewed(accepted.id(), true).materialChanged()).isFalse();
        QuizQuestionPoolItemDTO revertedToOutdated = revert(accepted.id());
        assertThat(revertedToOutdated.question()).isEqualTo(accepted.question());
        assertThat(revertedToOutdated.materialChanged()).isTrue();
        assertThat(revertedToOutdated.reviewedAt()).isNull();

        // a review of a question that is not edited confirms the original itself, so reverting a later edit tags nothing
        assertThat(originalMaterialChanged(reviewed.id())).isFalse();
        putEdit(reviewed.id(), edit("Edited after the review", 0));
        QuizQuestionPoolItemDTO revertedToConfirmed = revert(reviewed.id());
        assertThat(revertedToConfirmed.question()).isEqualTo(reviewed.question());
        assertThat(revertedToConfirmed.materialChanged()).isFalse();

        // excluding the unit is an instructor's decision and removes the edited question as well
        relevance(firstTextUnit.getId(), true);
        assertThat(itemRepository.findById(accepted.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldKeepAReviewedQuestionWhenAReplacementThatStoppedBeforeTheNewMaterialWasRecordedIsRepeated() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        build();
        QuizQuestionPoolItemDTO reviewed = questionsOfUnit(firstTextUnit.getId()).getFirst();
        markReviewed(reviewed.id(), true);
        String earlierFingerprint = fingerprintOf(firstTextUnit);
        changeTextOfFirstTextUnit("Loops repeat a block of statements while a condition holds.");

        // a build deleted the unit's other questions and marked the reviewed one, which removed its review, but stopped before it recorded
        // the new material
        itemRepository.deleteUneditedUnreviewedByLectureUnit(courseId, firstTextUnit.getId());
        itemRepository.markMaterialChangedOfRemainingItems(courseId, firstTextUnit.getId(), ZonedDateTime.now());
        assertThat(fingerprintOf(firstTextUnit)).isEqualTo(earlierFingerprint);

        // the next build finds the change again and repeats the replacement, which keeps the question and generates the others anew
        build(TEXT_UNIT_ITEMS - 1);

        assertThat(fingerprintOf(firstTextUnit)).isNotEqualTo(earlierFingerprint);
        assertThat(questionsOfUnit(firstTextUnit.getId())).filteredOn(item -> item.id().equals(reviewed.id())).singleElement().satisfies(item -> {
            assertThat(item.question()).isEqualTo(reviewed.question());
            assertThat(item.reviewedAt()).isNull();
            assertThat(item.materialChanged()).isTrue();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldKeepAQuestionWrittenForEarlierMaterialWhenTheMaterialChangesAgainUntilAnInstructorDeletesIt() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        build();
        QuizQuestionPoolItemDTO reviewed = questionsOfUnit(firstTextUnit.getId()).getFirst();
        markReviewed(reviewed.id(), true);
        changeTextOfFirstTextUnit("Loops repeat a block of statements while a condition holds.");
        build(TEXT_UNIT_ITEMS - 1);
        assertThat(itemRepository.findByIdElseThrow(reviewed.id()).isMaterialChanged()).isTrue();

        // nobody reviews the question again before the next upload, which replaces only the questions generated from the material before
        changeTextOfFirstTextUnit("A for loop runs its body once for every element of a collection.");
        build(TEXT_UNIT_ITEMS - 1);

        assertThat(questionsOfUnit(firstTextUnit.getId())).filteredOn(item -> item.id().equals(reviewed.id())).singleElement().satisfies(item -> {
            assertThat(item.question()).isEqualTo(reviewed.question());
            assertThat(item.materialChanged()).isTrue();
        });
        request.delete(questionPath(reviewed.id()), HttpStatus.NO_CONTENT);
        assertThat(itemRepository.findById(reviewed.id())).isEmpty();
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
                .isEqualTo(new QuizQuestionPoolPlanDTO(EXPECTED_ITEMS - SLIDE_DECK_ITEMS, 0));

        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.enqueued").value(0));
        awaitBuild();
        assertThat(questionsOfUnit(slideDeckUnit.getId())).isEmpty();

        request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units/" + slideDeckUnit.getId() + "/relevance",
                new QuizQuestionPoolLectureUnitRelevanceDTO(false), QuizQuestionPoolLectureUnitRelevanceDTO.class, HttpStatus.OK);
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class))
                .isEqualTo(new QuizQuestionPoolPlanDTO(EXPECTED_ITEMS, SLIDE_DECK_ITEMS));
        request.performMvcRequest(post("/api/hyperion/courses/{courseId}/quiz-question-pool/build", courseId)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.enqueued").value(SLIDE_DECK_ITEMS));
        awaitBuild();
        assertThat(questionsOfUnit(slideDeckUnit.getId())).hasSize(SLIDE_DECK_ITEMS - REJECTED_OF_SLIDE_DECK);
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
    void shouldRefuseToExcludeOrIncludeALectureUnitWhileABuildRuns() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String relevance = "/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units/" + slideDeckUnit.getId() + "/relevance";
        request.putWithResponseBody(relevance, new QuizQuestionPoolLectureUnitRelevanceDTO(true), QuizQuestionPoolLectureUnitRelevanceDTO.class, HttpStatus.OK);
        String leaseToken = buildService.tryStart(courseId);
        assertThat(leaseToken).isNotNull();
        try {
            request.performMvcRequest(
                    put(relevance).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(new QuizQuestionPoolLectureUnitRelevanceDTO(false))))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorKey").value("buildRunning"));
            request.performMvcRequest(
                    put(relevance).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(new QuizQuestionPoolLectureUnitRelevanceDTO(true))))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorKey").value("buildRunning"));
        }
        finally {
            buildService.release(courseId, leaseToken);
        }
        assertThat(request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/lecture-units", HttpStatus.OK, QuizQuestionPoolLectureUnitDTO.class))
                .filteredOn(unit -> unit.lectureUnitId().equals(slideDeckUnit.getId())).singleElement()
                .satisfies(unit -> assertThat(unit.excluded()).as("still excluded").isTrue());
        request.putWithResponseBody(relevance, new QuizQuestionPoolLectureUnitRelevanceDTO(false), QuizQuestionPoolLectureUnitRelevanceDTO.class, HttpStatus.OK);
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
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldStoreTheSlidesOfEveryUnitAndPlanByThem() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        request.performMvcRequest(post(pool + "/build")).andExpect(status().isAccepted());
        awaitBuild();

        // a text unit's one paragraph counts as one slide; the deck's slides with text are counted from its PDF
        QuizQuestionPoolLectureUnit deck = lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, slideDeckUnit.getId()).orElseThrow();
        assertThat(lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, firstTextUnit.getId())).get().extracting(QuizQuestionPoolLectureUnit::getSlideCount).isEqualTo(1);
        assertThat(deck.getSlideCount()).isBetween(101, SLIDE_DECK_PAGES);

        // the plan counts the slides of a recorded unit that has none, without storing them
        lectureUnitRepository.updateBuildState(courseId, slideDeckUnit.getId(), deck.getFingerprint(), null, ZonedDateTime.now());
        assertThat(request.get(pool + "/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class)).isEqualTo(new QuizQuestionPoolPlanDTO(EXPECTED_ITEMS, 0));
        assertThat(lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, slideDeckUnit.getId())).get().extracting(QuizQuestionPoolLectureUnit::getSlideCount).isNull();

        // at 3 questions per 10 slides the deck gets its slides times 3 divided by 10, rounded up to whole calls of ten; a text unit's one slide
        // still fills one call
        settingsService.updateSettings(courseId,
                settings -> new HyperionCourseSettings(false, 3, false, settings.multipleChoiceQuestionsPerTenSlides(), 1, 4, 20, 50, 30, false, false, false));
        int deckItems = Math.ceilDiv(3 * deck.getSlideCount(), 100) * 10;
        assertThat(deckItems).isGreaterThan(SLIDE_DECK_ITEMS);
        assertThat(request.get(pool + "/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class))
                .isEqualTo(new QuizQuestionPoolPlanDTO(2 * TEXT_UNIT_ITEMS + deckItems, deckItems - SLIDE_DECK_ITEMS));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnProgressAndQuestionsForEditor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        String progressPath = "/api/hyperion/courses/" + courseId + "/quiz-question-pool/progress";
        QuizQuestionPoolProgressDTO progress = request.get(progressPath, HttpStatus.OK, QuizQuestionPoolProgressDTO.class);
        assertThat(progress.total()).isZero();
        assertThat(progress.running()).isFalse();
        assertThat(progress.overnightCoursesAhead()).isNull();
        assertThat(progress.nextOvernightBuild()).as("the test configuration disables the overnight schedule").isNull();
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).items()).isNullOrEmpty();

        // while an overnight run lasts, the page learns how many courses wait before the course, also when none does
        DistributedMap<String, List<Long>> overnightQueue = distributedDataProvider.getExpiringMap(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE, Duration.ofMinutes(5));
        overnightQueue.put(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY, new ArrayList<>(List.of(courseId, courseId + 1)));
        try {
            assertThat(request.get(progressPath, HttpStatus.OK, QuizQuestionPoolProgressDTO.class).overnightCoursesAhead()).isZero();
        }
        finally {
            overnightQueue.remove(HyperionQuizQuestionPoolScheduleService.OVERNIGHT_QUEUE_KEY);
        }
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
        assertThat(lectureUnitRepository.replaceMaterial(courseId, unitId, "text:changed", null, now)).isEqualTo(1);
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
        lectureUnitRepository.replaceMaterial(courseId, unitId, "video:changed", null, ZonedDateTime.now());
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
    void shouldMarkAQuestionWhoseEditIsRevertedWhileTheUneditedQuestionsOfItsUnitAreReplaced() {
        QuizQuestionPoolItem unedited = saveItemInUse(SINGLE_CHOICE, 0);
        QuizQuestionPoolItem edited = saveItemInUse(SINGLE_CHOICE, 1);
        itemRepository.updateEditedQuestion(edited.getId(), edited.getVersion(), edited.getQuestion(), edited.getQuestion(), edited.getTestedLines(),
                userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId(), ZonedDateTime.now());
        itemRepository.deleteUneditedUnreviewedByLectureUnit(courseId, firstTextUnit.getId());
        // the instructor reverts the edit before the questions left are marked
        edited = itemRepository.findByIdElseThrow(edited.getId());
        assertThat(itemRepository.revertEditedQuestion(edited.getId(), edited.getVersion(), edited.getOriginalQuestion(), ZonedDateTime.now())).isEqualTo(1);

        itemRepository.markMaterialChangedOfRemainingItems(courseId, firstTextUnit.getId(), ZonedDateTime.now());

        assertThat(itemRepository.findById(unedited.getId())).isEmpty();
        assertThat(itemRepository.findByIdElseThrow(edited.getId()).isMaterialChanged()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldKeepTheReviewedQuestionsOfAUnitWhoseQuestionsAreReplacedAndRemoveTheirReview() {
        long instructorId = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId();
        QuizQuestionPoolItem unreviewed = saveItemInUse(SINGLE_CHOICE, 0);
        QuizQuestionPoolItem reviewed = saveItemInUse(SINGLE_CHOICE, 1);
        QuizQuestionPoolItem unmarked = saveItemInUse(SINGLE_CHOICE, 2);
        assertThat(itemRepository.markReviewed(reviewed.getId(), reviewed.getVersion(), instructorId, ZonedDateTime.now())).isEqualTo(1);
        assertThat(itemRepository.markReviewed(unmarked.getId(), unmarked.getVersion(), instructorId, ZonedDateTime.now())).isEqualTo(1);
        itemRepository.deleteUneditedUnreviewedByLectureUnit(courseId, firstTextUnit.getId());
        // a review of a deleted question finds nothing to mark, and the instructor removes a review before the questions left are marked
        assertThat(itemRepository.markReviewed(unreviewed.getId(), unreviewed.getVersion(), instructorId, ZonedDateTime.now())).isZero();
        itemRepository.clearReview(unmarked.getId(), ZonedDateTime.now());

        itemRepository.markMaterialChangedOfRemainingItems(courseId, firstTextUnit.getId(), ZonedDateTime.now());

        assertThat(itemRepository.findById(unreviewed.getId())).isEmpty();
        for (QuizQuestionPoolItem kept : List.of(reviewed, unmarked)) {
            QuizQuestionPoolItem stored = itemRepository.findByIdElseThrow(kept.getId());
            assertThat(stored.isMaterialChanged()).isTrue();
            assertThat(originalMaterialChanged(kept.getId())).isTrue();
            assertThat(stored.getReviewedAt()).isNull();
            assertThat(stored.getReviewerId()).isNull();
            assertThat(stored.getVersion()).as("a review that read the question before the change fails").isEqualTo(kept.getVersion() + 1);
        }
        assertThat(itemRepository.markReviewedForCurrentMaterial(reviewed.getId(), reviewed.getVersion(), instructorId, ZonedDateTime.now())).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldFindTheTestedLinesOnlyOfTheQuestionsForUse() {
        withTestedLines(withFlaggedDecision(saveItemInUse(SINGLE_CHOICE, 0)), "p1.1", "p1.2");
        withTestedLines(saveItemInUse(SINGLE_CHOICE, 1), "p2.1");
        withTestedLines(saveJudgedItem(SINGLE_CHOICE, 2, QuizQuestionReviewState.PENDING, false), "p3.1");
        withTestedLines(saveJudgedItem(SINGLE_CHOICE, 3, QuizQuestionReviewState.EXCLUDED, true), "p4.1");
        QuizQuestionPoolItem notJudged = saveItemInUse(SINGLE_CHOICE, 4);
        notJudged.setState(QuizQuestionPoolItemState.GENERATED);
        withTestedLines(notJudged, "p5.1");
        saveItemInUse(SINGLE_CHOICE, 5);
        // an edited question whose material changed after the edit tests lines of the earlier material
        QuizQuestionPoolItem edited = saveItemInUse(SINGLE_CHOICE, 6);
        withTestedLines(edited, "p6.1");
        edited = itemRepository.findByIdElseThrow(edited.getId());
        itemRepository.updateEditedQuestion(edited.getId(), edited.getVersion(), edited.getQuestion(), edited.getQuestion(), edited.getTestedLines(),
                userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId(), ZonedDateTime.now());
        edited = itemRepository.findByIdElseThrow(edited.getId());
        ReflectionTestUtils.setField(edited, "materialChanged", true);
        itemRepository.save(edited);

        assertThat(itemRepository.findTestedLinesOfItemsForUseByCourseId(courseId)).containsExactlyInAnyOrder(
                new QuizQuestionPoolTestedLinesDTO(firstTextUnit.getId(), List.of("p1.1", "p1.2")), new QuizQuestionPoolTestedLinesDTO(firstTextUnit.getId(), List.of("p2.1")));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldBuildTheLectureUnitsInCourseOrderAndStoreTheSectionOfEveryQuestion() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // a lecture created after the undated one of the other units, but with a start date, so that its unit comes first
        ZonedDateTime start = ZonedDateTime.now().minusWeeks(2);
        Lecture dated = lectureUtilService.createLecture(courseRepository.findByIdElseThrow(courseId), start, start.plusHours(2));
        TextUnit datedUnit = lectureUtilService.createTextUnit(dated);
        datedUnit.setName("Unit of the dated lecture");
        datedUnit = textUnitRepository.save(datedUnit);
        competencyUtilService.linkLectureUnitToCompetency(firstCompetency, datedUnit);
        TextUnit lastUnit = textUnitRepository.findByIdElseThrow(secondTextUnit.getId());
        lastUnit.setName("Second text unit");
        textUnitRepository.save(lastUnit);

        build();

        List<String> generationPrompts = generationPrompts();
        List<String> unitsInOrder = new ArrayList<>();
        for (String prompt : generationPrompts) {
            Matcher unit = PROMPT_UNIT.matcher(prompt);
            assertThat(unit.find()).isTrue();
            if (unitsInOrder.isEmpty() || !unitsInOrder.getLast().equals(unit.group(1))) {
                unitsInOrder.add(unit.group(1));
            }
        }
        // the units of the undated lecture follow in their order, the first text unit, the deck and the second text unit, each built to the end before the next
        assertThat(unitsInOrder).containsExactly("Unit of the dated lecture", firstTextUnit.getName(), slideDeckUnit.getName(), "Second text unit");
        // the deck's two sections are filled from the first page to the last, and every question stores the section it was generated on
        List<Integer> deckSections = generationPrompts.stream().filter(prompt -> prompt.contains("Unit: " + slideDeckUnit.getName())).map(prompt -> {
            Matcher firstLine = FIRST_SLIDE_LINE_OF_RANGE.matcher(prompt);
            assertThat(firstLine.find()).isTrue();
            return slidePage(firstLine.group(1));
        }).distinct().toList();
        assertThat(deckSections).hasSize(2).isSorted();
        assertThat(itemsOfUnit(slideDeckUnit.getId()).stream().collect(Collectors.groupingBy(QuizQuestionPoolItem::getSectionFirstPage, Collectors.counting())))
                .containsOnlyKeys(deckSections).allSatisfy((firstPage, questions) -> assertThat(questions).isEqualTo(TEXT_UNIT_ITEMS));
        assertThat(itemsOfUnit(datedUnit.getId())).hasSize(TEXT_UNIT_ITEMS).allSatisfy(item -> {
            assertThat(item.getSectionFirstPage()).isEqualTo(1);
            assertThat(item.getSectionLastPage()).isEqualTo(1);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldFillTheNewSectionsOfTheSlideDeckWhenTheQuestionsPerTenSlidesAreRaised() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        build();
        List<QuizQuestionPoolItem> before = itemsOfUnit(slideDeckUnit.getId());
        Set<Integer> sectionsOfTheFirstBuild = before.stream().map(QuizQuestionPoolItem::getSectionFirstPage).collect(Collectors.toSet());
        assertThat(sectionsOfTheFirstBuild).hasSize(2);

        // the fewest questions per 10 slides that give the deck more than 30 questions, rounded up to four calls and so four sections; a text unit
        // still gets one call
        int slides = lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, slideDeckUnit.getId()).orElseThrow().getSlideCount();
        int perTenSlides = 300 / slides + 1;
        assertThat(Math.ceilDiv(slides * perTenSlides, 100)).isEqualTo(4);
        settingsService.updateSettings(courseId,
                settings -> new HyperionCourseSettings(false, perTenSlides, false, settings.multipleChoiceQuestionsPerTenSlides(), 1, 4, 20, 50, 30, false, false, false));
        build(SLIDE_DECK_ITEMS);

        List<QuizQuestionPoolItem> after = itemsOfUnit(slideDeckUnit.getId());
        // a question the filter rejected in the first build is retried and, rejected again, given up
        assertThat(after).hasSize(2 * SLIDE_DECK_ITEMS)
                .allSatisfy(item -> assertThat(item.getState()).isIn(QuizQuestionPoolItemState.FILTERED, QuizQuestionPoolItemState.ABANDONED));
        // the questions of the first build lie in the first and the third of the four sections, so the new ones go mostly to the second and the
        // fourth; a question the filter rejected in the first build is retried in the section that lacks most, so every section holds its share
        assertThat(after.stream().filter(item -> before.stream().noneMatch(old -> old.getId().equals(item.getId()))).map(QuizQuestionPoolItem::getSectionFirstPage))
                .hasSize(SLIDE_DECK_ITEMS).filteredOn(firstPage -> !sectionsOfTheFirstBuild.contains(firstPage)).hasSizeGreaterThanOrEqualTo(SLIDE_DECK_ITEMS - 1);
        assertThat(after.stream().collect(Collectors.groupingBy(QuizQuestionPoolItem::getSectionFirstPage, Collectors.counting()))).hasSize(4)
                .allSatisfy((firstPage, questions) -> assertThat(questions).isEqualTo(TEXT_UNIT_ITEMS));
        // counted by the page of the line each question tests, every one of the four sections holds its ten questions
        assertThat(after.stream().collect(Collectors.groupingBy(item -> slidePage(item.getTestedLines().getFirst()), Collectors.counting()))).hasSize(4)
                .allSatisfy((page, questions) -> assertThat(questions).isEqualTo(TEXT_UNIT_ITEMS));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldFindThePendingUnitsInTheirPlaceInTheCourseAndWhereTheQuestionsOfAUnitLie() {
        savePendingItem(courseId);
        QuizQuestionPoolItem rejected = saveJudgedItem(SINGLE_CHOICE, 1, QuizQuestionReviewState.EXCLUDED, false);
        rejected.setSectionFirstPage(1);
        rejected.setSectionLastPage(1);
        withTestedLines(rejected, "l1");
        QuizQuestionPoolItem generated = savePendingItem(courseId, firstCompetency.getId(), 2);
        generated.setState(QuizQuestionPoolItemState.GENERATED);
        generated.setQuestion(rejected.getQuestion());
        itemRepository.save(generated);
        // a pending item still carries the question whose option lengths gave the answer away until it is generated again, and holds no place
        QuizQuestionPoolItem toRegenerate = savePendingItem(courseId, firstCompetency.getId(), 3);
        toRegenerate.setQuestion(rejected.getQuestion());
        itemRepository.save(toRegenerate);

        assertThat(itemRepository.findPendingUnits(courseId)).containsExactly(
                new QuizQuestionPoolPendingUnitDTO(firstTextUnit.getId(), QuizQuestionGenerationLanguage.EN, SINGLE_CHOICE, firstTextUnit.getLecture().getId(), null, 0));
        assertThat(itemRepository.findQuestionSections(courseId, firstTextUnit.getId(), QuizQuestionGenerationLanguage.EN, SINGLE_CHOICE))
                .containsExactlyInAnyOrder(new QuizQuestionPoolQuestionSectionDTO(List.of("l1"), 1, 1), new QuizQuestionPoolQuestionSectionDTO(null, null, null));
        assertThat(itemRepository.findQuestionSections(courseId, firstTextUnit.getId(), QuizQuestionGenerationLanguage.EN, MULTIPLE_CHOICE)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldReadAndUpdateSettingsForInstructor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        Course fresh = CourseFactory.generateMinimalCourse();
        fresh.setTitle("Hyperion Pool Settings Course");
        fresh = courseRepository.save(fresh);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), fresh, CourseRole.INSTRUCTOR);
        HyperionCourseSettingsDTO defaults = request.get("/api/hyperion/courses/" + fresh.getId() + "/quiz-question-pool/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(defaults).isEqualTo(new HyperionCourseSettingsDTO(false, 10, false, 10, 1, 4, 20, 50, 30, false, false, false, false, false, false));

        HyperionCourseSettingsDTO updated = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 25, true, 5, 1, 4, 25, 50, 25, null, null, null, null, null, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(updated).isEqualTo(new HyperionCourseSettingsDTO(true, 25, true, 5, 1, 4, 25, 50, 25, false, false, false, false, false, false));

        HyperionCourseSettingsDTO reloaded = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(reloaded).isEqualTo(updated);

        // Explanations for students are switched on explicitly, and an update that omits the flag keeps it
        HyperionCourseSettingsDTO shown = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 25, true, 5, 1, 4, 25, 50, 25, true, false, null, null, null, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(shown.explanationsEnabled()).isTrue();
        HyperionCourseSettingsDTO kept = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 20, true, 5, 1, 4, 25, 50, 25, null, null, null, null, null, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(kept.explanationsEnabled()).isTrue();

        // So is the visual analysis of slide figures, which an update that omits the flag keeps as well
        HyperionCourseSettingsDTO analysed = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 20, true, 5, 1, 4, 25, 50, 25, null, null, true, null, null, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(analysed.visualAnalysisEnabled()).isTrue();
        assertThat(analysed.transcriptsEnabled()).isFalse();
        HyperionCourseSettingsDTO stillAnalysed = request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 20, true, 5, 1, 4, 25, 50, 25, null, null, null, null, null, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(stillAnalysed.visualAnalysisEnabled()).isTrue();
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class).visualAnalysisEnabled())
                .isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldDescribeEveryPageOfTheSlidesAndMarkTheQuestionsOnADescriptionWhenTheCourseUsesVisualAnalysis() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        putSettings(new HyperionCourseSettingsDTO(null, QUESTIONS_PER_TEN_SLIDES, false, 10, 1, 4, 20, 50, 30, null, null, true, null, null, null));
        int pages = 3; // the build renders every page, which is slow
        shortenSlideDeckTo(pages);

        build();

        assertThat(figureCalls.get()).as("every page of the deck is described once, and no text unit").isEqualTo(pages);
        assertThat(figureCallsWithoutImage.get()).as("every description call carries the rendered page as a JPEG image").isZero();
        // every page is stored as its own row on the fingerprint of the material the build read, which the unit's record names
        List<QuizQuestionPoolFigureDescription> descriptions = figureDescriptionRepository.findAllByMaterial(courseId, slideDeckUnit.getId(), fingerprintOf(slideDeckUnit));
        assertThat(descriptions).extracting(QuizQuestionPoolFigureDescription::getPageNumber).containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, pages).boxed().toList());
        assertThat(descriptions).filteredOn(description -> description.getPageNumber() == 1).singleElement()
                .satisfies(description -> assertThat(description.getSentences()).containsExactly(FIGURE_SENTENCE));
        assertThat(descriptions).filteredOn(description -> description.getPageNumber() > 1).allSatisfy(description -> assertThat(description.getSentences()).isEmpty());
        assertThat(figureDescriptionRepository.findAllByMaterial(courseId, firstTextUnit.getId(), fingerprintOf(firstTextUnit))).isEmpty();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(azureOpenAiChatModel, atLeastOnce()).call(prompts.capture());
        assertThat(prompts.getAllValues()).extracting(prompt -> text(prompt, UserMessage.class)).filteredOn(user -> user.contains("[p1.i1] " + FIGURE_SENTENCE)).isNotEmpty()
                .allSatisfy(user -> assertThat(user).contains("Lines with IDs such as [p11.i1] describe the figure on a page"));
        assertThat(poolService.getProgress(courseId).failed()).isZero();

        // the questions of the deck also test the description, and only they are marked for the reviewer
        List<QuizQuestionPoolItemDTO> questions = request.get(pool() + "/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).items();
        assertThat(questions).filteredOn(QuizQuestionPoolItemDTO::onFigureDescription).isNotEmpty()
                .allSatisfy(question -> assertThat(question.lectureUnitId()).isEqualTo(slideDeckUnit.getId()));
        assertThat(questions).filteredOn(question -> !question.lectureUnitId().equals(slideDeckUnit.getId())).noneMatch(QuizQuestionPoolItemDTO::onFigureDescription);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldSetStudentAccessAndOvernightGenerationIndependentlyOfPoolSettings() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 0);
        QuizQuestionPoolToggleDTO enabled = new QuizQuestionPoolToggleDTO(true);
        HyperionCourseSettingsDTO opened = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(opened.studentPracticeEnabled()).isTrue();
        assertThat(opened.poolGenerationEnabled()).isFalse();
        request.put(pool + "/overnight-generation", enabled, HttpStatus.NO_CONTENT);

        // A form opened before the changes saves its generation parameters. Its student access field must be ignored.
        HyperionCourseSettingsDTO form = new HyperionCourseSettingsDTO(null, 25, true, 5, 1, 4, 25, 50, 25, null, null, null, null, false, false);
        HyperionCourseSettingsDTO stored = request.putWithResponseBody(pool + "/settings", form, HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(stored).isEqualTo(new HyperionCourseSettingsDTO(true, 25, true, 5, 1, 4, 25, 50, 25, false, false, false, false, true, false));

        assertThat(request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(false, null), HyperionCourseSettingsDTO.class, HttpStatus.OK))
                .isEqualTo(new HyperionCourseSettingsDTO(true, 25, true, 5, 1, 4, 25, 50, 25, false, false, false, false, false, false));
        request.put(pool + "/overnight-generation", new QuizQuestionPoolToggleDTO(false), HttpStatus.NO_CONTENT);
        assertThat(request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class))
                .isEqualTo(new HyperionCourseSettingsDTO(false, 25, true, 5, 1, 4, 25, 50, 25, false, false, false, false, false, false));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldOpenStudentPracticeAtOnceWhenThePoolHoldsAQuestionInUse() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        // an excluded question is not in use and leaves practice waiting
        QuizQuestionPoolItem excluded = saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 1, QuizQuestionReviewState.EXCLUDED, true);
        HyperionCourseSettingsDTO waiting = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(waiting.studentPracticeEnabled()).isFalse();
        assertThat(waiting.openStudentPracticeWhenComplete()).isTrue();

        excluded.setReviewState(QuizQuestionReviewState.PENDING);
        itemRepository.save(excluded);
        HyperionCourseSettingsDTO opened = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);

        assertThat(opened.studentPracticeEnabled()).isTrue();
        assertThat(opened.openStudentPracticeWhenComplete()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldOpenStudentPracticeOnceTheFirstPoolIsCompleteWhenItWasTurnedOnWithoutQuestions() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        assertThat(request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class).openStudentPracticeWhenComplete()).isFalse();

        // as setup does: turned on before the pool holds a question in use, practice waits for the first complete pool
        HyperionCourseSettingsDTO requested = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(requested.openStudentPracticeWhenComplete()).isTrue();
        assertThat(requested.studentPracticeEnabled()).isFalse();

        // a build that leaves questions to generate keeps practice closed
        generationFails.set(true);
        request.performMvcRequest(post(pool + "/build")).andExpect(status().isAccepted());
        awaitBuild();
        assertThat(poolService.getProgress(courseId).toGenerate()).isPositive();
        HyperionCourseSettingsDTO incomplete = request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(incomplete.studentPracticeEnabled()).isFalse();
        assertThat(incomplete.openStudentPracticeWhenComplete()).isTrue();

        // the build after which nothing is left to generate or judge opens practice and clears the request
        generationFails.set(false);
        request.performMvcRequest(post(pool + "/build")).andExpect(status().isAccepted());
        awaitBuild();
        QuizQuestionPoolProgressDTO complete = poolService.getProgress(courseId);
        assertThat(complete.toGenerate() + complete.toJudge()).isZero();
        HyperionCourseSettingsDTO opened = request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(opened.studentPracticeEnabled()).isTrue();
        assertThat(opened.openStudentPracticeWhenComplete()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldNotOpenStudentPracticeAfterACompleteBuildWhileTheCourseUsesOnlyReviewedQuestions() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        settingsService.setOnlyReviewedQuestions(courseId, true);

        // setup records its request to open practice once the first pool is complete, without opening practice
        HyperionCourseSettingsDTO requested = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, true),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(requested.studentPracticeEnabled()).isFalse();
        assertThat(requested.openStudentPracticeWhenComplete()).isTrue();

        // a complete build opens nothing, also once a reviewed question exists, and keeps the request
        build();
        QuizQuestionPoolProgressDTO complete = poolService.getProgress(courseId);
        assertThat(complete.toGenerate() + complete.toJudge()).isZero();
        assertThat(request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class).studentPracticeEnabled()).isFalse();
        QuizQuestionPoolItemRowDTO accepted = itemRepository.findPoolPageForCourse(courseId, List.of(), List.of(), PageRequest.of(0, 1)).getContent().getFirst();
        itemRepository.markReviewed(accepted.id(), accepted.version(), userUtilService.getUserByLogin(TEST_PREFIX + "instructor1").getId(), ZonedDateTime.now());
        assertThat(itemRepository.hasPracticeEligibleQuestions(courseId)).isTrue();
        build();
        HyperionCourseSettingsDTO stillClosed = request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(stillClosed.studentPracticeEnabled()).isFalse();
        assertThat(stillClosed.openStudentPracticeWhenComplete()).isTrue();

        // once the course uses every question again, the next complete build opens practice as setup asked
        settingsService.setOnlyReviewedQuestions(courseId, false);
        build();
        HyperionCourseSettingsDTO opened = request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(opened.studentPracticeEnabled()).isTrue();
        assertThat(opened.openStudentPracticeWhenComplete()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldOpenStudentPracticeByHandAtOnceWhileTheCourseUsesOnlyReviewedQuestionsEvenWithoutAReviewedQuestion() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
        // the course uses every question: setup and the switch alike wait for the first complete pool while it holds no question in use
        HyperionCourseSettingsDTO waiting = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, true),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(waiting.studentPracticeEnabled()).isFalse();
        assertThat(waiting.openStudentPracticeWhenComplete()).isTrue();
        request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(false, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);

        settingsService.setOnlyReviewedQuestions(courseId, true);
        saveItemInUse(SINGLE_CHOICE, 1);
        assertThat(itemRepository.hasPracticeEligibleQuestions(courseId)).as("no question is reviewed").isFalse();
        HyperionCourseSettingsDTO opened = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);

        assertThat(opened.studentPracticeEnabled()).isTrue();
        assertThat(opened.openStudentPracticeWhenComplete()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldKeepStudentPracticeClosedAfterACompleteBuildThatNobodyAskedToOpenIt() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";

        request.performMvcRequest(post(pool + "/build")).andExpect(status().isAccepted());
        awaitBuild();

        assertThat(poolService.getProgress(courseId).toGenerate()).isZero();
        HyperionCourseSettingsDTO settings = request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(settings.studentPracticeEnabled()).isFalse();
        assertThat(settings.openStudentPracticeWhenComplete()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldCancelOpeningStudentPracticeOnceThePoolIsCompleteWhenItIsTurnedOff() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String pool = "/api/hyperion/courses/" + courseId + "/quiz-question-pool";

        request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null), HyperionCourseSettingsDTO.class, HttpStatus.OK);
        HyperionCourseSettingsDTO turnedOff = request.putWithResponseBody(pool + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(false, null),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);
        assertThat(turnedOff.studentPracticeEnabled()).isFalse();
        assertThat(turnedOff.openStudentPracticeWhenComplete()).isFalse();

        request.performMvcRequest(post(pool + "/build")).andExpect(status().isAccepted());
        awaitBuild();

        HyperionCourseSettingsDTO keptOff = request.get(pool + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(keptOff.studentPracticeEnabled()).as("the complete pool does not open practice the instructor turned off").isFalse();
        assertThat(keptOff.openStudentPracticeWhenComplete()).isFalse();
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
        String settings = "/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings";

        // a payload without the questions per 10 slides, such as one written for the former counts per lecture unit, is refused
        request.performMvcRequest(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(settings).contentType(MediaType.APPLICATION_JSON).content(
                "{ \"poolGenerationEnabled\": true, \"singleChoiceQuestionsPerLectureUnit\": 12, \"multipleChoiceEnabled\": false, \"multipleChoiceQuestionsPerLectureUnit\": 12, "
                        + "\"multipleChoiceMinCorrectOptions\": 1, \"multipleChoiceMaxCorrectOptions\": 4, \"easyPercent\": 20, \"mediumPercent\": 50, \"hardPercent\": 30 }"))
                .andExpect(status().isBadRequest());
        for (int outside : new int[] { -1, 0, 51, 120 }) {
            request.put(settings, new HyperionCourseSettingsDTO(true, outside, false, 10, 1, 4, 20, 50, 30, null, null, null, null, null, null), HttpStatus.BAD_REQUEST);
            request.put(settings, new HyperionCourseSettingsDTO(true, 10, true, outside, 1, 4, 20, 50, 30, null, null, null, null, null, null), HttpStatus.BAD_REQUEST);
        }
        assertThat(request.get(settings, HttpStatus.OK, HyperionCourseSettingsDTO.class).singleChoiceQuestionsPerTenSlides()).isEqualTo(QUESTIONS_PER_TEN_SLIDES);

        request.putWithResponseBody(settings, new HyperionCourseSettingsDTO(true, 1, true, 50, 1, 4, 20, 50, 30, null, null, null, null, null, null),
                HyperionCourseSettingsDTO.class, HttpStatus.OK);
        HyperionCourseSettingsDTO bounds = request.get(settings, HttpStatus.OK, HyperionCourseSettingsDTO.class);
        assertThat(bounds.singleChoiceQuestionsPerTenSlides()).isEqualTo(1);
        assertThat(bounds.multipleChoiceQuestionsPerTenSlides()).isEqualTo(50);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRejectACorrectOptionRangeThatIsOutOfOrder() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");

        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 10, true, 10, 3, 2, 20, 50, 30, null, null, null, null, null, null), HttpStatus.BAD_REQUEST);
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

        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings",
                new HyperionCourseSettingsDTO(true, 10, false, 10, 1, 4, 30, 50, 30, null, null, null, null, null, null), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnForbiddenForEditorOnSettings() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/settings", HttpStatus.FORBIDDEN, HyperionCourseSettingsDTO.class);
        QuizQuestionPoolToggleDTO enabled = new QuizQuestionPoolToggleDTO(true);
        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null), HttpStatus.FORBIDDEN);
        request.put("/api/hyperion/courses/" + courseId + "/quiz-question-pool/overnight-generation", enabled, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldExcludeAQuestionAndUseItAgainForEditor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveJudgedItem(courseId);

        QuizQuestionPoolItemDTO excluded = review(item.getId(), QuizQuestionReviewState.EXCLUDED);
        assertThat(excluded.reviewState()).isEqualTo(QuizQuestionReviewState.EXCLUDED);
        assertThat(excluded.competencies()).singleElement().satisfies(competency -> assertThat(competency.title()).isNotBlank());
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.EXCLUDED);

        assertThat(review(item.getId(), QuizQuestionReviewState.PENDING).reviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRefuseToExcludeAQuestionTheFilterRejected() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem rejected = saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 1, QuizQuestionReviewState.PENDING, false);

        request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + rejected.getId() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.EXCLUDED), QuizQuestionPoolItemDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(itemRepository.findByIdElseThrow(rejected.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldDrawQuestionsInUseForEditorAndRotateThroughThePool() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem first = saveItemInUse(SINGLE_CHOICE, 1);
        QuizQuestionPoolItem second = saveItemInUse(MULTIPLE_CHOICE, 1);
        QuizQuestionPoolItem third = saveItemInUse(SINGLE_CHOICE, 2);
        savePendingItem(courseId);

        QuizQuestionPoolSelectionDTO firstDraw = select(null, 2);

        assertThat(firstDraw.requested()).isEqualTo(2);
        assertThat(firstDraw.questions()).extracting(QuizQuestionPoolItemDTO::id).containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(firstDraw.questions()).allSatisfy(question -> {
            assertThat(question.question()).isNotNull();
            assertThat(question.competencies()).singleElement().satisfies(competency -> assertThat(competency.title()).isNotBlank());
            assertThat(question.lectureUnitName()).isNotBlank();
        });
        assertThat(itemRepository.findByIdElseThrow(first.getId()).getSelectionCount()).isEqualTo(1);
        assertThat(itemRepository.findByIdElseThrow(third.getId()).getSelectionCount()).isZero();

        assertThat(select(null, 2).questions()).extracting(QuizQuestionPoolItemDTO::id).contains(third.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldListTheQuestionsADrawMayTake() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem first = saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 1);
        QuizQuestionPoolItem second = saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 2);
        QuizQuestionPoolItem multipleChoice = saveItemInUse(QuizQuestionGenerationType.MULTIPLE_CHOICE, 3);
        saveJudgedItem(QuizQuestionGenerationType.MULTIPLE_CHOICE, 4, QuizQuestionReviewState.EXCLUDED, true);
        savePendingItem(courseId);

        List<QuizQuestionPoolSelectionCandidateDTO> candidates = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/selection-candidates", HttpStatus.OK,
                QuizQuestionPoolSelectionCandidateDTO.class);

        assertThat(candidates).containsExactlyInAnyOrder(
                new QuizQuestionPoolSelectionCandidateDTO(first.getId(), firstCompetency.getId(), firstTextUnit.getId(), QuizQuestionGenerationType.SINGLE_CHOICE,
                        QuizQuestionDifficulty.MEDIUM),
                new QuizQuestionPoolSelectionCandidateDTO(second.getId(), firstCompetency.getId(), firstTextUnit.getId(), QuizQuestionGenerationType.SINGLE_CHOICE,
                        QuizQuestionDifficulty.MEDIUM),
                new QuizQuestionPoolSelectionCandidateDTO(multipleChoice.getId(), firstCompetency.getId(), firstTextUnit.getId(), QuizQuestionGenerationType.MULTIPLE_CHOICE,
                        QuizQuestionDifficulty.MEDIUM));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnSelectionCandidates() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");

        request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/selection-candidates", HttpStatus.FORBIDDEN, QuizQuestionPoolSelectionCandidateDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldDrawEveryQuestionTheFilterAcceptedUnlessAnInstructorExcludedIt() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem accepted = saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 1);
        QuizQuestionPoolItem flagged = withFlaggedDecision(saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 2));
        QuizQuestionPoolItem repaired = saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 3);
        repaired.setDecision(new QuizQuestionFilterDecisionDTO(true, 1.0, List.of(new QuizQuestionFilterVerdictDTO(QuizQuestionFailureMode.EXPLANATION, 0, false, "Repaired: b")),
                "repaired", true));
        itemRepository.save(repaired);
        saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 4, QuizQuestionReviewState.PENDING, false);
        saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 5, QuizQuestionReviewState.EXCLUDED, true);
        saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 6, QuizQuestionReviewState.EXCLUDED, false);
        QuizQuestionPoolItem withoutQuestion = saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 7);
        withoutQuestion.setQuestion(null);
        itemRepository.save(withoutQuestion);

        List<QuizQuestionPoolSelectionCandidateDTO> candidates = request.getList("/api/hyperion/courses/" + courseId + "/quiz-question-pool/selection-candidates", HttpStatus.OK,
                QuizQuestionPoolSelectionCandidateDTO.class);
        QuizQuestionPoolSelectionDTO draw = request.postWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/select",
                new QuizQuestionPoolSelectionRequestDTO(List.of(firstCompetency.getId()), null, 10, null, null), QuizQuestionPoolSelectionDTO.class, HttpStatus.OK);

        assertThat(candidates).extracting(QuizQuestionPoolSelectionCandidateDTO::questionId).containsExactlyInAnyOrder(accepted.getId(), flagged.getId(), repaired.getId());
        assertThat(draw.questions()).extracting(QuizQuestionPoolItemDTO::id).containsExactlyInAnyOrder(accepted.getId(), flagged.getId(), repaired.getId());
    }

    @Test
    void shouldKeepAnExclusionMadeWhileADrawIsRecorded() {
        QuizQuestionPoolItem item = saveItemInUse(QuizQuestionGenerationType.SINGLE_CHOICE, 1);
        QuizQuestionPoolItem drawn = itemRepository.findByIdElseThrow(item.getId());
        itemRepository.exclude(item.getId(), ZonedDateTime.now());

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
    void shouldEditAQuestionTheFilterAcceptedAndRevertItForEditor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.PENDING);
        GeneratedQuizQuestionDTO generated = item.getQuestion();

        QuizQuestionPoolItemDTO edited = putEdit(item.getId(), edit("  While loops ", 1));

        GeneratedQuizQuestionDTO expected = new GeneratedQuizQuestionDTO(SINGLE_CHOICE, "While loops", EDITED_TEXT,
                List.of(new GeneratedQuizAnswerOptionDTO(EDITED_OPTIONS.get(0), false, null, "Explained 0"),
                        new GeneratedQuizAnswerOptionDTO(EDITED_OPTIONS.get(1), true, null, "Explained 1"),
                        new GeneratedQuizAnswerOptionDTO(EDITED_OPTIONS.get(2), false, null, "Explained 2"),
                        new GeneratedQuizAnswerOptionDTO(EDITED_OPTIONS.get(3), false, null, "Explained 3")),
                null, "Edited explanation.");
        assertThat(edited.question()).isEqualTo(expected);
        assertThat(edited.editedAt()).isNotNull();
        assertThat(edited.materialChanged()).isFalse();
        assertThat(edited.competencies()).extracting(competency -> competency.id()).containsExactly(firstCompetency.getId());
        QuizQuestionPoolItem stored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(stored.getQuestion()).isEqualTo(expected);
        assertThat(stored.getOriginalQuestion()).isEqualTo(generated);
        assertThat(stored.getTestedLines()).containsExactly("l1");
        assertThat(stored.getEditedAt()).isNotNull();

        // quizzes draw the edited question
        assertThat(select(null, 1).questions()).singleElement().satisfies(question -> assertThat(question.question().title()).isEqualTo("While loops"));

        // a second edit keeps the generated question as the original
        long versionBeforeTheSecondEdit = itemRepository.findByIdElseThrow(item.getId()).getVersion();
        putEdit(item.getId(), edit("Do-while loops", 2));
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getOriginalQuestion()).isEqualTo(generated);

        // a revert confirmed on the question before the second edit would discard that edit unseen, so it is refused
        request.post(questionPath(item.getId()) + "/revert", new QuizQuestionPoolRevertDTO(versionBeforeTheSecondEdit), HttpStatus.CONFLICT);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getQuestion().title()).isEqualTo("Do-while loops");

        QuizQuestionPoolItemDTO reverted = revert(item.getId());
        assertThat(reverted.question()).isEqualTo(generated);
        assertThat(reverted.editedAt()).isNull();
        QuizQuestionPoolItem restored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(restored.getQuestion()).isEqualTo(generated);
        assertThat(restored.getOriginalQuestion()).isNull();
        assertThat(restored.getEditedAt()).isNull();

        // a question that is not edited has nothing to revert to
        request.performMvcRequest(post(questionPath(item.getId()) + "/revert").contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(new QuizQuestionPoolRevertDTO(itemRepository.findByIdElseThrow(item.getId()).getVersion()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("notEdited"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldEditAnExcludedQuestionAndLeaveAnUnchangedQuestionUnedited() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.EXCLUDED);
        GeneratedQuizQuestionDTO generated = item.getQuestion();
        List<QuizQuestionPoolEditOptionDTO> sameOptions = generated.options().stream()
                .map(option -> new QuizQuestionPoolEditOptionDTO(option.text(), option.correct(), option.explanation())).toList();

        QuizQuestionPoolItemDTO unchanged = putEdit(item.getId(),
                new QuizQuestionPoolEditDTO(generated.title(), generated.questionText(), sameOptions, generated.explanation(), ANY_VERSION));
        assertThat(unchanged.editedAt()).isNull();
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getOriginalQuestion()).isNull();

        QuizQuestionPoolItemDTO edited = putEdit(item.getId(), edit("While loops", 0));
        assertThat(edited.reviewState()).isEqualTo(QuizQuestionReviewState.EXCLUDED);
        assertThat(edited.editedAt()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRefuseAnEditMadeOnAVersionOfTheQuestionThatChangedSince() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.PENDING);
        // two editors load the question; the first one saves an edit
        long loaded = itemRepository.findByIdElseThrow(item.getId()).getVersion();
        QuizQuestionPoolItemDTO first = putEdit(item.getId(), edit("While loops", 0));
        assertThat(first.version()).isGreaterThan(loaded);

        QuizQuestionPoolEditDTO stale = edit("Do-while loops", 1);
        request.performMvcRequest(put(questionPath(item.getId())).contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(new QuizQuestionPoolEditDTO(stale.title(), stale.questionText(), stale.options(), stale.explanation(), loaded))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorKey").value("questionChanged"));

        assertThat(itemRepository.findByIdElseThrow(item.getId()).getQuestion().title()).isEqualTo("While loops");
        // an edit on the version the first edit returned is saved
        QuizQuestionPoolEditDTO next = edit("Do-while loops", 1);
        assertThat(request.putWithResponseBody(questionPath(item.getId()),
                new QuizQuestionPoolEditDTO(next.title(), next.questionText(), next.options(), next.explanation(), first.version()), QuizQuestionPoolItemDTO.class, HttpStatus.OK)
                .question().title()).isEqualTo("Do-while loops");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRefuseAnEditThatFailsTheChecksOfAGeneratedQuestion() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        settingsService.updateSettings(courseId, defaults -> new HyperionCourseSettings(false, QUESTIONS_PER_TEN_SLIDES, true,
                HyperionCourseSettings.DEFAULT_QUESTIONS_PER_TEN_SLIDES, 2, 3, 20, 50, 30, false, false, false));
        QuizQuestionPoolItem single = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.PENDING);
        QuizQuestionPoolItem multiple = saveAcceptedQuestion(MULTIPLE_CHOICE, QuizQuestionReviewState.PENDING);
        List<QuizQuestionPoolEditOptionDTO> options = edit("While loops", 0).options();

        expectDefect(single, edit("While loops", 0, 1), "CORRECT_COUNT");
        expectDefect(single, edit(" ", 0), "BLANK_TEXT");
        expectDefect(single, new QuizQuestionPoolEditDTO("While loops", EDITED_TEXT, options.subList(0, 3), null, ANY_VERSION), "OPTION_COUNT");
        expectDefect(single,
                new QuizQuestionPoolEditDTO("While loops", EDITED_TEXT,
                        List.of(options.get(0), options.get(1), options.get(2), new QuizQuestionPoolEditOptionDTO(options.get(1).text() + ".", false, null)), null, ANY_VERSION),
                "DUPLICATE_OPTIONS");
        expectDefect(single,
                new QuizQuestionPoolEditDTO("While loops", EDITED_TEXT,
                        List.of(options.get(0), options.get(1), options.get(2), new QuizQuestionPoolEditOptionDTO("All of the above", false, null)), null, ANY_VERSION),
                "BANNED_CONSTRUCTION");
        // the course asks for two or three correct options in a multiple-choice question
        expectDefect(multiple, edit("While loops", 0), "CORRECT_COUNT").andExpect(jsonPath("$.params.minCorrectOptions").value(2))
                .andExpect(jsonPath("$.params.maxCorrectOptions").value(3));
        expectDefect(multiple, edit("While loops", 0, 1, 2, 3), "CORRECT_COUNT");
        assertThat(itemRepository.findAllById(List.of(single.getId(), multiple.getId()))).extracting(QuizQuestionPoolItem::getId).containsExactlyInAnyOrder(single.getId(),
                multiple.getId());
        assertThat(itemRepository.findAllById(List.of(single.getId(), multiple.getId()))).allSatisfy(item -> {
            assertThat(item.getEditedAt()).isNull();
            assertThat(item.getOriginalQuestion()).isNull();
        });
        // nor did a refused edit store any of its content
        assertThat(itemRepository.findByIdElseThrow(single.getId()).getQuestion()).isEqualTo(single.getQuestion());
        assertThat(itemRepository.findByIdElseThrow(multiple.getId()).getQuestion()).isEqualTo(multiple.getQuestion());

        QuizQuestionPoolItemDTO edited = putEdit(multiple.getId(), edit("While loops", 0, 2));
        assertThat(edited.question().type()).isEqualTo(MULTIPLE_CHOICE);
        assertThat(edited.question().options()).filteredOn(GeneratedQuizAnswerOptionDTO::correct).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRefuseToEditAQuestionTheFilterRejectedOrHasNotJudged() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem rejected = saveJudgedItem(QuizQuestionGenerationType.SINGLE_CHOICE, 1, QuizQuestionReviewState.PENDING, false);
        QuizQuestionPoolItem pending = savePendingItem(courseId);

        for (QuizQuestionPoolItem item : List.of(rejected, pending)) {
            request.performMvcRequest(put(questionPath(item.getId())).contentType(MediaType.APPLICATION_JSON)
                    .content(jsonMapper.writeValueAsString(onStoredVersion(item.getId(), edit("While loops", 0))))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorKey").value("notAccepted"));
            assertThat(itemRepository.findByIdElseThrow(item.getId()).getEditedAt()).isNull();
        }
        assertThat(itemRepository.findByIdElseThrow(rejected.getId()).getQuestion().title()).isEqualTo("Question 1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldNotEditOrRevertAQuestionOfAnotherCourse() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionReviewState.PENDING);
        Course other = CourseFactory.generateMinimalCourse();
        other.setTitle("Hyperion Pool Other Course");
        other = courseRepository.save(other);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "editor1"), other, CourseRole.EDITOR);
        String otherPath = "/api/hyperion/courses/" + other.getId() + "/quiz-question-pool/questions/" + item.getId();

        request.putWithResponseBody(otherPath, edit("While loops", 0), QuizQuestionPoolItemDTO.class, HttpStatus.NOT_FOUND);
        request.post(otherPath + "/revert", new QuizQuestionPoolRevertDTO(item.getVersion()), HttpStatus.NOT_FOUND);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getEditedAt()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRefuseTheWritesOfTheCourseToAnInstructorOfAnotherCourse() throws Exception {
        // an edited question, so that a revert would change it as well
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.PENDING);
        putEdit(item.getId(), edit("While loops", 0));
        QuizQuestionPoolItem before = itemRepository.findByIdElseThrow(item.getId());
        HyperionCourseSettingsDTO settingsBefore = settingsService.getManagementSettings(courseId);

        // course roles do not carry over: an instructor of another course holds no role in the test course
        User outsider = userUtilService.createAndSaveUser(TEST_PREFIX + "otherinstructor");
        Course other = CourseFactory.generateMinimalCourse();
        other.setTitle("Hyperion Pool Outsider Course");
        other = courseRepository.save(other);
        userUtilService.enrollUserInCourse(outsider, other, CourseRole.INSTRUCTOR);
        userUtilService.changeUser(TEST_PREFIX + "otherinstructor");

        request.putWithResponseBody(questionPath(item.getId()) + "/reviewed", new QuizQuestionPoolReviewedDTO(true, before.getVersion()), QuizQuestionPoolItemDTO.class,
                HttpStatus.FORBIDDEN);
        request.putWithResponseBody(questionPath(item.getId()), onStoredVersion(item.getId(), edit("Do-while loops", 1)), QuizQuestionPoolItemDTO.class, HttpStatus.FORBIDDEN);
        request.post(questionPath(item.getId()) + "/revert", new QuizQuestionPoolRevertDTO(before.getVersion()), HttpStatus.FORBIDDEN);
        request.putWithResponseBody(pool() + "/student-practice", new QuizQuestionPoolStudentPracticeDTO(true, null), HyperionCourseSettingsDTO.class, HttpStatus.FORBIDDEN);

        QuizQuestionPoolItem after = itemRepository.findByIdElseThrow(item.getId());
        assertThat(after.getVersion()).isEqualTo(before.getVersion());
        assertThat(after.getQuestion()).isEqualTo(before.getQuestion());
        assertThat(after.getOriginalQuestion()).isEqualTo(before.getOriginalQuestion());
        assertThat(after.getEditorId()).isEqualTo(before.getEditorId());
        assertThat(after.getReviewerId()).isNull();
        assertThat(after.getReviewedAt()).isNull();
        assertThat(settingsService.getManagementSettings(courseId)).isEqualTo(settingsBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRefuseAnEditWithTooLongTextsOrTooManyOptionsBeforeCheckingIt() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.PENDING);
        long version = storedVersion(item.getId());
        QuizQuestionPoolEditDTO valid = edit("While loops", 0);
        List<QuizQuestionPoolEditOptionDTO> options = valid.options();
        String tooLongExplanation = "y".repeat(Constants.MAX_QUIZ_EXPLANATION_LENGTH + 1);

        expectInvalidBody(item, new QuizQuestionPoolEditDTO("T".repeat(HyperionQuizQuestionChecks.MAX_QUESTION_TITLE_LENGTH + 1), EDITED_TEXT, options, null, ANY_VERSION),
                "title");
        expectInvalidBody(item, new QuizQuestionPoolEditDTO("While loops", "x".repeat(HyperionQuizQuestionChecks.MAX_QUESTION_TEXT_LENGTH + 1), options, null, ANY_VERSION),
                "questionText");
        expectInvalidBody(item,
                new QuizQuestionPoolEditDTO("While loops", EDITED_TEXT,
                        List.of(options.get(0), options.get(1), options.get(2),
                                new QuizQuestionPoolEditOptionDTO("z".repeat(HyperionQuizQuestionChecks.MAX_OPTION_TEXT_LENGTH + 1), false, null)),
                        null, ANY_VERSION),
                "options[3].text");
        expectInvalidBody(item, new QuizQuestionPoolEditDTO("While loops", EDITED_TEXT,
                List.of(options.get(0), options.get(1), options.get(2), new QuizQuestionPoolEditOptionDTO(options.get(3).text(), false, tooLongExplanation)), null, ANY_VERSION),
                "options[3].explanation");
        expectInvalidBody(item, new QuizQuestionPoolEditDTO("While loops", EDITED_TEXT, options, tooLongExplanation, ANY_VERSION), "explanation");
        List<QuizQuestionPoolEditOptionDTO> fiveOptions = new ArrayList<>(options);
        fiveOptions.add(new QuizQuestionPoolEditOptionDTO("It ends the program", false, null));
        expectInvalidBody(item, new QuizQuestionPoolEditDTO("While loops", EDITED_TEXT, fiveOptions, null, ANY_VERSION), "options");

        // none of the refused edits stored anything
        QuizQuestionPoolItem stored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(stored.getVersion()).isEqualTo(version);
        assertThat(stored.getQuestion()).isEqualTo(item.getQuestion());
        assertThat(stored.getOriginalQuestion()).isNull();
        assertThat(stored.getEditedAt()).isNull();

        // the bounds refuse nothing the checks accept: an edit at every limit is stored
        String title = "T".repeat(HyperionQuizQuestionChecks.MAX_QUESTION_TITLE_LENGTH);
        String text = EDITED_TEXT + " " + "x".repeat(HyperionQuizQuestionChecks.MAX_QUESTION_TEXT_LENGTH - EDITED_TEXT.length() - 1);
        String optionText = options.getFirst().text() + " " + "z".repeat(HyperionQuizQuestionChecks.MAX_OPTION_TEXT_LENGTH - options.getFirst().text().length() - 1);
        String explanation = "y".repeat(Constants.MAX_QUIZ_EXPLANATION_LENGTH);
        List<QuizQuestionPoolEditOptionDTO> atLimit = List.of(new QuizQuestionPoolEditOptionDTO(optionText, true, explanation), options.get(1), options.get(2), options.get(3));
        GeneratedQuizQuestionDTO edited = putEdit(item.getId(), new QuizQuestionPoolEditDTO(title, text, atLimit, explanation, ANY_VERSION)).question();
        assertThat(edited.title()).isEqualTo(title);
        assertThat(edited.questionText()).isEqualTo(text);
        assertThat(edited.options().getFirst().text()).isEqualTo(optionText);
        assertThat(edited.options().getFirst().explanation()).isEqualTo(explanation);
        assertThat(edited.explanation()).isEqualTo(explanation);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnEditAndRevert() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionReviewState.PENDING);

        request.putWithResponseBody(questionPath(item.getId()), edit("While loops", 0), QuizQuestionPoolItemDTO.class, HttpStatus.FORBIDDEN);
        request.post(questionPath(item.getId()) + "/revert", new QuizQuestionPoolRevertDTO(item.getVersion()), HttpStatus.FORBIDDEN);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getEditedAt()).isNull();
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
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.EXCLUDED), QuizQuestionPoolItemDTO.class, HttpStatus.NOT_FOUND);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRejectAReviewOfAQuestionThatIsNotJudgedYet() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = savePendingItem(courseId);

        request.putWithResponseBody("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + item.getId() + "/review",
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.EXCLUDED), QuizQuestionPoolItemDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldMarkAQuestionAsReviewedAndRemoveTheMarkForEditor() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        User editor = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveItemInUse(SINGLE_CHOICE, 1);
        long version = itemRepository.findByIdElseThrow(item.getId()).getVersion();

        QuizQuestionPoolItemDTO reviewed = markReviewed(item.getId(), true);

        assertThat(reviewed.reviewedAt()).isNotNull();
        assertThat(reviewed.reviewerName()).isEqualTo(editor.getName());
        assertThat(reviewed.reviewState()).isEqualTo(QuizQuestionReviewState.PENDING);
        assertThat(reviewed.version()).as("a review leaves the version, so an edit opened before it still saves").isEqualTo(version);
        QuizQuestionPoolItem stored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(stored.getReviewerId()).isEqualTo(editor.getId());
        assertThat(stored.getReviewedAt()).isNotNull();
        assertThat(request.get(pool() + "/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).items()).singleElement().satisfies(listed -> {
            assertThat(listed.reviewerName()).isEqualTo(editor.getName());
            assertThat(listed.reviewedAt()).isNotNull();
        });

        QuizQuestionPoolItemDTO unmarked = markReviewed(item.getId(), false);

        assertThat(unmarked.reviewedAt()).isNull();
        assertThat(unmarked.reviewerName()).isNull();
        stored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(stored.getReviewerId()).isNull();
        assertThat(stored.getReviewedAt()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRefuseToMarkAnExcludedRejectedOrChangedQuestionOrOneOfAnotherCourseAsReviewed() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem excluded = saveJudgedItem(SINGLE_CHOICE, 1, QuizQuestionReviewState.EXCLUDED, true);
        QuizQuestionPoolItem rejected = saveJudgedItem(SINGLE_CHOICE, 2, QuizQuestionReviewState.PENDING, false);
        QuizQuestionPoolItem changed = saveItemInUse(SINGLE_CHOICE, 3);
        Course other = CourseFactory.generateMinimalCourse();
        other.setTitle("Hyperion Pool Other Review Course");
        other = courseRepository.save(other);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "editor1"), other, CourseRole.EDITOR);

        expectReviewedRefused(courseId, excluded.getId(), storedVersion(excluded.getId()), HttpStatus.BAD_REQUEST).andExpect(jsonPath("$.errorKey").value("excluded"));
        expectReviewedRefused(courseId, rejected.getId(), storedVersion(rejected.getId()), HttpStatus.BAD_REQUEST).andExpect(jsonPath("$.errorKey").value("notAccepted"));
        // the instructor saw an earlier version of the question, such as one another instructor edited since
        expectReviewedRefused(courseId, changed.getId(), storedVersion(changed.getId()) - 1, HttpStatus.CONFLICT).andExpect(jsonPath("$.errorKey").value("questionChanged"));
        expectReviewedRefused(other.getId(), changed.getId(), storedVersion(changed.getId()), HttpStatus.NOT_FOUND);

        assertThat(itemRepository.findAllById(List.of(excluded.getId(), rejected.getId(), changed.getId()))).allSatisfy(item -> assertThat(item.getReviewedAt()).isNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnForbiddenForTutorOnReviewed() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        QuizQuestionPoolItem item = saveItemInUse(SINGLE_CHOICE, 1);

        expectReviewedRefused(courseId, item.getId(), storedVersion(item.getId()), HttpStatus.FORBIDDEN);
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewedAt()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldRemoveTheReviewWhenTheQuestionIsExcludedOrEditedOrAnEditIsReverted() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.PENDING);
        GeneratedQuizQuestionDTO generated = item.getQuestion();

        // excluding removes the review, and using the question again does not bring it back
        markReviewed(item.getId(), true);
        assertThat(review(item.getId(), QuizQuestionReviewState.EXCLUDED).reviewedAt()).isNull();
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getReviewerId()).isNull();
        assertThat(review(item.getId(), QuizQuestionReviewState.PENDING).reviewedAt()).isNull();

        // an edit that changes nothing saves nothing and keeps the review
        markReviewed(item.getId(), true);
        List<QuizQuestionPoolEditOptionDTO> sameOptions = generated.options().stream()
                .map(option -> new QuizQuestionPoolEditOptionDTO(option.text(), option.correct(), option.explanation())).toList();
        assertThat(putEdit(item.getId(), new QuizQuestionPoolEditDTO(generated.title(), generated.questionText(), sameOptions, generated.explanation(), ANY_VERSION)).reviewedAt())
                .isNotNull();

        // an edit opened before the review still saves, and as no edit counts as a review, it removes the review
        QuizQuestionPoolItemDTO edited = putEdit(item.getId(), edit("While loops", 0));
        assertThat(edited.editedAt()).isNotNull();
        assertThat(edited.reviewedAt()).isNull();
        assertThat(edited.reviewerName()).isNull();
        QuizQuestionPoolItem stored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(stored.getReviewerId()).isNull();
        assertThat(stored.getReviewedAt()).isNull();

        // the edit removed every earlier review, so a review of the edited question vouches for the edited text only: reverting the edit restores a
        // text nobody reviewed in that form and removes the review
        assertThat(markReviewed(item.getId(), true).reviewedAt()).isNotNull();
        QuizQuestionPoolItemDTO reverted = revert(item.getId());
        assertThat(reverted.question()).isEqualTo(generated);
        assertThat(reverted.editedAt()).isNull();
        assertThat(reverted.reviewedAt()).isNull();
        assertThat(reverted.reviewerName()).isNull();
        stored = itemRepository.findByIdElseThrow(item.getId());
        assertThat(stored.getReviewerId()).isNull();
        assertThat(stored.getReviewedAt()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldNameWhoSavedTheLastEditAndForgetItOnRevert() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");
        User editor = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        QuizQuestionPoolItem item = saveAcceptedQuestion(SINGLE_CHOICE, QuizQuestionReviewState.PENDING);

        // an editor edits as well as an instructor, and the question names who saved the last edit
        QuizQuestionPoolItemDTO edited = putEdit(item.getId(), edit("While loops", 0));
        assertThat(edited.editedAt()).isNotNull();
        assertThat(edited.editorName()).isEqualTo(editor.getName());
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getEditorId()).isEqualTo(editor.getId());

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        assertThat(putEdit(item.getId(), edit("Do-while loops", 0)).editorName()).isEqualTo(instructor.getName());
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getEditorId()).isEqualTo(instructor.getId());
        assertThat(request.get(pool() + "/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).items()).singleElement()
                .satisfies(listed -> assertThat(listed.editorName()).isEqualTo(instructor.getName()));

        // reverting forgets the edit together with its editor
        QuizQuestionPoolItemDTO reverted = revert(item.getId());
        assertThat(reverted.editedAt()).isNull();
        assertThat(reverted.editorName()).isNull();
        assertThat(itemRepository.findByIdElseThrow(item.getId()).getEditorId()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldListAnEditWithoutEditorWhenTheEditorIsUnknownOrTheAccountIsGone() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // an edit whose editor the account deletion detached has none
        QuizQuestionPoolItem earlier = saveItemInUse(SINGLE_CHOICE, 1);
        putEdit(earlier.getId(), edit("Earlier edit", 0));
        // the account of an editor may also be a legacy tombstone, whose anonymised name is not shown
        QuizQuestionPoolItem ofTombstone = saveItemInUse(SINGLE_CHOICE, 2);
        putEdit(ofTombstone.getId(), edit("Edit of a deleted account", 0));
        User tombstone = userUtilService.createAndSaveUser(TEST_PREFIX + "edittombstone");
        tombstone.setDeleted(true);
        userTestRepository.save(tombstone);
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("UPDATE quiz_question_pool_item SET editor_id = NULL WHERE id = ?", earlier.getId());
            jdbcTemplate.update("UPDATE quiz_question_pool_item SET editor_id = ? WHERE id = ?", tombstone.getId(), ofTombstone.getId());
        });

        Map<Long, QuizQuestionPoolItemDTO> listed = request.get(pool() + "/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).items().stream()
                .collect(Collectors.toMap(QuizQuestionPoolItemDTO::id, listedItem -> listedItem));

        assertThat(List.of(listed.get(earlier.getId()), listed.get(ofTombstone.getId()))).allSatisfy(question -> {
            assertThat(question.editedAt()).isNotNull();
            assertThat(question.editorName()).isNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldUseOnlyReviewedQuestionsForDrawsAndPracticeWhileTheCourseAsksForThem() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        QuizQuestionPoolItem reviewed = saveItemInUse(SINGLE_CHOICE, 1);
        reviewed.setTestedLines(List.of("p1.1"));
        reviewed.setReviewerId(instructor.getId());
        reviewed.setReviewedAt(ZonedDateTime.now());
        reviewed = itemRepository.save(reviewed);
        QuizQuestionPoolItem unreviewed = saveItemInUse(SINGLE_CHOICE, 2);
        withTestedLines(unreviewed, "p2.1");
        // an approval carried over from the earlier version of the pool names no reviewer, nor does a review whose reviewer's account was deleted
        QuizQuestionPoolItem carriedOver = saveItemInUse(SINGLE_CHOICE, 3);
        carriedOver.setTestedLines(List.of("p3.1"));
        carriedOver.setReviewedAt(ZonedDateTime.now().minusDays(1));
        carriedOver = itemRepository.save(carriedOver);
        // the account of a reviewer may also be a legacy tombstone, whose anonymised name is not shown
        User tombstone = userUtilService.createAndSaveUser(TEST_PREFIX + "tombstone");
        tombstone.setDeleted(true);
        userTestRepository.save(tombstone);
        QuizQuestionPoolItem reviewerDeleted = saveItemInUse(SINGLE_CHOICE, 4);
        reviewerDeleted.setReviewerId(tombstone.getId());
        reviewerDeleted.setReviewedAt(ZonedDateTime.now());
        reviewerDeleted = itemRepository.save(reviewerDeleted);
        List<Long> all = List.of(reviewed.getId(), unreviewed.getId(), carriedOver.getId(), reviewerDeleted.getId());
        List<Long> reviewedOnes = List.of(reviewed.getId(), carriedOver.getId(), reviewerDeleted.getId());

        // while the setting is off, every question the filter accepted that no instructor excluded is used
        assertThat(candidateIds()).containsExactlyInAnyOrderElementsOf(all);
        assertThat(practiceCandidateIds()).containsExactlyInAnyOrderElementsOf(all);

        HyperionCourseSettingsDTO stored = putSettings(
                new HyperionCourseSettingsDTO(null, QUESTIONS_PER_TEN_SLIDES, false, 10, 1, 4, 20, 50, 30, null, null, null, true, null, null));
        assertThat(stored.onlyReviewedQuestions()).isTrue();
        assertThat(request.get(pool() + "/settings", HttpStatus.OK, HyperionCourseSettingsDTO.class).onlyReviewedQuestions()).isTrue();

        // the create-quiz counts, the draw, practice and the slide coverage take only the reviewed questions
        assertThat(candidateIds()).containsExactlyInAnyOrderElementsOf(reviewedOnes);
        assertThat(select(null, 10).questions()).extracting(QuizQuestionPoolItemDTO::id).containsExactlyInAnyOrderElementsOf(reviewedOnes);
        assertThat(practiceCandidateIds()).containsExactlyInAnyOrderElementsOf(reviewedOnes);
        assertThat(itemRepository.hasPracticeEligibleQuestions(courseId)).isTrue();
        assertThat(itemRepository.findTestedLinesOfItemsForUseByCourseId(courseId)).extracting(QuizQuestionPoolTestedLinesDTO::testedLines)
                .containsExactlyInAnyOrder(List.of("p1.1"), List.of("p3.1"));
        // the pool page still lists every question, and names the reviewer where it is known
        QuizQuestionPoolPageDTO page = request.get(pool() + "/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        assertThat(page.totalCount()).isEqualTo(4);
        Map<Long, QuizQuestionPoolItemDTO> listed = page.items().stream().collect(Collectors.toMap(QuizQuestionPoolItemDTO::id, listedItem -> listedItem));
        assertThat(listed.get(reviewed.getId()).reviewerName()).isEqualTo(instructor.getName());
        assertThat(listed.get(unreviewed.getId()).reviewedAt()).isNull();
        assertThat(listed.get(carriedOver.getId()).reviewedAt()).isNotNull();
        assertThat(listed.get(carriedOver.getId()).reviewerName()).isNull();
        assertThat(listed.get(reviewerDeleted.getId()).reviewedAt()).isNotNull();
        assertThat(listed.get(reviewerDeleted.getId()).reviewerName()).isNull();

        // without a reviewed question nothing is left to practice
        itemRepository.clearReview(reviewed.getId(), ZonedDateTime.now());
        itemRepository.clearReview(carriedOver.getId(), ZonedDateTime.now());
        itemRepository.clearReview(reviewerDeleted.getId(), ZonedDateTime.now());
        assertThat(itemRepository.hasPracticeEligibleQuestions(courseId)).isFalse();
        assertThat(candidateIds()).isEmpty();

        // an update that omits the setting keeps it, and turning it off uses every question again
        assertThat(
                putSettings(new HyperionCourseSettingsDTO(null, QUESTIONS_PER_TEN_SLIDES, false, 10, 1, 4, 20, 50, 30, null, null, null, null, null, null)).onlyReviewedQuestions())
                .isTrue();
        assertThat(putSettings(new HyperionCourseSettingsDTO(null, QUESTIONS_PER_TEN_SLIDES, false, 10, 1, 4, 20, 50, 30, null, null, null, false, null, null))
                .onlyReviewedQuestions()).isFalse();
        assertThat(candidateIds()).containsExactlyInAnyOrderElementsOf(all);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldTellTheSetupWhichUnitsWithMaterialNoCompetencyLinksAndWhetherAtlasCanReadThem() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        // a competency links every unit of the test course, and every one of them carries material
        QuizQuestionPoolSetupMaterialDTO allLinked = request.get(pool() + "/setup-material", HttpStatus.OK, QuizQuestionPoolSetupMaterialDTO.class);
        assertThat(allLinked.competencyCount()).isEqualTo(2);
        assertThat(allLinked.unitsWithMaterial()).isEqualTo(3);
        assertThat(allLinked.unlinkedUnits()).isNullOrEmpty();

        Lecture lecture = firstTextUnit.getLecture();
        TextUnit unlinkedText = lectureUtilService.createTextUnit(lecture);
        // Atlas reads only the description of a slide deck, never its PDF
        AttachmentVideoUnit undescribedDeck = lectureUtilService.createAttachmentVideoUnitWithSlidesAndFile(lecture, 1, true);
        undescribedDeck.setDescription(null);
        undescribedDeck = attachmentVideoUnitRepository.save(undescribedDeck);
        // units without material do not count
        lectureUtilService.createOnlineUnit(lecture);
        TextUnit blank = lectureUtilService.createTextUnit(lecture);
        blank.setContent(" ");
        textUnitRepository.save(blank);

        QuizQuestionPoolSetupMaterialDTO setup = request.get(pool() + "/setup-material", HttpStatus.OK, QuizQuestionPoolSetupMaterialDTO.class);

        assertThat(setup.competencyCount()).isEqualTo(2);
        assertThat(setup.unitsWithMaterial()).isEqualTo(5);
        assertThat(setup.unlinkedUnits()).containsExactlyInAnyOrder(new QuizQuestionPoolUnlinkedUnitDTO(unlinkedText.getId(), unlinkedText.getName(), lecture.getTitle(), true),
                new QuizQuestionPoolUnlinkedUnitDTO(undescribedDeck.getId(), undescribedDeck.getName(), lecture.getTitle(), false));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldTellTheSetupOfACourseWithoutCompetenciesAboutItsUnitsWithMaterial() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        Course bare = CourseFactory.generateMinimalCourse();
        bare.setTitle("Hyperion Pool Course Without Competencies");
        bare = courseRepository.save(bare);
        userUtilService.enrollUserInCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), bare, CourseRole.INSTRUCTOR);
        Lecture lecture = lectureUtilService.createLecture(bare);
        TextUnit unit = lectureUtilService.createTextUnit(lecture);

        QuizQuestionPoolSetupMaterialDTO setup = request.get("/api/hyperion/courses/" + bare.getId() + "/quiz-question-pool/setup-material", HttpStatus.OK,
                QuizQuestionPoolSetupMaterialDTO.class);

        assertThat(setup.competencyCount()).isZero();
        assertThat(setup.unitsWithMaterial()).isEqualTo(1);
        assertThat(setup.unlinkedUnits()).containsExactly(new QuizQuestionPoolUnlinkedUnitDTO(unit.getId(), unit.getName(), lecture.getTitle(), true));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void shouldReturnForbiddenForEditorOnSetupMaterial() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "editor1");

        request.get(pool() + "/setup-material", HttpStatus.FORBIDDEN, QuizQuestionPoolSetupMaterialDTO.class);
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
    void shouldDeleteTheQuestionsOfOneCompetencyWithTheFailedItemsOfItsUnitsAndThenTheWholePool() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        long firstId = firstCompetency.getId();
        QuizQuestionPoolItem question = inPool(savePendingItem(courseId, firstId, 1));
        QuizQuestionPoolItem excluded = inPool(savePendingItem(courseId, firstId, 2));
        excluded.setReviewState(QuizQuestionReviewState.EXCLUDED);
        itemRepository.save(excluded);
        QuizQuestionPoolItem rejected = saveJudgedItem(SINGLE_CHOICE, 3, QuizQuestionReviewState.PENDING, false);
        QuizQuestionPoolItem failedFilter = saveJudgedItem(SINGLE_CHOICE, 4, QuizQuestionReviewState.PENDING, false);
        failedFilter.setState(QuizQuestionPoolItemState.FAILED_FILTER);
        failedFilter.setAccepted(null);
        itemRepository.save(failedFilter);
        // a failed generation leaves no question and no competency behind, so only the unit ties these items to the competency
        QuizQuestionPoolItem failedGeneration = withoutCompetencies(failedItem(5, QuizQuestionPoolItemState.FAILED_GENERATION, "CALL_FAILED", 0));
        QuizQuestionPoolItem givenUp = withoutCompetencies(failedItem(6, QuizQuestionPoolItemState.ABANDONED, "NO_VALID_QUESTION:BLANK_TEXT", 2));
        QuizQuestionPoolItem ofOtherCompetency = inPool(savePendingItemOfUnit(secondCompetency.getId(), secondTextUnit.getId(), 7));
        QuizQuestionPoolItem failedOfOtherCompetency = withoutCompetencies(savePendingItemOfUnit(secondCompetency.getId(), secondTextUnit.getId(), 8));
        failedOfOtherCompetency.setState(QuizQuestionPoolItemState.FAILED_GENERATION);
        itemRepository.save(failedOfOtherCompetency);
        // A deleted competency can leave a listed question with no link. The filter did not select it.
        QuizQuestionPoolItem unlinked = withoutCompetencies(inPool(savePendingItem(courseId, firstId, 9)));

        QuizQuestionPoolDeletionDTO deleted = deleteQuestions(params("competencyIds", firstId));

        assertThat(deleted.deleted()).as("the questions the list shows, the excluded one included, but not the items that went with them").isEqualTo(2);
        assertThat(itemRepository.findAllById(List.of(question.getId(), excluded.getId(), rejected.getId(), failedFilter.getId(), failedGeneration.getId(), givenUp.getId())))
                .isEmpty();
        assertThat(itemRepository.findAllById(List.of(ofOtherCompetency.getId(), failedOfOtherCompetency.getId(), unlinked.getId()))).hasSize(3);

        assertThat(deleteQuestions(params()).deleted()).isEqualTo(2);
        assertThat(itemRepository.findAll()).noneMatch(item -> item.getCourse().getId() == courseId);
        assertThat(request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.OK, QuizQuestionPoolPageDTO.class).totalCount()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldDeleteEveryItemOfThePoolButCountNoQuestionWhenNoneWasAccepted() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        savePendingItem(courseId, firstCompetency.getId(), 1);
        saveJudgedItem(SINGLE_CHOICE, 2, QuizQuestionReviewState.PENDING, false);
        withoutCompetencies(failedItem(3, QuizQuestionPoolItemState.FAILED_GENERATION, "CALL_FAILED", 0));

        assertThat(deleteQuestions(params()).deleted()).isZero();

        assertThat(itemRepository.findAll()).noneMatch(item -> item.getCourse().getId() == courseId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRefuseTheSingleCompetencyOfTheEarlierDeleteRequestInsteadOfClearingThePool() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        QuizQuestionPoolItem item = savePendingItem(courseId, firstCompetency.getId(), 1);
        LinkedMultiValueMap<String, String> earlierForm = new LinkedMultiValueMap<>();
        earlierForm.add("competencyId", String.valueOf(firstCompetency.getId()));

        request.delete("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions", HttpStatus.BAD_REQUEST, earlierForm);

        assertThat(itemRepository.findById(item.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldKeepAQuestionWhenTheCompetencyItsLegacyColumnStillNamesIsDeleted() {
        // a migrated item that a later generation assigned to another competency still names its earlier competency in the unwritten legacy column
        Competency earlier = competencyUtilService.createCompetency(courseRepository.findByIdElseThrow(courseId), "earlier");
        QuizQuestionPoolItem item = saveItemInUse(SINGLE_CHOICE, 0);
        // the pool's connections do not commit on their own
        transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update("UPDATE quiz_question_pool_item SET competency_id = ? WHERE id = ?", earlier.getId(), item.getId()));

        transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update("DELETE FROM competency WHERE id = ?", earlier.getId()));

        assertThat(itemRepository.findById(item.getId())).isPresent();
        assertThat(jdbcTemplate.queryForObject("SELECT competency_id FROM quiz_question_pool_item WHERE id = ?", Long.class, item.getId())).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldGenerateAQuestionAgainWhoseOnlyCompetencyIsDeletedWhileItsUnitStaysLinkedToAnother() {
        // the unit is linked to the first competency and to another one, and its question assesses only the other one
        Competency deleted = competencyUtilService.createCompetency(courseRepository.findByIdElseThrow(courseId), "deleted");
        competencyUtilService.linkLectureUnitToCompetency(deleted, firstTextUnit);
        QuizQuestionPoolItem question = saveItemInUse(SINGLE_CHOICE, 0);
        question.setCompetencyIds(Set.of(deleted.getId()));
        itemRepository.save(question);
        // deleting that competency removes its links and, with them, the only competency of the question
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM competency_lecture_unit WHERE competency_id = ?", deleted.getId());
            jdbcTemplate.update("DELETE FROM competency WHERE id = ?", deleted.getId());
        });

        String leaseToken = buildService.tryStart(courseId);
        try {
            buildService.enqueue(courseRepository.findByIdElseThrow(courseId), leaseToken);
        }
        finally {
            buildService.release(courseId, leaseToken);
        }

        // no draw could take the question, yet it filled its cell; it goes, so the build generates its place anew
        assertThat(itemRepository.findById(question.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldListAndDeleteTheQuestionsOfCompetenciesWithinLectureUnitsAndOfLectureUnitsAlone() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String questions = pool() + "/questions";
        long otherCompetencyId = secondCompetency.getId();
        QuizQuestionPoolItem inUnit = inPool(savePendingItem(courseId, firstCompetency.getId(), 1));
        QuizQuestionPoolItem ofOtherCompetencyInUnit = inPool(savePendingItem(courseId, otherCompetencyId, 2));
        QuizQuestionPoolItem inOtherUnit = inPool(savePendingItemOfUnit(firstCompetency.getId(), slideDeckUnit.getId(), 3));
        QuizQuestionPoolItem pendingInUnit = savePendingItem(courseId, firstCompetency.getId(), 4);
        QuizQuestionPoolItem rejectedInUnit = saveJudgedItem(SINGLE_CHOICE, 5, QuizQuestionReviewState.PENDING, false);

        QuizQuestionPoolPageDTO ofUnit = request.get(questions + "?lectureUnitIds=" + firstTextUnit.getId(), HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        assertThat(ofUnit.items()).as("the questions of the pool, but not those still pending or rejected").extracting(QuizQuestionPoolItemDTO::id)
                .containsExactlyInAnyOrder(inUnit.getId(), ofOtherCompetencyInUnit.getId());
        assertThat(ofUnit.competencies()).as("the filters leave the competencies of the whole pool").hasSize(2);
        QuizQuestionPoolPageDTO ofCompetencyInUnit = request.get(questions + "?competencyIds=" + firstCompetency.getId() + "&lectureUnitIds=" + firstTextUnit.getId(),
                HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        assertThat(ofCompetencyInUnit.totalCount()).isEqualTo(1);
        assertThat(ofCompetencyInUnit.items()).extracting(QuizQuestionPoolItemDTO::id).containsExactly(inUnit.getId());

        // a question matches when it assesses any of the competencies and belongs to any of the lecture units
        assertThat(idsOf(questions + "?competencyIds=" + firstCompetency.getId() + "&competencyIds=" + otherCompetencyId)).containsExactlyInAnyOrder(inUnit.getId(),
                ofOtherCompetencyInUnit.getId(), inOtherUnit.getId());
        assertThat(idsOf(questions + "?lectureUnitIds=" + firstTextUnit.getId() + "&lectureUnitIds=" + slideDeckUnit.getId())).containsExactlyInAnyOrder(inUnit.getId(),
                ofOtherCompetencyInUnit.getId(), inOtherUnit.getId());
        assertThat(idsOf(questions + "?competencyIds=" + otherCompetencyId + "&lectureUnitIds=" + firstTextUnit.getId() + "&lectureUnitIds=" + slideDeckUnit.getId()))
                .containsExactly(ofOtherCompetencyInUnit.getId());
        assertThat(idsOf(questions + "?competencyIds=" + firstCompetency.getId() + "&competencyIds=" + otherCompetencyId + "&lectureUnitIds=" + slideDeckUnit.getId()))
                .containsExactly(inOtherUnit.getId());

        QuizQuestionPoolDeletionDTO deleted = deleteQuestions(
                params("competencyIds", firstCompetency.getId(), "competencyIds", otherCompetencyId, "lectureUnitIds", firstTextUnit.getId()));

        assertThat(deleted.deleted()).as("the questions of either competency in the unit; the pending and rejected items go along uncounted").isEqualTo(2);
        assertThat(itemRepository.findAllById(List.of(inUnit.getId(), ofOtherCompetencyInUnit.getId(), pendingInUnit.getId(), rejectedInUnit.getId()))).isEmpty();
        assertThat(itemRepository.findById(inOtherUnit.getId())).isPresent();

        // without a competency, the deletion takes every question of the lecture units, whatever it assesses and in every state
        QuizQuestionPoolItem ofOtherCompetencyInOtherUnit = savePendingItemOfUnit(otherCompetencyId, slideDeckUnit.getId(), 6);
        QuizQuestionPoolItem failedInOtherUnit = withoutCompetencies(savePendingItemOfUnit(firstCompetency.getId(), slideDeckUnit.getId(), 8));
        failedInOtherUnit.setState(QuizQuestionPoolItemState.FAILED_GENERATION);
        itemRepository.save(failedInOtherUnit);
        QuizQuestionPoolItem keptInUnit = savePendingItem(courseId, firstCompetency.getId(), 7);
        assertThat(deleteQuestions(params("lectureUnitIds", slideDeckUnit.getId())).deleted()).isEqualTo(1);
        assertThat(itemRepository.findAllById(List.of(inOtherUnit.getId(), ofOtherCompetencyInOtherUnit.getId(), failedInOtherUnit.getId()))).isEmpty();
        assertThat(itemRepository.findById(keptInUnit.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldPageTheFilteredQuestionsWithinTheMatchingOnes() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        long otherCompetencyId = secondCompetency.getId();
        List<Long> matching = new ArrayList<>();
        for (int index = 1; index <= 3; index++) {
            // the questions of the filters lie between others, which a page must skip rather than count
            matching.add(inPool(savePendingItem(courseId, firstCompetency.getId(), 2 * index)).getId());
            inPool(savePendingItem(courseId, otherCompetencyId, 2 * index + 1));
            inPool(savePendingItemOfUnit(firstCompetency.getId(), slideDeckUnit.getId(), 10 + index));
        }
        String filtered = pool() + "/questions?competencyIds=" + firstCompetency.getId() + "&lectureUnitIds=" + firstTextUnit.getId() + "&size=2";

        QuizQuestionPoolPageDTO first = request.get(filtered + "&page=0", HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        QuizQuestionPoolPageDTO second = request.get(filtered + "&page=1", HttpStatus.OK, QuizQuestionPoolPageDTO.class);

        assertThat(first.totalCount()).isEqualTo(3);
        assertThat(second.totalCount()).isEqualTo(3);
        assertThat(first.items()).extracting(QuizQuestionPoolItemDTO::id).hasSize(2).isSubsetOf(matching);
        assertThat(second.items()).as("the rest of the matching questions, none of the others").extracting(QuizQuestionPoolItemDTO::id).hasSize(1).isSubsetOf(matching)
                .doesNotContainAnyElementsOf(first.items().stream().map(QuizQuestionPoolItemDTO::id).toList());
    }

    /** The ids of the questions one page of the list holds. */
    private List<Long> idsOf(String path) throws Exception {
        List<QuizQuestionPoolItemDTO> items = request.get(path, HttpStatus.OK, QuizQuestionPoolPageDTO.class).items();
        return items == null ? List.of() : items.stream().map(QuizQuestionPoolItemDTO::id).toList();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldRefuseToDeleteInALectureUnitOutsideTheCourseOrDuringABuild() throws Exception {
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        String questions = "/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions";
        QuizQuestionPoolItem item = savePendingItem(courseId, firstCompetency.getId(), 1);

        Course other = CourseFactory.generateMinimalCourse();
        other.setTitle("Hyperion Pool Other Course");
        other = courseRepository.save(other);
        LectureUnit unitOfOtherCourse = lectureUtilService.createTextUnit(lectureUtilService.createLecture(other));
        LinkedMultiValueMap<String, String> ofOtherCourse = new LinkedMultiValueMap<>();
        ofOtherCourse.add("competencyIds", String.valueOf(firstCompetency.getId()));
        ofOtherCourse.add("lectureUnitIds", String.valueOf(firstTextUnit.getId()));
        ofOtherCourse.add("lectureUnitIds", String.valueOf(unitOfOtherCourse.getId()));
        request.delete(questions, HttpStatus.NOT_FOUND, ofOtherCourse);

        LinkedMultiValueMap<String, String> scope = new LinkedMultiValueMap<>();
        scope.add("competencyIds", String.valueOf(firstCompetency.getId()));
        scope.add("lectureUnitIds", String.valueOf(firstTextUnit.getId()));
        String leaseToken = buildService.tryStart(courseId);
        assertThat(leaseToken).isNotNull();
        try {
            request.delete(questions, HttpStatus.CONFLICT, scope);
        }
        finally {
            buildService.release(courseId, leaseToken);
        }
        assertThat(itemRepository.findById(item.getId())).isPresent();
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
                new QuizQuestionPoolReviewDTO(QuizQuestionReviewState.EXCLUDED), QuizQuestionPoolItemDTO.class, HttpStatus.FORBIDDEN);
    }

    /**
     * A question of the first text unit that the filter accepted, with four options of which the first is correct, testing line {@code l1}; the
     * only one of its type in its cell.
     */
    private QuizQuestionPoolItem saveAcceptedQuestion(QuizQuestionGenerationType type, QuizQuestionReviewState reviewState) {
        QuizQuestionPoolItem item = savePendingItem(courseId, firstCompetency.getId(), 0, type);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setReviewState(reviewState);
        item.setAccepted(true);
        item.setTestedLines(List.of("l1"));
        item.setQuestion(new GeneratedQuizQuestionDTO(type, "Loops", "What does a loop do?",
                List.of(new GeneratedQuizAnswerOptionDTO("It repeats a block of statements", true, null, "That is its purpose."),
                        new GeneratedQuizAnswerOptionDTO("It declares a variable", false, null, "That is a declaration."),
                        new GeneratedQuizAnswerOptionDTO("It defines a method", false, null, "That is a method declaration."),
                        new GeneratedQuizAnswerOptionDTO("It imports a package", false, null, "That is an import.")),
                null, "A loop repeats its body."));
        return itemRepository.save(item);
    }

    /** An edit with the given title, {@link #EDITED_TEXT}, the options {@link #EDITED_OPTIONS} correct at the given positions, and explanations. */
    private static QuizQuestionPoolEditDTO edit(String title, int... correctPositions) {
        Set<Integer> correct = IntStream.of(correctPositions).boxed().collect(Collectors.toSet());
        List<QuizQuestionPoolEditOptionDTO> options = IntStream.range(0, EDITED_OPTIONS.size())
                .mapToObj(index -> new QuizQuestionPoolEditOptionDTO(EDITED_OPTIONS.get(index), correct.contains(index), "Explained " + index)).toList();
        return new QuizQuestionPoolEditDTO(title, EDITED_TEXT, options, " Edited explanation. ", ANY_VERSION);
    }

    /** The edit as made on the item as it is stored now, the version an editor that loaded the item sends. */
    private QuizQuestionPoolEditDTO onStoredVersion(long itemId, QuizQuestionPoolEditDTO edit) {
        return new QuizQuestionPoolEditDTO(edit.title(), edit.questionText(), edit.options(), edit.explanation(), itemRepository.findByIdElseThrow(itemId).getVersion());
    }

    private String questionPath(long itemId) {
        return "/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions/" + itemId;
    }

    private String pool() {
        return "/api/hyperion/courses/" + courseId + "/quiz-question-pool";
    }

    /** Replaces the text of the first text unit, as an instructor who changes the unit's material does. */
    private void changeTextOfFirstTextUnit(String content) {
        TextUnit changed = textUnitRepository.findByIdElseThrow(firstTextUnit.getId());
        changed.setContent(content);
        textUnitRepository.save(changed);
    }

    /** The fingerprint of the material the pool's record of the unit names. */
    private String fingerprintOf(LectureUnit unit) {
        return lectureUnitRepository.findByCourseIdAndLectureUnitId(courseId, unit.getId()).orElseThrow().getFingerprint();
    }

    private ResultActions startBuild() throws Exception {
        return request.performMvcRequest(post(pool() + "/build")).andExpect(status().isAccepted());
    }

    private void build() throws Exception {
        startBuild();
        awaitBuild();
    }

    /** Builds the pool and expects the build to enqueue the given number of items. */
    private void build(int enqueued) throws Exception {
        startBuild().andExpect(jsonPath("$.enqueued").value(enqueued));
        awaitBuild();
    }

    private QuizQuestionPoolPlanDTO plan() throws Exception {
        return request.get(pool() + "/plan", HttpStatus.OK, QuizQuestionPoolPlanDTO.class);
    }

    private HyperionCourseSettingsDTO putSettings(HyperionCourseSettingsDTO settings) throws Exception {
        return request.putWithResponseBody(pool() + "/settings", settings, HyperionCourseSettingsDTO.class, HttpStatus.OK);
    }

    private List<QuizQuestionPoolLectureUnitDTO> lectureUnits() throws Exception {
        return request.getList(pool() + "/lecture-units", HttpStatus.OK, QuizQuestionPoolLectureUnitDTO.class);
    }

    /** The only entry of the given lecture unit in the list of lecture units. */
    private QuizQuestionPoolLectureUnitDTO lectureUnit(long lectureUnitId) throws Exception {
        List<QuizQuestionPoolLectureUnitDTO> units = lectureUnits().stream().filter(unit -> unit.lectureUnitId().equals(lectureUnitId)).toList();
        assertThat(units).hasSize(1);
        return units.getFirst();
    }

    private QuizQuestionPoolLectureUnitRelevanceDTO relevance(long lectureUnitId, boolean excluded) throws Exception {
        return request.putWithResponseBody(pool() + "/lecture-units/" + lectureUnitId + "/relevance", new QuizQuestionPoolLectureUnitRelevanceDTO(excluded),
                QuizQuestionPoolLectureUnitRelevanceDTO.class, HttpStatus.OK);
    }

    private QuizQuestionPoolItemDTO review(long itemId, QuizQuestionReviewState reviewState) throws Exception {
        return request.putWithResponseBody(questionPath(itemId) + "/review", new QuizQuestionPoolReviewDTO(reviewState), QuizQuestionPoolItemDTO.class, HttpStatus.OK);
    }

    /** Marks the item as reviewed, or removes the mark, on the version of the item that is stored now, as an instructor who sees it does. */
    private QuizQuestionPoolItemDTO markReviewed(long itemId, boolean reviewed) throws Exception {
        return request.putWithResponseBody(questionPath(itemId) + "/reviewed", new QuizQuestionPoolReviewedDTO(reviewed, storedVersion(itemId)), QuizQuestionPoolItemDTO.class,
                HttpStatus.OK);
    }

    /** Asks to mark the item of the given course as reviewed on the given version and expects the given refusal. */
    private ResultActions expectReviewedRefused(long ownerCourseId, long itemId, long version, HttpStatus status) throws Exception {
        return request.performMvcRequest(put("/api/hyperion/courses/" + ownerCourseId + "/quiz-question-pool/questions/" + itemId + "/reviewed")
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(new QuizQuestionPoolReviewedDTO(true, version))))
                .andExpect(status().is(status.value()));
    }

    private long storedVersion(long itemId) {
        return itemRepository.findByIdElseThrow(itemId).getVersion();
    }

    /** Whether the stored item's original was written for earlier material; only the repository's queries write and read the mark. */
    private boolean originalMaterialChanged(long itemId) {
        return Boolean.TRUE.equals(ReflectionTestUtils.getField(itemRepository.findByIdElseThrow(itemId), "originalMaterialChanged"));
    }

    /** The ids of the questions a draw may take, each once. */
    private List<Long> candidateIds() throws Exception {
        return request.getList(pool() + "/selection-candidates", HttpStatus.OK, QuizQuestionPoolSelectionCandidateDTO.class).stream()
                .map(QuizQuestionPoolSelectionCandidateDTO::questionId).distinct().toList();
    }

    /** The ids of the questions student practice may give. */
    private List<Long> practiceCandidateIds() {
        return itemRepository.findAllPracticeEligibleCandidatesByCourseId(courseId).stream().map(QuizQuestionPoolCandidateDTO::id).toList();
    }

    /** Saves the edit on the version of the item that is stored now. */
    private QuizQuestionPoolItemDTO putEdit(long itemId, QuizQuestionPoolEditDTO edit) throws Exception {
        return request.putWithResponseBody(questionPath(itemId), onStoredVersion(itemId, edit), QuizQuestionPoolItemDTO.class, HttpStatus.OK);
    }

    /** Reverts the edit of an item on its current version, as an instructor who sees the item confirms it. */
    private QuizQuestionPoolItemDTO revert(long itemId) throws Exception {
        QuizQuestionPoolRevertDTO revert = new QuizQuestionPoolRevertDTO(itemRepository.findByIdElseThrow(itemId).getVersion());
        return request.postWithResponseBody(questionPath(itemId) + "/revert", revert, QuizQuestionPoolItemDTO.class, HttpStatus.OK);
    }

    private QuizQuestionPoolDeletionDTO deleteQuestions(LinkedMultiValueMap<String, String> scope) throws Exception {
        return request.delete(pool() + "/questions", scope, null, QuizQuestionPoolDeletionDTO.class, HttpStatus.OK);
    }

    /** Draws the given number of questions of the first competency, from the given lecture units or from all when they are null. */
    private QuizQuestionPoolSelectionDTO select(List<Long> lectureUnitIds, int count) throws Exception {
        return request.postWithResponseBody(pool() + "/select", new QuizQuestionPoolSelectionRequestDTO(List.of(firstCompetency.getId()), lectureUnitIds, count, null, null),
                QuizQuestionPoolSelectionDTO.class, HttpStatus.OK);
    }

    /** Query parameters from alternating names and values. */
    private static LinkedMultiValueMap<String, String> params(Object... namesAndValues) {
        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        for (int index = 0; index < namesAndValues.length; index += 2) {
            params.add((String) namesAndValues[index], String.valueOf(namesAndValues[index + 1]));
        }
        return params;
    }

    /** A pending single-choice item of the given competency and lecture unit at the given index. */
    private QuizQuestionPoolItem savePendingItemOfUnit(long competencyId, long lectureUnitId, int itemIndex) {
        QuizQuestionPoolItem item = savePendingItem(courseId, competencyId, itemIndex);
        item.setLectureUnitId(lectureUnitId);
        return itemRepository.save(item);
    }

    /** Sends the edit and expects it to be refused for the given defect of a generated question. */
    private ResultActions expectDefect(QuizQuestionPoolItem item, QuizQuestionPoolEditDTO edit, String defect) throws Exception {
        return request
                .performMvcRequest(
                        put(questionPath(item.getId())).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(onStoredVersion(item.getId(), edit))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("invalidQuestion")).andExpect(jsonPath("$.params.defect").value(defect));
    }

    /** Sends the edit and expects its body to be refused, before any check, for exceeding the bound of the given field alone. */
    private void expectInvalidBody(QuizQuestionPoolItem item, QuizQuestionPoolEditDTO edit, String field) throws Exception {
        request.performMvcRequest(
                put(questionPath(item.getId())).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(onStoredVersion(item.getId(), edit))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("error.validation")).andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("Size"));
    }

    /** A question of the given course that the filter accepted. */
    private QuizQuestionPoolItem saveJudgedItem(long ownerCourseId) {
        QuizQuestionPoolItem item = savePendingItem(ownerCourseId);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setAccepted(true);
        return itemRepository.save(item);
    }

    private QuizQuestionPoolItem savePendingItem(long ownerCourseId) {
        return savePendingItem(ownerCourseId, firstCompetency.getId(), 0);
    }

    private QuizQuestionPoolItem savePendingItem(long ownerCourseId, long competencyId, int itemIndex) {
        return savePendingItem(ownerCourseId, competencyId, itemIndex, QuizQuestionGenerationType.SINGLE_CHOICE);
    }

    /** A pending item of the first text unit; the cell and the index are unique, so every item of a cell needs its own index. */
    private QuizQuestionPoolItem savePendingItem(long ownerCourseId, long competencyId, int itemIndex, QuizQuestionGenerationType type) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setCourse(courseRepository.findByIdElseThrow(ownerCourseId));
        item.setCompetencyIds(Set.of(competencyId));
        item.setLectureUnitId(firstTextUnit.getId());
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(type);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setItemIndex(itemIndex);
        return itemRepository.save(item);
    }

    /** Makes the item a question of the pool: one the filter accepted, with a question. */
    private QuizQuestionPoolItem inPool(QuizQuestionPoolItem item) {
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setAccepted(true);
        item.setQuestion(new GeneratedQuizQuestionDTO(item.getQuestionType(), "Question " + item.getItemIndex(), "What about " + item.getItemIndex() + "?",
                List.of(new GeneratedQuizAnswerOptionDTO("A", true, null, null), new GeneratedQuizAnswerOptionDTO("B", false, null, null)), null, "Because."));
        return itemRepository.save(item);
    }

    /** A question the filter accepted and no instructor excluded, which practice and quizzes use. */
    private QuizQuestionPoolItem saveItemInUse(QuizQuestionGenerationType type, int index) {
        return saveJudgedItem(type, index, QuizQuestionReviewState.PENDING, true);
    }

    private QuizQuestionPoolItem saveJudgedItem(QuizQuestionGenerationType type, int index, QuizQuestionReviewState reviewState, boolean accepted) {
        QuizQuestionPoolItem item = savePendingItem(courseId, firstCompetency.getId(), index, type);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setReviewState(reviewState);
        item.setAccepted(accepted);
        item.setQuestion(new GeneratedQuizQuestionDTO(type, "Question " + index, "What about " + index + "?",
                List.of(new GeneratedQuizAnswerOptionDTO("A", true, null, null), new GeneratedQuizAnswerOptionDTO("B", false, null, null)), null, "Because."));
        return itemRepository.save(item);
    }

    /** Gives the item the decision of the earlier filter, which accepted questions with a factual-error severity of 0.2 that flags them. */
    private QuizQuestionPoolItem withFlaggedDecision(QuizQuestionPoolItem item) {
        item.setDecision(
                new QuizQuestionFilterDecisionDTO(true, 0.8, List.of(new QuizQuestionFilterVerdictDTO(QuizQuestionFailureMode.FACTUAL_ERROR, 0.2, false, "a")), "checked", null));
        return itemRepository.save(item);
    }

    private void withTestedLines(QuizQuestionPoolItem item, String... testedLines) {
        item.setTestedLines(List.of(testedLines));
        itemRepository.save(item);
    }

    private List<QuizQuestionPoolItemDTO> questionsOfUnit(Long lectureUnitId) throws Exception {
        QuizQuestionPoolPageDTO page = request.get("/api/hyperion/courses/" + courseId + "/quiz-question-pool/questions?size=" + HyperionQuizQuestionPoolService.MAX_PAGE_SIZE,
                HttpStatus.OK, QuizQuestionPoolPageDTO.class);
        return page.items() == null ? List.of() : page.items().stream().filter(item -> item.lectureUnitId().equals(lectureUnitId)).toList();
    }

    /** The items of a lecture unit of the test course, with the section each question was generated on. */
    private List<QuizQuestionPoolItem> itemsOfUnit(long lectureUnitId) {
        return itemRepository.findAll().stream().filter(item -> item.getCourse().getId() == courseId && item.getLectureUnitId() == lectureUnitId).toList();
    }

    /** The user prompts of the generation calls so far, in order. */
    private List<String> generationPrompts() {
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(azureOpenAiChatModel, atLeastOnce()).call(prompts.capture());
        return prompts.getAllValues().stream().map(prompt -> text(prompt, UserMessage.class)).filter(user -> NUMBER_OF_QUESTIONS.matcher(user).find()).toList();
    }

    /** The page of a slide line such as {@code p14.1}. */
    private static int slidePage(String lineId) {
        Matcher page = SLIDE_PAGE.matcher(lineId);
        assertThat(page.find()).isTrue();
        return Integer.parseInt(page.group(1));
    }

    private void shortenSlideDeckTo(int pages) throws IOException {
        String filename = FileSystemLocation.storedFilename(slideDeckUnit.getAttachment().getLink());
        File deck = new FileSystemLocation.AttachmentVideoUnitFile(slideDeckUnit.getId(), filename).path().toFile();
        try (PDDocument document = Loader.loadPDF(FileUtils.readFileToByteArray(deck))) {
            while (document.getNumberOfPages() > pages) {
                document.removePage(pages);
            }
            document.save(deck);
        }
    }

    private void awaitBuild() {
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(20)).until(() -> !poolService.getProgress(courseId).running());
    }

    private static String text(Prompt prompt, Class<? extends Message> type) {
        return prompt.getInstructions().stream().filter(type::isInstance).map(Message::getText).findFirst().orElse("");
    }

    private static ChatResponse response(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }

    /** A question whose first {@code correctCount} options are correct and that tests the given lines, written as JSON strings. */
    private static String question(String type, String title, int correctCount, String testedLines) {
        return """
                { "type": "%s", "title": "%s", "questionText": "Which statement about %s holds?",
                  "options": [ { "text": "First claim", "correct": %s }, { "text": "Second claim", "correct": %s },
                               { "text": "Third claim", "correct": %s }, { "text": "Fourth claim", "correct": %s } ],
                  "explanation": "Because the marked claims follow from the material.", "lines": [%s] }
                """.formatted(type, title, title, correctCount >= 1, correctCount >= 2, correctCount >= 3, correctCount >= 4, testedLines);
    }

    /**
     * Answers a filter call: every question titled "Reject …" is rejected for a wrong key, every question titled "Flag …" is repaired into a
     * question titled "Repaired …" with one correct option, and every other question is accepted.
     */
    private static String verdicts(String user) {
        List<String> results = new ArrayList<>();
        Matcher question = FILTERED_QUESTION.matcher(user);
        Matcher keyed = KEYED_CORRECT.matcher(user);
        while (question.find()) {
            String id = "Q" + question.group(1);
            String title = question.group(2);
            // the judge solves the question as keyed, so that it accepts the key
            String solved = keyed.find(question.end()) ? keyed.group(1).strip() : "A";
            if (title.startsWith("Reject")) {
                results.add("""
                        { "id": "%s", "solved": "B", "verdict": "REJECT", "issues": ["KEY"], "reason": "The key is wrong." }""".formatted(id));
            }
            else if (title.startsWith("Flag")) {
                results.add(
                        """
                                { "id": "%s", "solved": "A", "verdict": "REPAIR", "issues": ["EXPLANATIONS"], "reason": "An explanation was wrong.",
                                  "repaired": { "title": "Repaired %s", "questionText": "Which statement about the repaired question holds?",
                                    "options": [ { "text": "First claim", "correct": true, "explanation": "It holds." }, { "text": "Second claim", "correct": false, "explanation": "It does not." },
                                                 { "text": "Third claim", "correct": false, "explanation": "It does not." }, { "text": "Fourth claim", "correct": false, "explanation": "It does not." } ],
                                    "explanation": "Because the first claim follows from the material." } }"""
                                .formatted(id, title));
            }
            else {
                results.add("""
                        { "id": "%s", "solved": "%s", "verdict": "ACCEPT", "issues": [], "reason": "" }""".formatted(id, solved));
            }
        }
        return "{ \"results\": [" + String.join(",", results) + "] }";
    }
}
