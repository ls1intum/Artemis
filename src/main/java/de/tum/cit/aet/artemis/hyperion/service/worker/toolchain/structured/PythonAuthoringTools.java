package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.nio.charset.StandardCharsets;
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

    @Override
    WorkspaceFile reviewTests(List<ReviewProbe.Example> cases) {
        var tests = new StringBuilder();
        for (var example : cases) {
            if (!example.input().startsWith("assignment.")) {
                throw new IllegalArgumentException("Use an assignment.module.function expression.");
            }
            String[] parts = example.input().split("\\.", 3);
            if (parts.length != 3 || !PythonDraft.MODULE.matcher(parts[1]).matches()) {
                throw new IllegalArgumentException("Missing Python module");
            }
            tests.append("def ").append(example.name()).append("():\n    import assignment.").append(parts[1]);
            if (instructorExamples().contains(example)) {
                // In Python True == 1 and False == 0. A confirmed boolean must be returned as a boolean, and vice versa.
                boolean bool = "True".equals(example.expected()) || "False".equals(example.expected());
                tests.append("\n    result = ").append(example.input()).append(bool ? "\n    assert result is " : "\n    assert not isinstance(result, bool) and result == ")
                        .append(example.expected()).append("\n");
            }
            else {
                tests.append("\n    assert (").append(example.input()).append(") == (").append(example.expected()).append(")\n");
            }
        }
        return GradedDraft.source("tests/behavior/test_exercise.py", tests.toString());
    }

    @Tool(description = "Submit a complete Python exercise for independent solution and starter grading. On rejection, correct the reported problem and resubmit the whole draft.")
    public String submit(@ToolParam(description = "Student-facing Markdown introduction and worked example, without task markers") String introduction,
            @ToolParam(description = "Tasks with title, instruction and tests (a list of bare pytest function names)") List<GradedDraft.Task> tasks,
            @ToolParam(description = "Python modules with name (no extension), solution and starter (complete source strings)") List<PythonDraft.Module> modules,
            @ToolParam(description = "Complete behavior/test_exercise.py source") String tests) {
        return verify(() -> PythonDraft.create(scaffolding, introduction, tasks, modules, tests), extra -> PythonDraft.create(scaffolding, introduction, extra.bind(tasks), modules,
                tests.stripTrailing() + "\n\n" + new String(reviewTests(List.of(extra.example())).content(), StandardCharsets.UTF_8)));
    }
}
