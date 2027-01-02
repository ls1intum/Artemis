package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;

/** A deliberately faulty solution and independent examples. Neither is written to the candidate repositories. */
record ReviewProbe(List<Example> examples, String path, int line, String replacement) {

    private static final String PYTHON_PACKAGE = "assignment.";

    private static final Pattern PYTHON_CALL = Pattern.compile("assignment\\.[a-z][a-z0-9_]*\\.[a-zA-Z]\\w*\\([-0-9, ]+\\)");

    private static final Pattern PYTHON_VALUE = Pattern.compile("-?\\d+|True|False");

    private static final Pattern OCAML_CALL = Pattern.compile("Assignment\\.[a-z]\\w* [-0-9() ]+");

    private static final Pattern OCAML_VALUE = Pattern.compile("-?\\d+|true|false");

    private static final Pattern SOLUTION_FILE = Pattern.compile("solution/(main\\.c|src/assignment\\.ml|[a-z][a-z0-9_]*\\.py)");

    private static final Pattern FUNCTION = Pattern.compile("(?m)^(?:def |let (?:rec )?)([a-zA-Z]\\w*)\\b");

    private static final Pattern INTEGER = Pattern.compile("-?\\d+");

    /**
     * Models sometimes give the bare filename or copy a call as written in the task. Qualify those calls only against
     * an existing, unique source. Never guess which of several functions a bare argument belongs to.
     */
    ReviewProbe resolve(GradedDraft draft, GenerationBuildTool tool) {
        String relative = path.strip();
        var sources = draft.snapshot().files().stream().filter(file -> SOLUTION_FILE.matcher(file.path()).matches())
                .filter(file -> file.path().equals(relative) || file.path().equals("solution/" + relative) || file.path().endsWith("/" + relative)).toList();
        if (sources.size() != 1) {
            throw new InvalidProbe("The proposed change did not identify one solution file.");
        }
        var file = sources.getFirst();
        if (tool == GenerationBuildTool.GCC) {
            return new ReviewProbe(examples, file.path(), line, replacement);
        }
        String module = file.path().substring("solution/".length(), file.path().lastIndexOf('.'));
        String qualifier = tool == GenerationBuildTool.PYTEST ? PYTHON_PACKAGE + module + "." : "Assignment.";
        var functions = FUNCTION.matcher(new String(file.content(), StandardCharsets.UTF_8)).results().map(match -> match.group(1)).toList();
        var qualified = examples.stream().map(example -> {
            String input = qualify(example.input().strip(), tool, qualifier, functions);
            return new Example(example.name(), input, example.expected().strip());
        }).toList();
        return new ReviewProbe(qualified, file.path(), line, replacement);
    }

    private static String qualify(String input, GenerationBuildTool tool, String qualifier, List<String> functions) {
        if (input.startsWith(qualifier)) {
            return input;
        }
        if (tool == GenerationBuildTool.PYTEST && input.startsWith(qualifier.substring(PYTHON_PACKAGE.length()))) {
            return PYTHON_PACKAGE + input;
        }
        if (functions.size() == 1 && INTEGER.matcher(input).matches()) {
            return qualifier + functions.getFirst() + (tool == GenerationBuildTool.PYTEST ? "(" : " (") + input + ")";
        }
        for (String function : functions) {
            if (input.startsWith(function + (tool == GenerationBuildTool.PYTEST ? "(" : " "))) {
                return qualifier + input;
            }
        }
        throw new InvalidProbe("The example could not be matched to an exercise function.");
    }

    static final class InvalidProbe extends IllegalArgumentException {

        InvalidProbe(String message) {
            super(message);
        }
    }

    @JsonPropertyOrder({ "input", "expected", "name" })
    record Example(String name, String input, String expected) {

        // Review snippets execute only in the sandbox. Never promote arbitrary model-authored expressions to grading code.
        boolean canAdd(GenerationBuildTool tool) {
            return switch (tool) {
                case GCC -> true;
                case PYTEST -> PYTHON_CALL.matcher(input).matches() && PYTHON_VALUE.matcher(expected).matches();
                case DUNE -> OCAML_CALL.matcher(input).matches() && OCAML_VALUE.matcher(expected).matches();
                default -> false;
            };
        }
    }

    /** Rebuild the original submission with exactly one additional assertion on an existing learning task. */
    record Addition(Example example, String alongside) {

        List<GradedDraft.Task> bind(List<GradedDraft.Task> tasks) {
            return tasks.stream()
                    .map(task -> task.tests().contains(alongside) ? new GradedDraft.Task(task.title(), task.instruction(), append(task.tests(), example.name())) : task).toList();
        }

        <T> List<T> append(List<T> existing, T extra) {
            var result = new ArrayList<>(existing);
            result.add(extra);
            return result;
        }
    }

    ReviewProbe {
        if (examples == null || examples.isEmpty() || examples.size() > 3 || path == null || line <= 0 || replacement == null || replacement.isBlank()
                || replacement.lines().count() != 1 || replacement.length() > 2000) {
            throw new InvalidProbe("Expected independent examples and one small change to the reference solution.");
        }
        if (examples.stream().anyMatch(Objects::isNull)) {
            throw new InvalidProbe("Invalid example.");
        }
        examples = List.copyOf(examples);
        Set<String> inputs = new HashSet<>();
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Example example : examples) {
            if (!GradingContext.isStructuredTestName(example.name()) || !names.add(example.name()) || example.input() == null || !inputs.add(example.input())
                    || example.expected() == null || example.expected().isBlank() || example.input().length() > 1000 || example.expected().length() > 1000) {
                throw new InvalidProbe("Invalid independent example.");
            }
        }
    }

    GradedDraft changeSolution(GradedDraft draft) {
        if (!SOLUTION_FILE.matcher(path).matches()) {
            throw new InvalidProbe("Expected one solution source file.");
        }
        WorkspaceFile file = draft.snapshot().files().stream().filter(entry -> entry.path().equals(path)).findFirst()
                .orElseThrow(() -> new InvalidProbe("Unknown solution source."));
        String source = new String(file.content(), StandardCharsets.UTF_8);
        var lines = source.split("\n", -1);
        if (line > lines.length || lines[line - 1].isBlank() || lines[line - 1].strip().equals(replacement.strip())) {
            throw new InvalidProbe("The proposed change must replace a single nonempty source line.");
        }
        String previous = lines[line - 1];
        lines[line - 1] = previous.substring(0, previous.length() - previous.stripLeading().length()) + replacement.strip();
        return replace(draft, GradedDraft.source(path, String.join("\n", lines)), draft.tests());
    }

    private static GradedDraft replace(GradedDraft draft, WorkspaceFile replacement, Set<String> tests) {
        var files = new ArrayList<>(draft.snapshot().files());
        if (!files.removeIf(file -> file.path().equals(replacement.path()))) {
            throw new InvalidProbe("Missing review target.");
        }
        files.add(replacement);
        return new GradedDraft(new WorkspaceSnapshot(files), tests, Set.of());
    }

    static GradedDraft withExamples(GradedDraft draft, DraftAuthoringTools tools, List<Example> cases) {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        cases.forEach(example -> names.add(example.name()));
        return replace(draft, tools.reviewTests(cases), names);
    }

    /**
     * The original suite must accept the faulty solution, and a separate example must distinguish it from the reference.
     * A build error, missing report or ordinary crash is never a detected fault.
     */
    Evidence evaluate(DraftAuthoringTools tools, DraftVerifier verifier) throws IOException {
        var draft = tools.draft();
        // Evaluate confirmed examples against the same faulty copy to expose omissions in grading, without another build.
        var cases = new ArrayList<>(examples);
        for (var confirmed : tools.instructorExamples()) {
            if (examples.stream().noneMatch(proposed -> proposed.name().equalsIgnoreCase(confirmed.name()) || proposed.input().equals(confirmed.input()))) {
                cases.add(confirmed);
            }
        }
        var reference = withExamples(draft, tools, cases);
        var discrepancies = verifier.review(reference);
        if (!discrepancies.isEmpty()) {
            return new Evidence(Result.DISAGREEMENT, example(cases, discrepancies.getFirst().testName()));
        }
        var differences = verifier.review(changeSolution(reference));
        if (differences.isEmpty()) {
            return new Evidence(Result.INCONCLUSIVE, examples.getFirst());
        }
        var witness = example(cases, differences.getFirst().testName());
        return new Evidence(verifier.review(changeSolution(draft)).isEmpty() ? Result.SURVIVED : Result.DETECTED, witness);
    }

    private static Example example(List<Example> cases, String name) {
        return cases.stream().filter(sample -> sample.name().equals(name)).findFirst().orElseThrow();
    }

    enum Result {
        DETECTED, SURVIVED, DISAGREEMENT, INCONCLUSIVE
    }

    record Evidence(Result result, Example example) {
    }
}
