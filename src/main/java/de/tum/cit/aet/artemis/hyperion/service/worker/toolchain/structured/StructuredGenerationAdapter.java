package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.aiworker.api.SandboxApi;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationAssignment;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationParameters;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationProgress;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopResult;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopRunner;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;
import de.tum.cit.aet.artemis.hyperion.service.worker.ToolchainGenerationAdapter;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.WorkerGenerationPolicy;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.WorkerUsageRecorder;

/** Shared lifecycle for structured submissions graded against the solution and the starter in one isolated session. */
abstract class StructuredGenerationAdapter implements ToolchainGenerationAdapter {

    private static final Logger log = LoggerFactory.getLogger(StructuredGenerationAdapter.class);

    private final String language;

    private final GenerationBuildTool buildTool;

    private final String systemPrompt;

    private SandboxApi sandbox;

    private final String image;

    private final WorkerGenerationPolicy policy;

    StructuredGenerationAdapter(SandboxApi sandbox, LlmClientService llmClientService, String image, String language, GenerationBuildTool buildTool, String systemPrompt) {
        this.language = language;
        this.buildTool = buildTool;
        this.systemPrompt = systemPrompt;
        this.image = image;
        this.sandbox = sandbox;
        this.policy = new WorkerGenerationPolicy(llmClientService);
    }

    abstract GradedDraft qualificationDraft();

    abstract List<WorkspaceFile> scaffolding(WorkspaceSnapshot seed);

    abstract DraftAuthoringTools authoringTools(List<WorkspaceFile> files, DraftVerifier verifier, GenerationObserver observer);

    @Override
    public @Nullable String prepareImage(boolean primary) {
        if (primary) {
            qualifyImage();
            return null;
        }
        try {
            var resolved = sandbox.resolveImage(image);
            sandbox = resolved.sandbox();
            qualifyImage();
            return resolved.digest();
        }
        catch (RuntimeException failure) {
            log.warn("{} grading image {} unavailable. Continuing without this language.", language, image, failure);
            return null;
        }
    }

    /** Exercise the same reset, offline build and JUnit report path used for grading. This startup check never calls a model. */
    private void qualifyImage() {
        var fixture = qualificationDraft();
        var environment = sandbox.forExecution(UUID.randomUUID());
        String session = environment.createSession();
        try {
            var result = new DraftVerifier(environment, session, () -> false, buildTool).verify(fixture);
            if (!result.mechanicallyVerified()) {
                throw new IllegalStateException("The selected sandbox cannot grade " + language + " exercises. " + result.report());
            }
        }
        finally {
            environment.destroySession(session);
        }
    }

    @Override
    public GenerationOutput generate(GenerationAssignment assignment, BooleanSupplier cancelled, GenerationObserver observer, Consumer<GenerationOutput> checkpoint) {
        var brief = assignment.brief();
        if (!toolchain().equals(brief.toolchain()) || brief.resolvedBuildTool() != buildTool || brief.mode() != ExerciseBrief.Mode.GENERATE
                || !"assignment".equals(brief.namespace())) {
            throw new IllegalArgumentException("The " + language + " worker requires a default generation assignment");
        }
        var scaffolding = scaffolding(assignment.seed());
        var parameters = assignment.parameters();
        var usage = new WorkerUsageRecorder(parameters.maxTokens(), parameters.cachedInputTokenWeight(),
                event -> observer.progress("Provider usage recorded.", new GenerationProgress(null, null, null, event)));
        var stopAuthoring = WorkerGenerationPolicy.stopAuthoring(cancelled, usage, assignment.authoringDeadline());
        var stopVerification = WorkerGenerationPolicy.stopVerification(cancelled, assignment.authoringDeadline());
        if (stopAuthoring.getAsBoolean()) {
            return new GenerationOutput(new WorkspaceSnapshot(List.of()), new VerificationResult(false, false, false, 0, List.of("Authoring stopped.")), null,
                    SpecFidelityReport.empty(), "CANCELLED", usage.snapshot(), usage.accountingState(), parameters.effortProfile());
        }
        var model = policy.workerModel(parameters.llmPreset());
        var runner = new AgentLoopRunner(List.of(model), parameters.contextWindowTokens(), Duration.ofMinutes(5), policy.cooldown())
                .withRepairModel(policy.repairModel(parameters));
        var environment = sandbox.forExecution(assignment.identity().executionId());
        String session = environment.createSession();
        try {
            var tools = authoringTools(scaffolding, new DraftVerifier(environment, session, stopVerification, buildTool), observer);
            String prompt = "Exercise: " + brief.title() + "\nInstructor brief: " + brief.prompt();
            if (brief.problemStatement() != null && !brief.problemStatement().isBlank()) {
                prompt += "\nCurrent problem-statement.md:\n" + brief.problemStatement();
            }
            observer.progress("Designing the " + language + " exercise.", new GenerationProgress("DESIGNING", null, null, null));
            usage.recordAttempt();
            var loop = runner.run(systemPrompt, prompt, tools, parameters.maxTurns(), stopAuthoring, usage, observer);
            return outcome(tools, parameters, usage, loop, checkpoint);
        }
        finally {
            environment.destroySession(session);
        }
    }

    private static GenerationOutput outcome(DraftAuthoringTools tools, GenerationParameters parameters, WorkerUsageRecorder usage, AgentLoopResult loop,
            Consumer<GenerationOutput> checkpoint) {
        var candidate = tools.candidate();
        var verification = tools.verification();
        if (verification.mechanicallyVerified()) {
            // Differential tests alone do not establish that the generated contract matches the instructor's intent.
            var review = new SpecFidelityReport(List.of(SpecFidelityReport.MANUAL_REVIEW));
            String digest = candidate.sha256();
            checkpoint.accept(new GenerationOutput(candidate, verification, digest, review, "REVIEW_UNAVAILABLE", usage.snapshot(), GenerationOutput.AccountingState.PENDING,
                    parameters.effortProfile()));
            return new GenerationOutput(candidate, verification, digest, review, "REVIEW_UNAVAILABLE", usage.snapshot(), usage.accountingState(), parameters.effortProfile());
        }
        String reason = switch (loop.status()) {
            case CANCELLED -> "CANCELLED";
            case ERROR -> tools.isSandboxSessionTerminated() ? "ENVIRONMENT_UNAVAILABLE" : "AGENT_ERROR";
            case BUDGET_EXHAUSTED, COMPLETED -> "MECHANICAL_REPAIR_EXHAUSTED";
        };
        return new GenerationOutput(candidate, verification, null, SpecFidelityReport.empty(), reason, usage.snapshot(), usage.accountingState(), parameters.effortProfile());
    }
}
