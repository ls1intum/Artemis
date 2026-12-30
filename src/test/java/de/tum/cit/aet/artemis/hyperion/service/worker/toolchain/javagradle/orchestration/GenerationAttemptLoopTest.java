package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.ai.chat.model.ChatResponse;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief.Mode;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopResult;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopRunner;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderUsageSink;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.FakeInteractiveSandbox;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.RepositoryRole;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.AgentTranscriptWriter;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.GenerationStage;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.SandboxAgentTools;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.ContractWitness;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.SemanticMutant;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.SpecFidelityCritic;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.ContractWitnessOutcome;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.DifferentialVerifier;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SeededStructuralTests;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SemanticMutantOutcome;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SemanticMutantOutcome.Disposition;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StageChecks;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StructuralOracleSeeder;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.VerificationRequest;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.GenerationWorkspace;

/**
 * The attempt loop's own decisions, driven through {@link GenerationAttemptLoop#run()} rather than through {@link GenerationOrchestrator#generate}. Everything the
 * owning service's public seam can observe — termination reasons, finding-drain counts, the mechanical/semantic interleaving, the ADAPT budget clamp — stays covered in
 * {@code GenerationOrchestratorTest}. Covered here is what that seam cannot reach:
 * <ul>
 * <li>the repair <b>scope</b> handed to the agent tools: the service builds {@code SandboxAgentTools} internally, so no caller of {@code generate} can see which write barrier a
 * repair round runs under;</li>
 * <li>the loop's <b>fairness bookkeeping</b> across rounds ({@code markSurfaceRepaired}), which decides what state {@link SemanticRepairBatch#next} is asked about — the reply
 * itself is a pure function covered by {@code SemanticRepairBatchTest};</li>
 * <li>budgets and caps at a <b>configured boundary</b>: the service derives the attempt cap from the repair budget, so a degenerate or exact-boundary configuration is only
 * reachable by constructing the loop directly.</li>
 * </ul>
 */
class GenerationAttemptLoopTest {

    private static final String SESSION_ID = FakeInteractiveSandbox.SESSION_ID;

    private static final String SPEC_PATH = GenerationWorkspace.WORKSPACE + "/SPEC.md";

    private GenerationOrchestrator service;

    private GenerationWorkspace workspace;

    private AgentLoopRunner agentLoopRunner;

    private DifferentialVerifier verifier;

    private StructuralOracleSeeder structuralOracleSeeder;

    private StageChecks stageChecks;

    private SpecFidelityCritic specFidelityCritic;

    private StagedGenerationRunner stagedGenerationRunner;

    private SandboxAgentTools baseTools;

    private FakeInteractiveSandbox sandbox;

    private GenerationInput exercise;

    /** Every specification the run published to the instructor, in order. */
    private final List<String> publishedSpecs = new ArrayList<>();

    /** Every instructor-facing progress line the run emitted, in order. */
    private final List<String> progressLines = new ArrayList<>();

    /** The run's provider usage sink; replaced by the tests that assert what the loop pushes to it. */
    private Consumer<ChatResponse> usageSink = response -> {
    };

    @BeforeEach
    void setUp() {
        service = mock(GenerationOrchestrator.class);
        when(service.preserveBriefScaffolding(any(), anyString(), any(), any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        workspace = mock(GenerationWorkspace.class);
        agentLoopRunner = mock(AgentLoopRunner.class);
        verifier = mock(DifferentialVerifier.class);
        structuralOracleSeeder = mock(StructuralOracleSeeder.class);
        stageChecks = mock(StageChecks.class);
        specFidelityCritic = mock(SpecFidelityCritic.class);
        // These fixtures model contract-valid mutants; individual tests replace this decision to exercise rejected or unavailable authority.
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            List<ContractWitnessOutcome> outcomes = invocation.getArgument(2);
            if (outcomes == null) {
                return SpecFidelityCritic.ReferenceWitnessReview.empty(); // Mockito invokes the previous answer while a test replaces this stub.
            }
            return new SpecFidelityCritic.ReferenceWitnessReview(List.of(), List.of(), outcomes.stream()
                    .filter(outcome -> outcome.disposition() == ContractWitnessOutcome.Disposition.REFERENCE_PASSED_MUTANT_FAILED).map(ContractWitnessOutcome::witness).toList(),
                    List.of(), List.of(), List.of());
        });
        stagedGenerationRunner = mock(StagedGenerationRunner.class);
        when(stagedGenerationRunner.withTurnLimit(anyInt())).thenReturn(stagedGenerationRunner);
        // A mock, not the shared fake: the repair scope is a write barrier with no reader, so the call carrying the scheduled surface's roots is the only observable form.
        baseTools = mock(SandboxAgentTools.class);
        sandbox = new FakeInteractiveSandbox();
        progressLines.clear();
        publishedSpecs.clear();
        usageSink = response -> {
        };

        exercise = mock(GenerationInput.class);
        when(exercise.id()).thenReturn(42L);

        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()));
        when(structuralOracleSeeder.seedIfStructuralDiff(any(), anyString(), any())).thenReturn(SeededStructuralTests.EMPTY);
        when(workspace.extractRepository(any(), anyString(), any(), any())).thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of(), false));
        java.util.concurrent.atomic.AtomicInteger candidate = new java.util.concurrent.atomic.AtomicInteger();
        when(workspace.extractProblemStatement(any(), anyString())).thenAnswer(ignored -> "PROBLEM STATEMENT " + candidate.incrementAndGet());
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());
        when(specFidelityCritic.detectMessagelessAssertions(any())).thenReturn(List.of());
        when(specFidelityCritic.detectUnenforceableTechniqueRules(any())).thenReturn(List.of());
        SpecFidelityCritic renderingDelegate = new SpecFidelityCritic(null, JsonMapper.builder().build());
        when(specFidelityCritic.renderForRetryPrompt(any())).thenAnswer(invocation -> renderingDelegate.renderForRetryPrompt(invocation.getArgument(0)));
    }

    @Test
    void everyAttemptThatStartsIsPushedToTheUsageSink_includingTheOnesThatNeverProduceAnOutcome() {
        ProviderUsageSink recordingSink = mock(ProviderUsageSink.class);
        usageSink = recordingSink;
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("still invalid"));

        GenerationAttemptLoop loop = newGenerateLoop(3, 5);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
        verify(recordingSink, times(3)).recordAttempt();
    }

    @Test
    void retriesConsumeOnlyTheRemainingSharedAuthoringBudget() {
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            int remaining = invocation.getArgument(4);
            return loopSession(new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, Math.min(60, remaining), "incomplete artifacts"));
        });
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("still invalid"));
        GenerationAttemptLoop loop = newGenerateLoop(10, 1);
        loop.run();
        ArgumentCaptor<Integer> limits = ArgumentCaptor.forClass(Integer.class);
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), limits.capture(), any(), any(), any());
        assertThat(limits.getAllValues()).containsExactly(100, 40);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REPAIR_BUDGET_EXHAUSTED);
        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNull();
    }

    /** A loop over the fixture above. The mode also decides the semantic repair budget's ceiling. */
    private GenerationAttemptLoop newLoop(Mode mode, int maxGenerationAttempts, int maxSemanticRepairs) {
        return newLoop(mode, maxGenerationAttempts, maxSemanticRepairs, false);
    }

    private GenerationAttemptLoop newLoop(Mode mode, int maxGenerationAttempts, int maxSemanticRepairs, boolean stagedGenerationEnabled) {
        return newLoop(mode, maxGenerationAttempts, maxSemanticRepairs, stagedGenerationEnabled, () -> false);
    }

    private GenerationAttemptLoop newLoop(Mode mode, int maxGenerationAttempts, int maxSemanticRepairs, boolean stagedGenerationEnabled, BooleanSupplier cancelled) {
        GenerationAttemptLoop.Dependencies dependencies = new GenerationAttemptLoop.Dependencies(workspace, agentLoopRunner, verifier, structuralOracleSeeder, stageChecks,
                specFidelityCritic, stagedGenerationRunner, new AgentTranscriptWriter(""), stagedGenerationEnabled, 100, maxGenerationAttempts, maxSemanticRepairs);
        GenerationWorkspace.WorkspaceSeed workspaceSeed = new GenerationWorkspace.WorkspaceSeed(Map.of(), Map.of(), Map.of(), Map.of());
        AuthoringStageCapture capture = new AuthoringStageCapture(service, workspace, sandbox, SESSION_ID,
                new SandboxSessionLifecycle(SESSION_ID, () -> service.destroyQuietly(sandbox, SESSION_ID)), workspaceSeed, Map.of(), Map.of(), null);
        GenerationAttemptLoop.RunContext context = new GenerationAttemptLoop.RunContext(exercise, mode, sandbox, SESSION_ID, workspaceSeed, Map.of(), Map.of(), null, Set.of(),
                "Build a bubble sort exercise.", true, true, "SYSTEM_PROMPT", "FIRST_PROMPT", baseTools, baseTools, cancelled, progressLines::add, usageSink, capture,
                publishedSpecs::add, candidate -> {
                });
        return new GenerationAttemptLoop(service, dependencies, context);
    }

    private GenerationAttemptLoop newGenerateLoop(int maxGenerationAttempts, int maxSemanticRepairs) {
        return newLoop(Mode.GENERATE, maxGenerationAttempts, maxSemanticRepairs);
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

    @Test
    void anAdaptAttemptThatRanOutOfStepsWithoutEditingIsNotVerified_andIsAskedToEditFirst() {
        // The baseline problem statement is null, so an empty read-back means the workspace is byte-identical to the seeded exercise.
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("");
        AgentLoopResult exhausted = new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, 20, "");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(exhausted));

        GenerationAttemptLoop loop = newLoop(Mode.ADAPT, 3, 1);

        assertThat(loop.run()).isNull();
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
        assertThat(loop.verification()).isNull();
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(agentLoopRunner, times(3)).runSession(anyString(), any(), prompts.capture(), any(), anyInt(), any(), any(), any());
        assertThat(prompts.getAllValues().get(0)).isEqualTo("FIRST_PROMPT");
        assertThat(prompts.getAllValues().subList(1, 3)).allSatisfy(
                prompt -> assertThat(prompt).contains("reached its step limit before making any change", "Edit first", "ADAPTATION REQUEST", "Build a bubble sort exercise.")
                        .doesNotContain("rejected by the differential verifier"));
        assertThat(progressLines).contains("The step limit was reached before any change was made; asking the agent to edit first.")
                .doesNotContain("Building the solution and starter code against the generated tests");
    }

    @Test
    void anAdaptAttemptThatEditsAfterBeingAskedToIsVerifiedNormally() {
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("", "Adapted statement");
        when(specFidelityCritic.critiqueAdaptation(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());
        AgentLoopResult exhausted = new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, 20, "");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(exhausted), loopSession(completed()));

        GenerationAttemptLoop loop = newLoop(Mode.ADAPT, 3, 1);

        assertThat(loop.run()).isNull();
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        verify(verifier, times(1)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void repeatedNoEditAdaptAttemptsAreBoundedByTheMechanicalPhaseEvenUnderALargeAttemptCap() {
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("");
        AgentLoopResult exhausted = new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, 20, "");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(exhausted));

        GenerationAttemptLoop loop = newLoop(Mode.ADAPT, 20, 1);

        assertThat(loop.run()).isNull();
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.MECHANICAL_REPAIR_EXHAUSTED);
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        verify(agentLoopRunner, times(GenerationAttemptLoop.MAX_MECHANICAL_ATTEMPTS)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void aGenerateAttemptThatRanOutOfStepsWithoutEditingIsStillVerified() {
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("");
        AgentLoopResult exhausted = new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, 20, "");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(exhausted));

        GenerationAttemptLoop loop = newGenerateLoop(1, 0);
        loop.run();

        verify(verifier, times(1)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    /**
     * A fresh repair session that spends its whole budget inspecting leaves the rejected candidate unchanged. It is asked to edit first, with the rejection evidence repeated,
     * instead of ending the run as a resubmission it never chose; the mechanical phase still bounds it.
     */
    @Test
    void aRepairAttemptThatRanOutOfStepsWithoutEditingIsAskedToEditFirstWithTheRejectionEvidence() {
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Generated statement");
        String evidence = "The solution does not pass its own tests (1 failing of 5).\nSolution failure evidence (sanitized, untrusted excerpts):\n- addsInterest: expected: <105.0> but was: <100.0>";
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected(evidence));
        AgentLoopResult exhausted = new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, 20, "");
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenReturn(loopSession(completed()), loopSession(exhausted));

        GenerationAttemptLoop loop = newGenerateLoop(10, 1);

        assertThat(loop.run()).isNull();
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.MECHANICAL_REPAIR_EXHAUSTED);
        verify(verifier, times(1)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(agentLoopRunner, times(GenerationAttemptLoop.MAX_MECHANICAL_ATTEMPTS)).runSession(anyString(), any(), prompts.capture(), any(), anyInt(), any(), any(), any());
        assertThat(prompts.getAllValues().get(1)).contains("rejected by the differential verifier", "- addsInterest: expected: <105.0> but was: <100.0>")
                .doesNotContain("without changing any file");
        assertThat(prompts.getAllValues().subList(2, GenerationAttemptLoop.MAX_MECHANICAL_ATTEMPTS)).allSatisfy(prompt -> assertThat(prompt)
                .contains("reached its step limit without changing any file", "Edit first", "- addsInterest: expected: <105.0> but was: <100.0>", "Build a bubble sort exercise."));
        assertThat(progressLines).contains("The step limit was reached before any change was made; asking the agent to edit first.");
    }

    @Test
    void aChangedSpecificationIsNotTheSameRejectedVerificationInput() {
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Generated statement");
        sandbox.withFile(SPEC_PATH, "## Rules\nR1. The original contract.");
        AtomicInteger verifications = new AtomicInteger();
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenAnswer(invocation -> {
            if (verifications.incrementAndGet() == 1) {
                sandbox.withFile(SPEC_PATH, "## Rules\nR1. The redesigned contract.");
            }
            return rejected("still invalid");
        });

        GenerationAttemptLoop loop = newGenerateLoop(10, 1);

        assertThat(loop.run()).isNull();
        assertThat(verifications).hasValue(2);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.UNCHANGED_CANDIDATE_RESUBMITTED);
    }

    @Test
    void aRepairSessionThatStopsOnItsOwnWithTheRejectedCandidateStillEndsTheRun() {
        when(workspace.extractProblemStatement(any(), anyString())).thenReturn("Generated statement");
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("still invalid"));

        GenerationAttemptLoop loop = newGenerateLoop(10, 1);

        assertThat(loop.run()).isNull();
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.UNCHANGED_CANDIDATE_RESUBMITTED);
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void anAgentErrorCarriesTheLoopsStopCauseIntoTheOutcome() {
        String cause = "The agent session stopped: The build environment stopped responding on turn 7.";
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any()))
                .thenReturn(loopSession(new AgentLoopResult(AgentLoopResult.Status.ERROR, 7, "inspecting", cause)));

        GenerationAttemptLoop loop = newGenerateLoop(3, 1);
        GenerationOutcome outcome = loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.AGENT_ERROR);
        assertThat(outcome).isNotNull();
        assertThat(outcome.errorMessage()).isEqualTo(cause);
    }

    @Test
    void preservesTheStagedRunnersSpecificFailureReason() {
        AgentLoopResult failed = new AgentLoopResult(AgentLoopResult.Status.ERROR, 2, "No exercise concept passed.");
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(failed, null, List.of(), TerminationReason.NO_ADMISSIBLE_CONCEPT));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 1, 0, true);
        GenerationOutcome outcome = loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.NO_ADMISSIBLE_CONCEPT);
        assertThat(outcome).isNotNull();
        assertThat(outcome.errorMessage()).isEqualTo("No generated exercise concept satisfied the instructor brief and learning-fit review.");
    }

    @Test
    void completingAnApprovedAssessmentUsesTheNextExistingAttemptBeforeAnyVerification() {
        var continuation = stubExecutableContinuation();
        ProviderUsageSink accounting = mock(ProviderUsageSink.class);
        usageSink = accounting;
        when(stagedGenerationRunner.resume(Mockito.eq(continuation), any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(),
                anyBoolean(), anyBoolean(), any(), any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 0, true);
        loop.run();

        verify(accounting, times(2)).recordAttempt();
        // The paused outcome consumed 60 of the job's 100 turns, so the continuation may use only the remaining 40.
        var limits = Mockito.inOrder(stagedGenerationRunner);
        limits.verify(stagedGenerationRunner).withTurnLimit(100);
        limits.verify(stagedGenerationRunner).withTurnLimit(40);
        verify(verifier, times(1)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
        verify(agentLoopRunner, never()).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void anExecutableContinuationCannotExceedTheExistingAttemptCap() {
        stubExecutableContinuation();

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 1, 0, true);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
        verify(stagedGenerationRunner, never()).resume(any(), any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(),
                anyBoolean(), any(), any());
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    private StagedAssessmentContinuation stubExecutableContinuation() {
        var continuation = new StagedAssessmentContinuation(java.time.Instant.now(), 0, "approved SPEC", "complete current artifacts", List.of(), List.of(), GenerationStage.TESTS,
                null);
        var paused = new StagedGenerationRunner.StagedRunOutcome(new AgentLoopResult(AgentLoopResult.Status.BUDGET_EXHAUSTED, 60, "current workspace"), null, List.of(), null,
                List.of(), continuation);
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(paused);
        return continuation;
    }

    @ParameterizedTest
    @EnumSource(value = Mode.class, names = { "GENERATE", "ADAPT" })
    void unstagedCandidatesRetainExecutedLearnerTestBypassFindings(Mode mode) {
        stubSchedulerFixture();
        var bypass = SemanticMutant.emptyStudentTests("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }");
        when(verifier.probeStudentTestAssertions(any(), anyString(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(bypass, Disposition.SURVIVED_GRADED_SUITE)));

        GenerationAttemptLoop loop = newLoop(mode, 1, 0, false);
        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        assertThat(loop.lastMechanicallyVerifiedCandidate().verification().mechanicallyVerified()).isTrue();
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        verify(stagedGenerationRunner, never()).requestAssessmentRedesign(any(), anyString(), any(), anyString(), any());
    }

    @ParameterizedTest
    @EnumSource(value = SemanticMutant.Evidence.class, names = { "PRINTED_TRANSCRIPT", "EMPTY_STUDENT_TESTS", "NON_FAILING_STUDENT_TESTS", "ALWAYS_FAILING_STUDENT_TESTS" })
    void aMechanicallyValidDraftRetainsExecutedAssessmentDefects(SemanticMutant.Evidence evidence) {
        stubSchedulerFixture();
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("missing executable artifacts"), accepted());
        var bypass = switch (evidence) {
            case EMPTY_STUDENT_TESTS -> SemanticMutant.emptyStudentTests("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }");
            case NON_FAILING_STUDENT_TESTS -> SemanticMutant.nonFailingStudentTests("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }");
            case ALWAYS_FAILING_STUDENT_TESTS -> SemanticMutant.alwaysFailingStudentTests("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }");
            default -> SemanticMutant.printedTranscript("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }", "Scheduler");
        };
        if (bypass.testsLearnerAssertions()) {
            when(verifier.probeStudentTestAssertions(any(), anyString(), any(), any(), any(), any(), any(), any(), any()))
                    .thenReturn(List.of(new SemanticMutantOutcome(bypass, Disposition.SURVIVED_GRADED_SUITE)));
        }
        else {
            when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                    .thenReturn(List.of(new SemanticMutantOutcome(bypass, Disposition.SURVIVED_GRADED_SUITE)));
        }

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 0, true);
        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        assertThat(loop.lastMechanicallyVerifiedCandidate().verification().mechanicallyVerified()).isTrue();
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().hasBlockingFindings()).isTrue();
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
    }

    @ParameterizedTest
    @EnumSource(value = SemanticMutant.Evidence.class, names = { "PRINTED_TRANSCRIPT", "EMPTY_STUDENT_TESTS", "NON_FAILING_STUDENT_TESTS", "ALWAYS_FAILING_STUDENT_TESTS" })
    void anInconclusiveAssessmentKeepsADraftWithAnExplicitReviewFinding(SemanticMutant.Evidence evidence) {
        stubSchedulerFixture();
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(accepted());
        var bypass = switch (evidence) {
            case EMPTY_STUDENT_TESTS -> SemanticMutant.emptyStudentTests("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }");
            case NON_FAILING_STUDENT_TESTS -> SemanticMutant.nonFailingStudentTests("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }");
            case ALWAYS_FAILING_STUDENT_TESTS -> SemanticMutant.alwaysFailingStudentTests("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }");
            default -> SemanticMutant.printedTranscript("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }", "Scheduler");
        };
        if (bypass.testsLearnerAssertions()) {
            when(verifier.probeStudentTestAssertions(any(), anyString(), any(), any(), any(), any(), any(), any(), any()))
                    .thenReturn(List.of(new SemanticMutantOutcome(bypass, Disposition.INCONCLUSIVE)));
        }
        else {
            when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                    .thenReturn(List.of(new SemanticMutantOutcome(bypass, Disposition.INCONCLUSIVE)));
        }

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 1, 0, true);
        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings())
                .anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        verify(stagedGenerationRunner, never()).requestAssessmentRedesign(any(), anyString(), any(), anyString(), any());
    }

    @Test
    void anAuthoritativeBypassUsesAnExistingAttemptForSpecReapprovalBeforeTheFirstCheckpoint() {
        stubSchedulerFixture();
        AtomicInteger attempts = new AtomicInteger();
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenAnswer(invocation -> {
                    attempts.set(1);
                    return new StagedGenerationRunner.StagedRunOutcome(completed(), null);
                });
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            attempts.set(2);
            return loopSession(completed());
        });
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any())).thenAnswer(invocation -> new GenerationWorkspace.RepositoryExtraction(
                Map.of("test/SchedulerTest.java", "class SchedulerTest { int revision" + attempts.get() + "; }"), false));
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("missing executable artifacts"), accepted(),
                accepted());
        var bypass = SemanticMutant.printedTranscript("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }", "Scheduler");
        AtomicInteger executions = new AtomicInteger();
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            Set<String> skipped = invocation.getArgument(8);
            if (skipped.contains(bypass.solutionPath())) {
                return List.of();
            }
            executions.incrementAndGet();
            return List.of(new SemanticMutantOutcome(bypass, attempts.get() == 2 ? Disposition.SURVIVED_GRADED_SUITE : Disposition.KILLED_BY_GRADED_SUITE));
        });
        var continuation = new StagedAssessmentContinuation(java.time.Instant.now(), 0, "approved", "executed bypass", List.of(), List.of(), GenerationStage.SPEC,
                "executed bypass");
        when(stagedGenerationRunner.requestAssessmentRedesign(any(), anyString(), any(), anyString(), any())).thenReturn(continuation);
        when(stagedGenerationRunner.resume(Mockito.eq(continuation), any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(),
                anyBoolean(), anyBoolean(), any(), any())).thenAnswer(invocation -> {
                    assertThat(invocation.<String>getArgument(4)).isEqualTo(invocation.<String>getArgument(5));
                    attempts.set(3);
                    return new StagedGenerationRunner.StagedRunOutcome(completed(), null);
                });
        ProviderUsageSink accounting = mock(ProviderUsageSink.class);
        usageSink = accounting;

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 3, 0, true);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 3");
        assertThat(executions).hasValue(2);
        verify(accounting, times(3)).recordAttempt();
    }

    @Test
    void cancellationDuringAuthoritativeAssessmentCannotRevokeTheApprovedContract() {
        stubSchedulerFixture();
        AtomicBoolean cancelled = new AtomicBoolean();
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null));
        var bypass = SemanticMutant.printedTranscript("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }", "Scheduler");
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            cancelled.set(true);
            return List.of(new SemanticMutantOutcome(bypass, Disposition.SURVIVED_GRADED_SUITE));
        });

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 0, true, cancelled::get);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CANCELLED);
        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().hasBlockingFindings()).isTrue();
        verify(stagedGenerationRunner, never()).requestAssessmentRedesign(any(), anyString(), any(), anyString(), any());
    }

    @Test
    void aServerDefectStopsTheRunInsteadOfAskingForAnotherRepair() {
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class)))
                .thenReturn(rejected(VerificationResult.SERVER_DEFECT_PREFIX + " the server-owned structural check(s) [testClass[Stack]] fail on the reference solution."));

        GenerationAttemptLoop loop = newGenerateLoop(4, 2);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ENVIRONMENT_UNAVAILABLE);
        verify(agentLoopRunner, times(1)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
        assertThat(progressLines).anyMatch(line -> line.contains("server-side defect that no repair can fix"));
    }

    @Test
    void aSubmittedOwnershipConflictCannotSilentlyChangeTheContractOrBecomeASavedCandidate() {
        String notice = "Supplied Client depends on missing learner type Car";
        when(stageChecks.givenOwnershipConflict(any(), anyString())).thenReturn(Optional.of(notice));
        GenerationAttemptLoop loop = newGenerateLoop(1, 1);
        loop.run();

        assertThat(publishedSpecs).isEmpty();
        assertThat(loop.verification().mechanicallyVerified()).isFalse();
        assertThat(loop.verification().reasons()).contains(notice);
        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNull();
        verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
    }

    @Test
    void nonImprovingSemanticRepairStopsAndPreservesThePreviousCheckpoint() {
        SpecFidelityReport blocker = report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION);
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(blocker, blocker);
        GenerationOutcome preserved = mock(GenerationOutcome.class);
        when(service.preserveCandidate(any(), any(), anyString(), any())).thenReturn(preserved);

        GenerationAttemptLoop loop = newGenerateLoop(4, 3);

        assertThat(loop.run()).isSameAs(preserved);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REPAIR_DID_NOT_IMPROVE);
        ArgumentCaptor<GenerationAttemptLoop.CandidateSnapshot> checkpoint = ArgumentCaptor.forClass(GenerationAttemptLoop.CandidateSnapshot.class);
        verify(service, times(3)).preserveCandidate(checkpoint.capture(), any(), anyString(), any());
        assertThat(checkpoint.getValue().problemStatement()).isEqualTo("PROBLEM STATEMENT 1");
        verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void theFirstVerifiedCheckpointAlreadyCarriesBothDesignObjections() {
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any()))
                .thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of("Unresolved specification choice"), null, List.of("Unresolved concept choice")));
        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 1, 0, true);

        loop.run();

        ArgumentCaptor<GenerationAttemptLoop.CandidateSnapshot> checkpoints = ArgumentCaptor.forClass(GenerationAttemptLoop.CandidateSnapshot.class);
        verify(service, Mockito.atLeastOnce()).preserveCandidate(checkpoints.capture(), any(), anyString(), any());
        assertThat(checkpoints.getAllValues().getFirst().reviewReport().findings()).extracting(SpecFidelityReport.Finding::kind)
                .contains(SpecFidelityReport.Kind.SPECIFICATION_REVIEW_FINDING, SpecFidelityReport.Kind.CONCEPT_ADMISSION_FINDING);
    }

    @Test
    void unresolvedPreFreezeSpecificationFindingsCannotDisappearFromTheFinalReview() {
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of("R1 mandates an unrequested implementation technique")));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, true);
        loop.run();

        assertThat(loop.specFidelityReport().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.SPECIFICATION_REVIEW_FINDING);
            assertThat(finding.requirement()).contains("unrequested implementation technique");
        });
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.NO_SCHEDULABLE_SURFACE);
    }

    @Test
    void aCleanTextOnlyRetryCannotEraseAnInconclusivePreFreezeSpecificationReview() {
        String unresolved = "The automated specification quality review was inconclusive, so the contract requires instructor review.";
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of(unresolved)));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(SpecFidelityReport.qualityReviewUnavailable("The full-artifact review did not complete."), SpecFidelityReport.empty());

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, true);
        loop.run();

        verify(specFidelityCritic, times(2)).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        assertThat(loop.specFidelityReport().findings())
                .anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.SPECIFICATION_REVIEW_FINDING && finding.requirement().equals(unresolved) && finding.isBlocking());
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.NO_SCHEDULABLE_SURFACE);
    }

    @Test
    void unresolvedConceptFindingsBecomeBlockingConceptAdmissionFindingEntries() {
        String conceptFinding = "The concept review admitted no candidate. This exercise was built from candidate 2, which the review rejected least.";
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of(), null, List.of(conceptFinding)));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, true);
        loop.run();

        assertThat(loop.specFidelityReport().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.CONCEPT_ADMISSION_FINDING);
            assertThat(finding.requirement()).isEqualTo(conceptFinding);
        });
    }

    @Test
    void aConceptTheReviewAdmittedWithFindingsDoesNotEndTheRunAsNoAdmissibleConcept() {
        // NO_ADMISSIBLE_CONCEPT means no candidate was usable at all; this run proceeded with one, so it must be told apart from that dead end.
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of(), null, List.of("The concept review admitted no candidate.")));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, true);
        loop.run();

        assertThat(loop.terminationReason()).isNotEqualTo(TerminationReason.NO_ADMISSIBLE_CONCEPT);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONCEPT_ADMITTED_WITH_FINDINGS);
    }

    @Test
    void aContestedConceptStillRepairsAnExecutedSurvivor() {
        // The concept reviewer's objection stays a blocking review note, but it qualifies only that reviewer's own finding: executed evidence still drives an oracle repair.
        GenerationAttemptLoop loop = runWithContestedDesignAuthority(
                new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of(), null, List.of("The concept review admitted no candidate.")));

        assertThat(loop.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.CONCEPT_ADMISSION_FINDING);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONCEPT_ADMITTED_WITH_FINDINGS);
    }

    @Test
    void anInconclusiveSpecificationReviewStillRepairsAnExecutedSurvivor() {
        GenerationAttemptLoop loop = runWithContestedDesignAuthority(
                new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of("The specification review was inconclusive.")));

        assertThat(loop.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.SPECIFICATION_REVIEW_FINDING);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.NO_SCHEDULABLE_SURFACE);
    }

    @Test
    void aContestedSpecificationAdjudicatesButDoesNotAdoptAReviewerProposedWitness() {
        ContractWitness witness = contestedSpecificationWithAdoptableWitness();

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 3, 2, true);
        loop.run();

        verify(specFidelityCritic).adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any());
        verify(baseTools, never()).enterRepairScope(any());
        assertThat(loop.specFidelityReport().findings())
                .anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.CONTRACT_WITNESS_AVAILABLE && finding.detail().contains(witness.testName()));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.NO_SCHEDULABLE_SURFACE);
    }

    @Test
    void underAContestedSpecificationAnAdoptableWitnessDoesNotRideAlongWithAnOracleRepair() {
        ContractWitness witness = contestedSpecificationWithAdoptableWitness();
        SemanticMutant survivor = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any())).thenAnswer(invocation -> {
            List<ContractWitnessOutcome> outcomes = invocation.getArgument(2);
            return approvedForAdoption(
                    outcomes != null && outcomes.stream().anyMatch(outcome -> outcome.disposition() == ContractWitnessOutcome.Disposition.REFERENCE_PASSED_MUTANT_FAILED)
                            ? survivor.counterexample()
                            : witness);
        });
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(survivor), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(survivor, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(survivor, Disposition.KILLED_BY_GRADED_SUITE)));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, true);
        loop.run();

        verify(baseTools).enterRepairScope(Set.of("tests", "test-plan.json", "problem-statement.md"));
        ArgumentCaptor<String> prompts = ArgumentCaptor.forClass(String.class);
        verify(agentLoopRunner).runSession(anyString(), isNull(), prompts.capture(), any(), anyInt(), any(), any(), any());
        assertThat(prompts.getValue()).contains("lexicalTie").doesNotContain(witness.testName());
    }

    /** A staged run whose specification review was inconclusive, with one reviewer-proposed witness that independent adjudication approves for adoption. */
    private ContractWitness contestedSpecificationWithAdoptableWitness() {
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of("The specification review was inconclusive.")));
        stubSchedulerFixture();
        ContractWitness witness = new ContractWitness("R1", "handlesExtremeInput", "@Test void handlesExtremeInput() { assertEquals(42, compute(Integer.MAX_VALUE)); }",
                "narrows the input before computing");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness), List.of());
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any())).thenReturn(approvedForAdoption(witness));
        return witness;
    }

    /** One survivor on the first review, killed by the oracle repair; the contested design authority's finding is the only blocker left afterwards. */
    private GenerationAttemptLoop runWithContestedDesignAuthority(StagedGenerationRunner.StagedRunOutcome stagedOutcome) {
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(stagedOutcome);
        stubSchedulerFixture();
        SemanticMutant mutant = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 3, 2, true);
        loop.run();

        verify(baseTools).enterRepairScope(Set.of("tests", "test-plan.json", "problem-statement.md"));
        verify(verifier).checkSemanticMutants(any(), anyString(), any(), any(), any(), Mockito.eq(List.of(mutant)), any());
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
        assertThat(loop.specFidelityReport().findings()).noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        return loop;
    }

    @Test
    void inconclusiveMutantProbesAreCountedOnTheReviewRoundEvent() {
        stubSchedulerFixture();
        SemanticMutant inconclusive = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant killed = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(inconclusive, killed));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(inconclusive, Disposition.INCONCLUSIVE), new SemanticMutantOutcome(killed, Disposition.KILLED_BY_GRADED_SUITE)));

        GenerationAttemptLoop loop = newGenerateLoop(1, 0);
        loop.run();

        assertThat(progressLines).contains("Quality review round 1: no issues remain. 1 mutant probe was inconclusive and proved nothing either way.");
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void anUnreviewedPositiveWitnessIsRetainedForInstructorReviewButCannotChangeGrading() {
        sandbox.withFile(SPEC_PATH, "## Rules\nR1. The result is selected cyclically.");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/CycleTest.java", "class CycleTest {}"), false));
        ContractWitness witness = new ContractWitness("R1", "wrapsToFirst", "void wrapsToFirst() {}", "stops after the final element");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any()))
                .thenReturn(new SpecFidelityCritic.ReferenceWitnessReview(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(witness)));

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        verify(baseTools, never()).enterRepairScope(any());
        assertThat(loop.specFidelityReport().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.CONTRACT_WITNESS_ADJUDICATION_UNAVAILABLE);
            assertThat(finding.detail()).contains("reference passed", "starter failed", "not offered for adoption", witness.code());
            assertThat(finding.isBlocking()).isFalse();
        });
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void aDiscriminatingButUnsupportedWitnessCannotDriveAGraderRepair() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | returns a collection containing one value |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        SemanticMutant mutant = mutant("R1", "requiresMutableResult", "assumes that a returned collection supports mutation");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any()))
                .thenReturn(new SpecFidelityCritic.ReferenceWitnessReview(List.of(), List.of(), List.of(), List.of(mutant.counterexample()), List.of(), List.of()));

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        verify(baseTools, never()).enterRepairScope(any());
        assertThat(loop.specFidelityReport().findings()).noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
    }

    @Test
    void witnessAuthoringFailurePreservesAnEnvironmentProvenSemanticSurvivor() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | globally cheapest request |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        ContractWitness counterexample = new ContractWitness("R1", "hyperionMutantGlobalChoice", "@Test void hyperionMutantGlobalChoice() { assertEquals(1, choose()); }",
                "chooses within the first batch");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Scheduler.java", "class Scheduler {}", "class Scheduler {}", counterexample);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)));
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any()))
                .thenThrow(new IllegalStateException("provider unavailable"));
        GenerationAttemptLoop loop = newGenerateLoop(2, 1);

        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        assertThat(loop.specFidelityReport().findings()).anySatisfy(finding -> {
            assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
            assertThat(finding.detail()).contains("previously proven semantic mutant", "R1", mutant.solutionPath(), counterexample.testName(), "remains unresolved");
        });
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REVIEW_UNAVAILABLE);
        verify(specFidelityCritic).authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any());
        verify(baseTools, never()).enterRepairScope(any());
    }

    @Test
    void aFailedRecheckCannotEraseAProvenSemanticSurvivorOrConverge() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | globally cheapest request |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        ContractWitness counterexample = new ContractWitness("R1", "hyperionMutantGlobalChoice", "@Test void hyperionMutantGlobalChoice() { assertEquals(1, choose()); }",
                "chooses within the first batch");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Scheduler.java", "class Scheduler {}", "class Scheduler {}", counterexample);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)));
        DifferentialVerifier.VerificationInfrastructureException failure = new DifferentialVerifier.VerificationInfrastructureException("recheck failed",
                new IllegalStateException("reports unavailable"));
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenThrow(failure);
        GenerationAttemptLoop loop = newGenerateLoop(2, 1);

        assertThatThrownBy(loop::run).isSameAs(failure);
        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
    }

    @Test
    void aContractRepairRechecksProvenMutantEvidenceDuringTheNextReviewBeforeSchedulingOracleWork() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | globally cheapest request |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        SpecFidelityReport contractReview = report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION);
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(contractReview, SpecFidelityReport.empty());
        ContractWitness counterexample = new ContractWitness("R1", "hyperionMutantGlobalChoice", "@Test void hyperionMutantGlobalChoice() { assertEquals(1, choose()); }",
                "chooses within the first batch");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Scheduler.java", "class Scheduler {}", "class Scheduler { int localOnly; }", counterexample);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)));

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        verify(baseTools).enterRepairScope(Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md"));
        verify(verifier).checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any());
        assertThat(loop.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
    }

    @Test
    void anInconclusivePendingMutantRecheckUnderAnUnapprovedSpecificationNeverBecomesCurrentSurvivorEvidence() {
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of("The specification review was inconclusive.")));
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | globally cheapest request |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        SpecFidelityReport advisoryCollision = new SpecFidelityReport(List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.WEAK_TEST_ORACLE,
                "Reviewer mentions globalChoice", "Advisory prose repeats R1, src/Scheduler.java, and globalChoice but is not executable evidence.")));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), advisoryCollision);
        ContractWitness counterexample = new ContractWitness("R1", "hyperionMutantGlobalChoice", "@Test void hyperionMutantGlobalChoice() { assertEquals(1, choose()); }",
                "chooses within the first batch");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Scheduler.java", "class Scheduler {}", "class Scheduler { int localOnly; }", counterexample);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.INCONCLUSIVE)));

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        assertThat(loop.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE
                && finding.detail().contains("R1") && finding.detail().contains("src/Scheduler.java") && finding.detail().contains("hyperionMutantGlobalChoice")
                && finding.detail().contains("remains unresolved"));
        assertThat(loop.specFidelityReport().findings()).noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REVIEW_UNAVAILABLE);
    }

    @Test
    void aLaterProbeFailureCannotEraseARevalidatedSemanticMutant() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | globally cheapest request |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        SemanticMutant mutant = mutant("R1", "globalChoice", "chooses within the first batch");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)));
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)));
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of())
                .thenThrow(new IllegalStateException("witness reviewer unavailable"));

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        assertThat(loop.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE
                && finding.detail().contains("R1") && finding.detail().contains("src/Scheduler.java") && finding.detail().contains("globalChoice"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REVIEW_UNAVAILABLE);
    }

    @Test
    void onlyRenderedSurvivorsBecomeOracleAcceptanceChecksWhileInconclusiveEvidenceIsRechecked() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | honor every prerequisite |\n| R2 | break ties lexically |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty(), SpecFidelityReport.empty());
        SemanticMutant firstOnly = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant fifo = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(firstOnly, fifo), List.of(), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new SemanticMutantOutcome(firstOnly, Disposition.SURVIVED_GRADED_SUITE), new SemanticMutantOutcome(fifo, Disposition.SURVIVED_GRADED_SUITE)), List.of(),
                List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new SemanticMutantOutcome(firstOnly, Disposition.SURVIVED_GRADED_SUITE), new SemanticMutantOutcome(fifo, Disposition.INCONCLUSIVE)),
                List.of(new SemanticMutantOutcome(firstOnly, Disposition.KILLED_BY_GRADED_SUITE)), List.of(new SemanticMutantOutcome(fifo, Disposition.KILLED_BY_GRADED_SUITE)));

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SemanticMutant>> checkedMutants = ArgumentCaptor.forClass(List.class);
        verify(verifier, times(3)).checkSemanticMutants(any(), anyString(), any(), any(), any(), checkedMutants.capture(), any());
        assertThat(checkedMutants.getAllValues()).containsExactly(List.of(firstOnly, fifo), List.of(firstOnly), List.of(fifo));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void priorInconclusiveEvidenceOwnsTheBoundedStateBeforeFreshSampling() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | one |\n| R2 | two |\n| R3 | three |\n| R4 | four |\n| R5 | five |\n| R6 | six |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        List<SemanticMutant> mutants = List.of(mutant("R1", "one", "wrong one"), mutant("R2", "two", "wrong two"), mutant("R3", "three", "wrong three"),
                mutant("R4", "four", "wrong four"), mutant("R5", "five", "wrong five"), mutant("R6", "six", "wrong six"));
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(mutants);
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(mutants.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)).toList());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(mutants.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.INCONCLUSIVE)).toList());

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        verify(specFidelityCritic, times(1)).authorSemanticMutants(anyString(), any(), any(), any(), any(), any());
        assertThat(loop.specFidelityReport().findings()).filteredOn(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE).hasSize(6);
        assertThat(loop.specFidelityReport().findings()).extracting(SpecFidelityReport.Finding::detail).anySatisfy(evidence -> assertThat(evidence).contains("R1"))
                .anySatisfy(evidence -> assertThat(evidence).contains("R2")).anySatisfy(evidence -> assertThat(evidence).contains("R3"))
                .anySatisfy(evidence -> assertThat(evidence).contains("R4")).anySatisfy(evidence -> assertThat(evidence).contains("R5"))
                .anySatisfy(evidence -> assertThat(evidence).contains("R6"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REVIEW_UNAVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void aContractRepairCannotStarveTheExecutedOracleRepair(boolean contractChanged) {
        AtomicInteger sessions = new AtomicInteger();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            sessions.incrementAndGet();
            return loopSession(completed());
        });
        when(workspace.extractProblemStatement(any(), anyString())).thenAnswer(invocation -> "PROBLEM STATEMENT " + (sessions.get() == 2 && !contractChanged ? 1 : sessions.get()));
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | honor every prerequisite |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty(), SpecFidelityReport.empty());
        ContractWitness counterexample = new ContractWitness("R1", "allPrerequisites", "@Test void allPrerequisites() { assertEquals(3, schedule().size()); }",
                "honors only the first prerequisite");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Scheduler.java", "class Scheduler {}", "class Scheduler { int firstOnly; }", counterexample);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of(), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)), List.of(), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> List.of(new SemanticMutantOutcome(mutant, sessions.get() < 3 ? Disposition.SURVIVED_GRADED_SUITE : Disposition.KILLED_BY_GRADED_SUITE)));

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        InOrder scopes = Mockito.inOrder(baseTools);
        scopes.verify(baseTools).enterRepairScope(Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md"));
        scopes.verify(baseTools).enterRepairScope(Set.of("tests", "test-plan.json", "problem-statement.md"));
        assertThat(sessions.get()).isEqualTo(3);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 3");
        assertThat(loop.specFidelityReport().findings()).noneMatch(SpecFidelityReport.Finding::isBlocking);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void anOracleRepairThatKillsTheSurvivorIsKeptWhenTheReReviewRaisesNewTextBlockers() {
        stubSchedulerFixture();
        SpecFidelityReport reRolled = new SpecFidelityReport(
                List.of(new SpecFidelityReport.Finding(SpecFidelityReport.Kind.HIDDEN_GRADED_REQUIREMENT, "a re-rolled text verdict", "not raised on the first review")));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty(), reRolled);
        SemanticMutant mutant = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)));

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        verify(baseTools).enterRepairScope(Set.of("tests", "test-plan.json", "problem-statement.md"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(finding -> finding.requirement().equals("a re-rolled text verdict"))
                .noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
    }

    @Test
    void aFreshSurvivorAfterAKillBecomesTheNextOracleTarget() {
        stubSchedulerFixture();
        SemanticMutant killed = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant fresh = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(killed), List.of(fresh), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new SemanticMutantOutcome(killed, Disposition.SURVIVED_GRADED_SUITE)), List.of(new SemanticMutantOutcome(fresh, Disposition.SURVIVED_GRADED_SUITE)),
                List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(4, 3);
        loop.run();

        assertThat(enteredRepairScopes()).containsExactly(Set.of("tests", "test-plan.json", "problem-statement.md"), Set.of("tests", "test-plan.json", "problem-statement.md"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SemanticMutant>> checkedMutants = ArgumentCaptor.forClass(List.class);
        verify(verifier, times(2)).checkSemanticMutants(any(), anyString(), any(), any(), any(), checkedMutants.capture(), any());
        // The second repair's acceptance check also re-runs the mutant the first repair killed, so a regression cannot pass unnoticed.
        assertThat(checkedMutants.getAllValues()).containsExactly(List.of(killed), List.of(fresh, killed));
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 3");
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    /** Each oracle repair kills every survivor of its round; the authored rounds are given in order, and each round's mutants are named R{round}_{index}. */
    private List<List<SemanticMutant>> stubRepairRoundsKillingEverySurvivor(int... survivorsPerRound) {
        stubSchedulerFixture();
        List<List<SemanticMutant>> rounds = new ArrayList<>();
        for (int round = 0; round < survivorsPerRound.length; round++) {
            int roundNumber = round + 1;
            rounds.add(java.util.stream.IntStream.range(0, survivorsPerRound[round])
                    .mapToObj(index -> mutant("R" + roundNumber + "_" + index, "kills" + roundNumber + "x" + index, "wrong " + roundNumber + "/" + index)).toList());
        }
        List<List<SemanticMutant>> authored = new ArrayList<>(rounds);
        authored.add(List.of());
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(authored.getFirst(),
                authored.subList(1, authored.size()).toArray(List[]::new));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> evaluated = invocation.getArgument(6);
            return evaluated.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)).toList();
        });
        return rounds;
    }

    /** A contract repair kills a survivor, found only by the review's recheck; a later oracle repair that lets it survive again must still be caught. */
    @Test
    void aKillFoundByTheReviewAfterAContractRepairIsRecheckedForRegression() {
        stubSchedulerFixture();
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        SemanticMutant contractKill = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant oracleTarget = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(contractKill, oracleTarget), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> evaluated = invocation.getArgument(6);
            return evaluated.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)).toList();
        });
        AtomicInteger rechecks = new AtomicInteger();
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            // The first recheck is the review after the contract repair, which kills only R1; the second is the oracle repair's acceptance check, which kills R2 but not R1.
            boolean oracleRepair = rechecks.incrementAndGet() == 2;
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant,
                    mutant.equals(oracleRepair ? contractKill : oracleTarget) ? Disposition.SURVIVED_GRADED_SUITE : Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(5, 3);
        loop.run();

        assertThat(enteredRepairScopes()).first().isEqualTo(Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md"));
        assertThat(progressLines).anyMatch(line -> line.contains("no longer kills the semantic mutant for rule R1"));
    }

    /** A contract repair whose review kills the survivor R1 while a fresh R2 appears made progress: the kill counts however it was found. */
    @Test
    void aKillFoundByTheReviewCountsAsTheContractRepairsProgress() {
        stubSchedulerFixture();
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        SemanticMutant killedByReview = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant fresh = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(killedByReview), List.of(fresh), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> evaluated = invocation.getArgument(6);
            return evaluated.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)).toList();
        });
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.terminationReason()).isNotEqualTo(TerminationReason.REPAIR_DID_NOT_IMPROVE);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
        assertThat(progressLines).anyMatch(line -> line.contains("The repair killed 1 environment-proven mutant(s)"));
    }

    static Stream<Arguments> reDerivedTranscriptProbes() {
        // A current probe of the reworded class either survives, a regression, or gives no verdict, which leaves the kill unverified.
        return Stream.of(Arguments.of(Disposition.SURVIVED_GRADED_SUITE), Arguments.of(Disposition.INCONCLUSIVE));
    }

    /** A killed print-only probe whose class a later repair changes, even by a comment, is re-derived for the current class instead of being skipped. */
    @ParameterizedTest
    @MethodSource("reDerivedTranscriptProbes")
    void aKilledPrintOnlyProbeIsReDerivedWhenItsClassChanges(Disposition currentProbe) {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | print the schedule |");
        AtomicInteger sessions = new AtomicInteger();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            sessions.incrementAndGet();
            return loopSession(completed());
        });
        // The oracle repair strengthens the tests, so the probe is executed again rather than answered from the earlier verdict.
        String strengthened = TRANSCRIPT_TEST.replace("out.toString());", "out.toString()); assertEquals(1, Scheduler.created());");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any())).thenAnswer(
                invocation -> new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", sessions.get() <= 1 ? TRANSCRIPT_TEST : strengthened), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenAnswer(invocation -> new GenerationWorkspace.RepositoryExtraction(
                Map.of("src/Scheduler.java", sessions.get() <= 2 ? "class Scheduler {}" : "class Scheduler { /* reworded */ }"), false));
        // The oracle repair kills the probe; its review then finds a contract problem, whose repair rewords the class.
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty(),
                report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        SemanticMutant printOnly = SemanticMutant.printedTranscript("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }", "Scheduler");
        SemanticMutant reDerived = SemanticMutant.printedTranscript("src/Scheduler.java", "class Scheduler { /* reworded */ }", "class Scheduler { }", "Scheduler");
        AtomicInteger probes = new AtomicInteger();
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> switch (probes.incrementAndGet()) {
                    case 1 -> List.of(new SemanticMutantOutcome(printOnly, Disposition.SURVIVED_GRADED_SUITE));
                    case 3 -> List.of(new SemanticMutantOutcome(reDerived, currentProbe));
                    default -> List.of();
                });
        stubPrintOnlyRecheck(Disposition.KILLED_BY_GRADED_SUITE);
        when(verifier.resolveStaleOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> stale = invocation.getArgument(6);
            return stale.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.INCONCLUSIVE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(4, 3);
        loop.run();

        assertThat(probes.get()).as("the regression check probed the reworded class").isGreaterThanOrEqualTo(3);
        if (currentProbe == Disposition.SURVIVED_GRADED_SUITE) {
            assertThat(progressLines).anyMatch(line -> line.contains("no longer kills the semantic mutant for rule Scheduler.main"));
        }
        else {
            assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings())
                    .anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE && finding.detail().contains("Scheduler.main")
                            && finding.detail().contains("not conclusively rechecked against this candidate"));
        }
    }

    @Test
    void aSeventhKilledMutantIsStillRecheckedForRegression() {
        // Two repairs kill four mutants each; the third repair, aimed at a fresh survivor, lets the seventh kill survive again.
        List<List<SemanticMutant>> rounds = stubRepairRoundsKillingEverySurvivor(4, 4, 1);
        SemanticMutant seventh = rounds.get(1).get(2);
        AtomicInteger rechecks = new AtomicInteger();
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            boolean thirdRepair = rechecks.incrementAndGet() == 3;
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(
                    mutant -> new SemanticMutantOutcome(mutant, thirdRepair && mutant.equals(seventh) ? Disposition.SURVIVED_GRADED_SUITE : Disposition.KILLED_BY_GRADED_SUITE))
                    .toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(6, 4);
        loop.run();

        assertThat(progressLines).anyMatch(line -> line.contains("no longer kills the semantic mutant for rule " + seventh.ruleId()));
    }

    @Test
    void killsBeyondTheRegressionBoundAreReportedInsteadOfDropped() {
        // Thirteen kills over three repairs; the fourth repair rechecks twelve of them and reports the thirteenth instead of dropping it.
        List<List<SemanticMutant>> rounds = stubRepairRoundsKillingEverySurvivor(6, 6, 1, 1);
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(8, 5);
        loop.run();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SemanticMutant>> checked = ArgumentCaptor.forClass(List.class);
        verify(verifier, Mockito.atLeast(4)).checkSemanticMutants(any(), anyString(), any(), any(), any(), checked.capture(), any());
        List<SemanticMutant> fourthRepair = checked.getAllValues().get(3);
        List<SemanticMutant> killedBefore = rounds.subList(0, 3).stream().flatMap(List::stream).toList();
        // Every earlier kill was confirmed by the third repair, so exactly one of the thirteen is deferred; it is reported rather than dropped.
        assertThat(fourthRepair).hasSize(1 + 12).containsAll(rounds.get(3));
        List<SemanticMutant> notRechecked = killedBefore.stream().filter(mutant -> !fourthRepair.contains(mutant)).toList();
        assertThat(notRechecked).hasSize(1);
        SemanticMutant deferred = notRechecked.getFirst();
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE
                && finding.detail().contains(deferred.ruleId()) && finding.detail().contains("not conclusively rechecked against this candidate"));
        assertThat(loop.terminationReason()).isNotEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void aDeferredTranscriptRegressionFoundDuringReviewRejectsARepairThatKillsAnotherTarget() {
        stubSchedulerFixture();
        List<SemanticMutant> historical = java.util.stream.IntStream.range(0, 13)
                .mapToObj(index -> SemanticMutant.printedTranscript("src/Main" + index + ".java", "class Main" + index + " {}", "class Main" + index + " { }", "Main" + index))
                .toList();
        Map<String, String> sources = new java.util.LinkedHashMap<>();
        sources.put("src/Scheduler.java", "class Scheduler {}");
        historical.forEach(mutant -> sources.put(mutant.solutionPath(), mutant.originalSolutionSource()));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(new GenerationWorkspace.RepositoryExtraction(sources, false));
        AtomicInteger attempts = new AtomicInteger();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            attempts.incrementAndGet();
            return loopSession(completed());
        });
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any())).thenAnswer(invocation -> new GenerationWorkspace.RepositoryExtraction(
                Map.of("test/SchedulerTest.java", "class SchedulerTest { int revision" + attempts.get() + "; }"), false));
        SemanticMutant target = mutant("R1", "newTarget", "ignores a new boundary");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(target), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(target, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });
        AtomicReference<SemanticMutant> deferred = new AtomicReference<>();
        when(verifier.recheckOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(7);
            if (attempts.get() == 3) {
                assertThat(checked).hasSize(12);
                List<SemanticMutant> omitted = historical.stream().filter(mutant -> !checked.contains(mutant)).toList();
                assertThat(omitted).hasSize(1);
                deferred.set(omitted.getFirst());
            }
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });
        java.util.concurrent.atomic.AtomicBoolean deferredProbeRan = new java.util.concurrent.atomic.AtomicBoolean();
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            if (attempts.get() == 1) {
                return historical.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)).toList();
            }
            if (attempts.get() == 3) {
                Set<String> skipped = invocation.getArgument(8);
                assertThat(deferred.get()).isNotNull();
                assertThat(skipped).hasSize(12).doesNotContain(deferred.get().solutionPath());
                deferredProbeRan.set(true);
                return List.of(new SemanticMutantOutcome(deferred.get(), Disposition.SURVIVED_GRADED_SUITE));
            }
            return List.of();
        });

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        assertThat(deferredProbeRan).isTrue();
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REPAIR_DID_NOT_IMPROVE);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
    }

    @Test
    void aRegressionThatTheCorrectionDoesNotFixKeepsThePreRepairCheckpoint() {
        SemanticMutant first = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        stubKilledThenFreshSurvivor(first, mutant("R2", "lexicalTie", "uses FIFO insertion order"));
        AtomicInteger rechecks = new AtomicInteger();
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            boolean secondRepairOrLater = rechecks.incrementAndGet() > 1;
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant,
                    secondRepairOrLater && mutant.ruleId().equals("R1") ? Disposition.SURVIVED_GRADED_SUITE : Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(5, 3);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.POST_REPAIR_CORRECTION_EXHAUSTED);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
        assertThat(loop.verification().reasons()).anyMatch(reason -> reason.contains("no longer kills the semantic mutant for rule R1"));
    }

    @Test
    void aLaterRepairCannotReviveAKilledVariantWithTheSameNoveltyKeyAsItsTarget() {
        SemanticMutant first = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant second = new SemanticMutant(first.ruleId(), first.solutionPath(), first.originalSolutionSource(), "class Scheduler { int anotherWrongImplementation; }",
                new ContractWitness("R1", "anotherPrerequisite", "@Test void anotherPrerequisite() {}", first.counterexample().wrongBehavior()));
        assertThat(second.exclusion()).isEqualTo(first.exclusion());
        stubKilledThenFreshSurvivor(first, second);
        AtomicInteger rechecks = new AtomicInteger();
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            boolean laterRepair = rechecks.incrementAndGet() > 1;
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant,
                    laterRepair && mutant.mutantSource().equals(first.mutantSource()) ? Disposition.SURVIVED_GRADED_SUITE : Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(5, 3);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.POST_REPAIR_CORRECTION_EXHAUSTED);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
        assertThat(loop.verification().reasons()).anyMatch(reason -> reason.contains("no longer kills the semantic mutant for rule R1"));
    }

    @Test
    void aRegressionTheCorrectionFixesIsJudgedOnTheLatestRecheckAndNotRolledBack() {
        // The second repair misses its target R2 and lets R1 survive again; both are verification failures, and the correction kills both.
        SemanticMutant first = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant second = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        stubKilledThenFreshSurvivor(first, second);
        AtomicInteger rechecks = new AtomicInteger();
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            boolean secondRepairFirstTry = rechecks.incrementAndGet() == 2;
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, secondRepairFirstTry ? Disposition.SURVIVED_GRADED_SUITE : Disposition.KILLED_BY_GRADED_SUITE))
                    .toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(5, 3);
        loop.run();

        assertThat(progressLines).anyMatch(line -> line.contains("no longer kills the semantic mutant for rule R1") && line.contains("rule R2"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 4");
    }

    @Test
    void aRepairThatKillsOneOfSeveralTargetsIsCheckpointedAndCarriesTheRestForward() {
        stubSchedulerFixture();
        SemanticMutant killed = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        SemanticMutant survivor = mutant("R2", "lexicalTie", "uses FIFO insertion order");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(killed, survivor), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new SemanticMutantOutcome(killed, Disposition.SURVIVED_GRADED_SUITE), new SemanticMutantOutcome(survivor, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, mutant.equals(killed) ? Disposition.KILLED_BY_GRADED_SUITE : Disposition.SURVIVED_GRADED_SUITE))
                    .toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.verification().mechanicallyVerified()).isTrue();
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings())
                .anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE && finding.requirement().contains("R2"))
                .noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE && finding.requirement().contains("R1"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
    }

    @Test
    void aSurvivorWhoseFileTheRepairChangedIsRecheckedAndIsNotProgressWithoutAVerdict() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | honor every prerequisite |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false),
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler { int contractFix; }"), false));
        SpecFidelityReport contract = report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION);
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(contract);
        SemanticMutant stale = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(stale), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(stale, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.INCONCLUSIVE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SemanticMutant>> checked = ArgumentCaptor.forClass(List.class);
        verify(verifier).checkSemanticMutants(any(), anyString(), any(), any(), any(), checked.capture(), any());
        assertThat(checked.getValue()).singleElement().satisfies(mutant -> {
            assertThat(mutant.originalSolutionSource()).isEqualTo("class Scheduler { int contractFix; }");
            assertThat(mutant.mutantSource()).isEqualTo(stale.mutantSource());
        });
        // Only the survivor's evidence was lost; the text blocker is unchanged, so this is no progress.
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REPAIR_DID_NOT_IMPROVE);
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 1");
    }

    static Stream<Arguments> repairedSolutionsWithoutAVerdict() {
        // The repair either changes the survivor's file, so its recheck is inconclusive, or deletes it, so there is nothing to execute.
        return Stream.of(Arguments.of("changed file", Map.of("src/Scheduler.java", "class Scheduler { int contractFix; }")),
                Arguments.of("deleted file", Map.of("src/Planner.java", "class Planner {}")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("repairedSolutionsWithoutAVerdict")
    void aSurvivorWithoutAVerdictStaysInTheReviewWhenTheRepairResolvesAnotherBlocker(String scenario, Map<String, String> repairedSolution) {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | honor every prerequisite |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false),
                new GenerationWorkspace.RepositoryExtraction(repairedSolution, false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        SemanticMutant survivor = mutant("R1", "allPrerequisites", "honors only the first prerequisite");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(survivor), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(survivor, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.INCONCLUSIVE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        // The contract blocker is gone, so the repaired candidate is kept; the survivor it never resolved must still be reported rather than vanish with the old file.
        assertThat(loop.lastMechanicallyVerifiedCandidate().problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE
                && finding.detail().contains("R1") && finding.detail().contains("allPrerequisites") && finding.detail().contains("remains unresolved"));
        assertThat(loop.terminationReason()).isNotEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void retainedSurvivorsWithoutAVerdictReserveTheirCapacityBeforeFreshProposals() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | honor every prerequisite |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        List<String> classes = List.of("A", "B", "C", "D", "E", "F");
        Map<String, String> allFiles = classes.stream().collect(java.util.stream.Collectors.toMap(name -> "src/" + name + ".java", name -> "class " + name + " {}"));
        // The contract repair deletes A to D, so their survivors have nothing left to execute; E and F stay and their survivors are killed.
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(new GenerationWorkspace.RepositoryExtraction(allFiles, false),
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/E.java", "class E {}", "src/F.java", "class F {}"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        List<SemanticMutant> first = classes.stream().map(name -> new SemanticMutant("R1", "src/" + name + ".java", "class " + name + " {}", "class " + name + " { int wrong; }",
                new ContractWitness("R1", "kills" + name, "@Test void kills" + name + "() {}", "wrong in " + name))).toList();
        List<SemanticMutant> fresh = java.util.stream.IntStream.range(0, 6).mapToObj(index -> new SemanticMutant("R1", "src/E.java", "class E {}",
                "class E { int fresh" + index + "; }", new ContractWitness("R1", "fresh" + index, "@Test void fresh" + index + "() {}", "fresh wrong " + index))).toList();
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(first, fresh);
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> evaluated = invocation.getArgument(6);
            return evaluated.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.SURVIVED_GRADED_SUITE)).toList();
        });
        when(verifier.checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(5);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SemanticMutant>> evaluated = ArgumentCaptor.forClass(List.class);
        verify(verifier, Mockito.atLeast(2)).evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), evaluated.capture(), any());
        // Four deleted-file survivors stay tracked, so only two of the six tracked slots are left for fresh proposals.
        assertThat(evaluated.getAllValues().get(1)).hasSize(2);
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings())
                .filteredOn(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE && finding.detail().contains("previously proven semantic mutant"))
                .hasSize(4);
    }

    /** R1 survives the first review and is killed by the first oracle repair; a fresh R2 then survives and is targeted by the second. */
    private void stubKilledThenFreshSurvivor(SemanticMutant first, SemanticMutant second) {
        stubSchedulerFixture();
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(first), List.of(second), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new SemanticMutantOutcome(first, Disposition.SURVIVED_GRADED_SUITE)), List.of(new SemanticMutantOutcome(second, Disposition.SURVIVED_GRADED_SUITE)),
                List.of());
    }

    @Test
    void aPrintOnlyMainSurvivorIsRepairedAndItsKillCountsAsProgressLikeAnExecutedMutant() {
        // The repair keeps comparing the transcript but changes the tests, so the probe must be rechecked rather than answered from the previous verdict.
        SemanticMutant printOnly = stubPrintOnlyMainSurvivor(TRANSCRIPT_TEST,
                TRANSCRIPT_TEST.replace("out.toString());", "out.toString()); assertEquals(1, Scheduler.created());"));
        stubPrintOnlyRecheck(Disposition.KILLED_BY_GRADED_SUITE);

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        assertThat(enteredRepairScopes()).containsExactly(Set.of("tests", "test-plan.json", "problem-statement.md"));
        verify(verifier).recheckOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), Mockito.eq(List.of(printOnly)), any());
        verify(verifier, never()).checkSemanticMutants(any(), anyString(), any(), any(), any(), any(), any());
        assertThat(progressLines).anyMatch(line -> line.contains("The repair killed 1 environment-proven mutant(s)"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void aPrintOnlyProbeTheSourceNoLongerShowsAsGradedIsStillRecheckedByExecution() {
        // The repair keeps the transcript graded behind a call shape the source check does not follow; only execution can tell.
        SemanticMutant printOnly = stubPrintOnlyMainSurvivor(TRANSCRIPT_TEST,
                TRANSCRIPT_TEST.replace("Scheduler.main(new String[0]);", "java.util.function.Consumer<String[]> program = Scheduler::main; program.accept(new String[0]);"));
        stubPrintOnlyRecheck(Disposition.SURVIVED_GRADED_SUITE);

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        verify(verifier).recheckOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), Mockito.eq(List.of(printOnly)), any());
        assertThat(progressLines).noneMatch(line -> line.contains("The repair killed"));
        assertThat(loop.terminationReason()).isNotEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void aPrintOnlyProbeResolvedByExecutionCountsAsProgress() {
        stubPrintOnlyMainSurvivor(TRANSCRIPT_TEST, "package p; class SchedulerTest { @Test void schedules() { assertEquals(1, new Scheduler().size()); } }");
        stubPrintOnlyRecheck(Disposition.KILLED_BY_GRADED_SUITE);

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        assertThat(progressLines).anyMatch(line -> line.contains("The repair killed 1 environment-proven mutant(s)"));
        assertThat(loop.specFidelityReport().findings()).noneMatch(SpecFidelityReport.Finding::isBlocking);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void aPrintOnlySurvivorWhoseClassTheRepairChangedStaysUnresolvedWithoutACurrentVerdict() {
        // A contract repair changes Scheduler.java and passes main as a method reference, which target discovery does not recognize, so no current probe replaces the survivor.
        SemanticMutant printOnly = stubPrintOnlyMainSurvivor(TRANSCRIPT_TEST,
                TRANSCRIPT_TEST.replace("Scheduler.main(new String[0]);", "java.util.function.Consumer<String[]> program = Scheduler::main; program.accept(new String[0]);"));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false),
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler { int contractFix; }"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        when(verifier.resolveStaleOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> stale = invocation.getArgument(6);
            return stale.stream().map(mutant -> new SemanticMutantOutcome(mutant, Disposition.INCONCLUSIVE)).toList();
        });

        GenerationAttemptLoop loop = newGenerateLoop(3, 2);
        loop.run();

        verify(verifier).resolveStaleOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), Mockito.eq(List.of(printOnly)), any());
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE
                && finding.detail().contains("Scheduler.main") && finding.detail().contains("only prints the expected output"));
        assertThat(loop.terminationReason()).isNotEqualTo(TerminationReason.CONVERGED);
    }

    private void stubPrintOnlyRecheck(Disposition disposition) {
        when(verifier.recheckOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            List<SemanticMutant> checked = invocation.getArgument(7);
            return checked.stream().map(mutant -> new SemanticMutantOutcome(mutant, disposition)).toList();
        });
    }

    @Test
    void anUnchangedCandidateReusesThePrintOnlyVerdictInsteadOfRebuilding() {
        // The repair touches only the statement, so sources and tests are those the probe already executed against.
        stubPrintOnlyMainSurvivor(TRANSCRIPT_TEST, TRANSCRIPT_TEST);

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        verify(verifier, times(1)).probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(verifier, never()).recheckOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any());
        assertThat(loop.verification().reasons()).anyMatch(reason -> reason.contains("Scheduler.main that only prints the expected output"));
    }

    private static final String TRANSCRIPT_TEST = """
            package p;
            class SchedulerTest {
                private final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                @BeforeEach void capture() { System.setOut(new java.io.PrintStream(out)); }
                @Test void printsTheSchedule() { Scheduler.main(new String[0]); assertEquals("1\\n", out.toString()); }
            }
            """;

    /** The first review's probe finds a print-only survivor; the repair attempt leaves the tests as {@code repairedTests}. */
    private SemanticMutant stubPrintOnlyMainSurvivor(String initialTests, String repairedTests) {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | print the schedule |");
        AtomicInteger sessions = new AtomicInteger();
        when(agentLoopRunner.runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any())).thenAnswer(invocation -> {
            sessions.incrementAndGet();
            return loopSession(completed());
        });
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any())).thenAnswer(
                invocation -> new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", sessions.get() <= 1 ? initialTests : repairedTests), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
        SemanticMutant printOnly = SemanticMutant.printedTranscript("src/Scheduler.java", "class Scheduler {}", "class Scheduler { }", "Scheduler");
        when(verifier.probeOutputOnlyMains(any(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(printOnly, Disposition.SURVIVED_GRADED_SUITE)), List.of());
        return printOnly;
    }

    /** A specification, a tests repository the probes can host in, and a solution file the scheduler mutants were authored against. */
    private void stubSchedulerFixture() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | honor every prerequisite |\n| R2 | break ties lexically |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler {}"), false));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void anExecutedReferenceFixKeepsTheImprovedCandidateDespiteChangedOrUnavailableTextReview(boolean reviewerUnavailable) {
        stubSchedulerFixture();
        String original = "class Scheduler { int choose() { return 1; } }";
        String repaired = "class Scheduler { int choose() { return 0; } }";
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", original), false),
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", repaired), false));
        SpecFidelityReport nextReview = reviewerUnavailable ? SpecFidelityReport.qualityReviewUnavailable("provider unavailable")
                : reportWithRequirements("A different statement concern needs instructor review");
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty(), nextReview);
        ContractWitness witness = new ContractWitness("R1", "boundary", "@Test void boundary() { assertEquals(0, choose()); }", "returns one at the admitted boundary");
        SpecFidelityReport.Finding defect = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION,
                "Reference solution violates R1 in executable witness boundary", "Independent review grounded the executed assertion failure.");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness), List.of());
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "expected zero")),
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any()))
                .thenReturn(new SpecFidelityCritic.ReferenceWitnessReview(List.of(defect), List.of(witness)), SpecFidelityCritic.ReferenceWitnessReview.empty());

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate().producedFiles().get(RepositoryRole.SOLUTION)).containsEntry("src/Scheduler.java", repaired);
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).containsAll(nextReview.findings());
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).doesNotContain(defect);
    }

    @ParameterizedTest
    @EnumSource(value = ContractWitnessOutcome.Disposition.class, names = { "REFERENCE_TEST_FAILED", "INCONCLUSIVE" })
    void aReferenceRepairNeedsAConclusivePassBeforeItCanReplaceTheCheckpoint(ContractWitnessOutcome.Disposition recheck) {
        stubSchedulerFixture();
        String original = "class Scheduler { int choose() { return 1; } }";
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", original), false),
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler { int choose() { return 0; } }"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty(),
                reportWithRequirements("Another contract concern"));
        ContractWitness witness = new ContractWitness("R1", "boundary", "@Test void boundary() { assertEquals(0, choose()); }", "wrong boundary result");
        SpecFidelityReport.Finding defect = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "Reference boundary fails", "Source-approved failure");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness), List.of());
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "expected zero")),
                List.of(new ContractWitnessOutcome(witness, recheck, "no passing reference evidence")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any()))
                .thenReturn(new SpecFidelityCritic.ReferenceWitnessReview(List.of(defect), List.of(witness)));

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate().producedFiles().get(RepositoryRole.SOLUTION)).containsEntry("src/Scheduler.java", original);
        assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport().findings()).anyMatch(SpecFidelityReport.Finding::isBlocking);
    }

    @Test
    void fixingOneReferenceDefectCannotRegressAPreviouslySourceApprovedPassingWitness() {
        stubSchedulerFixture();
        String original = "class Scheduler { int choose() { return 1; } int other() { return 2; } }";
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.SOLUTION), any())).thenReturn(
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", original), false),
                new GenerationWorkspace.RepositoryExtraction(Map.of("src/Scheduler.java", "class Scheduler { int choose() { return 0; } int other() { return 0; } }"), false));
        ContractWitness failing = new ContractWitness("R1", "boundary", "@Test void boundary() { assertEquals(0, choose()); }", "wrong boundary result");
        ContractWitness passing = new ContractWitness("R2", "existingBehavior", "@Test void existingBehavior() { assertEquals(2, other()); }", "existing contract behavior");
        SpecFidelityReport.Finding firstDefect = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "Reference boundary fails", "Grounded R1 failure");
        SpecFidelityReport.Finding regression = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, "Reference existing behavior fails",
                "Grounded R2 failure");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(failing, passing), List.of());
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new ContractWitnessOutcome(failing, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "expected zero"),
                        new ContractWitnessOutcome(passing, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")),
                List.of(new ContractWitnessOutcome(failing, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, ""),
                        new ContractWitnessOutcome(passing, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "expected two")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any())).thenReturn(
                new SpecFidelityCritic.ReferenceWitnessReview(List.of(firstDefect), List.of(failing), List.of(passing), List.of(), List.of(), List.of()),
                new SpecFidelityCritic.ReferenceWitnessReview(List.of(regression), List.of(passing)));

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.lastMechanicallyVerifiedCandidate().producedFiles().get(RepositoryRole.SOLUTION)).containsEntry("src/Scheduler.java", original);
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REPAIR_DID_NOT_IMPROVE);
    }

    @Test
    void adjudicatedReferenceFailureBlocksConvergenceUntilTheExactWitnessPasses() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | every admitted boundary returns the mathematically nearest value |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/NearestTest.java", "class NearestTest {}"), false));
        ContractWitness witness = new ContractWitness("R1", "extremeBoundary", "@Test void extremeBoundary() { assertEquals(0, choose()); }",
                "uses overflowing integer subtraction");
        SpecFidelityReport.Finding defect = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION,
                "Reference solution violates R1 in executable witness extremeBoundary", "the named reference assertion failed and independent review grounded it");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "expected zero")),
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any()))
                .thenReturn(new SpecFidelityCritic.ReferenceWitnessReview(List.of(defect), List.of(witness)), SpecFidelityCritic.ReferenceWitnessReview.empty());

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        verify(baseTools).enterRepairScope(Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        assertThat(loop.specFidelityReport().findings()).noneMatch(SpecFidelityReport.Finding::isBlocking);
    }

    @Test
    void semanticMutantReferenceFailureUsesIndependentAdjudicationAndAnExactRecheck() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | every admitted boundary returns the mathematically nearest value |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/NearestTest.java", "class NearestTest {}"), false));
        ContractWitness witness = new ContractWitness("R1", "extremeBoundary", "@Test void extremeBoundary() { assertEquals(0, choose()); }",
                "uses overflowing integer subtraction");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Nearest.java", "class Nearest {}", "class Nearest { int overflow; }", witness);
        SpecFidelityReport.Finding defect = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION,
                "Reference solution violates R1 in executable witness extremeBoundary", "the named reference assertion failed and independent review grounded it");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.REFERENCE_TEST_FAILED, "extremeBoundary expected zero")), List.of());
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(),
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any()))
                .thenReturn(new SpecFidelityCritic.ReferenceWitnessReview(List.of(defect), List.of(witness)));

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ContractWitnessOutcome>> adjudicated = ArgumentCaptor.forClass(List.class);
        verify(specFidelityCritic).adjudicateReferenceWitnesses(anyString(), anyString(), adjudicated.capture(), any(), any());
        assertThat(adjudicated.getValue()).singleElement().satisfies(outcome -> {
            assertThat(outcome.witness()).isEqualTo(witness);
            assertThat(outcome.disposition()).isEqualTo(ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED);
            assertThat(outcome.diagnostic()).contains("extremeBoundary");
        });
        verify(baseTools).enterRepairScope(Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
    }

    @Test
    void anInconclusiveSpecificationReviewStillAdjudicatesAnExecutedReferenceFailure() {
        when(stagedGenerationRunner.run(any(), any(), any(), anyString(), anyString(), any(), any(), anyString(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(),
                any())).thenReturn(new StagedGenerationRunner.StagedRunOutcome(completed(), null, List.of("The specification review was inconclusive.")));
        sandbox.withFile(SPEC_PATH, "## Rules\nR1. Return the mathematically nearest value.");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/NearestTest.java", "class NearestTest {}"), false));
        ContractWitness witness = new ContractWitness("R1", "extremeBoundary", "@Test void extremeBoundary() { assertEquals(0, choose()); }",
                "uses overflowing integer subtraction");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Nearest.java", "class Nearest {}", "class Nearest { int overflow; }", witness);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.REFERENCE_TEST_FAILED, "extremeBoundary expected zero")));

        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 1, 0, true);
        loop.run();

        verify(specFidelityCritic).adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any());
        verify(baseTools, never()).enterRepairScope(any());
        assertThat(loop.specFidelityReport().findings())
                .anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE && finding.detail().contains("adjudication"));
        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
    }

    @Test
    void conclusiveMutantHistoryIsPassedToTheNextRoundAsNoveltyExclusions() {
        sandbox.withFile(SPEC_PATH, "## Rules\nR1. Choose the globally cheapest request.");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "class SchedulerTest {}"), false));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION), SpecFidelityReport.empty());
        SemanticMutant mutant = mutant("R1", "localChoice", "chooses only within the first batch");
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant), List.of());
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)), List.of());

        newGenerateLoop(2, 1).run();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SemanticMutant.Exclusion>> exclusions = ArgumentCaptor.forClass(List.class);
        verify(specFidelityCritic, times(2)).authorSemanticMutants(anyString(), any(), any(), exclusions.capture(), any(), any());
        assertThat(exclusions.getAllValues()).containsExactly(List.of(), List.of(mutant.exclusion()));
    }

    @Test
    void inconclusiveRecheckCannotEraseAnAdjudicatedReferenceFailure() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | every admitted boundary returns the mathematically nearest value |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/NearestTest.java", "class NearestTest {}"), false));
        ContractWitness witness = new ContractWitness("R1", "extremeBoundary", "@Test void extremeBoundary() { assertEquals(0, choose()); }",
                "uses overflowing integer subtraction");
        SpecFidelityReport.Finding defect = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION,
                "Reference solution violates R1 in executable witness extremeBoundary", "the named reference assertion failed and independent review grounded it");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "expected zero")),
                List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.INCONCLUSIVE, "test report unavailable")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any()))
                .thenReturn(new SpecFidelityCritic.ReferenceWitnessReview(List.of(defect), List.of(witness)), SpecFidelityCritic.ReferenceWitnessReview.empty());

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.terminationReason()).isNotEqualTo(TerminationReason.CONVERGED);
        assertThat(loop.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
    }

    @Test
    void unresolvedReferenceFailureBlocksWithoutAUselessTextReviewRetry() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | every admitted boundary returns the mathematically nearest value |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/NearestTest.java", "class NearestTest {}"), false));
        ContractWitness witness = new ContractWitness("R1", "extremeBoundary", "@Test void extremeBoundary() { assertEquals(0, choose()); }",
                "uses overflowing integer subtraction");
        when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness));
        when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, "expected zero")));
        when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any())).thenReturn(SpecFidelityCritic.ReferenceWitnessReview.empty());
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(SpecFidelityReport.empty());

        GenerationAttemptLoop loop = newGenerateLoop(2, 1);
        loop.run();

        assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REVIEW_UNAVAILABLE);
        assertThat(loop.specFidelityReport().findings()).anyMatch(finding -> finding.kind() == SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE
                && finding.detail().contains("Independent adjudication omitted 1 environment-confirmed reference test failure"));
        verify(specFidelityCritic).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aProbeRestoreFailureEscapesReviewWithThePreReviewCheckpointIntact() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | globally cheapest request |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/SchedulerTest.java", "package p; class SchedulerTest {}"), false));
        ContractWitness counterexample = new ContractWitness("R1", "hyperionMutantGlobalChoice", "@Test void hyperionMutantGlobalChoice() { assertEquals(1, choose()); }",
                "chooses within the first batch");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Scheduler.java", "class Scheduler {}", "class Scheduler { int changed; }", counterexample);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant));
        DifferentialVerifier.VerificationInfrastructureException failure = new DifferentialVerifier.VerificationInfrastructureException("restore failed",
                new IllegalStateException("session lost"));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any())).thenThrow(failure);
        GenerationAttemptLoop loop = newGenerateLoop(2, 1);

        assertThatThrownBy(loop::run).isSameAs(failure);
        assertThat(loop.lastMechanicallyVerifiedCandidate()).isNotNull();
        assertThat(loop.lastMechanicallyVerifiedCandidate().verification().mechanicallyVerified()).isTrue();
    }

    @Test
    void cancellationAfterRepairReviewPreservesTheNewlyReviewedCandidate() {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger testsExtraction = new AtomicInteger();
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any())).thenAnswer(invocation -> {
            String path = testsExtraction.getAndIncrement() == 0 ? "test/OriginalTest.java" : "test/ImprovedTest.java";
            return new GenerationWorkspace.RepositoryExtraction(Map.of(path, "class Test {}"), false);
        });
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(new VerificationResult(true, true, true, 7, List.of()),
                new VerificationResult(true, true, true, 8, List.of()));
        SpecFidelityReport firstReview = report(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(firstReview).thenAnswer(invocation -> {
            cancelled.set(true);
            return SpecFidelityReport.empty();
        });
        when(service.preserveCandidate(any(), any(), anyString(), any())).thenReturn(mock(GenerationOutcome.class));
        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, false, cancelled::get);

        loop.run();

        ArgumentCaptor<GenerationAttemptLoop.CandidateSnapshot> preserved = ArgumentCaptor.forClass(GenerationAttemptLoop.CandidateSnapshot.class);
        verify(service, times(4)).preserveCandidate(preserved.capture(), any(), anyString(), any());
        assertThat(preserved.getValue().verification().testCount()).isEqualTo(8);
        assertThat(preserved.getValue().producedFiles().get(RepositoryRole.TESTS)).containsKey("test/ImprovedTest.java").doesNotContainKey("test/OriginalTest.java");
        assertThat(preserved.getValue().reviewReport().hasFindings()).isFalse();
    }

    @Test
    void auxiliaryEvidenceUnavailabilityPreservesTheNewlyReviewedCandidate() {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger testsExtraction = new AtomicInteger();
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any())).thenAnswer(invocation -> {
            String path = testsExtraction.getAndIncrement() == 0 ? "test/OriginalTest.java" : "test/ImprovedTest.java";
            return new GenerationWorkspace.RepositoryExtraction(Map.of(path, "class Test {}"), false);
        });
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(new VerificationResult(true, true, true, 14, List.of()),
                new VerificationResult(true, true, true, 19, List.of()));
        SpecFidelityReport firstReview = report(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE);
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(firstReview).thenAnswer(invocation -> {
            cancelled.set(true);
            return SpecFidelityReport.executableEvidenceUnavailable("A reference witness still needs independent adjudication.");
        });
        when(service.preserveCandidate(any(), any(), anyString(), any())).thenReturn(mock(GenerationOutcome.class));
        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, false, cancelled::get);

        loop.run();

        ArgumentCaptor<GenerationAttemptLoop.CandidateSnapshot> preserved = ArgumentCaptor.forClass(GenerationAttemptLoop.CandidateSnapshot.class);
        verify(service, times(4)).preserveCandidate(preserved.capture(), any(), anyString(), any());
        assertThat(preserved.getValue().verification().testCount()).isEqualTo(19);
        assertThat(preserved.getValue().producedFiles().get(RepositoryRole.TESTS)).containsKey("test/ImprovedTest.java").doesNotContainKey("test/OriginalTest.java");
        assertThat(preserved.getValue().reviewReport().findings()).singleElement()
                .satisfies(finding -> assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE));
        assertThat(progressLines).noneMatch(line -> line.contains("retaining the previously reviewed checkpoint"));
    }

    @Test
    void unavailableRepairReviewPreservesThePreviouslyReviewedCandidate() {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger testsExtraction = new AtomicInteger();
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any())).thenAnswer(invocation -> {
            String path = testsExtraction.getAndIncrement() == 0 ? "test/ReviewedTest.java" : "test/UnreviewedRepairTest.java";
            return new GenerationWorkspace.RepositoryExtraction(Map.of(path, "class Test {}"), false);
        });
        when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(new VerificationResult(true, true, true, 7, List.of()),
                new VerificationResult(true, true, true, 8, List.of()));
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(report(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE)).thenAnswer(invocation -> {
                    cancelled.set(true);
                    return SpecFidelityReport.qualityReviewUnavailable("review interrupted");
                });
        when(service.preserveCandidate(any(), any(), anyString(), any())).thenReturn(mock(GenerationOutcome.class));
        GenerationAttemptLoop loop = newLoop(Mode.GENERATE, 2, 1, false, cancelled::get);

        loop.run();

        ArgumentCaptor<GenerationAttemptLoop.CandidateSnapshot> preserved = ArgumentCaptor.forClass(GenerationAttemptLoop.CandidateSnapshot.class);
        verify(service, times(3)).preserveCandidate(preserved.capture(), any(), anyString(), any());
        assertThat(preserved.getValue().verification().testCount()).isEqualTo(7);
        assertThat(preserved.getValue().producedFiles().get(RepositoryRole.TESTS)).containsKey("test/ReviewedTest.java").doesNotContainKey("test/UnreviewedRepairTest.java");
        assertThat(preserved.getValue().reviewReport().findings()).noneMatch(finding -> finding.kind() == SpecFidelityReport.Kind.QUALITY_REVIEW_UNAVAILABLE);
        assertThat(progressLines).anyMatch(line -> line.contains("retaining the previously reviewed checkpoint (7 tests)"));
    }

    @Test
    void executedMutantEvidenceReconcilesOnlyItsExactTextHypothesis() {
        SpecFidelityReport.Finding targeted = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.WEAK_TEST_ORACLE, "reverse the complete list",
                "a text reviewer suspects this may pass");
        SpecFidelityReport.Finding paraphrase = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.WEAK_TEST_ORACLE, "preserve list identity",
                "a different hypothesis remains");
        SpecFidelityReport.Finding uncovered = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.UNCOVERED_REQUIREMENT, "dispatch after switching",
                "no assertion reaches the new strategy");
        ContractWitness counterexample = new ContractWitness("R1", "reverse", "@Test void reverse() {}", "reverses the list");
        SemanticMutant mutant = new SemanticMutant("R1", "src/D.java", "class D {}", "class D { int reverse; }", counterexample, targeted);
        SpecFidelityReport report = new SpecFidelityReport(List.of(targeted, paraphrase, uncovered));

        assertThat(SemanticEvidenceReconciler.reconcile(report, List.of(new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)))).containsExactly(paraphrase,
                uncovered);
        assertThat(SemanticEvidenceReconciler.reconcile(report, List.of(new SemanticMutantOutcome(mutant, Disposition.INCONCLUSIVE)))).containsExactly(targeted, paraphrase,
                uncovered);
        assertThat(SemanticEvidenceReconciler.reconcile(report, List.of(new SemanticMutantOutcome(mutant, Disposition.REFERENCE_TEST_FAILED)))).containsExactly(targeted,
                paraphrase, uncovered);
    }

    @Test
    void killedMutantDrainsItsExactUncoveredRequirementHypothesis() {
        SpecFidelityReport.Finding uncovered = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.UNCOVERED_REQUIREMENT, "dispatch after switching",
                "the reviewer suspects no assertion reaches the new strategy");
        ContractWitness counterexample = new ContractWitness("R4", "dispatchesAfterSwitch", "@Test void dispatchesAfterSwitch() {}", "keeps using the old strategy");
        SemanticMutant mutant = new SemanticMutant("R4", "src/Dispatcher.java", "class Dispatcher {}", "class Dispatcher { int old; }", counterexample, uncovered);

        assertThat(SemanticEvidenceReconciler.reconcile(new SpecFidelityReport(List.of(uncovered)), List.of(new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE))))
                .isEmpty();
    }

    @Test
    void blockingReviewStillExecutesAndDrainsAFalseOracleHypothesis() {
        sandbox.withFile(SPEC_PATH, "## Rules\n| R1 | choose the nearest value |");
        when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/NearestTest.java", "class NearestTest {}"), false));
        SpecFidelityReport.Finding weakOracle = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.WEAK_TEST_ORACLE, "equal distances may choose the later value",
                "the reviewer suspects the suite does not distinguish this behavior");
        SpecFidelityReport.Finding scaffoldGap = new SpecFidelityReport.Finding(SpecFidelityReport.Kind.TEMPLATE_QUALITY_GAP, "starter documentation is incomplete",
                "the TODO does not explain the contract");
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new SpecFidelityReport(List.of(weakOracle, scaffoldGap)));
        ContractWitness counterexample = new ContractWitness("R1", "keepsEarlierTie", "@Test void keepsEarlierTie() {}", "chooses the later equal-distance value");
        SemanticMutant mutant = new SemanticMutant("R1", "src/Nearest.java", "class Nearest {}", "class Nearest { int later; }", counterexample, weakOracle);
        when(specFidelityCritic.authorSemanticMutants(anyString(), any(), any(), any(), any(), any())).thenReturn(List.of(mutant));
        when(verifier.evaluateSemanticMutants(any(), anyString(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(new SemanticMutantOutcome(mutant, Disposition.KILLED_BY_GRADED_SUITE)));

        GenerationAttemptLoop loop = newGenerateLoop(1, 0);
        loop.run();

        assertThat(loop.specFidelityReport().findings()).containsExactly(scaffoldGap);
        verify(specFidelityCritic).authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any());
    }

    private static SpecFidelityReport report(SpecFidelityReport.Kind... kinds) {
        return new SpecFidelityReport(
                List.of(kinds).stream().map(kind -> new SpecFidelityReport.Finding(kind, "requirement for " + kind.name(), "detail for " + kind.name())).toList());
    }

    private static SpecFidelityReport reportWithRequirements(String... requirements) {
        return new SpecFidelityReport(List.of(requirements).stream()
                .map(requirement -> new SpecFidelityReport.Finding(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, requirement, "detail for " + requirement)).toList());
    }

    private static SpecFidelityCritic.ReferenceWitnessReview approvedForAdoption(ContractWitness witness) {
        return new SpecFidelityCritic.ReferenceWitnessReview(List.of(GenerationReviewSupport.approvedContractWitnessAvailable(witness)), List.of(), List.of(witness), List.of(),
                List.of(), List.of());
    }

    private static SemanticMutant mutant(String ruleId, String testName, String wrongBehavior) {
        return new SemanticMutant(ruleId, "src/Scheduler.java", "class Scheduler {}", "class Scheduler { int " + testName + "; }",
                new ContractWitness(ruleId, testName, "@Test void " + testName + "() {}", wrongBehavior));
    }

    /** Every review round returns {@code review}, so the loop repairs until a budget stops it rather than because the findings ran out. */
    private void reviewAlwaysReturns(SpecFidelityReport review) {
        when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(review);
    }

    /** The writable roots of every repair scope the loop entered, in round order. */
    private List<Set<String>> enteredRepairScopes() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Set<String>> roots = ArgumentCaptor.forClass(Set.class);
        verify(baseTools, Mockito.atLeast(0)).enterRepairScope(roots.capture());
        return roots.getAllValues();
    }

    @Nested
    class RepairSurfaceScheduling {

        static Stream<Arguments> surfaceSelection() {
            return Stream.of(
                    // A contract contradiction may reconcile every artifact, because the inconsistency it names can live in any of them.
                    Arguments.of("a contract blocker alone", report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION),
                            Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md")),
                    // A weak oracle is repaired by strengthening the tests, never by editing the solution it failed to distinguish.
                    Arguments.of("an oracle blocker alone", report(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE), Set.of("tests", "test-plan.json", "problem-statement.md")),
                    // A template gap is repaired in the starter/reference scaffold, with the graded suite off limits.
                    Arguments.of("a scaffold blocker alone", report(SpecFidelityReport.Kind.TEMPLATE_QUALITY_GAP), Set.of("solution", "template", "problem-statement.md")),
                    // Declaration order in RepairSurface is the priority order, so a contract blocker outranks both others.
                    Arguments.of("contract, oracle and scaffold blockers together",
                            report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE,
                                    SpecFidelityReport.Kind.TEMPLATE_QUALITY_GAP),
                            Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md")),
                    Arguments.of("oracle and scaffold blockers together", report(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE, SpecFidelityReport.Kind.TEMPLATE_QUALITY_GAP),
                            Set.of("tests", "test-plan.json", "problem-statement.md")),
                    // An uncovered requirement is an oracle gap, not a contract one: the behaviour is agreed, only untested.
                    Arguments.of("an uncovered requirement", report(SpecFidelityReport.Kind.UNCOVERED_REQUIREMENT), Set.of("tests", "test-plan.json", "problem-statement.md")));
        }

        @ParameterizedTest(name = "{0} is repaired under that surface''s write barrier")
        @MethodSource("surfaceSelection")
        void theScheduledSurfacesWritableRootsAreTheOnesTheAgentGets(String scenario, SpecFidelityReport review, Set<String> expectedWritableRoots) {
            reviewAlwaysReturns(review);

            newGenerateLoop(3, 1).run();

            assertThat(enteredRepairScopes()).as(scenario).containsExactly(expectedWritableRoots);
        }

        @Test
        void anAdvisoryOnlyReviewSchedulesNoRepairAtAll() {
            // Nothing blocks, so entering a repair scope would spend a round rewriting a candidate that already passed every gate.
            reviewAlwaysReturns(report(SpecFidelityReport.Kind.MISSING_WORKED_EXAMPLE, SpecFidelityReport.Kind.MISSING_FAILURE_MESSAGE));

            GenerationAttemptLoop loop = newGenerateLoop(3, 2);
            loop.run();

            verify(baseTools, never()).enterRepairScope(any());
            assertThat(loop.terminationReason()).isEqualTo(TerminationReason.CONVERGED);
        }

        @Test
        void validatedWitnessRemainsAvailableAfterAnUnrelatedRepairWithoutStartingAnOptionalRound() {
            SpecFidelityReport contractRepair = report(SpecFidelityReport.Kind.CONTRACT_CONTRADICTION, SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE);
            SpecFidelityReport instructorOnly = report(SpecFidelityReport.Kind.UNENFORCEABLE_TECHNIQUE_RULE);
            when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(contractRepair, instructorOnly,
                    instructorOnly);
            sandbox.withFile(SPEC_PATH, "# Exercise\n\n## Rules\n- R1: computes a result.");
            when(workspace.extractRepository(any(), anyString(), Mockito.eq(RepositoryRole.TESTS), any()))
                    .thenReturn(new GenerationWorkspace.RepositoryExtraction(Map.of("test/CalculatorTest.java", "class CalculatorTest {}"), false));
            String witnessCode = "@Test void handlesExtremeInput() { assertEquals(42, compute(Integer.MAX_VALUE)); }";
            String wrongBehavior = "narrows the input before computing";
            ContractWitness witness = new ContractWitness("R1", "handlesExtremeInput", witnessCode, wrongBehavior);
            when(specFidelityCritic.authorContractWitnesses(anyString(), anyString(), anyString(), anyString(), any(), any())).thenReturn(List.of(witness), List.of(), List.of());
            when(verifier.evaluateContractWitnesses(any(), anyString(), any(), any(), any(), any(), any())).thenReturn(
                    List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")),
                    List.of(new ContractWitnessOutcome(witness, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, "")), List.of());
            when(specFidelityCritic.adjudicateReferenceWitnesses(anyString(), anyString(), any(), any(), any())).thenReturn(approvedForAdoption(witness));

            GenerationAttemptLoop loop = newGenerateLoop(4, 3);
            loop.run();

            assertThat(enteredRepairScopes()).containsExactly(Set.of("solution", "template", "tests", "test-plan.json", "problem-statement.md"));
            verify(agentLoopRunner, times(2)).runSession(anyString(), isNull(), anyString(), any(), anyInt(), any(), any(), any());
            var retained = loop.lastMechanicallyVerifiedCandidate();
            assertThat(retained.problemStatement()).isEqualTo("PROBLEM STATEMENT 2");
            assertThat(retained.reviewReport().findings()).anySatisfy(finding -> {
                assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.CONTRACT_WITNESS_AVAILABLE);
                assertThat(finding.detail()).contains(witness.testName(), wrongBehavior, witnessCode);
            });
            assertThat(loop.terminationReason()).isEqualTo(TerminationReason.NO_SCHEDULABLE_SURFACE);
        }

        @Test
        void changedStructuralTestsRequireFreshVerificationEvenWhenTheAgentChangedNothing() {
            reviewAlwaysReturns(report(SpecFidelityReport.Kind.UNCOVERED_REQUIREMENT));
            when(workspace.extractProblemStatement(any(), anyString())).thenReturn("UNCHANGED");
            var revised = new SeededStructuralTests(Set.of("testMethods"), Map.of("test/MethodTest.java", "class MethodTest {}"));
            when(structuralOracleSeeder.seedIfStructuralDiff(any(), anyString(), any())).thenReturn(SeededStructuralTests.EMPTY, revised);

            newGenerateLoop(2, 1).run();

            ArgumentCaptor<VerificationRequest> requests = ArgumentCaptor.forClass(VerificationRequest.class);
            verify(verifier, times(2)).verify(any(), anyString(), any(), requests.capture(), any(Runnable.class));
            assertThat(requests.getAllValues()).extracting(VerificationRequest::seededStructuralTests).containsExactly(SeededStructuralTests.EMPTY, revised);
        }

        @Test
        void anUnchangedSemanticRepairCannotRerollAwayThePreviousVerdict() {
            SpecFidelityReport blocker = report(SpecFidelityReport.Kind.UNCOVERED_REQUIREMENT);
            reviewAlwaysReturns(blocker);
            when(workspace.extractProblemStatement(any(), anyString())).thenReturn("UNCHANGED");

            GenerationAttemptLoop loop = newGenerateLoop(4, 2);
            loop.run();

            verify(specFidelityCritic, times(1)).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
            verify(agentLoopRunner, times(2)).runSession(anyString(), isNull(), anyString(), any(), anyInt(), any(), any(), any());
            verify(verifier, times(1)).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
            assertThat(loop.lastMechanicallyVerifiedCandidate().reviewReport()).isEqualTo(blocker);
            assertThat(loop.specFidelityReport()).isEqualTo(blocker);
            assertThat(progressLines).anyMatch(line -> line.contains("made no artifact changes") && line.contains("retaining the previous environment evidence"));
            assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REPAIR_DID_NOT_IMPROVE);
        }

        @Test
        void theRepairScopeIsLeftBehindEvenWhenTheAttemptItScopedIsTheLastOne() {
            // A scope that outlived its attempt would silently constrain the next agent call, or the post-loop verify, to the previous round's surface.
            reviewAlwaysReturns(report(SpecFidelityReport.Kind.EXECUTABLE_WEAK_TEST_ORACLE));

            newGenerateLoop(2, 1).run();

            InOrder scope = Mockito.inOrder(baseTools);
            scope.verify(baseTools).enterRepairScope(Set.of("tests", "test-plan.json", "problem-statement.md"));
            scope.verify(baseTools).exitRepairScope();
            verify(baseTools, times(2)).exitRepairScope();
        }
    }

    @Nested
    class Budgets {

        @Test
        void theSemanticRepairBudgetBoundsTheRoundsExactly() {
            when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(
                    reportWithRequirements("one", "two", "three", "four"), reportWithRequirements("one", "two", "three"), reportWithRequirements("one", "two"),
                    reportWithRequirements("one"));

            GenerationAttemptLoop loop = newGenerateLoop(10, 3);
            loop.run();

            verify(baseTools, times(3)).enterRepairScope(any());
            verify(agentLoopRunner, times(4)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
            assertThat(loop.terminationReason()).isEqualTo(TerminationReason.REPAIR_BUDGET_EXHAUSTED);
        }

        @Test
        void theAttemptCapStopsTheLoopBeforeTheRepairBudgetIsSpent() {
            when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(reportWithRequirements("one", "two"),
                    reportWithRequirements("one"));

            GenerationAttemptLoop loop = newGenerateLoop(2, 3);
            loop.run();

            verify(agentLoopRunner, times(2)).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
            verify(baseTools, times(1)).enterRepairScope(any());
            assertThat(progressLines).filteredOn(line -> line.contains("asking the AI to correct them")).hasSize(1);
            assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
        }

        @Test
        void everyRepairStartsFromCurrentWorkspaceStateWithoutReplayingTheFailedConversation() {
            when(specFidelityCritic.critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(reportWithRequirements("one", "two", "three"),
                    reportWithRequirements("one", "two"), reportWithRequirements("one"));

            newGenerateLoop(3, 2).run();

            verify(agentLoopRunner, times(3)).runSession(anyString(), isNull(), anyString(), any(), anyInt(), any(), any(), any());
        }

        @Test
        void aNonPositiveAttemptCapRunsNothingAndStillNamesItsExit() {
            // Only reachable by misconfiguration, which is when a run's artifact most needs to say why it did nothing.
            GenerationAttemptLoop loop = newGenerateLoop(0, 3);

            assertThat(loop.run()).as("the caller resolves the outcome from the loop's final state, which here is untouched").isNull();

            verify(agentLoopRunner, never()).runSession(anyString(), any(), anyString(), any(), anyInt(), any(), any(), any());
            verify(verifier, never()).verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class));
            assertThat(loop.terminationReason()).isEqualTo(TerminationReason.ATTEMPT_CAP_REACHED);
        }

        @Test
        void aMechanicallyRejectedCandidateNeverEntersARepairScope() {
            // The mechanical repair phase asks the agent to fix the build against the verifier's reasons; a semantic scope would forbid the very files the rejection names.
            when(verifier.verify(any(), anyString(), any(), any(VerificationRequest.class), any(Runnable.class))).thenReturn(rejected("the template passed a graded test"));
            when(workspace.extractProblemStatement(any(), anyString())).thenReturn("attempt 1", "attempt 2", "attempt 3", "attempt 4");

            GenerationAttemptLoop loop = newGenerateLoop(10, 3);
            loop.run();

            verify(baseTools, never()).enterRepairScope(any());
            verify(specFidelityCritic, never()).critique(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
            assertThat(loop.terminationReason()).isEqualTo(TerminationReason.MECHANICAL_REPAIR_EXHAUSTED);
        }
    }
}
