package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.BuildOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TestOutcome;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionInput.TooLargeFiles;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolation;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO.TestClassDTO;

/**
 * Tests that {@link PolicySuggestionPrompt} writes everything the language model needs with a fixed upper bound, and names the test cases of a build like a
 * policy assigns them.
 */
class PolicySuggestionPromptTest {

    private static final String SORTING_TEST = "de.example.SortingTest";

    private static final TooLargeFiles NO_TOO_LARGE_FILES = new TooLargeFiles(Set.of(), Set.of(), Set.of());

    private static final SandboxTestStructureDTO STRUCTURE = new SandboxTestStructureDTO(List.of(
            new TestClassDTO(SORTING_TEST, List.of("sorts", "sortsDates", "sortsWithoutSandbox"), true, false, List.of("sortsWithoutSandbox"), List.of("sortsDates"), List.of()),
            new TestClassDTO("de.example.MoreSortingTest", List.of("reverses"), true, false, List.of(), List.of(), List.of("sorts")),
            new TestClassDTO("de.example.SwitchedOffTest", List.of("runs"), true, true, List.of(), List.of(), List.of()),
            new TestClassDTO("de.example.TestHelper", List.of(), false, false, List.of(), List.of(), List.of())));

    private static final SecurityViolation BLOCKED_READ = new SecurityViolation(SecurityViolationCategory.FILE, "read", "/tmp/in.txt", "de.example.Client.load",
            "java.nio.file.Files.readString(java.nio.file.Path)");

    private static SandboxPoliciesDTO policies(SandboxPoliciesDTO.PolicyDTO... policies) {
        return new SandboxPoliciesDTO("0".repeat(40), new SandboxPoliciesDTO.CommitDTO("0".repeat(40), "Ada", ZonedDateTime.now()), "2.2.1", false, List.of(policies), null);
    }

    private static SandboxPoliciesDTO.PolicyDTO policy(String path, String content, String... assignedTests) {
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO(path, "JAVA", null, null, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        return new SandboxPoliciesDTO.PolicyDTO(path, content, document, null, null, List.of(assignedTests));
    }

    private static PolicySuggestionInput input(String statement, Map<String, String> testFiles, BuildOutcome... builds) {
        return new PolicySuggestionInput(statement, Map.of(), Map.of("src/de/example/Client.java", "class Client {\n}"), testFiles, NO_TOO_LARGE_FILES, List.of(builds));
    }

    private static BuildOutcome build(PolicySuggestionBuild build, TestOutcome... tests) {
        return new BuildOutcome(build, "a".repeat(40), ZonedDateTime.now(), true, false, List.of(tests), null);
    }

    @Test
    void writesTheTestsWithThePolicyEachOfThemUses() {
        SandboxPoliciesDTO policies = policies(policy("SecurityPolicy.yaml", "policy: one\n", SORTING_TEST + "#sorts", "de.example.MoreSortingTest"));

        String text = PolicySuggestionPrompt.data(input("Sort.", Map.of()), policies, STRUCTURE).text();

        assertThat(text).contains("""
                ===== TESTS =====
                Name a test exactly as it is written here: a test class for all of its test cases, or Class#method for one test case.
                de.example.SortingTest  [no policy file: nothing is permitted]
                  de.example.SortingTest#sorts  [policy SecurityPolicy.yaml]
                  de.example.SortingTest#sortsDates  [uses the policy of its class together with the other test cases marked like this]
                  de.example.SortingTest#sortsWithoutSandbox  [runs without the sandbox; cannot be named]
                de.example.MoreSortingTest  [policy SecurityPolicy.yaml]
                  de.example.MoreSortingTest#reverses
                  de.example.MoreSortingTest#sorts  [uses the policy of its class together with the other test cases marked like this]
                de.example.SwitchedOffTest  [runs without the sandbox; cannot be named]
                """).doesNotContain("TestHelper");
        assertThat(text).contains("===== SECURITY POLICIES =====\n--- SecurityPolicy.yaml ---\npolicy: one\n");
    }

    @Test
    void marksAPolicyArtemisCannotChangeOrRead() {
        SandboxPoliciesDTO policies = policies(new SandboxPoliciesDTO.PolicyDTO("Stress.yaml", "behaviour: 1\n", null, PolicyReadOnlyReason.UNSUPPORTED_CONTENT, null, List.of()),
                new SandboxPoliciesDTO.PolicyDTO("Missing.yaml", null, null, PolicyReadOnlyReason.MISSING, null, List.of()));

        String text = PolicySuggestionPrompt.data(input(null, Map.of()), policies, STRUCTURE).text();

        assertThat(text).contains("--- Stress.yaml (cannot be changed by Artemis) ---\nbehaviour: 1\n", "--- Missing.yaml (cannot be changed by Artemis) ---\n(cannot be read)\n",
                "===== PROBLEM STATEMENT =====\n(none)\n");
        assertThat(PolicySuggestionPrompt.data(input(" ", Map.of()), policies(), STRUCTURE).text()).contains("===== SECURITY POLICIES =====\n(none)\n",
                "===== TEMPLATE REPOSITORY =====\n(no files)\n");
    }

    @Test
    void writesTheBuildsWithTheBlockedAccessesFirst() {
        BuildOutcome solution = build(PolicySuggestionBuild.SOLUTION, new TestOutcome(SORTING_TEST, "sortsDates(int)[2]", false, "expected: <1> but was: <2>\n\tat X", List.of()),
                new TestOutcome(SORTING_TEST, "sorts()", false, "java.lang.SecurityException: ...", List.of(BLOCKED_READ)),
                new TestOutcome(SORTING_TEST, "reverses()", true, null, List.of()), new TestOutcome(null, "unknownToTheRepository()", false, null, List.of()));
        BuildOutcome failedBuild = new BuildOutcome(PolicySuggestionBuild.TEMPLATE, null, ZonedDateTime.now(), true, true, List.of(),
                "x".repeat(5_000) + "\nerror: cannot find symbol");

        String text = PolicySuggestionPrompt.data(input("Sort.", Map.of(), BuildOutcome.none(PolicySuggestionBuild.TEMPLATE), solution, failedBuild), policies(), STRUCTURE).text();

        assertThat(text).contains("===== LATEST BUILD OF THE TEMPLATE REPOSITORY =====\nNo build result exists.\n");
        assertThat(text).contains("""
                ===== LATEST BUILD OF THE SOLUTION REPOSITORY =====
                1 of 4 test cases passed.
                FAILED de.example.SortingTest#sorts
                  blocked by Ares: FILE read /tmp/in.txt (by de.example.Client.load via java.nio.file.Files.readString(java.nio.file.Path))
                FAILED de.example.SortingTest#sortsDates
                  message: expected: <1> but was: <2>
                \tat X
                FAILED unknownToTheRepository()
                """);
        // A failed build is named as such instead of as a build without test cases. Of a long build log, the end is kept, where the error stands.
        assertThat(text).contains("The build failed before the tests ran, so it tells nothing about blocked accesses.\nEnd of the build log, its last 3000 characters:\nxxx")
                .contains("error: cannot find symbol\n");
        assertThat(text).doesNotContain("0 of 0 test cases passed.");
        assertThat(text).doesNotContain("x".repeat(PolicySuggestionPrompt.MAX_LOG_LENGTH));
    }

    @Test
    void describesABlockedAccessWithWhatAresNames() {
        assertThat(PolicySuggestionPrompt.describe(BLOCKED_READ))
                .isEqualTo("FILE read /tmp/in.txt (by de.example.Client.load via java.nio.file.Files.readString(java.nio.file.Path))");
        assertThat(PolicySuggestionPrompt.describe(new SecurityViolation(SecurityViolationCategory.OTHER, "use reflection", null, "de.example.Client.run", null)))
                .isEqualTo("OTHER use reflection (by de.example.Client.run)");
        assertThat(PolicySuggestionPrompt.describe(new SecurityViolation(SecurityViolationCategory.PACKAGE, "import", "java.io", null, null))).isEqualTo("PACKAGE import java.io");
        assertThat(PolicySuggestionPrompt
                .describe(new SecurityViolation(SecurityViolationCategory.FILE, "access the file system", null, "de.example.Client.load", "java.nio.file.Files.readString")))
                .isEqualTo("FILE access the file system, found in the compiled code before the test ran (by de.example.Client.load via java.nio.file.Files.readString)");
    }

    @Test
    void namesATestCaseOfABuildLikeAPolicyAssignsIt() {
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, SORTING_TEST, "sorts()")).contains(SORTING_TEST + "#sorts");
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, SORTING_TEST, " sortsDates (int)[2]")).contains(SORTING_TEST + "#sortsDates");
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, "de.example.MoreSortingTest", "sorts()")).contains("de.example.MoreSortingTest#sorts");
        // A test case of a nested class or one that the sources do not show, e.g. a dynamic test, belongs to its top-level class.
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, SORTING_TEST + "$Nested", "checks()")).contains(SORTING_TEST);
        // Also one whose name a test case of the top-level class has, which is another test case.
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, SORTING_TEST + "$Nested", "sorts()")).contains(SORTING_TEST);
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, "de.example.TestHelper", "sorts()")).isEmpty();
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, "de.example.Unknown", "sorts()")).isEmpty();
        // Without a class, only a test case that one test class has can be named.
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, null, "reverses()")).contains("de.example.MoreSortingTest#reverses");
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, null, "sorts")).isEmpty();
        assertThat(PolicySuggestionPrompt.entryOf(STRUCTURE, null, "unknown()")).isEmpty();
    }

    @Test
    void namesATestCaseOfATopLevelClassWhoseNameContainsADollarSign() {
        SandboxTestStructureDTO structure = new SandboxTestStructureDTO(
                List.of(new TestClassDTO("de.example.Sorting", List.of("sorts"), true, false, List.of(), List.of(), List.of()),
                        new TestClassDTO("de.example.Sorting$Test", List.of("sorts"), true, false, List.of(), List.of(), List.of())));

        assertThat(PolicySuggestionPrompt.entryOf(structure, "de.example.Sorting$Test", "sorts()")).contains("de.example.Sorting$Test#sorts");
        // A class nested in it belongs to it, not to the class whose name is a shorter part of the name.
        assertThat(PolicySuggestionPrompt.entryOf(structure, "de.example.Sorting$Test$Nested", "sorts()")).contains("de.example.Sorting$Test");
        assertThat(PolicySuggestionPrompt.entryOf(structure, "de.example.Sorting$Nested", "sorts()")).contains("de.example.Sorting");
        assertThat(PolicySuggestionPrompt.entryOf(structure, "de.example.Other$Test", "sorts()")).isEmpty();
    }

    @Test
    void cutsEveryPartToItsUpperBoundAndSaysSo() {
        Map<String, String> testFiles = new LinkedHashMap<>();
        testFiles.put("build.gradle", "g".repeat(PolicySuggestionPrompt.MAX_FILE_LENGTH + 100));
        IntStream.range(0, 40).forEach(index -> testFiles.put("test/T" + index + ".java", "t".repeat(1_000)));
        TestOutcome[] failed = IntStream.range(0, PolicySuggestionPrompt.MAX_FAILED_TESTS + 5)
                .mapToObj(index -> new TestOutcome(null, "fails" + index + "()", false, "m".repeat(PolicySuggestionPrompt.MAX_MESSAGE_LENGTH + 50), List.of()))
                .toArray(TestOutcome[]::new);
        SandboxPoliciesDTO policies = policies(policy("SecurityPolicy.yaml", "p".repeat(PolicySuggestionPrompt.MAX_POLICY_LENGTH + 10)));
        PolicySuggestionInput input = input("s".repeat(PolicySuggestionPrompt.MAX_STATEMENT_LENGTH + 7), testFiles, build(PolicySuggestionBuild.SOLUTION, failed));

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input, policies, STRUCTURE);

        assertThat(data.truncated()).isTrue();
        assertThat(data.text()).contains("[cut: 7 more characters]", "[cut: 10 more characters]", "[cut: 100 more characters]", "[cut: 50 more characters]",
                "[not listed: 5 more failed test cases]");
        // The build file takes its share of the repository first, the sources follow while they fit with the line that names them, and the rest is named.
        assertThat(data.text()).contains("--- test/T22.java ---").doesNotContain("--- test/T23.java ---")
                .contains("[not included: test/T23.java, test/T24.java, test/T25.java, test/T26.java, test/T27.java");
        assertThat(data.text()).doesNotContain("s".repeat(PolicySuggestionPrompt.MAX_STATEMENT_LENGTH + 1))
                .doesNotContain("m".repeat(PolicySuggestionPrompt.MAX_MESSAGE_LENGTH + 1));
        assertThat(data.text().length()).isLessThan(PolicySuggestionPrompt.MAX_LENGTH);
    }

    @Test
    void listsTheTestsOnlyAsFarAsTheirPartReaches() {
        // 20 test classes of 100 test cases each: a class takes 2,256 characters, so 13 classes fit and 28 test cases of the next one.
        List<String> cases = IntStream.range(100, 200).mapToObj(index -> "t" + index).toList();
        SandboxTestStructureDTO structure = new SandboxTestStructureDTO(
                IntStream.range(10, 30).mapToObj(index -> new TestClassDTO("de.example.K" + index, cases, true, false, List.of(), List.of(), List.of())).toList());

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input("Sort.", Map.of()), policies(), structure);

        assertThat(data.truncated()).isTrue();
        String tests = section(data.text(), "TESTS");
        assertThat(tests).contains("de.example.K22#t199\n", "de.example.K23  [no policy file: nothing is permitted]\n", "de.example.K23#t127\n")
                .doesNotContain("de.example.K23#t128", "de.example.K24").endsWith("[not listed: 6 more test classes and 672 more test cases]\n");
        assertThat(tests.length()).isLessThan(PolicySuggestionPrompt.MAX_TESTS_LENGTH + 200);
    }

    @Test
    void leavesOutThePoliciesThatDoNotFitIntoTheirPartAndNamesThem() {
        SandboxPoliciesDTO.PolicyDTO[] many = IntStream.range(0, 12)
                .mapToObj(index -> policy("policies/P" + index + ".yaml", (index == 11 ? "small: " : "p".repeat(PolicySuggestionPrompt.MAX_POLICY_LENGTH - 500)) + index + "\n"))
                .toArray(SandboxPoliciesDTO.PolicyDTO[]::new);

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input("Sort.", Map.of()), policies(many), STRUCTURE);

        assertThat(data.truncated()).isTrue();
        String policies = section(data.text(), "SECURITY POLICIES");
        // Four policies of this size fit. A small one after them still does.
        assertThat(policies).contains("--- policies/P3.yaml ---", "--- policies/P11.yaml ---\nsmall: 11\n").doesNotContain("--- policies/P4.yaml ---")
                .endsWith("[not included: policies/P4.yaml, policies/P5.yaml, policies/P6.yaml, policies/P7.yaml, policies/P8.yaml, policies/P9.yaml, policies/P10.yaml]\n");
        assertThat(policies.length()).isLessThan(PolicySuggestionPrompt.MAX_POLICIES_LENGTH + 200);
    }

    @Test
    void boundsWhatOneBuildTakesWhateverItsTestCasesReport() {
        SecurityViolation longAccess = new SecurityViolation(SecurityViolationCategory.FILE, "read", "/tmp/" + "r".repeat(5_000), null, null);
        // Each test case was blocked 70 times, so that 40 of them do not fit into the part of the build.
        TestOutcome[] failed = IntStream.range(0, PolicySuggestionPrompt.MAX_FAILED_TESTS)
                .mapToObj(index -> new TestOutcome(SORTING_TEST, "sorts()", false, "java.lang.SecurityException", Collections.nCopies(70, BLOCKED_READ)))
                .toArray(TestOutcome[]::new);
        BuildOutcome solution = build(PolicySuggestionBuild.SOLUTION, failed);
        BuildOutcome template = build(PolicySuggestionBuild.TEMPLATE, new TestOutcome(SORTING_TEST, "sorts()", false, null, List.of(longAccess)));

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input("Sort.", Map.of(), template, solution), policies(), STRUCTURE);

        assertThat(data.truncated()).isTrue();
        // A long description of a blocked access is cut instead of left out with its test case.
        assertThat(section(data.text(), "LATEST BUILD OF THE TEMPLATE REPOSITORY")).contains("FAILED de.example.SortingTest#sorts\n  blocked by Ares: FILE read /tmp/rrr")
                .contains("[cut: 4215 more characters]").doesNotContain("r".repeat(PolicySuggestionPrompt.MAX_MESSAGE_LENGTH));
        String solutionBuild = section(data.text(), "LATEST BUILD OF THE SOLUTION REPOSITORY");
        assertThat(solutionBuild).containsPattern("\\[not listed: \\d+ more failed test cases]\n$");
        assertThat(solutionBuild.length()).isLessThan(PolicySuggestionPrompt.MAX_BUILD_LENGTH + 200);
    }

    @Test
    void boundsARepositoryOfManyEmptyFilesAndShortensALongPathItLeavesOut() {
        Map<String, String> testFiles = new LinkedHashMap<>();
        IntStream.range(0, 5_000).forEach(index -> testFiles.put("test/Empty" + index + ".java", ""));
        testFiles.put("test/" + "d".repeat(300) + "/Deep.java", "class Deep {}");

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input("Sort.", testFiles), policies(), STRUCTURE);

        assertThat(data.truncated()).isTrue();
        String repository = section(data.text(), "TESTS REPOSITORY");
        assertThat(repository).contains("--- test/Empty0.java ---\n").containsPattern("\\[not included: test/Empty\\d+\\.java, ").contains(" more files]\n")
                .doesNotContain("d".repeat(201));
        assertThat(repository.length()).isLessThan(PolicySuggestionPrompt.MAX_REPOSITORY_LENGTH + 2_000);
    }

    @Test
    void endsTheDataAtItsLongestLengthIfEveryPartIsFull() {
        Map<String, String> files = new LinkedHashMap<>();
        IntStream.range(0, 60).forEach(index -> files.put("src/F" + index + ".java", "f".repeat(1_000)));
        TestOutcome[] failed = IntStream.range(0, 60)
                .mapToObj(index -> new TestOutcome(null, "fails" + index + "()", false, "m".repeat(PolicySuggestionPrompt.MAX_MESSAGE_LENGTH), List.of()))
                .toArray(TestOutcome[]::new);
        SandboxPoliciesDTO.PolicyDTO[] many = IntStream.range(0, 8).mapToObj(index -> policy("P" + index + ".yaml", "p".repeat(PolicySuggestionPrompt.MAX_POLICY_LENGTH)))
                .toArray(SandboxPoliciesDTO.PolicyDTO[]::new);
        List<String> cases = IntStream.range(100, 400).mapToObj(index -> "t" + index).toList();
        SandboxTestStructureDTO structure = new SandboxTestStructureDTO(
                IntStream.range(10, 30).mapToObj(index -> new TestClassDTO("de.example.K" + index, cases, true, false, List.of(), List.of(), List.of())).toList());
        PolicySuggestionInput input = new PolicySuggestionInput("s".repeat(PolicySuggestionPrompt.MAX_STATEMENT_LENGTH), files, files, files, NO_TOO_LARGE_FILES,
                List.of(build(PolicySuggestionBuild.TEMPLATE, failed), build(PolicySuggestionBuild.SOLUTION, failed)));

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input, policies(many), structure);

        assertThat(data.truncated()).isTrue();
        // The end of the data is lost, where the template and the solution repository stand, and not the tests, the policies, the builds or the tests repository.
        assertThat(data.text()).endsWith("f\n[cut: the data ends here, because it has reached its longest length]\n")
                .contains("===== TESTS REPOSITORY =====", "===== SOLUTION REPOSITORY =====").doesNotContain("===== TEMPLATE REPOSITORY =====");
        assertThat(section(data.text(), "TESTS REPOSITORY")).endsWith("src/F58.java, src/F59.java]\n");
        assertThat(data.text()).hasSize(PolicySuggestionPrompt.MAX_LENGTH);
    }

    /**
     * @return the part of the data under a title, up to the next title
     */
    private static String section(String text, String title) {
        String start = "\n===== " + title + " =====\n";
        int from = text.indexOf(start) + start.length();
        int next = text.indexOf("\n===== ", from);
        return next < 0 ? text.substring(from) : text.substring(from, next);
    }

    @Test
    void namesOnlySomeOfManyFilesThatAreLeftOut() {
        Map<String, String> testFiles = new LinkedHashMap<>();
        IntStream.range(0, 80).forEach(index -> testFiles.put("test/T" + index + ".java", "t".repeat(1_000)));

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input("Sort.", testFiles), policies(), STRUCTURE);

        assertThat(data.truncated()).isTrue();
        assertThat(data.text()).contains("test/T68.java and 11 more files]").doesNotContain("test/T69.java");
    }

    @Test
    void namesTheFilesThatWereTooLargeToReadAndReportsTheDataAsIncomplete() {
        PolicySuggestionInput input = new PolicySuggestionInput("Sort.", Map.of(), Map.of("src/Small.java", "class Small {}"), Map.of("test/T.java", "class T {}"),
                new TooLargeFiles(Set.of(), Set.of("src/Large.java", "pom.xml"), Set.of("build.gradle")), List.of());

        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input, policies(), STRUCTURE);

        assertThat(data.truncated()).isTrue();
        assertThat(section(data.text(), "SOLUTION REPOSITORY")).isEqualTo("--- src/Small.java ---\nclass Small {}\n[not included: pom.xml, src/Large.java]\n");
        assertThat(section(data.text(), "TESTS REPOSITORY")).isEqualTo("--- test/T.java ---\nclass T {}\n[not included: build.gradle]\n");
        assertThat(section(data.text(), "TEMPLATE REPOSITORY")).isEqualTo("(no files)\n");
    }

    @Test
    void reportsASmallExerciseAsComplete() {
        PolicySuggestionPrompt.Data data = PolicySuggestionPrompt.data(input("Sort.", Map.of("test/T.java", "class T {}"), build(PolicySuggestionBuild.SOLUTION)), policies(),
                STRUCTURE);

        assertThat(data.truncated()).isFalse();
        assertThat(data.text()).contains("===== TESTS REPOSITORY =====\n--- test/T.java ---\nclass T {}\n",
                "===== SOLUTION REPOSITORY =====\n--- src/de/example/Client.java ---\nclass Client {\n}\n").doesNotContain("[cut", "[not ");
    }

    @Test
    void fillsATemplateInOnePassSoThatAValueBringsNoPlaceholder() {
        String filled = PolicySuggestionPrompt.fill("{{sentinel}} / {{data}} / {{sentinel}} / {{unknown}} / {{Data}}", Map.of("sentinel", "abc", "data", "{{sentinel}} $1 \\"));

        assertThat(filled).isEqualTo("abc / {{sentinel}} $1 \\ / abc / {{unknown}} / {{Data}}");
    }
}
