package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.intThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.MimeTypeUtils;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Api;
import de.tum.cit.aet.artemis.core.config.llm.LlmTestCatalog;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolFigureDescriptions;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolFigureDescriptions.Page;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;

class HyperionQuizQuestionPoolFigureServiceTest {

    /** Three slide pages with text and a fourth with a figure only. */
    private static final List<MaterialLine> SLIDES = HyperionQuizQuestionPoolMaterial
            .numberSlides(List.of("Record and replay\nThe mock records calls", "Stubs return canned answers", "Spies wrap real objects", ""));

    /** The slides as the build read them, with the fingerprint of their sources. */
    private static final NumberedMaterial MATERIAL = new NumberedMaterial(SLIDES, "fp-1");

    private static final Pattern PAGE_OF_PROMPT = Pattern.compile("Page (\\d+) of the slides");

    @Mock
    private ChatModel chatModel;

    @Mock
    private QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    @Mock
    private HyperionQuizQuestionPoolMaterialService materialService;

    @Mock
    private LLMTokenUsageService llmTokenUsageService;

    private final List<Prompt> prompts = new ArrayList<>();

    private final AtomicInteger callbacks = new AtomicInteger();

    /** Counts the model calls and lets the build go on. */
    private final BooleanSupplier afterEachCall = () -> {
        callbacks.incrementAndGet();
        return true;
    };

    private AutoCloseable mocks;

    private HyperionQuizQuestionPoolFigureService service;

    private Course course;

    private AttachmentVideoUnit unit;

    @BeforeEach
    void setup() throws IOException {
        mocks = MockitoAnnotations.openMocks(this);
        LlmClientService llmClientService = mock(LlmClientService.class);
        lenient().when(llmClientService.chatClient("generator")).thenReturn(ChatClient.create(chatModel));
        lenient().when(llmClientService.structuredOutputOptions(eq("generator"), anyString())).thenAnswer(_ -> ChatOptions.builder());
        lenient().when(llmClientService.preset("generator")).thenReturn(LlmTestCatalog.preset("logos", "generator-x", Api.RESPONSES));
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        var models = new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "generator", "judge");
        service = new HyperionQuizQuestionPoolFigureService(models, new HyperionPromptTemplateService(), llmTokenUsageService, lectureUnitRepository, materialService);
        course = new Course();
        course.setId(5L);
        unit = new AttachmentVideoUnit();
        unit.setId(4L);
        unit.setName("Testing Patterns I");
        lenient().when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L)).thenReturn(Optional.of(record("fp-1", null)));
        lenient().when(materialService.pageCount(unit)).thenReturn(4);
        lenient().when(materialService.renderPage(eq(unit), anyInt())).thenAnswer(invocation -> jpegOfPage(invocation.getArgument(1)));
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @Test
    void descriptionsOf_reusesTheStoredDescriptionsWithoutAModelCall() throws IOException {
        when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L))
                .thenReturn(Optional.of(record("fp-1", new QuizQuestionPoolFigureDescriptions(List.of(new Page(1, List.of()),
                        new Page(2, List.of("A stub answers in place of the database.")), new Page(3, List.of()), new Page(4, List.of("The spy forwards every call.")))))));

        Map<Integer, List<String>> descriptions = service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall);

        assertThat(descriptions).containsExactly(Map.entry(1, List.of()), Map.entry(2, List.of("A stub answers in place of the database.")), Map.entry(3, List.of()),
                Map.entry(4, List.of("The spy forwards every call.")));
        verify(chatModel, never()).call(any(Prompt.class));
        verify(materialService, never()).renderPage(any(), anyInt());
        verify(lectureUnitRepository, never()).updateFigureDescriptions(anyLong(), anyLong(), any(), any(), any());
        assertThat(callbacks).hasValue(0);
    }

    @Test
    void descriptionsOf_describesEveryPageWithoutADescriptionFromItsImageAndTextAndStoresEachOne() {
        when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L))
                .thenReturn(Optional.of(record("fp-1", new QuizQuestionPoolFigureDescriptions(List.of(new Page(1, List.of()))))));
        answerByPage(Map.of(2, """
                { "sentences": [ " A stub answers in place of the database. ", "", "The test never reaches the network." ] }""", 3, """
                { "sentences": [] }""", 4, """
                { "sentences": [ "The spy forwards every call to the real object." ] }"""));

        Map<Integer, List<String>> descriptions = service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall);

        assertThat(descriptions).containsExactly(Map.entry(1, List.of()), Map.entry(2, List.of("A stub answers in place of the database.", "The test never reaches the network.")),
                Map.entry(3, List.of()), Map.entry(4, List.of("The spy forwards every call to the real object.")));
        assertThat(prompts).hasSize(3);
        Prompt pageTwo = prompts.getFirst();
        assertThat(pageTwo.getSystemMessage().getText()).startsWith("You describe the figures on lecture slides");
        assertThat(pageTwo.getUserMessage().getText()).contains("Page 2 of the slides").contains("Unit: Testing Patterns I").contains("[p2.1] Stubs return canned answers")
                .doesNotContain("[p1.1]").doesNotContain("[p3.1]");
        assertThat(((UserMessage) pageTwo.getUserMessage()).getMedia()).singleElement().satisfies(media -> {
            assertThat(media.getMimeType()).isEqualTo(MimeTypeUtils.IMAGE_JPEG);
            assertThat(media.getDataAsByteArray()).isEqualTo(jpegOfPage(2));
        });
        assertThat(prompts.getLast().getUserMessage().getText()).contains("Page 4 of the slides").doesNotContain("[p4.");
        // the descriptions are stored after every described page, so a build that stops keeps what it described
        ArgumentCaptor<QuizQuestionPoolFigureDescriptions> stored = ArgumentCaptor.captor();
        verify(lectureUnitRepository, times(3)).updateFigureDescriptions(eq(5L), eq(4L), eq("fp-1"), stored.capture(), any(ZonedDateTime.class));
        assertThat(stored.getAllValues()).extracting(value -> value.pages().stream().map(Page::page).toList()).containsExactly(List.of(1, 2), List.of(1, 2, 3),
                List.of(1, 2, 3, 4));
        assertThat(callbacks).as("the lease is renewed after every model call").hasValue(3);
        verify(llmTokenUsageService, times(3)).trackModelCallTokenUsage(any(), eq(LLMServiceType.HYPERION), eq("HYPERION_QUIZ_POOL_FIGURE_DESCRIPTION"), any());
    }

    @Test
    void descriptionsOf_leavesAPageWhoseDescriptionFailsWithoutOneAndDescribesTheNextPages() throws IOException {
        when(materialService.renderPage(unit, 3)).thenThrow(new IOException("broken page"));
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            prompts.add(prompt);
            if (pageOf(prompt) == 2) {
                throw new IllegalStateException("model unavailable");
            }
            return response("{ \"sentences\": [ \"Fact of page " + pageOf(prompt) + ".\" ] }");
        });

        Map<Integer, List<String>> descriptions = service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall);

        assertThat(descriptions).containsExactly(Map.entry(1, List.of("Fact of page 1.")), Map.entry(4, List.of("Fact of page 4.")));
        // page 2 is asked three times, page 3 cannot be rendered and is never asked
        assertThat(prompts).extracting(HyperionQuizQuestionPoolFigureServiceTest::pageOf).containsExactly(1, 2, 2, 2, 4);
        assertThat(callbacks).as("the lease is renewed after every model call, the failed ones included").hasValue(5);
        ArgumentCaptor<QuizQuestionPoolFigureDescriptions> stored = ArgumentCaptor.captor();
        verify(lectureUnitRepository, times(2)).updateFigureDescriptions(eq(5L), eq(4L), eq("fp-1"), stored.capture(), any(ZonedDateTime.class));
        assertThat(stored.getValue().pages()).extracting(Page::page).containsExactly(1, 4);
    }

    @Test
    void descriptionsOf_leavesTheRemainingPagesToTheNextBuildAfterFailedPagesInARow() throws IOException {
        when(materialService.pageCount(unit)).thenReturn(5);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("400: image input is not supported"));

        assertThat(service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall)).isEmpty();

        int failedPages = HyperionQuizQuestionPoolFigureService.MAX_FAILED_PAGES_IN_A_ROW;
        verify(chatModel, times(failedPages * HyperionQuizQuestionPoolFigureService.MAX_ATTEMPTS)).call(any(Prompt.class));
        verify(materialService, times(failedPages)).renderPage(eq(unit), anyInt());
        verify(lectureUnitRepository, never()).updateFigureDescriptions(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void descriptionsOf_stopsOnceTheBuildMayNotGoOnAndKeepsTheStoredDescriptions() {
        answerByPage(
                Map.of(1, "{ \"sentences\": [ \"Fact of page 1.\" ] }", 2, "{ \"sentences\": [ \"Fact of page 2.\" ] }", 3, "{ \"sentences\": [] }", 4, "{ \"sentences\": [] }"));
        // the build loses its lease, or is cancelled or reaches its deadline, during the call for page 2
        BooleanSupplier untilTheSecondCall = () -> callbacks.incrementAndGet() < 2;

        Map<Integer, List<String>> descriptions = service.descriptionsOf(course, 7L, unit, MATERIAL, untilTheSecondCall);

        assertThat(descriptions).containsExactly(Map.entry(1, List.of("Fact of page 1.")));
        assertThat(prompts).extracting(HyperionQuizQuestionPoolFigureServiceTest::pageOf).containsExactly(1, 2);
        ArgumentCaptor<QuizQuestionPoolFigureDescriptions> stored = ArgumentCaptor.captor();
        verify(lectureUnitRepository).updateFigureDescriptions(eq(5L), eq(4L), eq("fp-1"), stored.capture(), any(ZonedDateTime.class));
        assertThat(stored.getValue().pages()).extracting(Page::page).containsExactly(1);
    }

    @Test
    void descriptionsOf_makesNoRepairCallOnceTheBuildMayNotGoOn() {
        answerByPage(Map.of(1, "{ \"sentences\": [ \"Fact of page 1.\" ", 2, "{ \"sentences\": [] }", 3, "{ \"sentences\": [] }", 4, "{ \"sentences\": [] }"));

        assertThat(service.descriptionsOf(course, 7L, unit, MATERIAL, () -> false)).isEmpty();

        assertThat(prompts).singleElement().satisfies(prompt -> assertThat(pageOf(prompt)).isEqualTo(1));
        verify(lectureUnitRepository, never()).updateFigureDescriptions(anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void descriptionsOf_countsOnlyFailedPagesInARowWithoutADescribedPageBetweenThem() throws IOException {
        when(materialService.pageCount(unit)).thenReturn(6);
        when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L)).thenReturn(Optional
                .of(record("fp-1", new QuizQuestionPoolFigureDescriptions(List.of(new Page(2, List.of()), new Page(4, List.of("A stub answers in place of the database.")))))));
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("model unavailable"));

        service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall);

        // pages 1, 3 and 5 fail with a described page between each two of them, so page 6 is still asked
        verify(materialService).renderPage(unit, 6);
        verify(chatModel, times(4 * HyperionQuizQuestionPoolFigureService.MAX_ATTEMPTS)).call(any(Prompt.class));
    }

    @Test
    void descriptionsOf_keepsAtMostTheLimitOfSentences() {
        List<String> many = new ArrayList<>();
        for (int sentence = 1; sentence <= HyperionQuizQuestionPoolFigureService.MAX_SENTENCES + 3; sentence++) {
            many.add("\"Fact " + sentence + ".\"");
        }
        String answer = "{ \"sentences\": [" + String.join(", ", many) + "] }";
        answerByPage(Map.of(1, answer, 2, answer, 3, answer, 4, answer));

        assertThat(service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall).get(1)).hasSize(HyperionQuizQuestionPoolFigureService.MAX_SENTENCES).startsWith("Fact 1.");
    }

    @Test
    void descriptionsOf_describesNothingWhenThePdfCannotBeRead() throws IOException {
        when(materialService.pageCount(unit)).thenThrow(new IOException("not a PDF"));

        assertThat(service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall)).isEmpty();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void descriptionsOf_describesAgainThePagesWhoseStoredDescriptionsBelongToOtherMaterial() {
        // the record names the material before the instructor uploaded a new version, so its descriptions are not taken over
        when(lectureUnitRepository.findByCourseIdAndLectureUnitId(5L, 4L))
                .thenReturn(Optional.of(record("fp-0", new QuizQuestionPoolFigureDescriptions(List.of(new Page(1, List.of("An old figure.")))))));
        answerByPage(Map.of(1, "{ \"sentences\": [ \"Fact of page 1.\" ] }", 2, "{ \"sentences\": [] }", 3, "{ \"sentences\": [] }", 4, "{ \"sentences\": [] }"));

        Map<Integer, List<String>> descriptions = service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall);

        assertThat(descriptions).containsEntry(1, List.of("Fact of page 1.")).hasSize(4);
        assertThat(prompts).extracting(HyperionQuizQuestionPoolFigureServiceTest::pageOf).containsExactly(1, 2, 3, 4);
        // every store is fenced on the material described, which leaves a record of other material untouched
        verify(lectureUnitRepository, times(4)).updateFigureDescriptions(eq(5L), eq(4L), eq("fp-1"), any(), any(ZonedDateTime.class));
    }

    @Test
    void descriptionsOf_doesNotCountPagesThatCannotBeRenderedAsFailedPagesInARow() throws IOException {
        when(materialService.pageCount(unit)).thenReturn(5);
        when(materialService.renderPage(eq(unit), intThat(page -> page <= 4))).thenThrow(new IOException("broken page"));
        answerByPage(Map.of(5, "{ \"sentences\": [ \"Fact of page 5.\" ] }"));

        Map<Integer, List<String>> descriptions = service.descriptionsOf(course, 7L, unit, MATERIAL, afterEachCall);

        // four pages in a row cannot be rendered, yet the page after them is still asked
        assertThat(descriptions).containsExactly(Map.entry(5, List.of("Fact of page 5.")));
        verify(materialService, times(5)).renderPage(eq(unit), anyInt());
        assertThat(prompts).extracting(HyperionQuizQuestionPoolFigureServiceTest::pageOf).containsExactly(5);
    }

    /** Answers every description prompt with the answer for its page. */
    private void answerByPage(Map<Integer, String> answers) {
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            prompts.add(prompt);
            return response(answers.get(pageOf(prompt)));
        });
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static int pageOf(Prompt prompt) {
        Matcher matcher = PAGE_OF_PROMPT.matcher(prompt.getUserMessage().getText());
        assertThat(matcher.find()).isTrue();
        return Integer.parseInt(matcher.group(1));
    }

    private QuizQuestionPoolLectureUnit record(String fingerprint, @Nullable QuizQuestionPoolFigureDescriptions descriptions) {
        QuizQuestionPoolLectureUnit record = new QuizQuestionPoolLectureUnit();
        record.setCourse(course);
        record.setLectureUnitId(4L);
        record.setFingerprint(fingerprint);
        // the descriptions are written only through their own update, so the record has no setter for them
        ReflectionTestUtils.setField(record, "figureDescriptions", descriptions);
        return record;
    }

    /** A stand-in for the JPEG of a page: the JPEG start marker and the page number. */
    private static byte[] jpegOfPage(int page) {
        return new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) page };
    }
}
