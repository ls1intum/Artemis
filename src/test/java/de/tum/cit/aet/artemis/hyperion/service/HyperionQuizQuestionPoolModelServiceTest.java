package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClientResponseException;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageTrace;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties;
import de.tum.cit.aet.artemis.core.config.llm.LlmTestCatalog;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.core.test_repository.LLMTokenUsageRequestTestRepository;
import de.tum.cit.aet.artemis.core.test_repository.LLMTokenUsageTraceTestRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolModelService.Model;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;

class HyperionQuizQuestionPoolModelServiceTest {

    private final LlmClientService llmClientService = mock(LlmClientService.class);

    @Test
    void withoutPresetsThePoolIsOffAndNeedsNoAssignment() {
        HyperionQuizQuestionPoolModelService service = new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "", " ");

        assertThat(service.isConfigured()).isFalse();
        assertThat(service.llmPresetAssignments()).isEmpty();
        assertThat(service.generatorModel()).isEmpty();
        assertThat(service.judgeModel()).isEmpty();
        assertThatThrownBy(service::checkConfigured).isInstanceOf(ServiceUnavailableAlertException.class);
        assertThatThrownBy(() -> service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> true)).isInstanceOf(ServiceUnavailableAlertException.class);
        verifyNoInteractions(llmClientService);
    }

    @Test
    void onePresetRequiresTheOther() {
        HyperionQuizQuestionPoolModelService service = new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "local", "");

        assertThat(service.isConfigured()).isFalse();
        assertThat(service.llmPresetAssignments()).extracting(LlmPresetAssignment::propertyKey, LlmPresetAssignment::preset).containsExactly(
                org.assertj.core.groups.Tuple.tuple(HyperionQuizQuestionPoolModelService.GENERATOR_KEY, "local"),
                org.assertj.core.groups.Tuple.tuple(HyperionQuizQuestionPoolModelService.JUDGE_KEY, null));
        assertThatThrownBy(service::checkConfigured).isInstanceOf(ServiceUnavailableAlertException.class);
        assertThatThrownBy(() -> service.ask(Model.GENERATOR, "system", "user", VERDICT, _ -> {
        }, () -> true)).isInstanceOf(ServiceUnavailableAlertException.class);
    }

    @Test
    void bothPresetsGiveTheModelsOfTheirPresets() {
        when(llmClientService.preset("local")).thenReturn(LlmTestCatalog.preset("logos", "Qwen/Qwen3.8-27B", LlmProperties.Api.RESPONSES));
        when(llmClientService.preset("judge")).thenReturn(LlmTestCatalog.preset("logos", "openai/gpt-oss-120b", LlmProperties.Api.RESPONSES));

        HyperionQuizQuestionPoolModelService service = new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), " local ", "judge");

        assertThat(service.isConfigured()).isTrue();
        assertThat(service.llmPresetAssignments()).extracting(LlmPresetAssignment::preset).containsExactly("local", "judge");
        service.checkConfigured();
        assertThat(service.generatorModel()).isEqualTo("Qwen/Qwen3.8-27B");
        assertThat(service.judgeModel()).isEqualTo("openai/gpt-oss-120b");
    }

    record Verdict(String verdict) {
    }

    private static final HyperionStructuredOutputs.OutputShape<Verdict> VERDICT = HyperionStructuredOutputs.shapeOf(Verdict.class);

    @Test
    void askConstrainsTheAnswerToTheSchemaOfTheShape() {
        ChatModel chatModel = chatModelAnswering("{\"verdict\": \"fine\"}");
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);
        List<ChatResponse> usage = new ArrayList<>();

        Answer<Verdict> answer = service.ask(Model.JUDGE, "system", "user", VERDICT, usage::add, () -> true);

        assertThat(answer.output()).isEqualTo(new Verdict("fine"));
        assertThat(answer.reading()).isEqualTo(Reading.STRICT);
        assertThat(usage).hasSize(1);
        verify(llmClientService).structuredOutputOptions("judge", VERDICT.jsonSchema());
    }

    @Test
    void askGoesWithoutTheSchemaOnceTheEndpointRefusedIt() {
        ChatModel chatModel = mock(ChatModel.class);
        // options that can carry a schema, as those of the clients of LlmClientService do
        when(chatModel.getOptions()).thenReturn(StructuredOutputChatOptions.builder().build());
        RestClientResponseException refusal = new RestClientResponseException("LLM provider returned HTTP 400", HttpStatusCode.valueOf(400), "Bad Request", null,
                "{\"object\":\"error\",\"message\":\"The provided JSON schema contains features not supported by xgrammar.\",\"code\":400}".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
        List<Prompt> prompts = new ArrayList<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompts.add(invocation.getArgument(0));
            if (prompts.size() == 1) {
                throw refusal;
            }
            return response("{\"verdict\": \"fine\"}");
        });
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);

        Answer<Verdict> first = service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> true);
        Answer<Verdict> second = service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> true);

        assertThat(first.output()).isEqualTo(new Verdict("fine"));
        assertThat(second.output()).isEqualTo(new Verdict("fine"));
        verify(chatModel, times(3)).call(any(Prompt.class));
        verify(llmClientService, times(1)).structuredOutputOptions("judge", VERDICT.jsonSchema());
        // the refused request carries the schema; the request without it and every later one do not
        assertThat(schemaOf(prompts.getFirst())).isEqualTo(VERDICT.jsonSchema());
        assertThat(prompts.subList(1, 3)).allSatisfy(prompt -> assertThat(schemaOf(prompt)).isNull());
    }

    @Test
    void askMakesNoCallWithoutTheSchemaOnceTheBuildMayNotGoOnAfterTheRefusal() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        RestClientResponseException refusal = new RestClientResponseException("LLM provider returned HTTP 400", HttpStatusCode.valueOf(400), "Bad Request", null,
                "{\"object\":\"error\",\"message\":\"The provided JSON schema contains features not supported by xgrammar.\",\"code\":400}".getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8);
        when(chatModel.call(any(Prompt.class))).thenThrow(refusal);
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);
        AtomicInteger checks = new AtomicInteger();

        Answer<Verdict> answer = service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> checks.incrementAndGet() < 0);

        assertThat(answer.reading()).isEqualTo(Reading.STOPPED);
        verify(chatModel, times(1)).call(any(Prompt.class));
        assertThat(checks).hasValue(1);
    }

    @Test
    void askRethrowsAFailureThatIsNoRefusalOfTheSchema() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("no route to host"));
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);

        assertThatThrownBy(() -> service.ask(Model.GENERATOR, "system", "user", VERDICT, _ -> {
        }, () -> true)).isInstanceOf(IllegalStateException.class);
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void askRepairsAnUnreadableAnswerWithTheSamePresetAndRecordsBothCalls() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(StructuredOutputChatOptions.builder().build());
        List<Prompt> prompts = new ArrayList<>();
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            prompts.add(invocation.getArgument(0));
            return response(prompts.size() == 1 ? "{\"verdict\": \"fine\"" : "{\"verdict\": \"fine\"}");
        });
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);
        List<ChatResponse> usage = new ArrayList<>();

        Answer<Verdict> answer = service.ask(Model.GENERATOR, "system", "user", VERDICT, usage::add, () -> true);

        assertThat(answer.reading()).isEqualTo(Reading.REPAIRED);
        assertThat(answer.output()).isEqualTo(new Verdict("fine"));
        assertThat(usage).hasSize(2);
        assertThat(prompts.get(1).getUserMessage().getText()).contains("{\"verdict\": \"fine\"").contains(VERDICT.format());
        verify(llmClientService, times(2)).structuredOutputOptions("generator", VERDICT.jsonSchema());
        // the call and the repair of its answer both carry the schema
        assertThat(prompts).allSatisfy(prompt -> assertThat(schemaOf(prompt)).isEqualTo(VERDICT.jsonSchema()));
    }

    @Test
    void askChecksAfterEveryCallWhetherTheBuildMayGoOn() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenReturn(response("{\"verdict\": \"fine\""), response("{\"verdict\": \"fine\"}"));
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);
        AtomicInteger checks = new AtomicInteger();

        Answer<Verdict> answer = service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> checks.incrementAndGet() > 0);

        assertThat(answer.reading()).isEqualTo(Reading.REPAIRED);
        assertThat(checks).as("the primary call and the repair are each followed by a check").hasValue(2);
    }

    @Test
    void askMakesNoRepairCallAndDiscardsTheAnswerOnceTheBuildMayNotGoOn() {
        ChatModel chatModel = chatModelAnswering("{\"verdict\": \"fine\"");
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);

        Answer<Verdict> answer = service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> false);

        assertThat(answer.reading()).isEqualTo(Reading.STOPPED);
        assertThat(answer.output()).isNull();
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void askDiscardsARepairedAnswerWhenTheBuildMayNotGoOnAfterTheRepair() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenReturn(response("{\"verdict\": \"fine\""), response("{\"verdict\": \"fine\"}"));
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);
        AtomicInteger checks = new AtomicInteger();

        Answer<Verdict> answer = service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> checks.incrementAndGet() < 2);

        assertThat(answer.reading()).isEqualTo(Reading.STOPPED);
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void askReportsAFailedCallAsStoppedOnceTheBuildMayNotGoOn() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("read timed out"));
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModel);

        assertThat(service.ask(Model.JUDGE, "system", "user", VERDICT, _ -> {
        }, () -> false).reading()).isEqualTo(Reading.STOPPED);
    }

    @Test
    void usageTrackerRecordsAResponseWithoutUsageAsAnUnpricedCallOfTheCourseAndTheUser() {
        // The chat model answers without usage metadata, as an endpoint that reports no token counts does.
        HyperionQuizQuestionPoolModelService service = configuredWith(chatModelAnswering("{\"verdict\": \"fine\"}"));
        LLMTokenUsageTraceTestRepository traceRepository = mock(LLMTokenUsageTraceTestRepository.class);
        LLMTokenUsageService usageService = new LLMTokenUsageService(traceRepository, mock(LLMTokenUsageRequestTestRepository.class), LlmTestCatalog.empty());

        service.ask(Model.JUDGE, "system", "user", VERDICT, HyperionQuizQuestionPoolModelService.usageTracker(usageService, "HYPERION_QUIZ_QUESTION_FILTER", 5L, 7L), () -> true);

        ArgumentCaptor<LLMTokenUsageTrace> trace = ArgumentCaptor.forClass(LLMTokenUsageTrace.class);
        verify(traceRepository).save(trace.capture());
        assertThat(trace.getValue().getServiceType()).isEqualTo(LLMServiceType.HYPERION);
        assertThat(trace.getValue().getCourseId()).isEqualTo(5L);
        assertThat(trace.getValue().getUserId()).isEqualTo(7L);
        assertThat(trace.getValue().getLLMRequests()).singleElement().satisfies(request -> {
            assertThat(request.getServicePipelineId()).isEqualTo("HYPERION_QUIZ_QUESTION_FILTER");
            assertThat(request.getNumInputTokens()).isZero();
            assertThat(request.getNumOutputTokens()).isZero();
            assertThat(request.getTotalCostUsd()).isNull();
        });
    }

    private HyperionQuizQuestionPoolModelService configuredWith(ChatModel chatModel) {
        when(llmClientService.chatClient(anyString())).thenReturn(ChatClient.create(chatModel));
        when(llmClientService.structuredOutputOptions(anyString(), anyString()))
                .thenAnswer(invocation -> StructuredOutputChatOptions.builder().outputSchema(invocation.<String>getArgument(1)));
        return new HyperionQuizQuestionPoolModelService(llmClientService, new HyperionPromptTemplateService(), "generator", "judge");
    }

    private static ChatModel chatModelAnswering(String text) {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        when(chatModel.call(any(Prompt.class))).thenAnswer(_ -> response(text));
        return chatModel;
    }

    /** The JSON schema a prompt constrains its answer to, or {@code null} for a prompt without one. */
    private static @Nullable String schemaOf(Prompt prompt) {
        return prompt.getOptions() instanceof StructuredOutputChatOptions options ? options.getOutputSchema() : null;
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
