package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import tools.jackson.databind.json.JsonMapper;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.aiworker.api.LlmChatOptions;
import de.tum.cit.aet.artemis.hyperion.protocol.ProviderUsageUpdate;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport.Kind;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.HyperionGenerationSettings;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderFailureCooldown;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderUsageSink;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderUsageTransport;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.PromptTemplates;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.RepositoryRole;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.WorkerUsageRecorder;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.AgentVerifyReport;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.ContractWitnessOutcome;

class SpecFidelityCriticTest {

    private static final String GITHUB_SENTINEL = "ghp_ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghij";

    private static final JsonMapper FIXTURE_MAPPER = JsonMapper.builder().build();

    private final JsonMapper objectMapper = JsonMapper.builder().build();

    private static final String UNICODE_BRIEF = "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark "
            + "sequence, CJK characters, and at least one emoji.";

    /** A complete artifact set whose solution declares a {@code public} member, which is what makes the contract reviewer's {@code apiChecks} array mandatory. */
    private static final Map<RepositoryRole, Map<String, String>> PUBLIC_API_ARTIFACTS = Map.of(RepositoryRole.SOLUTION,
            Map.of("src/Graphemes.java", "class Graphemes { public int count(String value) { return value.length(); } }"), RepositoryRole.TEMPLATE,
            Map.of("src/Graphemes.java", "class Graphemes { int count(String value) { return 0; } }"), RepositoryRole.TESTS,
            Map.of("test/GraphemesTest.java", "class GraphemesTest { void cjk() { assertEquals(2, count(\"漢字\")); } }"));

    /** A complete artifact set whose rendered evidence alone exceeds the reviewer's artifact budget, so the review stops at the evidence cap and not at an earlier guard. */
    private static final Map<RepositoryRole, Map<String, String>> OVERSIZED_ARTIFACTS = Map.of(RepositoryRole.SOLUTION, Map.of("src/Large.java", "x".repeat(100_000)),
            RepositoryRole.TEMPLATE, Map.of("src/Large.java", "class Large {}"), RepositoryRole.TESTS, Map.of("test/LargeTest.java", "class LargeTest {}"));

    private static final Map<RepositoryRole, Map<String, String>> COMPLETE_ARTIFACTS = Map.of(RepositoryRole.SOLUTION,
            Map.of("src/Graphemes.java", "class Graphemes { int count(String value) { return value.length(); } }"), RepositoryRole.TEMPLATE,
            Map.of("src/Graphemes.java", "class Graphemes { int count(String value) { return 0; } }"), RepositoryRole.TESTS,
            Map.of("test/GraphemesTest.java", "class GraphemesTest { void cjk() { assertEquals(2, count(\"漢字\")); } }"));

    @Test
    void providerFailureDoesNotExposePrivateMessagesInCriticCallerLogsOrSpecificationAudit() {
        ChatModel model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        var serverFailure = new HttpServerErrorException(HttpStatus.valueOf(500));
        String privateMarker = "private-review-provider-body-marker";
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException(privateMarker, serverFailure));
        var critic = criticWithModel(ChatClient.create(model), "review-model");
        Logger logger = (Logger) LoggerFactory.getLogger(SpecFidelityCritic.class.getPackageName());
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            var specification = critic.reviewSpecification(UNICODE_BRIEF, "R1: count Unicode grapheme clusters.", null, () -> false);
            var report = critique(critic, UNICODE_BRIEF, "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
            assertThat(specification.complete()).isFalse();
            assertThat(specification.auditSummary()).doesNotContain(privateMarker).contains("IllegalStateException", "HTTP 500");
            assertThat(report.findings()).noneMatch(finding -> finding.detail().contains(privateMarker));
            assertThat(appender.list).filteredOn(event -> event.getThreadName().equals(Thread.currentThread().getName()))
                    .anyMatch(event -> event.getLoggerName().equals(SpecFidelityCritic.class.getName()))
                    .allSatisfy(event -> assertThat(event.getFormattedMessage()).doesNotContain(privateMarker));
        }
        finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static ChatResponse jsonResponse(String body) {
        if (body.startsWith("{") && body.endsWith("}")) {
            Map<String, String> auditDefaults = Map.of("exampleChecks",
                    "[{\"claim\":\"fixture outcome\",\"computedOutcome\":\"fixture outcome\",\"consistent\":true,\"reason\":\"the outcomes agree\"}]", "apiChecks",
                    "[{\"symbol\":\"fixture API\",\"discoverable\":true,\"reason\":\"the API is stated\"}]", "templateChecks",
                    "[{\"test\":\"fixture\",\"targetReached\":true,\"reason\":\"the target is reached\"}]", "mutantChecks",
                    "[{\"mutant\":\"fixture mutant\",\"killed\":true,\"reason\":\"an assertion kills it\"}]");

            for (Map.Entry<String, String> field : auditDefaults.entrySet()) {
                if (!body.contains("\"" + field.getKey() + "\"")) {
                    String remainder = body.substring(1);
                    body = "{\"" + field.getKey() + "\":" + field.getValue() + (remainder.equals("}") ? "" : ",") + remainder;
                }
            }

            for (String field : List.of("uncovered", "contradictions", "hiddenRequirements", "weakOracle", "templateGaps", "missingExamples", "invented", "unrequestedChanges",
                    "missingRequestedChanges")) {
                if (!body.contains("\"" + field + "\"")) {
                    String remainder = body.substring(1);
                    body = "{\"" + field + "\":[]" + (remainder.equals("}") ? "" : ",") + remainder;
                }
            }
        }

        return rawResponse(body);
    }

    private static ChatResponse rawResponse(String body) {
        if (body.startsWith("{") && body.contains("\"learningFit\"") && !body.contains("\"boundaryChecks\"")) {
            body = "{\"boundaryChecks\":[]," + body.substring(1);
        }
        if (body.startsWith("{") && body.contains("\"learningFit\"") && !body.contains("\"goalChecks\"")) {
            try {
                SpecificationFixture fixture = FIXTURE_MAPPER.readValue(body, SpecificationFixture.class);
                if (fixture.learningFit() != null) {
                    String checks = FIXTURE_MAPPER.writeValueAsString(List.of(new GoalCheckFixture("G1", true, fixture.learningFit().specEvidenceIds(),
                            "The fixture assigns the requested learner work through the cited specification.")));
                    body = "{\"goalChecks\":" + checks + "," + body.substring(1);
                }
            }
            catch (RuntimeException ignored) {
                // Preserve intentionally malformed provider responses for the parser tests.
            }
        }
        return exactRawResponse(body);
    }

    private record SpecificationFixture(@Nullable LearningFitFixture learningFit) {
    }

    private record LearningFitFixture(@Nullable List<String> specEvidenceIds) {
    }

    private record GoalCheckFixture(String goalId, boolean covered, @Nullable List<String> specEvidenceIds, String reason) {
    }

    private record BriefGoalRequestFixture(String brief) {
    }

    private record GoalQuoteFixture(String quote, BriefLearningGoals.ConstructorBaseline constructorBaseline, BriefLearningGoals.LearnerArtifact learnerArtifact) {

        GoalQuoteFixture(String quote, BriefLearningGoals.ConstructorBaseline constructorBaseline) {
            this(quote, constructorBaseline, BriefLearningGoals.LearnerArtifact.UNSPECIFIED);
        }
    }

    private record GoalInventoryFixture(List<GoalQuoteFixture> goals, List<BriefLearningGoals.SuppliedDeclaration> suppliedDeclarations) {
    }

    private static ChatResponse exactRawResponse(String body) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(body))));
    }

    /** The smallest artifact set that passes the completeness check. The tests repository carries the reviewed test names because assertions read them back out of the prompt. */
    private static Map<RepositoryRole, Map<String, String>> minimalArtifacts(List<String> testNames) {
        return Map.of(RepositoryRole.SOLUTION, Map.of("src/ReviewFixture.java", "class ReviewFixture {}"), RepositoryRole.TEMPLATE,
                Map.of("src/ReviewFixture.java", "class ReviewFixture {}"), RepositoryRole.TESTS,
                Map.of("test-names.txt", testNames.isEmpty() ? "(no test names)" : String.join("\n", testNames)));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void emptyTemplateRunsBothQualityReviewPasses(boolean adaptation) {
        var scripted = criticScripted(jsonResponse("{}"), jsonResponse("{}"));
        Map<RepositoryRole, Map<String, String>> artifacts = Map.of(RepositoryRole.SOLUTION, COMPLETE_ARTIFACTS.get(RepositoryRole.SOLUTION), RepositoryRole.TEMPLATE, Map.of(),
                RepositoryRole.TESTS, COMPLETE_ARTIFACTS.get(RepositoryRole.TESTS));

        SpecFidelityReport report = adaptation
                ? scripted.critic().critiqueAdaptation("Implement the requested behavior.", "# Task", List.of(), "Preserve the empty starter.", artifacts, null, () -> false, null)
                : critique(scripted.critic(), "Implement the requested behavior.", "# Task", List.of(), artifacts, null);

        assertThat(report.findings()).isEmpty();
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "SOLUTION", "TEMPLATE", "TESTS" })
    void missingRepositorySnapshotStillStopsBothReviewEntryPoints(String missingRole) {
        Map<RepositoryRole, Map<String, String>> artifacts = new EnumMap<>(COMPLETE_ARTIFACTS);
        artifacts.remove(RepositoryRole.valueOf(missingRole));
        var scripted = criticScripted(List.of());

        SpecFidelityReport generation = critique(scripted.critic(), "Implement the requested behavior.", "# Task", List.of(), artifacts, null);
        SpecFidelityReport adaptation = scripted.critic().critiqueAdaptation("Implement the requested behavior.", "# Task", List.of(), "Preserve the starter.", artifacts, null,
                () -> false, null);

        assertThat(generation.findings()).anySatisfy(finding -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
        assertThat(adaptation.findings()).anySatisfy(finding -> assertThat(finding.kind()).isEqualTo(Kind.ADAPTATION_SCOPE_REVIEW_UNAVAILABLE));
        verify(scripted.model(), never()).call(any(Prompt.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "SOLUTION", "TESTS" })
    void emptyExecutableRepositoryStillStopsBothReviewEntryPoints(String emptyRole) {
        Map<RepositoryRole, Map<String, String>> artifacts = new EnumMap<>(COMPLETE_ARTIFACTS);
        artifacts.put(RepositoryRole.valueOf(emptyRole), Map.of());
        var scripted = criticScripted(List.of());

        SpecFidelityReport generation = critique(scripted.critic(), "Implement the requested behavior.", "# Task", List.of(), artifacts, null);
        SpecFidelityReport adaptation = scripted.critic().critiqueAdaptation("Implement the requested behavior.", "# Task", List.of(), "Preserve the starter.", artifacts, null,
                () -> false, null);

        assertThat(generation.findings()).anySatisfy(finding -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
        assertThat(adaptation.findings()).anySatisfy(finding -> assertThat(finding.kind()).isEqualTo(Kind.ADAPTATION_SCOPE_REVIEW_UNAVAILABLE));
        verify(scripted.model(), never()).call(any(Prompt.class));
    }

    @Test
    void identicalRepositoryContentDoesNotExhaustTheReviewBudget() {
        String sharedContent = "// Shared build support\n" + "unchanged support\n".repeat(2_000);
        Map<RepositoryRole, Map<String, String>> artifacts = Map.of(RepositoryRole.SOLUTION, Map.of("build-support.txt", sharedContent), RepositoryRole.TEMPLATE,
                Map.of("build-support.txt", sharedContent), RepositoryRole.TESTS, Map.of("build-support.txt", sharedContent));
        var scripted = criticScripted(jsonResponse("{}"), jsonResponse("{}"));

        SpecFidelityReport report = critique(scripted.critic(), "Implement the requested behavior.", "# Task", List.of(), artifacts, null);

        assertThat(report.findings()).isEmpty();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues()).allSatisfy(prompt -> assertThat(prompt.getContents()).containsOnlyOnce(sharedContent).contains("SOLUTION: build-support.txt",
                "TEMPLATE: build-support.txt", "TESTS: build-support.txt"));
    }

    @Test
    void duplicateRepairDiffCannotDisplaceTheCompleteCurrentCandidateFromReview() {
        var scripted = criticScripted(jsonResponse("{}"), jsonResponse("{}"));
        String specification = "## Rules\nKeep the contract intact.";
        SpecFidelityReport prior = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(Kind.TEMPLATE_QUALITY_GAP, "preserve this previous claim", "recheck its current evidence")));

        SpecFidelityReport result = scripted.critic().critique("Implement the requested behavior.", "# Task", List.of(), COMPLETE_ARTIFACTS, null, () -> false, prior,
                specification, "duplicate diff\n".repeat(12_000), null);

        assertThat(result.findings()).isEmpty();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues()).allSatisfy(prompt -> {
            String text = prompt.getInstructions().get(1).getText();
            assertThat(text).contains("## Rules", "Keep the contract intact.", "preserve this previous claim", "recheck its current evidence").hasSizeLessThan(120_000);
            COMPLETE_ARTIFACTS.values().forEach(files -> files.values().forEach(content -> assertThat(text).contains(content)));
        });
    }

    @Test
    void primarySourceFitsWithoutDuplicatingItAndKeepsOracleCitationIds() {
        String brief = "Extend the supplied operation.\n\n" + "b".repeat(35_000);
        String specification = "## Rules\n\nPreserve the old guard.\n" + "s".repeat(40_000);
        var scripted = criticScripted(jsonResponse("{}"), jsonResponse("{}"));

        SpecFidelityReport report = scripted.critic().critique(brief, "# Task", List.of(), COMPLETE_ARTIFACTS, null, () -> false, null, specification, null, null);

        assertThat(report.findings()).isEmpty();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues()).allSatisfy(prompt -> assertThat(prompt.getInstructions().get(1).getText()).containsOnlyOnce("Extend the supplied operation.")
                .containsOnlyOnce("Preserve the old guard.").containsOnlyOnce("b".repeat(35_000)).containsOnlyOnce("s".repeat(40_000))
                .contains("[P1] Extend the supplied operation.", "[P2] b", "[P3] ## Rules", "[P4] Preserve the old guard.", "[P5] s")
                .contains("INSTRUCTOR BRIEF", "APPROVED SPECIFICATION CONTRACT").hasSizeLessThan(120_000));
    }

    @Test
    void reviewRetainsDifferentContentsAtTheSameRepositoryPath() {
        var scripted = criticScripted(jsonResponse("{}"), jsonResponse("{}"));
        Map<RepositoryRole, Map<String, String>> artifacts = Map.of(RepositoryRole.SOLUTION, Map.of("build-support.txt", "reference support"), RepositoryRole.TEMPLATE,
                Map.of("build-support.txt", "modified starter support"), RepositoryRole.TESTS, Map.of("build-support.txt", "different grading support"));

        critique(scripted.critic(), "Implement the requested behavior.", "# Task", List.of(), artifacts, null);

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues()).allSatisfy(prompt -> assertThat(prompt.getContents()).contains("--- SOLUTION: build-support.txt ---\nreference support",
                "--- TEMPLATE: build-support.txt ---\nmodified starter support", "--- TESTS: build-support.txt ---\ndifferent grading support"));
    }

    private static SpecFidelityReport critique(SpecFidelityCritic critic, String brief, String problemStatement, List<String> testNames) {
        return critique(critic, brief, problemStatement, testNames, null);
    }

    private static SpecFidelityReport critique(SpecFidelityCritic critic, String brief, String problemStatement, List<String> testNames,
            @Nullable Consumer<ChatResponse> usageSink) {
        return critique(critic, brief, problemStatement, testNames, minimalArtifacts(testNames), usageSink);
    }

    private static SpecFidelityReport critique(SpecFidelityCritic critic, @Nullable String brief, @Nullable String problemStatement, List<String> testNames,
            Map<RepositoryRole, Map<String, String>> artifacts, @Nullable Consumer<ChatResponse> usageSink) {
        return critic.critique(brief, problemStatement, testNames, artifacts, usageSink, () -> false, null, null, null, null);
    }

    private static SpecFidelityReport critiqueAdaptation(SpecFidelityCritic critic, String brief, String problemStatement, List<String> testNames, String adaptationChanges,
            @Nullable Consumer<ChatResponse> usageSink) {
        return critic.critiqueAdaptation(brief, problemStatement, testNames, adaptationChanges, minimalArtifacts(testNames), usageSink, () -> false, null);
    }

    private SpecFidelityCritic criticWithModel(ChatClient chatClient, String configuredModel) {
        return criticWithCooldown(chatClient, configuredModel, Duration.ZERO, ProviderFailureCooldown.disabled());
    }

    private SpecFidelityCritic criticWithCooldown(ChatClient chatClient, String configuredModel, Duration providerHardFailureCooldown,
            ProviderFailureCooldown providerFailureCooldown) {
        return new SpecFidelityCritic(chatClient, objectMapper, new PromptTemplates(), configuredModel, providerHardFailureCooldown, providerFailureCooldown, 128_000,
                (ChatOptions) null);
    }

    private SpecFidelityCritic criticReturning(ChatResponse response) {
        return criticScripted(response).critic();
    }

    @Test
    void contractReviewAsksForTheEvidenceBeforeTheVerdict() {
        var prompt = new PromptTemplates().render("/prompts/hyperion/critic/contract_review_system.st", Map.of());
        assertThat(prompt).containsSubsequence("\"contradictions\":", "\"reason\":", "\"contradicted\":");
    }

    @Test
    void independentReviewsOverlapAndAccountForBothResponses() {
        var started = new CountDownLatch(2);
        var calls = new AtomicInteger();
        var model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        when(model.call(any(Prompt.class))).thenAnswer(invocation -> {
            int id = calls.incrementAndGet();
            started.countDown();
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            var usage = new ProviderUsageUpdate.Call("model", "request-" + id, 100, 20, 0L, null);
            return new ChatResponse(jsonResponse("{\"findings\":[]}").getResults(), ProviderUsageTransport.restore(usage, null).getMetadata());
        });
        var usage = new WorkerUsageRecorder(1_000_000, 1, ignored -> {
        });
        var report = critique(new SpecFidelityCritic(ChatClient.create(model), objectMapper), "Return one.", "A clean problem statement.", List.of("test_x"), usage);
        assertThat(report.findings()).isEmpty();
        assertThat(usage.snapshot().providerRequestIds()).containsExactlyInAnyOrder("request-1", "request-2");
        assertThat(usage.snapshot().inputTokens()).isEqualTo(200);
    }

    @Test
    void aTightWorkerBudgetStopsBeforeTheSecondReview() {
        var model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        var call = new ProviderUsageUpdate.Call("model", "last", 100, 20, 0L, null);
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(jsonResponse("{\"findings\":[]}").getResults(), ProviderUsageTransport.restore(call, null).getMetadata()));
        var usage = new WorkerUsageRecorder(120, 1, ignored -> {
        });
        var report = new SpecFidelityCritic(ChatClient.create(model), objectMapper).critique("Return one.", "A clean problem statement.", List.of("test_x"),
                minimalArtifacts(List.of("test_x")), usage, usage::shouldStopAuthoring, null, null, null, null);
        verify(model).call(any(Prompt.class));
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).contains(Kind.QUALITY_REVIEW_UNAVAILABLE);
    }

    private record ScriptedCritic(SpecFidelityCritic critic, ChatModel model) {
    }

    private ScriptedCritic criticScripted(ChatResponse first, ChatResponse... rest) {
        List<ChatResponse> responses = new ArrayList<>();
        responses.add(first);
        responses.addAll(List.of(rest));
        return criticScripted(responses);
    }

    /** An empty response list leaves {@code call} unstubbed, for the cases that must fail closed before spending a provider call. */
    private ScriptedCritic criticScripted(List<ChatResponse> responses) {
        ChatModel chatModel = mock(ChatModel.class);
        if (!responses.isEmpty()) {
            AtomicInteger responseIndex = new AtomicInteger();
            when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
                Prompt prompt = invocation.getArgument(0);
                String input = prompt.getUserMessage().getText();
                if (input.startsWith("{\"brief\":")) {
                    // These existing specification fixtures use one whole-brief goal. Dedicated coverage tests supply atomic inventories.
                    BriefGoalRequestFixture request = FIXTURE_MAPPER.readValue(input, BriefGoalRequestFixture.class);
                    return exactRawResponse(FIXTURE_MAPPER.writeValueAsString(
                            new GoalInventoryFixture(List.of(new GoalQuoteFixture(request.brief(), BriefLearningGoals.ConstructorBaseline.UNSPECIFIED)), List.of())));
                }
                return responses.get(Math.min(responseIndex.getAndIncrement(), responses.size() - 1));
            });
        }
        // Spring AI 2.0 merges per-request options with the model defaults, so ChatClient reads getOptions() during the request.
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        return new ScriptedCritic(new SpecFidelityCritic(ChatClient.create(chatModel), objectMapper), chatModel);
    }

    @Test
    void conceptReviewSelectsAnExactGeneratorAuthoredCandidateWithoutWritingTheDesign() {
        Map<Integer, String> candidates = conceptCandidates("Strategies multiply a score by different constants.",
                "Strategies reconcile overlapping radio fragments using different conflict policies.", "Strategies return different fixed labels.");
        SpecFidelityCritic critic = criticScripted(
                rawResponse(
                        """
                                {"selectedCandidate":2,
                                 "selectionReason":"Candidate 2 is the simplest complete fit.",
                                 "evaluations":[
                                  {"candidate":1,"candidateEvidenceIds":["C1.2"],"briefCoverage":"The surface requirements are present.",
                                   "objectiveCounterfactual":"Only constants distinguish the interchangeable behavior.","difficultyFit":"Only scalar transcription remains after plumbing.",
                                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                                   "domainGrounding":"The score theme does not cause the formula.","feasibility":"The concept is feasible but too shallow.",
                                   "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true},
                                  {"candidate":2,"candidateEvidenceIds":["C2.2"],
                                   "briefCoverage":"The candidate teaches Strategy in Java with an unusual theme.","objectiveCounterfactual":"Interchangeable policies own meaningfully different conflict behavior.",
                                   "difficultyFit":"Ordered overlap reconciliation requires multi-step collection processing.",
                                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.","domainGrounding":"Conflicting fragments are inherent to damaged transmissions.",
                                   "feasibility":"The bounded reconstruction behavior is deterministic and proportionate.",
                                   "objectiveEssential":true,"briefCovered":true,"learningFitSufficient":true,"learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"prematureContractClosure":false,"difficultySufficient":true,"domainGrounded":true,"feasibleAndProportionate":true},
                                  {"candidate":3,"candidateEvidenceIds":["C3.2"],"briefCoverage":"The surface requirements are present.",
                                   "objectiveCounterfactual":"Fixed labels leave no meaningful strategy-owned behavior.","difficultyFit":"Routine return statements are below the requested level.",
                                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                                   "domainGrounding":"The labels have no stated domain constraint.","feasibility":"The concept is feasible but too shallow.",
                                   "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true}
                                 ]}
                                """),
                rawResponse("""
                        {"auditedCandidateEvidenceIds":["C2.2"],
                         "smallestEquivalentImplementation":"Students implement observable conflict-resolution policies behind one interchangeable strategy seam.",
                         "observablePartitionAudit":"Each policy produces a distinct reconstruction result for overlapping fragments through the shared public operation.",
                         "unsupportedChoices":[],"unobservableRequirements":[],"redundantDistinctions":[],
                         "admissible":true,"summary":"The selected qualitative concept remains open enough for specification and its distinctions are observable."}
                        """)).critic();
        SpecFidelityCritic.ConceptSelectionReview review = critic.reviewConceptCandidates("Create an intermediate unusual Strategy exercise.", candidates, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        assertThat(review.selectedCandidate()).isEqualTo(2);
        assertThat(review.findings()).isEmpty();
        assertThat(review.auditSummary()).contains("Selected candidate: 2", "Candidate 1", "Only scalar transcription remains after plumbing.", "Candidate 2",
                "The bounded reconstruction behavior is deterministic and proportionate.", "Candidate 3");
    }

    @ParameterizedTest
    @CsvSource({
            "Topic of the week: Java Streams API. Students practise pipelines over object collections.,Students must use a stream pipeline to filter records and answer collection questions.",
            "The learning objective is recursion over trees. Students practise base cases and decomposition.,Students must implement recursive traversal and aggregation of tree nodes.",
            "This week students practise Java switch expressions and case selection.,Students must use a switch expression to classify observations into distinct outcomes." })
    void groundedConceptSelectionDoesNotDependOnMandateKeywordsInTheBrief(String brief, String concept) {
        SpecFidelityCritic critic = criticReturning(rawResponse(groundedConceptSelectionResponse(false)));
        var review = critic.reviewConceptCandidates(brief, conceptCandidates(concept, concept + " Alternative domain.", concept + " Another domain."), null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        assertThat(review.selectedCandidate()).isEqualTo(1);
        assertThat(review.findings()).isEmpty();
    }

    @Test
    void groundedPrematureContractClosureStillRejectsAConcept() {
        SpecFidelityCritic critic = criticReturning(rawResponse(groundedConceptSelectionResponse(true)));
        var review = critic.reviewConceptCandidates("Practice collection processing.",
                conceptCandidates("The proposed technique replaces learner-owned reasoning with prescribed steps.",
                        "The alternate concept fixes every algorithmic step before specification.", "The third concept leaves only transcription after its choices."),
                null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.selectedCandidate()).isNull();
        assertThat(review.findings()).isNotEmpty();
    }

    private static String groundedConceptSelectionResponse(boolean premature) {
        String evaluation = """
                {"candidate":%d,"candidateEvidenceIds":["C%d.2"],
                 "briefCoverage":"The cited student work addresses the requested learning objective.",
                 "objectiveCounterfactual":"The cited technique carries the learner-owned transformation rather than supplied plumbing.",
                 "difficultyFit":"The student makes the relevant decisions at the requested level.",
                 "smallestStudentImplementation":"The learner implements the cited transformation of the domain objects.",
                 "reasoningAfterRoutineWork":"Selecting and combining the domain observations remains learner-owned.",
                 "domainGrounding":"The domain objects supply the observations needed for the transformation.",
                 "feasibility":"The bounded transformation fits the requested exercise effort.",
                 "objectiveEssential":true,"briefCovered":true,"learningFitSufficient":%s,
                 "learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"prematureContractClosure":%s,
                 "difficultySufficient":true,"domainGrounded":true,"feasibleAndProportionate":true}
                """;
        List<String> evaluations = new ArrayList<>();
        for (int candidate = 1; candidate <= 3; candidate++) {
            evaluations.add(evaluation.formatted(candidate, candidate, !premature, premature));
        }
        return "{\"selectedCandidate\":" + (premature ? "null" : "1")
                + ",\"selectionReason\":\"The grounded axis decisions determine whether the candidate fits.\",\"evaluations\":[" + String.join(",", evaluations) + "]}";
    }

    @Test
    void conceptReviewRejectsScalarReskinsAndRequestsPropertiesNotAReplacementDesign() {
        Map<Integer, String> candidates = conceptCandidates("Strategies multiply potion volume by different constants.",
                "Strategies multiply artifact size by different constants.", "Strategies multiply robot distance by different constants.");
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"selectedCandidate":null,
                         "selectionReason":"Every candidate is a shallow scalar reskin.",
                         "evaluations":[
                          {"candidate":1,"candidateEvidenceIds":["C1.2"],"briefCoverage":"The surface brief is covered.",
                           "objectiveCounterfactual":"All variants share one scalar formula.","difficultyFit":"Formula transcription is not intermediate.",
                                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                           "domainGrounding":"The nouns can be replaced without changing behavior.","feasibility":"The scope is feasible but shallow.",
                           "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true},
                          {"candidate":2,"candidateEvidenceIds":["C2.2"],"briefCoverage":"The surface brief is covered.",
                           "objectiveCounterfactual":"All variants share one scalar formula.","difficultyFit":"Formula transcription is not intermediate.",
                                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                           "domainGrounding":"The nouns can be replaced without changing behavior.","feasibility":"The scope is feasible but shallow.",
                           "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true},
                          {"candidate":3,"candidateEvidenceIds":["C3.2"],"briefCoverage":"The surface brief is covered.",
                           "objectiveCounterfactual":"All variants share one scalar formula.","difficultyFit":"Formula transcription is not intermediate.",
                                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                           "domainGrounding":"The nouns can be replaced without changing behavior.","feasibility":"The scope is feasible but shallow.",
                           "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true}
                         ]}
                        """));
        SpecFidelityCritic.ConceptSelectionReview review = critic.reviewConceptCandidates("Create an intermediate unusual Strategy exercise.", candidates, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.selectedCandidate()).isNull();
        assertThat(review.feedback()).contains("scalar formula", "not intermediate", "nouns can be replaced").doesNotContain("radio", "logistics", "compression", "use a");
        assertThat(review.decisionSummary()).contains("learner-owned learning fit", "requested difficulty", "domain grounding").doesNotContain("potion", "artifact", "robot");
    }

    @Test
    void aCompletedConceptRejectionNamesTheCandidateItRejectedLeastWithoutAdmittingIt() {
        Map<Integer, String> candidates = conceptCandidates("Strategies multiply potion volume by different constants.",
                "Strategies reconcile overlapping fragments with different conflict policies.", "Strategies label readings from fixed thresholds.");
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"selectedCandidate":null,
                         "selectionReason":"No candidate clears every required axis, though they are not equally far off.",
                         "evaluations":[
                          {"candidate":1,"candidateEvidenceIds":["C1.2"],"briefCoverage":"The surface brief is covered.",
                           "objectiveCounterfactual":"All variants share one scalar formula.","difficultyFit":"Formula transcription is not intermediate.",
                           "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                           "domainGrounding":"The nouns can be replaced without changing behavior.","feasibility":"The scope is feasible but shallow.",
                           "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true},
                          {"candidate":2,"candidateEvidenceIds":["C2.2"],"briefCoverage":"The surface brief is covered.",
                           "objectiveCounterfactual":"Interchangeable policies own meaningfully different conflict behavior.","difficultyFit":"Only one reconciliation step remains after plumbing.",
                           "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                           "domainGrounding":"Conflicting fragments are inherent to damaged transmissions.","feasibility":"The bounded reconstruction is deterministic and proportionate.",
                           "objectiveEssential":true,"briefCovered":true,"learningFitSufficient":true,"learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":true,"feasibleAndProportionate":true},
                          {"candidate":3,"candidateEvidenceIds":["C3.2"],"briefCoverage":"The surface brief is covered.",
                           "objectiveCounterfactual":"Fixed labels leave no meaningful strategy-owned behavior.","difficultyFit":"Routine return statements are below the requested level.",
                           "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                           "domainGrounding":"The labels have no stated domain constraint.","feasibility":"The concept is feasible but shallow.",
                           "objectiveEssential":true,"briefCovered":true,"learningFitSufficient":true,"learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true}
                         ]}
                        """));

        SpecFidelityCritic.ConceptSelectionReview review = critic.reviewConceptCandidates("Create an intermediate unusual Strategy exercise.", candidates, null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.selectedCandidate()).isNull();
        // Candidate 2 fails one required axis, candidate 3 fails two, candidate 1 fails six; fewest failures wins.
        assertThat(review.fallback()).isEqualTo(new SpecFidelityCritic.ConceptFallback(2, 0, 1));
        assertThat(review.findings()).hasSize(3);
    }

    @Test
    void anEquallyRejectedConceptTieIsBrokenByTheLowerCandidateNumberSoTheChoiceIsReproducible() {
        Map<Integer, String> candidates = conceptCandidates("Strategies reconcile fragments by recency.", "Strategies reconcile fragments by majority vote.",
                "Strategies label readings from fixed thresholds.");
        String equallyRejected = """
                  {"candidate":%d,"candidateEvidenceIds":["C%d.2"],"briefCoverage":"The surface brief is covered.",
                   "objectiveCounterfactual":"Interchangeable policies own meaningfully different behavior.","difficultyFit":"Only one reconciliation step remains after plumbing.",
                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                   "domainGrounding":"Conflicting fragments are inherent to damaged transmissions.","feasibility":"The bounded reconstruction is deterministic and proportionate.",
                   "objectiveEssential":true,"briefCovered":true,"learningFitSufficient":true,"learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":true,"feasibleAndProportionate":true}\
                """;
        SpecFidelityCritic critic = criticReturning(rawResponse("{\"selectedCandidate\":null,\"selectionReason\":\"Two candidates are equally close and one is worse.\","
                + "\"evaluations\":[" + equallyRejected.formatted(1, 1) + "," + equallyRejected.formatted(2, 2) + ","
                + """
                          {"candidate":3,"candidateEvidenceIds":["C3.2"],"briefCoverage":"The surface brief is covered.",
                           "objectiveCounterfactual":"Fixed labels leave no meaningful strategy-owned behavior.","difficultyFit":"Routine return statements are below the requested level.",
                           "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                           "domainGrounding":"The labels have no stated domain constraint.","feasibility":"The concept is feasible but shallow.",
                           "objectiveEssential":true,"briefCovered":true,"learningFitSufficient":true,"learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true}]}
                        """));

        SpecFidelityCritic.ConceptSelectionReview review = critic.reviewConceptCandidates("Create an intermediate unusual Strategy exercise.", candidates, null, () -> false);

        assertThat(review.fallback()).isEqualTo(new SpecFidelityCritic.ConceptFallback(1, 0, 1));
    }

    @Test
    void aFailedObjectiveAxisOutranksMoreFailedSecondaryAxesWhenChoosingTheFallback() {
        Map<Integer, String> candidates = conceptCandidates("Strategies multiply potion volume by different constants.",
                "Strategies reconcile overlapping fragments with different conflict policies.", "Strategies label readings from fixed thresholds.");
        String evaluation = """
                  {"candidate":%d,"candidateEvidenceIds":["C%d.2"],"briefCoverage":"The surface brief is covered.",
                   "objectiveCounterfactual":"The cited policies own the stated behavior.","difficultyFit":"The cited reasoning matches the requested level.",
                   "smallestStudentImplementation":"Students implement the cited central behavior.","reasoningAfterRoutineWork":"The cited non-routine reasoning remains after plumbing.",
                   "domainGrounding":"The cited domain constrains the behavior.","feasibility":"The bounded scope is deterministic and proportionate.",
                   "objectiveEssential":%b,"briefCovered":true,"learningFitSufficient":%b,"learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"prematureContractClosure":false,"difficultySufficient":%b,"domainGrounded":%b,"feasibleAndProportionate":%b}\
                """;
        // Candidate 1 fails the objective, and with it learning fit: two axes. Candidate 2 keeps the objective but fails three secondary axes. Candidate 3 fails all five.
        SpecFidelityCritic critic = criticReturning(rawResponse("{\"selectedCandidate\":null,\"selectionReason\":\"No candidate clears every required axis.\",\"evaluations\":["
                + evaluation.formatted(1, 1, false, false, true, true, true) + "," + evaluation.formatted(2, 2, true, true, false, false, false) + ","
                + evaluation.formatted(3, 3, false, false, false, false, false) + "]}"));

        SpecFidelityCritic.ConceptSelectionReview review = critic.reviewConceptCandidates("Create an intermediate unusual Strategy exercise.", candidates, null, () -> false);

        assertThat(review.accepted()).isFalse();
        assertThat(review.fallback()).isEqualTo(new SpecFidelityCritic.ConceptFallback(2, 0, 3));
    }

    @Test
    void conceptReviewCannotSelectPrescribedLeafFormulasWithSuppliedCollaboration() {
        ScriptedCritic scripted = criticScripted(rawResponse("""
                {"selectedCandidate":null,"selectionReason":"No candidate leaves a sufficient learner-owned objective path.","evaluations":[
                 {"candidate":1,"candidateEvidenceIds":["C1.2"],"briefCoverage":"The explicit brief is covered.",
                  "objectiveCounterfactual":"Removing Strategy leaves the same two prescribed calculations in one supplied client.",
                  "difficultyFit":"Only prescribed scalar calculations remain after contract closure.",
                  "smallestStudentImplementation":"Students transcribe two calculation methods.","reasoningAfterRoutineWork":"No objective-level reasoning remains.",
                  "domainGrounding":"The names are themed but the calculations have no stated domain cause.","feasibility":"The task is bounded but too shallow.",
                  "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,
                  "objectiveObservable":false,"prematureContractClosure":true,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true},
                 {"candidate":2,"candidateEvidenceIds":["C2.2"],"briefCoverage":"The explicit brief is covered.",
                  "objectiveCounterfactual":"The unrelated graph algorithm dominates the pattern.","difficultyFit":"The graph work is disproportionate.",
                  "smallestStudentImplementation":"Students implement graph search.","reasoningAfterRoutineWork":"Graph search remains but is unrelated.",
                  "domainGrounding":"The theme fits route planning.","feasibility":"The task is too large.",
                  "objectiveEssential":false,"briefCovered":true,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,
                  "objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":true,"feasibleAndProportionate":false},
                 {"candidate":3,"candidateEvidenceIds":["C3.2"],"briefCoverage":"The requested unusual theme is absent.",
                  "objectiveCounterfactual":"A direct conditional is equivalent.","difficultyFit":"Only a trivial conditional remains.",
                  "smallestStudentImplementation":"Students implement one conditional.","reasoningAfterRoutineWork":"No intermediate reasoning remains.",
                  "domainGrounding":"The theme is a common teaching example.","feasibility":"The task is bounded but too shallow.",
                  "objectiveEssential":false,"briefCovered":false,"learningFitSufficient":false,"learnerOwnsObjectiveMechanism":false,
                  "objectiveObservable":false,"prematureContractClosure":false,"difficultySufficient":false,"domainGrounded":false,"feasibleAndProportionate":true}
                ]}
                """));
        SpecFidelityCritic critic = scripted.critic();

        SpecFidelityCritic.ConceptSelectionReview review = critic.reviewConceptCandidates("Create an intermediate Strategy exercise.",
                conceptCandidates("Supplied context; learners transcribe two formulas.", "Students implement Dijkstra.", "Use payment strategies."), null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.findings().getFirst()).contains("learner ownership", "assessment path", "prematurely fixes contract details");
    }

    @Test
    void conceptReviewCorrectionCallNamesTheServerValidationFailureItMustFix() {
        // The concept prompt's audited clauses are pinned against the rendered template in CriticPromptContractTest; the sentinel here only proves this pass renders that template.
        ScriptedCritic scripted = criticScripted(rawResponse("not json"));

        scripted.critic().reviewConceptCandidates("Create an intermediate Strategy exercise.",
                conceptCandidates("Candidate one behavior.", "Candidate two behavior.", "Candidate three behavior."), null, () -> false);

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues().get(1).getInstructions().get(1).getText()).contains("SERVER VALIDATION FAILURE TO CORRECT",
                "not valid JSON in the required object shape");
        assertThat(prompts.getValue().getInstructions().getFirst().getText()).contains("Evaluate EACH candidate independently");
    }

    private static Map<Integer, String> conceptCandidates(String first, String second, String third) {
        return Map.of(1, """
                ## Candidate 1
                """ + first, 2, """
                ## Candidate 2
                """ + second, 3, """
                ## Candidate 3
                """ + third);
    }

    @Test
    void specificationReview_acceptsGroundedLearningFitAndEmptyDefectVerdict() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],
                         "specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"The state-preserving reroute remains after routine strategy delegation and makes the logistics domain affect the behavior.","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate exercise about strategies in an unusual logistics theme.", """
                # Exercise
                ## Rules
                - R1: rerouting transfers the undelivered cargo without losing already delivered parcels.\
                """, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        assertThat(review.findings()).isEmpty();
    }

    @Test
    void specificationReviewCannotApproveANormativeTechniqueThatTheAllowedAssessmentCannotObserve() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],
                         "specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement branching over explicit boundaries.",
                         "remainingStudentReasoning":"Students translate the exhaustive boundary partition into control flow.","domainGrounding":"The classification domain makes each branch observable.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"boundaryChecks":[],"priorFindingChecks":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));

        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an introductory branching exercise.", """
                ## Rules
                R1: Return "Cold" for values below zero.
                R2: The method must be implemented as an if-else-if chain.

                ## Design
                TemperatureClassifier | student implements classify | stubbed

                ## Testing Strategy
                S1 | TemperatureClassifier | classification result | 1 | no
                """, null, () -> false);

        assertThat(review.accepted()).isFalse();
        assertThat(review.findings()).singleElement().asString().contains("Ungradeable normative technique rule", "if-else", "externally observable correctness");
    }

    @Test
    void specificationReviewDoesNotDemandRemovalOfADisclosedPedagogicalObjective() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],
                         "specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through observable classifications.",
                         "remainingStudentReasoning":"Students derive the classification boundaries.","domainGrounding":"The temperature domain makes the results meaningful.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));

        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an introductory branching exercise.", """
                # Exercise
                ## Rules
                R1: Return "Cold" for values below zero.

                ## Decision Ledger
                | Decision | Provenance | Why necessary | Observable |
                |---|---|---|---|
                | Require use of `if‑else` | PEDAGOGICAL_OBJECTIVE | Practice branching | Not observable through the public API |
                """, null, () -> false);

        assertThat(review.accepted()).isTrue();
        assertThat(review.findings()).isEmpty();
    }

    @Test
    void specificationReviewRejectsRelocatingARequiredOperationBoundary() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],
                         "specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the public operation and its boundary behavior.",
                         "remainingStudentReasoning":"Students must preserve the operation boundary while implementing the behavior.","domainGrounding":"The boundary is explicitly required by the domain brief.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],
                         "boundaryChecks":[{"briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"publicSetup":"Attempt to construct an empty queue and then invoke call().","observedOperation":"call()","reachable":false,"timingPreserved":false,"reason":"The specification moves the required call-time outcome to construction."}],
                         "exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));

        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Calling run with an empty queue is rejected.", "R1: the constructor rejects an empty queue.",
                null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.findings()).singleElement().asString().contains("Boundary reachability conflict", "call()", "moves the required call-time outcome");
    }

    @Test
    void specificationReviewCorrectsAMissingBoundaryInventory() {
        String verdict = """
                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],
                 "specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the requested public operation.",
                 "remainingStudentReasoning":"Students implement the operation and its observable behavior.","domainGrounding":"The brief directly motivates the operation.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                """;
        ScriptedCritic scripted = criticScripted(exactRawResponse(verdict), rawResponse(verdict));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Process one value.", "R1: process returns that value.", null, () -> false);

        assertThat(review.complete()).isTrue();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().getLast().getInstructions().get(1).getText()).contains("One or more mandatory finding arrays were missing");
    }

    @Test
    void specificationReview_rejectsDefectFreeVerdictWithMiscitedEvidenceId() {
        ScriptedCritic scripted = criticScripted(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],
                         "specEvidenceIds":["E1"],"objectiveEvidenceIds":["E999"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"The state-preserving reroute remains after routine strategy delegation and makes the logistics domain affect the behavior.","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate exercise about strategies in an unusual logistics theme.", """
                # Exercise
                ## Rules
                - R1: rerouting transfers the undelivered cargo without losing already delivered parcels.\
                """, null, () -> false);
        assertThat(review.complete()).isFalse();
        assertThat(review.accepted()).isFalse();
        assertThat(review.auditSummary()).contains("objectiveEvidenceIds", "known, substantive E evidence");
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewRejectsAbandoningTheReviewedConceptWithoutReopeningSelection() {
        String concept = "Restore ordered messages from overlapping radio fragments using conflict policies.";
        String specification = "R1: each policy returns a fixed score.";
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"The specification claims a policy collaboration.","domainGrounding":"The brief leaves the exact domain open.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1"],
                          "specEvidenceIds":["E1"],"disposition":"SPEC_REPAIR",
                          "reason":"The specification replaced fragment reconciliation with unrelated fixed scores."},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate Strategy exercise.", concept, specification, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.conceptualReworkRequired()).isFalse();
        assertThat(review.feedback()).contains("Concept continuity", "fragment reconciliation", "do not reopen theme selection");
    }

    @Test
    void specificationReviewRepairsAShallowSpecificationWithoutDiscardingAViableConcept() {
        String concept = "Students reconcile overlapping fragments through interchangeable conflict policies.";
        String specification = "R1: each policy returns a prescribed fixed score.";
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"Only fixed-score transcription remains after routine Strategy wiring.",
                         "domainGrounding":"The specification does not connect scores to fragment conflicts.","learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"difficultySufficient":false,"domainGrounded":true,"sufficient":false,"direction":"TOO_SHALLOW"},
                         "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1"],
                          "specEvidenceIds":["E1"],"disposition":"SPEC_REPAIR",
                          "reason":"The specification reduces the viable selected policy interaction to fixed scores."},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate Strategy exercise.", concept, specification, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.conceptualReworkRequired()).isFalse();
        assertThat(review.feedback()).contains("Only fixed-score transcription remains");
    }

    @Test
    void specificationReviewReopensSelectionOnlyWhenTheReviewedConceptItselfIsNotViable() {
        String concept = "Students return a different fixed label from each interchangeable policy.";
        String specification = "R1: each policy returns its prescribed fixed label.";
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"Only fixed-label transcription remains after routine Strategy wiring.",
                         "domainGrounding":"The labels are not caused by a domain interaction.","learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"difficultySufficient":false,"domainGrounded":true,"sufficient":false,"direction":"TOO_SHALLOW"},
                         "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1"],
                          "specEvidenceIds":["E1"],"disposition":"CONCEPT_RESELECTION",
                          "reason":"The central interaction is routine transcription and cannot meet the requested intermediate level without replacement."},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate Strategy exercise.", concept, specification, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.conceptualReworkRequired()).isTrue();
        assertThat(review.feedback()).contains("Concept viability", "cannot meet the requested intermediate level");
    }

    @Test
    void specificationReviewBoundsMoreThanFourGroundedFindingsWithoutDiscardingTheReview() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.","remainingStudentReasoning":"The counter work is meaningful.","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[
                           {"briefEvidenceIds":["B1"],"reason":"one"},
                           {"briefEvidenceIds":["B1"],"reason":"two"}],
                         "conflicts":[],"internalConflicts":[],"exampleChecks":[],
                         "ambiguities":[],"unsupportedConstraints":[
                           {"specEvidenceIds":["E1"],"reason":"three"},
                           {"specEvidenceIds":["E1"],"reason":"four"},
                           {"specEvidenceIds":["E1"],"reason":"five"}]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create a counter.", "# Counter", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.findings()).hasSize(4);
    }

    @Test
    void specificationReviewIgnoresUnsolicitedConceptAlignmentWhenNoConceptWasSupplied() {
        ScriptedCritic scripted = criticScripted(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the requested observable behavior.",
                         "remainingStudentReasoning":"Students must choose and implement the boundary behavior.","domainGrounding":"The behavior is grounded in the requested domain.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":null,"specEvidenceIds":["E1"],"disposition":"ALIGNED","reason":"Unsolicited but irrelevant."},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[],"boundaryChecks":[]}
                        """));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Create a boundary exercise.", "Students implement the boundary behavior.", null,
                () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewCorrectionCanSupplyAMissingConceptAlignmentWithoutDiscardingPreservedJudgments() {
        ScriptedCritic scripted = criticScripted(
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"Students reconcile fragments through interchangeable policies.",
                                 "domainGrounding":"Radio fragments naturally require conflict policies.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                                """),
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"Students reconcile fragments through interchangeable policies.",
                                 "domainGrounding":"Radio fragments naturally require conflict policies.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1"],
                                  "specEvidenceIds":["E1"],"disposition":"ALIGNED",
                                  "reason":"The specification preserves the viable fragment-reconciliation interaction through policies."},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate Strategy exercise.",
                "Restore ordered messages from overlapping radio fragments using conflict policies.", "The exercise reconciles overlapping fragments.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat((prompts.getAllValues().getLast().getInstructions().get(1)).getText()).contains("SERVER VALIDATION FAILURE TO CORRECT", "conceptAlignment validation failed",
                "mandatory conceptAlignment object is missing");
    }

    @Test
    void specificationReviewCorrectionExplainsThatAConceptHeadingIsNotEvidence() {
        ScriptedCritic scripted = criticScripted(
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the comparison.",
                                 "remainingStudentReasoning":"Students place the exact boundary comparison.","domainGrounding":"The domain makes the boundary meaningful.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1"],"specEvidenceIds":["E1"],"disposition":"ALIGNED","reason":"The boundary behavior is preserved."},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                                """),
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the comparison.",
                                 "remainingStudentReasoning":"Students place the exact boundary comparison.","domainGrounding":"The domain makes the boundary meaningful.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C2"],"specEvidenceIds":["E1"],"disposition":"ALIGNED","reason":"The boundary behavior is preserved."},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                                """));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Create a boundary exercise.", """
                ## Candidate 1
                Students implement the exact boundary comparison.
                """, "Students implement the exact boundary comparison.", null, () -> false);

        assertThat(review.complete()).isTrue();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().getLast().getInstructions().get(1).getText()).contains("candidate heading alone is not evidence");
    }

    @Test
    void specificationReviewAcceptsAllKnownEvidenceIdsInsteadOfTreatingCitationCountAsCorrectness() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1","E2","E3","E4","E5","E6"],"objectiveEvidenceIds":["E1","E2","E3","E4","E5","E6"],"studentOwnershipEvidenceIds":["E1","E2","E3","E4","E5","E6"],"assessmentEvidenceIds":["E1","E2","E3","E4","E5","E6"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"Only prescribed scalar adjustments remain after routine Strategy mechanics.",
                         "domainGrounding":"The themed constants do not create distinct domain policies.","learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"difficultySufficient":false,"domainGrounded":true,"sufficient":false,"direction":"TOO_SHALLOW"},
                         "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1","C2","C3","C4"],
                          "specEvidenceIds":["E1","E2","E3","E4"],"disposition":"SPEC_REPAIR",
                          "reason":"The viable concept was collapsed to interchangeable constants."},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate Strategy exercise.", """
                Candidate situation.
                Candidate constraint.
                Candidate behavior.
                Candidate interaction.\
                """, """
                Rule one.
                Rule two.
                Rule three.
                Design one.
                Design two.
                Testing seam.\
                """, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.feedback()).contains("Learning fit", "Concept continuity");
    }

    @Test
    void specificationReviewPromptNumbersBriefAndSpecificationEvidenceSeparately() {
        // Verify that evidence numbering reaches the reviewer alongside the learner-path assessment criteria.
        ScriptedCritic scripted = criticScripted(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"the cited ownership preserves the requested design work","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        scripted.critic().reviewSpecification("Students create the strategy interface.", "The design table marks it student-creates.", null, () -> false);
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompt.capture());
        assertThat((prompt.getValue().getInstructions().get(1)).getText()).contains("INSTRUCTOR BRIEF EVIDENCE", "[B1] Students create the strategy interface.",
                "CANDIDATE SPECIFICATION EVIDENCE", "[E1] The design table marks it student-creates.").doesNotContain("FINAL REPRESENTATION-DOMAIN CHECK");
        assertThat((prompt.getValue().getInstructions().getFirst()).getText()).contains("LEARNER PATH", "CONTRACT SOUNDNESS");
    }

    @Test
    void specificationReReviewCarriesPriorFindingsAndRequiresFreshAdjudication() {
        ScriptedCritic scripted = criticScripted(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the boundary comparison.",
                         "remainingStudentReasoning":"Students reason about equality.","domainGrounding":"The domain requires a boundary.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "priorFindingChecks":[{"findingId":"F1","disposition":"RESOLVED","specEvidenceIds":["E1"],"reason":"The current rule now assigns equality to exactly one region."}],
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview previous = new SpecFidelityCritic.SpecificationReview(true, false, false,
                List.of("Internal conflict — lower == upper satisfies both R2 and R4."), "prior audit", "SUFFICIENT");

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Classify numeric readings.", null, "R2 and R4 now claim to be mutually exclusive.",
                previous, null, () -> false);

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().get(1).getText()).contains("PREVIOUS SPECIFICATION REVIEW HYPOTHESES THAT CAUSED THIS REVISION",
                "[F1] Internal conflict — lower == upper satisfies both R2 and R4", "Adjudicate every F ID", "merely asserts the conflict is resolved is not evidence");
        assertThat(review.accepted()).isTrue();
        assertThat(review.auditSummary()).contains("Prior finding adjudications", "F1 RESOLVED", "current rule now assigns equality to exactly one region");
    }

    @Test
    void specificationReReviewCannotSilentlyForgetAPriorFinding() {
        String cleanVerdictWithoutAdjudication = """
                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the boundary comparison.",
                 "remainingStudentReasoning":"Students reason about equality.","domainGrounding":"The domain requires a boundary.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                """;
        String correctedVerdict = """
                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the boundary comparison.",
                 "remainingStudentReasoning":"Students reason about equality.","domainGrounding":"The domain requires a boundary.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                 "priorFindingChecks":[{"findingId":"F1","disposition":"STILL_PRESENT","specEvidenceIds":["E1"],"reason":"Equality still satisfies both rules."}],
                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                """;
        ScriptedCritic scripted = criticScripted(rawResponse(cleanVerdictWithoutAdjudication), rawResponse(correctedVerdict));
        String priorFinding = "Internal conflict — lower == upper satisfies both R2 and R4.";
        SpecFidelityCritic.SpecificationReview previous = new SpecFidelityCritic.SpecificationReview(true, List.of(priorFinding));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Classify numeric readings.", null, "R2 and R4 still both include equality.",
                previous, null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.findings()).singleElement().asString()
                .contains("Persistent specification defect [F1]", "R2 and R4 still both include equality", "Equality still satisfies both rules")
                .doesNotContain("lower == upper satisfies both R2 and R4");
        assertThat(review.auditSummary()).contains("F1 STILL_PRESENT", "lower == upper satisfies both R2 and R4", "R2 and R4 still both include equality");
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().getLast().getInstructions().get(1).getText()).contains("priorFindingChecks validation failed", "mandatory when F findings were supplied");
    }

    @Test
    void specificationReReviewReopensARiskThatAnIntermediateRevisionResolved() {
        ScriptedCritic scripted = criticScripted(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement nearest selection.",
                         "remainingStudentReasoning":"Students reason about numeric distance.","domainGrounding":"Floors are integer positions.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "priorFindingChecks":[{"findingId":"F1","disposition":"STILL_PRESENT","specEvidenceIds":["E1"],"reason":"The current int contract again admits extrema whose subtraction overflows before absolute value."}],
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        String overflowRisk = "Ambiguous contract — full int floors can overflow distance subtraction.";
        SpecFidelityCritic.SpecificationReview intermediateAccepted = new SpecFidelityCritic.SpecificationReview(true, false, false, List.of(), "resolved by a range", "SUFFICIENT",
                List.of(overflowRisk));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Choose the mathematically nearest elevator.", null,
                "R1 accepts every int floor and minimizes absolute distance.", intermediateAccepted, null, () -> false);

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().get(1).getText()).contains("SPECIFICATION RISK HISTORY", "[F1] " + overflowRisk);
        assertThat(review.findings()).singleElement().asString().contains("Persistent specification defect [F1]", "subtraction overflows");
        assertThat(review.riskHistory()).contains(overflowRisk);
    }

    @Test
    void specificationReview_returnsGroundedFindingsAsActionableFeedback() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E2"],"objectiveEvidenceIds":["E2"],"studentOwnershipEvidenceIds":["E2"],"assessmentEvidenceIds":["E2"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"the candidate does not preserve the requested interface work","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"difficultySufficient":false,"domainGrounded":true,"sufficient":false,"direction":"TOO_SHALLOW"},
                         "omissions":[{"briefEvidenceIds":["B1"],"reason":"the interface is supplied"}],
                         "conflicts":[],"internalConflicts":[],"exampleChecks":[],
                         "ambiguities":[],"unsupportedConstraints":[{"specEvidenceIds":["E2"],"reason":"the brief does not request a message"}]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Have students create the strategy interface.", """
                # Exercise
                The context must throw an exact message.\
                """, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.feedback()).contains("students create the strategy interface", "throw an exact message", "choose the content yourself",
                "remove or relax only the cited unsupported obligation").doesNotContain("mark it student-owned", "remove the exact message");
    }

    @Test
    void specificationReview_rejectsAnIncorrectWorkedExampleBeforeTheContractFreezes() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E5"],"objectiveEvidenceIds":["E5"],"studentOwnershipEvidenceIds":["E5"],"assessmentEvidenceIds":["E5"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"the arithmetic rule is the requested learning work","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"ambiguities":[],"unsupportedConstraints":[],
                         "exampleChecks":[
                           {"exampleEvidenceId":"E5","replayedOutcome":"4","consistent":false,"reason":"the arithmetic evaluates to four"},
                           {"exampleEvidenceId":"E6","replayedOutcome":"6","consistent":true,"reason":"the arithmetic evaluates to six"}]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an arithmetic exercise.", """
                # Arithmetic
                ## Worked Examples
                | Rules | Input | Expected |
                |---|---|---|
                | R1 | 2 + 2 | 5 |
                | R1 | 3 + 3 | 6 |
                """, null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.coherentRewriteRequired()).isFalse();
        assertThat(review.feedback()).contains("2 + 2", "replay gives \"4\"", "evaluates to four", "correct the erroneous outcome").doesNotContain("replace 5 with 4");
    }

    @Test
    void specificationReview_rejectsMutuallyIncompatibleRulesBeforeTheContractFreezes() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"the switch policy is the relevant collaboration","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[],
                         "internalConflicts":[{"firstSpecEvidenceIds":["E1"],
                         "secondSpecEvidenceIds":["E1"],"reason":"both cannot hold for the same switch"}]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Teach the strategy pattern.",
                "Switching strategy preserves accumulated energy. Switching strategy resets accumulated energy.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.feedback()).contains("preserves accumulated energy", "resets accumulated energy", "choose one coherent interpretation grounded in the brief")
                .doesNotContain("choose and state one switch policy");
    }

    @Test
    void rejectedSpecificationReviewPreservesAGroundedBlockingFindingForTheAuthor() {
        ChatResponse groundedFinding = rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The context invokes the selected strategy.",
                         "remainingStudentReasoning":"Students implement the requested policy.","domainGrounding":"No qualitative theme was requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[{"briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"reason":"The brief requires preserving state but the specification resets it."}],
                         "internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """);
        ScriptedCritic scripted = criticScripted(groundedFinding);
        SpecFidelityCritic critic = scripted.critic();

        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Preserve accumulated state when strategies change.",
                "Switching strategies resets accumulated state.", null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.feedback()).contains("preserving state", "resets");
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewCorrectionNamesFieldSpecificEvidenceCandidates() {
        ScriptedCritic scripted = criticScripted(rawResponse("not json"), rawResponse("still not json"));

        scripted.critic().reviewSpecification("Create an intermediate Strategy exercise.", """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `FireStrategy` | learner-owned policy | student-creates |
                ## Testing Strategy
                | ID | Owner type | Observable responsibility | Weight | After-due-date |
                |---|---|---|---|---|
                | S1 | FireStrategy | dispatches through the strategy | 3 | no |
                """, null, () -> false);

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().getLast().getInstructions().get(1).getText()).contains("FIELD-SPECIFIC SPEC EVIDENCE GUIDE",
                "studentOwnershipEvidenceIds: Design-section candidates [E4]", "assessmentEvidenceIds: Testing Strategy-section candidates [E8]",
                "Authored S labels inside a Testing Strategy row are content");
    }

    @Test
    void specificationReviewDerivesLearningFitFromOwnershipAndObservabilitySubchecks() {
        String contradictory = """
                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E4"],"objectiveEvidenceIds":["E4","E8"],
                 "studentOwnershipEvidenceIds":["E4"],"assessmentEvidenceIds":["E8"],
                 "objectiveMechanism":"Students implement leaf policies while the supplied context performs the collaboration.",
                 "remainingStudentReasoning":"Students transcribe two fixed calculations.","domainGrounding":"The themed calculations use domain vocabulary.",
                 "learnerOwnsObjectiveMechanism":true,"objectiveObservable":false,"difficultySufficient":false,"domainGrounded":true,
                 "sufficient":true,"direction":"SUFFICIENT"},
                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                """;
        String corrected = contradictory.replace("\"sufficient\":true,\"direction\":\"SUFFICIENT\"", "\"sufficient\":false,\"direction\":\"TOO_SHALLOW\"");
        ScriptedCritic scripted = criticScripted(rawResponse(contradictory), rawResponse(corrected));
        SpecFidelityCritic critic = scripted.critic();

        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate Strategy exercise.", """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `FireStrategy` | prescribed calculation | student-creates |
                ## Testing Strategy
                | ID | Owner type | Observable responsibility | Weight | Hidden after-due-date |
                |---|---|---|---|---|
                | S1 | FireStrategy | calculation only | 3 | no |
                """, null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.learningFitDirection()).isEqualTo("TOO_SHALLOW");
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void specificationReview_rejectsUndefinedProgressBeforeTheContractFreezes() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"students implement the repeated selection policy","domainGrounding":"The robot theme motivates choosing affordable moves.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"unsupportedConstraints":[],
                         "ambiguities":[{"specEvidenceIds":["E1"],"reason":"zero-cost moves permit another iteration without consuming energy, so progress and termination are undefined"}]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Teach the strategy pattern.",
                "R1: repeatedly choose any affordable move until no energy remains.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.feedback()).contains("Ambiguous contract", "progress and termination are undefined", "finite, and testable behavior");
    }

    @Test
    void specificationReview_rejectsPositiveLearningFitWithoutItsMandatoryDirection() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"Students resolve the requested state transition.",
                         "domainGrounding":"No qualitative theme was requested.","sufficient":true},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        assertThat(critic.reviewSpecification("Create a state transition exercise.", "R1: resolve the state transition.", null, () -> false).complete()).isFalse();
    }

    @Test
    void specificationReview_requiresTheRequestedObjectiveMechanismProse() {
        // Evidence-ID citation is advisory, but the learningFit's own prose is mandatory.
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],
                         "remainingStudentReasoning":"Students implement three policy algorithms.","domainGrounding":"The policies follow the domain.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Teach the Strategy pattern.", "R1: each policy implements a calculation.", null, () -> false);
        assertThat(review.complete()).isFalse();
        assertThat(review.auditSummary()).contains("learningFit validation failed", "objectiveMechanism is mandatory");
    }

    @Test
    void specificationReviewDoesNotAcceptAGenericReasonWithoutBothRequiredAnalyses() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "reason":"The theme and strategy types satisfy the brief.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        assertThat(critic.reviewSpecification("Create an intermediate strategy exercise.", "R1: compute a themed value.", null, () -> false).complete()).isFalse();
    }

    @Test
    void specificationReview_rejectsPositiveLearningVerdictWithoutGroundedEvidenceIds() {
        // Booleans and plausible prose are self-reports, so a positive verdict must cite evidence from this prompt before it can freeze the SPEC.
        ScriptedCritic scripted = criticScripted(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E99"],"objectiveEvidenceIds":["E99"],"studentOwnershipEvidenceIds":["E99"],"assessmentEvidenceIds":["E99"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"the invented rule supplies depth","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate exercise.", "R1: meaningful domain interaction", null, () -> false);
        assertThat(review.complete()).isFalse();
        assertThat(review.accepted()).isFalse();
        assertThat(review.auditSummary()).contains("known, substantive E evidence");
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewCorrectsAnUnknownFindingEvidenceIdInsteadOfAuthorizingIt() {
        ScriptedCritic scripted = criticScripted(
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"Students must reason about a limiting ingredient after routine delegation is removed.",
                                 "domainGrounding":"A potion is constrained by its weakest ingredient, which motivates the rule.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "omissions":[],"conflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[],"boundaryChecks":[],
                                 "internalConflicts":[{"firstSpecEvidenceIds":["E1"],"secondSpecEvidenceIds":["E99"],"reason":"The claims conflict."}]}
                                """),
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"Students must reason about a limiting ingredient after routine delegation is removed.",
                                 "domainGrounding":"A potion is constrained by its weakest ingredient, which motivates the rule.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[],"boundaryChecks":[]}
                                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate strategy exercise with a potion theme.",
                "R1: weak ingredients limit potency. R2: every ingredient contributes equally.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        assertThat(review.feedback()).doesNotContain("The claims conflict");
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewUsesTheCompleteFreshRetryVerdict() {
        // The first verdict's learningFit omits the mandatory direction, so it is incomplete and costs the one correction call.
        ScriptedCritic scripted = criticScripted(
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"The specification claims a policy collaboration.","domainGrounding":"No qualitative theme was requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true},
                                 "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1"],"specEvidenceIds":["E1"],
                                  "disposition":"CONCEPT_RESELECTION",
                                  "reason":"The selected interaction cannot meet the requested level without replacement."},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                                """),
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"The specification claims a policy collaboration.","domainGrounding":"No qualitative theme was requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "conceptAlignment":{"briefEvidenceIds":["B1"],"conceptEvidenceIds":["C1"],"specEvidenceIds":["E1"],
                                  "disposition":"ALIGNED",
                                  "reason":"The specification now preserves the viable selected interaction."},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate strategy exercise.",
                "Restore ordered messages from overlapping fragments.", "R1: each policy returns a fixed score.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        assertThat(review.conceptualReworkRequired()).isFalse();
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewDoesNotCarryAnUngroundedFirstFindingIntoTheFreshRetry() {
        // The first verdict's learningFit omits the mandatory direction, and its alleged conflict cites an unknown E ID that the server cannot independently ground.
        ScriptedCritic scripted = criticScripted(
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"Students choose a meaningful strategy interaction.","domainGrounding":"No qualitative theme was requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true},
                                 "omissions":[],"conflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[],
                                 "internalConflicts":[{"firstSpecEvidenceIds":["E1"],"secondSpecEvidenceIds":["E99"],
                                 "reason":"The decisions conflict."}]}
                                """),
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                                 "remainingStudentReasoning":"Students choose a meaningful strategy interaction.","domainGrounding":"No qualitative theme was requested.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate strategy exercise.",
                "R1: meaningful strategy decision. R2: contradicting strategy decision.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        assertThat(review.feedback()).doesNotContain("The decisions conflict");
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewCorrectionMustAdjudicateAGroundedFirstPassFindingInsteadOfErasingIt() {
        ScriptedCritic scripted = criticScripted(
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["S1"],"objectiveMechanism":"Students implement the threshold policy.",
                                 "remainingStudentReasoning":"Students reason about both threshold boundaries.","domainGrounding":"The classification domain gives the boundaries observable meaning.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],
                                 "unsupportedConstraints":[{"briefEvidenceIds":[],"specEvidenceIds":["E1"],"reason":"The exact threshold value is invented by the specification and has no support in the instructor brief."}],
                                 "boundaryChecks":[]}
                                """),
                rawResponse(
                        """
                                {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the threshold policy.",
                                 "remainingStudentReasoning":"Students reason about both threshold boundaries.","domainGrounding":"The classification domain gives the boundaries observable meaning.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[],"boundaryChecks":[],
                                 "priorFindingChecks":[{"findingId":"F1","disposition":"STILL_PRESENT","specEvidenceIds":["E1"],"reason":"The current specification still mandates the exact threshold even though the brief provides no numeric value."}]}
                                """));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Create a threshold-classification exercise.",
                "R1: classify values below exactly 15 as low.", null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.feedback()).contains("Persistent specification defect [F1]", "still mandates the exact threshold");
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().getLast().getInstructions().get(1).getText()).contains("[F1] Unsupported constraint", "Adjudicate every F ID",
                "Do not repeat an F finding in an ordinary finding array", "preserve their values and evidence IDs", "objectiveEvidenceIds: E candidates",
                "Every briefEvidenceIds field: B candidates", "PREVIOUS RESPONSE TO CORRECT", "Students reason about both threshold boundaries");
    }

    @Test
    void specificationReviewCorrectsABlankFindingEntryInsteadOfSilentlyTreatingItAsNoFinding() {
        String completeLearningFit = """
                "learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"Students implement the threshold policy.",
                 "remainingStudentReasoning":"Students reason about both threshold boundaries.","domainGrounding":"The classification domain gives the boundaries observable meaning.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"}
                """;
        ScriptedCritic scripted = criticScripted(rawResponse("{" + completeLearningFit + """
                ,"omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],
                "unsupportedConstraints":[{"specEvidenceIds":["E99"],"reason":""}],"boundaryChecks":[]}
                """), rawResponse("{" + completeLearningFit + """
                ,"omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[],"boundaryChecks":[]}
                """));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Create a threshold-classification exercise.",
                "R1: classify values below the configured threshold as low.", null, () -> false);

        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isTrue();
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewDoesNotDropNewGroundedCorrectionEvidenceWhenRiskHistoryIsFull() {
        List<String> priorRisks = java.util.stream.IntStream.rangeClosed(1, 8).mapToObj(index -> "Prior grounded risk " + index).toList();
        SpecFidelityCritic.SpecificationReview previous = new SpecFidelityCritic.SpecificationReview(true, false, false, List.of(), "prior review", null, priorRisks);
        ScriptedCritic scripted = criticScripted(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["S1"],"objectiveMechanism":"Students implement the threshold policy.",
                         "remainingStudentReasoning":"Students reason about both threshold boundaries.","domainGrounding":"The classification domain gives the boundaries observable meaning.","learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,"difficultySufficient":true,"domainGrounded":true,"sufficient":true,"direction":"SUFFICIENT"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],
                         "unsupportedConstraints":[{"specEvidenceIds":["E1"],"reason":"The exact threshold is invented and has no authority in the instructor brief."}],"boundaryChecks":[]}
                        """));

        SpecFidelityCritic.SpecificationReview review = scripted.critic().reviewSpecification("Create a threshold-classification exercise.", null,
                "R1: classify values below exactly 15 as low.", previous, null, () -> false);

        assertThat(review.complete()).isFalse();
        assertThat(review.auditSummary()).contains("added grounded hypotheses beyond the bounded continuity context", "specification remains unapproved");
        assertThat(review.riskHistory()).containsExactlyElementsOf(priorRisks);
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void specificationReviewDoesNotSubtractUntaughtDeclarationsFromAnApiUseTask() {
        SpecFidelityCritic critic = criticReturning(rawResponse("""
                {"learningFit":{"briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],
                 "studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],
                 "objectiveMechanism":"The learner calls the provided API and observes state changes.",
                 "remainingStudentReasoning":"Call ordering and keeping the returned object are meaningful.",
                 "domainGrounding":"A receipt changes after applying tax.",
                 "scaffoldingRationale":"Creating the entry class and main declaration adds untaught work; both must be supplied for this API-use brief.",
                 "scaffoldingAligned":false,"learnerOwnsObjectiveMechanism":true,"objectiveObservable":true,
                 "difficultySufficient":true,"domainGrounded":true,"sufficient":false,"direction":"MISALIGNED"},
                 "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                """));
        var review = critic.reviewSpecification("Teach using a finished API inside a supplied method; class and method declarations are not prerequisites.",
                "BookstoreCheckout is student-creates: create the class and main, then call the given receipt API; tests observe the output.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.coherentRewriteRequired()).isTrue();
        assertThat(review.findings()).singleElement().asString().contains("Creating the entry class and main", "untaught", "align the student-owned work");
        assertThat(review.auditSummary()).contains("Scaffolding aligned: false");
    }

    @Test
    void specificationReview_turnsInsufficientLearningEvidenceIntoOneFocusedRepair() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"after subtracting formula transcription and routine delegation, no intermediate domain decision remains","domainGrounding":"The cited behavior is plausibly motivated by the requested domain, or no qualitative theme is requested.","learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"difficultySufficient":false,"domainGrounded":true,"sufficient":false,"direction":"TOO_SHALLOW"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Create an intermediate Java exercise.",
                "Fireball computes basePower * 2 + 10. SpellCaster delegates to the current strategy.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.accepted()).isFalse();
        assertThat(review.coherentRewriteRequired()).isTrue();
        assertThat(review.findings()).singleElement().asString()
                .contains("Learning fit", "no intermediate domain decision remains", "restore or deepen", "all affected rules, examples, ownership, and testing seams together",
                        "Deepen the requested concept's interaction", "incidental mathematics or collection work cannot rescue learning fit", "Do not manufacture difficulty")
                .doesNotContain("simplifying", "give the core behavior to supplied scaffolding");
    }

    @Test
    void specificationReviewPreservesCentralReasoningWhenSupportingWorkIsTooComplex() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                """
                        {"learningFit":{"scaffoldingAligned":true,"scaffoldingRationale":"The supplied scaffold and learner declarations match the brief and its prerequisites.","briefEvidenceIds":["B1"],"specEvidenceIds":["E1"],"objectiveEvidenceIds":["E1"],"studentOwnershipEvidenceIds":["E1"],"assessmentEvidenceIds":["E1"],"objectiveMechanism":"The cited student work exercises the requested objective through an observable collaboration.",
                         "remainingStudentReasoning":"The repeated supporting engine dominates the requested abstraction.",
                         "domainGrounding":"The domain interaction itself remains coherent.","learnerOwnsObjectiveMechanism":false,"objectiveObservable":false,"difficultySufficient":false,"domainGrounded":true,"sufficient":false,"direction":"TOO_COMPLEX"},
                         "omissions":[],"conflicts":[],"internalConflicts":[],"exampleChecks":[],"ambiguities":[],"unsupportedConstraints":[]}
                        """));
        SpecFidelityCritic.SpecificationReview review = critic.reviewSpecification("Teach an intermediate abstraction.",
                "Every interchangeable implementation repeats the same substantial supporting algorithm.", null, () -> false);
        assertThat(review.complete()).isTrue();
        assertThat(review.feedback()).contains("preserve", "central learner-owned reasoning", "factoring genuinely shared work once", "Do not give the core behavior")
                .doesNotContain("restore or deepen", "CONCEPT_RESELECTION");
    }

    @Test
    void supportedSecretInGeneratedCandidatePreventsEveryCriticProviderCall() {
        ScriptedCritic scripted = criticScripted(List.of());
        SpecFidelityCritic critic = scripted.critic();
        Map<RepositoryRole, Map<String, String>> artifacts = Map.of(RepositoryRole.SOLUTION, Map.of("src/Fixture.java", "ghp_ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghij"),
                RepositoryRole.TEMPLATE, Map.of("src/Fixture.java", "class Fixture {}"), RepositoryRole.TESTS, Map.of("test/FixtureTest.java", "class FixtureTest {}"));
        assertThatExceptionOfType(HyperionSecretMaterialPolicy.SecretMaterialException.class)
                .isThrownBy(() -> critique(critic, "brief", "# Problem", List.of("fixture"), artifacts, null)).withMessageContaining("GITHUB_TOKEN")
                .withMessageNotContaining("ghp_ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghij");
        verify(scripted.model(), never()).call(any(Prompt.class));
    }

    @Test
    void blockingContractReviewMapsAcceptanceBlockersAndIncludesExecutableEvidence() {
        ScriptedCritic scripted = criticScripted(jsonResponse("""
                {"exampleChecks": [{"claim": "the rover ends at (2,3) E", "computedOutcome": "the rover ends at (2,2) N", "consistent": false,
                    "reason": "replaying the command sequence gives a different state"}],
                 "apiChecks": [{"symbol": "Rover(int,int,Collection<int[]>)", "discoverable": false, "reason": "tests require it while the statement leaves the API open"}],
                 "templateChecks": [{"ownerType":"FixtureType","test": "turnsLeft", "targetReached": false, "blockingCause":"PROVIDED_SCAFFOLD_DEFECT",
                     "reason": "the constructor throws before the turn assertion",
                     "evidenceQuote":"class Graphemes"}],
                 "mutantChecks": [{"mutant": "reject CJK characters", "killed": false, "sourceQuote": "CJK characters", "reason": "no assertion exercises CJK input"}],
                 "uncovered": [{"requirement": "CJK characters", "sourceQuote": "CJK characters", "reason": "no assertion exercises CJK input"}],
                 "contradictions": [], "hiddenRequirements": [], "weakOracle": [], "templateGaps": [],
                 "missingExamples": [], "invented": [], "unrequestedChanges": [], "missingRequestedChanges": []}
                """), rawResponse("""
                        {"mutantChecks":[{"mutant":"reject CJK characters","killed":true,"reason":"the assertion kills it"}],
                         "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critic.critique(
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                """
                        # Rover
                        Worked example: the rover ends at (2,3) E\
                        """, List.of("turnsLeft"), COMPLETE_ARTIFACTS, null, () -> false, null, null, null, null,
                List.of(new AgentVerifyReport.TestFailureEvidence("turnsLeft", "UnsupportedOperationException at FixtureType.turnsLeft")));
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.CONTRACT_CONTRADICTION, Kind.HIDDEN_GRADED_REQUIREMENT,
                Kind.TEMPLATE_QUALITY_GAP);
        assertThat(report.hasBlockingFindings()).isTrue();
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompt.capture());
        assertThat(prompt.getAllValues())
                .allSatisfy((value) -> assertThat(value.getContents())
                        .contains("SOLUTION: src/Graphemes.java", "TEMPLATE: src/Graphemes.java", "TESTS: test/GraphemesTest.java").contains("assertEquals(2, count(\"漢字\"))",
                                "TEMPLATE FAILURE DIAGNOSTICS", "UnsupportedOperationException at FixtureType.turnsLeft", "generated-test-controlled")
                        .contains("Do not treat test names or comments as proof"));
    }

    @Test
    void templateDiagnosticsGetOneBoundedCorrectionForImpossibleOwnership() {
        String invalidContractVerdict = """
                {"exampleChecks":[],"apiChecks":[{"symbol":"FixtureType.count(String)","discoverable":true,"reason":"the starter exposes it"}],
                 "templateChecks":[{"ownerType":"FixtureType","test":"count","targetReached":false,"blockingCause":"PROVIDED_SCAFFOLD_DEFECT",
                     "reason":"the intended count stub throws UnsupportedOperationException","evidenceQuote":"class Graphemes"}],
                 "contradictions":[],"hiddenRequirements":[],"missingExamples":[],"invented":[],"unrequestedChanges":[],"missingRequestedChanges":[]}
                """;
        String correctedContractVerdict = """
                {"exampleChecks":[],"apiChecks":[{"symbol":"FixtureType.count(String)","discoverable":true,"reason":"the starter exposes it"}],
                 "templateChecks":[{"ownerType":"FixtureType","test":"count","targetReached":true,"blockingCause":null,
                     "reason":"execution reaches the intended incomplete count seam"}],
                 "contradictions":[],"hiddenRequirements":[],"missingExamples":[],"invented":[],"unrequestedChanges":[],"missingRequestedChanges":[]}
                """;
        ScriptedCritic scripted = criticScripted(rawResponse(invalidContractVerdict), rawResponse(correctedContractVerdict), rawResponse(COMPLETE_ORACLE_VERDICT));

        SpecFidelityReport report = scripted.critic().critique("Implement count.", "Implement FixtureType.count.", List.of("count"), COMPLETE_ARTIFACTS, null, () -> false, null,
                """
                        ## Design
                        | Type | Role | Template status |
                        |---|---|---|
                        | `FixtureType` | classifier | stubbed |
                        """, null, null, List.of(new AgentVerifyReport.TestFailureEvidence("count", "UnsupportedOperationException at FixtureType.count")));

        assertThat(report.findings()).isEmpty();
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompt.capture());
        assertThat(prompt.getAllValues().get(1).getContents()).contains("assigned a runtime blocker to an impossible owner", "TEMPLATE FAILURE DIAGNOSTICS",
                "generated-test-controlled", "UnsupportedOperationException at FixtureType.count");
    }

    @Test
    void templateQualityGapReviewSurfacesMissingTeachingScaffoldWithQuotedEvidence() {
        ScriptedCritic scripted = criticScripted(rawResponse("""
                {"exampleChecks":[],
                 "apiChecks":[],
                 "templateChecks":[{"ownerType":"FixtureType","test":"count","targetReached":false,
                     "blockingCause":"PROVIDED_SCAFFOLD_DEFECT",
                     "reason":"the template's count(String value) method has no doc comment",
                     "evidenceQuote":"int count(String value) { return 0; }"}],
                 "contradictions":[],
                 "hiddenRequirements":[],"templateGaps":[],"missingExamples":[],"invented":[],
                 "unrequestedChanges":[],"missingRequestedChanges":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"return 0","killed":true,"reason":"the cjk assertion kills it"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.TEMPLATE_QUALITY_GAP);
        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.requirement()).isEqualTo("count");
            assertThat(finding.detail()).contains("count(String value)", "has no doc comment");
        });
        assertThat(report.hasBlockingFindings()).isTrue();
    }

    @Test
    void contractReviewCannotDemandAStubForAStudentCreatedType() {
        ScriptedCritic scripted = criticScripted(rawResponse("""
                {"exampleChecks":[],"apiChecks":[{"symbol":"FireStrategy","discoverable":true,"reason":"the statement describes it"}],
                 "templateChecks":[{"ownerType":"FireStrategy","test":"missing FireStrategy stub","targetReached":false,
                     "blockingCause":"PROVIDED_SCAFFOLD_DEFECT",
                     "reason":"the template has no FireStrategy class or TODO","evidenceQuote":"class Graphemes"}],
                 "contradictions":[],"hiddenRequirements":[],"missingExamples":[],"invented":[],"unrequestedChanges":[],"missingRequestedChanges":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"return 0","killed":true,"reason":"the assertion kills it"}],"uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();

        SpecFidelityReport report = critic.critique("Create a Strategy exercise.", "Create FireStrategy.", List.of("fire"), COMPLETE_ARTIFACTS, null, () -> false, null, """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `FireStrategy` | concrete policy | student-creates |
                """, null, null);

        assertThat(report.findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE);
            assertThat(finding.detail()).contains("contract reviewer");
        });
    }

    @Test
    void contractReviewTemplateGapAgainstATypeTheDesignNeverNamesFailsClosed() {
        // Surfacing a scaffold complaint about a type the approved Design never names would send the repair loop after a type that does not exist.
        ScriptedCritic scripted = criticScripted(jsonResponse(
                "{\"templateChecks\":[{\"ownerType\":\"WaterStrategy\",\"test\":\"missing WaterStrategy stub\",\"targetReached\":false,\"blockingCause\":\"PROVIDED_SCAFFOLD_DEFECT\",\"reason\":\"the template has no WaterStrategy class or TODO\"}]}"),
                rawResponse(COMPLETE_ORACLE_VERDICT));

        SpecFidelityReport report = scripted.critic().critique("Create a Strategy exercise.", "Create FireStrategy.", List.of("fire"), COMPLETE_ARTIFACTS, null, () -> false, null,
                DESIGN_WITH_STUDENT_CREATED_FIRE_STRATEGY, null, null);

        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE);
            assertThat(finding.detail()).contains("contract reviewer");
        });
    }

    @Test
    void contractReviewTemplateGapAgainstSharedScaffoldIsReportedWithoutADesignRow() {
        // Build files and other shared scaffold are repairable but absent from the Design ownership table, so the reserved owner name passes the unnamed-type guard.
        ScriptedCritic scripted = criticScripted(jsonResponse(
                "{\"templateChecks\":[{\"ownerType\":\"shared scaffold\",\"test\":\"buildsBeforeAnyTask\",\"targetReached\":false,\"blockingCause\":\"PROVIDED_SCAFFOLD_DEFECT\",\"reason\":\"the shared fixture fails to compile before any student-owned code runs\",\"evidenceQuote\":\"class Graphemes\"}]}"),
                rawResponse(COMPLETE_ORACLE_VERDICT));

        SpecFidelityReport report = scripted.critic().critique("Create a Strategy exercise.", "Create FireStrategy.", List.of("fire"), COMPLETE_ARTIFACTS, null, () -> false, null,
                DESIGN_WITH_STUDENT_CREATED_FIRE_STRATEGY, null, null);

        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.kind()).isEqualTo(Kind.TEMPLATE_QUALITY_GAP);
            assertThat(finding.requirement()).isEqualTo("buildsBeforeAnyTask");
        });
    }

    @Test
    void contractReviewAbstainsOnTemplateGapsWithoutArtifactEvidence() {
        ScriptedCritic scripted = criticScripted(jsonResponse(
                "{\"templateChecks\":[{\"ownerType\":\"FixtureType\",\"test\":\"imagined prerequisite\",\"targetReached\":false,\"blockingCause\":\"DIFFERENT_STUDENT_SEAM\",\"reason\":\"another task blocks it\",\"evidenceQuote\":\"a line that is not in any artifact\"}]}"),
                rawResponse(COMPLETE_ORACLE_VERDICT));

        SpecFidelityReport report = critique(scripted.critic(), "Create an exercise.", "Implement the fixture.", List.of("fixture"), COMPLETE_ARTIFACTS, null);

        assertThat(report.findings()).isEmpty();
    }

    @Test
    void eachFullArtifactReviewPassRendersItsOwnSpecializedSystemPrompt() {
        ScriptedCritic scripted = criticScripted(rawResponse("""
                {"exampleChecks":[],
                 "apiChecks":[],
                 "templateChecks":[{"ownerType":"FixtureType","test":"cjk","targetReached":true,"reason":"the assertion reaches count"}],
                 "contradictions":[],
                 "hiddenRequirements":[],"templateGaps":[],"missingExamples":[],"invented":[],
                 "unrequestedChanges":[],"missingRequestedChanges":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"return the UTF-16 length","killed":false,"sourceQuote":"user-perceived characters","reason":"no assertion uses a surrogate pair"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityReport report = critique(scripted.critic(), UNICODE_BRIEF, "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.WEAK_TEST_ORACLE);
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompts.capture());
        assertThat((prompts.getAllValues().get(0).getInstructions().getFirst()).getText()).contains("house teaching scaffold");
        assertThat((prompts.getAllValues().get(1).getInstructions().getFirst()).getText()).contains("at most six highest-risk representative mutants");
    }

    /** An approved Design whose ownership table names exactly one type, so a scaffold complaint about any other owner is unattributable. */
    private static final String DESIGN_WITH_STUDENT_CREATED_FIRE_STRATEGY = """
            ## Design
            | Type | Role | Template status |
            |---|---|---|
            | `FireStrategy` | concrete policy | student-creates |
            """;

    /** A contract verdict answering every mandatory array, so a row can make exactly one array malformed. */
    private static final String COMPLETE_CONTRACT_VERDICT = """
            {"exampleChecks":[],"apiChecks":[],
             "templateChecks":[{"ownerType":"FixtureType","test":"cjk","targetReached":true,"reason":"the assertion reaches count"}],
             "contradictions":[],"hiddenRequirements":[],"templateGaps":[],"missingExamples":[],"invented":[],
             "unrequestedChanges":[],"missingRequestedChanges":[]}
            """;

    /** An oracle verdict answering every mandatory array, so a row can make exactly one array malformed. */
    private static final String COMPLETE_ORACLE_VERDICT = """
            {"mutantChecks":[{"mutant":"return the UTF-16 length","killed":true,"reason":"the assertion kills it"}],
             "uncovered":[],"weakOracle":[]}
            """;

    /**
     * One incomplete review input and the fail-closed verdict it must produce.
     * <p>
     * Each row kills a different conjunct of {@code CriticVerdictParser}'s malformed-verdict predicates or a different pre-flight guard in
     * {@code SpecFidelityCritic#reviewArtifacts}, and no row implies another. They share one table because they make one claim: an incomplete review is never reported as
     * a clean one.
     *
     * @param responses the scripted reviewer responses; {@code null} means no AI provider is configured and an empty list means the provider must never be called
     */
    private record FailClosedCase(String label, @Nullable List<ChatResponse> responses, boolean cancelled, Map<RepositoryRole, Map<String, String>> artifacts, String brief,
            String statement, @Nullable String adaptationChanges, Kind expectedKind, String expectedDetailFragment, int expectedFindingCount, int expectedModelCalls) {

        @Override
        public String toString() {
            return label;
        }
    }

    private static FailClosedCase generation(String label, @Nullable List<ChatResponse> responses, String detailFragment, int findingCount, int modelCalls) {
        return generation(label, responses, COMPLETE_ARTIFACTS, UNICODE_BRIEF, detailFragment, findingCount, modelCalls);
    }

    private static FailClosedCase generation(String label, @Nullable List<ChatResponse> responses, Map<RepositoryRole, Map<String, String>> artifacts, String brief,
            String detailFragment, int findingCount, int modelCalls) {
        return new FailClosedCase(label, responses, false, artifacts, brief, "Count graphemes.", null, Kind.QUALITY_REVIEW_UNAVAILABLE, detailFragment, findingCount, modelCalls);
    }

    private static FailClosedCase adaptation(String label, @Nullable List<ChatResponse> responses, String detailFragment, int findingCount, int modelCalls) {
        return new FailClosedCase(label, responses, false, minimalArtifacts(List.of("test_x")), "Change remove(0).", "# Inventory", "- old\n+ new",
                Kind.ADAPTATION_SCOPE_REVIEW_UNAVAILABLE, detailFragment, findingCount, modelCalls);
    }

    private static Stream<FailClosedCase> failClosedCases() {
        return Stream.of(
                // --- Contract-pass verdict integrity: one mandatory array malformed at a time, with a complete oracle verdict alongside.
                generation("contract verdict omits contradictions",
                        List.of(rawResponse(COMPLETE_CONTRACT_VERDICT.replace("\"contradictions\":[],", "")), rawResponse(COMPLETE_ORACLE_VERDICT)), "contract reviewer", 1, 2),
                generation("contract invented entry omits its source quote",
                        List.of(jsonResponse("{\"invented\":[{\"requirement\":\"O(1) extra space\",\"reason\":\"the brief never constrains space complexity\"}]}")),
                        "contract reviewer", 1, 2),
                generation("contract invented entry is empty", List.of(jsonResponse("{\"invented\":[{}]}")), "contract reviewer", 1, 2),
                generation("contract contradiction entry is empty", List.of(jsonResponse("{\"contradictions\":[{}]}")), "contract reviewer", 1, 2),
                generation("contract contradiction entry omits its reason", List.of(jsonResponse("{\"contradictions\":[{\"requirement\":\"conflict\"}]}")), "contract reviewer", 1,
                        2),
                generation("contract api checks are empty although the solution declares a public member",
                        List.of(rawResponse(COMPLETE_CONTRACT_VERDICT), rawResponse(COMPLETE_ORACLE_VERDICT)), PUBLIC_API_ARTIFACTS, UNICODE_BRIEF, "contract reviewer", 1, 2),

                // --- Oracle-pass verdict integrity, with a complete contract verdict alongside.
                generation("oracle verdict omits weakOracle",
                        List.of(rawResponse(COMPLETE_CONTRACT_VERDICT), rawResponse(COMPLETE_ORACLE_VERDICT.replace("\"weakOracle\":[]", ""))), "test-oracle reviewer", 1, 3),
                generation("oracle verdict omits mutantChecks", List.of(rawResponse(COMPLETE_CONTRACT_VERDICT), rawResponse("{\"uncovered\":[],\"weakOracle\":[]}")),
                        "test-oracle reviewer", 1, 3),

                // --- Responses neither pass can parse: both passes report separately, so neither is silently clean.
                generation("response is brace-delimited but unparseable", List.of(rawResponse("{ this is not valid json }")), "contract reviewer", 2, 3),
                generation("response is prose with no JSON at all", List.of(rawResponse("I think the tests look fine to me, no JSON here at all.")), "contract reviewer", 2, 3),
                generation("response body is empty", List.of(rawResponse("")), "contract reviewer", 2, 3),
                generation("response answers only the oracle's uncovered array", List.of(rawResponse("{\"uncovered\":[]}")), "test-oracle reviewer", 2, 3),

                // --- Pre-flight guards: the review must fail closed before spending a provider call.
                generation("no AI provider is configured", null, "No AI reviewer is configured.", 1, 0),
                new FailClosedCase("cancelled before the first reviewer call", List.of(), true, COMPLETE_ARTIFACTS, UNICODE_BRIEF, "Count graphemes.", null,
                        Kind.QUALITY_REVIEW_UNAVAILABLE, "cancelled before both review passes completed", 1, 0),
                generation("artifact evidence exceeds its bounded size", List.of(), OVERSIZED_ARTIFACTS, "Create an exercise.", "exceeded the bounded review input", 1, 0),
                generation("artifact set is missing a repository", List.of(),
                        Map.of(RepositoryRole.SOLUTION, Map.of("src/Exercise.java", "class Exercise {}"), RepositoryRole.TESTS, Map.of("test/ExerciseTest.java", "class T {}")),
                        "Create an exercise.", "snapshot was missing", 1, 0),
                generation("complete review prompt exceeds its bounded size", List.of(), COMPLETE_ARTIFACTS, "x".repeat(120_000), "exceeded its bounded size", 1, 0),

                // --- The same guarantees on the adaptation path, where the finding must name adaptation scope rather than exercise quality.
                adaptation("adaptation verdict is not JSON", List.of(rawResponse("not json")), "contract reviewer", 2, 3),
                adaptation("adaptation verdict omits the scope arrays", List.of(rawResponse("{\"uncovered\":[]}")), "contract reviewer", 2, 3),
                adaptation("adaptation unrequested change entry omits its change",
                        List.of(jsonResponse("{\"unrequestedChanges\":[{\"reason\":\"missing change\"}],\"missingRequestedChanges\":[]}")), "contract reviewer", 1, 2),
                adaptation("no AI provider is configured for the adaptation review", null, "No AI reviewer is configured.", 1, 0));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failClosedCases")
    void incompleteReviewFailsClosedWithoutReportingACleanVerdict(FailClosedCase testCase) {
        ScriptedCritic scripted = testCase.responses() == null ? null : criticScripted(testCase.responses());
        SpecFidelityCritic critic = scripted == null ? new SpecFidelityCritic(null, objectMapper) : scripted.critic();
        List<String> testNames = List.of("cjk");

        SpecFidelityReport report = testCase.adaptationChanges() == null
                ? critic.critique(testCase.brief(), testCase.statement(), testNames, testCase.artifacts(), null, testCase::cancelled, null, null, null, null)
                : critic.critiqueAdaptation(testCase.brief(), testCase.statement(), testNames, testCase.adaptationChanges(), testCase.artifacts(), null, testCase::cancelled, null);

        assertThat(report.findings()).as("%s must fail closed", testCase).hasSize(testCase.expectedFindingCount())
                .allSatisfy(finding -> assertThat(finding.kind()).isEqualTo(testCase.expectedKind()))
                .anySatisfy(finding -> assertThat(finding.detail()).contains(testCase.expectedDetailFragment()));
        assertThat(report.hasBlockingFindings()).as("%s must block persistence", testCase).isTrue();
        if (scripted != null) {
            verify(scripted.model(), times(testCase.expectedModelCalls())).call(any(Prompt.class));
        }
    }

    @Test
    void blockingContractFindingIsMergedWithIndependentOracleFinding() {
        ScriptedCritic scripted = criticScripted(rawResponse("""
                {"exampleChecks":[{"claim":"member 101 has two checkouts","computedOutcome":"member 101 has one checkout","consistent":false,
                    "reason":"the early return is ignored"}],
                 "apiChecks":[],"templateChecks":[{"ownerType":"FixtureType","test":"example","targetReached":true,"reason":"the assertion reaches the target"}],
                 "contradictions":[],"hiddenRequirements":[],"templateGaps":[],"missingExamples":[],"invented":[],
                 "unrequestedChanges":[],"missingRequestedChanges":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"ignore CJK input","killed":false,"sourceQuote":"CJK characters","reason":"no assertion uses CJK input"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Worked example: member 101 has two checkouts", List.of("example"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactlyInAnyOrder(Kind.CONTRACT_CONTRADICTION, Kind.WEAK_TEST_ORACLE);
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void unavailableContractPassDoesNotSuppressOracleFinding() {
        ScriptedCritic scripted = criticScripted(rawResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"return the UTF-16 length","killed":false,"sourceQuote":"user-perceived characters","reason":"no assertion uses a surrogate pair"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactlyInAnyOrder(Kind.QUALITY_REVIEW_UNAVAILABLE, Kind.WEAK_TEST_ORACLE);
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void uncoveredCjkAndEmoji_areFlagged() {
        SpecFidelityCritic critic = criticReturning(jsonResponse(
                "{\"uncovered\":[{\"requirement\":\"CJK characters\",\"sourceQuote\":\"CJK characters\",\"reason\":\"no CJK test\"},{\"requirement\":\"emoji\",\"sourceQuote\":\"emoji\",\"reason\":\"no emoji test\"}]}"));
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes.", List.of("test_ascii_only", "test_cafe_precomposed"));
        assertThat(report.findings()).hasSize(2).allMatch((SpecFidelityReport.Finding finding) -> finding.kind() == Kind.UNCOVERED_REQUIREMENT);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::requirement).containsExactlyInAnyOrder("CJK characters", "emoji");
    }

    @Test
    void oracleReviewCorrectsUngroundedClaimsFromEveryFindingArray() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"return UTF-16 length","killed":true,"reason":"the assertion kills it"}],
                 "uncovered":[
                    {"requirement":"CJK characters","sourceQuote":"CJK characters","reason":"no CJK assertion"},
                    {"requirement":"result must be non-negative","sourceQuote":"result must be non-negative","reason":"the solution happens to enforce it"}],
                 "weakOracle":[{"requirement":"results must be sorted","sourceQuote":"results must be sorted","reason":"sorting is not asserted"}]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"return UTF-16 length","killed":true,"reason":"the assertion kills it"}],
                 "uncovered":[{"requirement":"CJK characters","sourceQuote":"CJK characters","reason":"no CJK assertion"}],
                 "weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.kind()).isEqualTo(Kind.UNCOVERED_REQUIREMENT);
            assertThat(finding.requirement()).isEqualTo("CJK characters");
        });
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void producedStatementCannotAuthorizeAnOracleFinding() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"treat equality as not overdue","killed":false,"sourceQuote":"equal to or after dueAt",
                    "reason":"no equality assertion distinguishes the mutant"}],
                 "uncovered":[],"weakOracle":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"ignore penalty records","killed":true,"reason":"the assertion kills it"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic, "Create a Java exercise about calculating member penalties from checkout records; choose coherent API and business rules.",
                "A checkout is overdue when returnedAt is equal to or after dueAt. Add one penalty point for every overdue checkout.", List.of("countsDueDateEquality"),
                COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).isEmpty();
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void oracleReviewPreservesGroundedRepairFeedbackWhenAnotherClaimIsUngrounded() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[
                    {"mutant":"reject CJK input","killed":false,"sourceQuote":"CJK characters","reason":"no assertion uses CJK input"},
                    {"mutant":"require sorted output","killed":false,"sourceQuote":"results must be sorted","reason":"only the generated statement says this"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes and return sorted diagnostics.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactlyInAnyOrder(Kind.WEAK_TEST_ORACLE, Kind.QUALITY_REVIEW_UNAVAILABLE);
        assertThat(report.findings()).anySatisfy((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.kind()).isEqualTo(Kind.WEAK_TEST_ORACLE);
            assertThat(finding.requirement()).isEqualTo("reject CJK input");
        });
    }

    @Test
    void oracleReviewRetriesAnUngroundedVerdictAndUsesTheCompleteCorrection() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[
                    {"mutant":"reject CJK input","killed":false,"sourceQuote":"CJK characters","reason":"no assertion uses CJK input"},
                    {"mutant":"require sorted output","killed":false,"sourceQuote":"results must be sorted","reason":"only the generated statement says this"}],
                 "uncovered":[],"weakOracle":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"ignore emoji input","killed":false,"sourceQuote":"P1",
                    "reason":"no assertion uses emoji input"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes and return sorted diagnostics.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::requirement).containsExactly("ignore emoji input");
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().get(1).getContents()).contains("PRIMARY SOURCE EVIDENCE IDS FOR ORACLE ONLY",
                "[P1] Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.");
        assertThat(prompts.getAllValues().getLast().getContents()).contains("previous verdict was incomplete, malformed, or cited an unknown PRIMARY SOURCE EVIDENCE ID",
                "INSTRUCTOR BRIEF", "PRODUCED PROBLEM STATEMENT");
    }

    @Test
    void oracleReviewUsesApprovedDesignOwnershipAndDropsGivenSupportFindings() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"dispatcher accepts an empty list","killed":false,"sourceQuote":"empty list",
                    "ownerType":"Dispatcher","reason":"no graded assertion rejects it"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        String specification = """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `Dispatcher` | provided orchestration | given |
                | `Strategy` | selected behavior | student-creates |
                ## Rules
                | ID | Rule |
                |---|---|
                | R1 | The dispatcher rejects an empty list. |
                """;

        SpecFidelityReport report = scripted.critic().critique("Create a strategy exercise with an empty list rule.", "Implement both strategies.", List.of("selects"),
                COMPLETE_ARTIFACTS, null, () -> false, null, specification, null, null);

        assertThat(report.findings()).isEmpty();
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void oracleReviewRetriesMissingOwnershipAndAcceptsCorrectedStudentOwner() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"strategy ignores CJK characters","killed":false,"sourceQuote":"CJK characters",
                    "reason":"the test uses ASCII only"}],
                 "uncovered":[],"weakOracle":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"strategy ignores CJK characters","killed":false,"sourceQuote":"CJK characters",
                    "ownerType":"Graphemes","reason":"the test uses ASCII only"}],
                 "uncovered":[],"weakOracle":[]}
                """));
        String specification = """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `Graphemes` | counts graphemes | stubbed |
                ## Rules
                | ID | Rule |
                |---|---|
                | R1 | Count CJK characters as user-perceived characters. |
                """;

        SpecFidelityReport report = scripted.critic().critique("Support CJK characters.", "Count user-perceived characters.", List.of("countsCjk"), COMPLETE_ARTIFACTS, null,
                () -> false, null, specification, null, null);

        assertThat(report.findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.WEAK_TEST_ORACLE);
            assertThat(finding.requirement()).isEqualTo("strategy ignores CJK characters");
        });
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void oracleCorrectionMustStillShowThatItReviewedAnExecutableTest() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"reject zero fuel","killed":false,
                    "sourceQuote":"R6 | fuel-consuming strategies reject zero fuel","reason":"no assertion covers it"}],
                 "uncovered":[],"weakOracle":[]}
                """), rawResponse("""
                {"mutantChecks":[],"uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic, "Create a spacecraft navigation exercise.", "Use strategy objects.", List.of("navigates"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).singleElement().satisfies(finding -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(3)).call(prompts.capture());
        assertThat(prompts.getAllValues().getLast().getContents()).contains("mutantChecks must still contain at least one applicable passing or failing check");
    }

    @Test
    void oracleReviewRetriesAnEmptyMutantAuditAndUsesTheCompleteCorrection() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[],"uncovered":[],"weakOracle":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"always return zero","killed":true,"reason":"navigates asserts the computed distance"}],
                 "uncovered":[],"weakOracle":[]}
                """));

        SpecFidelityReport report = critique(scripted.critic(), "Create a spacecraft navigation exercise.", "Use strategy objects.", List.of("navigates"), COMPLETE_ARTIFACTS,
                null);

        assertThat(report.findings()).isEmpty();
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void criticLlmCall_reportsTokenUsageToTheSink() {
        ChatResponse response = jsonResponse("{\"uncovered\":[]}");
        SpecFidelityCritic critic = criticReturning(response);
        List<ChatResponse> tracked = new ArrayList<>();
        critique(critic, UNICODE_BRIEF, "A clean problem statement.", List.of("test_x"), tracked::add);
        assertThat(tracked).containsExactly(response, response);
    }

    @Test
    void criticUsesLlmChatOptions_soOpenAiModelsAcceptTheRequestOptions() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(jsonResponse("{\"uncovered\":[]}"));
        when(chatModel.getOptions()).thenReturn(LlmChatOptions.builder().model("configured-model").reasoningEffort("medium").topP(0.9).build());
        SpecFidelityCritic critic = criticWithModel(ChatClient.create(chatModel), "configured-model");
        critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"));
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompt.capture());
        assertThat(prompt.getAllValues()).allSatisfy((value) -> assertThat(value.getOptions()).isInstanceOfSatisfying(LlmChatOptions.class, (options) -> {
            assertThat(options.getMaxCompletionTokens()).isEqualTo(32768);
            assertThat(options.getMaxTokens()).isNull();
            assertThat(options.getReasoningEffort()).isEqualTo("medium");
            assertThat(options.getTopP()).isEqualTo(0.9);
        }));
    }

    @Test
    void critic_preservesTheLegacyConfiguredTokenParameter() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(jsonResponse("{\"uncovered\":[]}"));
        when(chatModel.getOptions()).thenReturn(LlmChatOptions.builder().maxTokens(1_234).build());
        SpecFidelityCritic critic = new SpecFidelityCritic(ChatClient.create(chatModel), objectMapper, new PromptTemplates(), "configured-model", Duration.ZERO,
                ProviderFailureCooldown.disabled(), 128000, chatModel.getOptions());
        critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"));
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompt.capture());
        assertThat(prompt.getAllValues()).allSatisfy((value) -> assertThat(value.getOptions()).isInstanceOfSatisfying(LlmChatOptions.class, (options) -> {
            assertThat(options.getMaxTokens()).isEqualTo(1234);
            assertThat(options.getMaxCompletionTokens()).isNull();
        }));
    }

    @Test
    void critic_clampsOutputToTheConfiguredContextWindow() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(jsonResponse("{\"uncovered\":[]}"));
        when(chatModel.getOptions()).thenReturn(LlmChatOptions.builder().build());
        SpecFidelityCritic critic = new SpecFidelityCritic(ChatClient.create(chatModel), objectMapper, new PromptTemplates(), "configured-model", Duration.ZERO,
                ProviderFailureCooldown.disabled(), 16000, chatModel.getOptions());
        critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"));
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompt.capture());
        assertThat(prompt.getAllValues()).allSatisfy((value) -> assertThat(value.getOptions()).isInstanceOfSatisfying(LlmChatOptions.class, (options) -> {
            assertThat(options.getMaxCompletionTokens()).isGreaterThanOrEqualTo(4096).isLessThan(32768);
            assertThat(options.getMaxTokens()).isNull();
        }));
    }

    @Test
    void criticPinsTheConfiguredProviderModelOnBothReviewPasses() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenReturn(jsonResponse("{}"));
        when(chatModel.getOptions()).thenReturn(LlmChatOptions.builder().build());
        SpecFidelityCritic critic = criticWithModel(ChatClient.create(chatModel), "provider/reviewer-model");
        critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"));
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(prompt.capture());
        assertThat(prompt.getAllValues()).allSatisfy((value) -> assertThat(value.getOptions()).isInstanceOfSatisfying(LlmChatOptions.class,
                (options) -> assertThat(options.getModel()).isEqualTo("provider/reviewer-model")));
    }

    @Test
    void missingWorkedExample_isFlagged() {
        SpecFidelityCritic critic = criticReturning(jsonResponse(
                "{\"uncovered\":[],\"missingExamples\":[{\"behaviour\":\"rollback after a failed checkout\",\"reason\":\"the interaction between undoing the charge and preserving queue position is difficult to apply without a trace\"}]}"));
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "If checkout fails after charging the member, undo the charge and preserve the member's original queue position.", List.of("failedCheckoutRollsBackAtomically"));
        assertThat(report.findings()).hasSize(1).allMatch((SpecFidelityReport.Finding finding) -> finding.kind() == Kind.MISSING_WORKED_EXAMPLE);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::requirement).containsExactly("rollback after a failed checkout");
    }

    @Test
    void contractAdvisoryDoesNotSkipOracleReview() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{\"missingExamples\":[{\"behaviour\":\"combining marks\",\"reason\":\"a trace would clarify the rule\"}]}"),
                rawResponse("""
                        {"mutantChecks":[{"mutant":"reject CJK input","killed":false,"sourceQuote":"CJK characters","reason":"no assertion uses CJK input"}],
                         "uncovered":[],"weakOracle":[]}
                        """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactlyInAnyOrder(Kind.MISSING_WORKED_EXAMPLE, Kind.WEAK_TEST_ORACLE);
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void inventedRequirementNotInBrief_isFlagged() {
        SpecFidelityCritic critic = criticReturning(jsonResponse(
                "{\"uncovered\":[],\"missingExamples\":[],\"invented\":[{\"requirement\":\"O(1) extra space\",\"sourceQuote\":\"O(1) extra space\",\"reason\":\"the brief never constrains space complexity\"}]}"));
        SpecFidelityReport report = critic.critique(
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Rotate the matrix; your solution must use O(1) extra space.", List.of("test_rotate"), COMPLETE_ARTIFACTS, null, () -> false, null, """
                        # Approved specification
                        Count grapheme clusters.\
                        """, null, null);
        assertThat(report.findings()).hasSize(1).allMatch((SpecFidelityReport.Finding finding) -> finding.kind() == Kind.INVENTED_REQUIREMENT);
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::requirement).containsExactly("O(1) extra space");
        assertThat(report.findings().getFirst().detail()).contains("Evidence: O(1) extra space");
        assertThat(report.hasBlockingFindings()).isTrue();
    }

    @Test
    void inventedRequirementFoundOnlyInFrozenSpecification_isNotAnUnrepairableBlocker() {
        SpecFidelityCritic critic = criticReturning(jsonResponse(
                "{\"uncovered\":[],\"missingExamples\":[],\"invented\":[{\"requirement\":\"O(1) extra space\",\"sourceQuote\":\"O(1) extra space\",\"reason\":\"the brief never constrains space complexity\"}]}"));
        SpecFidelityReport report = critic.critique(
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Rotate the matrix.", List.of("test_rotate"), COMPLETE_ARTIFACTS, null, () -> false, null, """
                        # Approved specification
                        Use O(1) extra space.\
                        """, null, null);
        assertThat(report.findings()).isEmpty();
    }

    @Test
    void incorrectExampleFoundOnlyInFrozenSpecification_isNotAnUnrepairableBlocker() {
        SpecFidelityCritic critic = criticReturning(
                jsonResponse("{\"exampleChecks\":[{\"claim\":\"2 + 2 = 5\",\"computedOutcome\":\"2 + 2 = 4\",\"consistent\":false,\"reason\":\"the arithmetic is wrong\"}]}"));
        SpecFidelityReport report = critic.critique("Create an arithmetic exercise.", "Calculate each result.", List.of("calculates"), COMPLETE_ARTIFACTS, null, () -> false, null,
                """
                        # Approved specification
                        Example: 2 + 2 = 5\
                        """, null, null);
        assertThat(report.findings()).isEmpty();
    }

    @Test
    void incorrectExampleRepeatedInStudentFacingStatement_remainsBlocking() {
        SpecFidelityCritic critic = criticReturning(
                jsonResponse("{\"exampleChecks\":[{\"claim\":\"2 + 2 = 5\",\"computedOutcome\":\"2 + 2 = 4\",\"consistent\":false,\"reason\":\"the arithmetic is wrong\"}]}"));
        SpecFidelityReport report = critic.critique("Create an arithmetic exercise.", "Example: 2 + 2 = 5", List.of("calculates"), COMPLETE_ARTIFACTS, null, () -> false, null, """
                # Approved specification
                Example: 2 + 2 = 5\
                """, null, null);
        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> assertThat(finding.kind()).isEqualTo(Kind.CONTRACT_CONTRADICTION));
    }

    @Test
    void contractReviewAcceptsScalarComputedOutcomes() {
        SpecFidelityCritic critic = criticReturning(
                jsonResponse("{\"exampleChecks\":[{\"claim\":\"ready = false\",\"computedOutcome\":true,\"consistent\":false,\"reason\":\"the operation sets ready\"}]}"));

        SpecFidelityReport report = critic.critique("Create a state exercise.", "Example: ready = false", List.of("setsReady"), COMPLETE_ARTIFACTS, null, () -> false, null, null,
                null, null);

        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.kind()).isEqualTo(Kind.CONTRACT_CONTRADICTION);
            assertThat(finding.detail()).contains("computes to \"true\"");
        });
    }

    @Test
    void oraclePassRejectsArtifactOnlySourceQuotes() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"accept null inventory names","killed":false,"sourceQuote":"reject null inventory names",
                    "reason":"the generated tests reject null"}],"uncovered":[],"weakOracle":[]}
                """), rawResponse("""
                {"mutantChecks":[{"mutant":"sort descending","killed":true,"reason":"the ascending assertion kills it"}],"uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        Map<RepositoryRole, Map<String, String>> artifacts = Map.of(RepositoryRole.SOLUTION,
                Map.of("src/Inventory.java", "class Inventory { String policy = \"reject null inventory names\"; }"), RepositoryRole.TEMPLATE,
                Map.of("src/Inventory.java", "class Inventory {}"), RepositoryRole.TESTS, Map.of("test/InventoryTest.java", "class InventoryTest {}"));
        SpecFidelityReport report = critique(critic, "Sort integer values.", "Sort integer values in ascending order.", List.of("sortsValues"), artifacts, null);
        assertThat(report.findings()).isEmpty();
        verify(scripted.model(), times(3)).call(any(Prompt.class));
    }

    @Test
    void freeFormTemplateGapCannotOverrideSuccessfulTaskReachabilityChecks() {
        ScriptedCritic scripted = criticScripted(jsonResponse(
                "{\"templateChecks\":[{\"test\":\"summarizesEvents\",\"targetReached\":true,\"reason\":\"the intended method placeholder is reached\"}],\"templateGaps\":[{\"requirement\":\"Implement summarize\",\"reason\":\"the method is a TODO throwing UnsupportedOperationException\"}]}"),
                jsonResponse("{}"));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic, "Summarize checkout events.", "Implement summarize.", List.of("summarizesEvents"));
        assertThat(report.findings()).isEmpty();
    }

    @Test
    void adaptationDiff_exposesUnrequestedDeletionAsBlockingFinding() {
        ScriptedCritic scripted = criticScripted(jsonResponse(
                "{\"uncovered\":[],\"missingExamples\":[],\"invented\":[],\"unrequestedChanges\":[{\"change\":\"solution/src/Inventory.java removed displayName(String)\",\"reason\":\"the feedback explicitly preserves it\"}],\"missingRequestedChanges\":[]}"));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critiqueAdaptation(critic, "Change only remove(); preserve displayName(String).", "# Inventory", List.of("removeRejectsZero"), """
                --- solution/src/Inventory.java
                - String displayName(String itemId)
                """, null);
        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.kind()).isEqualTo(Kind.UNREQUESTED_ADAPTATION_CHANGE);
            assertThat(finding.requirement()).contains("displayName");
        });
        assertThat(report.hasBlockingFindings()).isTrue();
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompt.capture());
        assertThat(prompt.getAllValues()).allSatisfy((value) -> assertThat(value.getContents()).contains("ADAPTATION CHANGES").contains("- String displayName(String itemId)"));
    }

    @Test
    void mechanicsLeakIsMergedWithSemanticReviewFindings() {
        ScriptedCritic scripted = criticScripted(jsonResponse(
                "{\"hiddenRequirements\":[{\"requirement\":\"count_graphemes(s)\",\"sourceQuote\":\"count_graphemes(s)\",\"reason\":\"the tests require this exact signature but the statement never restates it\"}]}"),
                rawResponse("""
                        {"mutantChecks":[{"mutant":"ignore CJK input","killed":false,"sourceQuote":"CJK characters","reason":"no assertion uses CJK input"}],
                         "uncovered":[],"weakOracle":[]}
                        """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "todo!() in the template; the template must fail every test.", List.of("test_x"));
        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).contains(Kind.MECHANICS_LEAK, Kind.HIDDEN_GRADED_REQUIREMENT, Kind.WEAK_TEST_ORACLE);
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void producedArtifactCannotAuthorizeItsOwnContractContradiction() {
        ScriptedCritic scripted = criticScripted(jsonResponse(
                "{\"contradictions\":[{\"requirement\":\"Graphemes must be absent\",\"sourceQuote\":\"class Graphemes\",\"contradicted\":true,\"evidenceArtifact\":\"TEMPLATE: src/Graphemes.java\",\"evidenceQuote\":\"return 0;\",\"reason\":\"the template supplies this type\"}]}"),
                rawResponse("""
                        {"mutantChecks":[{"mutant":"return UTF-16 length","killed":true,"reason":"the assertion kills it"}],
                         "uncovered":[],"weakOracle":[]}
                        """));

        SpecFidelityReport report = critique(scripted.critic(),
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);

        assertThat(report.findings()).isEmpty();
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void modelError_degradesGracefully() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("gpu timeout"));
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        SpecFidelityCritic critic = new SpecFidelityCritic(ChatClient.create(chatModel), objectMapper);
        ProviderUsageSink usageSink = mock(ProviderUsageSink.class);
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"), usageSink);
        assertThat(report.findings()).hasSize(2).allMatch((SpecFidelityReport.Finding finding) -> finding.kind() == Kind.QUALITY_REVIEW_UNAVAILABLE);
        verify(chatModel, times(2)).call(any(Prompt.class));
        verify(usageSink, times(2)).markUncertain();
        verify(usageSink, never()).accept(any());
    }

    @Test
    void oracleServerFailureIsNotRetriedAsAMalformedVerdict() {
        ChatModel chatModel = mock(ChatModel.class);
        var serverError = new HttpServerErrorException(HttpStatus.valueOf(504));
        when(chatModel.call(any(Prompt.class))).thenReturn(jsonResponse("{}")).thenThrow(serverError).thenReturn(jsonResponse("{}"));
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        SpecFidelityCritic critic = new SpecFidelityCritic(ChatClient.create(chatModel), objectMapper);
        critic.setProviderRetryTimingForTests(0, 0);
        ProviderUsageSink usageSink = mock(ProviderUsageSink.class);

        SpecFidelityReport report = critique(critic, UNICODE_BRIEF, "Count graphemes.", List.of("cjk"), usageSink);

        assertThat(report.findings()).extracting(SpecFidelityReport.Finding::kind).contains(Kind.QUALITY_REVIEW_UNAVAILABLE);
        verify(chatModel, times(2)).call(any(Prompt.class));
        verify(usageSink).markUncertain();
    }

    @Test
    void cancellationAfterContractResponse_skipsRemainingReviewerCalls() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"));
        SpecFidelityCritic critic = scripted.critic();
        AtomicBoolean cancelled = new AtomicBoolean();
        SpecFidelityReport report = critic.critique(UNICODE_BRIEF, "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, response -> cancelled.set(true), cancelled::get, null,
                null, null, null);
        assertThat(report.findings()).singleElement().satisfies(finding -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
        verify(scripted.model()).call(any(Prompt.class));
    }

    @Test
    void cancellationAfterOracleResponse_skipsCorrectionCall() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"), rawResponse("""
                {"mutantChecks":[{"mutant":"ignore CJK input","killed":false,"sourceQuote":"requirement absent from brief",
                    "reason":"the assertion does not cover it"}],"uncovered":[],"weakOracle":[]}
                """));
        SpecFidelityCritic critic = scripted.critic();
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger responses = new AtomicInteger();
        SpecFidelityReport report = critic.critique(UNICODE_BRIEF, "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS,
                response -> cancelled.set(responses.incrementAndGet() == 2), cancelled::get, null, null, null, null);
        assertThat(report.findings()).singleElement().satisfies(finding -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void hardProviderFailureStopsTheSecondReviewPassAndLaterJobsAtSharedAdmission() {
        ChatModel failingModel = mock(ChatModel.class);
        when(failingModel.call(any(Prompt.class))).thenThrow(new HttpClientErrorException(HttpStatus.UNAUTHORIZED));
        when(failingModel.getOptions()).thenReturn(ChatOptions.builder().build());
        ProviderFailureCooldown cooldown = inMemoryCooldown();
        SpecFidelityCritic failingCritic = criticWithCooldown(ChatClient.create(failingModel), "configured-model", Duration.ofMinutes(5L), cooldown);
        ProviderUsageSink firstUsageSink = mock(ProviderUsageSink.class);
        SpecFidelityReport firstReport = critique(failingCritic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"), firstUsageSink);
        assertThat(firstReport.findings()).hasSize(2).allMatch((SpecFidelityReport.Finding finding) -> finding.kind() == Kind.QUALITY_REVIEW_UNAVAILABLE);
        verify(failingModel).call(any(Prompt.class));
        verifyNoInteractions(firstUsageSink); // A typed authentication rejection proves that no completion was produced.
        ChatModel nextModel = mock(ChatModel.class);
        when(nextModel.getOptions()).thenReturn(ChatOptions.builder().build());
        SpecFidelityCritic nextCritic = criticWithCooldown(ChatClient.create(nextModel), "configured-model", Duration.ofMinutes(5L), cooldown);
        ProviderUsageSink nextUsageSink = mock(ProviderUsageSink.class);
        SpecFidelityReport nextReport = critique(nextCritic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Another candidate.", List.of("test_x"), nextUsageSink);
        assertThat(nextReport.findings()).hasSize(2).allMatch((SpecFidelityReport.Finding finding) -> finding.kind() == Kind.QUALITY_REVIEW_UNAVAILABLE);
        verify(nextModel, never()).call(any(Prompt.class));
        verifyNoInteractions(nextUsageSink);
    }

    @Test
    void transientRateLimitDoesNotBlockTheSecondReviewPassOrLaterJob() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("HTTP 429 rate_limit_exceeded: too many requests")).thenReturn(jsonResponse("{}"));
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        SpecFidelityCritic critic = criticWithCooldown(ChatClient.create(chatModel), "configured-model", Duration.ofMinutes(5L), inMemoryCooldown());
        SpecFidelityReport firstReport = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"));
        SpecFidelityReport nextReport = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Another candidate.", List.of("test_x"));
        assertThat(firstReport.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
        assertThat(nextReport.findings()).isEmpty();
        verify(chatModel, times(4)).call(any(Prompt.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void reviewerCancellationDuringRateLimitBackoffStopsFurtherProviderCalls(boolean specificationPass) {
        ChatModel chatModel = mock(ChatModel.class);
        AtomicBoolean cancelled = new AtomicBoolean();
        var rateLimit = new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS);
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            cancelled.set(true);
            throw rateLimit;
        });
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        SpecFidelityCritic critic = criticWithModel(ChatClient.create(chatModel), "configured-model");
        critic.setProviderRetryTimingForTests(0, 0);
        ProviderUsageSink usageSink = mock(ProviderUsageSink.class);

        if (specificationPass) {
            critic.reviewSpecification("brief", "specification", usageSink, cancelled::get);
        }
        else {
            critic.critique(UNICODE_BRIEF, "A clean problem statement.", List.of("test_x"), COMPLETE_ARTIFACTS, usageSink, cancelled::get, null, null, null, null);
        }

        verify(chatModel).call(any(Prompt.class));
        verify(usageSink, never()).markUncertain();
        verify(usageSink, never()).accept(any());
    }

    @Test
    void rateLimitRejectionIsRetriedWithinThePassWithoutMarkingUsageUncertain() {
        ChatModel chatModel = mock(ChatModel.class);
        var serverError = new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS);
        when(chatModel.call(any(Prompt.class))).thenThrow(serverError).thenReturn(jsonResponse("{}"));
        when(chatModel.getOptions()).thenReturn(ChatOptions.builder().build());
        SpecFidelityCritic critic = criticWithCooldown(ChatClient.create(chatModel), "configured-model", Duration.ofMinutes(5L), inMemoryCooldown());
        critic.setProviderRetryTimingForTests(0, 0);
        ProviderUsageSink usageSink = mock(ProviderUsageSink.class);

        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "A clean problem statement.", List.of("test_x"), usageSink);

        assertThat(report.findings()).noneMatch((SpecFidelityReport.Finding finding) -> finding.kind() == Kind.QUALITY_REVIEW_UNAVAILABLE);
        verify(usageSink, never()).markUncertain();
    }

    @Test
    void jsonWrappedInHarmonyTokens_isStillParsed() {
        SpecFidelityCritic critic = criticReturning(jsonResponse(
                """
                        <|start|>assistant<|channel|>final<|message|>
                        ```json
                        {"exampleChecks":[],"apiChecks":[],"templateChecks":[{"ownerType":"FixtureType","test":"happy path","targetReached":true,"reason":"the target is reached"}],"mutantChecks":[{"mutant":"CJK input is rejected","killed":true,"reason":"the assertion kills it"}],"uncovered":[{"requirement":"CJK characters","sourceQuote":"CJK characters","reason":"none"}],"contradictions":[],"hiddenRequirements":[],"weakOracle":[],"templateGaps":[],"missingExamples":[],"invented":[],"unrequestedChanges":[],"missingRequestedChanges":[]}
                        ```
                        <|end|>\
                        """));
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Clean statement.", List.of("test_happy"));
        assertThat(report.findings()).hasSize(1);
        assertThat((report.findings().get(0)).requirement()).isEqualTo("CJK characters");
    }

    @Test
    void trivialBrief_stillReviewsTheProducedArtifacts() {
        ScriptedCritic scripted = criticScripted(jsonResponse("{}"));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic, "too short", "Clean statement.", List.of("test_x"));
        assertThat(report.findings()).isEmpty();
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @Test
    void adaptationWithNoChanges_blocksWithoutTrustingTheReviewer() {
        ScriptedCritic scripted = criticScripted(List.of());
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critiqueAdaptation(critic, "Change remove(0).", "# Inventory", List.of("test_x"), "", null);
        assertThat(report.findings()).singleElement()
                .satisfies((SpecFidelityReport.Finding finding) -> assertThat(finding.kind()).isEqualTo(Kind.REQUESTED_ADAPTATION_CHANGE_MISSING));
        assertThat(report.hasBlockingFindings()).isTrue();
        verify(scripted.model(), never()).call(any(Prompt.class));
    }

    @Test
    void adaptationResponseMapsMissingRequestedChangeToBlockingFinding() {
        SpecFidelityCritic critic = criticReturning(jsonResponse(
                "{\"uncovered\":[],\"missingExamples\":[],\"invented\":[],\"unrequestedChanges\":[],\"missingRequestedChanges\":[{\"requirement\":\"reject zero quantities\",\"reason\":\"no validation was added\"}]}"));
        SpecFidelityReport report = critiqueAdaptation(critic, "Reject zero quantities.", "# Inventory", List.of("test_x"), "(no changes)", null);
        assertThat(report.findings()).singleElement().satisfies((SpecFidelityReport.Finding finding) -> {
            assertThat(finding.kind()).isEqualTo(Kind.REQUESTED_ADAPTATION_CHANGE_MISSING);
            assertThat(finding.requirement()).isEqualTo("reject zero quantities");
        });
        assertThat(report.hasBlockingFindings()).isTrue();
    }

    @Test
    void generationIgnoresAdaptationOnlyFields() {
        SpecFidelityCritic critic = criticReturning(jsonResponse(
                "{\"uncovered\":[],\"missingExamples\":[],\"invented\":[],\"unrequestedChanges\":[{\"change\":\"solution added reset()\",\"reason\":\"not requested\"}],\"missingRequestedChanges\":[{\"requirement\":\"change remove()\",\"reason\":\"missing\"}]}"));
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "# Inventory", List.of("test_x"));
        assertThat(report.hasFindings()).isFalse();
    }

    @Test
    void floodOfFindings_isCapped() {
        StringBuilder body = new StringBuilder("{\"uncovered\":[");

        for (int i = 0; i < 100; ++i) {
            body.append(i == 0 ? "" : ",").append("{\"requirement\":\"req").append(i).append("\",\"reason\":\"r\"}");
        }

        body.append("]}");
        SpecFidelityCritic critic = criticReturning(jsonResponse(body.toString()));
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Clean statement.", List.of("test_x"));
        assertThat(report.findings().size()).isLessThanOrEqualTo(12);
    }

    @Test
    void advisoryFindingFlood_cannotDisplaceBlockingAdaptationScopeDrift() {
        StringBuilder body = new StringBuilder("{\"uncovered\":[");

        for (int i = 0; i < 20; ++i) {
            body.append(i == 0 ? "" : ",").append("{\"requirement\":\"req").append(i).append("\",\"reason\":\"r\"}");
        }

        body.append("],\"unrequestedChanges\":[{\"change\":\"solution removed displayName\",\"reason\":\"explicitly preserved\"}],\"missingRequestedChanges\":[]}");
        SpecFidelityCritic critic = criticReturning(jsonResponse(body.toString()));
        SpecFidelityReport report = critiqueAdaptation(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Clean statement.", List.of("test_x"), "- displayName", null);
        assertThat(report.hasBlockingFindings()).isTrue();
        assertThat(report.findings()).hasSizeLessThanOrEqualTo(12);
    }

    @Test
    void contractFindingFlood_cannotDisplaceTheOracleVerdict() {
        StringBuilder contradictions = new StringBuilder();

        for (int i = 0; i < 12; ++i) {
            contradictions.append(i == 0 ? "" : ",").append("{\"requirement\":\"contract ").append(i).append(
                    "\",\"sourceQuote\":\"user-perceived characters\",\"contradicted\":true,\"evidenceArtifact\":\"TEMPLATE: src/Graphemes.java\",\"evidenceQuote\":\"return 0;\",\"reason\":\"statement and test disagree; align both\"}");
        }

        ScriptedCritic scripted = criticScripted(rawResponse("""
                {"exampleChecks":[],"apiChecks":[],
                 "templateChecks":[{"ownerType":"FixtureType","test":"cjk","targetReached":true,"reason":"the assertion reaches the target"}],
                 "contradictions":[%s],"hiddenRequirements":[],"templateGaps":[],"missingExamples":[],"invented":[],
                 "unrequestedChanges":[],"missingRequestedChanges":[]}
                """.formatted(contradictions)), rawResponse(
                """
                        {"mutantChecks":[{"mutant":"return UTF-16 length","killed":false,"sourceQuote":"user-perceived characters","reason":"test/GraphemesTest.java has no surrogate-pair assertion; add one"}],
                         "uncovered":[],"weakOracle":[]}
                        """));
        SpecFidelityCritic critic = scripted.critic();
        SpecFidelityReport report = critique(critic,
                "Implement count_graphemes(s) counting user-perceived characters. It MUST be tested on accented Latin (café), a combining-mark sequence, CJK characters, and at least one emoji.",
                "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null);
        assertThat(report.findings()).hasSizeLessThanOrEqualTo(12).extracting(SpecFidelityReport.Finding::kind).contains(Kind.WEAK_TEST_ORACLE);
        verify(scripted.model(), times(2)).call(any(Prompt.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void continuityReviewSendsPriorEvidenceAndRepairDeltaWithoutCarryingResolvedFindings(boolean hasPreviousReview) {
        ScriptedCritic scripted = criticScripted(rawResponse(COMPLETE_CONTRACT_VERDICT), rawResponse(COMPLETE_ORACLE_VERDICT));
        SpecFidelityReport previous = hasPreviousReview
                ? new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(Kind.WEAK_TEST_ORACLE, "return the UTF-16 length", "no assertion uses a surrogate pair")))
                : SpecFidelityReport.empty();
        String delta = hasPreviousReview ? "--- tests/ExampleTest.java\n+ assertEquals(expected, callAgain());" : null;

        SpecFidelityReport report = scripted.critic().critique(UNICODE_BRIEF, "Count graphemes.", List.of("cjk"), COMPLETE_ARTIFACTS, null, () -> false, previous, null, delta,
                null);

        assertThat(report.findings()).isEmpty();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(scripted.model(), times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues()).allSatisfy(prompt -> {
            if (hasPreviousReview) {
                assertThat(prompt.getContents()).contains("return the UTF-16 length", "no assertion uses a surrogate pair", delta);
            }
            else {
                assertThat(prompt.getContents()).doesNotContain("PREVIOUS REVIEW", "REPAIR DELTA");
            }
        });
    }

    @Test
    void renderForRetryPrompt_foldsFindingsAndIsEmptyWhenNone() {
        SpecFidelityCritic critic = new SpecFidelityCritic(null, objectMapper);
        assertThat(critic.renderForRetryPrompt(SpecFidelityReport.empty())).isEmpty();
        SpecFidelityReport report = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(Kind.UNCOVERED_REQUIREMENT, "CJK", "no CJK test"),
                new SpecFidelityReport.Finding(Kind.UNREQUESTED_ADAPTATION_CHANGE, "solution/Queue.java added clear()", "The feedback did not request it."),
                new SpecFidelityReport.Finding(Kind.MECHANICS_LEAK, "make the tests fail", "leak"),
                new SpecFidelityReport.Finding(Kind.MISSING_WORKED_EXAMPLE, "rollback", "clarify state restoration")));
        String rendered = critic.renderForRetryPrompt(report);
        assertThat(rendered).contains("must fix before saving", "Optional quality improvements", "solution/Queue.java added clear()", "CJK", "no CJK test", "make the tests fail",
                "leak", "clarify state restoration");
    }

    @Test
    void renderForRetryPrompt_includesTheExactEnvironmentValidatedWitness() {
        SpecFidelityCritic critic = new SpecFidelityCritic(null, objectMapper);
        String code = """
                @Test
                void forwardsTheChangedFloor() {
                    assertEquals("B", dispatcher.dispatch(37).getId());
                }
                """;
        String wrongBehavior = "forwards a constant floor instead of the caller's changed floor";
        SpecFidelityReport report = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(Kind.CONTRACT_WITNESS_AVAILABLE,
                "Rule R4 has an executable counterexample witness", "The reference passes and the starter fails. Plausible wrong behavior: " + wrongBehavior + "\n" + code)));

        String rendered = critic.renderForRetryPrompt(report);

        assertThat(rendered).contains("optional quality improvements", "Optional environment-validated contract witness", "Rule R4 has an executable counterexample witness",
                wrongBehavior, code);
    }

    private SpecFidelityCritic detector() {
        return new SpecFidelityCritic(null, objectMapper);
    }

    private static ProviderFailureCooldown inMemoryCooldown() {
        Map<String, Instant> cooldowns = new ConcurrentHashMap<>();
        return new ProviderFailureCooldown() {

            @Override
            public Instant cooldownUntil(String key) {
                return cooldowns.get(key);
            }

            @Override
            public void startCooldown(String key, Instant until) {
                cooldowns.put(key, until);
            }
        };
    }

    @Test
    void messageless_flagsAWhollyBareJvmTestFile() {
        String bare = """
                class FSSizeCalculatorTest {
                  @Test void calc() { assertEquals(600L, new FSSizeCalculator().calculateSize(root)); }
                  @Test void nul() { assertThrows(IllegalArgumentException.class, () -> new FSSizeCalculator().calculateSize(null)); }
                }\
                """;
        List<SpecFidelityReport.Finding> findings = detector().detectMessagelessAssertions(Map.of("test/FSSizeCalculatorTest.java", bare));
        assertThat(findings).hasSize(1);
        assertThat((findings.get(0)).kind()).isEqualTo(Kind.MISSING_FAILURE_MESSAGE);
        assertThat((findings.get(0)).requirement()).isEqualTo("test/FSSizeCalculatorTest.java");
    }

    @ParameterizedTest
    @ValueSource(strings = { "@Test void a() { assertEquals(600L, calc.size(root), \"size must sum every file regardless of depth\"); }",
            "@Test void a() { if (!ok) fail(\"BubbleSort does not sort correctly\"); }",
            "@Test void a() { assertEquals(1, x); } @Test void b() { assertTrue(ok, \"b must hold after push\"); }",
            "static FSNode tree() { return new FSNode(\"root\", List.of()); }" })
    void messagelessAllowsDiagnosticMessagesMixedFilesAndAssertionFreeHelpers(String body) {
        assertThat(detector().detectMessagelessAssertions(Map.of("test/T.java", "class T { " + body + " }"))).isEmpty();
    }

    @Test
    void messageless_doesNotCountACommentedOutMessageAsCoverage() {
        String commented = """
                class T {
                  // assertEquals(1, x, "old message")
                  @Test void a() { assertEquals(1, x); }
                }\
                """;
        List<SpecFidelityReport.Finding> findings = detector().detectMessagelessAssertions(Map.of("test/T.java", commented));
        assertThat(findings).hasSize(1);
    }

    @Test
    void messageless_failsOpenForNonJvmLanguages() {
        String goBare = "func TestReverse(t *testing.T){ if got != want { t.Errorf(\"x\") } }";
        assertThat(detector().detectMessagelessAssertions(Map.of("stringutils_test.go", goBare))).isEmpty();
        assertThat(detector().detectMessagelessAssertions(Map.of("Stack.test.ts", "expect(s.pop()).toBe(1);"))).isEmpty();
    }

    @Test
    void techniqueRules_flagARecursionMandateNoAssertionCanObserve() {
        String spec = "## Rules\n| R1 | `factorial(int n)` returns n!. The implementation **must be recursive** (direct or indirect self-call). |\n";

        assertThat(detector().detectUnenforceableTechniqueRules(spec)).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE);
            assertThat(finding.isBlocking()).as("nothing downstream can repair it, so it blocks publication without scheduling impossible work").isTrue();
            assertThat(finding.requirement()).containsIgnoringCase("must be recursive");
        });
    }

    @Test
    void techniqueRules_discloseANonNormativePedagogicalObjectiveWithoutTurningItIntoOracleWork() {
        String spec = """
                ## Rules
                R1: Return Cold below the lower boundary.

                ## Decision Ledger
                | Decision | Provenance | Why necessary | Observable |
                |---|---|---|---|
                | Require use of if-else | PEDAGOGICAL_OBJECTIVE | Practice branching | Not observable through the public API |
                """;

        assertThat(detector().detectUnenforceableTechniqueRules(spec)).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE);
            assertThat(finding.isBlocking()).isTrue();
            assertThat(finding.requirement()).containsIgnoringCase("require use of if-else");
        });
    }

    @Test
    void techniqueRules_doNotFireOnOrdinaryRulesThatMerelyMentionStreamsOrLoops() {
        // "stream" and "loop" are ordinary domain nouns — an input stream, a self-loop in a graph, a retry loop — and an iteratively refined algorithm mandates no loop.
        String spec = """
                ## Rules
                | R1 | The parser must use the provided input stream and close it. |
                | R2 | Self-loops are not allowed in the dependency graph. |
                | R3 | Retry loops in the client are not allowed; fail fast instead. |
                | R4 | Nested loops in the generated report are not allowed. |
                | R5 | Recursion is not allowed in the grammar of the input language. |
                | R6 | The result must be iteratively refined until it converges. |
                """;

        assertThat(detector().detectUnenforceableTechniqueRules(spec)).isEmpty();
    }

    @Test
    void techniqueRules_catchTheMandateShapesSpecificationsActuallyUse() {
        // Realistic phrasings, including markdown emphasis and words between the verb and the construct.
        for (String rule : List.of("The implementation **must be recursive** (direct or indirect self-call).",
                "Students must implement each method using **pure recursion**; explicit iterative constructs such as `for`, `while` are not allowed.",
                "The total must use a Java **Stream** pipeline (filter, map, reduce).",
                "Each method must be implemented *recursively*; the code may not contain any loop construct.",
                "The implementation must use lambda expressions for the predicate and mapper.", "The method must be recursive and must not use any looping construct.")) {
            assertThat(detector().detectUnenforceableTechniqueRules("## Rules\n" + rule)).as("should flag: %s", rule).isNotEmpty();
        }
    }

    @Test
    void techniqueRules_staySilentOnRulesThatAreObservable() {
        // Delegation is observable through a recording fake, and ordering and validation through ordinary assertions, so none of these may be flagged.
        String spec = """
                ## Rules
                R1: `aggregate` must delegate to the injected PricingPolicy and return its result unchanged.
                R2: Each group must be ordered by amount descending; ties keep encounter order.
                R3: A line with fewer than three fields must be treated as invalid and ignored.
                R4: The method must return an empty map for an empty input list.
                """;

        assertThat(detector().detectUnenforceableTechniqueRules(spec)).isEmpty();
    }

    @Test
    void techniqueRules_reportEachDistinctMandateOnce() {
        String spec = "## Rules\nR1: must be recursive\nR2: must be recursive\nR3: must not use loops\n";

        assertThat(detector().detectUnenforceableTechniqueRules(spec)).hasSize(2);
    }

    @Test
    void techniqueRules_stopAtTheAdvisoryBudgetWhenASpecificationIsFullOfThem() {
        String spec = """
                ## Rules
                R1: The implementation must be recursive.
                R2: The implementation must use a Stream pipeline.
                R3: The implementation must use lambda expressions.
                R4: The implementation must not use loops.
                R5: The implementation must not use recursion.
                R6: The implementation must use a for loop.
                """;

        assertThat(detector().detectUnenforceableTechniqueRules(spec)).hasSize(4);
    }

    // --- Grader-mechanics leak detection ---

    /** Each phrasing the model-free leak scan must catch. Every {@code SpecFidelityCritic#MECHANICS_LEAK_PATTERNS} entry is independently deletable, so each has a row. */
    private static Stream<String> mechanicsLeakPhrasings() {
        return Stream.of("Raise NotImplementedError from the stub.", "The starter contains todo!() where your code goes.", "These make the tests fail until you implement it.",
                "Note that the template must fail every test before you start.", "Use the exact test name reported below.",
                "The mismatch is reported by the test runner as a failure.", "The report is generated by the test suite after each push.",
                "The stub lives in the template file you were given.");
    }

    @ParameterizedTest
    @MethodSource("mechanicsLeakPhrasings")
    void mechanicsLeak_isFlaggedInTheStudentFacingStatement(String statement) {
        SpecFidelityReport report = critique(detector(), UNICODE_BRIEF, statement, List.of("test_x"), COMPLETE_ARTIFACTS, null);

        assertThat(report.findings()).as("%s describes how the exercise is rigged for grading, not the task", statement)
                .anySatisfy(finding -> assertThat(finding.kind()).isEqualTo(Kind.MECHANICS_LEAK));
    }

    /** Near misses that share vocabulary with a leak but describe the task, so flagging them would attach noise to ordinary statements. */
    private static Stream<String> mechanicsLeakNearMisses() {
        return Stream.of("Your tests must fail fast on invalid input.", "Return the template string that the caller supplied.",
                "The runner reports each shipment by name in the generated manifest.");
    }

    @ParameterizedTest
    @MethodSource("mechanicsLeakNearMisses")
    void mechanicsLeak_staysSilentOnTaskProseThatMerelySharesItsVocabulary(String statement) {
        SpecFidelityReport report = critique(detector(), UNICODE_BRIEF, statement, List.of("test_x"), COMPLETE_ARTIFACTS, null);

        assertThat(report.findings()).as("%s describes the task, not the grading rig", statement).noneSatisfy(finding -> assertThat(finding.kind()).isEqualTo(Kind.MECHANICS_LEAK));
    }

    @Test
    void techniqueRules_emptyWithoutASpecification() {
        assertThat(detector().detectUnenforceableTechniqueRules(null)).isEmpty();
        assertThat(detector().detectUnenforceableTechniqueRules("   ")).isEmpty();
    }

    // --- Contract witnesses ---

    private static final String SPEC_WITH_RULES = "## Rules\n| ID | Rule |\n| R1 | A negative salary makes the record invalid. |\n";

    private List<ContractWitness> witnessesFrom(String body) {
        return criticReturning(rawResponse(body)).authorContractWitnesses(SPEC_WITH_RULES, "", "class RosterParserTest { }", "class RosterParser { }", null, () -> false);
    }

    private List<ContractWitness> witnessesFrom(String body, String testSources) {
        return criticReturning(rawResponse(body)).authorContractWitnesses(SPEC_WITH_RULES, "", testSources, "class RosterParser { }", null, () -> false);
    }

    @Test
    void contractWitnessContextMakesStudentCreatedTypesExplicitlyReflectionOnly() {
        assertThat(ContractWitnessAuthor.renderTemplateOwnership(Map.of("Elevator", "given", "ElevatorDispatcher", "student-creates")))
                .contains("Elevator: given — present in the starter").contains("ElevatorDispatcher: student-creates — ABSENT from the starter")
                .contains("reflection/dynamic-proxy");
    }

    @Test
    void contractWitnessOwnershipUsesTheSameCanonicalStatusAsTheSpecGate() {
        assertThat(SpecFidelityCritic.designTemplateStatuses("""
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `ElevatorDispatcher` | dispatches | **student‑creates** |
                """)).containsEntry("ElevatorDispatcher", "student-creates");
    }

    @Test
    void authorContractWitnesses_parsesTheRuleNameAndMethod() {
        List<ContractWitness> witnesses = witnessesFrom("""
                {"witnesses":[{"rule":"R1","testName":"testWitnessNegativeSalary",
                 "code":"@Test\\nvoid testWitnessNegativeSalary() { assertEquals(0, parse(\\"a|b|-5\\"), \\"negative is invalid\\"); }",
                 "wrongBehavior":"accepts negative salary records"}]}
                """);

        assertThat(witnesses).singleElement().satisfies(witness -> {
            assertThat(witness.ruleId()).isEqualTo("R1");
            assertThat(witness.testName()).isEqualTo("testWitnessNegativeSalary");
            assertThat(witness.code()).contains("void testWitnessNegativeSalary()");
            assertThat(witness.wrongBehavior()).isEqualTo("accepts negative salary records");
        });
    }

    @Test
    void authorContractWitnessesCannotReportSuccessWhenEveryProbeCallsASuiteLocalHelper() {
        String testSources = """
                class ReservationPlannerTest {
                    private static Interval i(int start, int end) { return new Interval(start, end); }
                    private static void assertIntervalsEqual(Object expected, Object actual) { assertEquals(expected, actual); }
                }
                """;

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> witnessesFrom("""
                {"witnesses":[{"rule":"R1","testName":"testWitnessNegativeSalary",
                 "code":"@Test\\nvoid testWitnessNegativeSalary() { assertIntervalsEqual(i(1, 2), i(1, 2)); }",
                 "wrongBehavior":"accepts negative salary records"}]}
                """, testSources)).withMessageContaining("no admissible executable witness");
    }

    private static Stream<String> invalidWitnesses() {
        return Stream.of("""
                {"witnesses":[{"rule":"R1","testName":"testWitnessNegativeSalary",
                 "code":"@Test\\nvoid testWitnessNegativeSalary() { assertEquals(0, parse(\\"a|b|-5\\"), \\"negative is invalid\\"); }"}]}
                """, """
                {"witnesses":[{"rule":"R1","testName":"testClaimedName","code":"@Test\\nvoid testActualDifferentName() { assertTrue(true, \\"x\\"); }",
                 "wrongBehavior":"does the wrong thing"}]}
                """, """
                {"witnesses":[{"rule":"R1","testName":"testClaimedName",
                 "code":"@Test\\nvoid actual() { assertEquals(1, 1, \\"see testClaimedName\\"); } // testClaimedName",
                 "wrongBehavior":"does the wrong thing"}]}
                """, """
                {"witnesses":[{"rule":"R1","testName":"testWitnessEmpty","code":"@Test\\nvoid testWitnessEmpty() { new RosterParser().formatRoster(\\"a\\"); }",
                 "wrongBehavior":"accepts an invalid record"}]}
                """, """
                {"witnesses":[{"rule":"R999","testName":"testWitnessInvented","code":"@Test\\nvoid testWitnessInvented() { assertEquals(1, 1, \\"invented\\"); }",
                 "wrongBehavior":"violates an invented rule"}]}
                """);
    }

    @ParameterizedTest
    @MethodSource("invalidWitnesses")
    void authorContractWitnessesRejectsMissingRationaleMismatchedNamesVacuousTestsAndInventedRules(String response) {
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> witnessesFrom(response)).withMessageContaining("no admissible executable witness");
    }

    @Test
    void authorContractWitnesses_dropsDuplicateAndIncompleteEntries() {
        List<ContractWitness> witnesses = witnessesFrom("""
                {"witnesses":[
                 {"rule":"R1","testName":"testWitnessA","code":"@Test\\nvoid testWitnessA() { assertEquals(1, 1, \\"a\\"); }","wrongBehavior":"wrong A"},
                 {"rule":"R1","testName":"testWitnessA","code":"@Test\\nvoid testWitnessA() { assertEquals(1, 1, \\"a\\"); }","wrongBehavior":"wrong A"},
                 {"rule":"R1","testName":"","code":"@Test\\nvoid testWitnessB() { assertEquals(1, 1, \\"b\\"); }","wrongBehavior":"wrong B"},
                 {"rule":null,"testName":"testWitnessC","code":"@Test\\nvoid testWitnessC() { assertEquals(1, 1, \\"c\\"); }","wrongBehavior":"wrong C"}]}
                """);

        assertThat(witnesses).extracting(ContractWitness::testName).containsExactly("testWitnessA");
    }

    @Test
    void authorContractWitnesses_capsTheBudgetBecauseEachWitnessCostsAValidatingBuild() {
        String entries = java.util.stream.IntStream.range(0, 6).mapToObj(index -> "{\"rule\":\"R1\",\"testName\":\"testWitness" + index + "\",\"code\":\"@Test\\nvoid testWitness"
                + index + "() { assertEquals(1, 1, \\\"w\\\"); }\",\"wrongBehavior\":\"wrong " + index + "\"}").collect(java.util.stream.Collectors.joining(","));

        assertThat(witnessesFrom("{\"witnesses\":[" + entries + "]}")).hasSize(4);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "   ", "I could not find any uncovered rules.", "{", "{}", "null", "{\"witnesses\":null}" })
    void authorContractWitnesses_reportsAnUnavailableResponse(String response) {
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> witnessesFrom(response));
    }

    @Test
    void contractWitnessProviderFailureReachesTheExecutableReviewBoundary() {
        ReviewerClient reviewer = mock(ReviewerClient.class);
        when(reviewer.configured()).thenReturn(true);
        IllegalStateException failure = new IllegalStateException("provider unavailable");
        when(reviewer.call(anyString(), anyString(), any(), any(), anyInt())).thenThrow(failure);
        ContractWitnessAuthor author = new ContractWitnessAuthor(reviewer, JsonMapper.builder().build());

        assertThatExceptionOfType(IllegalStateException.class)
                .isThrownBy(() -> author.authorContractWitnesses(SPEC_WITH_RULES, "", "class Test {}", "class Solution {}", Map.of(), null, () -> false)).isSameAs(failure);
    }

    @Test
    void authorContractWitnessesReportsAnExplicitEmptyArrayAsUnavailable() {
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> witnessesFrom("{\"witnesses\":[]}")).withMessageContaining("no admissible executable witness");
    }

    @Test
    void authorContractWitnesses_authorsNothingWhenCancelled() {
        SpecFidelityCritic critic = criticReturning(rawResponse(
                "{\"witnesses\":[{\"rule\":\"R1\",\"testName\":\"testW\",\"code\":\"@Test void testW() { assertEquals(1, 1, \\\"w\\\"); }\",\"wrongBehavior\":\"wrong\"}]}"));

        assertThat(critic.authorContractWitnesses(SPEC_WITH_RULES, "", "class T { }", "class S { }", null, () -> true)).isEmpty();
    }

    @Test
    void referenceWitnessAdjudicationRequiresGroundedIndependentSupportBeforeRepair() {
        ContractWitness witness = new ContractWitness("R1", "extremeDistance", "@Test void extremeDistance() { assertEquals(\"zero\", choose()); }",
                "subtracts int floors before widening");
        ContractWitnessOutcome failure = new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED,
                "extremeDistance expected zero but was minimum");
        SpecFidelityCritic critic = criticReturning(rawResponse("""
                {"outcomes":[{"testName":"extremeDistance","verdict":"SUPPORTED_REFERENCE_DEFECT",
                "sourceQuote":"R1 accepts every int floor and chooses the mathematically nearest elevator.",
                "reason":"MIN_VALUE to MAX_VALUE overflows int subtraction, so the observed minimum-floor choice is not mathematically nearest."}]}
                """));

        SpecFidelityCritic.ReferenceWitnessReview review = critic.adjudicateReferenceWitnesses(
                "## Rules\nR1 accepts every int floor and chooses the mathematically nearest elevator.", "class NearestStrategy {}", List.of(failure), null, () -> false);

        assertThat(review.supportedWitnesses()).containsExactly(witness);
        assertThat(review.findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.CONTRACT_CONTRADICTION);
            assertThat(finding.detail()).contains("extremeDistance", "environment", "R1 accepts every int floor");
        });
    }

    @Test
    void referenceWitnessAdjudicationCannotRepairFromAnInvalidOrUngroundedWitness() {
        ContractWitness witness = new ContractWitness("R1", "invented", "@Test void invented() { assertEquals(7, choose()); }", "returns another value");
        ContractWitnessOutcome failure = new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "invented expected 7 but was 3");
        SpecFidelityCritic critic = criticReturning(rawResponse("""
                {"outcomes":[{"testName":"invented","verdict":"INVALID_WITNESS","sourceQuote":"",
                "reason":"The specification never requires the arbitrary value seven."}]}
                """));

        SpecFidelityCritic.ReferenceWitnessReview review = critic.adjudicateReferenceWitnesses("## Rules\nR1 returns a selected value.", "class Selector {}", List.of(failure),
                null, () -> false);

        assertThat(review.findings()).isEmpty();
        assertThat(review.supportedWitnesses()).isEmpty();
        assertThat(review.invalidWitnesses()).containsExactly(witness);
        assertThat(review.unresolvedReferenceWitnesses()).isEmpty();
    }

    @Test
    void malformedReferenceWitnessAdjudicationFailsClosed() {
        ContractWitness witness = new ContractWitness("R1", "boundary", "@Test void boundary() { assertTrue(check()); }", "rejects a legal boundary");
        ContractWitnessOutcome failure = new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "boundary failed");
        SpecFidelityCritic critic = criticReturning(rawResponse("{\"outcomes\":[]}"));

        SpecFidelityCritic.ReferenceWitnessReview review = critic.adjudicateReferenceWitnesses("## Rules\nR1 accepts the boundary.", "class Checker {}", List.of(failure), null,
                () -> false);

        assertThat(review.supportedWitnesses()).isEmpty();
        assertThat(review.unresolvedReferenceWitnesses()).containsExactly(witness);
        assertThat(review.findings()).singleElement().satisfies(finding -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
    }

    @Test
    void referenceWitnessInvalidationWithoutRationaleFailsClosedAndRemainsUnresolved() {
        ContractWitness witness = new ContractWitness("R1", "boundary", "@Test void boundary() { assertTrue(check()); }", "rejects a legal boundary");
        ContractWitnessOutcome failure = new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "boundary failed");
        SpecFidelityCritic critic = criticReturning(
                rawResponse("{\"outcomes\":[{\"testName\":\"boundary\",\"verdict\":\"INVALID_WITNESS\",\"sourceQuote\":\"\",\"reason\":\"\"}]}"));

        SpecFidelityCritic.ReferenceWitnessReview review = critic.adjudicateReferenceWitnesses("## Rules\nR1 accepts the boundary.", "class Checker {}", List.of(failure), null,
                () -> false);

        assertThat(review.invalidWitnesses()).isEmpty();
        assertThat(review.unresolvedReferenceWitnesses()).containsExactly(witness);
        assertThat(review.findings()).singleElement().satisfies(finding -> assertThat(finding.kind()).isEqualTo(Kind.QUALITY_REVIEW_UNAVAILABLE));
    }

    @Test
    void positiveWitnessRequiresIndependentContractAndOwnershipApprovalBeforeAdoption() {
        String specification = """
                ## Rules
                R1 returns the selected value for every valid input.

                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `Selector` | selects a value | stubbed |
                """;
        ContractWitness witness = new ContractWitness("R1", "selectsValidValue", "@Test void selectsValidValue() { assertEquals(3, new Selector().choose(3)); }",
                "returns an unrelated value");
        ContractWitnessOutcome outcome = new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED,
                "reference passed; starter assertion failed");
        SpecFidelityCritic critic = criticReturning(rawResponse("""
                {"outcomes":[{"testName":"selectsValidValue","verdict":"SUPPORTED_GRADING_WITNESS",
                "sourceQuote":"R1 returns the selected value for every valid input.","ownerType":"Selector",
                "reason":"The legal input 3 must remain the selected value, and Selector is student-owned."}]}
                """));

        SpecFidelityCritic.ReferenceWitnessReview review = critic.adjudicateReferenceWitnesses(specification, "class Selector {}", List.of(outcome), null, () -> false);

        assertThat(review.adoptableWitnesses()).containsExactly(witness);
        assertThat(review.unresolvedAdoptionWitnesses()).isEmpty();
        assertThat(review.findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.CONTRACT_WITNESS_AVAILABLE);
            assertThat(finding.detail()).contains("R1 returns the selected value", "student-owned type Selector", witness.code());
            assertThat(finding.isBlocking()).isFalse();
        });
    }

    @Test
    void positiveWitnessCannotBeApprovedAgainstAGivenType() {
        String specification = """
                ## Rules
                R1 returns the selected value for every valid input.

                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | `Selector` | supplied utility | given |
                """;
        ContractWitness witness = new ContractWitness("R1", "selectsValidValue", "@Test void selectsValidValue() { assertEquals(3, new Selector().choose(3)); }",
                "returns an unrelated value");
        ContractWitnessOutcome outcome = new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED,
                "reference passed; starter assertion failed");
        SpecFidelityCritic critic = criticReturning(rawResponse("""
                {"outcomes":[{"testName":"selectsValidValue","verdict":"SUPPORTED_GRADING_WITNESS",
                "sourceQuote":"R1 returns the selected value for every valid input.","ownerType":"Selector",
                "reason":"The assertion follows from R1."}]}
                """));

        SpecFidelityCritic.ReferenceWitnessReview review = critic.adjudicateReferenceWitnesses(specification, "class Selector {}", List.of(outcome), null, () -> false);

        assertThat(review.adoptableWitnesses()).isEmpty();
        assertThat(review.unresolvedAdoptionWitnesses()).containsExactly(witness);
        assertThat(review.findings()).isEmpty();
    }

    @Test
    void unavailablePositiveWitnessReviewDoesNotTurnAnOptionalProposalIntoABlocker() {
        ContractWitness witness = new ContractWitness("R1", "selectsValidValue", "@Test void selectsValidValue() { assertEquals(3, choose(3)); }", "returns an unrelated value");
        ContractWitnessOutcome outcome = new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED,
                "reference passed; starter assertion failed");
        SpecFidelityCritic critic = criticReturning(rawResponse("{\"outcomes\":[]}"));

        SpecFidelityCritic.ReferenceWitnessReview review = critic.adjudicateReferenceWitnesses("## Rules\nR1 returns the selected value.", "class Selector {}", List.of(outcome),
                null, () -> false);

        assertThat(review.adoptableWitnesses()).isEmpty();
        assertThat(review.unresolvedAdoptionWitnesses()).containsExactly(witness);
        assertThat(review.findings()).isEmpty();
    }

    @Test
    void forSettings_preservesTheProfilesModelReasoningAndSamplingOptions() {
        ChatModel model = mock(ChatModel.class);
        LlmChatOptions defaults = LlmChatOptions.builder().model("deployment-model").reasoningEffort("high").temperature(0.9).topP(0.95).verbosity("high").build();
        when(model.getOptions()).thenReturn(defaults);
        when(model.call(any(Prompt.class))).thenReturn(jsonResponse("{\"complete\": true, \"findings\": []}"));
        SpecFidelityCritic critic = new SpecFidelityCritic(ChatClient.create(model), objectMapper, new PromptTemplates(), "deployment-model", Duration.ZERO,
                ProviderFailureCooldown.disabled(), 128_000, defaults);
        HyperionGenerationSettings settings = new HyperionGenerationSettings("thorough", "Thorough", 90, Duration.ofMinutes(60), 6_000_000L, true, "CONTINUOUS", 96_000,
                "testpreset",
                LlmChatOptions.builder().model("thorough-model").reasoningEffort("low").temperature(0.2).topP(0.7).verbosity("low").maxCompletionTokens(20_000).build(), false,
                true);

        critic.forSettings(settings).reviewSpecification("brief", "specification", null, () -> false);

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, atLeastOnce()).call(prompts.capture());
        assertThat(prompts.getAllValues()).isNotEmpty().allSatisfy(prompt -> {
            LlmChatOptions options = (LlmChatOptions) prompt.getOptions();
            assertThat(options.getModel()).isEqualTo("thorough-model");
            assertThat(options.getReasoningEffort()).isEqualTo("low");
            assertThat(options.getTemperature()).isEqualTo(0.2);
            assertThat(options.getTopP()).isEqualTo(0.7);
            assertThat(options.getVerbosity()).isEqualTo("low");
            assertThat(options.getMaxCompletionTokens()).isPositive().isLessThanOrEqualTo(20_000);
            assertThat(options.getMaxTokens()).isNull();
        });
    }

    @Test
    void forSettings_withDeploymentDefaultSettings_reusesTheSharedCritic() {
        SpecFidelityCritic critic = criticReturning(jsonResponse("{\"complete\": true, \"findings\": []}"));
        HyperionGenerationSettings deploymentDefault = new HyperionGenerationSettings("", null, 60, Duration.ofMinutes(45), 3_000_000L, true, "CONTINUOUS", 128_000, "testpreset",
                null, true, false);

        assertThat(critic.forSettings(deploymentDefault)).isSameAs(critic);
        assertThat(critic.forSettings(null)).isSameAs(critic);
    }

    @Test
    void criticModelId_comesFromTheChatModelBeanRatherThanTheRawProperty() {
        // Reading a model property separately let a deployment that configured its model anywhere else review with a different model than it authored with.
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(LlmChatOptions.builder().model("bean-model").build());
        when(chatModel.call(any(Prompt.class))).thenReturn(jsonResponse("{\"complete\": true, \"findings\": []}"));

        SpecFidelityCritic critic = new SpecFidelityCritic(ChatClient.create(chatModel), objectMapper, new PromptTemplates(), "bean-model", Duration.ZERO,
                ProviderFailureCooldown.disabled(), 128_000, List.of(chatModel));
        critic.reviewSpecification("brief", "specification", null, () -> false);

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, atLeastOnce()).call(prompts.capture());
        assertThat(prompts.getAllValues()).isNotEmpty().allSatisfy(prompt -> assertThat(prompt.getOptions().getModel()).isEqualTo("bean-model"));
    }

    @Test
    void anAbsentWitnessReplyGetsOneCorrectionWithoutCertifyingAnEmptyReview() {
        ReviewerClient reviewer = mock(ReviewerClient.class);
        when(reviewer.configured()).thenReturn(true);
        when(reviewer.call(anyString(), anyString(), any(), any(), anyInt())).thenReturn(null, """
                {"witnesses":[{"rule":"R1","testName":"testBoundary","code":"@Test void testBoundary() { assertEquals(1, 1); }","wrongBehavior":"An incorrect boundary"}]}
                """);
        ContractWitnessAuthor author = new ContractWitnessAuthor(reviewer, JsonMapper.builder().build());
        assertThat(author.authorContractWitnesses(SPEC_WITH_RULES, "", "class Test {}", "class Solution {}", Map.of(), null, () -> false)).extracting(ContractWitness::testName)
                .containsExactly("testBoundary");
        verify(reviewer, times(2)).call(anyString(), anyString(), any(), any(), anyInt());
    }

}
