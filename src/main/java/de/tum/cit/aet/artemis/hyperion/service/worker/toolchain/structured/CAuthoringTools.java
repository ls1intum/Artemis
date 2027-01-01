package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.workspace.BinaryContent;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;

/** The model supplies source and data only. Paths, build inputs and the test runner come from Artemis. */
final class CAuthoringTools extends DraftAuthoringTools {

    private final JsonMapper mapper;

    CAuthoringTools(List<WorkspaceFile> scaffolding, DraftVerifier verifier, GenerationObserver observer, JsonMapper mapper) {
        super(scaffolding, verifier, observer);
        this.mapper = mapper;
    }

    record Example(String name, @com.fasterxml.jackson.annotation.JsonInclude String input, String expected) {
    }

    @Override
    WorkspaceFile reviewTests(List<ReviewProbe.Example> cases) {
        var examples = cases.stream().map(example -> new Example(example.name(), example.input(), example.expected())).toList();
        return GradedDraft.source("tests/cases.json", mapper.writeValueAsString(examples));
    }

    @Tool(description = "Submit a complete C exercise for independent solution and starter grading.")
    public String submit(@ToolParam(description = "Student-facing Markdown introduction with a worked example") String introduction,
            @ToolParam(description = "Learning tasks with title, instruction and tests (case names)") List<GradedDraft.Task> tasks,
            @ToolParam(description = "Complete solution main.c") String solution, @ToolParam(description = "Complete starter main.c") String starter,
            @ToolParam(description = "Examples with a test_ name, stdin input and expected stdout") List<Example> cases) {
        return verify(() -> create(scaffolding, introduction, tasks, solution, starter, cases, mapper), extra -> create(scaffolding, introduction, extra.bind(tasks), solution,
                starter, extra.append(cases, new Example(extra.example().name(), extra.example().input(), extra.example().expected())), mapper));
    }

    static GradedDraft create(List<WorkspaceFile> scaffolding, String introduction, List<GradedDraft.Task> tasks, String solution, String starter, List<Example> cases,
            JsonMapper mapper) {
        if (cases == null || cases.isEmpty() || cases.size() > GradingContext.MAX_EXAMPLES || tasks == null || tasks.isEmpty() || tasks.size() > cases.size()) {
            throw new IllegalArgumentException("Supply 1–64 examples and at least one task, each linked to its examples.");
        }
        var names = new LinkedHashSet<String>();
        var inputs = new HashSet<String>();
        for (Example example : cases) {
            if (example == null || example.name() == null || !names.add(example.name()) || example.input() == null || !inputs.add(example.input()) || example.expected() == null
                    || example.expected().isBlank()) {
                throw new IllegalArgumentException("Use unique test_ names and inputs and give every example a non-empty expected output.");
            }
        }
        var files = new ArrayList<>(scaffolding);
        files.add(GradedDraft.source("solution/main.c", solution));
        files.add(GradedDraft.source("template/main.c", starter));
        files.add(GradedDraft.source("tests/cases.json", mapper.writeValueAsString(cases)));
        files.add(GradedDraft.source("problem-statement.md", GradedDraft.statement(introduction, tasks, names)));
        return new GradedDraft(new WorkspaceSnapshot(files), Set.copyOf(names), Set.copyOf(inputs));
    }

    static List<WorkspaceFile> projectFiles(WorkspaceSnapshot seed) {
        var retained = new ArrayList<WorkspaceFile>();
        for (var file : seed.files()) {
            if (BinaryContent.isBinary(file.content())) {
                throw new IllegalArgumentException("A C draft cannot contain binary files");
            }
            switch (file.path()) {
                case "template/.gitignore", "template/.gitattributes", "solution/.gitignore", "solution/.gitattributes", "tests/.gitignore" -> retained.add(file);
                case "template/helloWorld.c", "solution/helloWorld.c", "template/main.c", "solution/main.c", "template/Makefile", "solution/Makefile",
                        "template/.vscode/launch.json", "template/.vscode/tasks.json", "problem-statement.md" -> {
                    // Replace the sample program and its build files.
                }
                default -> {
                    if (!file.path().startsWith("tests/")) {
                        throw new IllegalArgumentException("The C generation worker requires the default GCC project layout");
                    }
                }
            }
        }
        String makefile = GradedDraft.resource("templates/c/gcc/exercise/Makefile").replace("helloWorld", "main");
        for (String root : List.of("template", "solution", "tests")) {
            retained.add(GradedDraft.source(root + "/Makefile", makefile));
        }
        retained.add(GradedDraft.source("tests/testUtils/c/shadow_exec.c", GradedDraft.resource("templates/c/gcc/test/testUtils/c/shadow_exec.c")));
        retained.add(GradedDraft.source("tests/Tests.py", GradedDraft.resource("templates/hyperion/c/Tests.py")));
        return List.copyOf(retained);
    }

}
