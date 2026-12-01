package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * Tests that {@link PolicyAssignments} reads which policy each test case uses, as the {@code @Policy} annotations of the test classes decide it.
 */
class PolicyAssignmentsTest {

    private static final String SORTING_TEST = """
            package de.example;

            import org.junit.jupiter.api.Test;

            @de.tum.cit.ase.ares.api.jupiter.Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            public class SortingTest {

                @Test
                public void sorts() {
                }

                @Test
                public void sortsManyElements() {
                }
            }
            """;

    private static String subclass(String body) {
        return """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "Stress.yaml")
                class MoreSortingTest extends SortingTest {
                %s}
                """.formatted(body);
    }

    @Test
    void aSubclassRunsTheTestsItInheritsWithoutOverridingThem() {
        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments
                .read(Map.of("test/de/example/SortingTest.java", SORTING_TEST, "test/de/example/MoreSortingTest.java", subclass("")));

        PolicyAssignments.TestClass sortingTest = testClasses.get("de.example.SortingTest");
        PolicyAssignments.TestClass moreSortingTest = testClasses.get("de.example.MoreSortingTest");
        assertThat(sortingTest.inheritsTests()).isFalse();
        assertThat(sortingTest.runBySubclasses()).containsExactlyInAnyOrder("sorts", "sortsManyElements");
        // The inherited tests run in the subclass with its annotation, but they are no test cases it declares itself.
        assertThat(moreSortingTest.inheritsTests()).isTrue();
        assertThat(moreSortingTest.testCases()).isEmpty();
        // The subclass runs them with the policy of its own class annotation.
        assertThat(PolicyAssignments.entriesByPolicy(testClasses.values()))
                .containsExactlyEntriesOf(new TreeMap<>(Map.of("SecurityPolicy.yaml", List.of("de.example.SortingTest"), "Stress.yaml", List.of("de.example.MoreSortingTest"))));
    }

    @Test
    void aTestThatTheSubclassOverridesIsNoLongerRunByIt() {
        String override = "\n    @Test\n    @Override\n    public void sorts() {\n    }\n";

        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments
                .read(Map.of("test/de/example/SortingTest.java", SORTING_TEST, "test/de/example/MoreSortingTest.java", subclass(override)));

        assertThat(testClasses.get("de.example.SortingTest").runBySubclasses()).containsExactly("sortsManyElements");
        assertThat(testClasses.get("de.example.MoreSortingTest").inheritsTests()).isTrue();
        assertThat(testClasses.get("de.example.MoreSortingTest").testCases()).containsExactly("sorts");
    }

    @Test
    void aClassWithoutTestsOfItsOwnOrInheritedRunsNone() {
        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments.read(Map.of("test/de/example/SortingTest.java", SORTING_TEST));

        assertThat(testClasses.get("de.example.SortingTest").runBySubclasses()).isEmpty();
        assertThat(testClasses.get("de.example.SortingTest").inheritsTests()).isFalse();
    }

    @Test
    void aTestThatTheSubclassOverridesWithoutATestAnnotationIsNotRunByIt() {
        String override = "\n    @Override\n    public void sorts() {\n    }\n\n    @Test\n    public void sortsQuickly() {\n    }\n";

        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments
                .read(Map.of("test/de/example/SortingTest.java", SORTING_TEST, "test/de/example/MoreSortingTest.java", subclass(override)));

        // JUnit runs no test method that a subclass overrides, also if the override is no test itself.
        assertThat(testClasses.get("de.example.SortingTest").runBySubclasses()).containsExactly("sortsManyElements");
        assertThat(testClasses.get("de.example.MoreSortingTest").inheritedTests()).containsExactly("sortsManyElements");
        assertThat(testClasses.get("de.example.MoreSortingTest").testCases()).containsExactly("sortsQuickly");
    }

    @Test
    void aClassWhoseTestCasesUseDifferentPoliciesListsTheInheritedTestsWithThePolicyOfItsClass() {
        String own = "\n    @de.tum.cit.ase.ares.api.Policy(value = \"Quick.yaml\")\n    @Test\n    public void sortsQuickly() {\n    }\n";
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", SORTING_TEST, "test/de/example/MoreSortingTest.java", subclass(own));

        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments.read(sources);

        // The inherited tests have no annotation of their own, so they still use the policy of the class annotation.
        assertThat(PolicyAssignments.entriesByPolicy(testClasses.values()))
                .containsExactlyEntriesOf(new TreeMap<>(Map.of("Quick.yaml", List.of("de.example.MoreSortingTest#sortsQuickly"), "SecurityPolicy.yaml",
                        List.of("de.example.SortingTest"), "Stress.yaml", List.of("de.example.MoreSortingTest#sorts", "de.example.MoreSortingTest#sortsManyElements"))));
        assertThat(PolicyAssignments.testStructure(sources).testClasses()).filteredOn(testClass -> testClass.qualifiedName().equals("de.example.MoreSortingTest")).singleElement()
                .satisfies(testClass -> {
                    assertThat(testClass.testCases()).containsExactly("sortsQuickly");
                    assertThat(testClass.inheritedCases()).containsExactly("sorts", "sortsManyElements");
                });
    }

    @Test
    void aClassWhoseTestCasesUseDifferentPoliciesListsItsOverloadsWithThePolicyOfItsClass() {
        String overloads = SORTING_TEST.replace("    @Test\n    public void sortsManyElements()",
                "    @org.junit.jupiter.params.ParameterizedTest\n    public void sorts(int size) {\n    }\n\n    @de.tum.cit.ase.ares.api.Policy(value = \"Stress.yaml\")\n"
                        + "    @Test\n    public void sortsManyElements()");

        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments.read(Map.of("test/de/example/SortingTest.java", overloads));

        // Both methods called sorts have no annotation of their own, so they use the policy of the class annotation.
        assertThat(PolicyAssignments.entriesByPolicy(testClasses.values())).containsExactlyEntriesOf(
                new TreeMap<>(Map.of("SecurityPolicy.yaml", List.of("de.example.SortingTest#sorts"), "Stress.yaml", List.of("de.example.SortingTest#sortsManyElements"))));
    }

    @Test
    void aTestOfTheSubclassWithTheNameOfAnInheritedOneSharesItsName() {
        String overload = "\n    @org.junit.jupiter.params.ParameterizedTest\n    public void sorts(int size) {\n    }\n";

        PolicyAssignments.TestClass moreSortingTest = PolicyAssignments
                .read(Map.of("test/de/example/SortingTest.java", SORTING_TEST, "test/de/example/MoreSortingTest.java", subclass(overload))).get("de.example.MoreSortingTest");

        // sorts(int) does not override sorts(), so the subclass runs both, which their name cannot tell apart.
        assertThat(moreSortingTest.overloaded()).containsExactly("sorts");
        assertThat(moreSortingTest.inheritedTests()).containsExactly("sortsManyElements");
        assertThat(moreSortingTest.entries()).containsExactly(Map.entry("de.example.MoreSortingTest", "Stress.yaml"));
    }

    @Test
    void anAnnotatedTestOfTheSubclassWithTheNameOfAnInheritedOneKeepsBothWithThePolicyOfItsClass() {
        String overload = "\n    @de.tum.cit.ase.ares.api.Policy(value = \"Quick.yaml\")\n    @org.junit.jupiter.params.ParameterizedTest\n    public void sorts(int size) {\n    }\n";
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", SORTING_TEST, "test/de/example/MoreSortingTest.java", subclass(overload));

        PolicyAssignments.TestClass moreSortingTest = PolicyAssignments.read(sources).get("de.example.MoreSortingTest");

        // The name cannot tell the inherited sorts() from the annotated sorts(int), so the repository is unsupported; until it is fixed, the name stays
        // with the class annotation instead of losing the inherited test, and cannot be assigned on its own.
        assertThat(moreSortingTest.overloaded()).containsExactly("sorts");
        assertThat(moreSortingTest.entries()).doesNotContainValue("Quick.yaml").contains(Map.entry("de.example.MoreSortingTest#sorts", "Stress.yaml"));
        assertThat(PolicyAssignments.testStructure(sources).testClasses()).filteredOn(testClass -> testClass.qualifiedName().equals("de.example.MoreSortingTest")).singleElement()
                .satisfies(testClass -> assertThat(testClass.overloadedCases()).containsExactly("sorts"));
    }
}
