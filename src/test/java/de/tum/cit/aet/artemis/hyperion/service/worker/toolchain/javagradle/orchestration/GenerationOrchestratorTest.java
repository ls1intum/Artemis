package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

import tools.jackson.databind.json.JsonMapper;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;
import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief.Mode;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationProgress.RepairRound;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopResult;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopRunner;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.HyperionGenerationSettings;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.FakeInteractiveSandbox;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.RepositoryRole;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.AgentSystemPrompt;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.AgentTranscriptWriter;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.GenerationStage;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.SandboxAgentTools;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.BriefLearningGoals;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.ContractWitness;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.SemanticMutant;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.SpecFidelityCritic;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.ApprovedSpecRegistry;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.ContractWitnessOutcome;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.DifferentialVerifier;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SeededStructuralTests;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SemanticMutantOutcome;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StageChecks;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StructuralOracleSeeder;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.VerificationRequest;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.GenerationWorkspace;

class GenerationOrchestratorTest {

    private static SeededStructuralTests structuralTests(String... names) {
        return new SeededStructuralTests(Set.of(names), Map.of("test/de/tum/cit/aet/artemis/TrustedStructuralTest.java", "// server-owned test fixture"));
    }

    private static final int MAX_MECHANICAL_ATTEMPTS = GenerationAttemptLoop.MAX_MECHANICAL_ATTEMPTS;

    private InteractiveSandbox sandbox;

    private AgentLoopRunner agentLoopRunner;

    private DifferentialVerifier verifier;

    private StructuralOracleSeeder structuralOracleSeeder;

    private SpecFidelityCritic specFidelityCritic;

    private GenerationWorkspace workspace;

    private AgentSystemPrompt systemPromptService;

    private StagedGenerationRunner stagedGenerationRunner;

    private StageChecks stageCheckService;

    private GenerationOrchestrator service;

    private GenerationInput exercise;

    private Map<String, String> testsHarness;

    private static final WorkspaceSnapshot SEED = new WorkspaceSnapshot(List.of());

    private static final String JOB_ID = "job-1";

    private static final String SESSION_ID = "session-abc";

    @BeforeEach
    void setUp() throws IOException {
        testsHarness = new HashMap<>();
        for (String path : List.of("build.gradle", "gradle/AresReservedPackages.gradle", "SecurityPolicy.yaml")) {
            testsHarness.put(path, new ClassPathResource("templates/java/test/gradle/projectTemplate/" + path).getContentAsString(StandardCharsets.UTF_8));
        }
        sandbox = mock(InteractiveSandbox.class);
        workspace = mock(GenerationWorkspace.class);
        agentLoopRunner = mock(AgentLoopRunner.class);
        verifier = mock(DifferentialVerifier.class);
        systemPromptService = mock(AgentSystemPrompt.class);
        structuralOracleSeeder = mock(StructuralOracleSeeder.class);
        specFidelityCritic = mock(SpecFidelityCritic.class);
        stagedGenerationRunner = mock(StagedGenerationRunner.class);
        when(stagedGenerationRunner.withTurnLimit(anyInt())).thenReturn(stagedGenerationRunner);
        stageCheckService = mock(StageChecks.class);

        when(sandbox.createSession()).thenReturn(SESSION_ID);
        when(systemPromptService.build(any(), any())).thenReturn("SYSTEM_PROMPT");
        AtomicInteger defaultExtraction = new AtomicInteger();
        when(workspace.extractRepository(any(), anyString(), any(), any())).thenAnswer(invocation -> invocation.getArgument(2) == RepositoryRole.SOLUTION
                ? new GenerationWorkspace.RepositoryExtraction(Map.of("src/Attempt.java", "attempt " + defaultExtraction.incrementAndGet()), false)
                : new GenerationWorkspace.RepositoryExtraction(Map.of(), false));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("PROBLEM STATEMENT");
        when(workspace.seedWorkspace(any(), anyString(), any(), any(), any(), anyBoolean()))
                .thenReturn(new GenerationWorkspace.WorkspaceSeed(testsHarness, Map.of(), Map.of(), Map.of()));
        // Fixtures below explicitly control whether an existing statement is authoritative.
        when(systemPromptService.isAuthoritativeProblemStatement(any())).thenAnswer(invocation -> {
            String statement = ((GenerationInput) invocation.getArgument(0)).problemStatement();
            return statement != null && statement.strip().length() >= 40;
        });
        when(verifier.checkBuildEnvironment(any(), anyString(), any())).thenReturn(Optional.empty());
        when(structuralOracleSeeder.seedIfStructuralDiff(any(), anyString(), any())).thenReturn(SeededStructuralTests.EMPTY);
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());
        SpecFidelityCritic renderingDelegate = new SpecFidelityCritic(null, JsonMapper.builder().build(), null, "test-model", java.time.Duration.ofMinutes(5), null, 128_000,
                List.of());
        when(specFidelityCritic.renderForRetryPrompt(any())).thenAnswer(invocation -> renderingDelegate.renderForRetryPrompt(invocation.getArgument(0)));

        service = newService();

        exercise = mock(GenerationInput.class);
        when(exercise.id()).thenReturn(42L);
    }

    private GenerationOrchestrator newService() {
        return newService(false);
    }

    private GenerationOrchestrator newService(boolean stagedGenerationEnabled) {
        return new GenerationOrchestrator(sandbox, workspace, agentLoopRunner, verifier, systemPromptService, structuralOracleSeeder, specFidelityCritic, 100, 6,
                stagedGenerationRunner, stagedGenerationEnabled, stageCheckService, new AgentTranscriptWriter(""), new ApprovedSpecRegistry());
    }

    @Test
    void aReviewerOutageCannotEraseAKnownSourceStartingStateMismatch() {
        String brief = "Add a constructor to the existing class that had none.";
        ApprovedSpecRegistry registry = new ApprovedSpecRegistry();
        registry.rememberLearningGoals(SESSION_ID,
                new BriefLearningGoals(brief, List.of(new BriefLearningGoals.Goal("G1", brief, BriefLearningGoals.ConstructorBaseline.NO_EXPLICIT_CONSTRUCTORS))));
        GenerationOrchestrator orchestrator = new GenerationOrchestrator(sandbox, workspace, agentLoopRunner, verifier, systemPromptService, structuralOracleSeeder,
                specFidelityCritic, 100, 6, stagedGenerationRunner, true, stageCheckService, new AgentTranscriptWriter(""), registry);
        String specification = """
                ## Design
                | Type | Template status |
                | --- | --- |
                | Counter | stubbed |
                ## Public API
                ```java
                public class Counter { public Counter(int value); }
                ```
                """;

        var result = orchestrator.preserveBriefScaffolding(SpecFidelityReport.qualityReviewUnavailable("Reviewer unavailable"), SESSION_ID, specification, Map.of(), null);

        assertThat(result.findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE,
                SpecFidelityReport.Kind.SPECIFICATION_REVIEW_FINDING);
    }

    private static AgentLoopRunner.AgentLoopSession loopSession(AgentLoopResult result) {
        return new AgentLoopRunner.AgentLoopSession(result, List.of());
    }

    private static AgentLoopResult completed() {
        return new AgentLoopResult(AgentLoopResult.Status.COMPLETED, 3, "done");
    }

    private static VerificationResult accepted() {
        return new VerificationResult(true, true, true, 5, List.of());
    }

    private static VerificationResult rejected(String reason) {
        return new VerificationResult(false, false, true, 5, List.of(reason));
    }

    private GenerationOutcome generate(BooleanSupplier cancelled) {
        return service.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, cancelled, null, null, null, null, null, _ -> {
        }, _ -> {
        });
    }

    @Test
    void destroyingSessionForgetsFrozenStructuralOracle() {
        service.destroyQuietly(null, SESSION_ID);

        verify(structuralOracleSeeder).forget(SESSION_ID);
    }

    /** Without a non-empty TEMPLATE baseline, "could not be read" and "legitimately produced nothing" are the same empty map and the extraction-failed guard is unobservable. */
    private void seedNonEmptyTemplateBaseline() {
        when(workspace.seedWorkspace(any(), anyString(), any(), any(), any(), anyBoolean()))
                .thenReturn(new GenerationWorkspace.WorkspaceSeed(testsHarness, Map.of(), Map.of(RepositoryRole.TEMPLATE, Map.of("src/Given.java", "class Given {}")), Map.of()));
    }

    private void makeSolutionChangeOnEachExtraction() {
        AtomicInteger extraction = new AtomicInteger();
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.SOLUTION), any()))
                .thenAnswer(invocation -> new GenerationWorkspace.RepositoryExtraction(Map.of("src/Attempt.java", "attempt " + extraction.incrementAndGet()), false));
    }

    private void makeAllExtractionsEmpty() {
        when(workspace.extractRepository(any(), anyString(), any(), any())).thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of(), false));
    }

    @Test
    void rejectedThenAccepted_feedsReportIntoNextPromptAndAccepts() {
        makeSolutionChangeOnEachExtraction();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("template unexpectedly passed all tests"),
                accepted());

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).as("the second, accepted attempt yields an accepted outcome").isTrue();

        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), promptCaptor.capture(), any(), anyInt(), any(), any(), any());
        List<String> prompts = promptCaptor.getAllValues();
        assertThat(prompts.get(0)).as("the first prompt carries the instructor's source requirements without a model-invented intermediary").contains("PRIMARY SOURCE REQUIREMENTS",
                "Build a bubble sort exercise.");
        assertThat(prompts.get(1)).as("the second prompt carries the verifier's rejection report so the agent can fix exactly those issues")
                .contains("template unexpectedly passed all tests", "rejected by the differential verifier", "PRIMARY SOURCE REQUIREMENTS", "Build a bubble sort exercise.")
                .contains("smallest coherent repair");
    }

    @Test
    void buildEnvironmentFailureStopsBeforeTheFirstProviderAttempt() {
        when(verifier.checkBuildEnvironment(sandbox, SESSION_ID, exercise)).thenReturn(Optional.of("The sandbox image is not offline-ready."));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.ENVIRONMENT_UNAVAILABLE);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.ERROR);
        assertThat(outcome.errorMessage()).contains("not offline-ready");

        verify(agentLoopRunner, never()).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        verify(sandbox).destroySession(SESSION_ID);
    }

    @ParameterizedTest
    @MethodSource("unsupportedHarnesses")
    void unsupportedHarnessStopsBeforeReadinessOrAuthoring(Mode mode, String dependency) {
        service = newService(true);
        Map<String, String> unsupportedHarness = new HashMap<>(testsHarness);
        if (dependency.isEmpty()) {
            unsupportedHarness.remove("build.gradle");
        }
        else {
            unsupportedHarness.put("build.gradle", "dependencies {\n    testImplementation '" + dependency + "'\n}\napply from: 'gradle/AresReservedPackages.gradle'\n");
        }
        when(workspace.seedWorkspace(any(), anyString(), any(), any(), any(), anyBoolean()))
                .thenReturn(new GenerationWorkspace.WorkspaceSeed(unsupportedHarness, Map.of(), Map.of(), Map.of()));

        GenerationOutcome outcome = service.generate(exercise, SEED, "Build an exercise.", JOB_ID, mode, () -> false, null, null, null, null, null, _ -> {
        }, _ -> {
        });

        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.ENVIRONMENT_UNAVAILABLE);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.ERROR);
        assertThat(outcome.errorMessage()).contains("Ares 2", "Migrate the exercise harness manually", "does not change build dependencies");
        assertThat(outcome.isMechanicallyVerified()).isFalse();
        verify(workspace, never()).stageBuildReadinessFixture(any(), anyString(), any());
        verify(verifier, never()).checkBuildEnvironment(any(), anyString(), any());
        verify(agentLoopRunner, never()).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verifyNoInteractions(stagedGenerationRunner);
        verify(systemPromptService, never()).build(any(), any());
        verify(sandbox).destroySession(SESSION_ID);
    }

    private static Stream<Arguments> unsupportedHarnesses() {
        return Stream.of(Mode.GENERATE, Mode.ADAPT).flatMap(
                mode -> Stream.of("de.tum.in.ase:artemis-java-test-sandbox:1.15.0", "org.junit.jupiter:junit-jupiter:6.1.3", "").map(dependency -> Arguments.of(mode, dependency)));
    }

    @Test
    void buildEnvironmentFixtureStagingFailureStopsBeforeTheFirstProviderAttempt() {
        doThrow(new IllegalStateException("Could not create /opt/aiworker-readiness-fixture; Authorization: Bearer secret-value " + "details ".repeat(1_000))).when(workspace)
                .stageBuildReadinessFixture(sandbox, SESSION_ID, exercise);
        Logger logger = (Logger) LoggerFactory.getLogger(GenerationOrchestrator.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            GenerationOutcome outcome = generate(() -> false);
            assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.ERROR);
            assertThat(outcome.errorMessage()).contains("could not be prepared", "authoring agent was not started").doesNotContain("secret-value");

            assertThat(appender.list).hasSize(1);
            assertThat(appender.list.getFirst().getFormattedMessage()).contains("Could not create /opt/aiworker-readiness-fixture", "[REDACTED]", "[truncated]")
                    .doesNotContain("secret-value").hasSizeLessThanOrEqualTo(4_500);
        }
        finally {
            logger.detachAppender(appender);
        }

        verify(agentLoopRunner, never()).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier, never()).checkBuildEnvironment(any(), anyString(), any());
        verify(sandbox).destroySession(SESSION_ID);
    }

    @Test
    void acceptedOnFirstAttempt_runsAgentExactlyOnce() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(agentLoopRunner, times(1)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier, times(1)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void stagedGenerationEnabled_generateJava_delegatesToStagedGenerationRunnerInsteadOfTheSingleAgentLoopCall() {
        GenerationOrchestrator stagedService = newService(true);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());

        GenerationOutcome outcome = stagedService.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(stagedGenerationRunner, times(1)).run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(),
                anyBoolean(), any(), any());
        verify(agentLoopRunner, never()).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void terminalDraftKeepsTheExecutedDefectFromItsSelectedCheckpoint(boolean redesignFails) {
        var stagedService = newService(true);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        var survivor = SemanticMutant.printedTranscript("src/Attempt.java", "attempt 1", "print only", "Attempt");
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(survivor, SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE)));
        if (redesignFails) {
            var continuation = new StagedAssessmentContinuation(java.time.Instant.now(), 0, "approved SPEC", "executed bypass", List.of(), List.of(), GenerationStage.SPEC,
                    "executed bypass");
            when(stagedGenerationRunner.requestAssessmentRedesign(any(), anyString(), any(), anyString(), any())).thenReturn(continuation);
            when(stagedGenerationRunner.resume(any(), any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(),
                    anyBoolean(), any(), any()))
                    .thenReturn(new StagedGenerationRunner.StagedRunOutcome(new AgentLoopResult(AgentLoopResult.Status.ERROR, 1, "No replacement concept"), null, List.of(),
                            TerminationReason.NO_ADMISSIBLE_CONCEPT));
        }
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        List<GenerationOutcome> checkpoints = new ArrayList<>();

        var outcome = stagedService.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, null, _ -> {
        }, checkpoints::add);

        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().hasBlockingFindings()).isTrue();
        assertThat(outcome.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        assertThat(outcome.specFidelityReport()).isEqualTo(checkpoints.getLast().specFidelityReport());
        assertThat(outcome.capturedProducedFiles()).isEqualTo(checkpoints.getLast().capturedProducedFiles());
        assertThat(outcome.terminationReason()).isEqualTo(redesignFails ? TerminationReason.NO_ADMISSIBLE_CONCEPT : TerminationReason.REPAIR_DID_NOT_IMPROVE);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void anInterruptedAssessmentKeepsCompletedEvidenceInTheMatchingCheckpoint(boolean withinLearnerTestBatch) {
        var stagedService = newService(true);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        var survivor = withinLearnerTestBatch ? SemanticMutant.emptyStudentTests("src/Attempt.java", "attempt 1", "empty test")
                : SemanticMutant.printedTranscript("src/Attempt.java", "attempt 1", "print only", "Attempt");
        var completed = new SemanticMutantOutcome(survivor, SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE);
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(withinLearnerTestBatch ? List.of() : List.of(completed));
        when(verifier.probeStudentTestAssertions(any(), anyString(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            if (withinLearnerTestBatch) {
                Consumer<SemanticMutantOutcome> observer = invocation.getArgument(8);
                observer.accept(new SemanticMutantOutcome(survivor, SemanticMutantOutcome.Disposition.INCONCLUSIVE, "Earlier obligation awaits its current probe"));
                observer.accept(completed);
            }
            throw new DifferentialVerifier.VerificationInfrastructureException("Later assessment build lost its session", null);
        });
        List<GenerationOutcome> checkpoints = new ArrayList<>();

        var outcome = stagedService.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, null, _ -> {
        }, checkpoints::add);

        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.RUN_FAILED);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        if (withinLearnerTestBatch) {
            assertThat(outcome.specFidelityReport().findings()).noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        }
        assertThat(outcome.specFidelityReport()).isEqualTo(checkpoints.getLast().specFidelityReport());
        assertThat(outcome.capturedProducedFiles()).isEqualTo(checkpoints.getLast().capturedProducedFiles());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aRedesignedCandidateDoesNotReplaceTheCheckpointBeforeAssessmentCompletes(boolean checkpointDeliveryFails) {
        var redesigned = new AtomicBoolean();
        var stagedService = newService(true);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        var continuation = new StagedAssessmentContinuation(java.time.Instant.now(), 0, "approved SPEC", "learner assertion bypass", List.of(), List.of(), GenerationStage.SPEC,
                "learner assertion bypass");
        when(stagedGenerationRunner.requestAssessmentRedesign(any(), anyString(), any(), anyString(), any())).thenReturn(continuation);
        when(stagedGenerationRunner.resume(any(), any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(),
                any(), any())).thenAnswer(invocation -> {
                    redesigned.set(true);
                    return new StagedGenerationRunner.StagedRunOutcome(completed(), null);
                });
        when(workspace.extractRepository(any(), anyString(), any(), any())).thenAnswer(invocation -> new GenerationWorkspace.RepositoryExtraction(
                invocation.getArgument(2) == RepositoryRole.SOLUTION ? redesigned.get() ? Map.of("src/Runner.java", "class Runner { public static void main(String[] args) {} }")
                        : Map.of("src/LearnerChecks.java", "class LearnerChecks { @org.junit.jupiter.api.Test void checks() {} }") : Map.of(),
                false));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(new VerificationResult(true, true, true, 2, List.of()),
                new VerificationResult(true, true, true, 7, List.of()));
        var learner = SemanticMutant.emptyStudentTests("src/LearnerChecks.java", "original learner checks", "empty learner checks");
        var unavailable = new SemanticMutantOutcome(learner, SemanticMutantOutcome.Disposition.INCONCLUSIVE,
                "A previously confirmed learner-test counterexample can no longer be rechecked at src/LearnerChecks.java");
        var suppressed = SemanticMutant.nonFailingStudentTests("src/LearnerChecks.java", "original learner checks", "suppressed learner checks");
        var suppressedUnavailable = new SemanticMutantOutcome(suppressed, SemanticMutantOutcome.Disposition.INCONCLUSIVE,
                "A previously confirmed assertion-suppression obligation can no longer be rechecked at src/LearnerChecks.java");
        when(verifier.pendingStudentTestAssessments(anyString())).thenAnswer(invocation -> redesigned.get() ? List.of(unavailable, suppressedUnavailable) : List.of());
        when(verifier.probeStudentTestAssertions(any(), anyString(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            var outcomes = redesigned.get() ? List.of(unavailable, suppressedUnavailable)
                    : List.of(new SemanticMutantOutcome(learner, SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE),
                            new SemanticMutantOutcome(suppressed, SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE));
            outcomes.forEach(invocation.<Consumer<SemanticMutantOutcome>>getArgument(8));
            return outcomes;
        });
        var main = SemanticMutant.printedTranscript("src/Runner.java", "original main", "print only", "Runner");
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            if (!redesigned.get()) {
                return List.of();
            }
            invocation.<Consumer<SemanticMutantOutcome>>getArgument(10).accept(new SemanticMutantOutcome(main, SemanticMutantOutcome.Disposition.KILLED_BY_GRADED_SUITE));
            throw new DifferentialVerifier.VerificationInfrastructureException("The next transcript build lost its session", null);
        });
        List<GenerationOutcome> checkpoints = new ArrayList<>();

        var outcome = stagedService.generate(exercise, SEED, "Build learner test exercises.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, null, _ -> {
        }, checkpoint -> {
            checkpoints.add(checkpoint);
            if (redesigned.get() && checkpointDeliveryFails) {
                throw new DifferentialVerifier.VerificationInfrastructureException("Replacement checkpoint delivery failed", null);
            }
        });

        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.RUN_FAILED);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.verification().testCount()).isEqualTo(2);
        assertThat(outcome.capturedProducedFiles().get(RepositoryRole.SOLUTION)).containsKey("src/LearnerChecks.java").doesNotContainKey("src/Runner.java");
        assertThat(outcome.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        assertThat(outcome.specFidelityReport()).isEqualTo(checkpoints.getLast().specFidelityReport());
        assertThat(outcome.capturedProducedFiles()).isEqualTo(checkpoints.getLast().capturedProducedFiles());
    }

    @Test
    void exhaustedAssessmentRedesignStillAllowsAnOracleRepairWithinTheFrozenContract() {
        var repaired = new AtomicBoolean();
        var stagedService = newService(true);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            repaired.set(true);
            return loopSession(completed());
        });
        when(workspace.extractRepository(any(), anyString(), any(), any())).thenAnswer(invocation -> switch ((RepositoryRole) invocation.getArgument(2)) {
            case SOLUTION -> new GenerationWorkspace.RepositoryExtraction(Map.of("src/Attempt.java", "attempt 1"), false);
            case TESTS -> new GenerationWorkspace.RepositoryExtraction(Map.of("test/Checks.java", repaired.get() ? "strong grader" : "weak grader"), false);
            default -> new GenerationWorkspace.RepositoryExtraction(Map.of(), false);
        });
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        var survivor = SemanticMutant.printedTranscript("src/Attempt.java", "attempt 1", "print only", "Attempt");
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> repaired.get() ? List.of() : List.of(new SemanticMutantOutcome(survivor, SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE)));
        when(verifier.recheckOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> List.of(new SemanticMutantOutcome(survivor,
                        repaired.get() ? SemanticMutantOutcome.Disposition.KILLED_BY_GRADED_SUITE : SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE)));

        var outcome = stagedService.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, null, _ -> {
        }, _ -> {
        });

        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        assertThat(outcome.capturedProducedFiles().get(RepositoryRole.TESTS)).containsEntry("test/Checks.java", "strong grader");
        assertThat(outcome.specFidelityReport().hasBlockingFindings()).isFalse();
        assertThat(outcome.capturedProducedFiles().get(RepositoryRole.SOLUTION)).containsEntry("src/Attempt.java", "attempt 1");
        ArgumentCaptor<Integer> remainingTurns = ArgumentCaptor.forClass(Integer.class);
        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), remainingTurns.capture(), any(), any(), any());
        assertThat(remainingTurns.getValue()).isBetween(1, 99);
    }

    @Test
    void sourceBrief_runsSpecStageWithoutLettingAnIntermediateDraftAnchorTheSpecification() {
        GenerationOrchestrator stagedService = newService(true);
        String draft = "# Draft playlist exercise\n\nThis generated draft is long enough to look authoritative but may have omitted explicit requirements.";
        String sourceBrief = "Teach Strategy with three playlist strategies. Students must create the interface. Include a UML diagram.";
        when(exercise.problemStatement()).thenReturn(draft);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> rawBrief = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Boolean> specStageApplies = ArgumentCaptor.forClass(Boolean.class);
        ArgumentCaptor<Boolean> conceptSelectionApplies = ArgumentCaptor.forClass(Boolean.class);

        GenerationOutcome outcome = stagedService.generate(exercise, SEED, "resolved instruction", JOB_ID, Mode.GENERATE, () -> false, null, null, null, sourceBrief, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(stagedGenerationRunner).run(any(), any(), any(), prompt.capture(), rawBrief.capture(), any(), any(), anyString(), any(), any(), any(), any(),
                specStageApplies.capture(), conceptSelectionApplies.capture(), any(), any());
        assertThat(specStageApplies.getValue()).isTrue();
        assertThat(conceptSelectionApplies.getValue()).isTrue();
        assertThat(prompt.getValue()).contains("PRIMARY SOURCE REQUIREMENTS", sourceBrief).doesNotContain("CURRENT AI-GENERATED DRAFT", draft);
        assertThat(rawBrief.getValue()).isEqualTo(sourceBrief);
        verify(workspace).seedWorkspace(any(), anyString(), eq(exercise), eq(Mode.GENERATE), any(), eq(false));
    }

    @ParameterizedTest
    @ValueSource(strings = { "Write a public class Converter with a public static int doubleValue(int value) method. Return -1 for a negative input and twice the input otherwise.",
            "Erstelle public class Wert mit public static int pruefen(int x). Die Methode liefert 1 für positive Werte und sonst 0.",
            "public class Range { public static boolean contains(long lower, long upper, long value); } Return whether the value is inside the range." })
    void fixedMethodStillRequiresAReviewedSpecification(String brief) {
        GenerationOrchestrator stagedService = newService(true);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());

        GenerationOutcome outcome = stagedService.generate(exercise, SEED, brief, JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, null, _ -> {
        }, _ -> {
        });

        assertThat(outcome.isMechanicallyVerified()).isTrue();
        verify(stagedGenerationRunner).run(any(), any(), any(), anyString(), eq(brief), any(), any(), anyString(), any(), any(), any(), any(), eq(true), eq(false), any(), any());
        verify(workspace).seedWorkspace(any(), anyString(), eq(exercise), eq(Mode.GENERATE), any(), eq(false));
    }

    @ParameterizedTest
    @ValueSource(strings = { "Create a puzzle about strings.", "public class Converter with a public static int convert(int input)",
            "Design a puzzle using public class Puzzle with public static int solve(int x). Choose what to return.",
            "Use the supplied public class Speed and public class Time. Write public static int convert(int value). Return 0 for an empty range.",
            "public class Timer with public static int start(int a) and public static int stop(int b). Return 0 if the timer is stopped.",
            "public class Converter with public static Result convert(int input). Return 0 for invalid input." })
    void openDesignStillExploresConcepts(String brief) {
        assertThat(GenerationOrchestrator.specifiesSingleOperation(brief)).isFalse();
    }

    @Test
    void authoritativeStatement_compilesReviewedSpecWithoutInventingACompetingConcept() {
        GenerationOrchestrator stagedService = newService(true);
        String statement = "# Elevator dispatch\n\nUse the supplied strategies to choose one reachable request globally, with deterministic ties.";
        when(exercise.problemStatement()).thenReturn(statement);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        ArgumentCaptor<String> rawBrief = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Boolean> specStageApplies = ArgumentCaptor.forClass(Boolean.class);
        ArgumentCaptor<Boolean> conceptSelectionApplies = ArgumentCaptor.forClass(Boolean.class);

        GenerationOutcome outcome = stagedService.generate(exercise, SEED, "", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(stagedGenerationRunner).run(any(), any(), any(), anyString(), rawBrief.capture(), any(), any(), anyString(), any(), any(), any(), any(), specStageApplies.capture(),
                conceptSelectionApplies.capture(), any(), any());
        assertThat(specStageApplies.getValue()).isTrue();
        assertThat(conceptSelectionApplies.getValue()).isFalse();
        assertThat(rawBrief.getValue()).contains("STARTING PROBLEM STATEMENT", statement);
        verify(workspace).seedWorkspace(any(), anyString(), eq(exercise), eq(Mode.GENERATE), any(), eq(true));
    }

    @Test
    void stagedGenerationDisabled_generateJava_usesTheSingleAgentLoopCallDirectly() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(agentLoopRunner, times(1)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(stagedGenerationRunner, never()).run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(),
                anyBoolean(), any());
    }

    @Test
    void adaptMode_passesThePersistedGradedTestNamesAsTheTotalWipeBaseline() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(exercise.baselineGradedTestNames()).thenReturn(Set.of("evictsLeastRecentlyUsed", "capacityIsRespected"));

        GenerationOutcome outcome = service.generate(exercise, SEED, "Tighten the eviction test.", JOB_ID, Mode.ADAPT, () -> false, null, null, null, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        ArgumentCaptor<VerificationRequest> requestCaptor = ArgumentCaptor.forClass(VerificationRequest.class);
        verify(verifier).verify(any(), anyString(), any(), requestCaptor.capture(), any(Runnable.class));
        verify(workspace).seedWorkspace(eq(sandbox), eq(SESSION_ID), eq(exercise), eq(Mode.ADAPT), any(), anyBoolean());
        assertThat(requestCaptor.getValue().baselineGradedTestNames()).as("ADAPT hands the persisted graded test names to the total-wipe gate")
                .containsExactlyInAnyOrder("evictsLeastRecentlyUsed", "capacityIsRespected");
    }

    @Test
    void generateMode_passesAnEmptyTotalWipeBaseline() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(workspace).seedWorkspace(eq(sandbox), eq(SESSION_ID), eq(exercise), eq(Mode.GENERATE), any(), anyBoolean());

        ArgumentCaptor<VerificationRequest> requestCaptor = ArgumentCaptor.forClass(VerificationRequest.class);
        verify(verifier).verify(any(), anyString(), any(), requestCaptor.capture(), any(Runnable.class));
        assertThat(requestCaptor.getValue().baselineGradedTestNames()).as("GENERATE has no pre-adapt baseline, so the total-wipe gate is inert").isEmpty();
    }

    @Test
    void allAttemptsRejected_runsMaxAttemptsAndReturnsNotAccepted() {
        makeSolutionChangeOnEachExtraction();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("still failing"));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.MECHANICAL_REPAIR_EXHAUSTED);
        assertThat(outcome.isMechanicallyVerified()).as("an exercise rejected on every attempt is not accepted").isFalse();

        verify(agentLoopRunner, times(MAX_MECHANICAL_ATTEMPTS)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier, times(MAX_MECHANICAL_ATTEMPTS)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void unchangedRejectedCandidateIsNotVerifiedAgain() {
        makeAllExtractionsEmpty();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("still failing"));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.UNCHANGED_CANDIDATE_RESUBMITTED);
        assertThat(outcome.isMechanicallyVerified()).isFalse();

        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void unchangedArtifactsAreVerifiedAgainWhenStructuralAuthorityChanges() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(structuralOracleSeeder.seedIfStructuralDiff(any(), anyString(), any())).thenReturn(SeededStructuralTests.EMPTY, structuralTests("StructuralTest"));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("missing structural authority"), accepted());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(verifier, times(2)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void cancellationAfterExtractingAnUnchangedRetryWinsOverDuplicateDetection() {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger solutionExtractions = new AtomicInteger();
        when(exercise.problemStatement()).thenReturn("PROBLEM STATEMENT");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.SOLUTION), any())).thenAnswer(invocation -> {
            if (solutionExtractions.incrementAndGet() == 2) {
                cancelled.set(true);
            }
            return new GenerationWorkspace.RepositoryExtraction(Map.of(), false);
        });
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("still failing"));

        GenerationOutcome outcome = generate(cancelled::get);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.CANCELLED);

        verify(verifier).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void cancelledLoopResult_skipsVerificationAndDestroysSession() {
        makeAllExtractionsEmpty();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any()))
                .thenReturn(loopSession(new AgentLoopResult(AgentLoopResult.Status.CANCELLED, 1, "")));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("");

        GenerationOutcome outcome = generate(() -> false);

        assertThat(outcome.isMechanicallyVerified()).isFalse();
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        verify(sandbox).destroySession(SESSION_ID);
    }

    @Test
    void cancellationBeforeSandboxCreation_skipsProviderAndSandboxWork() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("");
        BooleanSupplier cancelled = () -> true;

        GenerationOutcome outcome = generate(cancelled);

        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.CANCELLED);
        assertThat(outcome.isMechanicallyVerified()).isFalse();
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        org.mockito.Mockito.verifyNoInteractions(sandbox);
        org.mockito.Mockito.verifyNoInteractions(agentLoopRunner);
    }

    @Test
    void thrownExceptionFromLoop_destroysSessionAndPropagates() {
        makeAllExtractionsEmpty();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenThrow(new RuntimeException("model exploded"));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("");

        assertThatThrownBy(() -> generate(() -> false)).isInstanceOf(RuntimeException.class).hasMessageContaining("model exploded");

        verify(sandbox, atLeastOnce()).destroySession(SESSION_ID);
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void erroredLoop_capturesChangedWorkspaceForDiagnostics() {
        when(exercise.problemStatement()).thenReturn("Original statement");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any()))
                .thenReturn(loopSession(new AgentLoopResult(AgentLoopResult.Status.ERROR, 4, "Provider stopped responding")));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Improved draft statement");
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Library.java", "class Library {}"), false));

        GenerationOutcome outcome = generate(() -> false);

        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.AGENT_ERROR);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.ERROR);
        assertThat(outcome.hasCapturedArtifacts()).isTrue();
        assertThat(outcome.producedProblemStatement()).isEqualTo("Improved draft statement");
        assertThat(outcome.producedFiles(RepositoryRole.SOLUTION)).containsKey("src/Library.java");
        verify(sandbox).destroySession(SESSION_ID);
    }

    @Test
    void erroredLoop_preservesSuccessfulRepositoryExtractionsWhenAnotherRepositoryCannotBeRead() {
        seedNonEmptyTemplateBaseline();
        when(exercise.problemStatement()).thenReturn("Original statement");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any()))
                .thenReturn(loopSession(new AgentLoopResult(AgentLoopResult.Status.ERROR, 4, "Provider stopped responding")));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Original statement");
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Library.java", "class Library {}"), false));
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.TEMPLATE), any())).thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of(), true));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.hasCapturedArtifacts()).isTrue();
        assertThat(outcome.producedProblemStatement()).isEqualTo("Original statement");
        assertThat(outcome.producedFiles(RepositoryRole.SOLUTION)).containsEntry("src/Library.java", "class Library {}");
        assertThat(outcome.producedFiles(RepositoryRole.TEMPLATE)).isEmpty();
    }

    @Test
    void erroredLoopWithUnchangedStatementAndIncompleteExtractionDoesNotInventCapturedArtifacts() {
        // TEMPLATE held content at seed time and cannot be read now: dropping the extraction-failed guard would report it as an emptied — that is, changed — repository.
        makeAllExtractionsEmpty();
        seedNonEmptyTemplateBaseline();
        when(exercise.problemStatement()).thenReturn("Original statement");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any()))
                .thenReturn(loopSession(new AgentLoopResult(AgentLoopResult.Status.ERROR, 4, "Provider stopped responding")));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Original statement");
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.TEMPLATE), any())).thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of(), true));

        GenerationOutcome outcome = generate(() -> false);

        assertThat(outcome.hasCapturedArtifacts()).isFalse();
        verify(sandbox).destroySession(SESSION_ID);
    }

    @Test
    void acceptedPath_handsTheSeededStructuralNamesToTheVerifier() {
        // The verifier can only require the seeded grading checks to appear in the student checklist against the names this run seeded; an empty set silently disables the gate.
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(structuralOracleSeeder.seedIfStructuralDiff(eq(sandbox), eq(SESSION_ID), eq(exercise))).thenReturn(structuralTests("testMethods[Strategy]", "testClass[Strategy]"));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenAnswer(invocation -> {
            invocation.getArgument(4, Runnable.class).run();
            return accepted();
        });

        generate(() -> false);
        ArgumentCaptor<VerificationRequest> request = ArgumentCaptor.forClass(VerificationRequest.class);
        verify(verifier).verify(eq(sandbox), eq(SESSION_ID), eq(exercise), request.capture(), any(Runnable.class));
        assertThat(request.getValue().seededStructuralTestNames()).containsExactlyInAnyOrder("testMethods[Strategy]", "testClass[Strategy]");
    }

    private static SpecFidelityReport reportWith(String... requirements) {
        return new SpecFidelityReport(Stream.of(requirements)
                .map(requirement -> new SpecFidelityReport.Finding(SpecFidelityReport.Kind.UNCOVERED_REQUIREMENT, requirement, "no test covers it")).toList());
    }

    private static SpecFidelityReport advisoryReportWith(String requirement) {
        return new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.MISSING_WORKED_EXAMPLE, requirement, "an example would improve clarity")));
    }

    @Test
    void acceptedWithAdvisoryPresentationFinding_doesNotSpendRetryOrFlipVerdict() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(advisoryReportWith("state rollback"));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).as("an oracle-accepted exercise stays accepted with advisory findings").isTrue();
        assertThat(outcome.specFidelityReport().hasFindings()).isTrue();
        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void acceptedAdaptationWithOnlyAdvisoryFindings_staysAccepted() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(advisoryReportWith("rollback interaction"));

        GenerationOutcome outcome = service.generate(exercise, SEED, "Change remove only and preserve everything else", "job", Mode.ADAPT, () -> false, null, null, response -> {
        }, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().hasFindings()).isTrue();
        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void acceptedAdaptationWithPersistentScopeDriftRemainsMechanicallyAcceptedAndRequiresReview() {
        SpecFidelityReport scopeDrift = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.UNREQUESTED_ADAPTATION_CHANGE,
                "solution/src/Inventory.java removed displayName(String)", "The feedback explicitly required preserving it.")));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(scopeDrift);

        GenerationOutcome outcome = service.generate(exercise, SEED, "Change only remove; preserve displayName", "job", Mode.ADAPT, () -> false, null, null, response -> {
        }, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).as("mechanically valid work is saved canonically so the instructor can review the scope finding").isTrue();
        assertThat(outcome.specFidelityReport().hasBlockingFindings()).isTrue();
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void acceptedAdaptationWithCorrectableScopeFinding_retriesAndAcceptsTheRepair() {
        String feedback = "Reject zero quantities and preserve this full instructor context: " + "context ".repeat(40);
        SpecFidelityReport missingChange = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.REQUESTED_ADAPTATION_CHANGE_MISSING,
                "reject zero quantities", "The candidate does not add the requested validation.")));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()), loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted(), accepted());
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(missingChange, SpecFidelityReport.empty());

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        GenerationOutcome outcome = service.generate(exercise, SEED, feedback, "job", Mode.ADAPT, () -> false, null, null, response -> {
        }, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), promptCaptor.capture(), any(), anyInt(), any(), any(), any());
        assertThat(promptCaptor.getAllValues().get(1)).contains("Requested adaptation change missing or incomplete", "reject zero quantities", feedback);
    }

    @Test
    void unchangedAdaptationIsRejectedAsMissingTheRequestedChange() {
        makeAllExtractionsEmpty();
        when(exercise.problemStatement()).thenReturn("PROBLEM STATEMENT");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.REQUESTED_ADAPTATION_CHANGE_MISSING, "Change one method only", "The candidate is unchanged."))));

        GenerationOutcome outcome = service.generate(exercise, SEED, "Change one method only", JOB_ID, Mode.ADAPT, () -> false, null, null, null, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().findings()).singleElement()
                .satisfies(finding -> assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.REQUESTED_ADAPTATION_CHANGE_MISSING));

        verify(specFidelityCritic).critiqueAdaptation(contains("RUN INSTRUCTION (authoritative adaptation request):\nChange one method only"), eq("PROBLEM STATEMENT"), any(),
                eq(""), any(), any(), any(), any());
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(specFidelityCritic, never()).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    /** An adaptation whose change summary is far too large to review in one pass, so the bounded rendering truncates it. */
    private void stageAdaptationWithOversizedChangeSummary() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(workspace.seedWorkspace(any(), anyString(), any(), any(), any(), anyBoolean()))
                .thenReturn(new GenerationWorkspace.WorkspaceSeed(testsHarness, Map.of(), Map.of(RepositoryRole.SOLUTION, Map.of("src/Huge.java", "x".repeat(30_000))), Map.of()));
    }

    @Test
    void adaptationCriticException_requiresInstructorReview() {
        stageAdaptationWithOversizedChangeSummary();
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenThrow(new RuntimeException("critic plumbing failed"));

        GenerationOutcome outcome = service.generate(exercise, SEED, "Change one method only", "job", Mode.ADAPT, () -> false, null, null, response -> {
        }, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().hasBlockingFindings()).isTrue();
    }

    @Test
    void truncatedAdaptationEvidence_requiresInstructorReviewEvenWhenTheCriticReportsNothing() {
        // A clean report over evidence the critic could only partly see must not be reported as a fully reviewed adaptation.
        stageAdaptationWithOversizedChangeSummary();
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());

        GenerationOutcome outcome = service.generate(exercise, SEED, "Change one method only", "job", Mode.ADAPT, () -> false, null, null, response -> {
        }, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.ADAPTATION_SCOPE_REVIEW_UNAVAILABLE);
            assertThat(finding.detail()).contains("truncated");
        });
    }

    @Test
    void mechanicalRejectionIsRepairedBeforeSpendingAQualityReviewCall() {
        makeSolutionChangeOnEachExtraction();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("template passed a test"), accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        generate(() -> false);

        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), promptCaptor.capture(), any(), anyInt(), any(), any(), any());
        String retryPrompt = promptCaptor.getAllValues().get(1);
        assertThat(retryPrompt).as("the retry prompt still carries the hard rejection").contains("rejected by the differential verifier").contains("template passed a test");
        assertThat(retryPrompt).doesNotContain("Exercise-quality issues");
        verify(specFidelityCritic).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void lastMechanicalAttemptStillLeavesRoomForOneSemanticRepair() {
        makeSolutionChangeOnEachExtraction();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("first mechanical defect"),
                rejected("second mechanical defect"), rejected("third mechanical defect"), accepted(), accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(reportWith("generic theme"),
                SpecFidelityReport.empty());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().hasBlockingFindings()).isFalse();

        verify(agentLoopRunner, times(5)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier, times(5)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        verify(specFidelityCritic, times(2)).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void acceptedCandidateWithContractBlockerRetriesAndAcceptsTheRepair() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(reportWith("emoji"), SpecFidelityReport.empty());

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), promptCaptor.capture(), any(), anyInt(), any(), any(), any());
        assertThat(promptCaptor.getAllValues().get(1)).contains("automated full-artifact review", "review blockers", "Exercise-quality issues", "emoji")
                .contains("Keep the already verified solution unchanged", "test-controlled fake or recording collaborator", "unique sentinel")
                .contains("Do not add production caching", "solely to make a new oracle test pass").doesNotContain("acceptance blockers");
    }

    @Test
    void semanticRepairAddressesOneCoherentFindingSurfaceAtATime() {
        SpecFidelityReport mixedReview = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.INVENTED_REQUIREMENT, "null inputs", "not in the brief"),
                        new SpecFidelityReport.Finding(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, "delegation", "does not prove forwarding"),
                        new SpecFidelityReport.Finding(SpecFidelityReport.Kind.TEMPLATE_QUALITY_GAP, "starter docs", "missing point-of-use documentation")));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(mixedReview, SpecFidelityReport.empty());

        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        generate(() -> false);

        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), prompts.capture(), any(), anyInt(), any(), any(), any());
        assertThat(prompts.getAllValues().get(1)).contains("null inputs").doesNotContain("does not prove forwarding", "missing point-of-use documentation");
    }

    @Test
    void repairThatTradesOneBlockerForAnotherRetainsTheReviewedPredecessor() {
        SpecFidelityReport originalReview = reportWith("original contract blocker");
        SpecFidelityReport repairedReview = reportWith("repair introduced a different blocker");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(originalReview, repairedReview);
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Original verified candidate", "# First repair", "# Complete repair");

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.producedProblemStatement()).isEqualTo("# Original verified candidate");
        assertThat(outcome.specFidelityReport()).isEqualTo(originalReview);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.REPAIR_DID_NOT_IMPROVE);

        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), prompts.capture(), any(), anyInt(), any(), any(), any());
        assertThat(prompts.getAllValues().get(1)).contains("original contract blocker");
        verify(specFidelityCritic, times(2)).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void semanticReviewContinuitySurvivesTheAllowedMechanicalCorrection() {
        SpecFidelityReport originalReview = reportWith("the transition oracle is too weak");
        makeSolutionChangeOnEachExtraction();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted(), rejected("repair no longer compiles"),
                accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(originalReview, SpecFidelityReport.empty());
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Original", "# Broken repair", "# Corrected repair");

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().hasBlockingFindings()).isFalse();

        ArgumentCaptor<SpecFidelityReport> previousReview = ArgumentCaptor.forClass(SpecFidelityReport.class);
        ArgumentCaptor<String> repairDelta = ArgumentCaptor.forClass(String.class);
        verify(specFidelityCritic, times(2)).critique(any(), any(), any(), any(), any(), any(), previousReview.capture(), any(), repairDelta.capture(), any(), any());
        assertThat(previousReview.getAllValues().get(1)).isEqualTo(originalReview);
        assertThat(repairDelta.getAllValues().get(1)).contains("Original", "Corrected repair", "Attempt.java");
        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(agentLoopRunner, times(3)).runSession(anyString(), any(), prompts.capture(), any(), anyInt(), any(), any(), any());
        assertThat(prompts.getAllValues().get(2)).contains("audit the new assertion against the frozen contract", "fix or remove the unsupported assertion first",
                "production caching", "solely to make a new oracle test pass");
    }

    @Test
    void reviewAndRepairKeepTheStartingProblemStatementAsInstructorEvidence() {
        String startingStatement = "# Checkout summaries\n\nKeep due dates, return dates, invalid-duration handling, and per-member fee summaries.";
        when(exercise.problemStatement()).thenReturn(startingStatement);
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(reportWith("invalid durations"),
                SpecFidelityReport.empty());

        ArgumentCaptor<String> reviewBrief = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> agentPrompt = ArgumentCaptor.forClass(String.class);
        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(specFidelityCritic, times(2)).critique(reviewBrief.capture(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), agentPrompt.capture(), any(), anyInt(), any(), any(), any());
        assertThat(reviewBrief.getAllValues()).allSatisfy(brief -> assertThat(brief).contains("RUN INSTRUCTION", "STARTING PROBLEM STATEMENT", startingStatement));
        assertThat(agentPrompt.getAllValues().get(1)).contains("Preserve the mechanically correct work", "STARTING PROBLEM STATEMENT", startingStatement);
    }

    @Test
    void repairRegressionReturnsTheLastMechanicallyVerifiedCandidate() {
        SpecFidelityReport contractBlocker = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "invalid events",
                "The statement and tests disagree about whether invalid events are ignored.")));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted(), rejected("repair no longer compiles"),
                rejected("repair still does not compile"));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(contractBlocker);
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Mechanically verified candidate", "# Broken repair", "# Still broken repair");
        AtomicInteger specReads = new AtomicInteger();
        AtomicInteger planReads = new AtomicInteger();
        when(sandbox.copyOut(eq(SESSION_ID), anyString())).thenAnswer(invocation -> {
            String path = invocation.getArgument(1);
            if (path.endsWith("/SPEC.md")) {
                return new FakeInteractiveSandbox().withFile(path, specReads.getAndIncrement() == 0 ? "# Verified spec" : "# Broken repair spec").copyOut(SESSION_ID, path);
            }
            if (path.endsWith("/test-plan.json")) {
                return new FakeInteractiveSandbox()
                        .withFile(path, planReads.getAndIncrement() == 0 ? "{\"tests\":[{\"name\":\"testGood\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}"
                                : "{\"tests\":[{\"name\":\"testBroken\",\"seamWeightTier\":1,\"visibility\":\"ALWAYS\"}]}")
                        .copyOut(SESSION_ID, path);
            }
            return new FakeInteractiveSandbox().copyOut(SESSION_ID, path);
        });

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.POST_REPAIR_CORRECTION_EXHAUSTED);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.verification()).isEqualTo(accepted());
        assertThat(outcome.producedProblemStatement()).isEqualTo("# Mechanically verified candidate");
        assertThat(outcome.specFidelityReport()).isEqualTo(contractBlocker);
        assertThat(outcome.specDocument()).isEqualTo("# Verified spec");
        assertThat(outcome.testPlanJson()).contains("testGood").doesNotContain("testBroken");
    }

    @Test
    void exceptionDuringSemanticRepairReturnsTheLastMechanicallyVerifiedCandidate() {
        SpecFidelityReport contractBlocker = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "invalid events",
                "The statement and tests disagree about whether invalid events are ignored.")));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(contractBlocker);
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Mechanically verified candidate");
        when(structuralOracleSeeder.seedIfStructuralDiff(any(), anyString(), any())).thenReturn(SeededStructuralTests.EMPTY)
                .thenThrow(new IllegalStateException("repair extraction failed"));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.RUN_FAILED);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.verification()).isEqualTo(accepted());
        assertThat(outcome.producedProblemStatement()).isEqualTo("# Mechanically verified candidate");
        assertThat(outcome.specFidelityReport()).isEqualTo(contractBlocker);
    }

    @Test
    void cancellationDuringSemanticRepairReturnsTheLastMechanicallyVerifiedCandidate() {
        SpecFidelityReport contractBlocker = reportWith("invalid events");
        AgentLoopResult cancelledRepair = new AgentLoopResult(AgentLoopResult.Status.CANCELLED, 2, "cancelled");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()), loopSession(cancelledRepair));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(contractBlocker);
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Mechanically verified candidate");

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.CANCELLED);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.loopResult()).isEqualTo(completed());
        assertThat(outcome.producedProblemStatement()).isEqualTo("# Mechanically verified candidate");
        assertThat(outcome.specFidelityReport()).isEqualTo(contractBlocker);
    }

    @Test
    void cancellationAfterRepairVerificationKeepsTheLastReviewedCheckpoint() {
        SpecFidelityReport originalReview = reportWith("invalid events");
        AtomicBoolean cancelled = new AtomicBoolean();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted()).thenAnswer(invocation -> {
            cancelled.set(true);
            return accepted();
        });
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(originalReview);
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Reviewed candidate", "# Unreviewed repair");

        GenerationOutcome outcome = generate(cancelled::get);
        assertThat(outcome.producedProblemStatement()).isEqualTo("# Reviewed candidate");
        assertThat(outcome.specFidelityReport()).isEqualTo(originalReview);

        verify(specFidelityCritic).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void criticThrows_runFailsClosedWithoutRetryingAnUnchangedCandidate() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenThrow(new RuntimeException("critic exploded"));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().findings()).singleElement()
                .satisfies(finding -> assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE));
        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void partialCriticFailureStillRepairsActionableFindingsFromTheAvailablePass() {
        SpecFidelityReport partialReview = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.INVENTED_REQUIREMENT, "null input throws", "The instructor did not request null handling."),
                        new SpecFidelityReport.Finding(SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE, "Exercise quality could not be verified",
                                "The test-oracle reviewer returned no verdict.")));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(partialReview, SpecFidelityReport.empty());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void reviewProgressDistinguishesBlockingFindingsFromAdvisories() {
        SpecFidelityReport mixedReview = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, "boundary", "no boundary assertion"),
                        new SpecFidelityReport.Finding(SpecFidelityReport.Kind.MISSING_WORKED_EXAMPLE, "workflow", "an example would help")));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(mixedReview);
        List<String> progress = new java.util.ArrayList<>();

        service.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, progress::add, null, null, null, null, _ -> {
        }, _ -> {
        });

        assertThat(progress).anySatisfy(message -> assertThat(message).contains("1 blocking", "1 advisory").doesNotContain("2 blocking"));
    }

    @Test
    void gradleClearsSandboxStateOnceAfterShellAccessAndReusesTheDaemonAcrossSubsequentChecks() {
        when(exercise.buildTool()).thenReturn(GenerationBuildTool.GRADLE);
        when(sandbox.exec(eq(SESSION_ID), any(), eq("sh"), eq("-c"), anyString())).thenReturn(new SandboxExecResultDTO(0, "__HYP_META__ rc=0 bytes=0 lines=0\n", "", false));
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            invocation.getArgument(3, SandboxAgentTools.class).bash("pwd");
            return loopSession(completed());
        });
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenAnswer(invocation -> {
            Runnable restore = invocation.getArgument(4);
            restore.run();
            restore.run();
            return accepted();
        });

        assertThat(generate(() -> false).isMechanicallyVerified()).isTrue();
        verify(sandbox).resetSession(SESSION_ID);
        verify(workspace, times(2)).materializeRepositoryFiles(eq(sandbox), eq(SESSION_ID), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void restartsFeedbackAfterGradingAndKeepsItAcrossReviewRestores(boolean withStructuralTests) {
        when(exercise.buildTool()).thenReturn(GenerationBuildTool.GRADLE);
        acceptedCandidateWithSpecAndTests();
        if (withStructuralTests) {
            when(structuralOracleSeeder.seedIfStructuralDiff(any(), anyString(), any())).thenReturn(structuralTests("testMethods"));
        }
        when(verifier.finishFeedback()).thenReturn(true);
        assertThat(generate(() -> false).isMechanicallyVerified()).isTrue();

        InOrder lifecycle = inOrder(verifier, sandbox);
        lifecycle.verify(sandbox).createSession();
        lifecycle.verify(verifier).finishFeedback();
        lifecycle.verify(sandbox).resetSession(SESSION_ID);
        lifecycle.verify(verifier).verify(eq(sandbox), eq(SESSION_ID), eq(exercise), any(), any());
        lifecycle.verify(verifier).prepareFeedback(eq(sandbox), eq(SESSION_ID), eq(exercise), any());
        verify(sandbox).resetSession(SESSION_ID);
        verify(sandbox).createSession();
        verify(sandbox).destroySession(SESSION_ID);
    }

    @Test
    void largeRootArtifactsSurviveWarmGradleWorkspaceRestoration() {
        when(exercise.buildTool()).thenReturn(GenerationBuildTool.GRADLE);
        acceptedCandidateWithSpecAndTests();
        String spec = "## Rules\n| R1 | preserve the opening contract |\n" + "specification detail\n".repeat(4_000);
        String plan = "{\"tests\":[{\"name\":\"testFoo\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}" + " ".repeat(60_000);
        var files = new FakeInteractiveSandbox().withFile("/workspace/SPEC.md", spec).withFile("/workspace/test-plan.json", plan);
        when(sandbox.copyOut(eq(SESSION_ID), anyString())).thenAnswer(invocation -> files.copyOut(SESSION_ID, invocation.getArgument(1)));
        when(sandbox.exec(eq(SESSION_ID), any(), eq("cat"), anyString()))
                .thenAnswer(invocation -> files.exec(SESSION_ID, java.time.Duration.ofSeconds(1), "cat", invocation.getArgument(3)));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenAnswer(invocation -> {
            invocation.getArgument(4, Runnable.class).run();
            return accepted();
        });

        GenerationOutcome outcome = generate(() -> false);

        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specDocument()).isEqualTo(spec);
        verify(sandbox, never()).resetSession(SESSION_ID);
        verify(workspace).materializeRepositoryFiles(eq(sandbox), eq(SESSION_ID), eq(exercise), eq(Mode.GENERATE), any(), any(), any(), anyString(), eq(spec), eq(plan));
    }

    @Test
    void critic_isFedTaskBoundTestNamesAndTheExactVerifiedArtifacts() {
        String testPlan = "{\"tests\":[{\"name\":\"test_sort\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}";
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(sandbox.copyOut(eq(SESSION_ID), anyString())).thenAnswer(invocation -> {
            String path = invocation.getArgument(1);
            return new FakeInteractiveSandbox().withFile(path, path.endsWith("/test-plan.json") ? testPlan : "").copyOut(SESSION_ID, path);
        });
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Intro.\n[task][Sort](test_sort,test_empty)\n[task][Edge](test_negative)");
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Sort.java", "solution"), false));
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.TEMPLATE), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Sort.java", "template"), false));
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SortTest.java", "tests"), false));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> namesCaptor = ArgumentCaptor.forClass(List.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<RepositoryRole, Map<String, String>>> artifactsCaptor = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<String> testPlanCaptor = ArgumentCaptor.forClass(String.class);
        generate(() -> false);

        verify(specFidelityCritic).critique(anyString(), anyString(), namesCaptor.capture(), artifactsCaptor.capture(), any(), any(), any(), any(), any(), testPlanCaptor.capture(),
                any());
        assertThat(namesCaptor.getValue()).containsExactly("test_sort", "test_empty", "test_negative");
        assertThat(artifactsCaptor.getValue()).containsEntry(RepositoryRole.SOLUTION, Map.of("src/Sort.java", "solution"))
                .containsEntry(RepositoryRole.TEMPLATE, Map.of("src/Sort.java", "template")).containsEntry(RepositoryRole.TESTS, Map.of("test/SortTest.java", "tests"));
        assertThat(testPlanCaptor.getValue()).isEqualTo(testPlan);
    }

    @Test
    void extractTaskBoundTestNames_dedupesAndTrims() {
        assertThat(GenerationOrchestrator.extractTaskBoundTestNames("")).isEmpty();
        assertThat(GenerationOrchestrator.extractTaskBoundTestNames("[task][A]( t1 , t2 )\n[task][B](t2,t3)")).containsExactly("t1", "t2", "t3");
    }

    @Test
    void adaptationChangeSummary_preservesOrderingEvidenceAndReportsTruncation() {
        String reordered = GenerationOrchestrator.renderAdaptationChanges("same", "same", Map.of(RepositoryRole.SOLUTION, Map.of("src/Example.java", "first\nsecond\nthird\n")),
                Map.of(RepositoryRole.SOLUTION, Map.of("src/Example.java", "second\nfirst\nthird\n")));

        assertThat(reordered).contains("--- solution/src/Example.java").contains("- second").contains("+ second");

        String truncated = GenerationOrchestrator.renderAdaptationChanges("", "x".repeat(30_000), Map.of(), Map.of());
        assertThat(truncated).contains("change summary truncated").hasSizeLessThanOrEqualTo(24_000);
    }

    @Test
    void generationRepairDeltaIncludesAPlanOnlyChange() {
        String changes = GenerationOrchestrator.renderGenerationRepairChanges("same", "same", Map.of(), Map.of(), "{\"tests\":[{\"name\":\"old\"}]}",
                "{\"tests\":[{\"name\":\"new\"}]}");

        assertThat(changes).contains("--- test-plan.json", "- {\"tests\":[{\"name\":\"old\"}]}", "+ {\"tests\":[{\"name\":\"new\"}]}");
    }

    @Test
    void seededLayout_isOnTheFirstPromptOnly_andNotReplayedOnRetry() {
        when(workspace.probeWorkspaceLayout(any(), anyString())).thenReturn("--- ls -R solution template tests ---\nsolution:\nsrc");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("template unexpectedly passed all tests"),
                accepted());

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        generate(() -> false);

        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), promptCaptor.capture(), any(), anyInt(), any(), any(), any());
        List<String> prompts = promptCaptor.getAllValues();
        assertThat(prompts.get(0)).as("attempt 1 carries the seeded layout").startsWith("=== INITIAL WORKSPACE").contains("Build a bubble sort exercise.");
        assertThat(prompts.get(1)).as("the retry is rebuilt from the rejection report and does NOT replay the stale turn-0 layout").doesNotContain("INITIAL WORKSPACE")
                .contains("template unexpectedly passed all tests");
    }

    @Test
    void prependWorkspaceLayout_delimitsLayoutAndPreservesBrief() {
        assertThat(GenerationOrchestrator.prependWorkspaceLayout("", "BRIEF")).isEqualTo("BRIEF");
        assertThat(GenerationOrchestrator.prependWorkspaceLayout("   ", "BRIEF")).isEqualTo("BRIEF");
        assertThat(GenerationOrchestrator.prependWorkspaceLayout(null, "BRIEF")).isEqualTo("BRIEF");

        String prepended = GenerationOrchestrator.prependWorkspaceLayout("LAYOUT", "BRIEF");
        assertThat(prepended).isEqualTo("=== INITIAL WORKSPACE (seeded; you do not need to re-list it) ===\nLAYOUT\n=== END INITIAL WORKSPACE ===\n\nBRIEF");
    }

    @Test
    void renderAuthoringBrief_keepsTheGenerateWordingExactly_andFramesAdaptAsAChangeRequest() {
        String sourceBrief = "Build a bubble sort exercise.";

        assertThat(GenerationOrchestrator.renderAuthoringBrief(sourceBrief, Mode.GENERATE)).isEqualTo("""
                PRIMARY SOURCE REQUIREMENTS (authoritative; preserve every explicit requirement):
                Build a bubble sort exercise.

                Choose only the minimal API and behavior needed to implement these requirements. Do not add graded purity, immutability, thread-safety, exception, or architecture \
                requirements unless the source explicitly requests them. Keep the statement, starter, solution, tests, examples, and task bindings consistent.""");

        String adapt = GenerationOrchestrator.renderAuthoringBrief(sourceBrief, Mode.ADAPT);
        assertThat(adapt).startsWith("ADAPTATION REQUEST (authoritative; everything this request does not mention is preserved as it is):\n" + sourceBrief)
                .contains("Keep the statement, starter, solution, tests, examples, and task bindings consistent.")
                .doesNotContain("PRIMARY SOURCE REQUIREMENTS", "Choose only the minimal API");
    }

    @Test
    void nullAndEmptyProblemStatements_doNotCreateAHeaderOnlyAdaptationChange() {
        String changes = GenerationOrchestrator.renderAdaptationChanges(null, "", Map.of(), Map.of());

        assertThat(changes).isEmpty();
    }

    @Test
    void authoritativeVerify_runsInTheGenerationSession() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenAnswer(invocation -> {
            invocation.getArgument(4, Runnable.class).run();
            return accepted();
        });

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(verifier).verify(eq(sandbox), eq(SESSION_ID), eq(exercise), any(VerificationRequest.class), any(Runnable.class));
        verify(workspace).materializeRepositoryFiles(eq(sandbox), eq(SESSION_ID), any(), any(), any(), any(), any(), any(), any(), any());
        verify(sandbox, times(1)).createSession();
    }

    @Test
    void safetyStopAfterAuthoritativeVerify_preservesTheMechanicalVerdictAndSkipsCritic() {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("");
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenAnswer(invocation -> {
            cancelled.set(true);
            return accepted();
        });

        GenerationOutcome outcome = generate(cancelled::get);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.COMPLETED);
        assertThat(outcome.verification()).isEqualTo(accepted());
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().hasBlockingFindings()).isTrue();
        verify(specFidelityCritic, never()).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void safetyStop_preservesChangedWorkspaceForReviewInsteadOfDiscardingIt() {
        when(exercise.problemStatement()).thenReturn("Original statement");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any()))
                .thenReturn(loopSession(new AgentLoopResult(AgentLoopResult.Status.CANCELLED, 3, "limit reached")));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Improved statement");
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Library.java", "class Library {}"), false));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.ERROR);
        assertThat(outcome.hasCapturedArtifacts()).isTrue();
        assertThat(outcome.producedProblemStatement()).isEqualTo("Improved statement");
    }

    static Stream<Arguments> nonRetryableVerifierFailures() {
        return Stream.of(
                Arguments.of("deterministic report rejection",
                        DifferentialVerifier.VerificationInfrastructureException.reportRejected("invalid reports archive", new IOException("linked entry"))),
                Arguments.of("lost sandbox session", DifferentialVerifier.VerificationInfrastructureException.sessionLost("sandbox deadline exceeded")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nonRetryableVerifierFailures")
    void nonRetryableVerifierFailure_preservesTheCandidateWithoutRetryingOrCallingTheProviderAgain(String scenario, RuntimeException verifierFailure) {
        when(exercise.problemStatement()).thenReturn("Original statement");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Improved statement");
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Library.java", "class Library {}"), false));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenThrow(verifierFailure);

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.ERROR);
        assertThat(outcome.hasCapturedArtifacts()).isTrue();
        assertThat(outcome.producedFiles(RepositoryRole.SOLUTION)).containsKey("src/Library.java");

        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void transientVerifierInfrastructureFailureRetriesTheSameCandidateWithoutAnotherProviderCall() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class)))
                .thenThrow(new DifferentialVerifier.VerificationInfrastructureException("temporary report transport failure", new IOException("transport"))).thenReturn(accepted());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();

        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        verify(verifier, times(2)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void budgetExhaustedLoop_stillRunsAuthoritativeVerificationInTheGenerationSession() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any()))
                .thenReturn(loopSession(new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, 100, "ran out of turns")));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("template passed a graded test"));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.loopResult().status()).isEqualTo(AgentLoopResult.Status.BUDGET_EXHAUSTED);
        assertThat(outcome.isMechanicallyVerified()).as("a rejected budget-exhausted run is not accepted").isFalse();

        verify(verifier, atLeastOnce()).verify(eq(sandbox), eq(SESSION_ID), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void acceptedMavenOutcomeResetsTheSessionAndReusesExtractedFilesForPersistence() throws IOException {
        testsHarness.clear();
        for (String path : List.of("pom.xml", "SecurityPolicy.yaml")) {
            testsHarness.put(path, new ClassPathResource("templates/java/test/maven/projectTemplate/" + path).getContentAsString(StandardCharsets.UTF_8));
        }
        when(exercise.buildTool()).thenReturn(GenerationBuildTool.MAVEN);
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(workspace.extractRepository(sandbox, SESSION_ID, RepositoryRole.TESTS, GenerationWorkspace.RepositorySeedMetadata.EMPTY))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("tests/T.java", "t tests"), false));
        when(workspace.extractRepository(sandbox, SESSION_ID, RepositoryRole.TEMPLATE, GenerationWorkspace.RepositorySeedMetadata.EMPTY))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("template/M.java", "m"), false));
        when(workspace.extractRepository(sandbox, SESSION_ID, RepositoryRole.SOLUTION, GenerationWorkspace.RepositorySeedMetadata.EMPTY))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("solution/S.java", "s"), false));
        when(workspace.extractProblemStatement(sandbox, SESSION_ID)).thenReturn("  # Title\n\nStatement  \n");

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.producedFiles(RepositoryRole.TESTS)).containsExactlyEntriesOf(Map.of("tests/T.java", "t tests"));
        assertThat(outcome.producedFiles(RepositoryRole.TEMPLATE)).containsExactlyEntriesOf(Map.of("template/M.java", "m"));
        assertThat(outcome.producedFiles(RepositoryRole.SOLUTION)).containsExactlyEntriesOf(Map.of("solution/S.java", "s"));
        assertThat(outcome.producedProblemStatement()).isEqualTo("# Title\n\nStatement");

        verify(workspace, times(1)).extractRepository(sandbox, SESSION_ID, RepositoryRole.TESTS, GenerationWorkspace.RepositorySeedMetadata.EMPTY);
        verify(workspace, times(1)).extractRepository(sandbox, SESSION_ID, RepositoryRole.TEMPLATE, GenerationWorkspace.RepositorySeedMetadata.EMPTY);
        verify(workspace, times(1)).extractRepository(sandbox, SESSION_ID, RepositoryRole.SOLUTION, GenerationWorkspace.RepositorySeedMetadata.EMPTY);
        verify(workspace, never()).extractRepositoryFiles(any(), anyString(), any());
        ArgumentCaptor<VerificationRequest> request = ArgumentCaptor.forClass(VerificationRequest.class);
        ArgumentCaptor<Runnable> restoreCandidate = ArgumentCaptor.forClass(Runnable.class);
        verify(verifier).verify(eq(sandbox), eq(SESSION_ID), eq(exercise), request.capture(), restoreCandidate.capture());
        assertThat(request.getValue().producedProblemStatement()).isEqualTo("# Title\n\nStatement");

        restoreCandidate.getValue().run();
        InOrder resetThenMaterialize = inOrder(sandbox, workspace);
        resetThenMaterialize.verify(sandbox).resetSession(SESSION_ID);
        resetThenMaterialize.verify(workspace).materializeRepositoryFiles(eq(sandbox), eq(SESSION_ID), any(), any(), any(), any(), any(), any(), any(), any());
    }

    // --- Deterministic advisory findings ---

    /**
     * Only the conjunction of two independent conditions downgrades a finding: the frozen contract must mandate a technique, and the finding's own prose must demand one. Each
     * row is a distinct path through that pair; the omitted fourth quadrant returns from the same provenance gate as the second row.
     */
    static Stream<Arguments> techniqueReclassificationCases() {
        // The critic states a weak-oracle finding as the surviving mutant's description, without "must".
        String techniqueProse = "an iterative implementation using an explicit stack";
        String behaviouralProse = "the recursive helper's base case is untested";
        String mandatingContract = "| R1 | `sum` must be implemented recursively |";
        String silentContract = "| R1 | negative salary invalid |";
        return Stream.of(
                // Both conditions hold: real but unrepairable, so it blocks publication without consuming an impossible repair round.
                Arguments.of("contract mandates a technique and the finding demands one", mandatingContract, techniqueProse, "it survives every assertion",
                        SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE, true),
                // Against a contract that mandates nothing, the same prose describes a behavioural gap the tests can be made to see, so the finding keeps its round.
                Arguments.of("contract mandates nothing", silentContract, techniqueProse, "it survives every assertion", SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, true),
                // On a recursion exercise nearly every finding says "recursive" somewhere; an untested base case is ordinary oracle work the downgrade must not swallow.
                Arguments.of("finding merely mentions the mandated technique", mandatingContract, behaviouralProse, "add a discriminator",
                        SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, true));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("techniqueReclassificationCases")
    void aFindingIsDowngradedOnlyWhenTheContractAndTheFindingBothDemandAnUngradeableTechnique(String scenario, String rulesBody, String findingRequirement, String findingDetail,
            SpecFidelityReport.Kind expectedKind, boolean expectedBlocking) {
        acceptedCandidateWithSpecAndTests(rulesBody);
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(
                new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, findingRequirement, findingDetail))));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.specFidelityReport().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(expectedKind);
            assertThat(finding.isBlocking()).isEqualTo(expectedBlocking);
        });
        // An ungradeable technique blocks publication but has no repair surface, so it still spends no impossible repair round.
        boolean schedulable = expectedBlocking && expectedKind != SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE;
        verify(agentLoopRunner, schedulable ? atLeast(2) : times(1)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void anUngradeableTechniqueRuleBlocksPublicationWithoutInvalidatingMechanicalVerification() {
        // Covers the wiring rather than the detector: the orchestrator must call it and merge its findings into the report.
        acceptedCandidateWithSpecAndTests();
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());
        SpecFidelityReport.Finding techniqueRule = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE, "must be recursive",
                "behavioural tests cannot see how a result was produced");
        when(specFidelityCritic.detectUnenforceableTechniqueRules(any())).thenReturn(List.of(techniqueRule));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).as("an ungradeable technique rule is a disclosure, never a rejection").isTrue();
        assertThat(outcome.specFidelityReport().findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE);
            assertThat(finding.isBlocking()).isTrue();
            assertThat(finding.requirement()).contains("must be recursive");
        });
    }

    // --- Review availability ---

    @Test
    void aReviewThatCouldNotCompleteIsRetriedInsteadOfEndingTheRepairPhase() {
        // A review that returns no verdict reports "1 blocking quality gap" when it means "we could not review this"; the verdict fails open, but the repair work continues.
        acceptedCandidateWithSpecAndTests();
        SpecFidelityReport unavailable = SpecFidelityReport.qualityReviewUnavailable("the reviewer returned no verdict");
        SpecFidelityReport actionable = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, "a wrong parser passes", "add a discriminating assertion")));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(unavailable, actionable, actionable);

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        verify(specFidelityCritic, atLeast(2)).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(agentLoopRunner, atLeast(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void aSecondFailedReviewEndsTheRepairPhaseWithoutLoopingForever() {
        acceptedCandidateWithSpecAndTests();
        SpecFidelityReport unavailable = SpecFidelityReport.qualityReviewUnavailable("the reviewer returned no verdict");
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(unavailable);

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.REVIEW_UNAVAILABLE);
        assertThat(outcome.isMechanicallyVerified()).as("an unreviewable candidate that passed every mechanical gate still stands").isTrue();
        verify(specFidelityCritic, times(2)).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(agentLoopRunner, times(1)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    // --- Contract witnesses ---

    private static final ContractWitness WITNESS = new ContractWitness("R1", "testWitnessNegativeSalary",
            "@Test\nvoid testWitnessNegativeSalary() { assertEquals(0, parse(\"a|b|-5\"), \"negative is invalid\"); }", "accepts negative salary records");

    private static SpecFidelityCritic.ReferenceWitnessReview approvedForAdoption(ContractWitness witness) {
        return new SpecFidelityCritic.ReferenceWitnessReview(List.of(GenerationReviewSupport.approvedContractWitnessAvailable(witness)), List.of(), List.of(witness), List.of(),
                List.of(), List.of());
    }

    /** An accepted candidate whose workspace holds a SPEC and one graded test, the state the witness pass needs to run at all. */
    private void acceptedCandidateWithSpecAndTests() {
        acceptedCandidateWithSpecAndTests("| R1 | negative salary invalid |");
    }

    private void acceptedCandidateWithSpecAndTests(String rulesBody) {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(workspace.extractRepository(any(), anyString(), eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/RosterParserTest.java", "package p;\nclass RosterParserTest { }"), false));
        when(sandbox.copyOut(eq(SESSION_ID), anyString())).thenAnswer(invocation -> {
            String path = invocation.getArgument(1);
            return new FakeInteractiveSandbox().withFile(path, path.endsWith("/SPEC.md") ? "## Rules\n" + rulesBody : "").copyOut(SESSION_ID, path);
        });
    }

    @Test
    void validatedContractWitness_reachesTheReportWithoutFlippingTheVerdict() {
        acceptedCandidateWithSpecAndTests();
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(WITNESS));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new ContractWitnessOutcome(WITNESS, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any())).thenReturn(approvedForAdoption(WITNESS));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        assertThat(outcome.isMechanicallyVerified()).as("an advisory witness never unseats an accepted candidate").isTrue();
        assertThat(outcome.specFidelityReport().findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.CONTRACT_WITNESS_AVAILABLE);
            assertThat(finding.isBlocking()).as("a validated witness shows the test is legal, not that coverage is missing").isFalse();
            assertThat(finding.detail()).contains("testWitnessNegativeSalary");
        });
    }

    @Test
    void contractWitnessThatTheReferenceSolutionDoesNotSatisfy_neverReachesTheReport() {
        acceptedCandidateWithSpecAndTests();
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(WITNESS));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(List.of());

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.specFidelityReport().findings()).noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.CONTRACT_WITNESS_AVAILABLE);
    }

    @Test
    void witnessesProbeReferenceCorrectnessWhileSomethingElseStillBlocks() {
        // Optional adoption waits, but reference-correctness probing must not: another blocker cannot be allowed to hide a broken reference implementation.
        acceptedCandidateWithSpecAndTests();
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, "rollback", "a plausible wrong implementation survives"))));

        generate(() -> false);
        verify(specFidelityCritic, atLeastOnce()).authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void aWitnessNeverDisplacesABlockingRepair() {
        // Blocking findings are defects; a witness is an offer. If both are present the defect must be scheduled first.
        acceptedCandidateWithSpecAndTests();
        SpecFidelityReport blocking = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, "rollback", "a plausible wrong implementation survives")));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(blocking);
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(WITNESS));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new ContractWitnessOutcome(WITNESS, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")));

        generate(() -> false);
        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(agentLoopRunner, atLeast(2)).runSession(anyString(), any(), prompts.capture(), any(), anyInt(), any(), any(), any());
        assertThat(prompts.getAllValues().get(1)).as("the first repair addresses the blocker, not the witness").contains("review blockers");
    }

    // --- Termination reason: every exit of the attempt loop names itself ---

    /** The semantic repair budget also derives the attempt cap ({@link GenerationAttemptLoop#MAX_MECHANICAL_ATTEMPTS} + budget + 1). */
    private GenerationOrchestrator serviceWithRepairBudget(int maxSemanticRepairs) {
        return new GenerationOrchestrator(sandbox, workspace, agentLoopRunner, verifier, systemPromptService, structuralOracleSeeder, specFidelityCritic, 100, maxSemanticRepairs,
                stagedGenerationRunner, false, stageCheckService, new AgentTranscriptWriter(""), new ApprovedSpecRegistry());
    }

    @Test
    void aRepairBudgetOutsideTheReviewedRange_isRejectedRatherThanSilentlyDefaulted() {
        // Substituting the default for an out-of-range value makes the setting look applied while the run quietly stops repairing earlier than the deployment was tuned for.
        assertThatThrownBy(() -> serviceWithRepairBudget(0)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid generation attempt limits");
        assertThatThrownBy(() -> serviceWithRepairBudget(12 + 1)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid generation attempt limits");
    }

    @Test
    void repairBudgetSpentWithBlockersRemaining_terminatesAsRepairBudgetExhausted() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(reportWith("unbounded blocker", "secondary blocker"), reportWith("unbounded blocker"));

        GenerationOutcome outcome = serviceWithRepairBudget(1).generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null,
                null, _ -> {
                }, _ -> {
                });
        assertThat(outcome.isMechanicallyVerified()).as("the exercise still stands; only the repair budget ran out").isTrue();
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.REPAIR_BUDGET_EXHAUSTED);
    }

    @Test
    void lastAttemptWithBlockersRemaining_terminatesAsAttemptCapReached() {
        // Budget 1 caps attempts at MAX_MECHANICAL_ATTEMPTS + 1 + 1 = 6. Three pre-repair rejections, one repair, one post-repair correction, and the sixth attempt is the last.
        makeSolutionChangeOnEachExtraction();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("first"), rejected("second"), rejected("third"),
                accepted(), rejected("the repair broke the build"), accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(reportWith("unbounded blocker", "secondary blocker"), reportWith("unbounded blocker"));

        GenerationOutcome outcome = serviceWithRepairBudget(1).generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null,
                null, _ -> {
                }, _ -> {
                });
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);

        verify(agentLoopRunner, times(6)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void unavailableReviewAfterRepairRetainsTheReviewedPredecessor() {
        acceptedCandidateWithSpecAndTests();
        SpecFidelityReport reviewed = reportWith("boundary behavior is untested");
        SpecFidelityReport unavailable = SpecFidelityReport.qualityReviewUnavailable("the reviewer returned no verdict");
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(reviewed, unavailable, unavailable);
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Reviewed predecessor", "# Unreviewed repair");

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.REVIEW_UNAVAILABLE);
        assertThat(outcome.producedProblemStatement()).isEqualTo("# Reviewed predecessor");
        assertThat(outcome.specFidelityReport()).isEqualTo(reviewed);
    }

    // --- Per-round finding drain: the counts that tell a recurring finding apart from a fresh one of the same category ---

    /** Captures both halves of the progress channel: the human-readable lines and the structured round telemetry that rides on the same events. */
    private static final class RecordingProgressSink implements GenerationProgressSink {

        private final List<String> lines = new ArrayList<>();

        private final List<RepairRound> rounds = new ArrayList<>();

        @Override
        public void accept(String message) {
            lines.add(message);
        }

        @Override
        public void progress(String message, RepairRound round) {
            lines.add(message);
            rounds.add(round);
        }
    }

    private RecordingProgressSink generateRecordingProgress() {
        RecordingProgressSink sink = new RecordingProgressSink();
        service.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, sink, null, null, null, null, _ -> {
        }, _ -> {
        });
        return sink;
    }

    private void acceptedCandidateReviewedAs(SpecFidelityReport first, SpecFidelityReport... rest) {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(first, rest);
    }

    @Test
    void theSameFindingAfterARepair_isCountedAsCarriedOverRatherThanFresh() {
        acceptedCandidateReviewedAs(reportWith("emoji graphemes"), reportWith("emoji graphemes"));

        List<RepairRound> rounds = generateRecordingProgress().rounds;

        assertThat(rounds).hasSize(2);
        assertThat(rounds.get(0)).as("the first round has nothing to compare against").satisfies(round -> {
            assertThat(round.round()).isEqualTo(1);
            assertThat(round.attempt()).isEqualTo(1);
            assertThat(round.blocking()).isEqualTo(1);
            assertThat(round.carriedOver()).isZero();
            assertThat(round.drained()).isZero();
            assertThat(round.fresh()).isEqualTo(1);
        });
        assertThat(rounds.get(1)).as("the repair did not fix the named defect").satisfies(round -> {
            assertThat(round.carriedOver()).isEqualTo(1);
            assertThat(round.drained()).isZero();
            assertThat(round.fresh()).isZero();
        });
    }

    @Test
    void aDifferentFindingOfTheSameKind_isCountedAsDrainedPlusFreshRatherThanCarriedOver() {
        // Both rounds carry exactly one UNCOVERED_REQUIREMENT, so a Kind histogram cannot tell "unrepaired" from "bottomless well".
        acceptedCandidateReviewedAs(reportWith("emoji graphemes"), reportWith("CJK graphemes"), SpecFidelityReport.empty());

        List<RepairRound> rounds = generateRecordingProgress().rounds;

        assertThat(rounds).hasSizeGreaterThanOrEqualTo(2);
        assertThat(rounds.get(1)).satisfies(round -> {
            assertThat(round.blocking()).as("the category histogram is identical to the previous round").isEqualTo(1);
            assertThat(round.carriedOver()).isZero();
            assertThat(round.drained()).isEqualTo(1);
            assertThat(round.fresh()).isEqualTo(1);
        });
    }

    @Test
    void aRequirementWhoseTextMerelyStartsWithALetterAndDigits_keepsItsOwnIdentity() {
        acceptedCandidateReviewedAs(reportWith("r2d2 identifiers are rejected"), reportWith("identifiers are rejected"), SpecFidelityReport.empty());

        List<RepairRound> rounds = generateRecordingProgress().rounds;

        assertThat(rounds.get(1).carriedOver()).isZero();
        assertThat(rounds.get(1).fresh()).isEqualTo(1);
    }

    @Test
    void aMechanicallyRejectedAttempt_isNotAReviewRoundAndDoesNotResetTheBaseline() {
        // A rejected attempt empties the report without asking the reviewer anything; counting it as a round would report every finding drained when nothing was reviewed.
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted(), rejected("the repair broke the build"),
                accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(reportWith("emoji graphemes", "CJK graphemes"),
                reportWith("emoji graphemes"), SpecFidelityReport.empty());
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("# Verified", "# Broken repair", "# Corrected repair", "# Final");

        List<RepairRound> rounds = generateRecordingProgress().rounds;

        assertThat(rounds).extracting(RepairRound::attempt).as("only the attempts that were actually reviewed produce a round").containsExactly(1, 3, 4);
        assertThat(rounds.get(1)).satisfies(round -> {
            assertThat(round.round()).isEqualTo(2);
            assertThat(round.carriedOver()).as("the baseline survived the unreviewed attempt in between").isEqualTo(1);
            assertThat(round.drained()).isEqualTo(1);
        });
    }

    @Test
    void theRoundLine_readsAsProgressAndCarriesItsCountsOnTheSameEvent() {
        acceptedCandidateReviewedAs(reportWith("emoji graphemes", "CJK graphemes"), reportWith("CJK graphemes"), SpecFidelityReport.empty());

        RecordingProgressSink sink = generateRecordingProgress();

        assertThat(sink.lines).as("the existing human-readable lines are kept; the telemetry is additive")
                .anySatisfy(line -> assertThat(line).contains("The review found", "1 blocking"));
        assertThat(sink.lines).anySatisfy(line -> assertThat(line).contains("Quality review round 2", "1 still open from the previous round", "1 resolved", "0 new"));
        assertThat(sink.lines).anySatisfy(line -> assertThat(line).contains("Quality review round 3", "no issues remain"));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aFailingContractWitnessAuthoringPassCostsTheExerciseNothing(boolean operatorCancelled) {
        // Unavailable probes preserve the verified exercise, but must not claim that executable quality review completed.
        acceptedCandidateWithSpecAndTests();
        AtomicBoolean cancelled = new AtomicBoolean();
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenAnswer(invocation -> {
            cancelled.set(operatorCancelled);
            throw new IllegalStateException("provider down");
        });

        GenerationOutcome outcome = generate(cancelled::get);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        assertThat(outcome.specFidelityReport().findings()).noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.CONTRACT_WITNESS_AVAILABLE);
        assertThat(outcome.terminationReason()).isEqualTo(operatorCancelled ? TerminationReason.CANCELLED : TerminationReason.REVIEW_UNAVAILABLE);
        verify(specFidelityCritic).authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void aContractWitnessProbeInfrastructureFailurePreservesTheVerifiedPreReviewCheckpoint() {
        acceptedCandidateWithSpecAndTests();
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(WITNESS));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any()))
                .thenThrow(new DifferentialVerifier.VerificationInfrastructureException("restore failed", new IllegalStateException("session lost")));

        GenerationOutcome outcome = generate(() -> false);
        assertThat(outcome.isMechanicallyVerified()).isTrue();
        assertThat(outcome.terminationReason()).isEqualTo(TerminationReason.RUN_FAILED);
        assertThat(outcome.specFidelityReport().findings()).singleElement()
                .satisfies(finding -> assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE));
    }

    @Test
    void effortProfile_replacesTheEngineWithProfilePinnedCollaboratorsAndItsOwnTurnBudget() {
        when(agentLoopRunner.forSettings(any())).thenReturn(agentLoopRunner);
        when(specFidelityCritic.forSettings(any())).thenReturn(specFidelityCritic);
        when(stagedGenerationRunner.forSettings(any(), any(), any())).thenReturn(stagedGenerationRunner);
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        HyperionGenerationSettings draft = new HyperionGenerationSettings("draft", "Quick draft", 20, java.time.Duration.ofMinutes(12), 600_000L, false, "CONTINUOUS", 64_000,
                "testpreset", null, false, false);

        newService().generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, () -> false, null, null, null, null, draft, _ -> {
        }, _ -> {
        });
        verify(agentLoopRunner).forSettings(draft);
        verify(specFidelityCritic).forSettings(draft);
        verify(stagedGenerationRunner).forSettings(eq(draft), any(), any());
        // 20 from the profile, not the 100 this service was constructed with.
        verify(agentLoopRunner).runSession(anyString(), any(), anyString(), any(), eq(20), any(), any(), any());
    }

    @Test
    void withoutAnEffortProfile_theEngineIsNotDerivedAtAll() {
        // A deployment that configures no profiles keeps running on the shared singletons.
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));

        generate(() -> false);
        verify(agentLoopRunner, never()).forSettings(any());
        verify(specFidelityCritic, never()).forSettings(any());
        verify(stagedGenerationRunner, never()).forSettings(any(), any(), any());
    }

    // === Sandbox teardown versus artifact capture (job a1f1d61a) ===

    /** Dispatches worker cancellation from outside the generation thread. */
    private AtomicReference<Runnable> captureCancelHook() {
        return new AtomicReference<>(service::requestCancel);
    }

    /**
     * Runs the cancel hook the way the production dispatch does — on the worker cancellation executor rather than the generation thread — and asserts that it
     * came back. A hook that blocked here would stall every unrelated cancellation queued behind it on that shared executor.
     */
    private static void dispatchOnCancellationExecutor(Runnable cancelHook) {
        Thread cancellationExecutor = new Thread(cancelHook, "cancellation-executor");
        cancellationExecutor.start();
        try {
            cancellationExecutor.join(TimeUnit.SECONDS.toMillis(5));
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        assertThat(cancellationExecutor.isAlive()).as("the cancel hook must not block on the capture that is in flight").isFalse();
    }

    /**
     * The incident: the provider threw during authoring, {@code markUncertain} requested a system cancellation, and the cancel hook destroyed the session while the diagnostic
     * capture was copying the repositories out — so all three copy-outs failed and the run retained nothing.
     */
    @Test
    void aCancellationArrivingWhileTheWorkIsCopiedOut_isDeferredAndEveryCopyOutStillSucceeds() {
        AtomicReference<Runnable> cancelHook = captureCancelHook();
        AtomicBoolean cancelled = new AtomicBoolean();
        List<String> sandboxEvents = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean sessionDestroyed = new AtomicBoolean();
        doAnswer(invocation -> {
            sandboxEvents.add("destroy");
            sessionDestroyed.set(true);
            return null;
        }).when(sandbox).destroySession(SESSION_ID);
        when(workspace.extractRepository(any(), anyString(), any(), any())).thenAnswer(invocation -> {
            RepositoryRole type = invocation.getArgument(2);
            sandboxEvents.add("copyOut:" + type.name());
            if (sessionDestroyed.get()) {
                throw new IllegalStateException("Remote sandbox operation COPY_OUT failed: session " + SESSION_ID + " is not active on this build agent");
            }
            if (type == RepositoryRole.SOLUTION) {
                // The observed timing: the destroy is queued about a second before the capture path runs, and lands while it is mid-copy.
                dispatchOnCancellationExecutor(cancelHook.get());
            }
            return new GenerationWorkspace.RepositoryExtraction(Map.of("src/Attempt.java", "candidate from " + type), false);
        });
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            cancelled.set(true);
            throw new IllegalStateException("OpenAIIoException while streaming the provider response");
        });

        GenerationOutcome outcome = service.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, cancelled::get, null, null, null, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.capturedProducedFiles()).as("the work the failed run produced is retained rather than lost with the session").containsKeys(RepositoryRole.SOLUTION,
                RepositoryRole.TEMPLATE, RepositoryRole.TESTS);

        assertThat(sandboxEvents).containsSubsequence("copyOut:SOLUTION", "copyOut:TEMPLATE", "copyOut:TESTS", "destroy");
        assertThat(sandboxEvents).last().as("the session is torn down only once its work has been copied out").isEqualTo("destroy");
        verify(sandbox, times(1)).destroySession(SESSION_ID);
    }

    /** Once the session really is gone, the capture path must skip its copy-outs rather than issue calls that can only fail and log "Could not extract … files". */
    @Test
    void aCaptureStartingAfterTheSessionWasDestroyed_issuesNoCopyOutsAtAll() {
        AtomicReference<Runnable> cancelHook = captureCancelHook();
        AtomicBoolean cancelled = new AtomicBoolean();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            cancelled.set(true);
            dispatchOnCancellationExecutor(cancelHook.get());
            throw new IllegalStateException("OpenAIIoException while streaming the provider response");
        });

        GenerationOutcome outcome = service.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, cancelled::get, null, null, null, null, null, _ -> {
        }, _ -> {
        });
        assertThat(outcome.capturedProducedFiles()).isEmpty();

        verify(workspace, never()).extractRepository(any(), anyString(), any(), any());
        verify(workspace, never()).cleanTransientBuildOutputs(any(), anyString());
        verify(workspace, never()).extractProblemStatement(any(), anyString());
        verify(sandbox, times(1)).destroySession(SESSION_ID);
    }

    /** A run that dies during the artifacts stage keeps what that stage authored, because the stage boundary snapshotted it while the sandbox was still alive. */
    @Test
    void aProviderFailureAfterAnAuthoringStageBoundary_retainsThatStagesSnapshot() {
        GenerationOrchestrator stagedService = newService(true);
        AtomicReference<Runnable> cancelHook = new AtomicReference<>(stagedService::requestCancel);
        AtomicBoolean cancelled = new AtomicBoolean();
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenAnswer(invocation -> {
                    Consumer<GenerationStage> stageBoundarySink = invocation.getArgument(15);
                    stageBoundarySink.accept(GenerationStage.TESTS);
                    // markUncertain -> requestSystemCancellation -> the hook is dispatched on the cancellation executor, and the session dies.
                    cancelled.set(true);
                    dispatchOnCancellationExecutor(cancelHook.get());
                    throw new IllegalStateException("OpenAIIoException while streaming the provider response");
                });

        GenerationOutcome outcome = stagedService.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, cancelled::get, null, null, null, null, null,
                _ -> {
                }, _ -> {
                });
        assertThat(outcome.capturedProducedFiles()).as("the snapshot taken at the end of the artifacts stage survives the dead session").containsKey(RepositoryRole.SOLUTION);
        assertThat(outcome.capturedProducedFiles().get(RepositoryRole.SOLUTION)).containsKey("src/Attempt.java");

        // Three: the stage boundary's own copy-out. The dead session is never asked again.
        verify(workspace, times(3)).extractRepository(any(), anyString(), any(), any());
    }

    /** Without a completed stage there is nothing to fall back to, and the run must still not issue copy-outs against a destroyed session. */
    @Test
    void aProviderFailureBeforeAnyStageBoundary_retainsNothingAndStillIssuesNoCopyOuts() {
        GenerationOrchestrator stagedService = newService(true);
        AtomicReference<Runnable> cancelHook = new AtomicReference<>(stagedService::requestCancel);
        AtomicBoolean cancelled = new AtomicBoolean();
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenAnswer(invocation -> {
                    cancelled.set(true);
                    dispatchOnCancellationExecutor(cancelHook.get());
                    throw new IllegalStateException("OpenAIIoException while streaming the provider response");
                });

        GenerationOutcome outcome = stagedService.generate(exercise, SEED, "Build a bubble sort exercise.", JOB_ID, Mode.GENERATE, cancelled::get, null, null, null, null, null,
                _ -> {
                }, _ -> {
                });
        assertThat(outcome.capturedProducedFiles()).isEmpty();

        verify(workspace, never()).extractRepository(any(), anyString(), any(), any());
    }
}
