package de.tum.cit.aet.artemis.metis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.model.ChatResponse;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Api;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Endpoint;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.EndpointType;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Preset;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.metis.service.MetisLlmService.Mode;
import de.tum.cit.aet.artemis.metis.service.MetisLlmService.Pipeline;
import de.tum.cit.aet.artemis.metis.util.MetisTestProperties;
import io.micrometer.observation.ObservationRegistry;

/**
 * The calls of Metis as they leave the server: through the chat models that {@link LlmClientService} builds for the preset of Metis, to an endpoint on the
 * loopback interface that answers like a provider of the Responses API. {@link MetisLlmServiceTest} covers the rest of the service with stubbed models.
 */
class MetisLlmServiceTransportTest {

    private static final String PRESET = "selfhosted";

    private static final String MODEL_OF_THE_PRESET = "qwen3-coder:30b";

    private static final String API_KEY = "key-of-the-endpoint";

    private static final String STUDENT_CODE = "int secretOfTheStudent = 42;";

    private static final MetisLlmService.Attribution ATTRIBUTION = new MetisLlmService.Attribution(11L, 22L, 33L);

    private static final JsonMapper JSON = new JsonMapper();

    private final List<Request> requests = new CopyOnWriteArrayList<>();

    private final CountDownLatch endpointReleased = new CountDownLatch(1);

    private final LLMTokenUsageService llmTokenUsageService = mock(LLMTokenUsageService.class);

    private HttpServer endpoint;

    private volatile Answer answer;

    /** What the endpoint received. */
    private record Request(String path, String authorization, String body) {
    }

    /** What the endpoint answers every request with, and how long it takes to. */
    private record Answer(int status, String body, Duration delay) {
    }

    @BeforeEach
    void startTheEndpoint() throws IOException {
        endpoint = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        endpoint.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(new Request(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"), body));
            Answer current = answer;
            try {
                // ends early when the test is over, so that a slow answer never outlives its test
                endpointReleased.await(current.delay().toMillis(), TimeUnit.MILLISECONDS);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = current.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(current.status(), bytes.length);
            try (var responseBody = exchange.getResponseBody()) {
                responseBody.write(bytes);
            }
        });
        endpoint.start();
    }

    @AfterEach
    void stopTheEndpoint() {
        endpointReleased.countDown();
        endpoint.stop(0);
    }

    @Test
    void shouldSendBothPromptsToTheModelOfThePresetAndReadItsAnswer() {
        answer = completed("{\"questions\":[]}");
        String systemPrompt = "Ask about {this}";
        String userPrompt = "class A { int f() { return x; } } // {{notAPlaceholder}}";

        MetisLlmService.Completion completion = llmService(Map.of()).complete(Pipeline.QUESTION_GENERATION, Mode.BATCH, systemPrompt, userPrompt, ATTRIBUTION);

        assertThat(completion.text()).isEqualTo("{\"questions\":[]}");
        assertThat(completion.model()).as("the model the endpoint reported").isEqualTo("qwen3-coder:30b-q4");
        assertThat(requests).singleElement().satisfies(request -> {
            assertThat(request.path()).isEqualTo("/v1/responses");
            assertThat(request.authorization()).as("the key of the endpoint of the preset").isEqualTo("Bearer " + API_KEY);
            Map<String, Object> sent = JSON.readValue(request.body(), new TypeReference<>() {
            });
            assertThat(sent).containsEntry("model", MODEL_OF_THE_PRESET).containsEntry("temperature", 0.2);
            assertThat(sent.get("input"))
                    .isEqualTo(List.of(Map.of("type", "message", "role", "system", "content", systemPrompt), Map.of("type", "message", "role", "user", "content", userPrompt)));
        });
    }

    @Test
    void shouldGiveTheTokenTrackerTheUsageAndThePresetThatPricesTheCall() {
        answer = completed("{\"score\":4}");

        llmService(Map.of()).complete(Pipeline.ANSWER_RATING, Mode.INTERACTIVE, "system", "user", ATTRIBUTION);

        ArgumentCaptor<ChatResponse> tracked = ArgumentCaptor.forClass(ChatResponse.class);
        verify(llmTokenUsageService).trackChatResponseTokenUsage(tracked.capture(), eq(LLMServiceType.METIS), eq("METIS_ANSWER_RATING"), any());
        assertThat(LlmClientService.presetOf(tracked.getValue().getMetadata())).isEqualTo(PRESET);
        assertThat(tracked.getValue().getMetadata().getUsage().getPromptTokens()).isEqualTo(120);
        assertThat(tracked.getValue().getMetadata().getUsage().getCompletionTokens()).isEqualTo(30);
        assertThat(tracked.getValue().getResults()).as("the text of the answer stays out of the tracker").isEmpty();
    }

    @Test
    void shouldRetryABatchCallAsOftenAsConfiguredAndNeverAnInteractiveCall() {
        answer = new Answer(503, "{\"error\":{\"message\":\"The model is overloaded\"}}", Duration.ZERO);
        MetisLlmService llmService = llmService(Map.of("llm.batch-max-retries", "1"));

        assertKind(() -> llmService.complete(Pipeline.QUESTION_GENERATION, Mode.BATCH, "system", "user", ATTRIBUTION), MetisLlmException.Kind.UNAVAILABLE);
        assertThat(requests).as("the request and its one retry").hasSize(2);

        requests.clear();
        assertKind(() -> llmService.complete(Pipeline.ANSWER_RATING, Mode.INTERACTIVE, "system", "user", ATTRIBUTION), MetisLlmException.Kind.UNAVAILABLE);
        assertThat(requests).as("a person waits for the answer, so the request is sent once").hasSize(1);
        verifyNoInteractions(llmTokenUsageService);
    }

    @Test
    void shouldReportARefusedRequestAsRejectedWithoutTheWordsOfTheEndpoint() {
        // The endpoint names the input it refused, and with it the code of the student
        answer = new Answer(422, "{\"error\":{\"message\":\"Invalid input: " + STUDENT_CODE + "\"}}", Duration.ZERO);

        Throwable failure = catchThrowable(() -> llmService(Map.of()).complete(Pipeline.QUESTION_GENERATION, Mode.BATCH, "system", STUDENT_CODE, ATTRIBUTION));

        assertThat(failure).isInstanceOfSatisfying(MetisLlmException.class, exception -> assertThat(exception.getKind()).isEqualTo(MetisLlmException.Kind.REJECTED)).hasNoCause()
                .hasMessageContaining("(status 422)").hasMessageNotContaining("secretOfTheStudent");
        assertThat(requests).as("the same request can never succeed, so it is not sent again").hasSize(1);
    }

    @Test
    void shouldGiveUpOnAnInteractiveCallAtItsTimeLimit() {
        answer = new Answer(200, completed("too late").body(), Duration.ofSeconds(20));
        MetisLlmService llmService = llmService(Map.of("llm.interactive-timeout-seconds", "1"));

        long start = System.nanoTime();
        assertKind(() -> llmService.complete(Pipeline.ANSWER_RATING, Mode.INTERACTIVE, "system", "user", ATTRIBUTION), MetisLlmException.Kind.UNAVAILABLE);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
        assertThat(requests).hasSize(1);
    }

    @Test
    void shouldTreatAnAnswerThatWasCutOffAsInvalidOutput() {
        // A provider that stops at the output limit sends no usable text; its tokens are counted all the same
        answer = new Answer(
                200, JSON.writeValueAsString(Map.of("id", "resp-1", "model", "qwen3-coder:30b-q4", "status", "incomplete", "incomplete_details",
                        Map.of("reason", "max_output_tokens"), "output", List.of(), "usage", Map.of("input_tokens", 120, "output_tokens", 30, "total_tokens", 150))),
                Duration.ZERO);

        assertKind(() -> llmService(Map.of()).complete(Pipeline.QUESTION_GENERATION, Mode.BATCH, "system", "user", ATTRIBUTION), MetisLlmException.Kind.INVALID_OUTPUT);
        verify(llmTokenUsageService).trackChatResponseTokenUsage(any(), eq(LLMServiceType.METIS), eq("METIS_QUESTION_GENERATION"), any());
    }

    /**
     * The service over the real chat models of a catalog with one endpoint, the one of this test, and one preset on it.
     *
     * @param metisKeys keys relative to {@code artemis.metis} beside the preset
     * @return the service
     */
    private MetisLlmService llmService(Map<String, String> metisKeys) {
        String baseUrl = "http://" + endpoint.getAddress().getHostString() + ":" + endpoint.getAddress().getPort() + "/v1";
        var catalog = new LlmProperties(Map.of("local", new Endpoint(EndpointType.OPENAI, baseUrl, API_KEY, Duration.ofSeconds(300), 3, null, null, Map.of(), List.of())),
                Map.of(PRESET, new Preset("local", MODEL_OF_THE_PRESET, Api.RESPONSES, null, 0.2, null, null, null, null, null, null)), null);
        Map<String, String> keys = new HashMap<>(metisKeys);
        keys.put("llm-preset", PRESET);
        return new MetisLlmService(new LlmClientService(catalog, new JsonMapper(), ObservationRegistry.NOOP), MetisTestProperties.with(keys), llmTokenUsageService);
    }

    private static Answer completed(String text) {
        Map<String, Object> message = Map.of("id", "msg-1", "type", "message", "role", "assistant", "status", "completed", "content",
                List.of(Map.of("type", "output_text", "text", text, "annotations", List.of())));
        Map<String, Object> response = Map.of("id", "resp-1", "model", "qwen3-coder:30b-q4", "status", "completed", "output", List.of(message), "usage",
                Map.of("input_tokens", 120, "output_tokens", 30, "total_tokens", 150));
        return new Answer(200, JSON.writeValueAsString(response), Duration.ZERO);
    }

    private static void assertKind(ThrowingCallable call, MetisLlmException.Kind expectedKind) {
        assertThatThrownBy(call).isInstanceOfSatisfying(MetisLlmException.class, exception -> assertThat(exception.getKind()).isEqualTo(expectedKind));
    }
}
