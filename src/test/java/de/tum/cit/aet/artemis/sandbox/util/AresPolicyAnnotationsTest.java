package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;

/**
 * Tests that {@link AresPolicyAnnotations} rewrites exactly the Ares {@code @Policy} annotations of a source file, and only their activation flag.
 */
class AresPolicyAnnotationsTest {

    private static final String TEST_CLASS = """
            package de.example;

            import de.tum.cit.ase.ares.api.Policy;
            import de.tum.cit.ase.ares.api.jupiter.Public;
            import org.junit.jupiter.api.Test;

            @Public
            @Policy(value = "SecurityPolicy.yaml", withinPath = "test")
            class SortingTest {

                @Test
                void testBubbleSort() {
                }

                @Policy(value = "Old.yaml", withinPath = "test")
                @Test
                void testMergeSort() {
                }

                @Test
                void testQuickSort() {
                }
            }
            """;

    /**
     * @return whether the source contains an Ares {@code @Policy} annotation that switches enforcement off
     */
    private static boolean isDeactivated(String source) {
        return AresPolicyAnnotations.find(source).stream().anyMatch(annotation -> !annotation.isActivated());
    }

    private static String source(String imports, String annotation) {
        return "package de.example;\n\n" + imports + "\n" + annotation + "\nclass SortingTest {\n}\n";
    }

    @ParameterizedTest
    @ValueSource(strings = { "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")", "@de.tum.cit.ase.ares.api.Policy(value = (\"SecurityPolicy.yaml\"))",
            "@de.tum.cit.ase.ares.api.Policy(value = \"a, b)\", withinPath = \"test\")", "@de.tum.cit.ase.ares.api.Policy(value = \"\"\"\n        x)\n        \"\"\")",
            "@de.tum.cit.ase.ares.api.Policy", "@de.tum.cit.ase.ares.api.Policy(/* policy file */ value = \"SecurityPolicy.yaml\")",
            "@de.tum.cit.ase.ares.api.Policy(value /* policy file */ = /* yaml */ \"SecurityPolicy.yaml\", /* scope */ withinPath = \"test\" /* tests */)",
            "@de.tum.cit.ase.ares.api.Policy(// policy file\n        value = \"SecurityPolicy.yaml\")", "@ de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")",
            "@/* Ares */ de . tum.cit.ase.ares.api.Policy", "@de.tum.cit.ase.ares.api.Policy /* course policy */ (value = \"SecurityPolicy.yaml\")" })
    void switchingOffAndOnRestoresTheAnnotationExactly(String annotation) {
        String original = source("", annotation);

        String deactivated = AresPolicyAnnotations.setActive(original, false);
        assertThat(isDeactivated(deactivated)).isTrue();
        assertThat(AresPolicyAnnotations.setActive(deactivated, false)).isEqualTo(deactivated);

        assertThat(AresPolicyAnnotations.setActive(deactivated, true)).isEqualTo(original);
    }

    @Test
    void keepsACommentBeforeTheArgumentListWhenTheLastArgumentIsRemoved() {
        String deactivated = source("", "@de.tum.cit.ase.ares.api.Policy // course policy\n(activated = false) @SuppressWarnings(\"unused\")");

        // Without the parentheses, the line comment would swallow the annotation after them.
        assertThat(AresPolicyAnnotations.setActive(deactivated, true)).contains("@de.tum.cit.ase.ares.api.Policy // course policy\n() @SuppressWarnings(\"unused\")");
    }

    @Test
    void findsTheAnnotationBelowALineCommentInAFileWithCarriageReturnLineEndings() {
        String source = "package de.example;\r\r// The policy of the sorting tests\r@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\rclass SortingTest {\r}\r";

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml"));
        assertThat(AresPolicyAnnotations.mask(source)).hasSameSizeAs(source).contains("\r@de.tum.cit.ase.ares.api.Policy(value = \"                   \")\r");
    }

    @Test
    void addsTheFlagAfterAParenthesizedValue() {
        String deactivated = AresPolicyAnnotations.setActive(source("", "@de.tum.cit.ase.ares.api.Policy(value = (\"SecurityPolicy.yaml\"))"), false);

        assertThat(deactivated).contains("@de.tum.cit.ase.ares.api.Policy(value = (\"SecurityPolicy.yaml\"), activated = false)");
    }

    @Test
    void readsArgumentsBehindComments() {
        String deactivated = AresPolicyAnnotations.setActive(source("", "@de.tum.cit.ase.ares.api.Policy(/* policy file */ value = \"SecurityPolicy.yaml\")"), false);

        assertThat(deactivated).contains("@de.tum.cit.ase.ares.api.Policy(/* policy file */ value = \"SecurityPolicy.yaml\", activated = false)");
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(deactivated).getFirst();
        assertThat(annotation.isActivated()).isFalse();
        assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml");

        AresPolicyAnnotations.Annotation commentedFlag = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy(activated = /* off */ false)")).getFirst();
        assertThat(commentedFlag.isActivated()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "activated = (false)", "activated = ( /* off */ (false) )" })
    void recognizesAParenthesizedFlag(String flag) {
        String original = source("", "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", " + flag + ")");

        assertThat(isDeactivated(original)).isTrue();
        assertThat(AresPolicyAnnotations.setActive(original, false)).isEqualTo(original);
        assertThat(AresPolicyAnnotations.setActive(original, true)).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")").doesNotContain("activated");
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsPoliciesNestedInTheArgumentsOfAPolicyQuickly() {
        // A policy in the arguments of another one annotates no type, so the arguments are read once, not again for every policy in them.
        String nested = "@de.tum.cit.ase.ares.api.Policy(".repeat(30_000) + "\"SecurityPolicy.yaml\"" + ")".repeat(30_000);
        String source = source("", nested);
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> assertThat(annotation.isEvaluable()).isFalse());
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsADeeplyParenthesizedArgumentQuickly() {
        // The parentheses around the flag are matched once, not again for every pair that encloses it.
        String flag = "(".repeat(200_000) + "false" + ")".repeat(200_000);
        String source = source("", "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = " + flag + ")");
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> {
            assertThat(annotation.isEvaluable()).isTrue();
            assertThat(annotation.isActivated()).isFalse();
            assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml");
        });
        // Parentheses that do not enclose the whole expression stay.
        String grouped = source("", "@de.tum.cit.ase.ares.api.Policy(activated = ((false) || (true)))");
        assertThat(AresPolicyAnnotations.find(grouped)).singleElement().satisfies(annotation -> assertThat(annotation.isEvaluable()).isFalse());
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsANamedArgumentWithALongLiteralQuickly() {
        // The content of the literal is masked as whitespace, which is not tried as the end of the argument at every offset.
        String path = "a".repeat(500_000) + ".yaml";
        String source = source("", "@de.tum.cit.ase.ares.api.Policy(value = \"" + path + "\", activated = false)");
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> {
            assertThat(annotation.policyPath()).contains(path);
            assertThat(annotation.isActivated()).isFalse();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "\"SecurityPolicy.yaml\"", "\"./SecurityPolicy.yaml\"", "(\"test/../SecurityPolicy.yaml\")", "\"././SecurityPolicy.yaml\"" })
    void normalizesThePolicyPathRelativeToTheRepositoryRoot(String value) {
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy(value = " + value + ")")).getFirst();

        assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml");
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "(\"SecurityPolicy.yaml\")", "(value = (\"SecurityPolicy.yaml\"))", "(value = /* file */ \"SecurityPolicy.yaml\", activated = (false))",
            "(activated = true)", "(value = \"SecurityPolicy.yaml\", withinPath = \"src\" + \"/main\")" })
    void evaluatesLiteralArguments(String arguments) {
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy" + arguments)).getFirst();

        assertThat(annotation.isEvaluable()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "(value = \"Security\" + \"Policy.yaml\")", "(activated = !true)", "(value = PolicyFiles.DEFAULT)", "(activated = Flags.OFF)",
            "(value = \"\"\"\n        SecurityPolicy.yaml\"\"\")", "(value = \"Security\\u0050olicy.yaml\")" })
    void doesNotEvaluateOtherExpressions(String arguments) {
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy" + arguments)).getFirst();

        assertThat(annotation.isEvaluable()).isFalse();
    }

    @Test
    void neverAppendsTheFlagBehindALineCommentButKeepsTheComment() {
        String original = source("", "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\" // course-specific policy\n)");
        String deactivated = AresPolicyAnnotations.setActive(original, false);

        // The flag comes before the argument whose line comment ends the list, so the comment neither hides the flag nor gets lost.
        assertThat(deactivated).contains("@de.tum.cit.ase.ares.api.Policy(activated = false, value = \"SecurityPolicy.yaml\" // course-specific policy\n)");
        assertThat(AresPolicyAnnotations.find(deactivated)).singleElement().satisfies(annotation -> assertThat(annotation.isActivated()).isFalse());
        assertThat(AresPolicyAnnotations.setActive(deactivated, true)).isEqualTo(original);
    }

    @Test
    void replacesAnActivatedArgumentWhoseLineCommentEndsTheListInPlace() {
        String original = source("", "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = true // checked by the course\n)");

        String deactivated = AresPolicyAnnotations.setActive(original, false);

        // The flag takes the place of the argument it replaces, with its comment behind it, and is the only activated argument.
        assertThat(deactivated).contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", activated = false // checked by the course\n)");
        assertThat(AresPolicyAnnotations.find(deactivated)).singleElement().satisfies(annotation -> assertThat(annotation.isActivated()).isFalse());
    }

    @Test
    void keepsALineCommentOfAnArgumentBeforeAnother() {
        String original = source("", "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", // course-specific policy\n        activated = true)");

        // The comment after the separator belongs to the next argument; the separator stays before it.
        assertThat(AresPolicyAnnotations.setActive(original, false)).contains("// course-specific policy").contains("activated = false");
    }

    @ParameterizedTest
    @ValueSource(strings = { "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", // keep value comment\n        activated = true)",
            "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\", /* keep value comment */ activated = true)",
            "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\" // first comment\n, // keep value comment\n activated = true)",
            "@de.tum.cit.ase.ares.api.Policy(// keep value comment\n activated = true, value = \"SecurityPolicy.yaml\")",
            "@de.tum.cit.ase.ares.api.Policy(// keep value comment\n activated = true)" })
    void keepsACommentBeforeTheActivatedArgumentWhenTheFlagIsRemoved(String annotation) {
        String original = source("", annotation);

        String deactivated = AresPolicyAnnotations.setActive(original, false);
        String reactivated = AresPolicyAnnotations.setActive(deactivated, true);
        String deactivatedAgain = AresPolicyAnnotations.setActive(reactivated, false);

        // The comment an instructor wrote before the flag survives every toggle, and the annotation stays valid and active, then inactive again.
        String comment = annotation.contains("/*") ? "/* keep value comment */" : "// keep value comment";
        assertThat(List.of(deactivated, reactivated, deactivatedAgain)).allSatisfy(text -> assertThat(text).contains(comment));
        assertThat(AresPolicyAnnotations.find(reactivated)).singleElement().satisfies(found -> {
            assertThat(found.isActivated()).isTrue();
            assertThat(found.arguments()).doesNotContainKey("activated");
            if (annotation.contains("value = ")) {
                assertThat(found.policyPath()).contains("SecurityPolicy.yaml");
            }
        });
        assertThat(AresPolicyAnnotations.find(deactivatedAgain)).singleElement().satisfies(found -> assertThat(found.isActivated()).isFalse());
        assertThat(AresPolicyAnnotations.setActive(AresPolicyAnnotations.setActive(deactivatedAgain, true), false)).isEqualTo(deactivatedAgain);
    }

    @Test
    void keepsABlockCommentWithASlashSlashAtTheEndOfAnArgument() {
        String annotation = "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\" /* https://example.org/course */)";

        // The // of the URL lies in the block comment, so it starts no line comment that would comment out the appended flag.
        assertThat(AresPolicyAnnotations.setActive(source("", annotation), false))
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\" /* https://example.org/course */, activated = false)");
        assertThat(AresPolicyAnnotations.setActive(source("", annotation.replace("*/)", "*/ // policy file\n)")), false))
                .contains("@de.tum.cit.ase.ares.api.Policy(activated = false, value = \"SecurityPolicy.yaml\" /* https://example.org/course */ // policy file\n)");
    }

    @ParameterizedTest
    @ValueSource(strings = { "public@Policy(\"SecurityPolicy.yaml\")", "@SuppressWarnings(\"unused\")@Policy(\"SecurityPolicy.yaml\")" })
    void rewritesAPolicyRightAfterAModifierOrAnotherAnnotation(String annotation) {
        String deactivated = AresPolicyAnnotations.setActive(source("import de.tum.cit.ase.ares.api.Policy;", annotation), false);

        // Java needs no whitespace before an @, so the annotation is the imported Ares one.
        assertThat(deactivated).contains("@Policy(value = \"SecurityPolicy.yaml\", activated = false)");
        assertThat(isDeactivated(deactivated)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "import de.tum.cit.ase.ares.api.Policy;", "import de.tum.cit.ase.ares.api.*;", "import de.tum.cit.ase.ares.api . Policy;",
            "import de . tum.cit.ase.ares.api /* Ares */ . *;" })
    void rewritesTheSimpleNameIfItRefersToAres(String imports) {
        String deactivated = AresPolicyAnnotations.setActive(source(imports, "@Policy(\"SecurityPolicy.yaml\")"), false);

        assertThat(deactivated).contains("@Policy(value = \"SecurityPolicy.yaml\", activated = false)");
        assertThat(isDeactivated(deactivated)).isTrue();
        assertThat(AresPolicyAnnotations.setActive(deactivated, true)).contains("@Policy(value = \"SecurityPolicy.yaml\")").doesNotContain("activated");
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "import org.example.Policy;", "import de.tum.cit.ase.ares.api.*;\nimport org.example.Policy;",
            "import de.tum.cit.ase.ares.api.*;\nimport com.bücher.Policy;", "import de.tum.cit.ase.ares.api.*;\nimport static org.example.Annotations.Policy;" })
    void keepsOtherPolicyAnnotationsUntouched(String imports) {
        String original = source(imports, "@Policy(activated = false)");

        assertThat(AresPolicyAnnotations.setActive(original, true)).isEqualTo(original);
        assertThat(isDeactivated(original)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "@Policy$Tag(\"metadata\")", "@PolicyÜ(\"metadata\")", "@de.tum.cit.ase.ares.api.Policy$Tag(\"metadata\")" })
    void leavesAnAnnotationAloneWhoseNameOnlyStartsWithPolicy(String annotation) {
        String original = source("import de.tum.cit.ase.ares.api.*;", annotation);

        assertThat(AresPolicyAnnotations.setActive(original, false)).isEqualTo(original);
        assertThat(AresPolicyAnnotations.setActive(original, true)).isEqualTo(original);
    }

    @Test
    void leavesAPolicyAnnotationAloneThatTheFileDeclaresItself() {
        // The declared annotation shadows the Ares one that the wildcard import provides, so adding the flag would break the file.
        String original = """
                package de.example;

                import de.tum.cit.ase.ares.api.*;

                @interface Policy {
                    String value();
                }

                @Policy("SecurityPolicy.yaml")
                class SortingTest {
                }
                """;

        assertThat(AresPolicyAnnotations.setActive(original, false)).isEqualTo(original);
        assertThat(isDeactivated(original)).isFalse();
    }

    @Test
    void aNestedPolicyTypeShadowsTheAresAnnotationOnlyWithinItsBody() {
        String original = """
                package de.example;

                import de.tum.cit.ase.ares.api.*;

                @Policy("SecurityPolicy.yaml")
                class SortingTest {

                    static class Helper {

                        @interface Policy {
                            String value();
                        }

                        @Policy("helper")
                        static class Inner {
                        }
                    }
                }
                """;

        // Only the annotation on SortingTest refers to Ares; the one inside Helper refers to Helper.Policy.
        assertThat(AresPolicyAnnotations.find(original)).singleElement().satisfies(annotation -> assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "import de.tum.cit.ase.ares.api.*;|@Policy|0", "import de.tum.cit.ase.ares.api.Policy;|@Policy|1",
            "import de.tum.cit.ase.ares.api.*;|@de.tum.cit.ase.ares.api.Policy|1" })
    void aPolicyTypeOfThePackageShadowsOnlyTheAresPolicyOfAWildcardImport(String importDeclaration, String annotation, int found) {
        String original = "package de.example;\n\n" + importDeclaration + "\n\n" + annotation + "(\"SecurityPolicy.yaml\")\nclass SortingTest {\n}\n";

        assertThat(AresPolicyAnnotations.find(original, true)).hasSize(found);
        assertThat(AresPolicyAnnotations.find(original, false)).hasSize(1);
    }

    @Test
    void ignoresAnnotationsInCommentsAndStrings() {
        String original = """
                package de.example;

                // @de.tum.cit.ase.ares.api.Policy(value = "commented")
                /* @de.tum.cit.ase.ares.api.Policy(activated = false) */
                class SortingTest {
                    String text = "@de.tum.cit.ase.ares.api.Policy(value = \\"string\\")";
                }
                """;

        assertThat(AresPolicyAnnotations.setActive(original, false)).isEqualTo(original);
        assertThat(AresPolicyAnnotations.setActive(original, true)).isEqualTo(original);
        assertThat(isDeactivated(original)).isFalse();
    }

    @Test
    void maskingKeepsEveryOffset() {
        String original = "class A { String s = \"a(b\"; char c = ')'; /* ( */ // )\n}";

        assertThat(AresPolicyAnnotations.mask(original)).hasSameSizeAs(original).doesNotContain("a(b").contains("class A");
    }

    @Test
    void anAnnotationOnAMethodThatIsNoTestIsNotSupported() {
        String helper = "    @Policy(\"Missing.yaml\")\n    void helper() {\n    }\n\n";
        String source = TEST_CLASS.replace("    @Test\n    void testQuickSort()", helper + "    @Test\n    void testQuickSort()");

        AresTestSources.Summary summary = AresTestSources.analyze("test/de/example/SortingTest.java", source);

        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
        assertThat(summary.topLevelTypes().getFirst().methodPolicies()).containsOnlyKeys("testMergeSort");
    }

    @Test
    void anAnnotationOnAMethodThatIsNoTestButSharesTheNameOfOneIsNotSupported() {
        String overload = "    @Policy(\"Q.yaml\")\n    void testQuickSort(int size) {\n    }\n\n";
        String source = TEST_CLASS.replace("    @Test\n    void testQuickSort()", overload + "    @Test\n    void testQuickSort()");

        AresTestSources.Summary summary = AresTestSources.analyze("test/de/example/SortingTest.java", source);

        // Matching by the name alone would give the policy of the helper to the test testQuickSort.
        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
        assertThat(summary.topLevelTypes().getFirst().methodPolicies()).containsOnlyKeys("testMergeSort");
    }

    @Test
    void anAnnotationOnOneOfSeveralTestMethodsWithTheSameNameIsNotSupported() {
        String parameterized = "    @org.junit.jupiter.params.ParameterizedTest\n    @org.junit.jupiter.params.provider.ValueSource(ints = { 1, 2 })\n";
        String overload = "    @Policy(\"B.yaml\")\n    @Test\n    void testQuickSort() {\n    }\n\n" + parameterized + "    void testQuickSort(int size) {\n    }\n";
        String source = TEST_CLASS.replace("    @Test\n    void testQuickSort() {\n    }\n", overload);

        AresTestSources.Summary summary = AresTestSources.analyze("test/de/example/SortingTest.java", source);

        // The entry SortingTest#testQuickSort names both methods, so the editor could not show which of them uses B.yaml.
        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
        assertThat(summary.topLevelTypes().getFirst().methodPolicies()).containsOnlyKeys("testMergeSort");
    }

    @Test
    void onlyTheTestAnnotationsOfJUnitAresAndJqwikMakeATest() {
        String qualified = "    @example.Test\n    void helper() {\n    }\n\n    @org.junit.jupiter.api.Test\n    void qualified() {\n    }\n";
        String source = TEST_CLASS.replace("    @Test\n    void testQuickSort() {\n    }\n", qualified);
        String importedMarker = source.replace("import org.junit.jupiter.api.Test;", "import example.Test;");

        // A marker of another package that is called Test does not make a test, also when the file imports it under its simple name.
        assertThat(AresTestCases.testCases(source, "SortingTest")).containsExactly("testBubbleSort", "testMergeSort", "qualified");
        assertThat(AresTestCases.testCases(importedMarker, "SortingTest")).containsExactly("qualified");
    }

    @ParameterizedTest
    @ValueSource(strings = { "class A { /* ( never closed", "class A { } // ( at the end", "class A { String s = \"( never closed", "class A { String s = \"(\\",
            "class A { /* (\n( */ }" })
    void masksCommentsAndLiteralsThatRunToTheEndOfTheFile(String original) {
        String masked = AresPolicyAnnotations.mask(original);

        assertThat(masked).hasSameSizeAs(original).startsWith("class A {").doesNotContain("(");
    }

    @Test
    void readsTheActivationFlagAndThePolicyPath() {
        AresPolicyAnnotations.Annotation withoutArguments = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy")).getFirst();
        AresPolicyAnnotations.Annotation activated = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy(activated = true)")).getFirst();

        assertThat(withoutArguments.isActivated()).isTrue();
        assertThat(withoutArguments.policyPath()).isEmpty();
        assertThat(activated.isActivated()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "./", "a\u0000b.yaml" })
    void keepsAPolicyPathAsWrittenIfItHasNoNormalizedForm(String path) {
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy(\"" + path + "\")")).getFirst();

        assertThat(annotation.isEvaluable()).isTrue();
        assertThat(annotation.policyPath()).contains(path);
    }

    @ParameterizedTest
    @ValueSource(strings = { "(value = \"SecurityPolicy.yaml\", withinPath = { \"src\", \"test\" })", "(value = \"SecurityPolicy.yaml\", /* nothing else */)" })
    void evaluatesTheArgumentsBesideArraysAndEmptyArguments(String arguments) {
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy" + arguments)).getFirst();

        assertThat(annotation.isEvaluable()).isTrue();
        assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml");
    }

    @ParameterizedTest
    @ValueSource(strings = { "(value = 1)", "(value = \"SecurityPolicy\" + YAML)", "(value = PolicyFiles.NAMES[0])", "(activated = (true) == (false))", "(activated = ( ))",
            "(value = )" })
    void doesNotEvaluateNonLiteralExpressions(String arguments) {
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(source("", "@de.tum.cit.ase.ares.api.Policy" + arguments)).getFirst();

        assertThat(annotation.isEvaluable()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest {\n}\n@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\"",
            "class SortingTest {\n    java.lang.@Policy String name;\n}\n" })
    void findsNoAnnotationThatIsIncompleteOrPartOfATypeName(String body) {
        String original = "package de.example;\n\nimport de.tum.cit.ase.ares.api.*;\n\n" + body;

        assertThat(AresPolicyAnnotations.find(original)).isEmpty();
    }

    @Test
    void findsTheSimpleNameAtTheStartOfTheFile() {
        String original = "@Policy(\"SecurityPolicy.yaml\")\nclass SortingTest {\n}\nimport de.tum.cit.ase.ares.api.Policy;\n";

        assertThat(AresPolicyAnnotations.find(original)).singleElement().satisfies(annotation -> assertThat(annotation.start()).isZero());
    }

    @Test
    void keepsTheNameApartFromATokenThatFollowsTheRemovedArgumentsDirectly() {
        String source = "@de.tum.cit.ase.ares.api.Policy(activated = false)class Example {}";

        assertThat(AresPolicyAnnotations.setActive(source, true)).isEqualTo("@de.tum.cit.ase.ares.api.Policy class Example {}");
        assertThat(AresPolicyAnnotations.setActive("@de.tum.cit.ase.ares.api.Policy(activated = false) class Example {}", true))
                .isEqualTo("@de.tum.cit.ase.ares.api.Policy class Example {}");
    }

    @Test
    void findsAnAnnotationWithoutArgumentsAtTheEndOfTheFile() {
        String original = "package de.example;\n\nclass SortingTest {\n}\n@de.tum.cit.ase.ares.api.Policy  ";

        assertThat(AresPolicyAnnotations.find(original)).singleElement().satisfies(annotation -> assertThat(annotation.arguments()).isEmpty());
    }

    @Test
    void aNestedPolicyTypeDoesNotShadowTheAresAnnotationBeforeOrAfterItsBody() {
        String original = """
                package de.example;

                import de.tum.cit.ase.ares.api.*;

                @Policy("first")
                class SortingTest {

                    static class Helper {

                        void helps() {
                        }

                        @interface Policy {
                            String value();
                        }
                    }
                }

                @Policy("second")
                class OtherTest {
                """;

        assertThat(AresPolicyAnnotations.find(original)).extracting(annotation -> annotation.policyPath().orElseThrow()).containsExactly("first", "second");
    }

    @Test
    void aPolicyTypeInABodyThatIsNeverClosedShadowsTheRestOfTheFile() {
        String original = """
                package de.example;

                import de.tum.cit.ase.ares.api.*;

                class Helper {

                    @interface Policy {
                    }

                    @Policy("helper")
                    void helps() {
                """;

        assertThat(AresPolicyAnnotations.find(original)).isEmpty();
    }

    @Test
    void assigningKeepsTheTokensApartThatAShorterOrRemovedAnnotationSeparated() {
        String source = """
                package de.example;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy("P.yaml")class SortingTest {

                    @org.junit.jupiter.api.Test@de.tum.cit.ase.ares.api.Policy("P.yaml")void runs() {
                    }
                }
                """;

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of(), Set.of());

        assertThat(assigned).contains("@de.tum.cit.ase.ares.api.Policy class SortingTest {").contains("@org.junit.jupiter.api.Test void runs() {");
    }

    @Test
    void keepsTheTokensApartAlsoWhereTheNameBeforeTheRemovedAnnotationEndsWithACharacterOfTwoUnits() {
        // The last letter of the marker lies outside the Basic Multilingual Plane, so it takes two UTF-16 units.
        String marker = "Mark\uD835\uDD2F";
        String source = """
                package de.example;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy("P.yaml")
                class SortingTest {

                    @org.junit.jupiter.api.Test @%s@de.tum.cit.ase.ares.api.Policy("P.yaml")void runs() {
                    }
                }
                """.formatted(marker);

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, "P.yaml", Map.of(), Set.of());

        assertThat(assigned).contains("@" + marker + " void runs() {");
    }

    @Test
    void doesNotCopyAWithinPathThatIsNoStringLiteralIntoAMethodAnnotation() {
        // A constant could mean another field inside the class than at its annotation, e.g. a field of the class instead of a static import.
        String source = TEST_CLASS.replace("@Policy(value = \"SecurityPolicy.yaml\", withinPath = \"test\")", "@Policy(value = \"SecurityPolicy.yaml\", withinPath = ROOT)");
        assertThat(source).isNotEqualTo(TEST_CLASS);

        assertThatExceptionOfType(AresPolicyAnnotations.UncopyableWithinPathException.class)
                .isThrownBy(() -> AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of()));
        // Assigning the class as a whole adds no method annotation.
        assertThat(AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, "Stress.yaml", Map.of(), Set.of())).contains("withinPath = ROOT");
    }

    @Test
    void refusesANewMethodAnnotationWhereAMemberTypeNamedDeShadowsThePackageOfAres() {
        // Inside the class, de of @de.tum.cit.ase.ares.api.Policy refers to the member type, so the annotation would not compile (JLS 6.5.4.1).
        String source = TEST_CLASS.replace("class SortingTest {", "class SortingTest {\n\n    static class de {\n    }\n");
        assertThat(source).isNotEqualTo(TEST_CLASS);

        assertThatExceptionOfType(AresPolicyAnnotations.ShadowedAresPackageException.class)
                .isThrownBy(() -> AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of()));
        // Rewriting only the class annotation adds no fully qualified name.
        assertThat(AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, "Stress.yaml", Map.of(), Set.of())).contains("static class de {");
    }

    @Test
    void refusesANewMethodAnnotationWhereATypeVariableOrAnInheritedTypeNamedDeShadowsThePackageOfAres() {
        String withTypeVariable = TEST_CLASS.replace("class SortingTest {", "class SortingTest<de extends Number> {");
        assertThat(withTypeVariable).isNotEqualTo(TEST_CLASS);
        assertThat(AresPolicyAnnotations.namesTheAresPackage(TEST_CLASS.replace("class SortingTest {", "class SortingTest<T, @Marker(level = (1)) de> {"))).isTrue();
        // A member annotation type named de shadows the package as well.
        String withAnnotationType = TEST_CLASS.replace("class SortingTest {", "class SortingTest {\n\n    @interface de {\n    }\n");
        assertThat(withAnnotationType).isNotEqualTo(TEST_CLASS);
        assertThatExceptionOfType(AresPolicyAnnotations.ShadowedAresPackageException.class)
                .isThrownBy(() -> AresPolicyAnnotations.assign("test/de/example/SortingTest.java", withAnnotationType, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of()));
        assertThatExceptionOfType(AresPolicyAnnotations.ShadowedAresPackageException.class)
                .isThrownBy(() -> AresPolicyAnnotations.assign("test/de/example/SortingTest.java", withTypeVariable, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of()));
        // A superclass in another file can declare the member type, which the source does not show.
        AresTestSources.RepositoryTypes inherited = AresTestSources.RepositoryTypes
                .of(List.of(TEST_CLASS, "package de.example;\n\nclass Base {\n\n    interface de {\n    }\n}\n"));
        assertThat(inherited.shadowsAres()).isTrue();
        assertThatExceptionOfType(AresPolicyAnnotations.ShadowedAresPackageException.class)
                .isThrownBy(() -> AresPolicyAnnotations.assign("test/de/example/SortingTest.java", TEST_CLASS, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of(), inherited));
    }

    @Test
    void refusesANewMethodAnnotationWhereAnImportedTypeNamedDeShadowsThePackageOfAres() {
        for (String imported : List.of("import example.de;", "import static example.Names.de;")) {
            String source = TEST_CLASS.replace("package de.example;\n", "package de.example;\n\n" + imported + "\n");
            assertThat(source).as(imported).isNotEqualTo(TEST_CLASS);
            assertThatExceptionOfType(AresPolicyAnnotations.ShadowedAresPackageException.class).as(imported)
                    .isThrownBy(() -> AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of()));
        }
        // An import of a type whose name only ends with de, or of the types of a package named de, binds no type named de.
        assertThat(AresPolicyAnnotations.namesTheAresPackage(TEST_CLASS.replace("package de.example;\n", "package de.example;\n\nimport example.Code;\nimport example.de.*;\n")))
                .isFalse();
    }

    @Test
    void addsAMethodAnnotationIfOnlyNamesThatStartWithDeAreDeclared() {
        String source = TEST_CLASS.replace("class SortingTest {",
                "class SortingTest<deck extends Number> {\n\n    static class decimal {\n    }\n\n    java.util.Map<String, deque> map;\n");
        assertThat(source).isNotEqualTo(TEST_CLASS);
        assertThat(AresPolicyAnnotations.namesTheAresPackage(source)).isFalse();

        assertThat(AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of()))
                .contains("@de.tum.cit.ase.ares.api.Policy(value = \"Stress.yaml\"");
    }

    @Test
    void keepsAMethodAnnotationWhoseNonLiteralWithinPathEqualsTheOneOfItsClass() {
        // ROOT can name a static import at the class and a field of the class at the method, so the method annotation is not redundant.
        String source = TEST_CLASS.replace("withinPath = \"test\"", "withinPath = ROOT");
        assertThat(source).isNotEqualTo(TEST_CLASS);

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, "Stress.yaml", Map.of(), Set.of());

        assertThat(assigned).contains("@Policy(value = \"Stress.yaml\", withinPath = ROOT)\n    @Test\n    void testMergeSort()");
    }

    @Test
    void keepsACommentBetweenTheNameAndTheArgumentsOfARewrittenAnnotation() {
        String source = TEST_CLASS.replace("@Policy(value = \"Old.yaml\", withinPath = \"test\")", "@Policy /* why */ (\"P.yaml\")");
        String lineComment = TEST_CLASS.replace("@Policy(value = \"Old.yaml\", withinPath = \"test\")", "@Policy // why\n(\"P.yaml\")");

        assertThat(AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, "Q.yaml", Map.of(), Set.of())).contains("@Policy /* why */ (\"Q.yaml\")");
        assertThat(AresPolicyAnnotations.assign("test/de/example/SortingTest.java", lineComment, null, Map.of(), Set.of()))
                .contains("@Policy // why\n()\n    @Test\n    void testMergeSort()");
    }

    @Test
    void aNewMethodAnnotationIsQualifiedAlsoWhereAnInheritedTypeCouldShadowItsName() {
        // The superclass in another file may declare an annotation type named Policy, which the analysis of this file cannot see.
        String source = """
                package de.example;

                import de.tum.cit.ase.ares.api.Policy;

                @Policy("P.yaml")
                class SortingTest extends Helper {

                    @org.junit.jupiter.api.Test
                    void runs() {
                    }

                    @org.junit.jupiter.api.Test
                    void stays() {
                    }
                }
                """;

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of("runs", "Q.yaml"), Set.of());

        assertThat(assigned).contains("    @de.tum.cit.ase.ares.api.Policy(value = \"Q.yaml\")\n    @org.junit.jupiter.api.Test\n    void runs()");
    }

    @Test
    void aNewMethodAnnotationIsQualifiedWhereAnAnnotationOfTheClassShadowsItsName() {
        String source = """
                package de.example;

                import de.tum.cit.ase.ares.api.Policy;

                @Policy("P.yaml")
                class SortingTest {

                    @interface Policy {
                        String value();
                    }

                    @org.junit.jupiter.api.Test
                    void runs() {
                    }

                    @org.junit.jupiter.api.Test
                    void stays() {
                    }
                }
                """;

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of("runs", "Q.yaml"), Set.of());

        // The simple name would refer to the annotation type of the class, which Ares ignores.
        assertThat(assigned).contains("    @de.tum.cit.ase.ares.api.Policy(value = \"Q.yaml\")\n    @org.junit.jupiter.api.Test\n    void runs()");
        assertThat(AresPolicyAnnotations.find(assigned)).extracting(annotation -> annotation.policyPath().orElse(null)).contains("Q.yaml");
    }

    @Test
    void assigningTheWholeClassRemovesTheMethodAnnotations() {
        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", TEST_CLASS, "Stress.yaml", Map.of(), Set.of());

        assertThat(assigned).contains("@Policy(value = \"Stress.yaml\", withinPath = \"test\")\nclass SortingTest {").doesNotContain("Old.yaml")
                .contains("    }\n\n    @Test\n    void testMergeSort()");
        assertThat(AresPolicyAnnotations.assign("test/de/example/SortingTest.java", assigned, "Stress.yaml", Map.of(), Set.of())).isEqualTo(assigned);
    }

    @Test
    void assignsSingleTestCasesWithMethodAnnotations() {
        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", TEST_CLASS, null,
                Map.of("testBubbleSort", "Stress.yaml", "testMergeSort", "SecurityPolicy.yaml"), Set.of());

        assertThat(assigned).contains("@Public\n@Policy(withinPath = \"test\")\nclass SortingTest {")
                .contains("    @de.tum.cit.ase.ares.api.Policy(value = \"Stress.yaml\", withinPath = \"test\")\n    @Test\n    void testBubbleSort()")
                .contains("    @Policy(value = \"SecurityPolicy.yaml\", withinPath = \"test\")\n    @Test\n    void testMergeSort()")
                .contains("    }\n\n    @Test\n    void testQuickSort()");
        AresTestSources.TypeDeclaration type = AresTestSources.analyze("test/de/example/SortingTest.java", assigned).topLevelTypes().getFirst();
        assertThat(type.methodPolicies()).containsOnlyKeys("testBubbleSort", "testMergeSort");
        assertThat(AresTestSources.analyze("test/de/example/SortingTest.java", assigned).problems()).isEmpty();
    }

    @Test
    void keepsAnUnnamedValueUnnamedAndAddsAMissingValue() {
        AresPolicyAnnotations.Annotation unnamed = AresPolicyAnnotations.find(source("import de.tum.cit.ase.ares.api.Policy;", "@Policy(\"SecurityPolicy.yaml\")")).getFirst();
        AresPolicyAnnotations.Annotation withoutValue = AresPolicyAnnotations.find(source("import de.tum.cit.ase.ares.api.Policy;", "@Policy(activated = false)")).getFirst();

        assertThat(AresPolicyAnnotations.withPolicyPath(unnamed, "policies/Stress.yml")).isEqualTo("@Policy(\"policies/Stress.yml\")");
        assertThat(AresPolicyAnnotations.withPolicyPath(unnamed, null)).isEqualTo("@Policy");
        assertThat(AresPolicyAnnotations.withPolicyPath(withoutValue, "Stress.yaml")).isEqualTo("@Policy(value = \"Stress.yaml\", activated = false)");
    }

    @Test
    void keepsTheLinesOfAFileWithCarriageReturnLineEndings() {
        String source = TEST_CLASS.replace("\n", "\r");
        Map<String, String> methods = Map.of("testBubbleSort", "Stress.yaml", "testMergeSort", "SecurityPolicy.yaml");

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, methods, Set.of());
        String wholeClass = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, "Stress.yaml", Map.of(), Set.of());

        assertThat(assigned).contains("    @de.tum.cit.ase.ares.api.Policy(value = \"Stress.yaml\", withinPath = \"test\")\r    @Test\r    void testBubbleSort()")
                .doesNotContain("\n");
        // Removing the annotation of testMergeSort removes its whole line, as in a file with line feeds.
        String expected = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", TEST_CLASS, "Stress.yaml", Map.of(), Set.of()).replace("\n", "\r");
        assertThat(wholeClass).isEqualTo(expected);
    }

    @Test
    void keepsTheOverridesOfTestCasesWithoutAPolicyFile() {
        String source = TEST_CLASS.replace("@Policy(value = \"Old.yaml\", withinPath = \"test\")", "@Policy(activated = false)");

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, "Stress.yaml", Map.of(), Set.of("testMergeSort"));

        assertThat(assigned).contains("@Policy(value = \"Stress.yaml\", withinPath = \"test\")\nclass SortingTest {")
                .contains("    @Policy(activated = false)\n    @Test\n    void testMergeSort()");
    }

    @Test
    void pointsAnAnnotationToAnotherPolicyFileOrToNoneAndKeepsItsOtherArguments() {
        String original = """
                package de.example;

                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml", /* kept */ activated = true)
                class SortingTest {
                }
                """;
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(original).getFirst();

        assertThat(AresPolicyAnnotations.withPolicyPath(annotation, "StressTests.yaml"))
                .isEqualTo("@de.tum.cit.ase.ares.api.Policy(value = \"StressTests.yaml\", /* kept */ activated = true)");
        assertThat(AresPolicyAnnotations.withPolicyPath(annotation, null)).isEqualTo("@de.tum.cit.ase.ares.api.Policy(/* kept */ activated = true)");
    }

    @ParameterizedTest
    @ValueSource(strings = { "Stress\"Tests.yaml", "Stress\\Tests.yaml" })
    void refusesAPathThatIsNoPlainStringLiteral(String policyPath) {
        AresPolicyAnnotations.Annotation annotation = AresPolicyAnnotations.find(source("import de.tum.cit.ase.ares.api.Policy;", "@Policy(\"SecurityPolicy.yaml\")")).getFirst();

        assertThatIllegalArgumentException().isThrownBy(() -> AresPolicyAnnotations.withPolicyPath(annotation, policyPath));
    }

    @Test
    void releasingATestCaseKeepsTheArgumentsOfItsOwn() {
        String source = TEST_CLASS.replace("@Policy(value = \"SecurityPolicy.yaml\", withinPath = \"test\")\nclass", "@Policy(\"SecurityPolicy.yaml\")\nclass");

        String assigned = AresPolicyAnnotations.assign("test/de/example/SortingTest.java", source, null, Map.of("testBubbleSort", "Stress.yaml"), Set.of());

        // testMergeSort goes back to the strict default policy, but keeps the withinPath the class does not set.
        assertThat(assigned).contains("@Public\n@Policy\nclass SortingTest {").contains("    @Policy(withinPath = \"test\")\n    @Test\n    void testMergeSort()");
        AresTestSources.TypeDeclaration type = AresTestSources.analyze("test/de/example/SortingTest.java", assigned).topLevelTypes().getFirst();
        assertThat(type.methodPolicies().get("testMergeSort").policyPath()).isEmpty();
        assertThat(type.methodPolicies().get("testBubbleSort").policyPath()).contains("Stress.yaml");
    }

    @Test
    void evaluatesArgumentsWithWhitespaceInsideTheirParentheses() {
        String source = source("", "@de.tum.cit.ase.ares.api.Policy(value = ( \"SecurityPolicy.yaml\" ), activated = ( ( false ) ))");

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> {
            assertThat(annotation.isEvaluable()).isTrue();
            assertThat(annotation.isActivated()).isFalse();
            assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml");
        });
    }

    @Test
    void aClosingParenthesisWithoutAnOpeningOneLeavesTheArgumentsUnevaluated() {
        // The brackets of a source that does not compile may be mismatched, so that an argument starts with a closing parenthesis.
        String source = source("", "@de.tum.cit.ase.ares.api.Policy(activated = ( ], value = ) [)");

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> {
            assertThat(annotation.arguments()).containsOnlyKeys("activated", "value");
            assertThat(annotation.isEvaluable()).isFalse();
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "// the default|value = \"SecurityPolicy.yaml\"",
            "/* see https://example.org */ // the default|value = \"SecurityPolicy.yaml\" /* see https://example.org */",
            "/* the default */|value = \"SecurityPolicy.yaml\" /* the default */" })
    void anArgumentKeepsItsCommentsButNotATrailingLineComment(String comment, String text) {
        // A line comment at the end of the last argument would comment out an argument that is appended behind it; a // inside a block comment starts none.
        String source = source("", "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\" " + comment + "\n)");

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> {
            assertThat(annotation.arguments().get("value").text()).isEqualTo(text);
            assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "@de.tum.cit.ase.ares.api.Policy", "@de.tum.cit.ase.ares.api.Policy(\"SecurityPolicy.yaml\")" })
    void findsAnAnnotationThatEndsTheFile(String annotation) {
        String original = "package de.example;\n\nclass SortingTest {\n}\n" + annotation;

        assertThat(AresPolicyAnnotations.find(original)).singleElement().satisfies(found -> assertThat(found.end()).isEqualTo(original.length()));
    }

    @Test
    void aStrayClosingBracketDoesNotUnbalanceTheBracketsAfterIt() {
        String source = source("", ") }\n@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")");

        assertThat(AresPolicyAnnotations.find(source)).singleElement().satisfies(annotation -> assertThat(annotation.policyPath()).contains("SecurityPolicy.yaml"));
    }

    @Test
    void aDeclaredTypeShadowsItsNameOnlyWithinTheSource() {
        String masked = AresPolicyAnnotations.mask("class Policy {\n}\n");
        JavaSourceIndex index = JavaSourceIndex.of(masked);

        assertThat(index.isShadowedAt("Policy", 0)).isTrue();
        assertThat(index.isShadowedAt("Policy", masked.length())).isFalse();
    }
}
