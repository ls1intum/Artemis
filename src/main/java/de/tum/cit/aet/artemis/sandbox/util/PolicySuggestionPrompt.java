package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.BuildOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TestOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolation;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Writes what the language model is given to suggest the resource accesses of the tests: the tests it may name with the policy each of them uses, the
 * policies, the build results with the accesses Ares blocked, the problem statement and the three repositories. Every part has its own longest length and
 * the data as a whole has one, so that the request has a known upper bound whatever the exercise holds: however many test cases, policies, failed test cases
 * and files it has, and however long each of them is. The most useful comes first; what is cut or left out is marked in the text and reported.
 */
public final class PolicySuggestionPrompt {

    /**
     * The longest data of a request, with the note that it was cut. It lies below the sum of what the parts may take, so an exercise that fills every part
     * loses the end of the data, where the least useful stands: the template repository and, before it, the solution repository.
     */
    static final int MAX_LENGTH = 200_000;

    /** The longest list of the tests, which holds a line for each test class and test case. */
    static final int MAX_TESTS_LENGTH = 30_000;

    /** The longest text of all policies together. */
    static final int MAX_POLICIES_LENGTH = 24_000;

    static final int MAX_POLICY_LENGTH = 6_000;

    /** The longest list of the failed test cases of one build. */
    static final int MAX_BUILD_LENGTH = 40_000;

    /** The failed test cases listed for one build; a build that fails as a whole fails every test case the same way. */
    static final int MAX_FAILED_TESTS = 40;

    /** The longest message of a failed test case, and the longest description of a blocked access. */
    static final int MAX_MESSAGE_LENGTH = 800;

    static final int MAX_LOG_LENGTH = 3_000;

    static final int MAX_STATEMENT_LENGTH = 12_000;

    /** The longest text of the files of one repository, with the line that names each file. */
    static final int MAX_REPOSITORY_LENGTH = 40_000;

    static final int MAX_FILE_LENGTH = 16_000;

    /** The paths listed of the files or policies that are left out. */
    private static final int MAX_OMITTED_PATHS = 30;

    /** The longest path in that list. */
    private static final int MAX_OMITTED_PATH_LENGTH = 200;

    private static final String END_OF_DATA = "\n[cut: the data ends here, because it has reached its longest length]\n";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-z]+)}}");

    private PolicySuggestionPrompt() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * The data of a request.
     *
     * @param text      the text
     * @param truncated whether a part of the input is cut or left out, so the model does not see everything
     */
    public record Data(String text, boolean truncated) {
    }

    /**
     * Fills the placeholders of a prompt template, e.g. {@code {{data}}}. The template is read once from start to end, so a value can never bring a
     * placeholder of its own into the prompt.
     *
     * @param template the template
     * @param values   the value of each placeholder, by its name
     * @return the template with the values; a placeholder without a value stays as it is
     */
    public static String fill(String template, Map<String, String> values) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder filled = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(filled, Matcher.quoteReplacement(values.getOrDefault(matcher.group(1), matcher.group())));
        }
        return matcher.appendTail(filled).toString();
    }

    /**
     * Writes the data of a request.
     *
     * @param input     what was read from the exercise
     * @param policies  the policies of the commit of the tests repository that was read
     * @param structure the test classes of that commit
     * @return the data, cut to its upper bound
     */
    public static Data data(PolicySuggestionInput input, SandboxPoliciesDTO policies, SandboxTestStructureDTO structure) {
        Writer writer = new Writer();
        writer.tests(policies, structure);
        writer.policies(policies);
        input.builds().forEach(build -> writer.build(build, structure));
        writer.statement(input.problemStatement());
        writer.repository("TESTS REPOSITORY", input.testFiles(), input.tooLarge().tests());
        writer.repository("SOLUTION REPOSITORY", input.solutionFiles(), input.tooLarge().solution());
        writer.repository("TEMPLATE REPOSITORY", input.templateFiles(), input.tooLarge().template());
        return writer.data();
    }

    /**
     * Finds the test of the tests repository that a test case of a build result is, to name it like a policy assigns it.
     *
     * @param structure the test classes of the tests repository
     * @param testClass the binary name of the class the test case ran in; null if the build does not tell
     * @param testName  the name of the test case as the build reports it, e.g. {@code sorts()} or {@code sorts(int)[2]}
     * @return {@code Class#method} for a test case of a test class, or the class if the method is none of its test cases, e.g. in a nested class; empty if the
     *         test case belongs to no test class or to more than one
     */
    public static Optional<String> entryOf(SandboxTestStructureDTO structure, @Nullable String testClass, String testName) {
        int parameters = testName.indexOf('(');
        String method = (parameters < 0 ? testName : testName.substring(0, parameters)).strip();
        if (testClass != null) {
            // $ may be part of the name of a top-level class, so the longest name that is a test class is the class the test case ran in or a class around it.
            for (int end = testClass.length(); end > 0; end = testClass.lastIndexOf('$', end - 1)) {
                String name = testClass.substring(0, end);
                boolean nested = end < testClass.length();
                Optional<SandboxTestStructureDTO.TestClassDTO> found = structure.testClasses().stream()
                        .filter(candidate -> candidate.testClass() && candidate.qualifiedName().equals(name)).findFirst();
                if (found.isPresent()) {
                    // A test case of a nested class is assigned with the class around it, even if that class declares a test case of the same name.
                    return Optional.of(!nested && hasTestCase(found.get(), method) ? name + PolicyAssignments.METHOD_SEPARATOR + method : name);
                }
            }
            return Optional.empty();
        }
        List<SandboxTestStructureDTO.TestClassDTO> candidates = structure.testClasses().stream().filter(candidate -> candidate.testClass() && hasTestCase(candidate, method))
                .toList();
        return candidates.size() == 1 ? Optional.of(candidates.getFirst().qualifiedName() + PolicyAssignments.METHOD_SEPARATOR + method) : Optional.empty();
    }

    private static boolean hasTestCase(SandboxTestStructureDTO.TestClassDTO testClass, String method) {
        return testClass.testCases().contains(method) || testClass.inheritedCases().contains(method);
    }

    /**
     * Describes a blocked access in one line.
     *
     * @param violation the blocked access
     * @return e.g. {@code FILE read /tmp/in.txt (by de.example.Client.load via java.nio.file.Files.readString(java.nio.file.Path))}; an access that Ares found in
     *         the compiled code before the test ran names no resource and says so
     */
    public static String describe(SecurityViolation violation) {
        StringBuilder line = new StringBuilder(violation.category().name()).append(' ').append(violation.action());
        if (violation.resource() != null) {
            line.append(' ').append(violation.resource());
        }
        else if (violation.caller() != null && violation.category() != SecurityViolationCategory.OTHER) {
            line.append(", found in the compiled code before the test ran");
        }
        if (violation.caller() != null) {
            line.append(" (by ").append(violation.caller());
            if (violation.api() != null) {
                line.append(" via ").append(violation.api());
            }
            line.append(')');
        }
        return line.toString();
    }

    /**
     * Collects the text and whether something was cut. Each section has a longest length for what the exercise brings into it; the title of the section and
     * the notes on what is left out come on top, and their length is fixed.
     */
    private static final class Writer {

        private final StringBuilder text = new StringBuilder();

        private boolean truncated;

        /** The characters that the current section can still take. */
        private int remaining;

        private void section(String title, int maxLength) {
            text.append("\n===== ").append(title).append(" =====\n");
            remaining = maxLength;
        }

        /**
         * Appends a part to the current section if the section can still take it.
         *
         * @return whether it was appended; otherwise the data counts as cut
         */
        private boolean appendIfItFits(CharSequence part) {
            if (part.length() > remaining) {
                truncated = true;
                return false;
            }
            remaining -= part.length();
            text.append(part);
            return true;
        }

        /**
         * @return a text of the exercise as a line or as lines, cut to a length
         */
        private String cut(String content, int maxLength) {
            if (content.length() > maxLength) {
                truncated = true;
                return content.substring(0, maxLength) + "\n[cut: " + (content.length() - maxLength) + " more characters]\n";
            }
            return content.endsWith("\n") ? content : content + "\n";
        }

        /** Names the first of the files or policies that are left out and counts the rest. */
        private void notIncluded(List<String> omitted, String what) {
            if (omitted.isEmpty()) {
                return;
            }
            text.append("[not included: ").append(omitted.stream().limit(MAX_OMITTED_PATHS)
                    .map(path -> path.length() > MAX_OMITTED_PATH_LENGTH ? path.substring(0, MAX_OMITTED_PATH_LENGTH) + "..." : path).collect(Collectors.joining(", ")));
            if (omitted.size() > MAX_OMITTED_PATHS) {
                text.append(" and ").append(omitted.size() - MAX_OMITTED_PATHS).append(" more ").append(what);
            }
            text.append("]\n");
        }

        private void tests(SandboxPoliciesDTO policies, SandboxTestStructureDTO structure) {
            Map<String, String> pathsByEntry = new LinkedHashMap<>();
            policies.policies().forEach(policy -> policy.assignedTests().forEach(entry -> pathsByEntry.put(entry, policy.policyPath())));
            section("TESTS", MAX_TESTS_LENGTH);
            text.append("Name a test exactly as it is written here: a test class for all of its test cases, or Class#method for one test case.\n");
            // The list ends at the first line the section cannot take, so that no test case is listed without its class.
            int[] omitted = { 0, 0 };
            structure.testClasses().stream().filter(SandboxTestStructureDTO.TestClassDTO::testClass).forEach(testClass -> listTestClass(testClass, pathsByEntry, omitted));
            if (omitted[0] + omitted[1] > 0) {
                text.append("[not listed: ").append(omitted[0]).append(" more test classes and ").append(omitted[1]).append(" more test cases]\n");
            }
        }

        /**
         * Lists a test class with its policy and its test cases, as far as the section takes them.
         *
         * @param omitted how many test classes and test cases were left out so far; counted on here
         */
        private void listTestClass(SandboxTestStructureDTO.TestClassDTO testClass, Map<String, String> pathsByEntry, int[] omitted) {
            String name = testClass.qualifiedName();
            String policy = testClass.switchedOff() ? "runs without the sandbox; cannot be named" : policyOf(pathsByEntry.get(name));
            omitted[0] += listed(omitted, name + "  [" + policy + "]\n") ? 0 : 1;
            for (String testCase : casesOf(testClass)) {
                omitted[1] += listed(omitted, testCaseLine(testClass, testCase, pathsByEntry)) ? 0 : 1;
            }
        }

        /**
         * @param omitted how many test classes and test cases were left out so far; once one was, every further line is left out as well
         * @return whether the line is listed
         */
        private boolean listed(int[] omitted, String line) {
            return omitted[0] + omitted[1] == 0 && appendIfItFits(line);
        }

        /** @return the test cases of a test class that run with the sandbox: its own and those it inherits; none if the class switches the sandbox off */
        private static List<String> casesOf(SandboxTestStructureDTO.TestClassDTO testClass) {
            List<String> cases = new ArrayList<>();
            if (!testClass.switchedOff()) {
                cases.addAll(testClass.testCases());
                testClass.inheritedCases().stream().filter(inherited -> !cases.contains(inherited)).forEach(cases::add);
            }
            return cases;
        }

        /** @return the line of a test case, with what decides which policy it may use */
        private static String testCaseLine(SandboxTestStructureDTO.TestClassDTO testClass, String testCase, Map<String, String> pathsByEntry) {
            String entry = testClass.qualifiedName() + PolicyAssignments.METHOD_SEPARATOR + testCase;
            StringBuilder line = new StringBuilder("  ").append(entry);
            if (testClass.fixedCases().contains(testCase)) {
                line.append("  [runs without the sandbox; cannot be named]");
            }
            else if (testClass.overloadedCases().contains(testCase) || testClass.inheritedCases().contains(testCase)) {
                line.append("  [uses the policy of its class together with the other test cases marked like this]");
            }
            else if (pathsByEntry.containsKey(entry)) {
                line.append("  [").append(policyOf(pathsByEntry.get(entry))).append(']');
            }
            return line.append('\n').toString();
        }

        private static String policyOf(@Nullable String path) {
            return path == null ? "no policy file: nothing is permitted" : "policy " + path;
        }

        private void policies(SandboxPoliciesDTO policies) {
            section("SECURITY POLICIES", MAX_POLICIES_LENGTH);
            if (policies.policies().isEmpty()) {
                text.append("(none)\n");
            }
            List<String> omitted = new ArrayList<>();
            for (SandboxPoliciesDTO.PolicyDTO policy : policies.policies()) {
                String title = "--- " + policy.policyPath() + (policy.document() == null ? " (cannot be changed by Artemis)" : "") + " ---\n";
                if (!appendIfItFits(title + cut(policy.content() == null ? "(cannot be read)" : policy.content(), MAX_POLICY_LENGTH))) {
                    omitted.add(policy.policyPath());
                }
            }
            notIncluded(omitted, "policies");
        }

        private void build(BuildOutcome build, SandboxTestStructureDTO structure) {
            section("LATEST BUILD OF THE " + build.build().name() + " REPOSITORY", MAX_BUILD_LENGTH);
            if (!build.available()) {
                text.append("No build result exists.\n");
                return;
            }
            List<TestOutcome> failed = build.tests().stream().filter(test -> !test.passed()).toList();
            if (build.buildFailed()) {
                text.append("The build failed before the tests ran, so it tells nothing about blocked accesses.\n");
            }
            else {
                text.append(build.tests().size() - failed.size()).append(" of ").append(build.tests().size()).append(" test cases passed.\n");
            }
            failedTests(failed, structure);
            logTail(build.logTail());
        }

        /** Lists the failed test cases; those with a blocked access come first, so that they are not the ones left out. */
        private void failedTests(List<TestOutcome> failed, SandboxTestStructureDTO structure) {
            List<TestOutcome> ordered = new ArrayList<>(failed.stream().filter(test -> !test.violations().isEmpty()).toList());
            failed.stream().filter(test -> test.violations().isEmpty()).forEach(ordered::add);
            int listed = 0;
            for (TestOutcome test : ordered) {
                if (listed < MAX_FAILED_TESTS && appendIfItFits(failedTest(test, structure))) {
                    listed++;
                }
            }
            if (listed < failed.size()) {
                truncated = true;
                text.append("[not listed: ").append(failed.size() - listed).append(" more failed test cases]\n");
            }
        }

        /**
         * Of a build log only the end is read, where the error stands, and the text says so. That is no part of the exercise the model misses, so it does not
         * count as cut: nearly every log of a failed build is longer.
         */
        private void logTail(@Nullable String log) {
            if (log == null || log.isBlank()) {
                return;
            }
            boolean whole = log.length() <= MAX_LOG_LENGTH;
            text.append(whole ? "End of the build log:\n" : "End of the build log, its last " + MAX_LOG_LENGTH + " characters:\n");
            text.append(whole ? log : log.substring(log.length() - MAX_LOG_LENGTH));
            if (!log.endsWith("\n")) {
                text.append('\n');
            }
        }

        private String failedTest(TestOutcome test, SandboxTestStructureDTO structure) {
            StringBuilder lines = new StringBuilder("FAILED ").append(entryOf(structure, test.testClass(), test.testName()).orElse(test.testName())).append('\n');
            test.violations().forEach(violation -> lines.append("  blocked by Ares: ").append(cut(describe(violation), MAX_MESSAGE_LENGTH)));
            if (test.violations().isEmpty() && test.message() != null) {
                lines.append("  message: ").append(cut(test.message().strip(), MAX_MESSAGE_LENGTH));
            }
            return lines.toString();
        }

        private void statement(@Nullable String statement) {
            section("PROBLEM STATEMENT", MAX_STATEMENT_LENGTH);
            text.append(cut(statement == null || statement.isBlank() ? "(none)" : statement, MAX_STATEMENT_LENGTH));
        }

        /**
         * @param tooLarge the files of the repository that were not read because they are too large; they are named like the files the section cannot take
         */
        private void repository(String title, Map<String, String> files, Set<String> tooLarge) {
            section(title, MAX_REPOSITORY_LENGTH);
            if (files.isEmpty() && tooLarge.isEmpty()) {
                text.append("(no files)\n");
            }
            List<String> omitted = new ArrayList<>();
            for (Map.Entry<String, String> file : files.entrySet()) {
                // The line that names the file counts, so that a repository of many small or empty files is bounded as well.
                if (!appendIfItFits("--- " + file.getKey() + " ---\n" + cut(file.getValue(), MAX_FILE_LENGTH))) {
                    omitted.add(file.getKey());
                }
            }
            if (!tooLarge.isEmpty()) {
                truncated = true;
                tooLarge.stream().sorted().forEach(omitted::add);
            }
            notIncluded(omitted, "files");
        }

        /**
         * @return the data, which ends at its longest length
         */
        private Data data() {
            if (text.length() > MAX_LENGTH) {
                truncated = true;
                text.setLength(MAX_LENGTH - END_OF_DATA.length());
                text.append(END_OF_DATA);
            }
            return new Data(text.toString(), truncated);
        }
    }
}
