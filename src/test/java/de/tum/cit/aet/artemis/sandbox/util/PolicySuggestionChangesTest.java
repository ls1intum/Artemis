package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.CommandAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.FileAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.NetworkAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.PackageAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.TestPermissions;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.ThreadAccess;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.FilePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.ThreadPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.util.PolicySuggestionChanges.AssignmentChange;

/**
 * Tests that {@link PolicySuggestionChanges} builds a change that gives each test what it needs and no other test more than before, and that the tests
 * repository accepts the change: every built change is also checked with the rules of the policy editor and applied to the annotations of the test classes.
 */
class PolicySuggestionChangesTest {

    private static final String POLICY_PATH = "SecurityPolicy.yaml";

    private static final String SORTING_TEST = "de.example.SortingTest";

    private static final String SORTING_SOURCE = "test/de/example/SortingTest.java";

    /** A build file that pins Ares, from which the build tool of a new policy is read. */
    private static final String BUILD_FILE = "ext {\n    aresVersion = '2.2.1'\n}\n";

    private static final FileAccess READ_INPUT = new FileAccess("data/input.txt", true, false, false, false, false, "The solution reads the input.");

    private static final FilePermissionDTO READ_INPUT_PERMISSION = new FilePermissionDTO("data/input.txt", true, false, false, false, false);

    /** The files of a tests repository, by their path. */
    private final Map<String, String> files = new LinkedHashMap<>();

    private static String policyWithFiles(String testClasses, String files) {
        return """
                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
                  theSupervisedCodeUsesTheFollowingPackage: "de.example"
                  theFollowingClassesAreTestClasses:
                %s  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions: %s
                    regardingNetworkConnections: [ ]
                    regardingCommandExecutions: [ ]
                    regardingThreadCreations:
                      - createTheFollowingNumberOfThreads: 1
                        ofThisClass: "java.lang.Thread"
                    regardingPackageImports: [ ]
                    regardingTimeouts: [ ]
                """.formatted(testClasses, files);
    }

    /**
     * @return the entry of a policy that lets the tests read the input file, and overwrite it if asked for
     */
    private static String inputFile(boolean overwrite) {
        return "\n      - onThisPathAndAllPathsBelow: \"data/input.txt\"\n        readAllFiles: true\n        overwriteAllFiles: " + overwrite
                + "\n        createAllFiles: false\n        executeAllFiles: false\n        deleteAllFiles: false";
    }

    private static String policy(String... testClasses) {
        StringBuilder declared = new StringBuilder();
        for (String testClass : testClasses) {
            declared.append("    - \"").append(testClass).append("\"\n");
        }
        return policyWithFiles(declared.toString(), "[ ]");
    }

    /**
     * @param classPolicy the value of the class annotation; null for an annotation without a policy file
     * @param body        the test methods
     */
    private static String testClass(String name, @Nullable String classPolicy, String body) {
        return """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy%s
                class %s {
                %s}
                """.formatted(classPolicy == null ? "" : "(value = \"" + classPolicy + "\")", name, body);
    }

    private static String testMethod(String name) {
        return "\n    @Test\n    void " + name + "() {\n    }\n";
    }

    private static String testMethod(String name, String policyPath) {
        return "\n    @de.tum.cit.ase.ares.api.Policy(value = \"" + policyPath + "\")\n    @Test\n    void " + name + "() {\n    }\n";
    }

    private static TestPermissions needs(String test, FileAccess... files) {
        return new TestPermissions(test, List.of(files), List.of(), List.of(), List.of(), List.of());
    }

    private Map<String, String> javaSources() {
        Map<String, String> sources = new LinkedHashMap<>();
        files.forEach((path, content) -> {
            if (path.endsWith(".java")) {
                sources.put(path, content);
            }
        });
        return sources;
    }

    /** The policies as the policy service reads them from a commit: the files the annotations point to, with the tests that use them. */
    private SandboxPoliciesDTO policies() {
        Map<String, List<String>> assignedTests = PolicyAssignments.assignedTestsByPolicy(javaSources());
        List<SandboxPoliciesDTO.PolicyDTO> policies = new ArrayList<>();
        files.forEach((path, content) -> {
            if (path.endsWith(".yaml")) {
                PolicyDocuments.Parsed parsed = PolicyDocuments.parse(path, content, null);
                policies.add(new SandboxPoliciesDTO.PolicyDTO(path, content, parsed.document(), parsed.reason(), parsed.errorLine(), assignedTests.getOrDefault(path, List.of())));
            }
        });
        SandboxPolicyDocumentDTO template = PolicyDocuments.newPolicyTemplate(new BuildFiles(files.get("build.gradle"), files.get("pom.xml")), "de.example").orElse(null);
        return new SandboxPoliciesDTO("0123456789abcdef0123456789abcdef01234567",
                new SandboxPoliciesDTO.CommitDTO("0123456789abcdef0123456789abcdef01234567", "Ada", ZonedDateTime.now()), "2.2.1", false, policies, template);
    }

    private PolicySuggestionChanges.Built build(TestPermissions... tests) {
        return PolicySuggestionChanges.build(policies(), PolicyAssignments.testStructure(javaSources()), List.of(tests), files::containsKey);
    }

    /**
     * Checks a built change like a save of the policy editor does and applies it to the test classes.
     *
     * @return the policy each test uses after the change, by entry, see {@link PolicyAssignments}
     */
    private Map<String, String> assignmentsAfter(SandboxPolicyChangeDTO change) {
        PolicyChangeRules.requireValidChange(change);
        Map<String, String> sources = javaSources();
        for (SandboxPolicyPreviewDTO.FileDTO file : PolicyChanges.rewrittenTestClasses(sources, change)) {
            sources.put(file.path(), file.after());
        }
        Map<String, String> assignments = new LinkedHashMap<>();
        PolicyAssignments.assignedTestsByPolicy(sources).forEach((path, entries) -> entries.forEach(entry -> assignments.put(entry, path)));
        return assignments;
    }

    private void oneClassWithTwoTestCases() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + testMethod("sortsManyElements")));
    }

    @Test
    void movesTheTestCaseThatNeedsMoreToANewPolicySoThatTheOtherOneGetsNoMore() {
        oneClassWithTwoTestCases();

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        assertThat(built.problems()).isEmpty();
        SandboxPolicyChangeDTO change = built.change();
        assertThat(change.baseCommitHash()).isEqualTo("0123456789abcdef0123456789abcdef01234567");
        assertThat(change.removedPolicyPaths()).isEmpty();
        assertThat(change.policies()).hasSize(2);
        SandboxPolicyChangeDTO.PolicyChangeDTO kept = change.policies().getFirst();
        assertThat(kept.previousPolicyPath()).isEqualTo(POLICY_PATH);
        assertThat(kept.assignedTests()).containsExactly(SORTING_TEST + "#sortsManyElements");
        assertThat(kept.document().files()).isEmpty();
        SandboxPolicyChangeDTO.PolicyChangeDTO added = change.policies().getLast();
        assertThat(added.previousPolicyPath()).isNull();
        assertThat(added.document().policyPath()).isEqualTo("SecurityPolicy2.yaml");
        assertThat(added.assignedTests()).containsExactly(SORTING_TEST + "#sorts");
        // The new policy permits what the test used before and what it needs, and supervises the same code.
        assertThat(added.document().files()).containsExactly(READ_INPUT_PERMISSION);
        assertThat(added.document().threads()).containsExactly(new ThreadPermissionDTO("java.lang.Thread", 1));
        assertThat(added.document().languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
        assertThat(added.document().supervisedPackage()).isEqualTo("de.example");
        assertThat(added.document().testClasses()).containsExactly(SORTING_TEST);
        assertThat(built.policyPathsByTest()).containsExactly(Map.entry(SORTING_TEST + "#sorts", List.of("SecurityPolicy2.yaml")));
        assertThat(built.assignmentChanges()).containsExactly(new AssignmentChange(SORTING_TEST, POLICY_PATH, false),
                new AssignmentChange(SORTING_TEST + "#sortsManyElements", POLICY_PATH, true), new AssignmentChange(SORTING_TEST + "#sorts", "SecurityPolicy2.yaml", true));
        assertThat(assignmentsAfter(change)).containsOnly(Map.entry(SORTING_TEST + "#sorts", "SecurityPolicy2.yaml"), Map.entry(SORTING_TEST + "#sortsManyElements", POLICY_PATH));
    }

    @Test
    void assignsATestClassWhoseTestsAllLieInNestedGroupsAsAWhole() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST, groupedTest));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        files.put("test/de/example/GroupedTest.java", """
                package de.example;

                import net.jqwik.api.Group;
                import net.jqwik.api.Property;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class GroupedTest {

                    @Group
                    class Sorting {

                        @Property
                        void sorts() {
                        }
                    }
                }
                """);
        // The class lists no test case of its own, so a suggestion names it as a whole, which the policy editor assigns as well.
        TestPermissions grouped = needs(groupedTest, READ_INPUT);
        assertThat(PolicySuggestionAnswers.check(new PolicySuggestionAnswer(List.of(grouped), List.of()), PolicyAssignments.testStructure(javaSources())).problems()).isEmpty();

        PolicySuggestionChanges.Built built = build(grouped);

        assertThat(built.problems()).isEmpty();
        assertThat(built.policyPathsByTest()).containsExactly(Map.entry(groupedTest, List.of("SecurityPolicy2.yaml")));
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(SORTING_TEST, POLICY_PATH), Map.entry(groupedTest, "SecurityPolicy2.yaml"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "class Merging", "class Merging implements @Tagged({\"edge\"}) Marker" })
    void changesAClassWithTestsInNestedGroupsOnlyAsAWhole(String groupHeader) {
        String groupedTest = "de.example.GroupedTest";
        String groupedSource = "test/de/example/GroupedTest.java";
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(groupedTest));
        files.put(groupedSource, """
                package de.example;

                import net.jqwik.api.Group;
                import net.jqwik.api.Property;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class GroupedTest {

                    @Property
                    void sorts() {
                    }

                    @Property
                    void reverses() {
                    }

                    @Group
                    %s {

                        @Property
                        void merges() {
                        }
                    }
                }
                """.formatted(groupHeader));

        assertThat(PolicyAssignments.testStructure(javaSources()).testClasses()).filteredOn(testClass -> testClass.qualifiedName().equals(groupedTest)).singleElement()
                .satisfies(testClass -> assertThat(testClass.nestedTests()).isTrue());

        PolicySuggestionChanges.Built built = build(needs(groupedTest + "#sorts", READ_INPUT));

        // The tests of the group follow the class annotation, so a test method of the class cannot take another policy without them: the class changes as a whole.
        assertThat(built.problems()).isEmpty();
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(groupedTest, POLICY_PATH));
        assertThat(built.change().policies()).singleElement().satisfies(policy -> {
            assertThat(policy.previousPolicyPath()).isEqualTo(POLICY_PATH);
            assertThat(policy.document().files()).containsExactly(READ_INPUT_PERMISSION);
        });
        String after = PolicyChanges.rewrittenTestClasses(javaSources(), built.change()).stream().filter(file -> file.path().equals(groupedSource)).map(file -> file.after())
                .findFirst().orElse(files.get(groupedSource));
        assertThat(after).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\nclass GroupedTest {").doesNotContain("SecurityPolicy2.yaml");
    }

    /**
     * @param classPolicy the value of the class annotation; null for an annotation without a policy file
     * @param methods     the test methods of the class itself, before its jqwik group
     * @return the source of de.example.GroupedTest, whose group Merging has a test as well
     */
    private static String groupedTestClass(@Nullable String classPolicy, String methods) {
        return """
                package de.example;

                import net.jqwik.api.Group;
                import net.jqwik.api.Property;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy%s
                class GroupedTest {
                %s
                    @Group
                    class Merging {

                        @Property
                        void merges() {
                        }
                    }
                }
                """.formatted(classPolicy == null ? "" : "(value = \"" + classPolicy + "\")", methods);
    }

    private static String property(String name, @Nullable String policyPath) {
        String annotation = policyPath == null ? "" : "\n    @de.tum.cit.ase.ares.api.Policy(value = \"" + policyPath + "\")";
        return annotation + "\n    @Property\n    void " + name + "() {\n    }\n";
    }

    @Test
    void refusesToSplitTheTestMethodsOfAClassWithTestsInNestedGroups() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        // The class annotation gives SecurityPolicy.yaml, which SortingTest uses as well, to first and the group; second has a policy of its own.
        files.put(POLICY_PATH, policy(SORTING_TEST, groupedTest));
        files.put("Other.yaml", policy(groupedTest));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH, property("first", null) + property("second", "Other.yaml")));

        PolicySuggestionChanges.Built built = build(needs(groupedTest + "#first", READ_INPUT));

        // first and second would get policies of their own, which would leave the class annotation, and with it the group, without a policy.
        assertThat(built.change()).isNull();
        assertThat(built.problems()).singleElement().asString().contains(groupedTest, "nested classes");
    }

    @Test
    void refusesToMoveAClassWithTestsInNestedGroupsWhoseTestMethodsAllOverrideItsPolicy() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        // The class annotation gives SecurityPolicy.yaml to the group; both test methods use Other.yaml, which SortingTest uses as well.
        files.put(POLICY_PATH, policy(groupedTest));
        files.put("Other.yaml", policy(SORTING_TEST, groupedTest));
        files.put(SORTING_SOURCE, testClass("SortingTest", "Other.yaml", testMethod("sorts")));
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH, property("first", "Other.yaml") + property("second", "Other.yaml")));

        PolicySuggestionChanges.Built built = build(needs(groupedTest + "#first", READ_INPUT));

        // Moving the class as a whole to a copy of Other.yaml would give the group that policy instead of the one of the annotation, which no entry shows.
        assertThat(built.change()).isNull();
        assertThat(built.problems()).singleElement().asString().contains(groupedTest, "nested classes", "other policies");
    }

    @Test
    void refusesToMoveAClassWithTestsInNestedGroupsWhoseTestMethodsHaveAnnotationsWithoutAPolicy() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        // The class annotation gives SecurityPolicy.yaml to the group; both test methods have an annotation of their own without a policy file.
        files.put(POLICY_PATH, policy(groupedTest));
        String bare = "\n    @de.tum.cit.ase.ares.api.Policy\n    @Property\n    void %s() {\n    }\n";
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH, bare.formatted("first") + bare.formatted("second")));
        assertThat(PolicyAssignments.testStructure(javaSources()).testClasses()).filteredOn(testClass -> testClass.qualifiedName().equals(groupedTest)).singleElement()
                .satisfies(testClass -> assertThat(testClass.nestedPolicyPath()).isEqualTo(POLICY_PATH));

        PolicySuggestionChanges.Built built = build(needs(groupedTest + "#first", READ_INPUT));

        // A new policy for the class as a whole would be built from the template, without what SecurityPolicy.yaml permits the group.
        assertThat(built.change()).isNull();
        assertThat(built.problems()).singleElement().asString().contains(groupedTest, "nested classes", "other policies");
    }

    @Test
    void refusesARequestForAClassAsAWholeThatOnlyThePolicyOfItsTestMethodsPermitsWhileItsNestedGroupsUseAnother() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        // The class annotation gives SecurityPolicy.yaml to the group; both test methods use Other.yaml, which alone permits reading the input.
        files.put(POLICY_PATH, policy(groupedTest));
        files.put("Other.yaml", policyWithFiles("    - \"" + groupedTest + "\"\n", inputFile(false)));
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH, property("first", "Other.yaml") + property("second", "Other.yaml")));

        PolicySuggestionChanges.Built built = build(needs(groupedTest, READ_INPUT));

        // The test methods may read the input already, but the tests of the group may not, so the suggestion does not count as met.
        assertThat(built.change()).isNull();
        assertThat(built.problems()).singleElement().asString().contains(groupedTest, "nested classes", POLICY_PATH, "policy editor");
    }

    @Test
    void acceptsARequestForAClassAsAWholeThatThePolicyOfItsNestedGroupsPermitsAlready() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policyWithFiles("    - \"" + groupedTest + "\"\n", inputFile(false)));
        files.put("Other.yaml", policyWithFiles("    - \"" + groupedTest + "\"\n", inputFile(false)));
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH, property("first", "Other.yaml") + property("second", "Other.yaml")));

        PolicySuggestionChanges.Built built = build(needs(groupedTest, READ_INPUT));

        assertThat(built.problems()).isEmpty();
        assertThat(built.change()).isNull();
    }

    @Test
    void doesNotGiveATestWhatOnlyAnotherTestOfItsClassNeedsBecauseOfATestInALocalFixtureClass() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST));
        // A local class of a helper declares a jqwik example, which is no group whose tests run with the class.
        String fixture = """

                    private static Object fixture() {
                        class Fixture {

                            @net.jqwik.api.Example
                            void example() {
                            }
                        }
                        return new Fixture();
                    }
                """;
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + testMethod("sortsManyElements") + fixture));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        assertThat(built.problems()).isEmpty();
        // Only the test that needs the access gets it, in a policy of its own.
        assertThat(built.policyPathsByTest()).containsExactly(Map.entry(SORTING_TEST + "#sorts", List.of("SecurityPolicy2.yaml")));
        assertThat(assignmentsAfter(built.change())).contains(Map.entry(SORTING_TEST + "#sorts", "SecurityPolicy2.yaml"),
                Map.entry(SORTING_TEST + "#sortsManyElements", POLICY_PATH));
    }

    @Test
    void namesTheBuildToolOfTheRepositoryInAPolicySplitOffFromOneThatNamesAnotherOne() {
        // The exercise moved from Gradle to Maven and kept its policy, which still names Gradle, with the instrumentation instead of AspectJ.
        files.put("pom.xml", "<project><properties><ares.version>2.2.1</ares.version></properties></project>");
        files.put(POLICY_PATH, policy(SORTING_TEST).replace("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION"));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + testMethod("sortsManyElements")));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        assertThat(built.problems()).isEmpty();
        // The new policy names Maven with the same analysis and enforcement; the one that stays keeps its configuration.
        assertThat(built.change().policies()).filteredOn(policy -> policy.previousPolicyPath() == null).singleElement()
                .satisfies(policy -> assertThat(policy.document().languageConfiguration()).isEqualTo("JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION"));
        assertThat(built.change().policies()).filteredOn(policy -> POLICY_PATH.equals(policy.previousPolicyPath()))
                .allSatisfy(policy -> assertThat(policy.document().languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION"));
        PolicyChanges.requireMatchingBuildTool("SecurityPolicy2.yaml", "JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION", null, BuildTool.MAVEN);
    }

    @Test
    void doesNotChangeAPolicyInPlaceThatTestsInNestedGroupsOfAnotherClassUse() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        // SecurityPolicy.yaml is the policy of SortingTest and, through the class annotation, of the group; both test methods of GroupedTest use Other.yaml.
        files.put(POLICY_PATH, policy(SORTING_TEST, groupedTest));
        files.put("Other.yaml", policy(groupedTest));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH, property("first", "Other.yaml") + property("second", "Other.yaml")));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        // SortingTest gets a policy of its own, so the group keeps what SecurityPolicy.yaml permits, without the new access.
        assertThat(built.problems()).isEmpty();
        assertThat(built.change().policies()).filteredOn(policy -> policy.document().policyPath().equals(POLICY_PATH))
                .allSatisfy(policy -> assertThat(policy.document().files()).isEmpty());
        assertThat(assignmentsAfter(built.change())).containsEntry(SORTING_TEST, "SecurityPolicy2.yaml").containsEntry(groupedTest + "#first", "Other.yaml")
                .containsEntry(groupedTest + "#second", "Other.yaml");
        assertThat(PolicyChanges.rewrittenTestClasses(javaSources(), built.change())).noneSatisfy(file -> assertThat(file.path()).isEqualTo("test/de/example/GroupedTest.java"));
    }

    @Test
    void doesNotChangeAPolicyInPlaceThatTestsInNestedGroupsOfAClassWithoutTestMethodsInTheSandboxUse() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        // SecurityPolicy.yaml is the policy of SortingTest and, through the class annotation, of the group; the only test method of GroupedTest runs without
        // the sandbox.
        files.put(POLICY_PATH, policy(SORTING_TEST, groupedTest));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH,
                "\n    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Property\n    void first() {\n    }\n"));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        assertThat(built.problems()).isEmpty();
        assertThat(built.change().policies()).filteredOn(policy -> policy.document().policyPath().equals(POLICY_PATH))
                .allSatisfy(policy -> assertThat(policy.document().files()).isEmpty());
        assertThat(assignmentsAfter(built.change())).containsEntry(SORTING_TEST, "SecurityPolicy2.yaml");
        assertThat(PolicyChanges.rewrittenTestClasses(javaSources(), built.change())).noneSatisfy(file -> assertThat(file.path()).isEqualTo("test/de/example/GroupedTest.java"));
    }

    @Test
    void assignsAClassWithTestsInNestedGroupsWhoseAnnotationNamesNoPolicyAsAWhole() {
        String groupedTest = "de.example.GroupedTest";
        String groupedSource = "test/de/example/GroupedTest.java";
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        files.put(groupedSource, groupedTestClass(null, property("first", null) + property("second", null)));

        PolicySuggestionChanges.Built built = build(needs(groupedTest, READ_INPUT));

        assertThat(built.problems()).isEmpty();
        assertThat(assignmentsAfter(built.change())).containsEntry(groupedTest, "SecurityPolicy2.yaml").doesNotContainKeys(groupedTest + "#first", groupedTest + "#second");
        // The class annotation gives the new policy to the group as well.
        String after = PolicyChanges.rewrittenTestClasses(javaSources(), built.change()).stream().filter(file -> file.path().equals(groupedSource)).findFirst().orElseThrow()
                .after();
        assertThat(after).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy2.yaml\")\nclass GroupedTest {");
    }

    @Test
    void namesWhyAClassWhoseOwnTestMethodsRunWithoutTheSandboxCannotChangeThePolicyOfItsNestedGroups() {
        String groupedTest = "de.example.GroupedTest";
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(groupedTest));
        files.put("test/de/example/GroupedTest.java", groupedTestClass(POLICY_PATH,
                "\n    @de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false)\n    @Property\n    void first() {\n    }\n"));
        TestPermissions grouped = needs(groupedTest, READ_INPUT);

        assertThat(PolicySuggestionAnswers.check(new PolicySuggestionAnswer(List.of(grouped), List.of()), PolicyAssignments.testStructure(javaSources())).problems())
                .singleElement().asString().contains("runs its own test methods without the sandbox", "nested classes");
    }

    @Test
    void changesThePolicyItselfIfAllOfItsTestsNeedTheSame() {
        oneClassWithTwoTestCases();

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST, READ_INPUT));

        SandboxPolicyChangeDTO.PolicyChangeDTO changed = built.change().policies().getFirst();
        assertThat(built.change().policies()).hasSize(1);
        assertThat(changed.previousPolicyPath()).isEqualTo(POLICY_PATH);
        assertThat(changed.document().policyPath()).isEqualTo(POLICY_PATH);
        assertThat(changed.document().files()).containsExactly(READ_INPUT_PERMISSION);
        assertThat(changed.assignedTests()).containsExactly(SORTING_TEST);
        assertThat(built.assignmentChanges()).isEmpty();
        assertThat(built.policyPathsByTest()).containsExactly(Map.entry(SORTING_TEST, List.of(POLICY_PATH)));
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(SORTING_TEST, POLICY_PATH));
    }

    @Test
    void changesNothingIfThePolicyAlreadyPermitsWhatTheTestsNeed() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policyWithFiles("    - \"" + SORTING_TEST + "\"\n", inputFile(true)));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        TestPermissions needs = new TestPermissions(SORTING_TEST + "#sorts", List.of(READ_INPUT), List.of(), List.of(), List.of(new ThreadAccess("java.lang.Thread", 1, null)),
                List.of());

        PolicySuggestionChanges.Built built = build(needs);

        assertThat(built.change()).isNull();
        assertThat(built.problems()).isEmpty();
        assertThat(built.assignmentChanges()).isEmpty();
        assertThat(built.policyPathsByTest()).containsExactly(Map.entry(SORTING_TEST + "#sorts", List.of(POLICY_PATH)));
    }

    @Test
    void addsToWhatThePolicyPermitsForTheSameResource() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policyWithFiles("    - \"" + SORTING_TEST + "\"\n", inputFile(false)));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        TestPermissions needs = new TestPermissions(SORTING_TEST, List.of(new FileAccess("data/input.txt", false, true, false, false, false, null)),
                List.of(new NetworkAccess("localhost", 8080, true, false, false, null), new NetworkAccess("localhost", 8080, false, true, false, null)),
                List.of(new CommandAccess("ls", List.of("-la"), null)), List.of(new ThreadAccess("java.lang.Thread", 3, null)), List.of(new PackageAccess("java.io", null)));

        SandboxPolicyDocumentDTO document = build(needs).change().policies().getFirst().document();

        assertThat(document.files()).containsExactly(new FilePermissionDTO("data/input.txt", true, true, false, false, false));
        assertThat(document.network()).containsExactly(new SandboxPolicyDocumentDTO.NetworkPermissionDTO("localhost", 8080, true, true, false));
        assertThat(document.commands()).containsExactly(new SandboxPolicyDocumentDTO.CommandPermissionDTO("ls", List.of("-la")));
        assertThat(document.threads()).containsExactly(new ThreadPermissionDTO("java.lang.Thread", 3));
        assertThat(document.packages()).containsExactly(new SandboxPolicyDocumentDTO.PackagePermissionDTO("java.io"));
    }

    @Test
    void keepsTheFileForTheLargestGroupIfEveryTestOfAPolicyChanges() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("first") + testMethod("second") + testMethod("third")));
        FileAccess writeLog = new FileAccess("logs", false, false, true, false, false, null);

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#first", writeLog), needs(SORTING_TEST + "#second", READ_INPUT),
                needs(SORTING_TEST + "#third", READ_INPUT));

        assertThat(built.change().policies()).hasSize(2);
        SandboxPolicyChangeDTO.PolicyChangeDTO kept = built.change().policies().getFirst();
        assertThat(kept.previousPolicyPath()).isEqualTo(POLICY_PATH);
        assertThat(kept.document().files()).containsExactly(READ_INPUT_PERMISSION);
        assertThat(kept.assignedTests()).containsExactly(SORTING_TEST + "#second", SORTING_TEST + "#third");
        SandboxPolicyChangeDTO.PolicyChangeDTO added = built.change().policies().getLast();
        assertThat(added.document().files()).containsExactly(new FilePermissionDTO("logs", false, false, true, false, false));
        assertThat(added.assignedTests()).containsExactly(SORTING_TEST + "#first");
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(SORTING_TEST + "#first", "SecurityPolicy2.yaml"), Map.entry(SORTING_TEST + "#second", POLICY_PATH),
                Map.entry(SORTING_TEST + "#third", POLICY_PATH));
    }

    @Test
    @Timeout(10)
    void namesTheProblemInsteadOfAPathIfNoNewPolicyFileCanBeAdded() {
        oneClassWithTwoTestCases();

        // E.g. a .gitignore entry *.yaml leaves no name for a new policy that would be committed.
        PolicySuggestionChanges.Built built = PolicySuggestionChanges.build(policies(), PolicyAssignments.testStructure(javaSources()),
                List.of(needs(SORTING_TEST + "#sorts", READ_INPUT)), _ -> true);

        assertThat(built.change()).isNull();
        assertThat(built.problems()).singleElement().asString().contains("No new policy file can be added", "ignored by Git");
    }

    @Test
    void movesAWholeClassAsOneEntryIfOtherClassesUseItsPolicyToo() {
        files.put("build.gradle", BUILD_FILE);
        files.put("policies/SecurityPolicy.yaml", policy(SORTING_TEST, "de.example.ClientTest", "de.example.TestHelper"));
        files.put("policies/SecurityPolicy2.yaml", "# taken by another file\n");
        files.put(SORTING_SOURCE, testClass("SortingTest", "policies/SecurityPolicy.yaml", testMethod("sorts") + testMethod("sortsManyElements")));
        files.put("test/de/example/ClientTest.java", testClass("ClientTest", "policies/SecurityPolicy.yaml", testMethod("connects")));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST, READ_INPUT));

        SandboxPolicyChangeDTO.PolicyChangeDTO kept = built.change().policies().getFirst();
        assertThat(kept.assignedTests()).containsExactly("de.example.ClientTest");
        // The helper class stays declared, the class of the moved tests does not.
        assertThat(kept.document().testClasses()).containsExactly("de.example.ClientTest", "de.example.TestHelper");
        SandboxPolicyChangeDTO.PolicyChangeDTO added = built.change().policies().getLast();
        // The new policy lies next to the one the tests used, under the first name that no file of the repository has.
        assertThat(added.document().policyPath()).isEqualTo("policies/SecurityPolicy3.yaml");
        assertThat(added.assignedTests()).containsExactly(SORTING_TEST);
        assertThat(added.document().testClasses()).containsExactly(SORTING_TEST, "de.example.TestHelper");
        assertThat(built.assignmentChanges()).containsExactly(new AssignmentChange(SORTING_TEST, "policies/SecurityPolicy.yaml", false),
                new AssignmentChange(SORTING_TEST, "policies/SecurityPolicy3.yaml", true));
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(SORTING_TEST, "policies/SecurityPolicy3.yaml"),
                Map.entry("de.example.ClientTest", "policies/SecurityPolicy.yaml"));
    }

    @Test
    void groupsTheTestsOfSeveralClassesThatNeedTheSame() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST, "de.example.ClientTest"));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + testMethod("sortsManyElements")));
        files.put("test/de/example/ClientTest.java", testClass("ClientTest", POLICY_PATH, testMethod("connects") + testMethod("disconnects")));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT), needs("de.example.ClientTest#connects", READ_INPUT));

        assertThat(built.change().policies()).hasSize(2);
        assertThat(built.change().policies().getFirst().assignedTests()).containsExactlyInAnyOrder(SORTING_TEST + "#sortsManyElements", "de.example.ClientTest#disconnects");
        assertThat(built.change().policies().getLast().assignedTests()).containsExactly(SORTING_TEST + "#sorts", "de.example.ClientTest#connects");
        assertThat(built.change().policies().getLast().document().testClasses()).containsExactly(SORTING_TEST, "de.example.ClientTest");
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(SORTING_TEST + "#sorts", "SecurityPolicy2.yaml"),
                Map.entry("de.example.ClientTest#connects", "SecurityPolicy2.yaml"), Map.entry(SORTING_TEST + "#sortsManyElements", POLICY_PATH),
                Map.entry("de.example.ClientTest#disconnects", POLICY_PATH));
    }

    @Test
    void leavesThePoliciesOfUnaffectedClassesAndTestCasesAsTheyAre() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST, "de.example.ClientTest"));
        files.put("Stress.yaml", policy(SORTING_TEST));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + testMethod("sortsManyElements", "Stress.yaml")));
        files.put("test/de/example/ClientTest.java", testClass("ClientTest", POLICY_PATH, testMethod("connects")));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        // Only the policy the test used is written, with the tests it keeps; the test moves alone.
        assertThat(built.change().policies()).extracting(policy -> policy.document().policyPath()).containsExactly(POLICY_PATH, "SecurityPolicy2.yaml");
        assertThat(built.change().policies().getFirst().assignedTests()).containsExactly("de.example.ClientTest");
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(SORTING_TEST + "#sorts", "SecurityPolicy2.yaml"),
                Map.entry(SORTING_TEST + "#sortsManyElements", "Stress.yaml"), Map.entry("de.example.ClientTest", POLICY_PATH));
    }

    @Test
    void createsAPolicyForATestThatUsesNone() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        files.put("test/de/example/ClientTest.java", testClass("ClientTest", null, testMethod("connects")));

        PolicySuggestionChanges.Built built = build(needs("de.example.ClientTest#connects", READ_INPUT));

        SandboxPolicyChangeDTO.PolicyChangeDTO added = built.change().policies().getFirst();
        assertThat(built.change().policies()).hasSize(1);
        assertThat(added.previousPolicyPath()).isNull();
        assertThat(added.document().policyPath()).isEqualTo("SecurityPolicy2.yaml");
        assertThat(added.document().languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
        assertThat(added.document().supervisedPackage()).isEqualTo("de.example");
        assertThat(added.document().files()).containsExactly(READ_INPUT_PERMISSION);
        assertThat(added.document().threads()).isEmpty();
        assertThat(added.document().testClasses()).containsExactly("de.example.ClientTest");
        assertThat(assignmentsAfter(built.change())).containsOnly(Map.entry(SORTING_TEST, POLICY_PATH), Map.entry("de.example.ClientTest#connects", "SecurityPolicy2.yaml"));
    }

    @Test
    void reportsWhyATestCannotGetWhatItNeeds() {
        files.put(POLICY_PATH, policy(SORTING_TEST) + "  theFollowingTestBehaviorIsConfigured:\n    regardingStrictTimeouts:\n      theTimeoutIs: 2\n");
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts")));
        files.put("test/de/example/ClientTest.java", testClass("ClientTest", null, testMethod("connects")));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST, READ_INPUT), needs("de.example.ClientTest", READ_INPUT));

        assertThat(built.change()).isNull();
        // The editor shows the policy read-only, and without a build file no new policy can be started.
        assertThat(built.problems()).hasSize(2);
        assertThat(built.problems().getFirst()).contains(POLICY_PATH, SORTING_TEST + "#sorts", "read-only");
        assertThat(built.problems().getLast()).contains("de.example.ClientTest#connects", "build tool");
    }

    @Test
    void givesTheTestCasesThatFollowTheClassAnnotationWhatAnyOfThemNeeds() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + "\n    @Test\n    void sortsDates(int count) {\n    }\n"
                + "\n    @Test\n    void sortsDates(String name) {\n    }\n" + testMethod("reverses")));
        FileAccess writeLog = new FileAccess("logs", false, false, true, false, false, null);

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sortsDates", READ_INPUT), needs(SORTING_TEST + "#reverses", writeLog));

        assertThat(built.problems()).isEmpty();
        Map<String, String> assignments = assignmentsAfter(built.change());
        assertThat(assignments).containsEntry(SORTING_TEST + "#sorts", POLICY_PATH).containsEntry(SORTING_TEST + "#sortsDates", "SecurityPolicy2.yaml")
                .containsEntry(SORTING_TEST + "#reverses", "SecurityPolicy3.yaml");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void changesAClassWhoseTestCasesASubclassRunsOnlyAsAWhole(boolean ownTestCase) {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST, "de.example.MoreSortingTest"));
        // The subclass runs sorts and sortsManyElements with their annotations, so neither of them can get a policy of its own; it overrides reverses.
        String reverses = ownTestCase ? testMethod("reverses") : "";
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + testMethod("sortsManyElements") + reverses));
        files.put("test/de/example/MoreSortingTest.java",
                testClass("MoreSortingTest extends SortingTest", POLICY_PATH, ownTestCase ? "\n    @Override\n    void reverses() {\n    }\n" : ""));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        assertThat(built.problems()).isEmpty();
        // The change passes the checks of a save and keeps every test method with the class annotation, which the subclass runs.
        Map<String, String> assignments = assignmentsAfter(built.change());
        assertThat(assignments).containsKey(SORTING_TEST).doesNotContainKeys(SORTING_TEST + "#sorts", SORTING_TEST + "#sortsManyElements");
        String path = assignments.get(SORTING_TEST);
        assertThat(built.change().policies()).filteredOn(policy -> policy.document().policyPath().equals(path)).singleElement()
                .satisfies(policy -> assertThat(policy.document().files()).containsExactly(READ_INPUT_PERMISSION));
    }

    @Test
    void assignsAParentWithoutAPolicyFileWhoseTestCasesASubclassRunsAsAWhole() {
        files.put("build.gradle", BUILD_FILE);
        // Neither class names a policy file, and the subclass runs both test methods of the parent with their annotations.
        files.put(SORTING_SOURCE, testClass("SortingTest", null, testMethod("sorts") + testMethod("sortsManyElements")));
        files.put("test/de/example/MoreSortingTest.java", testClass("MoreSortingTest extends SortingTest", null, ""));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST + "#sorts", READ_INPUT));

        assertThat(built.problems()).isEmpty();
        // The new policy takes the whole class, so the test methods keep their annotations, which the subclass runs.
        Map<String, String> assignments = assignmentsAfter(built.change());
        assertThat(assignments).containsKey(SORTING_TEST).doesNotContainKeys(SORTING_TEST + "#sorts", SORTING_TEST + "#sortsManyElements");
        String path = assignments.get(SORTING_TEST);
        assertThat(built.change().policies()).filteredOn(policy -> policy.document().policyPath().equals(path)).singleElement()
                .satisfies(policy -> assertThat(policy.document().files()).containsExactly(READ_INPUT_PERMISSION));
    }

    @Test
    void namesThePoliciesOfATestClassWhoseTestCasesEndUpInSeveral() {
        files.put("build.gradle", BUILD_FILE);
        files.put(POLICY_PATH, policy(SORTING_TEST));
        files.put("Stress.yaml", policy(SORTING_TEST));
        files.put(SORTING_SOURCE, testClass("SortingTest", POLICY_PATH, testMethod("sorts") + testMethod("sortsManyElements", "Stress.yaml")));

        PolicySuggestionChanges.Built built = build(needs(SORTING_TEST, READ_INPUT));

        // Both policies are used by these test cases only, so each is changed itself.
        assertThat(built.change().policies()).extracting(SandboxPolicyChangeDTO.PolicyChangeDTO::previousPolicyPath).containsExactly(POLICY_PATH, "Stress.yaml");
        assertThat(built.policyPathsByTest()).containsExactly(Map.entry(SORTING_TEST, List.of(POLICY_PATH, "Stress.yaml")));
        assertThat(built.assignmentChanges()).isEmpty();
        assertThat(Set.copyOf(assignmentsAfter(built.change()).values())).containsExactlyInAnyOrder(POLICY_PATH, "Stress.yaml");
    }
}
