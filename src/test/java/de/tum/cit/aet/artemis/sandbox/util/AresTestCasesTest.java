package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Tests that {@link AresTestCases} finds the test methods of a test class without compiling it.
 */
class AresTestCasesTest {

    private static Map<Integer, AresTestCases.TestSignature> signatures(String source) {
        String masked = AresPolicyAnnotations.mask(source);
        return AresTestCases.testSignatures(masked, JavaSourceIndex.of(masked));
    }

    private static Map<Integer, AresTestCases.TestSignature> methodSignatures(String source) {
        String masked = AresPolicyAnnotations.mask(source);
        return AresTestCases.methodSignatures(masked, JavaSourceIndex.of(masked));
    }

    private static final String TEST_CLASS = """
            package de.example;

            import org.junit.jupiter.api.Test;
            import org.junit.jupiter.params.ParameterizedTest;

            @de.tum.cit.ase.ares.api.jupiter.Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class SortingTest {

                // @Test void commentedOut() {}
                private final String text = "@Test void inAString() {}";

                @Test
                void testBubbleSort() {
                }

                @org.junit.jupiter.api.Test
                @org.junit.jupiter.api.DisplayName("Merge sort (big lists)")
                @Timeout(value = 5)
                public void testMergeSort() throws Exception {
                }

                @ParameterizedTest
                @ValueSource(ints = { 1, 2 })
                <T> void testWithParameter(int size) {
                }

                @de.tum.cit.ase.ares.api.jupiter.HiddenTest
                @StrictTimeout(1)
                java.util.List<String> testHidden() {
                    return null;
                }

                private void helper() {
                }
            }
            """;

    @Test
    void findsTheTestMethodsInTheOrderOfTheSource() {
        assertThat(AresTestCases.testCases(TEST_CLASS, "SortingTest")).containsExactly("testBubbleSort", "testMergeSort", "testWithParameter", "testHidden");
    }

    @Test
    void listsEveryTestClassWithItsTestCasesAndTheOtherClassesAsHelpers() {
        String helper = "package de.example;\n\nclass SortingTestUtils {\n}\n";

        SandboxTestStructureDTO structure = PolicyAssignments
                .testStructure(Map.of("test/de/example/SortingTest.java", TEST_CLASS, "test/de/example/SortingTestUtils.java", helper));

        assertThat(structure.testClasses()).containsExactly(
                new SandboxTestStructureDTO.TestClassDTO("de.example.SortingTest", List.of("testBubbleSort", "testMergeSort", "testWithParameter", "testHidden"), true, false,
                        List.of(), List.of(), List.of()),
                new SandboxTestStructureDTO.TestClassDTO("de.example.SortingTestUtils", List.of(), false, false, List.of(), List.of(), List.of()));
    }

    @Test
    void findsTheFirstTestAnnotationOfEachTestMethod() {
        assertThat(AresTestCases.testAnnotationOffsets(TEST_CLASS, "SortingTest")).containsEntry("testBubbleSort", TEST_CLASS.indexOf("@Test\n    void testBubbleSort"))
                .containsEntry("testMergeSort", TEST_CLASS.indexOf("@org.junit.jupiter.api.Test"));
    }

    @Test
    void readsCompleteMethodNamesAndFindsOverloadedTestCases() {
        String source = """
                class PrüfungTest {

                    @Test
                    void prüfe() {
                    }

                    @Test
                    void sortiereÜ() {
                    }

                    @Test
                    @Tag("slow")
                    void check() {
                    }

                    @ParameterizedTest
                    void check(int value) {
                    }
                }
                """;

        assertThat(AresTestCases.testCases(source, "PrüfungTest")).containsExactly("prüfe", "sortiereÜ", "check");
        assertThat(AresTestCases.overloadedTestCases(source, "PrüfungTest")).containsExactly("check");
    }

    @Test
    void readsTheSignaturesThatDecideWhetherASubclassOverridesATestMethod() {
        String source = """
                import java.util.List;

                class SortingTest {

                    @Test
                    void check() {
                    }

                    @ParameterizedTest
                    @ValueSource(ints = { 1, 2 })
                    protected void check(@AggregateWith(Sizes.class) final java.util.Map<String, List<Integer>> sizes, int values[], String... names) {
                    }

                    public @Test void sorts(List<String> values) {
                    }

                    protected @ValueSource(ints = { 1 }) @ParameterizedTest void sizes(int size) {
                    }
                }
                """;

        AresTestCases.TestSignature check = new AresTestCases.TestSignature("check", "check()", false, Set.of());
        // java starts a package, which a member type named java in scope of a class would change, like an import.
        AresTestCases.TestSignature overload = new AresTestCases.TestSignature("check", "check(java.util.Map,int[],?String[])", true, Set.of("java"));
        // List is resolved only through its import, which a member type inherited by a subclass would shadow.
        AresTestCases.TestSignature sorts = new AresTestCases.TestSignature("sorts", "sorts(java.util.List)", true, Set.of("List"), List.of(), "sorts(!List=java.util.List!)");
        // The braces in the arguments of an annotation end no member, so the modifier before it still counts.
        AresTestCases.TestSignature sizes = new AresTestCases.TestSignature("sizes", "sizes(int)", true, Set.of());
        assertThat(signatures(source).values()).containsExactlyInAnyOrder(check, overload, sorts, sizes);
    }

    @Test
    void aDottedNameWhoseFirstNameAnImportGivesATypeIsResolved() {
        String source = """
                import models.outer;

                class SortingTest {

                    @Test
                    public void runs(outer.Inner value) {
                    }

                    @Test
                    public void sorts(java.util.List<String> values) {
                    }
                }
                """;

        // outer is the imported type models.outer, although its name is in lower case like a package, so outer.Inner is models.outer.Inner.
        AresTestCases.TestSignature runs = new AresTestCases.TestSignature("runs", "runs(models.outer.Inner)", true, Set.of("outer"), List.of(),
                "runs(!outer=models.outer!.Inner)");
        AresTestCases.TestSignature sorts = new AresTestCases.TestSignature("sorts", "sorts(java.util.List)", true, Set.of("java"));
        assertThat(signatures(source).values()).containsExactlyInAnyOrder(runs, sorts);
    }

    @Test
    void aLowerCaseNameStartsAPackageOnlyIfNoTypeOfTheFileInScopeHasIt() {
        String source = """
                class SortingTest {

                    @Test
                    public void runs(a.Inner value) {
                    }

                    static class Nested {

                        static class a {

                            static class Inner {
                            }
                        }

                        @Test
                        public void runs(a.Inner value) {
                        }
                    }
                }
                """;

        // In SortingTest, a.Inner is the type Inner of the package a, which an inherited member type a would change. In Nested, the member type a shadows the
        // package, so a.Inner names a type of the file, not the package a.
        AresTestCases.TestSignature inPackage = new AresTestCases.TestSignature("runs", "runs(a.Inner)", true, Set.of("a"));
        AresTestCases.TestSignature memberType = new AresTestCases.TestSignature("runs", "runs(?a.Inner)", true, Set.of());
        assertThat(signatures(source).values()).containsExactlyInAnyOrder(inPackage, memberType);
    }

    @Test
    void findsTestMethodsBehindAnnotationsWithNamesOutsideAscii() {
        String source = """
                class SortingTest {

                    @Test
                    @Größe @dé.Ä(1)
                    void sorts() {
                    }
                }
                """;

        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("sorts");
    }

    @ParameterizedTest
    @ValueSource(strings = { "int[][] values", "int values[][]", "int values[] []", "int[] values []" })
    void readsArrayDimensionsAfterTheNameAlsoWithWhitespaceBetweenThem(String parameter) {
        String source = "class SortingTest {\n\n    @Test\n    void runs(" + parameter + ") {\n    }\n}\n";

        assertThat(signatures(source).values()).extracting(AresTestCases.TestSignature::text).containsExactly("runs(int[][])");
    }

    @Test
    void offersOnlyTheTestMethodsOfTheClassItselfAndNotThoseOfANestedGroup() {
        String source = """
                class SortingTest {

                    @net.jqwik.api.Example
                    void runs() {
                    }

                    @net.jqwik.api.Group
                    class Edges {

                        @net.jqwik.api.Example
                        void sorts() {
                        }
                    }
                }
                """;

        // A @Policy on the method of the group would not be accepted, so it is no test case to assign.
        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("runs");
        assertThat(AresTestCases.testAnnotationOffsets(source, "SortingTest")).containsOnlyKeys("runs");
        // Its tests follow the class annotation all the same.
        assertThat(AresTestCases.hasNestedTests(source, "SortingTest", AresTestSources.RepositoryTypes.NONE)).isTrue();
        assertThat(AresTestCases.hasNestedTests(source.replace("@net.jqwik.api.Example\n        void sorts", "void sorts"), "SortingTest", AresTestSources.RepositoryTypes.NONE))
                .isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { """
            class SortingTest {

                @org.junit.jupiter.api.Test
                void sorts() {
                }

                private static Object fixture() {
                    class Fixture {

                        @net.jqwik.api.Example
                        void example() {
                        }
                    }
                    return new Fixture();
                }
            }
            """, """
            class SortingTest {

                @org.junit.jupiter.api.Test
                void sorts() {
                }

                private final Object fixture = new Object() {

                    @net.jqwik.api.Example
                    void example() {
                    }
                };
            }
            """, """
            class SortingTest {

                @org.junit.jupiter.api.Test
                void sorts() {
                }

                static class Helpers {

                    void fixture() {
                        Runnable runnable = new Runnable() {

                            @net.jqwik.api.Example
                            public void run() {
                            }
                        };
                    }
                }
            }
            """ })
    void countsNoTestOfALocalOrAnonymousTypeAsANestedTest(String source) {
        // A local or anonymous type is no group whose tests run with the class, so the tests of the class keep their own policies.
        assertThat(AresTestCases.hasNestedTests(source, "SortingTest", AresTestSources.RepositoryTypes.NONE)).isFalse();
        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("sorts");
    }

    @Test
    void countsTheTestsOfAGroupInAGroupAsNestedTests() {
        String source = """
                class SortingTest {

                    @net.jqwik.api.Group
                    class Edges {

                        @net.jqwik.api.Group
                        class Empty {

                            @net.jqwik.api.Example
                            void sorts() {
                            }
                        }
                    }
                }
                """;

        assertThat(AresTestCases.hasNestedTests(source, "SortingTest", AresTestSources.RepositoryTypes.NONE)).isTrue();
    }

    @Test
    void countsTheTestsOfAGroupWithABraceInAnAnnotationOfItsHeaderAsNestedTests() {
        String source = """
                class SortingTest {

                    @org.junit.jupiter.api.Test
                    void sorts() {
                    }

                    @net.jqwik.api.Group
                    class Edges implements @Tagged({"edge"}) Marker {

                        @net.jqwik.api.Example
                        void sortsNothing() {
                        }
                    }
                }
                """;

        // The braces of the annotation argument are no body, so the group is still found as a member type whose tests run with the class.
        assertThat(AresTestCases.hasNestedTests(source, "SortingTest", AresTestSources.RepositoryTypes.NONE)).isTrue();
        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("sorts");
    }

    @Test
    void offersOnlyTheTestMethodsOfTheNamedTopLevelType() {
        String source = """
                class SortingTest {

                    @org.junit.jupiter.api.Test
                    void sorts() {
                    }
                }

                class Samples {

                    @net.jqwik.api.Example
                    void sample() {
                    }

                    @net.jqwik.api.Example
                    void sorts() {
                    }
                }
                """;

        // The examples of the helper are its own test cases, and its sorts() is no second test method of SortingTest with that name.
        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("sorts");
        assertThat(AresTestCases.overloadedTestCases(source, "SortingTest")).isEmpty();
        assertThat(AresTestCases.testAnnotationOffsets(source, "SortingTest")).containsExactly(Map.entry("sorts", source.indexOf("@org.junit.jupiter.api.Test")));
        assertThat(AresTestCases.testCases(source, "Samples")).containsExactly("sample", "sorts");
        assertThat(AresTestCases.testCases(source, "Missing")).isEmpty();
    }

    @Test
    void anExplicitReceiverParameterIsNoPartOfTheSignature() {
        String source = """
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;
                import java.util.Date;

                class SortingTest {

                    // Only a type annotation may annotate the receiver.
                    @Target(ElementType.TYPE_USE)
                    @interface Checked {
                    }

                    @Test
                    public void runs(@Checked SortingTest this, Date date) {
                    }
                }
                """;

        AresTestCases.TestSignature runs = new AresTestCases.TestSignature("runs", "runs(java.util.Date)", true, Set.of("Date"), List.of(), "runs(!Date=java.util.Date!)");
        assertThat(signatures(source).values()).containsExactly(runs);
    }

    @Test
    void ignoresAnnotationsWhoseNameOnlyStartsWithTheNameOfATestAnnotation() {
        String source = """
                class SortingTest {

                    @example.Test$Tag
                    void helper() {
                    }

                    @Testing
                    void otherHelper() {
                    }

                    @org.junit.jupiter.api.Test
                    void sorts() {
                    }
                }
                """;

        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("sorts");
    }

    @ParameterizedTest
    @ValueSource(strings = { "import example.metadata.Test;", "import static example.Markers.Test;" })
    void aTestAnnotationThatAnImportGivesToAnotherTypeMarksNoTest(String testImport) {
        String source = testImport + """


                class SortingTest {

                    @Test
                    void helper() {
                    }

                    @org.junit.jupiter.api.Test
                    void sorts() {
                    }
                }
                """;

        // The single-static import binds Test to the member type example.Markers.Test, like a single-type import.
        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("sorts");
    }

    @Test
    void readsTheTypesOfParametersWrittenWithoutOptionalWhitespace() {
        String source = "class SortingTest<T > {\n\n    @Test\n    void runs(T value) {\n    }\n\n    @Test\n    void sorts(java.util.List<String>values) {\n    }\n}\n";

        // The type parameter erases to Object also with whitespace before >, and the name may follow the type arguments directly.
        assertThat(signatures(source).values()).extracting(AresTestCases.TestSignature::text).containsExactlyInAnyOrder("runs(java.lang.Object)", "sorts(java.util.List)");
    }

    @Test
    void findsTheDeclarationsOfAllMethodsButNoCalls() {
        String source = """
                package de.example;

                abstract class SortingTest {

                    private final int size = compute(2);

                    private final Runnable sorter = () -> sortAll(1);

                    @Test
                    void sorts() {
                        helper(1);
                        if (size > 0) {
                            return;
                        }
                    }

                    public void sorts(int size) throws Exception {
                        Object shape = new Point(1, 2);
                        if (shape instanceof Point(int x, int y)) {
                            throw new IllegalStateException(String.valueOf(x + y));
                        }
                    }

                    protected abstract java.util.List<String> names(String prefix);

                    int[] values() {
                        return compute(size);
                    }

                    private static <T> T first(java.util.List<T> list) {
                        return list.getFirst();
                    }
                }
                """;

        Map<Integer, AresTestCases.TestSignature> signatures = methodSignatures(source);

        assertThat(signatures.values()).extracting(AresTestCases.TestSignature::text).containsExactlyInAnyOrder("sorts()", "sorts(int)", "names(?String)", "values()",
                "first(java.util.List)");
    }

    @Test
    void aConstructorAndTheHeaderOfARecordDeclareNoMethod() {
        String source = """
                class Check extends Base {

                    public Check() {
                    }

                    @Deprecated
                    protected <T> Check(T value) {
                    }

                    public void Check(int size) {
                    }

                    protected record Point(int x, int y) {
                    }

                    java.util.List<String> names()[] {
                        return null;
                    }

                    DynamicTest checks() [] throws Exception {
                        return null;
                    }

                    DynamicTest annotatedChecks() @Checked [] {
                        return null;
                    }

                    DynamicTest qualifiedChecks() @de.example.Checked(level = 1) [] @Other [] {
                        return null;
                    }
                }
                """;

        Map<Integer, AresTestCases.TestSignature> signatures = methodSignatures(source);

        // A constructor has no return type and overrides nothing, while a method may have the name of its class. The dimensions of the array a method returns
        // may follow its parameters, also with type annotations.
        assertThat(signatures.values()).extracting(AresTestCases.TestSignature::text).containsExactlyInAnyOrder("Check(int)", "names()", "checks()", "annotatedChecks()",
                "qualifiedChecks()");
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAMethodWithVeryManyUsesOfAComposedTestAnnotationQuickly() {
        // Every use of the repeatable composed annotation leads to the same method, so the run of annotations is read once, not again for each of them.
        String annotations = "@SortingCase ".repeat(35_000);
        String source = "package de.example;\n\nclass SortingTest {\n\n" + annotations + "    void sorts() {\n    }\n\n" + annotations + "    class Nested {\n    }\n}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);
        String masked = AresPolicyAnnotations.mask(source);

        assertThat(AresTestCases.testCases(source, "SortingTest", new AresTestSources.RepositoryTypes(Set.of(), Set.of("SortingCase")))).containsExactly("sorts");
        assertThat(AresTestCases.testSignatures(masked, JavaSourceIndex.of(masked), new AresTestSources.RepositoryTypes(Set.of(), Set.of("SortingCase"))).values())
                .extracting(AresTestCases.TestSignature::text).containsExactly("sorts()");
    }

    @Test
    void aBoundIsReadInTheScopeThatDeclaresItsTypeVariable() {
        // T of the class has the bound U of the class, which a type variable U of the method does not shadow, so runs(T) takes a Number.
        String source = "package de.example;\n\nclass Parent<U extends Number, T extends U> {\n\n    @org.junit.jupiter.api.Test\n"
                + "    <U extends java.util.Date> void runs(T value) {\n    }\n}\n";
        String masked = AresPolicyAnnotations.mask(source);

        assertThat(AresTestCases.testSignatures(masked, JavaSourceIndex.of(masked)).values()).extracting(AresTestCases.TestSignature::text).containsExactly("runs(?Number)");
    }

    @Test
    void aTypeOfThePackageShadowsATestAnnotationOfAWildcardImport() {
        // de.example.Test of another file shadows the Test of the wildcard import, so helper is no test; the fully qualified annotation still is one.
        String source = "package de.example;\n\nimport org.junit.jupiter.api.*;\n\nclass SortingTest {\n\n    @Test\n    void helper() {\n    }\n\n"
                + "    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n}\n";
        AresTestSources.RepositoryTypes shadowing = new AresTestSources.RepositoryTypes(Set.of("de.example.Test"), Set.of());

        assertThat(AresTestCases.testCases(source, "SortingTest", shadowing)).containsExactly("sorts");
        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("helper", "sorts");
    }
}
