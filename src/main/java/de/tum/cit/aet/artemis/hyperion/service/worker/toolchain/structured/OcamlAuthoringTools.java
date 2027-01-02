package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.workspace.BinaryContent;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;

/** The worker owns the Dune project, submission checker, standard library overrides and OUnit runner. */
final class OcamlAuthoringTools extends DraftAuthoringTools {

    private static final Set<String> METADATA = Set.of(".gitignore", ".gitattributes", ".ocamlformat");

    private static final List<String> HARNESS = List.of("run.sh", "assignment/dune", "solution/dune", "test/dune", "checker/dune", "checker/checker.ml", "overrides/dune",
            "overrides/overrides.ml");

    OcamlAuthoringTools(List<WorkspaceFile> project, DraftVerifier verifier, GenerationObserver observer) {
        super(project, verifier, observer);
    }

    record Example(String name, String expression, String expected) {
    }

    @Override
    WorkspaceFile reviewTests(List<ReviewProbe.Example> cases) {
        var tests = new StringBuilder();
        for (var example : cases) {
            if (!example.input().startsWith("Assignment.")) {
                throw new IllegalArgumentException("Use an Assignment.function expression.");
            }
            appendCase(tests, new Example(example.name(), example.input(), example.expected()));
        }
        return testFile(tests);
    }

    @Tool(description = "Submit a complete OCaml exercise for independent solution and starter grading.")
    public String submit(@ToolParam(description = "Markdown introduction and worked example") String introduction,
            @ToolParam(description = "Learning tasks with title, instruction and tests (case names)") List<GradedDraft.Task> tasks,
            @ToolParam(description = "Shared assignment.mli signature") String signature, @ToolParam(description = "Complete solution assignment.ml") String solution,
            @ToolParam(description = "Complete starter assignment.ml") String starter,
            @ToolParam(description = "Examples with a test_ name, a call like Assignment.add (-2) 3 and its expected value, here 1") List<Example> cases) {
        return verify(() -> create(scaffolding, introduction, tasks, signature, solution, starter, cases), extra -> create(scaffolding, introduction, extra.bind(tasks), signature,
                solution, starter, extra.append(cases, new Example(extra.example().name(), extra.example().input(), extra.example().expected()))));
    }

    static GradedDraft create(List<WorkspaceFile> project, String introduction, List<GradedDraft.Task> tasks, String signature, String solution, String starter,
            List<Example> cases) {
        if (cases == null || cases.isEmpty() || cases.size() > GradingContext.MAX_EXAMPLES || tasks == null || tasks.isEmpty() || tasks.size() > cases.size()) {
            throw new IllegalArgumentException("Supply 1–64 examples and at least one task, each linked to its examples.");
        }
        var names = new LinkedHashSet<String>();
        var expressions = new HashSet<String>();
        var tests = new StringBuilder();
        for (Example example : cases) {
            if (example == null || example.name() == null || !names.add(example.name()) || example.expression() == null || !example.expression().startsWith("Assignment.")
                    || !expressions.add(example.expression().strip()) || example.expected() == null || example.expected().isBlank()) {
                throw new IllegalArgumentException("Use unique test_ names and Assignment.function calls and give each an expected value.");
            }
            appendCase(tests, example);
        }
        var files = new ArrayList<>(project);
        files.add(GradedDraft.source("problem-statement.md", GradedDraft.statement(introduction, tasks, names)));
        for (String path : List.of("template/src/assignment.mli", "solution/src/assignment.mli", "tests/assignment/assignment.mli", "tests/solution/solution.mli")) {
            files.add(GradedDraft.source(path, signature));
        }
        files.add(GradedDraft.source("solution/src/assignment.ml", solution));
        files.add(GradedDraft.source("template/src/assignment.ml", starter));
        files.add(testFile(tests));
        return new GradedDraft(new WorkspaceSnapshot(files), Set.copyOf(names), Set.copyOf(expressions));
    }

    private static void appendCase(StringBuilder tests, Example example) {
        tests.append("  check \"").append(example.name()).append("\" (fun () -> ").append(example.expression()).append(") (").append(example.expected()).append(");\n");
    }

    private static WorkspaceFile testFile(StringBuilder tests) {
        return GradedDraft.source("tests/test/test.ml", GradedDraft.resource("templates/hyperion/ocaml/test.ml").replace("(* cases *)", tests));
    }

    static List<WorkspaceFile> projectFiles(WorkspaceSnapshot seed) {
        var retained = new ArrayList<WorkspaceFile>();
        for (var file : seed.files()) {
            String path = file.path();
            String relative = path.substring(path.indexOf('/') + 1);
            if (BinaryContent.isBinary(file.content())) {
                throw new IllegalArgumentException("An OCaml draft cannot contain binary files");
            }
            if (METADATA.contains(relative)) {
                retained.add(file);
            }
            else if (!path.equals("problem-statement.md") && !standardFile(path, relative)) {
                throw new IllegalArgumentException("OCaml generation requires the standard Artemis Assignment project.");
            }
        }
        for (String path : HARNESS) {
            String content = GradedDraft.resource("templates/ocaml/test/" + path).replace("${studentParentWorkingDirectoryName}", "assignment")
                    .replace("${solutionWorkingDirectory}", "solution").replace("${testWorkingDirectory}", "tests");
            var trusted = GradedDraft.source("tests/" + path, content);
            boolean executable = seed.files().stream().anyMatch(file -> file.executable() && file.path().equals(trusted.path()));
            retained.add(executable ? new WorkspaceFile(trusted.path(), trusted.content(), true) : trusted);
        }
        String dune = GradedDraft.resource("templates/ocaml/exercise/src/dune");
        retained.add(GradedDraft.source("template/src/dune", dune));
        retained.add(GradedDraft.source("solution/src/dune", dune));
        return List.copyOf(retained);
    }

    private static boolean standardFile(String path, String relative) {
        if (path.startsWith("tests/")) {
            return HARNESS.contains(relative) || Set.of("assignment/assignment.mli", "solution/solution.mli", "test/test.ml").contains(relative);
        }
        return Set.of("src/dune", "src/assignment.ml", "src/assignment.mli").contains(relative);
    }
}
