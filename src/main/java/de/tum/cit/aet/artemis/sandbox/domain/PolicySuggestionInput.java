package de.tum.cit.aet.artemis.sandbox.domain;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * What a policy suggestion reads from a programming exercise, before anything of it is cut to the size the language model takes.
 *
 * @param problemStatement the problem statement; null if the exercise has none
 * @param templateFiles    the Java sources and build files of the template repository, by their path
 * @param solutionFiles    the Java sources and build files of the solution repository, by their path
 * @param testFiles        the Java sources and build files of the tests repository, by their path
 * @param tooLarge         the paths of the Java sources and build files that are not read because they are too large
 * @param builds           the latest build result of the template and of the solution repository
 */
public record PolicySuggestionInput(@Nullable String problemStatement, Map<String, String> templateFiles, Map<String, String> solutionFiles, Map<String, String> testFiles,
        TooLargeFiles tooLarge, List<BuildOutcome> builds) {

    /**
     * The files of each repository that a suggestion does not read because they are larger than the limit of a source.
     *
     * @param template the paths in the template repository
     * @param solution the paths in the solution repository
     * @param tests    the paths in the tests repository
     */
    public record TooLargeFiles(Set<String> template, Set<String> solution, Set<String> tests) {
    }

    /**
     * The latest build result of a repository.
     *
     * @param build       the repository
     * @param commitHash  the commit the build ran for, which is one of the tests repository if a change of the tests started it; null if no result exists or it names none
     * @param completedAt when the build finished; null if no result exists
     * @param available   whether a result exists; without one the repository was never built or its result is gone
     * @param buildFailed whether the build failed before the tests ran, e.g. because the code does not compile, so that it has no test cases
     * @param tests       the test cases that ran
     * @param logTail     the end of the build log of a failed build; null if the build did not fail or its log cannot be read
     */
    public record BuildOutcome(PolicySuggestionBuild build, @Nullable String commitHash, @Nullable ZonedDateTime completedAt, boolean available, boolean buildFailed,
            List<TestOutcome> tests, @Nullable String logTail) {

        /**
         * @param build the repository
         * @return the outcome of a repository without a build result
         */
        public static BuildOutcome none(PolicySuggestionBuild build) {
            return new BuildOutcome(build, null, null, false, false, List.of(), null);
        }
    }

    /**
     * A test case of a build result.
     *
     * @param testClass  the binary name of the class the test case ran in, e.g. {@code de.example.SortingTest}; null if the build does not tell
     * @param testName   the name of the test case as the build reports it, e.g. {@code sorts()}
     * @param passed     whether it passed
     * @param message    the message of its failure; null if it has none
     * @param violations the accesses Ares blocked according to the message
     */
    public record TestOutcome(@Nullable String testClass, String testName, boolean passed, @Nullable String message, List<SecurityViolation> violations) {
    }
}
