package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;
import de.tum.cit.aet.artemis.hyperion.protocol.ConfirmedExample;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationProgress;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.SubmitVetoAware;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.TurnAware;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

/** A single typed submission keeps simple exercises to one provider turn. Rejections feed the existing bounded agent loop. */
abstract class DraftAuthoringTools implements SubmitVetoAware, TurnAware {

    final List<WorkspaceFile> scaffolding;

    private final DraftVerifier verifier;

    private final GenerationObserver observer;

    private final List<ReviewProbe.Example> instructorExamples = new ArrayList<>();

    private Set<String> requiredTests = Set.of();

    private WorkspaceSnapshot original;

    private GradingContext.Revision revision;

    private Function<ReviewProbe.Addition, GradedDraft> extend;

    private int turn;

    private GradedDraft draft = new GradedDraft(new WorkspaceSnapshot(List.of()), Set.of(), Set.of());

    private boolean terminated;

    private boolean vetoed;

    private VerificationResult verification = new VerificationResult(false, false, false, 0, List.of("No exercise was submitted."));

    DraftAuthoringTools(List<WorkspaceFile> scaffolding, DraftVerifier verifier, GenerationObserver observer) {
        this.scaffolding = scaffolding;
        this.verifier = verifier;
        this.observer = observer;
    }

    abstract WorkspaceFile reviewTests(List<ReviewProbe.Example> cases);

    final void requireExamples(List<ConfirmedExample> examples, GenerationBuildTool tool) {
        for (var example : examples) {
            String name = "test_instructor_" + (instructorExamples.size() + 1);
            String expected = example.expected();
            var probe = switch (tool) {
                case PYTEST -> new ReviewProbe.Example(name, "assignment." + example.input(), switch (expected) {
                    case "true" -> "True";
                    case "false" -> "False";
                    default -> expected;
                });
                case DUNE -> new ReviewProbe.Example(name, "Assignment." + example.input(), expected);
                case GCC -> new ReviewProbe.Example(name, example.input(), expected);
                default -> throw new IllegalArgumentException("Expected a structured grading harness.");
            };
            instructorExamples.add(probe);
        }
    }

    /** Exercise the exact candidate with independent inputs. Their temporary test names never become grading or task bindings. */
    final VerificationResult verifyCandidate(GradedDraft candidate) {
        var result = verifier.verify(candidate);
        if (!result.mechanicallyVerified() || instructorExamples.isEmpty()) {
            return result;
        }
        try {
            var examples = ReviewProbe.withExamples(candidate, this, instructorExamples);
            var failures = verifier.review(examples);
            if (failures.isEmpty()) {
                return new VerificationResult(true, true, true, result.testCount(), List.of(), result.templateFailureEvidence(), instructorExamples.size());
            }
            String name = failures.getFirst().testName();
            var sample = instructorExamples.stream().filter(example -> example.name().equals(name)).findFirst().orElseThrow();
            return new VerificationResult(false, false, true, result.testCount(),
                    List.of("The solution disagrees with instructor example " + sample.input() + " => " + sample.expected() + ". Preserve the expected result."));
        }
        catch (IOException | UncheckedIOException | JacksonException | WorkspaceArchive.RejectedWorkspaceEntryException | IllegalArgumentException _) {
            return new VerificationResult(false, false, true, result.testCount(), List.of("Could not run the instructor examples. Check the API and expected results."));
        }
    }

    final List<ReviewProbe.Example> instructorExamples() {
        return List.copyOf(instructorExamples);
    }

    final void preserveTests(Set<String> names) {
        requiredTests = names;
    }

    final void restrictChanges(WorkspaceSnapshot original, GradingContext.Revision revision) {
        this.original = original;
        this.revision = revision;
    }

    final boolean canExtendTests() {
        return revision != GradingContext.Revision.STATEMENT;
    }

    final GradedDraft extend(ReviewProbe.Addition addition) {
        return scoped(extend.apply(addition));
    }

    /** Verify and preview exactly the bytes that can be saved. Both snapshots are sorted by path. */
    private GradedDraft scoped(GradedDraft submission) {
        if (revision == null) {
            return submission;
        }
        var files = new ArrayList<>(submission.snapshot().files());
        if (files.size() != original.files().size()) {
            throw new IllegalArgumentException("Keep the original file layout and every module name.");
        }
        boolean changedTests = false;
        for (int i = 0; i < files.size(); i++) {
            var previous = original.files().get(i);
            var proposed = files.get(i);
            if (!previous.path().equals(proposed.path()) || previous.executable() != proposed.executable()) {
                throw new IllegalArgumentException("Keep the original file and module names, including " + previous.path());
            }
            if (!revision.permits(previous.path())) {
                files.set(i, previous);
                changedTests |= revision == GradingContext.Revision.STATEMENT && previous.path().startsWith("tests/") && !previous.equals(proposed);
            }
        }
        // Never cite a coverage witness from a test that was discarded while restoring the instructor's suite.
        return new GradedDraft(new WorkspaceSnapshot(files), submission.tests(), changedTests ? Set.of() : submission.gradingWitnesses());
    }

    final String verify(Supplier<GradedDraft> submission, Function<ReviewProbe.Addition, GradedDraft> extendSubmission) {
        extend = extendSubmission;
        vetoed = true;
        GradedDraft draft;
        try {
            draft = scoped(submission.get());
            if (!draft.tests().containsAll(requiredTests)) {
                throw new IllegalArgumentException("Keep the graded test names of the source exercise: " + requiredTests);
            }
        }
        catch (IllegalArgumentException rejection) {
            verification = new VerificationResult(false, false, false, 0, List.of(rejection.getMessage()));
            return verification.report();
        }
        this.draft = draft;
        for (var file : draft.snapshot().files()) {
            if (!scaffolding.contains(file)) {
                String text = new String(file.content(), StandardCharsets.UTF_8);
                var change = new GenerationProgress.FileChange(file.path(), "write", turn, Instant.now(), text);
                observer.progress("Updated " + file.path(), new GenerationProgress(null, null, change, null));
            }
        }
        observer.progress("Verifying the solution and starter in the sandbox.", new GenerationProgress("VERIFYING", null, null, null));
        try {
            verification = verifyCandidate(draft);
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
        return draft;
    }

    WorkspaceSnapshot candidate() {
        return draft.snapshot();
    }

    VerificationResult verification() {
        return verification;
    }
}
