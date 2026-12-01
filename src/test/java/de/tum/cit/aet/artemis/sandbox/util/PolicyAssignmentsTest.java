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
}
