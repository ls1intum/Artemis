package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Api;
import de.tum.cit.aet.artemis.core.config.llm.LlmTestCatalog;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Category;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Range;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.Part;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

class HyperionQuizQuestionPoolScreeningServiceTest {

    /** Lets the build go on after every model call. */
    private static final BooleanSupplier NO_CALLBACK = () -> true;

    /** Three slide pages: a title page, a page of content and an outline. */
    private static final List<MaterialLine> LINES = List.of(slide(1, 1, "Testing Patterns I"), slide(1, 2, "Winter term"), slide(2, 1, "A mock replaces a collaborator"),
            slide(2, 2, "verify checks every expectation"), slide(3, 1, "Outline"), slide(3, 2, "Next week: strict mocks"));

    /** The three pages as the build read them, with the fingerprint of their sources. */
    private static final NumberedMaterial MATERIAL = new NumberedMaterial(LINES, "fp-1");

    @Mock
    private ChatModel chatModel;

    @Mock
    private QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    @Mock
    private HyperionQuizQuestionPoolMaterialService materialService;

    @Mock
    private LLMTokenUsageService llmTokenUsageService;

    private final List<Prompt> prompts = new ArrayList<>();

    private AutoCloseable mocks;

    private HyperionQuizQuestionPoolScreeningService service;

    private Course course;

    private TextUnit unit;

    @BeforeEach
    void setup() {
        mocks = MockitoAnnotations.openMocks(this);
        LlmClientService llmClientService = mock(LlmClientService.class);
        lenient().when(llmClientService.chatClient("judge")).thenReturn(ChatClient.create(chatModel));
        lenient().when(llmClientService.structuredOutputOptions(eq("judge"), anyString())).thenAnswer(_ -> ChatOptions.builder());
        lenient().when(llmClientService.preset("judge")).thenReturn(LlmTestCatalog.preset("logos", "judge-x", Api.RESPONSES));
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        var models = new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "generator", "judge");
        service = new HyperionQuizQuestionPoolScreeningService(models, new HyperionPromptTemplateService(), llmTokenUsageService, lectureUnitRepository, materialService);
        when(materialService.maxMaterialCharacters()).thenReturn(60_000);
        course = new Course();
        course.setId(5L);
        unit = new TextUnit();
        unit.setId(4L);
        unit.setName("Testing Patterns I");
        // the build reconciled the unit with the material it screens, and the material was not screened yet
        lenient().when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L)).thenReturn(Optional.of(poolUnit("fp-1", null)));
        lenient().when(lectureUnitRepository.updateScreening(eq(5L), eq(4L), eq("fp-1"), any(), any())).thenReturn(1);
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void screeningOf_returnsAStoredScreeningWithoutAsking() {
        QuizQuestionPoolScreening stored = new QuizQuestionPoolScreening(List.of(new Range("p1.1", "p1.2", Category.TITLE, "Screened before.")));
        when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L)).thenReturn(Optional.of(poolUnit("fp-1", stored)));

        assertThat(service.screeningOf(course, 7L, unit, MATERIAL, NO_CALLBACK)).isEqualTo(stored);
        verify(chatModel, never()).call(any(Prompt.class));
        verify(lectureUnitRepository, never()).updateScreening(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void screeningOf_screensMaterialWhoseStoredScreeningBelongsToOtherMaterialAndStoresItFencedOnTheScreenedMaterial() {
        // the instructor edited the unit after the build reconciled it, so the stored screening belongs to the earlier material
        QuizQuestionPoolScreening stored = new QuizQuestionPoolScreening(List.of(new Range("p1.1", "p1.2", Category.TITLE, "Screened before.")));
        when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L)).thenReturn(Optional.of(poolUnit("fp-0", stored)));
        // the record names the earlier material, so the write fenced on the screened material changes nothing
        when(lectureUnitRepository.updateScreening(eq(5L), eq(4L), eq("fp-1"), any(), any())).thenReturn(0);
        answer("{ \"ranges\": [ { \"from\": \"p3.1\", \"to\": \"p3.2\", \"category\": \"OUTLINE\", \"reason\": \"What comes next.\" } ] }");

        QuizQuestionPoolScreening screening = service.screeningOf(course, 7L, unit, MATERIAL, NO_CALLBACK);

        assertThat(screening).isNotNull();
        assertThat(screening.ranges()).containsExactly(new Range("p3.1", "p3.2", Category.OUTLINE, "What comes next."));
        assertThat(prompts).hasSize(1);
        verify(lectureUnitRepository).updateScreening(eq(5L), eq(4L), eq("fp-1"), eq(screening), any(ZonedDateTime.class));
    }

    @Test
    void screeningOf_keepsTheRangesWhoseEndsAreLinesOfThePieceAndStoresThem() {
        answer("""
                { "ranges": [ { "from": "p1.2", "to": "p1.1", "category": "TITLE", "reason": "The title page." },
                              { "from": "p3.1", "to": "p3.2", "category": "outline", "reason": "What comes next." },
                              { "from": "p9.1", "to": "p9.2", "category": "SCHEDULE", "reason": "Not in the material." },
                              { "from": "[p2.1]", "to": "p2.1", "category": "OTHER", "reason": "Not a line ID." },
                              { "from": "p2.1-p2.2", "to": "p2.2", "category": "OTHER", "reason": "Two lines in one end." },
                              { "from": "p2.2", "to": "p2.2", "category": "AGENDA", "reason": "An unknown category." } ] }""");

        QuizQuestionPoolScreening screening = service.screeningOf(course, 7L, unit, MATERIAL, NO_CALLBACK);

        List<Range> expected = List.of(new Range("p1.1", "p1.2", Category.TITLE, "The title page."), new Range("p3.1", "p3.2", Category.OUTLINE, "What comes next."),
                new Range("p2.2", "p2.2", Category.OTHER, "An unknown category."));
        assertThat(screening).isNotNull();
        assertThat(screening.ranges()).containsExactlyElementsOf(expected);
        ArgumentCaptor<QuizQuestionPoolScreening> stored = ArgumentCaptor.captor();
        verify(lectureUnitRepository).updateScreening(eq(5L), eq(4L), eq("fp-1"), stored.capture(), any(ZonedDateTime.class));
        assertThat(stored.getValue().ranges()).containsExactlyElementsOf(expected);
        assertThat(prompts).singleElement().satisfies(prompt -> {
            assertThat(prompt.getSystemMessage().getText()).startsWith("You prepare lecture material for question writing.");
            assertThat(prompt.getUserMessage().getText()).contains("Lecture: , Unit: Testing Patterns I").contains("[p1.1] Testing Patterns I\n[p1.2] Winter term")
                    .contains("[p3.2] Next week: strict mocks").contains("-----BEGIN UNTRUSTED INPUT-----").doesNotContain("[not assessable]");
        });
        verify(llmTokenUsageService).trackModelCallTokenUsage(any(ChatResponse.class), eq(LLMServiceType.HYPERION), eq("HYPERION_QUIZ_POOL_SCREENING"), any());
    }

    @Test
    void screeningOf_asksAgainAfterAFailedCallOrAnUnreadableAnswer() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("judge unavailable")).thenReturn(response("{ \"verdict\": \"none\" }"))
                .thenReturn(response("{ \"ranges\": [] }"));

        AtomicInteger finishedCalls = new AtomicInteger();

        QuizQuestionPoolScreening screening = service.screeningOf(course, 7L, unit, MATERIAL, () -> finishedCalls.incrementAndGet() > 0);

        assertThat(screening).isEqualTo(new QuizQuestionPoolScreening(List.of()));
        verify(chatModel, times(HyperionQuizQuestionPoolScreeningService.MAX_ATTEMPTS)).call(any(Prompt.class));
        assertThat(finishedCalls).hasValue(HyperionQuizQuestionPoolScreeningService.MAX_ATTEMPTS);
        verify(lectureUnitRepository).updateScreening(eq(5L), eq(4L), eq("fp-1"), eq(new QuizQuestionPoolScreening(List.of())), any(ZonedDateTime.class));
    }

    @Test
    void screeningOf_asksAgainWhenNoRangeOfAnAnswerNamesLinesOfTheMaterial() {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(response("{ \"ranges\": [ { \"from\": \"p9.1\", \"to\": \"p9.2\", \"category\": \"TITLE\", \"reason\": \"Not in the material.\" }, "
                        + "{ \"from\": \"p1.1\", \"category\": \"TITLE\", \"reason\": \"No last line.\" } ] }"))
                .thenReturn(response("{ \"ranges\": [ { \"from\": \"p1.1\", \"to\": \"p1.2\", \"category\": \"TITLE\", \"reason\": \"The title page.\" } ] }"));

        QuizQuestionPoolScreening screening = service.screeningOf(course, 7L, unit, MATERIAL, NO_CALLBACK);

        assertThat(screening).isNotNull();
        assertThat(screening.ranges()).containsExactly(new Range("p1.1", "p1.2", Category.TITLE, "The title page."));
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void screeningOf_storesNothingWhenNoAnswerIsUsable() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("judge unavailable"));

        assertThat(service.screeningOf(course, 7L, unit, MATERIAL, NO_CALLBACK)).isNull();
        verify(chatModel, times(HyperionQuizQuestionPoolScreeningService.MAX_ATTEMPTS)).call(any(Prompt.class));
        verify(lectureUnitRepository, never()).updateScreening(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void screeningOf_storesNothingOnceTheBuildMayNotGoOn() {
        when(materialService.maxMaterialCharacters()).thenReturn(80);
        answer("{ \"ranges\": [ { \"from\": \"p1.1\", \"to\": \"p1.2\", \"category\": \"TITLE\", \"reason\": \"The title page.\" } ] }");
        AtomicInteger finishedCalls = new AtomicInteger();

        // the build loses its lease, or is cancelled or reaches its deadline, during the call for the second piece
        assertThat(service.screeningOf(course, 7L, unit, MATERIAL, () -> finishedCalls.incrementAndGet() < 2)).isNull();

        assertThat(prompts).hasSize(2);
        verify(lectureUnitRepository, never()).updateScreening(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void screeningOf_asksAboutALongUnitPieceByPieceAndKeepsOnlyTheRangesOfEachPiece() {
        when(materialService.maxMaterialCharacters()).thenReturn(80);
        String title = "{ \"from\": \"p1.1\", \"to\": \"p1.2\", \"category\": \"TITLE\", \"reason\": \"The title page.\" }";
        String outline = "{ \"from\": \"p3.1\", \"to\": \"p3.2\", \"category\": \"OUTLINE\", \"reason\": \"What comes next.\" }";
        // every piece's answer also names the range of another piece, which is dropped
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            prompts.add(prompt);
            String text = prompt.getUserMessage().getText();
            return response(text.contains("[p1.1]") ? "{ \"ranges\": [ " + title + ", " + outline + " ] }"
                    : text.contains("[p3.1]") ? "{ \"ranges\": [ " + outline + ", " + title + " ] }" : "{ \"ranges\": [] }");
        });

        QuizQuestionPoolScreening screening = service.screeningOf(course, 7L, unit, MATERIAL, NO_CALLBACK);

        assertThat(prompts).hasSize(3);
        assertThat(prompts.get(1).getUserMessage().getText()).contains("[p2.1]").doesNotContain("[p1.1]").doesNotContain("[p3.1]");
        assertThat(screening).isNotNull();
        assertThat(screening.ranges()).containsExactly(new Range("p1.1", "p1.2", Category.TITLE, "The title page."),
                new Range("p3.1", "p3.2", Category.OUTLINE, "What comes next."));
    }

    @Test
    void pieces_cutAtPageBoundariesAndSplitAPageLargerThanThePiece() {
        assertThat(HyperionQuizQuestionPoolScreeningService.pieces(LINES, 80)).extracting(piece -> piece.stream().map(MaterialLine::id).toList())
                .containsExactly(List.of("p1.1", "p1.2"), List.of("p2.1", "p2.2"), List.of("p3.1", "p3.2"));
        assertThat(HyperionQuizQuestionPoolScreeningService.pieces(LINES, 50)).extracting(piece -> piece.stream().map(MaterialLine::id).toList())
                .containsExactly(List.of("p1.1", "p1.2"), List.of("p2.1"), List.of("p2.2"), List.of("p3.1", "p3.2"));
        assertThat(HyperionQuizQuestionPoolScreeningService.pieces(LINES, 60_000)).hasSize(1);
        assertThat(HyperionQuizQuestionPoolScreeningService.pieces(List.of(), 80)).isEmpty();
    }

    @Test
    void pieces_cutEveryLineToNothingForABudgetBelowTheLengthOfItsId() {
        // a line shows as "[p1.1] text", so a budget of five characters leaves no room for any of its text
        assertThat(HyperionQuizQuestionPoolScreeningService.pieces(LINES, 5)).flatExtracting(piece -> piece).hasSize(LINES.size())
                .allSatisfy(line -> assertThat(line.text()).isEmpty());
    }

    @Test
    void pieces_cutALineLongerThanAPieceShortAndKeepItsId() {
        List<MaterialLine> lines = List.of(slide(1, 1, "Testing Patterns I"), slide(2, 1, "A".repeat(200)), slide(3, 1, "Outline"));

        List<List<MaterialLine>> pieces = HyperionQuizQuestionPoolScreeningService.pieces(lines, 80);

        assertThat(pieces).extracting(piece -> piece.stream().map(MaterialLine::id).toList()).containsExactly(List.of("p1.1"), List.of("p2.1"), List.of("p3.1"));
        assertThat(pieces.get(1).getFirst().text()).isEqualTo("A".repeat(72));
        assertThat(HyperionQuizQuestionPoolMaterial.render(pieces.get(1), Integer.MAX_VALUE, Map.of()).length() + 1).isEqualTo(80);
    }

    @Test
    void screeningOutput_namesEachRangeBeforeItClassifiesItFromTheGivenCategories() {
        String schema = HyperionQuizQuestionPoolScreeningService.SCREENING_OUTPUT.jsonSchema();

        assertThat(schema).contains("\"enum\"").contains("\"LEARNING_GOALS\"").contains("\"ORGANISATIONAL\"").doesNotContain("FIGURE_LABELS");
        assertThat(schema.indexOf("\"from\"")).isLessThan(schema.indexOf("\"to\""));
        assertThat(schema.indexOf("\"to\"")).isLessThan(schema.indexOf("\"category\""));
        assertThat(schema.indexOf("\"category\"")).isLessThan(schema.indexOf("\"reason\""));
    }

    private void answer(String text) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompts.add(invocation.getArgument(0));
            return response(text);
        });
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private QuizQuestionPoolLectureUnit poolUnit(String fingerprint, QuizQuestionPoolScreening screening) {
        QuizQuestionPoolLectureUnit poolUnit = new QuizQuestionPoolLectureUnit();
        poolUnit.setCourse(course);
        poolUnit.setLectureUnitId(4L);
        poolUnit.setFingerprint(fingerprint);
        // the screening is written only through its own update, so the record has no setter for it
        ReflectionTestUtils.setField(poolUnit, "screening", screening);
        return poolUnit;
    }

    private static MaterialLine slide(int page, int line, String text) {
        return new MaterialLine("p" + page + "." + line, Part.SLIDES, page, text);
    }
}
