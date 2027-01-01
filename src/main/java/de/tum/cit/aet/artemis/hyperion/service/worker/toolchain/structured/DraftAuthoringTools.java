package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationProgress;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.SubmitVetoAware;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.TurnAware;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;

/** A single typed submission keeps simple exercises to one provider turn. Rejections feed the existing bounded agent loop. */
abstract class DraftAuthoringTools implements SubmitVetoAware, TurnAware {

    final List<WorkspaceFile> scaffolding;

    private final DraftVerifier verifier;

    private final GenerationObserver observer;

    private Set<String> requiredTests = Set.of();

    private Function<ReviewProbe.Addition, GradedDraft> extend;

    private int turn;

    private Set<String> testNames = Set.of();

    private boolean terminated;

    private boolean vetoed;

    private WorkspaceSnapshot candidate = new WorkspaceSnapshot(List.of());

    private VerificationResult verification = new VerificationResult(false, false, false, 0, List.of("No exercise was submitted."));

    DraftAuthoringTools(List<WorkspaceFile> scaffolding, DraftVerifier verifier, GenerationObserver observer) {
        this.scaffolding = scaffolding;
        this.verifier = verifier;
        this.observer = observer;
    }

    abstract WorkspaceFile reviewTests(List<ReviewProbe.Example> cases);

    final void preserveTests(Set<String> names) {
        requiredTests = names;
    }

    final GradedDraft extend(ReviewProbe.Addition addition) {
        return extend.apply(addition);
    }

    final String verify(Supplier<GradedDraft> submission, Function<ReviewProbe.Addition, GradedDraft> extendSubmission) {
        extend = extendSubmission;
        vetoed = true;
        GradedDraft draft;
        try {
            draft = submission.get();
            if (!draft.tests().containsAll(requiredTests)) {
                throw new IllegalArgumentException("Keep the graded test names of the source exercise: " + requiredTests);
            }
        }
        catch (IllegalArgumentException rejection) {
            verification = new VerificationResult(false, false, false, 0, List.of(rejection.getMessage()));
            return verification.report();
        }
        candidate = draft.snapshot();
        testNames = draft.tests();
        for (var file : candidate.files()) {
            if (!scaffolding.contains(file)) {
                String text = new String(file.content(), StandardCharsets.UTF_8);
                var change = new GenerationProgress.FileChange(file.path(), "write", turn, Instant.now(), text);
                observer.progress("Updated " + file.path(), new GenerationProgress(null, null, change, null));
            }
        }
        observer.progress("Verifying the solution and starter in the sandbox.", new GenerationProgress("VERIFYING", null, null, null));
        try {
            verification = verifier.verify(draft);
        }
        catch (SandboxUnavailableException unavailable) {
            terminated = true;
            throw unavailable;
        }
        vetoed = !verification.mechanicallyVerified();
        return verification.report();
    }

    @Override
    public void onTurn(int turn) {
        this.turn = turn;
    }

    @Override
    public boolean consumeSubmitVeto() {
        boolean result = vetoed;
        vetoed = false;
        return result;
    }

    @Override
    public Optional<String> pendingCompletionFeedback() {
        return Optional.of("Use submit to provide the complete exercise.");
    }

    @Override
    public boolean isSandboxSessionTerminated() {
        return terminated;
    }

    GradedDraft draft() {
        return new GradedDraft(candidate, testNames);
    }

    WorkspaceSnapshot candidate() {
        return candidate;
    }

    VerificationResult verification() {
        return verification;
    }
}
