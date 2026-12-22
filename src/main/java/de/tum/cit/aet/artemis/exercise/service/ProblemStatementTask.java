package de.tum.cit.aet.artemis.exercise.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;

/**
 * A task of a problem statement, {@code [task][Task Name](testId1,testId2,...)}, with the status that the test results give it.
 *
 * @param name        the display name
 * @param testIds     the ids of the referenced tests; tests referenced by name are not in it
 * @param status      the status of the task
 * @param passedTests how many of the referenced tests passed
 */
public record ProblemStatementTask(String name, List<Long> testIds, Status status, int passedTests) {

    /** What the test results say about a task. */
    public enum Status {
        SUCCESS, FAIL, NOT_EXECUTED, NO_RESULT, NO_TESTS
    }

    /**
     * Matches the task syntax: {@code [task][Task Name](testId1,testId2,...)}.
     * <p>
     * The test list is written as an unrolled loop - a run of non-parenthesis characters, then any number of parenthesised
     * groups each followed by another such run. The earlier shape repeated a group once per comma
     * ({@code (?:,[^(),]+...)*}), and Java's matcher recurses per repetition, so an unclosed task with twenty thousand
     * commas raised a {@link StackOverflowError}. Commas are now absorbed by the character class, which does not recurse,
     * and the parenthesised groups that remain are bounded to a hundred, because Java recurses per repetition however the
     * loop is written: twenty thousand {@code ()} pairs overflowed the stack even in the unrolled form. A task list with
     * more than a hundred parenthesised entries is not real content, and beyond the bound the task simply does not match
     * and is rendered as written.
     * <p>
     * It accepts a slightly wider list than before, for instance one with empty entries; {@link #of} already discards
     * entries that are not test identifiers. Original note: test identifiers
     * are typically {@code <testid>123</testid>} values. Each identifier may carry one level of
     * parenthesized suffix (e.g. {@code testClass(Vehicle)}).
     * <p>
     * Named groups: {@code name} (task display name), {@code tests} (comma-separated test identifiers).
     */
    public static final Pattern PATTERN = Pattern.compile("\\[task]\\[(?<name>[^\\[\\]]+)]\\((?<tests>[^()]*(?:\\([^()]*\\)[^()]*){0,100})\\)");

    /** A test of the exercise, as the server stores it in a problem statement. */
    public static final Pattern TESTID_PATTERN = Pattern.compile("<testid>(\\d+)</testid>");

    /**
     * Reads the task at the current match of {@link #PATTERN}.
     *
     * @param matcher     a matcher of {@link #PATTERN} that has found a task
     * @param testResults the test results by test id, null if there is no result
     * @return the task with its status
     */
    public static ProblemStatementTask of(Matcher matcher, @Nullable Map<Long, TestFeedbackInputDTO> testResults) {
        String tests = matcher.group("tests");

        // Separators alone are not a reference: "[task][Name](,)" names no test. Without stripping them the task
        // would count as referencing tests, and with test results present the status would find nothing
        // failed and nothing unexecuted among its (empty) ids and report success for a task that tests nothing.
        boolean hasTestRefs = !tests.replace(",", "").isBlank();

        List<Long> testIds = new ArrayList<>();
        Matcher testIdMatcher = TESTID_PATTERN.matcher(tests);
        while (testIdMatcher.find()) {
            testIds.add(Long.parseLong(testIdMatcher.group(1)));
        }

        // A task may reference tests by name (e.g. on an unbuilt exercise) instead of by <testid>, possibly
        // mixed with ids. Name refs cannot be mapped to feedback here; detect whether any unresolved ref remains
        // by stripping the <testid> wrappers and the separators and checking for leftover content.
        boolean hasUnresolvedRefs = hasTestRefs && !TESTID_PATTERN.matcher(tests).replaceAll("").replace(",", "").isBlank();

        int passed = testResults == null ? 0 : (int) testIds.stream().map(testResults::get).filter(result -> result != null && result.passed()).count();
        return new ProblemStatementTask(matcher.group("name"), testIds, statusOf(testIds, hasTestRefs, hasUnresolvedRefs, testResults), passed);
    }

    private static Status statusOf(List<Long> testIds, boolean hasTestRefs, boolean hasUnresolvedRefs, @Nullable Map<Long, TestFeedbackInputDTO> testResults) {
        if (!hasTestRefs) {
            return Status.NO_TESTS;
        }
        if (testResults == null) {
            return Status.NO_RESULT;
        }
        boolean anyFailed = false;
        // Unresolved (name-only) refs cannot be matched to feedback, so they count as not executed.
        boolean anyNotExecuted = hasUnresolvedRefs;
        for (Long testId : testIds) {
            TestFeedbackInputDTO detail = testResults.get(testId);
            if (detail == null) {
                anyNotExecuted = true;
            }
            else if (!detail.passed()) {
                anyFailed = true;
            }
        }
        if (anyFailed) {
            return Status.FAIL;
        }
        return anyNotExecuted ? Status.NOT_EXECUTED : Status.SUCCESS;
    }
}
