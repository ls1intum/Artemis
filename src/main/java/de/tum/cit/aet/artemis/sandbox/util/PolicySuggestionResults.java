package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.BuildOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TestOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.CommandAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.FileAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.NetworkAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.TestPermissionsDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.AccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.AssignmentChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.BuildDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.FindingDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.TestDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.ViolationDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Brings what a policy suggestion read and built into the form the client shows.
 */
public final class PolicySuggestionResults {

    /** The blocked accesses listed for one build; a build with more of them fails as a whole, and the first ones show how. All of them are counted. */
    static final int MAX_VIOLATIONS = 100;

    private PolicySuggestionResults() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param builds    the build results that were read
     * @param structure the test classes of the tests repository, to name the test cases like a policy assigns them
     * @return the build results with the accesses Ares blocked in each
     */
    public static List<BuildDTO> builds(List<BuildOutcome> builds, SandboxTestStructureDTO structure) {
        return builds.stream().map(build -> build(build, structure)).toList();
    }

    private static BuildDTO build(BuildOutcome build, SandboxTestStructureDTO structure) {
        List<ViolationDTO> violations = new ArrayList<>();
        for (TestOutcome test : build.tests()) {
            String name = PolicySuggestionPrompt.entryOf(structure, test.testClass(), test.testName()).orElse(test.testName());
            test.violations().forEach(
                    violation -> violations.add(new ViolationDTO(name, violation.category(), violation.action(), violation.resource(), violation.caller(), violation.api())));
        }
        int failed = (int) build.tests().stream().filter(test -> !test.passed()).count();
        return new BuildDTO(build.build(), build.available(), build.buildFailed(), build.commitHash(), build.completedAt(), build.tests().size(), failed, violations.size(),
                violations.stream().limit(MAX_VIOLATIONS).toList());
    }

    /**
     * @param tests             the accesses each test needs, as the checked answer of the model names them
     * @param policyPathsByTest the policies the test cases of each test use after the change, by the test
     * @return the tests with their accesses, one row for each resource
     */
    public static List<TestDTO> tests(List<TestPermissionsDTO> tests, Map<String, List<String>> policyPathsByTest) {
        return tests.stream().map(test -> new TestDTO(test.test(), policyPathsByTest.getOrDefault(test.test(), List.of()), accesses(test))).toList();
    }

    private static List<AccessDTO> accesses(TestPermissionsDTO test) {
        List<AccessDTO> accesses = new ArrayList<>();
        for (FileAccessDTO file : test.files()) {
            List<String> actions = new ArrayList<>();
            addIf(file.read(), "read", actions);
            addIf(file.overwrite(), "overwrite", actions);
            addIf(file.create(), "create", actions);
            addIf(file.execute(), "execute", actions);
            addIf(file.delete(), "delete", actions);
            accesses.add(new AccessDTO(SecurityViolationCategory.FILE, file.path(), actions, null, file.reason()));
        }
        for (NetworkAccessDTO endpoint : test.network()) {
            List<String> actions = new ArrayList<>();
            addIf(endpoint.open(), "open", actions);
            addIf(endpoint.send(), "send", actions);
            addIf(endpoint.receive(), "receive", actions);
            accesses.add(new AccessDTO(SecurityViolationCategory.NETWORK, endpoint.host() + ":" + endpoint.port(), actions, null, endpoint.reason()));
        }
        test.commands().forEach(command -> accesses.add(new AccessDTO(SecurityViolationCategory.COMMAND, commandLine(command), List.of("execute"), null, command.reason())));
        test.threads()
                .forEach(thread -> accesses.add(new AccessDTO(SecurityViolationCategory.THREAD, thread.threadClass(), List.of("create"), thread.maxThreads(), thread.reason())));
        test.packages()
                .forEach(permission -> accesses.add(new AccessDTO(SecurityViolationCategory.PACKAGE, permission.packageName(), List.of("import"), null, permission.reason())));
        return List.copyOf(accesses);
    }

    /**
     * @param command a command a test runs
     * @return the command and its arguments in one line, with every part that is empty, holds a space or holds a quote in single quotes, so that two
     *         commands which differ only in where the command and its arguments end do not read alike
     */
    private static String commandLine(CommandAccessDTO command) {
        return String.join(" ", Stream.concat(Stream.of(command.command()), command.arguments().stream()).map(PolicySuggestionResults::quotedIfNeeded).toList());
    }

    private static String quotedIfNeeded(String argument) {
        boolean plain = !argument.isEmpty() && argument.chars().noneMatch(Character::isWhitespace) && argument.indexOf('\'') < 0;
        return plain ? argument : "'" + argument.replace("'", "\\'") + "'";
    }

    private static void addIf(boolean permitted, String action, List<String> actions) {
        if (permitted) {
            actions.add(action);
        }
    }

    /**
     * @param findings the blocked accesses the model does not permit, as the checked answer names them
     * @return the findings
     */
    public static List<FindingDTO> findings(List<PolicySuggestionAnswerDTO.AnswerFindingDTO> findings) {
        return findings.stream().map(finding -> new FindingDTO(finding.test(), finding.access(), finding.verdict(), finding.explanation())).toList();
    }

    /**
     * @param built what was built from the answer
     * @return the tests the change assigns to another policy
     */
    public static List<AssignmentChangeDTO> assignmentChanges(PolicySuggestionChanges.Built built) {
        return built.assignmentChanges().stream().map(change -> new AssignmentChangeDTO(change.entry(), change.policyPath(), change.assigned())).toList();
    }
}
