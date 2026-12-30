package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.sandbox.domain.FindingVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.BuildOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TestOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolation;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.AnswerFindingDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.CommandAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.FileAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.NetworkAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.PackageAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.TestPermissionsDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.ThreadAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.AccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.AssignmentChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.BuildDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.FindingDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.TestDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySuggestionDTO.ViolationDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO.TestClassDTO;

/**
 * Tests that {@link PolicySuggestionResults} shows what a policy suggestion read and what the model named, one row for each resource.
 */
class PolicySuggestionResultsTest {

    private static final String SORTING_TEST = "de.example.SortingTest";

    private static final SandboxTestStructureDTO STRUCTURE = new SandboxTestStructureDTO(
            List.of(new TestClassDTO(SORTING_TEST, List.of("sorts"), true, false, List.of(), List.of(), List.of())));

    @Test
    void showsEachResourceATestNeedsWithWhatIsPermittedForIt() {
        TestPermissionsDTO test = new TestPermissionsDTO(SORTING_TEST,
                List.of(new FileAccessDTO("data", true, true, true, true, true, "all of it"), new FileAccessDTO("in.txt", true, false, false, false, false, null)),
                List.of(new NetworkAccessDTO("localhost", 8080, true, true, true, "the client"), new NetworkAccessDTO("::1", 80, false, false, true, null)),
                List.of(new CommandAccessDTO("python3", List.of("check.py", "--fast"), "the checker"), new CommandAccessDTO("ls", List.of(), null),
                        new CommandAccessDTO("echo", List.of("hello world"), null), new CommandAccessDTO("echo", List.of("hello", "world"), null),
                        new CommandAccessDTO("echo hello", List.of(), null)),
                List.of(new ThreadAccessDTO("java.lang.Thread", 3, "the workers")), List.of(new PackageAccessDTO("java.io", "the streams")));

        List<TestDTO> tests = PolicySuggestionResults.tests(List.of(test, new TestPermissionsDTO("de.example.Other", List.of(), List.of(), List.of(), List.of(), List.of())),
                Map.of(SORTING_TEST, List.of("SecurityPolicy.yaml")));

        assertThat(tests).hasSize(2);
        assertThat(tests.getFirst().test()).isEqualTo(SORTING_TEST);
        assertThat(tests.getFirst().policyPaths()).containsExactly("SecurityPolicy.yaml");
        assertThat(tests.getFirst().accesses()).containsExactly(
                new AccessDTO(SecurityViolationCategory.FILE, "data", List.of("read", "overwrite", "create", "execute", "delete"), null, "all of it"),
                new AccessDTO(SecurityViolationCategory.FILE, "in.txt", List.of("read"), null, null),
                new AccessDTO(SecurityViolationCategory.NETWORK, "localhost:8080", List.of("open", "send", "receive"), null, "the client"),
                new AccessDTO(SecurityViolationCategory.NETWORK, "::1:80", List.of("receive"), null, null),
                new AccessDTO(SecurityViolationCategory.COMMAND, "python3 check.py --fast", List.of("execute"), null, "the checker"),
                new AccessDTO(SecurityViolationCategory.COMMAND, "ls", List.of("execute"), null, null),
                // Two commands that differ only in where their arguments end read differently, so each of them is shown and told apart.
                new AccessDTO(SecurityViolationCategory.COMMAND, "echo 'hello world'", List.of("execute"), null, null),
                new AccessDTO(SecurityViolationCategory.COMMAND, "echo hello world", List.of("execute"), null, null),
                // The name of a command may hold a space as well, which the same quotes tell from an argument.
                new AccessDTO(SecurityViolationCategory.COMMAND, "'echo hello'", List.of("execute"), null, null),
                new AccessDTO(SecurityViolationCategory.THREAD, "java.lang.Thread", List.of("create"), 3, "the workers"),
                new AccessDTO(SecurityViolationCategory.PACKAGE, "java.io", List.of("import"), null, "the streams"));
        assertThat(tests.getLast().policyPaths()).isEmpty();
        assertThat(tests.getLast().accesses()).isEmpty();
    }

    @Test
    void showsTheBuildsWithTheBlockedAccessesOfTheirTestCases() {
        SecurityViolation read = new SecurityViolation(SecurityViolationCategory.FILE, "read", "in.txt", "de.example.Client.load", "java.io.FileReader.<init>(java.io.File)");
        SecurityViolation reflection = new SecurityViolation(SecurityViolationCategory.OTHER, "use reflection", null, null, null);
        ZonedDateTime completedAt = ZonedDateTime.now();
        BuildOutcome solution = new BuildOutcome(PolicySuggestionBuild.SOLUTION, "a".repeat(40), completedAt, true, false,
                List.of(new TestOutcome(SORTING_TEST, "sorts()", false, "…", List.of(read, reflection)), new TestOutcome(null, "dynamic[1]", false, "…", List.of(reflection)),
                        new TestOutcome(SORTING_TEST, "passes()", true, null, List.of())),
                null);

        List<BuildDTO> builds = PolicySuggestionResults.builds(List.of(BuildOutcome.none(PolicySuggestionBuild.TEMPLATE), solution), STRUCTURE);

        assertThat(builds.getFirst()).isEqualTo(new BuildDTO(PolicySuggestionBuild.TEMPLATE, false, false, null, null, 0, 0, 0, List.of()));
        assertThat(builds.getLast()).isEqualTo(new BuildDTO(PolicySuggestionBuild.SOLUTION, true, false, "a".repeat(40), completedAt, 3, 2, 3,
                List.of(new ViolationDTO(SORTING_TEST + "#sorts", SecurityViolationCategory.FILE, "read", "in.txt", "de.example.Client.load",
                        "java.io.FileReader.<init>(java.io.File)"), new ViolationDTO(SORTING_TEST + "#sorts", SecurityViolationCategory.OTHER, "use reflection", null, null, null),
                        new ViolationDTO("dynamic[1]", SecurityViolationCategory.OTHER, "use reflection", null, null, null))));
    }

    @Test
    void showsABuildThatFailedBeforeTheTestsAsFailed() {
        ZonedDateTime completedAt = ZonedDateTime.now();
        BuildOutcome failed = new BuildOutcome(PolicySuggestionBuild.SOLUTION, "b".repeat(40), completedAt, true, true, List.of(), "error: cannot find symbol");

        List<BuildDTO> builds = PolicySuggestionResults.builds(List.of(failed), STRUCTURE);

        assertThat(builds).containsExactly(new BuildDTO(PolicySuggestionBuild.SOLUTION, true, true, "b".repeat(40), completedAt, 0, 0, 0, List.of()));
    }

    @Test
    void showsOnlySoManyBlockedAccessesOfABuildThatFailsAsAWhole() {
        List<TestOutcome> tests = IntStream.range(0, PolicySuggestionResults.MAX_VIOLATIONS + 20).mapToObj(index -> new TestOutcome(SORTING_TEST, "fails" + index + "()", false,
                "…", List.of(new SecurityViolation(SecurityViolationCategory.FILE, "read", "in" + index + ".txt", null, null)))).toList();

        List<BuildDTO> builds = PolicySuggestionResults.builds(List.of(new BuildOutcome(PolicySuggestionBuild.SOLUTION, null, null, true, false, tests, null)), STRUCTURE);

        assertThat(builds.getFirst().violations()).hasSize(PolicySuggestionResults.MAX_VIOLATIONS);
        // The accesses that are not listed are still counted.
        assertThat(builds.getFirst().blockedAccesses()).isEqualTo(PolicySuggestionResults.MAX_VIOLATIONS + 20);
        assertThat(builds.getFirst().failedTestCases()).isEqualTo(PolicySuggestionResults.MAX_VIOLATIONS + 20);
    }

    @Test
    void showsTheFindingsAndTheTestsThatMoveToAnotherPolicy() {
        PolicySuggestionChanges.Built built = new PolicySuggestionChanges.Built(null, Map.of(),
                List.of(new PolicySuggestionChanges.AssignmentChange(SORTING_TEST, "SecurityPolicy.yaml", false),
                        new PolicySuggestionChanges.AssignmentChange(SORTING_TEST, "SecurityPolicy2.yaml", true)),
                List.of());

        assertThat(PolicySuggestionResults.findings(List.of(new AnswerFindingDTO(SORTING_TEST, "use reflection", FindingVerdict.CANNOT_BE_ALLOWED, "Change the helper."))))
                .containsExactly(new FindingDTO(SORTING_TEST, "use reflection", FindingVerdict.CANNOT_BE_ALLOWED, "Change the helper."));
        assertThat(PolicySuggestionResults.assignmentChanges(built)).containsExactly(new AssignmentChangeDTO(SORTING_TEST, "SecurityPolicy.yaml", false),
                new AssignmentChangeDTO(SORTING_TEST, "SecurityPolicy2.yaml", true));
    }
}
