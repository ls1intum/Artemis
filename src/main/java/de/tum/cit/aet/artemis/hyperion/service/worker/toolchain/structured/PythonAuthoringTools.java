package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;

/** A single typed submission keeps simple exercises to one provider turn. Rejections feed the existing bounded agent loop. */
final class PythonAuthoringTools extends DraftAuthoringTools {

    PythonAuthoringTools(List<WorkspaceFile> scaffolding, DraftVerifier verifier, GenerationObserver observer) {
        super(scaffolding, verifier, observer);
    }

    @Tool(description = "Submit a complete Python exercise for independent solution and starter grading. On rejection, correct the reported problem and resubmit the whole draft.")
    public String submit(@ToolParam(description = "Student-facing Markdown introduction and worked example, without task markers") String introduction,
            @ToolParam(description = "Tasks with title, instruction and tests (a list of bare pytest function names)") List<GradedDraft.Task> tasks,
            @ToolParam(description = "Python modules with name (no extension), solution and starter (complete source strings)") List<PythonDraft.Module> modules,
            @ToolParam(description = "Complete behavior/test_exercise.py source") String tests) {
        return verify(() -> PythonDraft.create(scaffolding, introduction, tasks, modules, tests));
    }
}
