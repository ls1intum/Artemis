package de.tum.cit.aet.artemis.hyperion.protocol;

import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Core-captured grading facts needed for hidden-test validation and adaptation's total-wipe guard. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record GradingContext(boolean hasDueDate, @JsonInclude Set<String> baselineGradedTestNames, @JsonInclude Set<String> baselineHiddenTestNames, @Nullable Revision revision) {

    /** Only an in-place revision of a structured exercise may replace files within its requested scope. */
    public enum Revision {

        STATEMENT, TESTS, EXERCISE;

        private static final Set<String> TEST_FILES = Set.of("tests/behavior/test_exercise.py", "tests/cases.json", "tests/test/test.ml");

        private static final Set<String> OCAML_INTERFACES = Set.of("tests/assignment/assignment.mli", "tests/solution/solution.mli");

        private static final Pattern SOURCE = Pattern.compile("(?:template|solution)/(?:[a-z][a-z0-9_]{0,62}\\.py|main\\.c|src/assignment\\.mli?)");

        /**
         * @param path path of an existing file in the captured workspace
         * @return whether the file may be revised within this scope
         */
        public boolean permits(String path) {
            return path.equals("problem-statement.md") || this != STATEMENT && TEST_FILES.contains(path)
                    || this == EXERCISE && (OCAML_INTERFACES.contains(path) || SOURCE.matcher(path).matches());
        }
    }

    public GradingContext(boolean hasDueDate, Set<String> baselineGradedTestNames, Set<String> baselineHiddenTestNames) {
        this(hasDueDate, baselineGradedTestNames, baselineHiddenTestNames, null);
    }

    /** C and OCaml bind one generated example to each graded case. */
    public static final int MAX_EXAMPLES = 64;

    private static final Pattern STRUCTURED_TEST_NAME = Pattern.compile("test_\\w{1,120}");

    /** @return whether the fixed pytest, GCC and OUnit runners can bind a task with this test name */
    public static boolean isStructuredTestName(String name) {
        return name != null && STRUCTURED_TEST_NAME.matcher(name).matches();
    }

    public GradingContext {
        baselineGradedTestNames = Set.copyOf(baselineGradedTestNames);
        baselineHiddenTestNames = baselineHiddenTestNames == null ? Set.of() : Set.copyOf(baselineHiddenTestNames);
        if (baselineGradedTestNames.size() > WorkspaceSnapshot.MAX_FILES || baselineGradedTestNames.stream().anyMatch(name -> name.isBlank() || name.length() > 1_024)
                || baselineHiddenTestNames.size() > WorkspaceSnapshot.MAX_FILES || baselineHiddenTestNames.stream().anyMatch(name -> name.isBlank() || name.length() > 1_024)) {
            throw new IllegalArgumentException("Grading baseline exceeds its bounds");
        }
    }
}
