package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTask;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTaskRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTestCaseRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ProgrammingExerciseTaskService {

    private final ProgrammingExerciseTaskRepository programmingExerciseTaskRepository;

    private final ProgrammingExerciseTestCaseRepository programmingExerciseTestCaseRepository;

    /**
     * The test case list of a task, see {@link #TASK_PATTERN}. Its parts, in order:
     * <ol>
     * <li>the plain test cases before the first round bracket: no leading comma, no empty entry</li>
     * <li>any number of test cases with round brackets that are followed by at least one more test case: the name is the character in front of the bracket, the brackets hold
     * method parameters, and the rest of the entry up to its comma is followed by the plain test cases that come next</li>
     * <li>optionally the last test case with round brackets and the plain test cases after it</li>
     * <li>no trailing comma</li>
     * </ol>
     */
    private static final String TASK_TESTS_REGEX = "(?!,)(?![^()]*,,)[^()]*+" + "(?:(?<=[^(),])\\([^()]*+\\)[^(),]*+,(?!,)(?![^()]*,,)[^()]*+)*+"
            + "(?:(?<=[^(),])\\([^()]*+\\)[^(),]*+(?:,(?!,)(?![^()]*,,)[^()]*+)?)?+(?<!,)";

    /**
     * Pattern that is used to extract the tasks (capturing group {@code name}) and test case names (capturing groups {@code tests}) from the problem statement.
     * Example: "[task][Implement BubbleSort](testBubbleSort,testBubbleSortHidden)". Following groups are extracted by the capturing groups:
     * <ul>
     * <li>name: {@code Implement BubbleSort}
     * <li>tests: {@code testBubbleSort,testBubbleSortHidden}
     * </ul>
     * <p>
     * The first section - withing square brackets - captures the task identifier {@code [task]}.<br>
     * The second section {@code name} - within square brackets - matches the task name, allowing any characters but square brackets.<br>
     * The third and last section {@code tests} - within round brackets - captures zero, one or multiple test cases. Multiple test cases get separated by a comma and optional
     * whitespace. Each test case contains a test name with or without round brackets. These round brackets may contain method parameters. Test names may contain any characters but
     * round brackets, whitespace or commas. Method parameters only exclude round brackets. After round brackets a test case may contain additional characters excluding round
     * brackets or commas.<br>
     * Therefore, allowed test names are among others {@code testName}, {@code testName()}, {@code testName(1234, 12)}, {@code testName(testValue)[1]}, {@code Test Name}.<br>
     * For multiple testcases it's {@code testName,otherTestName()} or {@code testName,     otherTestName()}.<br>
     * <p>
     * The pattern is written so that matching needs no stack that grows with the number of test cases. Java regex recurses once per iteration of a backtracking group
     * repetition, which overflows the stack for long lists. Here the repetition is possessive, which does not recurse, and runs of plain test cases are matched by a single
     * character class. Lookaheads reject empty entries ({@code ,,}) and a leading comma, a lookbehind rejects a trailing comma and requires a name in front of every round bracket.
     * The accepted language is that of the original pattern, in which every test case was a repetition of its own, so a task may list any number of test cases.
     * <p>
     * This is coupled to the value used in `ProgrammingExerciseTaskExtensionWrapper`, `ProgrammingExerciseInstructionAnalysisService`, and `TaskCommand` in the client
     * If you change the regex, make sure to change it in all places!
     */
    private static final Pattern TASK_PATTERN = Pattern.compile("\\[task]\\[(?<name>[^\\[\\]]+)]\\((?<tests>" + TASK_TESTS_REGEX + ")\\)");

    /**
     * Regex to find PlantUML diagrams inside a problem statement.
     * This matches everything starting with {@code @startuml} and ending with {@code @enduml}.
     * The capture group 1 will be the content of the diagram (everything besides {@code @startuml} and {@code @enduml})
     */
    private static final Pattern PLANTUML_PATTERN = Pattern.compile("@startuml([^@]*)@enduml");

    /**
     * Regex to find test cases inside a PlantUML diagram.
     * Instructors can change the color of UML elements by using e.g {@code <color:testsColor(testConstructors[LinkedList])>+ LinkedList()</color>}
     * <p>
     * The first capture group of this pattern will contain the test name, in the example above {@code testConstructors[LinkedList]}.
     * The test name may contain spaces (e.g. a JUnit DisplayName such as {@code Test Attributes of Class}), but no parentheses except a trailing parameter list, which may be
     * separated from the name by spaces or tabs.
     * It's currently not possible to assign multiple test cases to a single UML element, so the whole capture is one test name and is never split at commas.
     * <p>
     * This is coupled to the value used in `ProgrammingExercisePlantUmlExtensionWrapper` in the client.
     * If you change the regex, make sure to change it in all places!
     */
    private static final Pattern TESTSCOLOR_PATTERN = Pattern.compile("testsColor\\((\\s*+[^()\\s]++(?:[ \\t]++[^()\\s]++)*+([ \\t]*+\\([^()]*+\\))?)\\)");

    private static final String TESTID_START = "<testid>";

    private static final String TESTID_END = "</testid>";

    private static final Pattern TESTID_PATTERN = Pattern.compile(TESTID_START + "(\\d+)" + TESTID_END);

    public ProgrammingExerciseTaskService(ProgrammingExerciseTaskRepository programmingExerciseTaskRepository,
            ProgrammingExerciseTestCaseRepository programmingExerciseTestCaseRepository) {
        this.programmingExerciseTaskRepository = programmingExerciseTaskRepository;
        this.programmingExerciseTestCaseRepository = programmingExerciseTestCaseRepository;
    }

    /**
     * Deletes a ProgrammingExerciseTask
     * This has to be manually done, as there is no orphanRemoval between the two entities
     *
     * @param task The task to delete
     */
    public void delete(ProgrammingExerciseTask task) {
        programmingExerciseTaskRepository.delete(task);
    }

    /**
     * Extracts all tasks from the problem statement of an exercise and saves them to the database.
     * All tasks that no longer exist will be deleted.
     * If there is already a task with the same test cases as a new one, but with a different name the existing one will be renamed.
     *
     * @param exercise The programming exercise to extract the tasks from
     */
    public void updateTasksFromProblemStatement(ProgrammingExercise exercise) {
        var previousTasks = programmingExerciseTaskRepository.findByExerciseIdWithTestCases(exercise.getId());
        var extractedTasks = new HashSet<>(extractTasks(exercise));
        // No changes
        if (previousTasks.equals(extractedTasks)) {
            return;
        }
        // Add all tasks that did not change
        var tasksToBeSaved = new HashSet<>(previousTasks);
        tasksToBeSaved.retainAll(extractedTasks);
        var tasksToBeDeleted = new HashSet<>(previousTasks);
        tasksToBeDeleted.removeAll(tasksToBeSaved);
        var tasksToBeAdded = new HashSet<>(extractedTasks);
        tasksToBeAdded.removeAll(tasksToBeSaved);
        // Check for tasks where only the name changed
        Iterator<ProgrammingExerciseTask> extractedTaskIterator = tasksToBeAdded.iterator();
        while (extractedTaskIterator.hasNext()) {
            ProgrammingExerciseTask extractedTask = extractedTaskIterator.next();
            Iterator<ProgrammingExerciseTask> previousTaskIterator = tasksToBeDeleted.iterator();
            while (previousTaskIterator.hasNext()) {
                ProgrammingExerciseTask previousTask = previousTaskIterator.next();
                if (previousTask.getTestCases().equals(extractedTask.getTestCases())) {
                    previousTask.setTaskName(extractedTask.getTaskName());
                    tasksToBeSaved.add(previousTask);
                    extractedTaskIterator.remove();
                    previousTaskIterator.remove();
                    break;
                }
            }
        }
        // Add all newly created tasks
        tasksToBeSaved.addAll(tasksToBeAdded);
        // Remove old tasks
        for (ProgrammingExerciseTask task : tasksToBeDeleted) {
            delete(task);
        }
        // Save all tasks
        for (ProgrammingExerciseTask task : tasksToBeSaved) {
            task.setExercise(exercise);
        }
        programmingExerciseTaskRepository.saveAll(tasksToBeSaved);
    }

    /**
     * Gets all tasks of an exercise together with their test cases, active and inactive alike, leaving the loaded
     * collections untouched. Callers that only want the active test cases filter while mapping to their response
     * shape; filtering the loaded collection in place would write to the task/test-case join table.
     *
     * @param exerciseId of the programming exercise
     * @return List of all tasks with their test cases
     */
    public List<ProgrammingExerciseTask> getTasksWithTestCases(long exerciseId) {
        return programmingExerciseTaskRepository.findByExerciseIdWithTestCaseElseThrow(exerciseId);
    }

    /**
     * Gets all tasks of an exercise excluding inactive test cases
     *
     * @param exerciseId of the programming exercise
     * @return Set of all tasks and its test cases
     */
    public Set<ProgrammingExerciseTask> getTasksWithoutInactiveTestCases(long exerciseId) {
        return programmingExerciseTaskRepository.findByExerciseIdWithTestCaseElseThrow(exerciseId).stream()
                .peek(task -> task.getTestCases().removeIf(Predicate.not(ProgrammingExerciseTestCase::isActive))).collect(Collectors.toSet());
    }

    /**
     * Gets all tasks of an exercise including the test cases assigned to those tasks.
     * Additionally, adds a new task for all test cases with no manually assigned task and adds all tests to that task
     *
     * @param exerciseId of the programming exercise
     * @return List of all tasks including one for not manually assigned tests
     */
    public List<ProgrammingExerciseTask> getTasksWithUnassignedTestCases(long exerciseId) {
        List<ProgrammingExerciseTask> tasks = programmingExerciseTaskRepository.findByExerciseIdWithTestCaseElseThrow(exerciseId);

        Set<ProgrammingExerciseTestCase> testsWithTasks = tasks.stream().flatMap(task -> task.getTestCases().stream()).collect(Collectors.toSet());

        // Additionally add all tests that are not manually assigned to a task
        Set<ProgrammingExerciseTestCase> testsWithoutTasks = programmingExerciseTestCaseRepository.findByExerciseId(exerciseId).stream()
                .filter(test -> !testsWithTasks.contains(test)).collect(Collectors.toSet());

        if (!testsWithoutTasks.isEmpty()) {
            ProgrammingExerciseTask unassignedTask = new ProgrammingExerciseTask();
            unassignedTask.setTaskName("Not assigned to task");
            unassignedTask.setTestCases(testsWithoutTasks);

            tasks.add(unassignedTask);
        }

        return tasks;
    }

    /**
     * Returns the extracted tasks and test cases from the problem statement markdown and
     * maps the tasks to the corresponding test cases for a programming exercise.
     *
     * @param exercise the exercise for which the tasks and test cases should be extracted
     * @return the extracted tasks with the corresponding test cases
     */
    private List<ProgrammingExerciseTask> extractTasks(ProgrammingExercise exercise) {
        var tasks = new ArrayList<ProgrammingExerciseTask>();
        var problemStatement = exercise.getProblemStatement();
        if (problemStatement == null || problemStatement.isEmpty()) {
            return tasks;
        }
        var matcher = TASK_PATTERN.matcher(problemStatement);
        var testCases = programmingExerciseTestCaseRepository.findByExerciseId(exercise.getId());
        while (matcher.find()) {
            var taskName = matcher.group("name");
            var capturedTestCaseNames = matcher.group("tests");

            var task = new ProgrammingExerciseTask();
            task.setTaskName(taskName);
            task.setExercise(exercise);

            var testCaseNames = extractTestCaseNames(capturedTestCaseNames);
            testCaseNames.stream().map(name -> findTestCaseFromProblemStatement(name, testCases)).flatMap(Optional::stream).forEach(task.getTestCases()::add);

            tasks.add(task);
        }
        return tasks;
    }

    /**
     * Finds every test reference in the problem statement's task markers that does NOT resolve to an ACTIVE test
     * case of the exercise (by exact name, unique case-insensitive name or {@code <testid>} id) — e.g. a typo, a stale name left over from
     * before a rename, or a test the transformation removed without updating the marker. Unlike
     * {@link #extractTasks}, which silently drops unresolved references when building tasks, this reports them so
     * callers can surface a precise error instead of a silently-broken task-test link.
     * <p>
     * Only ACTIVE test cases count. Artemis never deletes a test case row when the test disappears from the test
     * repository; it just flags it inactive, and grading reads active test cases only. Matching against inactive
     * rows too would report "resolved" for a task that can never be fulfilled — which is exactly what happened
     * for generated exercise variants: provisioning clones the source exercise WITH its test cases, so after the
     * agent renamed the tests, every stale reference to a source test name still found its (now inactive) row and
     * the variant-generation verify gate passed while every task in the problem statement was unlinked.
     *
     * @param exercise the exercise whose problem statement is checked
     * @return the raw, unresolved references exactly as written in the problem statement (e.g. {@code "testFoo()"},
     *         {@code "testClass[Bar]"}), in the order they appear; empty when every reference resolves
     */
    public List<String> findUnresolvedTaskTestReferences(ProgrammingExercise exercise) {
        var problemStatement = exercise.getProblemStatement();
        if (problemStatement == null || problemStatement.isEmpty()) {
            return List.of();
        }
        var testCases = programmingExerciseTestCaseRepository.findByExerciseIdAndActive(exercise.getId(), true);
        var matcher = TASK_PATTERN.matcher(problemStatement);
        List<String> unresolved = new ArrayList<>();
        while (matcher.find()) {
            var capturedTestCaseNames = matcher.group("tests");
            for (String testName : extractTestCaseNames(capturedTestCaseNames)) {
                // A whitespace-only reference list, e.g. "[task][Foo]( )", yields one empty name — reporting it
                // would send the agent after a blank test name.
                if (testName.isBlank()) {
                    continue;
                }
                if (findTestCaseFromProblemStatement(testName, testCases).isEmpty()) {
                    unresolved.add(testName);
                }
            }
        }
        return unresolved;
    }

    private Optional<ProgrammingExerciseTestCase> findTestCaseFromProblemStatement(String testName, Set<ProgrammingExerciseTestCase> testCases) {
        if (testName.startsWith(TESTID_START)) {
            Long id = extractTestId(testName);
            return testCases.stream().filter(tc -> tc.getId().equals(id)).findFirst();
        }
        else {
            // New name references use active candidates; stored ID references above retain their historical links.
            String storedTestName = ProgrammingExerciseTestCase.normalizeTestName(testName);
            var activeTestCases = testCases.stream().filter(testCase -> Boolean.TRUE.equals(testCase.isActive())).toList();
            var exactMatch = activeTestCases.stream().filter(tc -> tc.getTestName().equals(storedTestName)).findFirst();
            if (exactMatch.isPresent()) {
                return exactMatch;
            }
            var caseInsensitiveMatches = activeTestCases.stream().filter(tc -> tc.getTestName().equalsIgnoreCase(storedTestName)).limit(2).toList();
            return caseInsensitiveMatches.size() == 1 ? Optional.of(caseInsensitiveMatches.getFirst()) : Optional.empty();
        }
    }

    /**
     * Finds the test case id wrapped into a <testid></testid> text.
     * Returns null if the text does not reference a testid, but is, e.g., a name instead.
     * <p>
     * Examples:
     * <ul>
     * <li>{@code <testid>17</testid> -> 17}
     * <li>{@code testBubbleSort -> null}
     * </ul>
     *
     * @param testidText The text found in the problem statement.
     * @return the id of the test case
     */
    private Long extractTestId(String testidText) {
        var matcher = TESTID_PATTERN.matcher(testidText);
        if (!matcher.find()) {
            // This is not a test id but a name that did not get replaced previously, e.g., due to a typo
            return null;
        }

        try {
            return Long.parseLong(matcher.group(1));
        }
        catch (NumberFormatException ignore) {
            return null;
        }
    }

    /**
     * Get the test case names from the captured group by splitting by ',' if there are no unclosed rounded brackets for
     * the current test case. This respects the fact that parameterized tests may contain commas.
     * Example: "testInsert(InsertMock, 1),testClass[SortStrategy],testWithBraces()" results in the following list
     * ["testInsert(InsertMock, 1)", "testClass[SortStrategy]", "testWithBraces()"]
     *
     * @param capturedTestCaseNames the captured test case names matched from the problem statement
     * @return test case names
     */
    private List<String> extractTestCaseNames(String capturedTestCaseNames) {
        List<String> testCaseNames = new ArrayList<>();
        if ("".equals(capturedTestCaseNames)) {
            return testCaseNames;
        }

        int numberUnclosedRoundedBrackets = 0;
        StringBuilder currentTestCaseName = new StringBuilder();
        for (int i = 0; i < capturedTestCaseNames.length(); i++) {
            char currentChar = capturedTestCaseNames.charAt(i);

            // check potential split
            if (currentChar == ',' && numberUnclosedRoundedBrackets == 0) {
                String currentName = currentTestCaseName.toString().strip();
                if (!currentName.isEmpty()) {
                    testCaseNames.add(currentName);
                }
                currentTestCaseName = new StringBuilder();
                continue;
            }

            // count the numbers of brackets
            if (currentChar == '(') {
                numberUnclosedRoundedBrackets++;
            }
            else if (currentChar == ')') {
                numberUnclosedRoundedBrackets--;
            }

            currentTestCaseName.append(currentChar);
        }

        testCaseNames.add(currentTestCaseName.toString().trim());

        return testCaseNames;
    }

    /**
     * Converts a test name to its id-reference replacement in the problem statement.
     * Example: {@code testBubbleSort() -> <testid>27</testid>}
     *
     * @param testName  the test name to replace
     * @param testCases all test cases of the exercise, used to find the correct id
     * @return the new replacement to be used in the problem statement
     */
    private String convertTestNameToTestIdReplacement(String testName, Set<ProgrammingExerciseTestCase> testCases) {
        return findTestCaseFromProblemStatement(testName, testCases).map(testCase -> TESTID_START + testCase.getId() + TESTID_END).orElse(testName);
    }

    /**
     * Prepares a saved problem statement (with test ids) for editors.
     * Replaces the test ids with test names.
     * The problem statement of the passed exercise gets changed, but the result does not get saved.
     *
     * @param exercise The exercise where its problem statement is updated
     */
    public void replaceTestIdsWithNames(ProgrammingExercise exercise) {
        // Also replace inactive test cases; don't send any test ids (e.g. ids referring to previously active test cases) to the editor.
        // The client will then show a warning that the mentioned test name no longer exists.
        exercise.setProblemStatement(replaceTestIdsWithNames(exercise.getProblemStatement(), exercise.getId()));
    }

    /**
     * Replaces the test ids of a saved problem statement with test names, see {@link #replaceTestIdsWithNames(ProgrammingExercise)}.
     *
     * @param problemStatement the saved problem statement, may be null
     * @param exerciseId       the id of the exercise it belongs to
     * @return the problem statement for editors
     */
    public @Nullable String replaceTestIdsWithNames(@Nullable String problemStatement, long exerciseId) {
        if (problemStatement == null || problemStatement.isEmpty()) {
            return problemStatement;
        }
        return replaceReferences(problemStatement, programmingExerciseTestCaseRepository.findByExerciseId(exerciseId), this::extractTestNamesFromTestIds,
                this::convertTestIdToTestName);
    }

    private String extractTestNamesFromTestIds(String capturedTestCaseIds, Set<ProgrammingExerciseTestCase> testCases) {
        var capturedTestIds = extractTestCaseNames(capturedTestCaseIds);

        return capturedTestIds.stream().map(tc -> convertTestIdToTestName(tc, testCases)).collect(Collectors.joining(","));
    }

    private String convertTestIdToTestName(String testId, Set<ProgrammingExerciseTestCase> testCases) {
        Long id = extractTestId(testId);

        if (id == null) {
            // no matching test case e.d. due to a typo, leave it as it is
            return testId;
        }

        for (ProgrammingExerciseTestCase tc : testCases) {
            if (tc.getId().equals(id)) {
                String testName = tc.getTestName();
                return Objects.requireNonNullElse(testName, testId);
            }
        }
        return testId;
    }

    /**
     * Replaces the test names embedded into the problem statement with their corresponding id.
     * The problem statement of the passed exercise gets changed, but the result does not get saved.
     * <p>
     * Example:
     * Input: [task][Implement BubbleSort](testBubbleSort, testClass[BubbleSort])
     * Output: [task][Implement BubbleSort](<testid>15</testid>,<testid>18</testid>)
     *
     * @param exercise the exercise to replace the test names in the problem statement
     */
    public void replaceTestNamesWithIds(ProgrammingExercise exercise) {
        // Only replace active test cases (tests that actually exist in the repository).
        // The other test cases will get replaced as soon as they get active.
        String problemStatement = exercise.getProblemStatement();
        if (problemStatement != null && !problemStatement.isEmpty()) {
            exercise.setProblemStatement(previewTestReferences(exercise.getId()).apply(problemStatement));
        }
    }

    /**
     * Resolve task lists and single PlantUML references in an authorized editor preview with the same
     * active tests and matching rules used on save. No draft or exercise is persisted.
     *
     * @param exerciseId the programming exercise whose tests the caller can edit or view
     * @return the request-local transformation to run after masking code
     */
    public UnaryOperator<String> previewTestReferences(long exerciseId) {
        var tests = programmingExerciseTestCaseRepository.findByExerciseIdAndActive(exerciseId, true);
        return markdown -> replaceReferences(markdown, tests, this::extractTestCaseIdReplacementsFromNames, this::convertTestNameToTestIdReplacement);
    }

    /**
     * Replaces a comma separated list of test case names with their corresponding id replacement.
     * We keep the test name if no matching test case exists (e.g. due to a typo).
     * <p>
     * Example: {@code testBubbleSort(),doesNotExists -> <testid>27</testid>,doesNotExists }
     */
    private String extractTestCaseIdReplacementsFromNames(String capturedTestCaseNames, Set<ProgrammingExerciseTestCase> testCases) {
        var testCaseNames = extractTestCaseNames(capturedTestCaseNames);

        return testCaseNames.stream().map(testName -> convertTestNameToTestIdReplacement(testName, testCases)).collect(Collectors.joining(","));
    }

    /**
     * Replaces the test references of all tasks and PlantUML diagrams in the problem statement.
     *
     * @param markdown       the problem statement
     * @param testCases      the test cases used for the lookup
     * @param listReplacer   converts the comma separated test list of a task
     * @param singleReplacer converts the single test reference of a {@code testsColor(...)} element; it must not split at commas, as a test name may contain them
     * @return the new problem statement
     */
    private String replaceReferences(String markdown, Set<ProgrammingExerciseTestCase> testCases, BiFunction<String, Set<ProgrammingExerciseTestCase>, String> listReplacer,
            BiFunction<String, Set<ProgrammingExerciseTestCase>, String> singleReplacer) {
        if (testCases.isEmpty()) {
            return markdown;
        }
        return replacePlantUMLTestCases(replaceTaskTests(markdown, testCases, listReplacer), testCases, singleReplacer);
    }

    /**
     * Looks for all tasks in the given problem statement, and replaces its mentioned test cases using the given replacer method.
     * Replacer methods are {@link ProgrammingExerciseTaskService#extractTestCaseIdReplacementsFromNames(String, Set)}
     * or {@link ProgrammingExerciseTaskService#extractTestNamesFromTestIds(String, Set)}.
     *
     * @param problemStatement the problem statement to replace the tasks
     * @param testCases        all test cases of the exercise; used to look up the new value to use
     * @param replacer         the replacer method that gets executed when a test case gets found
     * @return the new problem statement
     */
    private String replaceTaskTests(String problemStatement, Set<ProgrammingExerciseTestCase> testCases, BiFunction<String, Set<ProgrammingExerciseTestCase>, String> replacer) {
        Matcher matcher = TASK_PATTERN.matcher(problemStatement);

        return matcher.replaceAll(matchResult -> {
            // group 1: task name, group 2: test names, e.g, testBubbleSort,testClass[BubbleSort]
            String taskName = matchResult.group(1);
            String testNames = matchResult.group(2);

            // converted testids, e.g., <testid>10</testid>,<testid>12</testid>
            String testIds = replacer.apply(testNames, testCases);

            // construct a new task using the testids
            return Matcher.quoteReplacement("[task][%s](%s)".formatted(taskName, testIds));
        });
    }

    /**
     * Looks for all test cases integrated into plantuml diagrams in the given problem statement, and replaces its test case using the given replacer method.
     * Each {@code testsColor(...)} captures exactly one test reference, so the replacer gets the whole capture and must not split it at commas.
     * Replacer methods are {@link ProgrammingExerciseTaskService#convertTestNameToTestIdReplacement(String, Set)}
     * or {@link ProgrammingExerciseTaskService#convertTestIdToTestName(String, Set)}.
     *
     * @param problemStatement the problem statement to replace the plantuml diagram tests
     * @param testCases        all test cases of the exercise; used to look up the new value to use
     * @param replacer         the replacer method that gets executed with the single test reference when one gets found
     * @return the new problem statement
     */
    private String replacePlantUMLTestCases(String problemStatement, Set<ProgrammingExerciseTestCase> testCases,
            BiFunction<String, Set<ProgrammingExerciseTestCase>, String> replacer) {
        Matcher matcher = PLANTUML_PATTERN.matcher(problemStatement);

        return matcher.replaceAll(matchResult -> {
            // matchResult: Full UML diagram (everything between @startuml and @enduml)
            String diagram = matchResult.group();
            Matcher tests = TESTSCOLOR_PATTERN.matcher(diagram);
            return Matcher.quoteReplacement(tests.replaceAll(testsMatchResult -> {
                // testsMatchResult: one testscolor instance, e.g. testsColor(testAttributes[BubbleSort])
                String fullMatch = testsMatchResult.group();
                // group 1: test name, e.g, testAttributes[BubbleSort]
                String testName = testsMatchResult.group(1);
                // id to insert, e.g., <testid>15</testid>
                String testId = replacer.apply(testName.strip(), testCases);
                return Matcher.quoteReplacement(fullMatch.replace(testName, testId));
            }));
        });
    }

    /**
     * Updates the problem statement by replacing existing testid references with the newly provided ids.
     * Used when importing programming exercises.
     * <p>
     * Example: {@code <testid>27</testid> -> <testid>52</testid>}
     *
     * @param exercise             the exercise to replace the ids in.
     * @param newTestCaseIdByOldId a map indicating which ids should be replaced with their corresponding new ones.
     */
    public void updateTestIds(ProgrammingExercise exercise, Map<Long, Long> newTestCaseIdByOldId) {
        // Input old ids (<testid>27</testid>), output new ids (<testid>123</testid>)
        BiFunction<String, Set<ProgrammingExerciseTestCase>, String> remapSingleId = (testReference, testCases) -> {
            Long id = extractTestId(testReference);
            if (id == null || !newTestCaseIdByOldId.containsKey(id)) {
                return testReference;
            }
            return TESTID_START + newTestCaseIdByOldId.get(id) + TESTID_END;
        };
        String problemStatement = exercise.getProblemStatement();
        if (problemStatement != null && !problemStatement.isEmpty()) {
            exercise.setProblemStatement(replaceReferences(problemStatement, programmingExerciseTestCaseRepository.findByExerciseId(exercise.getId()), (capture,
                    testCases) -> extractTestCaseNames(capture).stream().map(testReference -> remapSingleId.apply(testReference, testCases)).collect(Collectors.joining(",")),
                    remapSingleId));
        }
    }
}
