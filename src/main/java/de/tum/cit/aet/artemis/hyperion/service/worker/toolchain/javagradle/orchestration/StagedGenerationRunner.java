package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.orchestration;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentActivitySink;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopResult;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopRunner;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.GenerationActivityTracker;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.HyperionGenerationSettings;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.SubmitVetoAware;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.AgentSystemPrompt;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.AgentTranscriptWriter;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.GenerationStage;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.SandboxAgentTools;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.SpecFidelityCritic;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.AgentVerifyReport;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.ApprovedSpecRegistry;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.BriefScaffoldingGate;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SeededStructuralTests;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StageCheckResult;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.StageChecks;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.GenerationWorkspace;

/**
 * Runs one Java/{@code GENERATE} agent attempt in three enforced phases — specification, coherent executable build, and student-facing statement — each with its own system prompt
 * ({@link AgentSystemPrompt#buildStage}), its own bounded turn budget, and a mechanical gate that must pass before the next stage starts. It stands in for a single
 * {@code agentLoopRunner.run(...)} call: the aggregated {@link AgentLoopResult} it returns is consumed exactly like a single-call result, so workspace seeding, mechanical
 * verification and spec-fidelity review keep their normal authority. An unfinished approved redesign can continue TESTS once in another existing authoring attempt.
 * <p>
 * Phase file tools enforce write scope: specification is frozen after approval; the executable builder owns solution, template, tests, and grading plan together; the final
 * projection owns only the statement. An executed assessment counterexample can reopen specification review once before statement authoring; the replacement consumes the
 * existing attempt and job budgets and must pass both gates again. A continuation keeps the original authoring deadline and exact approval. Other failures use their ordinary
 * bounded stage re-entry.
 * <p>
 * {@code artemis.hyperion.agent.staged-context} ({@link StagedContext}, default {@code CONTINUOUS}) controls conversation continuity across stages. Either way, a stage's first
 * gate failure buys one re-entry (same stage, gate feedback fed back in) while the shared pool still holds at least {@link #MIN_STAGE_BUDGET} turns and the run has not spent its
 * {@link #MAX_TOTAL_REENTRIES} whole-run re-entry budget; a second failure at the same stage stops the run.
 */
public class StagedGenerationRunner {

    private static final Logger log = LoggerFactory.getLogger(StagedGenerationRunner.class);

    private static final int MAX_SEMANTIC_SPEC_REFINEMENTS = 3;

    private static final int SEMANTIC_SPEC_REFINEMENT_BUDGET = 5;

    /**
     * One planning checkpoint, one coherent executable build, one student-facing projection. Solution, template, tests, and grading plan share a stage so the builder can complete
     * risk-chosen seams vertically instead of handing four mutually dependent artifacts down a waterfall.
     */
    private static final List<GenerationStage> STAGE_ORDER = List.of(GenerationStage.SPEC, GenerationStage.TESTS, GenerationStage.STATEMENT);

    private static final int[] STAGE_BASE_BUDGETS = { 7, 54, 7 };

    private static final int STATEMENT_TURN_RESERVE = STAGE_BASE_BUDGETS[2];

    static final int MIN_STAGE_BUDGET = 3;

    private static final String CONCEPT_REPLACEMENT_FEEDBACK = """
            After the previous concept was instantiated and reviewed, its central interaction could not satisfy the requested learning objective, difficulty, domain grounding,
            feasibility, or proportionality without replacement. Generate a genuinely different central interaction whose substance belongs to learner-owned work after
            prescribed transcription and routine mechanics are removed. Do not compensate with more types, validation, exceptions, or arbitrary edge cases.
            """;

    private static final int MAX_TOTAL_REENTRIES = 2;

    private static final List<String> STAGE_PROGRESS_LABELS = List.of("Phase 1/3: specifying the exercise",
            "Phase 2/3: building executable learning increments across solution, template, and tests", "Phase 3/3: polishing the problem statement");

    /**
     * How much of the configured job deadline ({@code artemis.hyperion.agent.max-job-duration}) is held back for everything that runs after this authoring phase. The deadline
     * cancels mid-flight without preserving unverified work, so what this must guarantee is reaching the first differential verification pass — artifact capture plus the pristine
     * solution and template builds — which is what turns "the deadline fired and nothing was produced" into a checkpoint the deadline branch may keep and save. Calibrated against
     * Java Gradle builds, the only shape this phase runs for. Repair rounds and the fidelity review share the remainder but need no guarantee; persistence and CI synchronization
     * are excluded because the task service cancels the deadline timer before them.
     */
    private static final Duration POST_AUTHORING_RESERVE = Duration.ofMinutes(8);

    /** Mirrors the shipped {@code artemis.hyperion.agent.max-job-duration} default; used only by the test constructors, which have no property source to read it from. */
    private static final Duration DEFAULT_MAX_JOB_DURATION = Duration.ofMinutes(30);

    private static final int MAX_GATE_PROGRESS_CHARS = 140;

    private final AgentLoopRunner agentLoopRunner;

    private final AgentSystemPrompt systemPromptService;

    private final StageChecks stageCheckService;

    private final ApprovedSpecRegistry approvedSpecs;

    @Nullable
    private final SpecFidelityCritic specificationReviewer;

    @Nullable
    private final ExerciseConceptSelector conceptSelector;

    private final AgentTranscriptWriter transcriptWriter;

    private final StagedContext stagedContext;

    /** Derived from the configured job deadline; see {@link #authoringBudget(Duration)}. Never a private ceiling that could outrank an operator who changed that deadline. */
    private final Duration authoringBudget;

    private final Duration maxJobDuration;

    private final int maxTurns;

    /** Test hook so a wall-clock test can advance time deterministically instead of sleeping; production always uses the real clock. */
    private Supplier<Instant> clock;

    enum StagedContext {

        /**
         * Executable stages (and their re-entries) continue one logical conversation via {@link AgentLoopRunner#runSession}. The terminal statement starts fresh so build logs and
         * intermediate debugging do not compete with the student-facing projection.
         */
        CONTINUOUS,

        /** Every stage (and re-entry) starts a fresh conversation via {@link AgentLoopRunner#run}, rebuilding the full stage prompt (SPEC.md, workspace layout) each time. */
        FRESH;

        static StagedContext parse(String value) {
            try {
                return StagedContext.valueOf(value.strip().toUpperCase(Locale.ROOT));
            }
            catch (RuntimeException e) {
                throw new IllegalArgumentException("artemis.hyperion.agent.staged-context must be CONTINUOUS or FRESH, got: '" + value + "'");
            }
        }
    }

    StagedGenerationRunner(AgentLoopRunner agentLoopRunner, AgentSystemPrompt systemPromptService, StageChecks stageCheckService, AgentTranscriptWriter transcriptWriter,
            ApprovedSpecRegistry approvedSpecs, @Nullable SpecFidelityCritic specificationReviewer, @Nullable ExerciseConceptSelector conceptSelector, String stagedContext,
            Duration maxJobDuration, int maxTurns) {
        this(agentLoopRunner, systemPromptService, stageCheckService, transcriptWriter, approvedSpecs, specificationReviewer, conceptSelector, StagedContext.parse(stagedContext),
                maxJobDuration, maxTurns, Instant::now);
    }

    private StagedGenerationRunner(AgentLoopRunner agentLoopRunner, AgentSystemPrompt systemPromptService, StageChecks stageCheckService, AgentTranscriptWriter transcriptWriter,
            ApprovedSpecRegistry approvedSpecs, @Nullable SpecFidelityCritic specificationReviewer, @Nullable ExerciseConceptSelector conceptSelector, StagedContext stagedContext,
            Duration maxJobDuration, int maxTurns, Supplier<Instant> clock) {
        this.agentLoopRunner = agentLoopRunner;
        this.systemPromptService = systemPromptService;
        this.stageCheckService = stageCheckService;
        this.transcriptWriter = transcriptWriter;
        this.approvedSpecs = approvedSpecs;
        this.specificationReviewer = specificationReviewer;
        this.conceptSelector = conceptSelector;
        this.stagedContext = stagedContext;
        this.authoringBudget = authoringBudget(maxJobDuration);
        this.maxJobDuration = maxJobDuration;
        this.maxTurns = maxTurns;
        this.clock = clock;
    }

    StagedGenerationRunner forSettings(@Nullable HyperionGenerationSettings settings, AgentLoopRunner profileRunner, SpecFidelityCritic profileReviewer) {
        if (settings == null) {
            return this;
        }
        ExerciseConceptSelector profileConceptSelector = conceptSelector == null ? null : new ExerciseConceptSelector(profileRunner, profileReviewer);
        SpecFidelityCritic profileSpecificationReviewer = specificationReviewer == null ? null : profileReviewer;
        return new StagedGenerationRunner(profileRunner, systemPromptService, stageCheckService, transcriptWriter, approvedSpecs, profileSpecificationReviewer,
                profileConceptSelector, StagedContext.parse(settings.stagedContext()), settings.maxJobDuration(), settings.maxTurns(), clock);
    }

    StagedGenerationRunner withTurnLimit(int remainingTurns) {
        return new StagedGenerationRunner(agentLoopRunner, systemPromptService, stageCheckService, transcriptWriter, approvedSpecs, specificationReviewer, conceptSelector,
                stagedContext, maxJobDuration, Math.min(maxTurns, remainingTurns), clock);
    }

    /** Leaves time for differential verification without consuming more than half of a short job deadline. */
    static Duration authoringBudget(Duration maxJobDuration) {
        if (maxJobDuration == null || maxJobDuration.isZero() || maxJobDuration.isNegative()) {
            throw new IllegalArgumentException("artemis.hyperion.agent.max-job-duration must be positive");
        }
        Duration reserve = POST_AUTHORING_RESERVE.compareTo(maxJobDuration.dividedBy(2)) <= 0 ? POST_AUTHORING_RESERVE : maxJobDuration.dividedBy(2);
        return maxJobDuration.minus(reserve);
    }

    StagedGenerationRunner(AgentLoopRunner agentLoopRunner, AgentSystemPrompt systemPromptService, StageChecks stageCheckService, AgentTranscriptWriter transcriptWriter,
            String stagedContext) {
        this(agentLoopRunner, systemPromptService, stageCheckService, transcriptWriter, new ApprovedSpecRegistry(), null, null, stagedContext, DEFAULT_MAX_JOB_DURATION, 83);
    }

    StagedGenerationRunner(AgentLoopRunner agentLoopRunner, AgentSystemPrompt systemPromptService, StageChecks stageCheckService, AgentTranscriptWriter transcriptWriter,
            ApprovedSpecRegistry approvedSpecs, String stagedContext) {
        this(agentLoopRunner, systemPromptService, stageCheckService, transcriptWriter, approvedSpecs, null, null, stagedContext, DEFAULT_MAX_JOB_DURATION, 83);
    }

    StagedGenerationRunner(AgentLoopRunner agentLoopRunner, AgentSystemPrompt systemPromptService, StageChecks stageCheckService, AgentTranscriptWriter transcriptWriter,
            ApprovedSpecRegistry approvedSpecs, SpecFidelityCritic specificationReviewer, String stagedContext) {
        this(agentLoopRunner, systemPromptService, stageCheckService, transcriptWriter, approvedSpecs, specificationReviewer, null, stagedContext, DEFAULT_MAX_JOB_DURATION, 83);
    }

    StagedGenerationRunner(AgentLoopRunner agentLoopRunner, AgentSystemPrompt systemPromptService, StageChecks stageCheckService, AgentTranscriptWriter transcriptWriter,
            ApprovedSpecRegistry approvedSpecs, SpecFidelityCritic specificationReviewer, ExerciseConceptSelector conceptSelector, String stagedContext) {
        this(agentLoopRunner, systemPromptService, stageCheckService, transcriptWriter, approvedSpecs, specificationReviewer, conceptSelector, stagedContext,
                DEFAULT_MAX_JOB_DURATION, 83);
    }

    /**
     * The staged attempt's result, audit conversation and unresolved design findings. A worker-local continuation preserves an approved redesign's unfinished executable stage
     * across the existing outer authoring attempts; ordinary repairs rebuild context from current durable artifacts.
     */
    public record StagedRunOutcome(AgentLoopResult result, @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings,
            @Nullable TerminationReason terminationReason, List<String> unresolvedConceptFindings, @Nullable StagedAssessmentContinuation assessmentContinuation) {

        public StagedRunOutcome {
            unresolvedSpecificationFindings = List.copyOf(unresolvedSpecificationFindings);
            unresolvedConceptFindings = List.copyOf(unresolvedConceptFindings);
        }

        public StagedRunOutcome(AgentLoopResult result, @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings,
                @Nullable TerminationReason terminationReason, List<String> unresolvedConceptFindings) {
            this(result, conversation, unresolvedSpecificationFindings, terminationReason, unresolvedConceptFindings, null);
        }

        public StagedRunOutcome(AgentLoopResult result, @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings,
                @Nullable TerminationReason terminationReason) {
            this(result, conversation, unresolvedSpecificationFindings, terminationReason, List.of());
        }

        public StagedRunOutcome(AgentLoopResult result, @Nullable List<Message> conversation) {
            this(result, conversation, List.of(), null, List.of());
        }

        public StagedRunOutcome(AgentLoopResult result, @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings) {
            this(result, conversation, unresolvedSpecificationFindings, null, List.of());
        }

        /** Returns a copy carrying the objections raised against the concept this outcome was built from; an empty list leaves the outcome unchanged. */
        StagedRunOutcome withConceptFindings(List<String> conceptFindings) {
            if (conceptFindings.isEmpty()) {
                return this;
            }
            return new StagedRunOutcome(result, conversation, unresolvedSpecificationFindings, terminationReason, conceptFindings, assessmentContinuation);
        }
    }

    StagedRunOutcome run(GenerationInput exercise, SandboxAgentTools baseTools, SubmitVetoAware tools, String briefPrompt, Map<String, String> seedTestsFiles,
            InteractiveSandbox sandbox, String sessionId, BooleanSupplier cancelled, @Nullable Consumer<ChatResponse> usageSink, @Nullable Consumer<String> progress,
            Supplier<SeededStructuralTests> structuralSeedHook) {
        return run(exercise, baseTools, tools, briefPrompt, seedTestsFiles, sandbox, sessionId, cancelled, usageSink, progress, structuralSeedHook, true, null);
    }

    StagedRunOutcome run(GenerationInput exercise, SandboxAgentTools baseTools, SubmitVetoAware tools, String briefPrompt, Map<String, String> seedTestsFiles,
            InteractiveSandbox sandbox, String sessionId, BooleanSupplier cancelled, @Nullable Consumer<ChatResponse> usageSink, @Nullable Consumer<String> progress,
            Supplier<SeededStructuralTests> structuralSeedHook, boolean specStageApplies, @Nullable Consumer<String> specSink) {
        return run(exercise, baseTools, tools, briefPrompt, briefPrompt, seedTestsFiles, sandbox, sessionId, cancelled, usageSink, progress, structuralSeedHook, specStageApplies,
                specStageApplies, specSink);
    }

    public StagedRunOutcome run(GenerationInput exercise, SandboxAgentTools baseTools, SubmitVetoAware tools, String briefPrompt, String sourceBrief,
            Map<String, String> seedTestsFiles, InteractiveSandbox sandbox, String sessionId, BooleanSupplier cancelled, @Nullable Consumer<ChatResponse> usageSink,
            @Nullable Consumer<String> progress, Supplier<SeededStructuralTests> structuralSeedHook, boolean specStageApplies, @Nullable Consumer<String> specSink) {
        return run(exercise, baseTools, tools, briefPrompt, sourceBrief, seedTestsFiles, sandbox, sessionId, cancelled, usageSink, progress, structuralSeedHook, specStageApplies,
                specStageApplies, specSink, null);
    }

    public StagedRunOutcome run(GenerationInput exercise, SandboxAgentTools baseTools, SubmitVetoAware tools, String briefPrompt, String sourceBrief,
            Map<String, String> seedTestsFiles, InteractiveSandbox sandbox, String sessionId, BooleanSupplier cancelled, @Nullable Consumer<ChatResponse> usageSink,
            @Nullable Consumer<String> progress, Supplier<SeededStructuralTests> structuralSeedHook, boolean specStageApplies, boolean conceptSelectionApplies,
            @Nullable Consumer<String> specSink) {
        return run(exercise, baseTools, tools, briefPrompt, sourceBrief, seedTestsFiles, sandbox, sessionId, cancelled, usageSink, progress, structuralSeedHook, specStageApplies,
                conceptSelectionApplies, specSink, null);
    }

    /**
     * Runs the enforced stages in order, honouring a shared turn-budget pool, the wall-clock budget derived from the configured job deadline (see {@link #authoringBudget}), and
     * cooperative cancellation between stages. The raw source brief is kept separate from the authoring context so the pre-freeze semantic review has an untainted authority.
     * Every shorter overload delegates here.
     *
     * @param exercise                the exercise being generated (Java/{@code GENERATE} only; the caller decides applicability)
     * @param baseTools               the shared, stateful tools instance whose {@code enterStage} is called before every stage; never re-created per stage
     * @param tools                   the tools object exposed to the model this turn (may be a decorator wrapping {@code baseTools})
     * @param briefPrompt             the current authoring context — the instructor brief or an outer-attempt repair prompt — injected fresh into every stage's user prompt
     * @param sourceBrief             the raw instructor brief, used as review authority and as the clean student-statement authoring context
     * @param seedTestsFiles          the tests-repository snapshot taken before generation, forwarded to the TESTS stage's differential self-check
     * @param sandbox                 the open sandbox session
     * @param sessionId               the sandbox session id
     * @param cancelled               polled between stages (and inside each stage's own agent loop)
     * @param usageSink               receives token usage for every model call; may be {@code null}
     * @param progress                receives one short progress line per stage; may be {@code null}
     * @param structuralSeedHook      refreshes generated Java structural tests during executable-build verification; the orchestrator's post-loop call remains the final source of
     *                                    truth
     * @param specStageApplies        whether to compile and review an internal executable specification
     * @param conceptSelectionApplies whether the model must invent a concept first; false when an authoritative statement already fixes it
     * @param specSink                receives the gate-approved SPEC.md snapshot right after the spec gate passes, which is also the orchestrator's frozen copy for the critic and
     *                                    repair prompts; may be {@code null}
     * @param stageBoundarySink       receives each authoring stage once the run leaves it, so the caller can snapshot the workspace while the sandbox is still alive; may be
     *                                    {@code null}
     * @return one aggregated {@link AgentLoopResult} — summed turns, the first {@code ERROR}/{@code CANCELLED} status encountered or else the last stage's status, and the last
     *         stage's final message (with the failing gate's report appended, if a gate failed) — together with the carried conversation
     */
    public StagedRunOutcome run(GenerationInput exercise, SandboxAgentTools baseTools, SubmitVetoAware tools, String briefPrompt, String sourceBrief,
            Map<String, String> seedTestsFiles, InteractiveSandbox sandbox, String sessionId, BooleanSupplier cancelled, @Nullable Consumer<ChatResponse> usageSink,
            @Nullable Consumer<String> progress, Supplier<SeededStructuralTests> structuralSeedHook, boolean specStageApplies, boolean conceptSelectionApplies,
            @Nullable Consumer<String> specSink, @Nullable Consumer<GenerationStage> stageBoundarySink) {
        return resume(null, exercise, baseTools, tools, briefPrompt, sourceBrief, seedTestsFiles, sandbox, sessionId, cancelled, usageSink, progress, structuralSeedHook,
                specStageApplies, conceptSelectionApplies, specSink, stageBoundarySink);
    }

    StagedRunOutcome resume(@Nullable StagedAssessmentContinuation continuation, GenerationInput exercise, SandboxAgentTools baseTools, SubmitVetoAware tools, String briefPrompt,
            String sourceBrief, Map<String, String> seedTestsFiles, InteractiveSandbox sandbox, String sessionId, BooleanSupplier cancelled,
            @Nullable Consumer<ChatResponse> usageSink, @Nullable Consumer<String> progress, Supplier<SeededStructuralTests> structuralSeedHook, boolean specStageApplies,
            boolean conceptSelectionApplies, @Nullable Consumer<String> specSink, @Nullable Consumer<GenerationStage> stageBoundarySink) {
        // Owned here rather than threaded through the stage machine below, so that objections raised against a concept the run proceeded with anyway leave through every exit:
        // gate failure, wall clock, cancellation, or a clean finish.
        List<String> conceptFindings = new ArrayList<>(continuation == null ? List.of() : continuation.conceptFindings());
        StagedRunOutcome outcome = runStages(exercise, baseTools, tools, briefPrompt, sourceBrief, seedTestsFiles, sandbox, sessionId, cancelled, usageSink, progress,
                structuralSeedHook, specStageApplies, conceptSelectionApplies, specSink, stageBoundarySink, conceptFindings, continuation);
        return conceptFindings.isEmpty() ? outcome : outcome.withConceptFindings(conceptFindings);
    }

    @Nullable
    StagedAssessmentContinuation requestAssessmentRedesign(GenerationInput exercise, String sessionId, Instant startedAt, String evidence, List<String> conceptFindings) {
        String expected = approvedSpecs.approved(sessionId).orElse(null);
        if (expected == null || !approvedSpecs.reopenForAssessment(sessionId, expected)) {
            return null;
        }
        transcriptWriter.writeAudit(exercise.id(), "assessment-redesign-authoritative", evidence);
        return new StagedAssessmentContinuation(startedAt, 0, expected, SpecificationReviewPrompts.assessmentRedesignPrompt(evidence), List.of(), conceptFindings,
                GenerationStage.SPEC, evidence);
    }

    private StagedRunOutcome runStages(GenerationInput exercise, SandboxAgentTools baseTools, SubmitVetoAware tools, String briefPrompt, String sourceBrief,
            Map<String, String> seedTestsFiles, InteractiveSandbox sandbox, String sessionId, BooleanSupplier cancelled, @Nullable Consumer<ChatResponse> usageSink,
            @Nullable Consumer<String> progress, Supplier<SeededStructuralTests> structuralSeedHook, boolean specStageApplies, boolean conceptSelectionApplies,
            @Nullable Consumer<String> specSink, @Nullable Consumer<GenerationStage> stageBoundarySink, List<String> conceptFindings,
            @Nullable StagedAssessmentContinuation continuation) {
        Instant startedAt = continuation == null ? clock.get() : continuation.startedAt();
        boolean continuous = stagedContext == StagedContext.CONTINUOUS;
        int remainingPool = maxTurns;
        int rollover = 0;
        int totalTurns = 0;
        String lastFinalMessage = "";
        AgentLoopResult.Status lastStatus = AgentLoopResult.Status.COMPLETED;
        AgentVerifyReport lastTestsReport = null;
        String lastTestsFeedback = "";
        // Stays null for the whole run under FRESH, which is what makes every stage there start a brand-new conversation via the plain run() call.
        List<Message> conversation = null;
        List<Message> archivedConversation = new ArrayList<>();
        int reentriesRemaining = continuation == null ? MAX_TOTAL_REENTRIES : continuation.reentriesRemaining();
        int semanticSpecRefinementsUsed = 0;
        // The best specification this concept has produced, and how many findings it drew. Refinement is not monotonic, so a later draft can be worse than an earlier one and the
        // loop keeps the best rather than the most recent. Reset whenever the concept is replaced: a specification written for a rejected concept must never come back.
        String bestSpecSnapshot = null;
        // The approved specification as last handed to the spec sink, so a server-side ownership correction during TESTS is published as well.
        String publishedSpec = continuation == null || continuation.stage() == GenerationStage.SPEC ? null : continuation.approvedSpecification();
        List<String> bestSpecFindings = List.of();
        int bestSpecFindingCount = Integer.MAX_VALUE;
        List<String> unresolvedSpecificationFindings = continuation == null ? List.of() : continuation.specificationFindings();
        String semanticSpecFeedback = null;
        String assessmentCounterexample = continuation == null ? null : continuation.assessmentCounterexample();
        SpecFidelityCritic.SpecificationReview previousSpecificationReview = assessmentCounterexample == null ? null
                : SpecificationReviewPrompts.executedAssessmentReview(assessmentCounterexample);
        String previousRejectedLearningFitDirection = null;
        boolean freshSemanticSpecAttempt = false;
        // Set once replacement concept discovery has come back empty. Reselection is not retried after that: the reviewer would ask for it again on the very next round, and each
        // attempt spends discovery turns to reach the same unavailable reviewer.
        boolean conceptReplacementUnavailable = false;
        String selectedConcept = null;
        int specificationReviewNumber = 0;
        boolean assessmentRedesignUsed = continuation != null;
        boolean canContinueTests = continuation == null || continuation.stage() == GenerationStage.SPEC;
        boolean assessmentVerified = false;
        var mechanicalSpecRepairs = new SpecificationRepairBudget();
        String assessmentRedesignFeedback = continuation != null && continuation.stage() == GenerationStage.SPEC ? continuation.feedback() : null;
        baseTools.configureStructuralOracleRefresh(structuralSeedHook);
        var executionContractReview = new ExecutableSpecificationReview(specificationReviewer, sourceBrief, transcriptWriter, exercise.id(), usageSink,
                () -> cancelled.getAsBoolean() || wallClockExceeded(startedAt), progress);

        boolean continuationApproved = continuation == null
                || (continuation.stage() == GenerationStage.SPEC ? approvedSpecs.assessmentReopened(sessionId) && approvedSpecs.approved(sessionId).isEmpty()
                        : approvedSpecs.approved(sessionId).filter(continuation.approvedSpecification()::equals).isPresent());
        if (!continuationApproved) {
            return finishWithCause(exercise, AgentLoopResult.Status.ERROR, 0, "", "The approved contract changed before its executable continuation.", archivedConversation,
                    conversation, unresolvedSpecificationFindings);
        }
        if (continuation == null && conceptSelectionApplies && conceptSelector != null) {
            ExerciseConceptSelector.ConceptSelection selection = conceptSelector.select(sourceBrief, "", remainingPool, cancelled, usageSink, progress);
            totalTurns += selection.turns();
            remainingPool = Math.max(0, remainingPool - selection.turns());
            archivedConversation.addAll(selection.transcript());
            transcriptWriter.writeAudit(exercise.id(), "concept-review-1", selection.auditSummary());
            if (cancelled.getAsBoolean()) {
                return finish(exercise, AgentLoopResult.Status.CANCELLED, totalTurns, selection.feedback(), archivedConversation, conversation, unresolvedSpecificationFindings);
            }
            if (!selection.complete()) {
                conceptFindings
                        .add("The concept review was unavailable. This exercise was built directly from the instructor brief, so its learning design requires instructor review.");
                emit(progress, "Concept exploration was unavailable; continuing from the instructor brief. The mandatory specification review still decides whether the exercise "
                        + "has a coherent, sufficiently deep learning design.");
            }
            else if (!selection.accepted()) {
                ExerciseConceptSelector.ConceptFallback fallback = selection.fallback();
                if (fallback == null) {
                    String failure = "No exercise concept passed the brief and learning-fit review, and the review named no candidate to fall back to. No specification or "
                            + "repository artifacts were produced." + (selection.feedback().isBlank() ? "" : "\n" + selection.feedback());
                    emit(progress, failure);
                    return finish(exercise, AgentLoopResult.Status.ERROR, totalTurns, failure, archivedConversation, conversation, List.of(),
                            TerminationReason.NO_ADMISSIBLE_CONCEPT);
                }
                selectedConcept = fallback.concept();
                conceptFindings.addAll(SpecificationReviewPrompts.conceptAdmissionNotes(fallback));
                emit(progress, "No exercise concept was admitted outright. Continuing with candidate " + fallback.candidate()
                        + ", the one the review rejected least, and attaching every objection for instructor review.");
                log.info("Exercise {}: no concept was admitted; proceeding with candidate {} ({} failed selection axes) and {} finding(s) attached", exercise.id(),
                        fallback.candidate(), fallback.failedRequiredAxes(), conceptFindings.size());
            }
            else {
                selectedConcept = selection.selectedConcept();
            }
        }

        for (int index = continuation == null ? 0 : STAGE_ORDER.indexOf(continuation.stage()); index < STAGE_ORDER.size(); index++) {
            GenerationStage stage = STAGE_ORDER.get(index);
            if (stage == GenerationStage.STATEMENT && assessmentRedesignUsed && !assessmentVerified) {
                return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage,
                        "The redesigned contract has not passed its executable assessment; statement authoring cannot proceed.", archivedConversation, conversation,
                        unresolvedSpecificationFindings);
            }
            if (stage == GenerationStage.SPEC && !specStageApplies) {
                // Non-generation callers do not compile a new authoring contract.
                continue;
            }
            if (cancelled.getAsBoolean()) {
                return finish(exercise, AgentLoopResult.Status.CANCELLED, totalTurns, lastFinalMessage, archivedConversation, conversation, unresolvedSpecificationFindings);
            }
            if (wallClockExceeded(startedAt)) {
                log.info("Staged generation wall-clock budget of {} exceeded before stage {} for exercise {}; stopping with {} stage(s) completed", authoringBudget, stage,
                        exercise.id(), index);
                emit(progress, "Phase " + (index + 1) + "/" + STAGE_ORDER.size() + " was skipped because the authoring time budget was exhausted.");
                break;
            }
            if (allocatablePool(stage, remainingPool) < MIN_STAGE_BUDGET) {
                // The pool is the hard turn ceiling: starting another stage with the floor budget would silently exceed it, so stop here and let post-loop verification decide.
                log.info("Staged generation turn pool exhausted before stage {} for exercise {}; stopping with {} stage(s) completed", stage, exercise.id(), index);
                emit(progress, "Phase " + (index + 1) + "/" + STAGE_ORDER.size() + " was skipped because the shared agent-turn budget was exhausted.");
                break;
            }
            if (continuous && stage == GenerationStage.STATEMENT && conversation != null) {
                archivedConversation.addAll(conversation);
                conversation = null;
            }

            // A redesigned assessment may need one fresh TESTS context. Reserve half its executable pool for that continuation, independently of the statement reserve.
            int available = allocatablePool(stage, remainingPool);
            int allocation = stage == GenerationStage.TESTS ? testsAttemptPool(available, assessmentRedesignUsed && canContinueTests)
                    : allocateStageBudget(STAGE_BASE_BUDGETS[index], rollover, available);
            enterStep(progress, stage);
            emit(progress, STAGE_PROGRESS_LABELS.get(index));
            baseTools.enterStage(stage);
            String systemPrompt = systemPromptService.buildStage(exercise, stage);

            String gateFeedback = stage == GenerationStage.SPEC ? assessmentRedesignFeedback
                    : continuation != null && continuation.stage() == GenerationStage.TESTS && stage == GenerationStage.TESTS ? continuation.feedback() : null;
            if (stage == GenerationStage.SPEC) {
                assessmentRedesignFeedback = null;
            }
            int stageReentriesUsed = 0;
            boolean stagePassed = false;
            while (!stagePassed) {
                if (wallClockExceeded(startedAt)) {
                    String failure = "Exercise generation reached its wall-clock budget before the next " + stage + " attempt, so no further model work was started.";
                    return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage, failure, archivedConversation, conversation,
                            unresolvedSpecificationFindings);
                }
                if (continuous && gateFeedback != null) {
                    // A failed gate starts a new attempt rather than another turn in the trajectory that produced the failure: keep the old trajectory for diagnostics, but give
                    // the model the current artifacts plus the gate report instead of its own stale assumptions and tool history.
                    if (conversation != null) {
                        archivedConversation.addAll(conversation);
                        conversation = null;
                    }
                    baseTools.enterStage(stage);
                }
                AgentLoopResult result;
                if (freshSemanticSpecAttempt) {
                    String userPrompt = SpecificationReviewPrompts.freshSemanticSpecPrompt(sourceBrief, selectedConcept);
                    if (continuous) {
                        AgentLoopRunner.AgentLoopSession session = agentLoopRunner.runSession(systemPrompt, null, userPrompt, tools, allocation, cancelled, usageSink, progress);
                        result = session.result();
                        conversation = session.conversation();
                    }
                    else {
                        result = agentLoopRunner.run(systemPrompt, userPrompt, tools, allocation, cancelled, usageSink, progress);
                    }
                    freshSemanticSpecAttempt = false;
                }
                else {
                    String stageBriefPrompt = switch (stage) {
                        case SPEC -> SpecificationReviewPrompts.specPromptWithSelectedConcept(briefPrompt, selectedConcept);
                        // Statement authoring starts from the raw instructor authority plus the typed SPEC/visible-test handoff below, not the turn-0 workspace listing, which is
                        // useful only while building executable artifacts.
                        case STATEMENT -> sourceBrief;
                        default -> briefPrompt;
                    };
                    String userPrompt = StagePromptBuilder.build(stage, stageBriefPrompt, sandbox, sessionId, continuous && conversation != null,
                            baseTools.seededStructuralTestNames(), gateFeedback, approvedSpecs);
                    if (continuous) {
                        AgentLoopRunner.AgentLoopSession session = agentLoopRunner.runSession(systemPrompt, conversation, userPrompt, tools, allocation, cancelled, usageSink,
                                progress);
                        result = session.result();
                        conversation = session.conversation();
                    }
                    else {
                        result = agentLoopRunner.run(systemPrompt, userPrompt, tools, allocation, cancelled, usageSink, progress);
                    }
                }
                totalTurns += result.turns();
                lastFinalMessage = result.finalMessage();
                remainingPool = Math.max(0, remainingPool - result.turns());
                rollover = Math.max(0, allocation - result.turns());

                if (result.status() == AgentLoopResult.Status.ERROR || result.status() == AgentLoopResult.Status.CANCELLED) {
                    return finish(exercise, result.status(), totalTurns, lastFinalMessage, archivedConversation, conversation, unresolvedSpecificationFindings, null, List.of(),
                            result.stopCause());
                }
                lastStatus = result.status();

                if (stage == GenerationStage.SPEC) {
                    StageGateEvaluator.materializeReturnedSpecification(baseTools, sandbox, sessionId, result.finalMessage());
                }
                StageGateEvaluator.Result gateEvaluation = StageGateEvaluator.evaluate(stageCheckService, stage, baseTools, sandbox, sessionId, exercise, seedTestsFiles,
                        lastTestsReport);
                StageCheckResult gate = gateEvaluation.result();
                if (stage != GenerationStage.SPEC || !gate.passed()) {
                    emit(progress, gateProgressLabel(index, stage, gate, gateEvaluation.reused()));
                }
                if (stage == GenerationStage.TESTS) {
                    lastTestsReport = gate.report();
                    lastTestsFeedback = gate.observation();
                    // A gate that never went through the tools (a reused cache, or a TESTS turn that never called verify/submit) would leave STATEMENT blind, so the official
                    // gate result is always written back even though the agent's in-loop checks may have recorded it already.
                    baseTools.recordLastTestsReport(gate.report());
                }

                boolean contractReviewBudget = specStageApplies && !assessmentRedesignUsed && reentriesRemaining > 0 && !wallClockExceeded(startedAt)
                        && allocatablePool(GenerationStage.SPEC, remainingPool) >= MIN_STAGE_BUDGET;
                var contractReview = executionContractReview.check(stage, approvedSpecs.approved(sessionId).orElse(null), selectedConcept, previousSpecificationReview, gate,
                        baseTools.firstReferenceTestFailure().orElse(null), contractReviewBudget);
                gate = contractReview.gate();
                if (contractReview.review() != null) {
                    previousSpecificationReview = contractReview.review();
                }
                unresolvedSpecificationFindings = java.util.stream.Stream.concat(unresolvedSpecificationFindings.stream(), contractReview.unresolvedFindings().stream()).distinct()
                        .toList();

                if (gate.contractRedesignRequired()) {
                    if (cancelled.getAsBoolean()) {
                        return finish(exercise, AgentLoopResult.Status.CANCELLED, totalTurns, lastFinalMessage, archivedConversation, conversation,
                                unresolvedSpecificationFindings);
                    }
                    if (!specStageApplies || assessmentRedesignUsed || reentriesRemaining == 0 || wallClockExceeded(startedAt)
                            || allocatablePool(GenerationStage.SPEC, remainingPool) < MIN_STAGE_BUDGET) {
                        String failure = "The executable artifacts conflict with the approved contract; no further contract redesign is available. " + gate.observation();
                        return finish(exercise, AgentLoopResult.Status.ERROR, totalTurns, appendGateReport(lastFinalMessage, failure), archivedConversation, conversation,
                                unresolvedSpecificationFindings, TerminationReason.NO_SCHEDULABLE_SURFACE, List.of(), failure);
                    }
                    String expected = approvedSpecs.approved(sessionId).orElse(null);
                    if (expected == null || !approvedSpecs.reopenForAssessment(sessionId, expected)) {
                        return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage,
                                "The approved contract changed before assessment redesign; refusing to replace it.", archivedConversation, conversation,
                                unresolvedSpecificationFindings);
                    }
                    transcriptWriter.writeAudit(exercise.id(), "assessment-redesign", gate.observation());
                    assessmentRedesignUsed = true;
                    assessmentVerified = false;
                    reentriesRemaining--;
                    assessmentRedesignFeedback = switch (gate.outcome()) {
                        case OWNERSHIP_CONFLICT -> SpecificationReviewPrompts.ownershipRepairPrompt(gate.observation());
                        case SPECIFICATION_CONFLICT -> SpecificationReviewPrompts.contractConsistencyRepairPrompt(gate.observation());
                        default -> SpecificationReviewPrompts.assessmentRedesignPrompt(gate.observation());
                    };
                    if (conversation != null) {
                        archivedConversation.addAll(conversation);
                        conversation = null;
                    }
                    bestSpecSnapshot = null;
                    bestSpecFindings = List.of();
                    bestSpecFindingCount = Integer.MAX_VALUE;
                    assessmentCounterexample = gate.observation();
                    previousSpecificationReview = SpecificationReviewPrompts.executedAssessmentReview(assessmentCounterexample);
                    previousRejectedLearningFitDirection = null;
                    unresolvedSpecificationFindings = List.of();
                    publishedSpec = null;
                    lastTestsReport = null;
                    emit(progress, "The executable artifacts require a coherent contract revision. Reopening specification review once, within the remaining authoring budget.");
                    index = -1;
                    break;
                }

                if (gate.passed()) {
                    if (stage == GenerationStage.TESTS) {
                        assessmentVerified = true;
                    }
                    if (stage == GenerationStage.SPEC) {
                        mechanicalSpecRepairs.acceptedSpecification();
                        String specSnapshot = Objects.requireNonNullElse(GenerationWorkspace.readRootArtifact(sandbox, sessionId, "SPEC.md"), "");
                        if (specSnapshot.isBlank()) {
                            String failure = "SPEC.md passed its consistency gate but could not be read back for semantic review and approval. Generation stopped before downstream "
                                    + "artifacts were produced from an unfrozen contract.";
                            return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage, failure, archivedConversation, conversation,
                                    unresolvedSpecificationFindings);
                        }
                        if (specificationReviewer != null) {
                            if (wallClockExceeded(startedAt)) {
                                String failure = "Exercise generation reached its wall-clock budget before specification review, so the contract was not approved.";
                                return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage, failure, archivedConversation, conversation,
                                        unresolvedSpecificationFindings);
                            }
                            emit(progress, "Reviewing the specification against the instructor brief");
                            previousSpecificationReview = SpecFidelityCritic.SpecificationReview.retainBriefLearningGoals(previousSpecificationReview,
                                    approvedSpecs.learningGoals(sessionId).orElse(null));
                            SpecFidelityCritic.SpecificationReview review;
                            if (previousSpecificationReview != null) {
                                review = specificationReviewer.reviewSpecification(sourceBrief, selectedConcept, specSnapshot, previousSpecificationReview, usageSink, cancelled);
                            }
                            else if (selectedConcept == null) {
                                review = specificationReviewer.reviewSpecification(sourceBrief, specSnapshot, usageSink, cancelled);
                            }
                            else {
                                review = specificationReviewer.reviewSpecification(sourceBrief, selectedConcept, specSnapshot, usageSink, cancelled);
                            }
                            if (review.briefLearningGoals() != null) {
                                approvedSpecs.rememberLearningGoals(sessionId, review.briefLearningGoals());
                            }
                            previousSpecificationReview = review;
                            transcriptWriter.writeAudit(exercise.id(), "spec-review-" + ++specificationReviewNumber, SpecificationReviewPrompts.specificationReviewAudit(review));
                            if (cancelled.getAsBoolean()) {
                                return finish(exercise, AgentLoopResult.Status.CANCELLED, totalTurns, lastFinalMessage, archivedConversation, conversation,
                                        unresolvedSpecificationFindings);
                            }
                            List<String> missingDeclarations = BriefScaffoldingGate.suppliedDeclarationConflicts(approvedSpecs.learningGoals(sessionId).orElse(null), specSnapshot);
                            if (review.complete() && missingDeclarations.isEmpty() && review.findings().size() < bestSpecFindingCount) {
                                bestSpecFindingCount = review.findings().size();
                                bestSpecSnapshot = specSnapshot;
                                bestSpecFindings = review.findings();
                            }
                            if (!review.complete()) {
                                // Fail open on the subjective axis: a qualitative reviewer that cannot return a well-formed verdict must never discard a specification that
                                // already passed the deterministic mechanical gate. The draft just gated is the latest revision, usually written to fix what an earlier review
                                // measured, so it is frozen as is: restoring an older measured draft would bring back defects the agent had already corrected.
                                String reviewAdvisory;
                                if (specSnapshot.equals(bestSpecSnapshot)) {
                                    unresolvedSpecificationFindings = bestSpecFindings;
                                    reviewAdvisory = bestSpecFindings.isEmpty()
                                            ? "The latest specification review was inconclusive; continuing with the previously accepted, mechanically checked specification."
                                            : "The latest specification review was inconclusive; continuing with the unchanged specification and attaching the concerns its earlier "
                                                    + "review measured for instructor review.";
                                }
                                else {
                                    unresolvedSpecificationFindings = SpecificationReviewPrompts.unresolvedInconclusiveReviewFindings(review);
                                    reviewAdvisory = "The specification quality review was inconclusive; continuing with the latest mechanically checked specification and attaching "
                                            + "that uncertainty for instructor review.";
                                }
                                log.warn("Specification review was inconclusive for exercise {}; freezing the mechanically-valid specification and continuing", exercise.id());
                                emit(progress, reviewAdvisory);
                            }
                            else if (!review.accepted() && semanticSpecRefinementsUsed < MAX_SEMANTIC_SPEC_REFINEMENTS
                                    && allocatablePool(stage, remainingPool) >= MIN_STAGE_BUDGET) {
                                String reviewFeedback = review.feedback();
                                log.info("Specification review rejected the candidate for exercise {}: {}", exercise.id(), reviewFeedback);
                                semanticSpecRefinementsUsed++;
                                semanticSpecFeedback = reviewFeedback;
                                gateFeedback = SpecificationReviewPrompts.semanticSpecRefinementPrompt(reviewFeedback);
                                String rejectedDirection = !missingDeclarations.isEmpty() || "SUFFICIENT".equals(review.learningFitDirection()) ? null
                                        : review.learningFitDirection();
                                boolean repeatedLearningFitFailure = rejectedDirection != null && rejectedDirection.equals(previousRejectedLearningFitDirection);
                                previousRejectedLearningFitDirection = rejectedDirection;
                                if (conceptSelectionApplies && !conceptReplacementUnavailable && (review.conceptualReworkRequired() || repeatedLearningFitFailure)) {
                                    // The selected concept itself failed the pre-freeze review, so re-enter the context-separated discovery boundary rather than let the SPEC
                                    // agent privately replace its own plan. A repeated learning-fit direction also triggers reselection: rewriting a second time against an
                                    // unchanged qualitative proxy optimizes the proxy instead of the concept.
                                    // Discovery runs before the incumbent specification is cleared. Clearing first meant a re-entry that produced no replacement left the run
                                    // holding less than it started with: the reviewed specification was already gone, so the only exit was to fail the whole generation. An
                                    // unavailable concept reviewer is tolerated on the first selection above, which continues from the brief; it must not be fatal here, where
                                    // there is strictly more to lose.
                                    ExerciseConceptSelector.ConceptSelection replacement = null;
                                    ExerciseConceptSelector.ConceptFallback replacementFallback = null;
                                    if (conceptSelector != null) {
                                        if (wallClockExceeded(startedAt)) {
                                            String failure = "Exercise generation reached its wall-clock budget before replacement concept discovery, so no new model work "
                                                    + "was started.";
                                            return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage, failure, archivedConversation,
                                                    conversation, unresolvedSpecificationFindings);
                                        }
                                        replacement = conceptSelector.select(sourceBrief, CONCEPT_REPLACEMENT_FEEDBACK,
                                                Math.max(0, allocatablePool(stage, remainingPool) - MIN_STAGE_BUDGET), cancelled, usageSink, progress);
                                        totalTurns += replacement.turns();
                                        remainingPool = Math.max(0, remainingPool - replacement.turns());
                                        archivedConversation.addAll(replacement.transcript());
                                        transcriptWriter.writeAudit(exercise.id(), "concept-review-" + (semanticSpecRefinementsUsed + 1), replacement.auditSummary());
                                        if (cancelled.getAsBoolean()) {
                                            return finish(exercise, AgentLoopResult.Status.CANCELLED, totalTurns, replacement.feedback(), archivedConversation, conversation,
                                                    unresolvedSpecificationFindings);
                                        }
                                        replacementFallback = replacement.fallback();
                                    }
                                    if (replacement != null && !replacement.accepted() && replacementFallback == null) {
                                        // Nothing to replace the concept with, so the incumbent one and the specification written for it both stand. The reviewer's objection
                                        // travels to the instructor instead of taking the run down with it, and the refinement rounds that remain still improve the contract
                                        // this concept can reach. Downstream compile, test, and oracle gates stay fail-closed.
                                        conceptReplacementUnavailable = true;
                                        log.info("Exercise {}: replacement concept discovery produced no candidate; keeping the incumbent concept and specification",
                                                exercise.id());
                                        emit(progress, replacement.complete()
                                                ? "No replacement concept passed the learning-fit review. Continuing with the concept and specification this run already has, "
                                                        + "and attaching the review's objection for instructor review."
                                                : "Replacement concept discovery was unavailable. Continuing with the concept and specification this run already has, and "
                                                        + "attaching the review's objection for instructor review.");
                                        conceptFindings.addAll(SpecificationReviewPrompts.conceptReselectionUnavailableNotes(review));
                                    }
                                    else {
                                        if (conversation != null) {
                                            archivedConversation.addAll(conversation);
                                        }
                                        conversation = null;
                                        String clearResult;
                                        try {
                                            clearResult = baseTools.writeFile("SPEC.md", "");
                                        }
                                        catch (RuntimeException e) {
                                            clearResult = "ERROR: " + e.getMessage();
                                        }
                                        if (clearResult == null || clearResult.startsWith("ERROR")) {
                                            String failure = "Could not clear the rejected specification before concept replacement. Generation stopped to prevent the rejected "
                                                    + "contract from contaminating a fresh attempt." + (clearResult == null ? "" : "\n" + clearResult);
                                            return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage, failure, archivedConversation,
                                                    conversation, unresolvedSpecificationFindings);
                                        }
                                        if (replacement != null && replacement.accepted()) {
                                            selectedConcept = replacement.selectedConcept();
                                            // The rejected concept's objections described a design this run no longer builds, so carrying them would mislead the instructor.
                                            conceptFindings.clear();
                                        }
                                        else if (replacementFallback != null) {
                                            selectedConcept = replacementFallback.concept();
                                            conceptFindings.clear();
                                            conceptFindings.addAll(SpecificationReviewPrompts.conceptAdmissionNotes(replacementFallback));
                                            emit(progress, "No replacement concept was admitted outright. Continuing with candidate " + replacementFallback.candidate()
                                                    + ", the one the review rejected least, and attaching every objection for instructor review.");
                                            log.info("Exercise {}: no replacement concept was admitted; proceeding with candidate {} ({} failed selection axes)", exercise.id(),
                                                    replacementFallback.candidate(), replacementFallback.failedRequiredAxes());
                                        }
                                        previousRejectedLearningFitDirection = null;
                                        // The concept is being replaced, so every specification measured so far described a concept the reviewer rejected.
                                        bestSpecSnapshot = null;
                                        bestSpecFindingCount = Integer.MAX_VALUE;
                                        bestSpecFindings = List.of();
                                        previousSpecificationReview = assessmentCounterexample == null ? null
                                                : SpecificationReviewPrompts.executedAssessmentReview(assessmentCounterexample);
                                        // Neither rejected candidate text nor quote-rich SPEC feedback enters the fresh discovery/SPEC contexts: the independent reviewer
                                        // assesses the replacement from scratch against the raw brief.
                                        gateFeedback = null;
                                        semanticSpecFeedback = null;
                                        freshSemanticSpecAttempt = true;
                                    }
                                }
                                // Concept replacement may have moved the substep to concept discovery; the refinement that follows belongs to this stage again.
                                enterStep(progress, stage);
                                emit(progress, "Stage " + (index + 1) + "/" + STAGE_ORDER.size() + ": refining the specification after brief-fidelity review");
                                allocation = allocateStageBudget(SEMANTIC_SPEC_REFINEMENT_BUDGET, 0, allocatablePool(stage, remainingPool));
                                continue;
                            }
                            else if (!review.accepted()) {
                                // Keep subjective findings for instructor review. A draft missing required starter declarations cannot be frozen or restored.
                                log.info("Specification review still had findings for exercise {} after exhausting the refinement budget: {}", exercise.id(), review.feedback());
                                if (bestSpecSnapshot != null && (!missingDeclarations.isEmpty() || bestSpecFindingCount < review.findings().size())
                                        && !bestSpecSnapshot.equals(specSnapshot)) {
                                    // A later refinement left the contract worse than one this concept already reached, so restore the best draft before it becomes read-only.
                                    String restore = baseTools.writeFile("SPEC.md", bestSpecSnapshot);
                                    if (restore != null && !restore.startsWith("ERROR")) {
                                        log.info("Restored the best reviewed specification for exercise {} ({} findings) over the final refinement ({} findings)", exercise.id(),
                                                bestSpecFindingCount, review.findings().size());
                                        specSnapshot = bestSpecSnapshot;
                                        missingDeclarations = List.of();
                                        unresolvedSpecificationFindings = bestSpecFindings;
                                        emit(progress, "Keeping the strongest reviewed specification this concept produced.");
                                    }
                                    else {
                                        log.warn("Could not restore the best reviewed specification for exercise {}: {}", exercise.id(), restore);
                                    }
                                }
                                if (unresolvedSpecificationFindings.isEmpty()) {
                                    unresolvedSpecificationFindings = review.findings();
                                }
                                if (missingDeclarations.isEmpty()) {
                                    emit(progress, "Continuing with the reviewed specification; remaining concerns are attached for instructor review.");
                                }
                            }
                            if (!missingDeclarations.isEmpty()) {
                                return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage, String.join("\n", missingDeclarations),
                                        archivedConversation, conversation, missingDeclarations);
                            }
                        }
                        // Publish the APPROVED specification before anything downstream runs. From here on it is read-only: later stages repair executable artifacts against this
                        // exact contract rather than weakening or expanding it under compile pressure.
                        approvedSpecs.approve(sessionId, specSnapshot);
                        publishedSpec = specSnapshot;
                        if (specSink != null) {
                            specSink.accept(specSnapshot);
                        }
                        // SPEC approval is the provenance checkpoint: the audit transcript keeps the complete authoring conversation, but downstream stages see only the
                        // instructor brief and the approved workspace contract — never rejected candidates or pre-freeze reviewer discussion as a competing authority.
                        if (conversation != null) {
                            archivedConversation.addAll(conversation);
                            conversation = null;
                        }
                        emit(progress, gateProgressLabel(index, stage, gate, gateEvaluation.reused()));
                    }
                    stagePassed = true;
                    break;
                }

                log.info("Staged generation gate failed at stage {} for exercise {}: {}", stage, exercise.id(), gate.observation());
                if (stage == GenerationStage.SPEC) {
                    int refinement = mechanicalSpecRepairs.allocate(gate, allocatablePool(stage, remainingPool), remainingPool - STAGE_BASE_BUDGETS[1] - STATEMENT_TURN_RESERVE
                            - (MAX_SEMANTIC_SPEC_REFINEMENTS - semanticSpecRefinementsUsed) * SEMANTIC_SPEC_REFINEMENT_BUDGET);
                    if (refinement == 0) {
                        return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage, gate.observation(), archivedConversation, conversation,
                                unresolvedSpecificationFindings);
                    }
                    gateFeedback = semanticSpecFeedback == null ? gate.observation()
                            : SpecificationReviewPrompts.semanticSpecCorrectionPrompt(semanticSpecFeedback, gate.observation());
                    semanticSpecFeedback = null;
                    emit(progress, "Phase " + (index + 1) + "/" + STAGE_ORDER.size() + ": refining the specification after its review or consistency check");
                    allocation = refinement;
                    continue;
                }
                if (stage == GenerationStage.TESTS && assessmentRedesignUsed && canContinueTests && result.status() == AgentLoopResult.Status.BUDGET_EXHAUSTED) {
                    break;
                }
                boolean stageCanReenter = stageReentriesUsed == 0 && reentriesRemaining > 0;
                if (!stageCanReenter || allocatablePool(stage, remainingPool) < MIN_STAGE_BUDGET) {
                    // A failed TESTS gate still lets STATEMENT run: it can be authored from the approved SPEC and the tests that did execute, and the outer verifier then gives
                    // one repair context both artifacts instead of making a missing statement compete with the original test defect. SPEC has no safe downstream authority and
                    // STATEMENT has no later stage, so those still stop here.
                    if (stage == GenerationStage.TESTS) {
                        lastFinalMessage = appendGateReport(lastFinalMessage, gate.observation());
                        emit(progress, "The executable-build gate is still failing; preserving the reserved statement phase before authoritative repair.");
                        break;
                    }
                    return finishWithCause(exercise, stage == GenerationStage.SPEC ? AgentLoopResult.Status.ERROR : lastStatus, totalTurns, lastFinalMessage, gate.observation(),
                            archivedConversation, conversation, unresolvedSpecificationFindings);
                }
                // Cooperative cancellation between the failed attempt and its re-entry (the outer for-loop already checked before this stage's first attempt).
                if (cancelled.getAsBoolean()) {
                    return finish(exercise, AgentLoopResult.Status.CANCELLED, totalTurns, lastFinalMessage, archivedConversation, conversation, unresolvedSpecificationFindings);
                }
                stageReentriesUsed++;
                reentriesRemaining--;
                gateFeedback = gate.observation();
                emit(progress, "Stage " + (index + 1) + "/" + STAGE_ORDER.size() + ": retrying after gate feedback");
                int reentryPool = allocatablePool(stage, remainingPool);
                allocation = allocateStageBudget(STAGE_BASE_BUDGETS[index], 0,
                        stage == GenerationStage.TESTS ? testsAttemptPool(reentryPool, assessmentRedesignUsed && canContinueTests) : reentryPool);
            }

            // The run is leaving this stage, whether its gate passed or it exhausted its re-entries: the last moment its output exists in a live sandbox and the natural place
            // to snapshot it. Deliberately here and not per turn — a per-turn copy-out of three repositories would cost a relay round trip every turn to capture states this
            // boundary captures anyway.
            if (stageBoundarySink != null) {
                stageBoundarySink.accept(stage);
            }
            if (stage == GenerationStage.TESTS && assessmentRedesignUsed && !assessmentVerified && canContinueTests && !wallClockExceeded(startedAt)
                    && lastStatus == AgentLoopResult.Status.BUDGET_EXHAUSTED && approvedSpecs.approved(sessionId).isPresent()) {
                StagedRunOutcome paused = finish(exercise, AgentLoopResult.Status.BUDGET_EXHAUSTED, totalTurns, lastFinalMessage, archivedConversation, conversation,
                        unresolvedSpecificationFindings);
                return new StagedRunOutcome(paused.result(), paused.conversation(), paused.unresolvedSpecificationFindings(), null, conceptFindings,
                        new StagedAssessmentContinuation(startedAt, reentriesRemaining, approvedSpecs.approved(sessionId).orElseThrow(), lastTestsFeedback,
                                unresolvedSpecificationFindings, conceptFindings, GenerationStage.TESTS, assessmentCounterexample));
            }
        }
        if (assessmentRedesignUsed && !assessmentVerified) {
            return finishWithCause(exercise, AgentLoopResult.Status.ERROR, totalTurns, lastFinalMessage,
                    "The authoring budget ended before the redesigned assessment was verified.", archivedConversation, conversation, unresolvedSpecificationFindings);
        }
        return finish(exercise, lastStatus, totalTurns, lastFinalMessage, archivedConversation, conversation, unresolvedSpecificationFindings);
    }

    /** Builds the outcome on every exit path and writes the session transcript (best-effort, no-op unless a transcript directory is configured). */
    private StagedRunOutcome finish(GenerationInput exercise, AgentLoopResult.Status status, int totalTurns, String finalMessage, List<Message> archivedConversation,
            @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings) {
        return finish(exercise, status, totalTurns, finalMessage, archivedConversation, conversation, unresolvedSpecificationFindings, null, List.of());
    }

    private StagedRunOutcome finish(GenerationInput exercise, AgentLoopResult.Status status, int totalTurns, String finalMessage, List<Message> archivedConversation,
            @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings, @Nullable TerminationReason terminationReason) {
        return finish(exercise, status, totalTurns, finalMessage, archivedConversation, conversation, unresolvedSpecificationFindings, terminationReason, List.of());
    }

    private StagedRunOutcome finish(GenerationInput exercise, AgentLoopResult.Status status, int totalTurns, String finalMessage, List<Message> archivedConversation,
            @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings, @Nullable TerminationReason terminationReason,
            List<String> unresolvedConceptFindings) {
        return finish(exercise, status, totalTurns, finalMessage, archivedConversation, conversation, unresolvedSpecificationFindings, terminationReason, unresolvedConceptFindings,
                null);
    }

    /** Ends the run on a gate or budget failure; when that ends it with an error, the failure becomes the recorded stop cause. */
    private StagedRunOutcome finishWithCause(GenerationInput exercise, AgentLoopResult.Status status, int totalTurns, String lastFinalMessage, String failure,
            List<Message> archivedConversation, @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings) {
        return finish(exercise, status, totalTurns, appendGateReport(lastFinalMessage, failure), archivedConversation, conversation, unresolvedSpecificationFindings, null,
                List.of(), failure);
    }

    private StagedRunOutcome finish(GenerationInput exercise, AgentLoopResult.Status status, int totalTurns, String finalMessage, List<Message> archivedConversation,
            @Nullable List<Message> conversation, List<String> unresolvedSpecificationFindings, @Nullable TerminationReason terminationReason,
            List<String> unresolvedConceptFindings, @Nullable String stopCause) {
        List<Message> transcriptConversation = new ArrayList<>(archivedConversation);
        if (conversation != null) {
            transcriptConversation.addAll(conversation);
        }
        transcriptWriter.write(exercise.id(), "attempt-1-staged-" + status.name().toLowerCase(Locale.ROOT), transcriptConversation);
        return new StagedRunOutcome(new AgentLoopResult(status, totalTurns, finalMessage, status == AgentLoopResult.Status.ERROR ? stopCause : null), conversation,
                unresolvedSpecificationFindings, terminationReason, unresolvedConceptFindings);
    }

    /** A gate that reused the tools' cached check instead of re-running it says so, to keep the transcript honest about why it was instant. */
    private String gateProgressLabel(int index, GenerationStage stage, StageCheckResult gate, boolean reused) {
        String prefix = "Stage " + (index + 1) + "/" + STAGE_ORDER.size() + ": " + stage.displayName().toLowerCase(Locale.ROOT) + " gate ";
        if (!gate.passed()) {
            return prefix + "failed: " + firstLineBounded(gate.observation(), MAX_GATE_PROGRESS_CHARS);
        }
        return reused ? prefix + "passed (reused in-stage check)" : prefix + "passed";
    }

    static String firstLineBounded(@Nullable String text, int maxChars) {
        return StageGateEvaluator.firstLineBounded(text, maxChars);
    }

    /**
     * Allocates one stage's turn budget from the shared pool: its base plus whatever unspent rollover carried forward, capped by the remaining pool. The floor only applies
     * while the caller guarantees {@code remainingPool >= MIN_STAGE_BUDGET} (both the stage loop and the re-entry path check that before allocating), so the pool cap is hard.
     */
    static int allocateStageBudget(int base, int rollover, int remainingPool) {
        return Math.max(MIN_STAGE_BUDGET, Math.min(base + rollover, remainingPool));
    }

    private static int testsAttemptPool(int available, boolean canContinue) {
        return canContinue ? Math.max(MIN_STAGE_BUDGET, (available + 1) / 2) : available;
    }

    static int allocatablePool(GenerationStage stage, int remainingPool) {
        return stage == GenerationStage.STATEMENT ? remainingPool : Math.max(0, remainingPool - STATEMENT_TURN_RESERVE);
    }

    private boolean wallClockExceeded(Instant startedAt) {
        return Duration.between(startedAt, clock.get()).compareTo(authoringBudget) > 0;
    }

    private static String appendGateReport(String finalMessage, String gateReport) {
        if (gateReport == null || gateReport.isBlank()) {
            return finalMessage;
        }
        return finalMessage == null || finalMessage.isBlank() ? gateReport : finalMessage + "\n\n" + gateReport;
    }

    private static void emit(@Nullable Consumer<String> progress, String message) {
        AgentActivitySink.emit(progress, message);
    }

    /**
     * Publishes the machine-readable substep key of the stage the run is entering, so the client reads {@code spec}/{@code artifacts}/{@code statement} from the event instead of
     * parsing the "Phase 1/3: …" prose in {@link #STAGE_PROGRESS_LABELS}. Derived from {@link GenerationStage} itself, so there is one stage vocabulary rather than two.
     */
    private static void enterStep(@Nullable Consumer<String> progress, @Nullable GenerationStage stage) {
        GenerationActivityTracker activity = AgentActivitySink.trackerOf(progress);
        if (activity != null) {
            activity.step(stage == null ? null : stage.activityStep());
        }
    }

    void setClockForTests(Supplier<Instant> clock) {
        this.clock = clock;
    }
}
