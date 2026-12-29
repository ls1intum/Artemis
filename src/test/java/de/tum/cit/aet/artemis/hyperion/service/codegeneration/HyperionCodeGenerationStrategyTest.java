package de.tum.cit.aet.artemis.hyperion.service.codegeneration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ChatModelCallAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageTrace;
import de.tum.cit.aet.artemis.admin.dto.LLMRequestDTO;
import de.tum.cit.aet.artemis.admin.repository.LLMTokenUsageRequestRepository;
import de.tum.cit.aet.artemis.admin.repository.LLMTokenUsageTraceRepository;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.config.llm.LlmTestCatalog;
import de.tum.cit.aet.artemis.core.exception.NetworkingException;
import de.tum.cit.aet.artemis.hyperion.dto.CodeGenerationResponseDTO;
import de.tum.cit.aet.artemis.hyperion.service.HyperionPromptTemplateService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;

class HyperionCodeGenerationServiceTest {

    private static final String BUILD_ENVIRONMENT_CONTEXT = "pom.xml:\n<project></project>";

    @Mock
    private ChatModel chatModel;

    @Mock
    private HyperionPromptTemplateService templates;

    @Mock
    private LLMTokenUsageService llmTokenUsageService;

    private TestCodeGenerationStrategy strategy;

    private User user;

    private ProgrammingExercise exercise;

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        // ChatClient merges request options into the model's options, so the mocked ChatModel must return non-null options from getOptions().
        lenient().when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        ChatClient chatClient = ChatClient.builder(chatModel).defaultAdvisors(ChatModelCallAdvisor.builder().chatModel(chatModel).build()).build();
        this.strategy = new TestCodeGenerationStrategy(chatClient, templates, llmTokenUsageService);

        this.user = new User();
        user.setLogin("testuser");

        this.exercise = new ProgrammingExercise();
        exercise.setId(1L);
        exercise.setProgrammingLanguage(ProgrammingLanguage.JAVA);
        exercise.setProblemStatement("Implement sorting algorithm");
    }

    @Test
    void generateCode_withValidInput_returnsFilesWithoutDuplicateStageCalls() throws Exception {
        String coreLogicJson = "{\"solutionPlan\":\"plan\",\"files\":[{\"path\":\"Sort.java\",\"content\":\"class Sort { void sort() { /* implementation */ } }\"},{\"path\":\"SortTest.java\",\"content\":\"@Test void testSort() { /* test */ }\"}]}";

        setupMockTemplateAndChatResponses(coreLogicJson);

        CodeGenerationResponseDTO result = strategy.generateCode(user, exercise, 1L, "build logs", "repo structure", BUILD_ENVIRONMENT_CONTEXT, "consistency issues");

        assertThat(result.getFiles()).hasSize(2);
        assertThat(result.getFiles().get(0).path()).isEqualTo("Sort.java");
        assertThat(result.getFiles().get(1).path()).isEqualTo("SortTest.java");

        // Base orchestration triggers every generation stage once.
        verify(chatModel, times(4)).call(any(Prompt.class));
        verify(templates).renderObject(eq("test-plan-template"), anyMap());
        verify(templates).renderObject(eq("test-structure-template"), anyMap());
        verify(templates).renderObject(eq("test-headers-template"), anyMap());
        verify(templates).renderObject(eq("test-logic-template"), anyMap());
    }

    @Test
    void generateCode_withNullPreviousLogs_handlesGracefully() throws Exception {
        String coreLogicJson = "{\"solutionPlan\":\"plan\",\"files\":[{\"path\":\"Test.java\",\"content\":\"class Test {}\"}]}";
        setupMockTemplateAndChatResponses(coreLogicJson);

        CodeGenerationResponseDTO result = strategy.generateCode(user, exercise, 1L, null, "repo structure", BUILD_ENVIRONMENT_CONTEXT, "consistency issues");

        assertThat(result.getFiles()).hasSize(1);
        verify(chatModel, times(4)).call(any(Prompt.class));
    }

    @Test
    void generateCode_withDeletedFiles_returnsDeletionPaths() throws Exception {
        String coreLogicJson = "{\"solutionPlan\":\"plan\",\"files\":[{\"path\":\"src/Sort.java\",\"content\":\"class Sort {}\"}],\"deletedFiles\":[\"src/OldSort.java\"]}";
        setupMockTemplateAndChatResponses(coreLogicJson);

        CodeGenerationResponseDTO result = strategy.generateCode(user, exercise, 1L, null, "repo structure", BUILD_ENVIRONMENT_CONTEXT, "consistency issues");

        assertThat(result.getFiles()).hasSize(1);
        assertThat(result.getDeletedFiles()).containsExactly("src/OldSort.java");
    }

    @Test
    void generateCode_withDeletedFilesFromIntermediateStage_returnsDeletionPaths() throws Exception {
        String fileStructureJson = "{\"solutionPlan\":\"plan\",\"files\":[{\"path\":\"src/Sort.java\",\"content\":\"class Sort {}\"}],\"deletedFiles\":[\"src/OldSort.java\"]}";
        String coreLogicJson = "{\"solutionPlan\":\"plan\",\"files\":[{\"path\":\"src/Sort.java\",\"content\":\"class Sort {}\"}]}";
        setupMockTemplateAndChatResponses(fileStructureJson, coreLogicJson);

        CodeGenerationResponseDTO result = strategy.generateCode(user, exercise, 1L, null, "repo structure", BUILD_ENVIRONMENT_CONTEXT, "consistency issues");

        assertThat(result.getFiles()).hasSize(1);
        assertThat(result.getDeletedFiles()).containsExactly("src/OldSort.java");
    }

    @Test
    void generateCode_withNullRepositoryStructure_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> strategy.generateCode(user, exercise, 1L, "logs", null, BUILD_ENVIRONMENT_CONTEXT, "consistency issues"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("repositoryStructure must not be null");
    }

    @Test
    void generateCode_withNullConsistencyIssues_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> strategy.generateCode(user, exercise, 1L, "logs", "repo structure", BUILD_ENVIRONMENT_CONTEXT, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("consistencyIssues must not be null");
    }

    @Test
    void generateCode_withNullBuildEnvironmentContext_throwsIllegalArgumentException() {
        assertThatThrownBy(() -> strategy.generateCode(user, exercise, 1L, "logs", "repo structure", null, "consistency issues")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("buildEnvironmentContext must not be null");
    }

    @Test
    void generateCode_withSensitivePromptContext_redactsSecretsBeforePassingThemToGenerationStages() throws Exception {
        String buildEnvironmentContext = """
                gradle.properties
                apiKey=abc123-secret
                Authorization: Bearer bearer-token-value
                repositoryUrl=https://ci-user:super-secret@example.org/repo.git
                <password>xml-secret</password>
                -----BEGIN PRIVATE KEY-----
                private-key-material
                -----END PRIVATE KEY-----
                safe.property=value
                """;
        String consistencyIssues = """
                password: another-secret
                export GH_TOKEN=ghp_1234567890abcdef
                credentials=build-user:hunter2
                Keep this diagnostic detail visible
                """;

        setupMockTemplateAndChatResponses("{\"solutionPlan\":\"plan\",\"files\":[]}");

        strategy.generateCode(user, exercise, 1L, "logs", "repo structure", buildEnvironmentContext, consistencyIssues);

        assertThat(strategy.getLastBuildEnvironmentContext()).contains("apiKey=[REDACTED]").contains("Authorization: Bearer [REDACTED]")
                .contains("repositoryUrl=https://ci-user:[REDACTED]@example.org/repo.git").contains("<password>[REDACTED]</password>").contains("[REDACTED]")
                .contains("safe.property=value").doesNotContain("abc123-secret").doesNotContain("bearer-token-value").doesNotContain("super-secret").doesNotContain("xml-secret")
                .doesNotContain("private-key-material").doesNotContain("BEGIN PRIVATE KEY");
        assertThat(strategy.getLastConsistencyIssues()).contains("password: [REDACTED]").contains("export GH_TOKEN=[REDACTED]").contains("credentials=[REDACTED]")
                .contains("Keep this diagnostic detail visible").doesNotContain("another-secret").doesNotContain("ghp_1234567890abcdef").doesNotContain("hunter2");
    }

    @Test
    void generateCode_withNonSecretConfigurationIdentifiers_keepsVisibleValues() throws Exception {
        String buildEnvironmentContext = """
                TOKEN_LIFETIME_SECONDS=3600
                PASSWORD_HASH_ALGORITHM=bcrypt
                CLIENT_SECRET=super-secret-client-value
                api_key=real-api-key-value
                """;
        String consistencyIssues = """
                password_policy=minimum-length-12
                auth_token=real-auth-token
                """;

        setupMockTemplateAndChatResponses("{\"solutionPlan\":\"plan\",\"files\":[]}");

        strategy.generateCode(user, exercise, 1L, "logs", "repo structure", buildEnvironmentContext, consistencyIssues);

        assertThat(strategy.getLastBuildEnvironmentContext()).contains("TOKEN_LIFETIME_SECONDS=3600").contains("PASSWORD_HASH_ALGORITHM=bcrypt")
                .contains("CLIENT_SECRET=[REDACTED]").contains("api_key=[REDACTED]").doesNotContain("super-secret-client-value").doesNotContain("real-api-key-value");
        assertThat(strategy.getLastConsistencyIssues()).contains("password_policy=minimum-length-12").contains("auth_token=[REDACTED]").doesNotContain("real-auth-token");
    }

    @Test
    void generateCode_withBlankBuildEnvironmentContext_usesDefaultAndTrimsConsistencyIssues() throws Exception {
        setupMockTemplateAndChatResponses("{\"solutionPlan\":\"plan\",\"files\":[]}");

        strategy.generateCode(user, exercise, 1L, "logs", "repo structure", "   \n\t  ", "  diagnostic detail  ");

        assertThat(strategy.getLastBuildEnvironmentContext()).isEqualTo("No build environment files found.");
        assertThat(strategy.getLastConsistencyIssues()).isEqualTo("diagnostic detail");
    }

    @Test
    void generateCode_withLongPromptContext_keepsRedactionAndAppliesLengthLimits() throws Exception {
        String filler = "visible-context-".repeat(900);
        String buildEnvironmentContext = "password=secret-value\n" + filler.repeat(2);
        String consistencyIssues = "token=secret-value\n" + filler.repeat(2);

        setupMockTemplateAndChatResponses("{\"solutionPlan\":\"plan\",\"files\":[]}");

        strategy.generateCode(user, exercise, 1L, "logs", "repo structure", buildEnvironmentContext, consistencyIssues);

        assertThat(strategy.getLastBuildEnvironmentContext()).startsWith("password=[REDACTED]").hasSize(12000).doesNotContain("secret-value");
        assertThat(strategy.getLastConsistencyIssues()).startsWith("token=[REDACTED]").hasSize(10000).doesNotContain("secret-value");
    }

    @Test
    void generateCode_withLargeMultilinePromptContext_redactsSecretsWithoutOverflow() throws Exception {
        String repeatedLine = "visible.property=%s\n".formatted("x".repeat(200));
        String buildEnvironmentContext = repeatedLine.repeat(40) + "password=super-secret-value\n" + repeatedLine.repeat(2460);

        setupMockTemplateAndChatResponses("{\"solutionPlan\":\"plan\",\"files\":[]}");

        assertThatCode(() -> strategy.generateCode(user, exercise, 1L, "logs", "repo structure", buildEnvironmentContext, "diagnostic detail")).doesNotThrowAnyException();
        assertThat(strategy.getLastBuildEnvironmentContext()).contains("password=[REDACTED]").doesNotContain("super-secret-value").hasSize(12000);
    }

    @Test
    void callChatClient_withValidInput_returnsResponse() throws Exception {
        String expectedPlan = "Generated solution plan";
        String jsonResponse = "{\"solutionPlan\":\"" + expectedPlan + "\",\"files\":[]}";
        Map<String, Object> templateVariables = Map.of("key", "value");

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(jsonResponse));

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, "test-template", templateVariables);

        assertThat(result).isNotNull();
        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
        verify(templates).renderObject("test-template", templateVariables);
        verify(chatModel).call(any(Prompt.class));
    }

    @Test
    void callChatClient_withUsageMetadata_tracksTokenUsage() throws Exception {
        String expectedPlan = "Generated solution plan";
        String jsonResponse = "{\"solutionPlan\":\"" + expectedPlan + "\",\"files\":[]}";
        Map<String, Object> templateVariables = Map.of("key", "value");
        String modelName = "gpt-5-mini-2025-08-07";
        String pipelineId = "HYPERION_CODE_GENERATION_SOLUTION_TEST_TEMPLATE";
        LLMRequestDTO llmRequest = new LLMRequestDTO(modelName, 11, 7, pipelineId);

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(jsonResponse, modelName, 11, 7));
        when(llmTokenUsageService.buildLLMRequest(any(ChatResponse.class), eq(pipelineId))).thenReturn(llmRequest);

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, "test-template", templateVariables);

        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
        verify(llmTokenUsageService).buildLLMRequest(any(ChatResponse.class), eq(pipelineId));
        verify(llmTokenUsageService).saveLLMTokenUsage(eq(List.of(llmRequest)), eq(LLMServiceType.HYPERION), any());
    }

    @Test
    void callChatClient_withUsageMetadataAndMissingCourseId_doesNotTrackTokenUsage() throws Exception {
        String expectedPlan = "Generated solution plan";
        String jsonResponse = "{\"solutionPlan\":\"" + expectedPlan + "\",\"files\":[]}";
        Map<String, Object> templateVariables = Map.of("key", "value");
        String modelName = "gpt-5-mini-2025-08-07";

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(jsonResponse, modelName, 11, 7));

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, null, "test-template", templateVariables);

        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
        verifyNoInteractions(llmTokenUsageService);
    }

    @Test
    void callChatClient_withoutUsageMetadata_doesNotTrackTokenUsage() throws Exception {
        String expectedPlan = "Generated solution plan";
        String jsonResponse = "{\"solutionPlan\":\"" + expectedPlan + "\",\"files\":[]}";
        Map<String, Object> templateVariables = Map.of("key", "value");

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(jsonResponse));

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, "test-template", templateVariables);

        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
        verifyNoInteractions(llmTokenUsageService);
    }

    @Test
    void callChatClient_whenTokenUsagePersistenceFails_returnsResponse() throws Exception {
        String expectedPlan = "Generated solution plan";
        String jsonResponse = "{\"solutionPlan\":\"" + expectedPlan + "\",\"files\":[]}";
        Map<String, Object> templateVariables = Map.of("key", "value");
        String modelName = "gpt-5-mini-2025-08-07";
        String pipelineId = "HYPERION_CODE_GENERATION_SOLUTION_TEST_TEMPLATE";
        LLMRequestDTO llmRequest = new LLMRequestDTO(modelName, 11, 7, pipelineId);

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(jsonResponse, modelName, 11, 7));
        when(llmTokenUsageService.buildLLMRequest(any(ChatResponse.class), eq(pipelineId))).thenReturn(llmRequest);
        doThrow(new IllegalStateException("database unavailable")).when(llmTokenUsageService).saveLLMTokenUsage(any(), eq(LLMServiceType.HYPERION), any());

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, "test-template", templateVariables);

        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
        verify(llmTokenUsageService).saveLLMTokenUsage(eq(List.of(llmRequest)), eq(LLMServiceType.HYPERION), any());
    }

    @ParameterizedTest
    @CsvSource(value = { "11,7,true", "0,0,true", "-11,7,false", "11,-7,false", "null,7,false", "11,null,false", "null,null,false" }, nullValues = "null")
    void callChatClient_onlyPersistsCompleteNonnegativeTokenCounts(Integer input, Integer output, boolean persisted) throws Exception {
        String jsonResponse = "{\"solutionPlan\":\"Generated solution plan\",\"files\":[]}";
        Map<String, Object> templateVariables = Map.of("key", "value");
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(input);
        when(usage.getCompletionTokens()).thenReturn(output);
        ChatResponse response = new ChatResponse(List.of(new Generation(new AssistantMessage(jsonResponse))),
                ChatResponseMetadata.builder().model("gpt-5-mini").usage(usage).build());
        var traces = mock(LLMTokenUsageTraceRepository.class);
        var accounting = new LLMTokenUsageService(traces, mock(LLMTokenUsageRequestRepository.class), LlmTestCatalog.empty());
        ChatClient chatClient = ChatClient.builder(chatModel).defaultAdvisors(ChatModelCallAdvisor.builder().chatModel(chatModel).build()).build();
        var testedStrategy = new TestCodeGenerationStrategy(chatClient, templates, accounting);
        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(response);

        CodeGenerationResponseDTO result = testedStrategy.testCallChatClient(user, exercise, "test-template", templateVariables);

        assertThat(result.getSolutionPlan()).isEqualTo("Generated solution plan");
        if (persisted) {
            var saved = ArgumentCaptor.forClass(LLMTokenUsageTrace.class);
            verify(traces).save(saved.capture());
            assertThat(saved.getValue().getLLMRequests()).singleElement().satisfies(request -> {
                assertThat(request.getNumInputTokens()).isEqualTo(input);
                assertThat(request.getNumOutputTokens()).isEqualTo(output);
            });
        }
        else {
            verifyNoInteractions(traces);
        }
    }

    @Test
    void callChatClient_withPromptPath_buildsPipelineIdFromFilenameOnly() throws Exception {
        String expectedPlan = "Generated solution plan";
        String jsonResponse = "{\"solutionPlan\":\"" + expectedPlan + "\",\"files\":[]}";
        Map<String, Object> templateVariables = Map.of("key", "value");
        String modelName = "gpt-5-mini-2025-08-07";
        String promptPath = "/prompts/hyperion/solution/1_plan.st";
        String pipelineId = "HYPERION_CODE_GENERATION_SOLUTION_1_PLAN";
        LLMRequestDTO llmRequest = new LLMRequestDTO(modelName, 11, 7, pipelineId);

        when(templates.renderObject(promptPath, templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(jsonResponse, modelName, 11, 7));
        when(llmTokenUsageService.buildLLMRequest(any(ChatResponse.class), eq(pipelineId))).thenReturn(llmRequest);

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, promptPath, templateVariables);

        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
        verify(llmTokenUsageService).buildLLMRequest(any(ChatResponse.class), eq(pipelineId));
        verify(llmTokenUsageService).saveLLMTokenUsage(eq(List.of(llmRequest)), eq(LLMServiceType.HYPERION), any());
    }

    @Test
    void callChatClient_withInvalidJson_throwsNetworkingException() {
        String invalidJsonResponse = "{\"solutionPlan\":\"broken json\"";
        Map<String, Object> templateVariables = Map.of("key", "value");
        String modelName = "gpt-5-mini-2025-08-07";

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(invalidJsonResponse, modelName, 11, 7));

        assertThatThrownBy(() -> strategy.testCallChatClient(user, exercise, "test-template", templateVariables)).isInstanceOf(NetworkingException.class)
                .hasMessageContaining("AI response processing failed due to illegal argument. Please retry.");
        verifyNoInteractions(llmTokenUsageService);
    }

    @Test
    void callChatClient_withMarkdownWrappedJson_returnsResponse() throws Exception {
        String expectedPlan = "Generated solution plan";
        String wrappedJsonResponse = """
                ```json
                {"solutionPlan":"%s","files":[]}
                ```
                """.formatted(expectedPlan);
        Map<String, Object> templateVariables = Map.of("key", "value");

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(wrappedJsonResponse));

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, "test-template", templateVariables);

        assertThat(result).isNotNull();
        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
    }

    @Test
    void callChatClient_withSurroundingTextAndEmbeddedJson_returnsResponse() throws Exception {
        String expectedPlan = "Generated solution plan";
        String wrappedJsonResponse = """
                Here is the generated output:
                {"solutionPlan":"%s","files":[]}
                """.formatted(expectedPlan);
        Map<String, Object> templateVariables = Map.of("key", "value");

        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(wrappedJsonResponse));

        CodeGenerationResponseDTO result = strategy.testCallChatClient(user, exercise, "test-template", templateVariables);

        assertThat(result).isNotNull();
        assertThat(result.getSolutionPlan()).isEqualTo(expectedPlan);
    }

    @Test
    void callChatClient_withTransientOpenAiException_throwsNetworkingException() {
        Map<String, Object> templateVariables = Map.of("key", "value");
        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenThrow(new ResourceAccessException("Temporary AI service issue"));

        assertThatThrownBy(() -> strategy.testCallChatClient(user, exercise, "test-template", templateVariables)).isInstanceOf(NetworkingException.class)
                .hasMessageContaining("Temporary AI service issue. Please retry.");
    }

    @Test
    void callChatClient_withNonTransientOpenAiException_throwsNetworkingException() {
        Map<String, Object> templateVariables = Map.of("key", "value");
        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenThrow(new RestClientException("AI configuration error"));

        assertThatThrownBy(() -> strategy.testCallChatClient(user, exercise, "test-template", templateVariables)).isInstanceOf(NetworkingException.class)
                .hasMessageContaining("AI request failed due to configuration or input. Check model and request.");
    }

    @Test
    void callChatClient_withRuntimeException_throwsNetworkingException() {
        Map<String, Object> templateVariables = Map.of("key", "value");
        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("JSON parse failed"));

        assertThatThrownBy(() -> strategy.testCallChatClient(user, exercise, "test-template", templateVariables)).isInstanceOf(NetworkingException.class)
                .hasMessageContaining("AI request failed due to an internal processing error.").hasRootCauseMessage("JSON parse failed");
    }

    @Test
    void callChatClient_withChannelTimeout_throwsUserFriendlyNetworkingException() {
        Map<String, Object> templateVariables = Map.of("key", "value");
        when(templates.renderObject("test-template", templateVariables)).thenReturn("rendered prompt");
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException(new TimeoutException("Channel response timed out after 60000 milliseconds.")));

        assertThatThrownBy(() -> strategy.testCallChatClient(user, exercise, "test-template", templateVariables)).isInstanceOf(NetworkingException.class).hasMessageContaining(
                "The AI took too long to respond and this generation request timed out after 15 minutes. Please refresh first to check whether any files were already created or updated. If nothing changed, start the generation again.");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = { "[]", "not-json", "{broken}extra" })
    void oversizedMalformedSelectedFeedbackFallsBackToEmptyThreads(String prefix) throws Exception {
        setupMockTemplateAndChatResponses("{\"files\":[]}");
        strategy.generateCode(user, exercise, 1L, "", "tree", "", "", prefix + " ".repeat(30000) + "tail");
        assertThat(strategy.lastSelectedFeedbackThreads).isEqualTo("{\"threads\":[]}");
    }

    @Test
    void oversizedSelectedFeedbackWithWrongSchemaFallsBackToEmptyThreads() throws Exception {
        setupMockTemplateAndChatResponses("{\"files\":[]}");
        for (String payload : List.of("[\"" + "x".repeat(13000) + "\"]", "{\"other\":\"" + "x".repeat(13000) + "\"}")) {
            strategy.generateCode(user, exercise, 1L, "", "tree", "", "", payload);
            assertThat(strategy.lastSelectedFeedbackThreads).isEqualTo("{\"threads\":[]}");
        }
    }

    @Test
    void selectedFeedbackDropsWholeTrailingThreadsAndKeepsValidJson() throws Exception {
        setupMockTemplateAndChatResponses("{\"files\":[]}");
        String firstThread = "{\"id\":1,\"targetType\":\"SOLUTION_REPO\",\"comments\":[{\"type\":\"USER\",\"text\":\"keep\"}]}";
        String payload = "{\"threads\":[" + firstThread + ",{\"id\":2,\"targetType\":\"SOLUTION_REPO\",\"comments\":[{\"type\":\"USER\",\"text\":\"" + "x".repeat(30000)
                + "\"}]}]}";
        strategy.generateCode(user, exercise, 1L, null, "tree", "", "", payload);
        assertThat(strategy.lastSelectedFeedbackThreads).isEqualTo("{\"threads\":[" + firstThread + "]}");
        strategy.generateCode(user, exercise, 1L, null, "tree", "", "", "{\"threads\":[],\"extra\":\"" + "x".repeat(30000) + "\"}");
        assertThat(strategy.lastSelectedFeedbackThreads).isEqualTo("{\"threads\":[]}");
    }

    @Test
    void selectedFeedbackDefaultsBlankAndRejectsNull() throws Exception {
        setupMockTemplateAndChatResponses("{\"files\":[]}");
        strategy.generateCode(user, exercise, 1L, null, "tree", "", "", " ");
        assertThat(strategy.lastSelectedFeedbackThreads).isEqualTo("{\"threads\":[]}");
        assertThatThrownBy(() -> strategy.generateCode(user, exercise, 1L, null, "tree", "", "", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("selectedFeedbackThreads must not be null");
        assertThatThrownBy(() -> strategy.generateCode(null, exercise, 1L, null, "tree", "", "", "{}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("user must not be null");
        assertThatThrownBy(() -> strategy.generateCode(user, null, 1L, null, "tree", "", "", "{}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("exercise must not be null");
    }

    @Test
    void templateVariablesEnforceRequiredInputsAndRepositoryTargets() {
        assertThatThrownBy(() -> strategy.baseTemplateVariables(null, "tree", "build", "issues", "{}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("exercise must not be null");
        assertThatThrownBy(() -> strategy.baseTemplateVariables(exercise, null, "build", "issues", "{}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("repositoryStructure must not be null");
        assertThatThrownBy(() -> strategy.baseTemplateVariables(exercise, "tree", null, "issues", "{}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("buildEnvironmentContext must not be null");
        assertThatThrownBy(() -> strategy.baseTemplateVariables(exercise, "tree", "build", null, "{}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("consistencyIssues must not be null");
        assertThatThrownBy(() -> strategy.baseTemplateVariables(exercise, "tree", "build", "issues", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("selectedFeedbackThreads must not be null");
        assertThat(strategy.baseTemplateVariables(exercise, "tree", "build", "issues", "{}")).containsEntry("programmingLanguage", ProgrammingLanguage.JAVA)
                .containsEntry("testContext", "No tests available yet.");
        strategy.repositoryType = RepositoryType.TEMPLATE;
        assertThat(strategy.baseTemplateVariables(exercise, "tree", "build", "issues", "{}").get("targetBuildOutcome").toString()).contains("exactly 0%");
        strategy.repositoryType = RepositoryType.SOLUTION;
        assertThat(strategy.baseTemplateVariables(exercise, "tree", "build", "issues", "{}").get("targetBuildOutcome").toString()).contains("exactly 100%");
        strategy.repositoryType = RepositoryType.TESTS;
        assertThat(strategy.baseTemplateVariables(exercise, "tree", "build", "issues", "{}")).doesNotContainKey("targetBuildOutcome");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    @org.junit.jupiter.params.provider.ValueSource(strings = { " ", "null" })
    void absentOrNullJsonResponseHasProcessingError(String response) {
        when(templates.renderObject(eq("test-prompt"), anyMap())).thenReturn("prompt");
        when(chatModel.call(any(Prompt.class))).thenReturn(response == null ? new ChatResponse(List.of()) : createChatResponse(response));
        assertThatThrownBy(() -> strategy.testCallChatClient(user, exercise, "test-prompt", Map.of())).isInstanceOf(NetworkingException.class)
                .hasMessage("AI response processing failed due to illegal argument. Please retry.");
    }

    private void setupMockTemplateAndChatResponses(String finalResponse) {
        setupMockTemplateAndChatResponses("{\"solutionPlan\":\"plan\",\"files\":[]}", finalResponse);
    }

    private void setupMockTemplateAndChatResponses(String fileStructureResponse, String finalResponse) {
        String planResponse = "{\"solutionPlan\":\"Generated plan\",\"files\":[]}";
        String headersResponse = "{\"solutionPlan\":\"plan\",\"files\":[]}";

        when(templates.renderObject(eq("test-plan-template"), anyMap())).thenReturn("rendered plan");
        when(templates.renderObject(eq("test-structure-template"), anyMap())).thenReturn("rendered structure");
        when(templates.renderObject(eq("test-headers-template"), anyMap())).thenReturn("rendered headers");
        when(templates.renderObject(eq("test-logic-template"), anyMap())).thenReturn("rendered logic");

        when(chatModel.call(any(Prompt.class))).thenReturn(createChatResponse(planResponse)).thenReturn(createChatResponse(fileStructureResponse))
                .thenReturn(createChatResponse(headersResponse)).thenReturn(createChatResponse(finalResponse));
    }

    private ChatResponse createChatResponse(String content) {
        AssistantMessage message = new AssistantMessage(content);
        Generation generation = new Generation(message);
        ChatResponseMetadata metadata = ChatResponseMetadata.builder().build();
        return new ChatResponse(List.of(generation), metadata);
    }

    private ChatResponse createChatResponse(String content, String modelName, int promptTokens, int completionTokens) {
        AssistantMessage message = new AssistantMessage(content);
        Generation generation = new Generation(message);
        ChatResponseMetadata metadata = ChatResponseMetadata.builder().model(modelName).usage(new DefaultUsage(promptTokens, completionTokens)).build();
        return new ChatResponse(List.of(generation), metadata);
    }

    private static class TestCodeGenerationStrategy extends HyperionCodeGenerationService {

        private String lastBuildEnvironmentContext;

        private String lastConsistencyIssues;

        private String lastSelectedFeedbackThreads;

        private RepositoryType repositoryType = RepositoryType.SOLUTION;

        public TestCodeGenerationStrategy(ChatClient chatClient, HyperionPromptTemplateService templates, LLMTokenUsageService llmTokenUsageService) {
            super(de.tum.cit.aet.artemis.hyperion.service.HyperionTestChatClients.returning(chatClient), templates, llmTokenUsageService);
        }

        @Override
        protected CodeGenerationResponseDTO generateSolutionPlan(User user, ProgrammingExercise exercise, Long courseId, String previousBuildLogs, String repositoryStructure,
                String buildEnvironmentContext, String consistencyIssues, String selectedFeedbackThreads) throws NetworkingException {
            lastBuildEnvironmentContext = buildEnvironmentContext;
            lastConsistencyIssues = consistencyIssues;
            lastSelectedFeedbackThreads = selectedFeedbackThreads;
            Map<String, Object> variables = Map.of("test", "plan");
            return callChatClient(user, exercise, courseId, "test-plan-template", variables);
        }

        @Override
        protected CodeGenerationResponseDTO defineFileStructure(User user, ProgrammingExercise exercise, Long courseId, String solutionPlan, String repositoryStructure,
                String buildEnvironmentContext, String consistencyIssues, String selectedFeedbackThreads) throws NetworkingException {
            Map<String, Object> variables = Map.of("test", "structure");
            return callChatClient(user, exercise, courseId, "test-structure-template", variables);
        }

        @Override
        protected CodeGenerationResponseDTO generateClassAndMethodHeaders(User user, ProgrammingExercise exercise, Long courseId, String solutionPlan, String repositoryStructure,
                String buildEnvironmentContext, String consistencyIssues, String selectedFeedbackThreads, CodeGenerationResponseDTO fileStructure) throws NetworkingException {
            Map<String, Object> variables = Map.of("test", "headers");
            return callChatClient(user, exercise, courseId, "test-headers-template", variables);
        }

        @Override
        protected CodeGenerationResponseDTO generateCoreLogic(User user, ProgrammingExercise exercise, Long courseId, String solutionPlan, String repositoryStructure,
                String buildEnvironmentContext, String consistencyIssues, String selectedFeedbackThreads, CodeGenerationResponseDTO headers) throws NetworkingException {
            Map<String, Object> variables = Map.of("test", "logic");
            return callChatClient(user, exercise, courseId, "test-logic-template", variables);
        }

        @Override
        protected RepositoryType getRepositoryType() {
            return repositoryType;
        }

        // Expose protected method for testing
        public CodeGenerationResponseDTO testCallChatClient(User user, ProgrammingExercise exercise, Long courseId, String prompt, Map<String, Object> templateVariables)
                throws NetworkingException {
            return callChatClient(user, exercise, courseId, prompt, templateVariables);
        }

        public CodeGenerationResponseDTO testCallChatClient(User user, ProgrammingExercise exercise, String prompt, Map<String, Object> templateVariables)
                throws NetworkingException {
            return testCallChatClient(user, exercise, 1L, prompt, templateVariables);
        }

        public String getLastBuildEnvironmentContext() {
            return lastBuildEnvironmentContext;
        }

        public String getLastConsistencyIssues() {
            return lastConsistencyIssues;
        }
    }
}
