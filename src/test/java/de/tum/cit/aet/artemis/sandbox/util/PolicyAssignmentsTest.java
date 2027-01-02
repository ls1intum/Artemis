package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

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
        assertThat(sortingTest.inheritedTests()).isEmpty();
        assertThat(sortingTest.runBySubclasses()).containsExactlyInAnyOrder("sorts", "sortsManyElements");
        // The inherited tests run in the subclass with its annotation, but they are no test cases it declares itself.
        assertThat(moreSortingTest.inheritedTests()).containsExactlyInAnyOrder("sorts", "sortsManyElements");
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
        assertThat(testClasses.get("de.example.MoreSortingTest").inheritedTests()).containsExactly("sortsManyElements");
        assertThat(testClasses.get("de.example.MoreSortingTest").testCases()).containsExactly("sorts");
    }

    @Test
    void aClassWithoutTestsOfItsOwnOrInheritedRunsNone() {
        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments.read(Map.of("test/de/example/SortingTest.java", SORTING_TEST));

        assertThat(testClasses.get("de.example.SortingTest").runBySubclasses()).isEmpty();
        assertThat(testClasses.get("de.example.SortingTest").inheritedTests()).isEmpty();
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

    @Test
    void theTestMethodsOfAnotherTopLevelTypeOfTheFileAreNoTestCasesOfTheClass() {
        String samples = "\nclass Samples {\n\n    @net.jqwik.api.Example\n    void sample() {\n    }\n\n    @net.jqwik.api.Example\n    void sorts() {\n    }\n}\n";
        String ownPolicy = "    @de.tum.cit.ase.ares.api.Policy(value = \"Stress.yaml\")\n    @Test\n    public void sorts()";
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", SORTING_TEST.replace("    @Test\n    public void sorts()", ownPolicy) + samples);

        PolicyAssignments.TestClass sortingTest = PolicyAssignments.read(sources).get("de.example.SortingTest");

        // The examples of the helper are its own, and its sorts() is no second test method of SortingTest with that name, so sorts() keeps its annotation.
        assertThat(sortingTest.testCases()).containsExactly("sorts", "sortsManyElements");
        assertThat(sortingTest.overloaded()).isEmpty();
        assertThat(sortingTest.entries()).isEqualTo(Map.of("de.example.SortingTest#sorts", "Stress.yaml", "de.example.SortingTest#sortsManyElements", "SecurityPolicy.yaml"));
        // The helper has no test cases to assign.
        var helper = new SandboxTestStructureDTO.TestClassDTO("de.example.Samples", List.of(), false, false, List.of(), List.of(), List.of());
        var testClass = new SandboxTestStructureDTO.TestClassDTO("de.example.SortingTest", sortingTest.testCases(), true, false, List.of(), List.of(), List.of());
        assertThat(PolicyAssignments.testStructure(sources).testClasses()).containsExactly(helper, testClass);
    }

    @Test
    void listsATestClassWithoutAPolicyWithItsTestsAsOneThatCannotBeAssigned() {
        String unconfigured = SORTING_TEST.replace("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n", "");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", unconfigured);

        assertThat(PolicyAssignments.testStructure(sources).testClasses()).containsExactly(
                new SandboxTestStructureDTO.TestClassDTO("de.example.SortingTest", List.of("sorts", "sortsManyElements"), false, false, List.of(), List.of(), List.of()));
    }

    @Test
    void aTestMethodOfAComposedTestAnnotationKeepsTheClassPolicyNextToOneWithItsOwn() {
        // sorts() is a test through an annotation type of the repository that carries @Test; sortsManyElements() has a policy of its own.
        String sortingTest = SORTING_TEST.replace("    @Test\n    public void sorts()", "    @SortingCase\n    public void sorts()")
                .replace("    @Test\n    public void sortsManyElements()", "    @Test\n    @de.tum.cit.ase.ares.api.Policy(\"Stress.yaml\")\n    public void sortsManyElements()");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", sortingTest, "test/de/example/SortingCase.java",
                "package de.example;\n\n@org.junit.jupiter.api.Test\n@interface SortingCase {\n}\n");

        assertThat(PolicyAssignments.assignedTestsByPolicy(sources))
                .isEqualTo(Map.of("SecurityPolicy.yaml", List.of("de.example.SortingTest#sorts"), "Stress.yaml", List.of("de.example.SortingTest#sortsManyElements")));
        assertThat(PolicyAssignments.testStructure(sources).testClasses()).filteredOn(testClass -> testClass.qualifiedName().equals("de.example.SortingTest")).singleElement()
                .satisfies(testClass -> assertThat(testClass.testCases()).containsExactly("sorts", "sortsManyElements"));
    }

    @Test
    void aPolicyTypeOfTheOwnPackageInAnotherFileIsNoAresAnnotationOfATestMethod() {
        // The method annotation binds to de.example.Policy, not to the Ares one of the wildcard import (JLS 6.4.1), so the class policy applies to sorts().
        String sortingTest = SORTING_TEST.replace("import org.junit.jupiter.api.Test;", "import org.junit.jupiter.api.Test;\n\nimport de.tum.cit.ase.ares.api.*;")
                .replace("    @Test\n    public void sorts()", "    @Policy(activated = false)\n    @Test\n    public void sorts()");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", sortingTest, "test/de/example/Policy.java",
                "package de.example;\n\n@interface Policy {\n    boolean activated();\n}\n");

        assertThat(PolicyAssignments.assignedTestsByPolicy(sources)).isEqualTo(Map.of("SecurityPolicy.yaml", List.of("de.example.SortingTest")));
        assertThat(PolicyAssignments.testStructure(sources).testClasses()).filteredOn(testClass -> testClass.qualifiedName().equals("de.example.SortingTest")).singleElement()
                .satisfies(testClass -> assertThat(testClass.fixedCases()).isEmpty());
    }

    @Test
    void aNameThatSeveralInheritedTestsShareIsOverriddenOnlyIfEachOfThemIs() {
        String parameterized = "    @org.junit.jupiter.params.ParameterizedTest\n    public void sorts(int size) {\n    }\n\n    @Test\n    public void sortsManyElements()";
        String overloads = SORTING_TEST.replace("    @Test\n    public void sortsManyElements()", parameterized);
        String one = "\n    @Test\n    @Override\n    public void sorts() {\n    }\n";
        String both = one + "\n    @Override\n    public void sorts(int size) {\n    }\n";
        Map<String, String> overridingOne = Map.of("test/de/example/SortingTest.java", overloads, "test/de/example/MoreSortingTest.java", subclass(one));
        Map<String, String> overridingBoth = Map.of("test/de/example/SortingTest.java", overloads, "test/de/example/MoreSortingTest.java", subclass(both));

        PolicyAssignments.TestClass overridesOne = PolicyAssignments.read(overridingOne).get("de.example.MoreSortingTest");
        PolicyAssignments.TestClass overridesBoth = PolicyAssignments.read(overridingBoth).get("de.example.MoreSortingTest");

        // The inherited sorts(int) still runs next to the override of sorts(), so the name is shared; with both overridden, sorts() is a test case of its own.
        assertThat(overridesOne.overloaded()).containsExactly("sorts");
        assertThat(overridesBoth.overloaded()).isEmpty();
        assertThat(overridesBoth.inheritedTests()).containsExactly("sortsManyElements");
    }

    @Test
    void differentSpellingsOfThePathOfOnePolicyFileAreOnePolicy() {
        String spelledOtherwise = "    @de.tum.cit.ase.ares.api.Policy(value = \"./test/../SecurityPolicy.yaml\")\n    @Test\n    public void sorts()";
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", SORTING_TEST.replace("    @Test\n    public void sorts()", spelledOtherwise));

        // An annotation gives its policy path in normalized form, so the annotation of sorts() names the policy of its class and overrides nothing.
        assertThat(PolicyAssignments.assignedTestsByPolicy(sources)).containsExactly(Map.entry("SecurityPolicy.yaml", List.of("de.example.SortingTest")));
    }

    @Test
    void refusesToAssignTheTestCasesOfAClassWhoseSourceIsNoFileOfTheRepository(@TempDir Path repository) {
        // A plan for a source that is gone would otherwise commit the policy files while the class keeps naming its old policy.
        PolicyAssignments.TestClass missing = new PolicyAssignments.TestClass("de.example.SortingTest", "test/de/example/SortingTest.java", true, "Stress.yaml", Map.of(), Set.of(),
                Set.of(), Set.of(), List.of("sorts"), Set.of(), Set.of());

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> PolicyAssignments.assignTestCases(repository, List.of(missing)))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("sandboxPolicyTestSourceNotRewritable"));
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void listsVeryManyTestClassesOfOneFileQuickly() {
        // The tests of all classes come from one analysis of the file, which is not read again for each class.
        StringBuilder source = new StringBuilder("package de.example;\n\nimport org.junit.jupiter.api.Test;\n\n");
        for (int index = 0; index < 4_000; index++) {
            source.append("class Sorting").append(index).append("Test {\n    @Test\n    void sorts() {\n    }\n}\n");
        }

        SandboxTestStructureDTO structure = PolicyAssignments.testStructure(Map.of("test/de/example/SortingTests.java", source.toString()));

        assertThat(structure.testClasses()).hasSize(4_000).allSatisfy(testClass -> assertThat(testClass.testCases()).containsExactly("sorts"));
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void findsTheInheritedTestsOfALargeClassQuickly() {
        // The methods of the subclass are looked up by their signature, not compared one by one with each test of the superclass.
        StringBuilder tests = new StringBuilder();
        StringBuilder methods = new StringBuilder("    void sorts0() {\n    }\n");
        for (int index = 0; index < 30_000; index++) {
            tests.append("@Test void sorts").append(index).append("() {}\n");
            methods.append("void helps").append(index).append("() {}\n");
        }
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java",
                "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nclass SortingTest {\n" + tests + "}\n", "test/de/example/MoreSortingTest.java",
                subclass(methods.toString()));

        assertThat(PolicyAssignments.read(sources).get("de.example.MoreSortingTest").inheritedTests()).hasSize(29_999).doesNotContain("sorts0").contains("sorts1");
    }
}
