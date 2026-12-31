package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.python;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationProgress;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.SubmitVetoAware;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.TurnAware;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;

/** A single typed submission keeps simple exercises to one provider turn. Rejections feed the existing bounded agent loop. */
final class PythonAuthoringTools implements SubmitVetoAware, TurnAware {

    private final List<WorkspaceFile> scaffolding;

    private final PythonVerifier verifier;

    private final GenerationObserver observer;

    private int turn;

    private boolean terminated;

    private boolean vetoed;

    private WorkspaceSnapshot candidate = new WorkspaceSnapshot(List.of());

    private VerificationResult verification = new VerificationResult(false, false, false, 0, List.of("No Python exercise was submitted."));

    PythonAuthoringTools(List<WorkspaceFile> scaffolding, PythonVerifier verifier, GenerationObserver observer) {
        this.scaffolding = scaffolding;
        this.verifier = verifier;
        this.observer = observer;
    }

    @Tool(description = "Submit a complete Python exercise for independent solution and starter grading. On rejection, correct the reported problem and resubmit the whole draft.")
    public String submit(@ToolParam(description = "Student-facing Markdown introduction and worked example, without task markers") String introduction,
            @ToolParam(description = "Tasks with title, instruction and tests (a list of bare pytest function names)") List<PythonDraft.Task> tasks,
            @ToolParam(description = "Python modules with name (no extension), solution and starter (complete source strings)") List<PythonDraft.Module> modules,
            @ToolParam(description = "Complete behavior/test_exercise.py source") String tests) {
        vetoed = true;
        PythonDraft draft;
        try {
            draft = PythonDraft.create(scaffolding, introduction, tasks, modules, tests);
        }
        catch (IllegalArgumentException rejection) {
            verification = new VerificationResult(false, false, false, 0, List.of(rejection.getMessage()));
            return verification.report();
        }
        candidate = draft.snapshot();
        for (var file : candidate.files()) {
            if (!scaffolding.contains(file)) {
                String text = new String(file.content(), StandardCharsets.UTF_8);
                var change = new GenerationProgress.FileChange(file.path(), "write", turn, Instant.now(), text);
                observer.progress("Updated " + file.path(), new GenerationProgress(null, null, change, null));
            }
        }
        observer.progress("Verifying the solution and starter with pytest.", new GenerationProgress("VERIFYING", null, null, null));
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
        return Optional.of("Use submit to provide the complete Python exercise.");
    }

    @Override
    public boolean isSandboxSessionTerminated() {
        return terminated;
    }

    WorkspaceSnapshot candidate() {
        return candidate;
    }

    VerificationResult verification() {
        return verification;
    }
}
