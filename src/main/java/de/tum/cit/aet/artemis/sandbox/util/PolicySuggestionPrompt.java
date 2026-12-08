package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.BuildOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TestOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolation;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Writes what the language model is given to suggest the resource accesses of the tests: the tests it may name with the policy each of them uses, the
 * policies, the build results with the accesses Ares blocked, the problem statement and the three repositories. Everything is cut to a fixed size, the most
 * useful first, so that the request has a known upper bound whatever the repositories hold; what is cut or left out is marked in the text and reported.
 */
public final class PolicySuggestionPrompt {

    static final int MAX_STATEMENT_LENGTH = 12_000;

    /** The longest text of the files of one repository. */
    static final int MAX_REPOSITORY_LENGTH = 40_000;

    static final int MAX_FILE_LENGTH = 16_000;

    static final int MAX_POLICY_LENGTH = 6_000;

    /** The failed test cases listed for one build; a build that fails as a whole fails every test case the same way. */
    static final int MAX_FAILED_TESTS = 40;

    static final int MAX_MESSAGE_LENGTH = 800;

    static final int MAX_LOG_LENGTH = 3_000;

    /** The paths listed of the files that are left out. */
    private static final int MAX_OMITTED_PATHS = 30;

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
        writer.section("PROBLEM STATEMENT");
        writer.text(input.problemStatement() == null || input.problemStatement().isBlank() ? "(none)" : input.problemStatement(), MAX_STATEMENT_LENGTH);
        writer.repository("TESTS REPOSITORY", input.testFiles());
        writer.repository("SOLUTION REPOSITORY", input.solutionFiles());
        writer.repository("TEMPLATE REPOSITORY", input.templateFiles());
        return new Data(writer.text.toString(), writer.truncated);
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
            int nested = testClass.indexOf('$');
            String topLevel = nested < 0 ? testClass : testClass.substring(0, nested);
            return structure.testClasses().stream().filter(candidate -> candidate.testClass() && candidate.qualifiedName().equals(topLevel)).findFirst()
                    .map(found -> hasTestCase(found, method) ? topLevel + PolicyAssignments.METHOD_SEPARATOR + method : topLevel);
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
     * @return e.g. {@code FILE read /tmp/in.txt (by de.example.Client.load via java.nio.file.Files.readString(java.nio.file.Path))}
     */
    public static String describe(SecurityViolation violation) {
        StringBuilder line = new StringBuilder(violation.category().name()).append(' ').append(violation.action());
        if (violation.resource() != null) {
            line.append(' ').append(violation.resource());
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

    /** Collects the text and whether something was cut. */
    private static final class Writer {

        private final StringBuilder text = new StringBuilder();

        private boolean truncated;

        private void section(String title) {
            text.append("\n===== ").append(title).append(" =====\n");
        }

        /** Appends a text of the exercise, cut to a length. */
        private void text(String content, int maxLength) {
            if (content.length() > maxLength) {
                truncated = true;
                text.append(content, 0, maxLength).append("\n[cut: ").append(content.length() - maxLength).append(" more characters]\n");
            }
            else {
                text.append(content);
                if (!content.endsWith("\n")) {
                    text.append('\n');
                }
            }
        }

        private void tests(SandboxPoliciesDTO policies, SandboxTestStructureDTO structure) {
            Map<String, String> pathsByEntry = new LinkedHashMap<>();
            policies.policies().forEach(policy -> policy.assignedTests().forEach(entry -> pathsByEntry.put(entry, policy.policyPath())));
            section("TESTS");
            text.append("Name a test exactly as it is written here: a test class for all of its test cases, or Class#method for one test case.\n");
            for (SandboxTestStructureDTO.TestClassDTO testClass : structure.testClasses()) {
                if (!testClass.testClass()) {
                    continue;
                }
                String name = testClass.qualifiedName();
                if (testClass.switchedOff()) {
                    text.append(name).append("  [runs without the sandbox; cannot be named]\n");
                    continue;
                }
                text.append(name).append("  [").append(policyOf(pathsByEntry.get(name))).append("]\n");
                List<String> cases = new ArrayList<>(testClass.testCases());
                testClass.inheritedCases().stream().filter(inherited -> !cases.contains(inherited)).forEach(cases::add);
                for (String testCase : cases) {
                    String entry = name + PolicyAssignments.METHOD_SEPARATOR + testCase;
                    text.append("  ").append(entry);
                    if (testClass.fixedCases().contains(testCase)) {
                        text.append("  [runs without the sandbox; cannot be named]");
                    }
                    else if (testClass.overloadedCases().contains(testCase) || testClass.inheritedCases().contains(testCase)) {
                        text.append("  [uses the policy of its class together with the other test cases marked like this]");
                    }
                    else if (pathsByEntry.containsKey(entry)) {
                        text.append("  [").append(policyOf(pathsByEntry.get(entry))).append(']');
                    }
                    text.append('\n');
                }
            }
        }

        private static String policyOf(@Nullable String path) {
            return path == null ? "no policy file: nothing is permitted" : "policy " + path;
        }

        private void policies(SandboxPoliciesDTO policies) {
            section("SECURITY POLICIES");
            if (policies.policies().isEmpty()) {
                text.append("(none)\n");
            }
            for (SandboxPoliciesDTO.PolicyDTO policy : policies.policies()) {
                text.append("--- ").append(policy.policyPath()).append(policy.document() == null ? " (cannot be changed by Artemis)" : "").append(" ---\n");
                text(policy.content() == null ? "(cannot be read)" : policy.content(), MAX_POLICY_LENGTH);
            }
        }

        private void build(BuildOutcome build, SandboxTestStructureDTO structure) {
            section("LATEST BUILD OF THE " + build.build().name() + " REPOSITORY");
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
            if (failed.size() > MAX_FAILED_TESTS) {
                truncated = true;
            }
            // The test cases with a blocked access come first, so that they are not the ones left out.
            List<TestOutcome> ordered = new ArrayList<>(failed.stream().filter(test -> !test.violations().isEmpty()).toList());
            failed.stream().filter(test -> test.violations().isEmpty()).forEach(ordered::add);
            for (TestOutcome test : ordered.stream().limit(MAX_FAILED_TESTS).toList()) {
                text.append("FAILED ").append(entryOf(structure, test.testClass(), test.testName()).orElse(test.testName())).append('\n');
                test.violations().forEach(violation -> text.append("  blocked by Ares: ").append(describe(violation)).append('\n'));
                if (test.violations().isEmpty() && test.message() != null) {
                    text.append("  message: ");
                    text(test.message().strip(), MAX_MESSAGE_LENGTH);
                }
            }
            if (failed.size() > MAX_FAILED_TESTS) {
                text.append("[not listed: ").append(failed.size() - MAX_FAILED_TESTS).append(" more failed test cases]\n");
            }
            if (build.logTail() != null && !build.logTail().isBlank()) {
                text.append("End of the build log:\n");
                String log = build.logTail();
                text(log.length() > MAX_LOG_LENGTH ? log.substring(log.length() - MAX_LOG_LENGTH) : log, MAX_LOG_LENGTH);
            }
        }

        private void repository(String title, Map<String, String> files) {
            section(title);
            if (files.isEmpty()) {
                text.append("(no files)\n");
            }
            int remaining = MAX_REPOSITORY_LENGTH;
            List<String> omitted = new ArrayList<>();
            for (Map.Entry<String, String> file : files.entrySet()) {
                int length = Math.min(file.getValue().length(), MAX_FILE_LENGTH);
                if (length > remaining) {
                    omitted.add(file.getKey());
                    continue;
                }
                remaining -= length;
                text.append("--- ").append(file.getKey()).append(" ---\n");
                text(file.getValue(), MAX_FILE_LENGTH);
            }
            if (!omitted.isEmpty()) {
                truncated = true;
                text.append("[not included: ").append(String.join(", ", omitted.stream().limit(MAX_OMITTED_PATHS).toList()));
                if (omitted.size() > MAX_OMITTED_PATHS) {
                    text.append(" and ").append(omitted.size() - MAX_OMITTED_PATHS).append(" more files");
                }
                text.append("]\n");
            }
        }
    }
}
