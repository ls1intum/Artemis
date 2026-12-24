package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;

/**
 * Tests how {@link AresTestSources} reads the use of Ares from a single source file: which top-level type registers the sandbox, contains tests or carries a
 * policy, and which uses the Security Framework cannot manage.
 */
class AresTestSourcesTest {

    private static final String JUPITER_IMPORT = "import de.tum.cit.ase.ares.api.jupiter.*;\n";

    private static AresTestSources.Summary analyze(String source) {
        return AresTestSources.analyze("test/de/example/SortingTest.java", source);
    }

    @Test
    void aMethodMarkerRegistersTheSandboxAndMakesTheTypeATestClass() {
        AresTestSources.Summary summary = analyze("package de.example;\n" + JUPITER_IMPORT + """
                class Helper {
                }

                class SortingTest {

                    @PublicTest
                    void sorts() {
                    }
                }
                """);

        assertThat(summary.problems()).isEmpty();
        assertThat(AresTestSources.relevantType(summary)).hasValueSatisfying(type -> {
            assertThat(type.qualifiedName()).isEqualTo("de.example.SortingTest");
            assertThat(type.registersSandbox()).isTrue();
            assertThat(type.containsTests()).isTrue();
        });
    }

    @Test
    void aClassMarkerAloneRegistersTheSandboxWithoutTests() {
        AresTestSources.Summary summary = analyze("package de.example;\n\n@de.tum.cit.ase.ares.api.jupiter.Public\nclass SortingTest {\n}\n");

        assertThat(AresTestSources.relevantType(summary)).hasValueSatisfying(type -> {
            assertThat(type.registersSandbox()).isTrue();
            assertThat(type.containsTests()).isFalse();
        });
    }

    @Test
    void aPolicyAloneMakesATypeRelevant() {
        AresTestSources.Summary summary = analyze("package de.example;\n\n@de.tum.cit.ase.ares.api.Policy(\"SecurityPolicy.yaml\")\nclass SortingTest {\n}\n");

        assertThat(AresTestSources.relevantType(summary)).hasValueSatisfying(type -> {
            assertThat(type.policies()).hasSize(1);
            assertThat(type.registersSandbox()).isFalse();
            assertThat(type.containsTests()).isFalse();
        });
    }

    @Test
    void aBraceInAnAnnotationOfTheHeaderOpensNoBody() {
        AresTestSources.Summary summary = analyze("""
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy("SecurityPolicy.yaml")
                class SortingTest<T extends java.util.Date> extends @Marker({ 1 }) BaseTest {

                    @Test
                    void sorts(T date) {
                    }
                }

                record Sizes(@Marker({ 1 }) int size) {
                }
                """);

        // The body starts after the header, so the test is a method of the class itself, and the type variable of the class is in scope in it.
        assertThat(summary.problems()).isEmpty();
        assertThat(summary.topLevelTypes()).extracting(AresTestSources.TypeDeclaration::simpleName).containsExactly("SortingTest", "Sizes");
        assertThat(AresTestSources.relevantType(summary)).hasValueSatisfying(type -> {
            assertThat(type.superclass()).containsExactly("de.example.BaseTest");
            assertThat(type.containsTests()).isTrue();
            assertThat(type.testSignatures()).extracting(AresTestCases.TestSignature::text).containsExactly("sorts(java.util.Date)");
        });
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAFileWithVeryManyTestsQuickly() {
        // The imports and declarations are read once for the file, not again for every simple @Test.
        String tests = "    @Test\n    void t() {\n    }\n".repeat(30_000);
        String source = "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nclass SortingTest {\n" + tests + "}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(analyze(source).topLevelTypes()).singleElement().satisfies(type -> assertThat(type.containsTests()).isTrue());
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAFileWithVeryManyExtensionsAndExtensionClassesQuickly() {
        // Where @ExtendWith takes its arguments is read once, not again from the start of the file for every class literal of the extension.
        String source = "package de.example;\n" + JUPITER_IMPORT + "import org.junit.jupiter.api.extension.ExtendWith;\n\n" + "@ExtendWith(Other.class)\n".repeat(12_000)
                + "class SortingTest {\n" + "    Object extension = JupiterSecurityExtension.class;\n".repeat(12_000) + "}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(analyze(source).problems()).isEmpty();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAFileWithVeryManyGenericTypesQuickly() {
        // Each method looks up only the type variable scopes around it, not every generic type of the file.
        StringBuilder types = new StringBuilder("package de.example;\n\n");
        for (int type = 0; type < 18_000; type++) {
            types.append("class C").append(type).append("<T>{@org.junit.jupiter.api.Test void m(){}}\n");
        }
        assertThat((long) types.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(analyze(types.toString()).problems()).isNotEmpty();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsALongHeaderWithoutDotsQuickly() {
        // A long run of whitespace between the name of the class and its body, without a dot after it, is read once.
        String source = "package de.example;\n\nclass SortingTest" + " ".repeat(900_000) + "{\n}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(analyze(source).topLevelTypes()).singleElement().satisfies(type -> assertThat(type.superclass()).isEmpty());
        // Whitespace around the dots of a qualified supertype still belongs to its name.
        assertThat(analyze("package de.example;\n\nclass SortingTest extends de . example\n  .  BaseTest" + " ".repeat(1000) + "{\n}\n").topLevelTypes()).singleElement()
                .satisfies(type -> assertThat(type.superclass()).containsExactly("de.example.BaseTest"));
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAFileWithVeryManyDeclarationsWithoutABodyQuickly() {
        // The body of each declaration is searched only up to the next declaration, so the rest of the file is not read again for each of them.
        String source = "package de.example;\n\n" + "class Broken ".repeat(70_000) + "class SortingTest {\n}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(analyze(source).topLevelTypes()).extracting(AresTestSources.TypeDeclaration::qualifiedName).containsExactly("de.example.SortingTest");
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAReferenceToAresWithVeryManySubpackages() {
        // Every subpackage is read in a loop, so a long reference neither overflows the stack nor takes long.
        String subpackages = ".a".repeat(100_000);
        String source = "package de.example;\n\nimport de.tum.cit.ase.ares.api" + subpackages + ".X;\n\nclass SortingTest {\n}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(analyze(source).aresApis()).containsExactly(subpackages.substring(1) + ".X");
        assertThat(analyze("package de.example;\n\nimport de.tum.cit.ase.ares.api . jupiter . *;\nimport de.tum.cit.ase.ares.api.util.Example;\n").aresApis())
                .containsExactly("util.Example");
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAFileOfBlankLinesWithoutPackageQuickly() {
        // The package declaration is looked for on each line, not across all the blank lines that follow it.
        String source = "\n".repeat(500_000) + "class SortingTest {\n}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(analyze(source).topLevelTypes()).singleElement().satisfies(type -> assertThat(type.qualifiedName()).isEqualTo("SortingTest"));
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAPackageDeclarationWithVeryManyDotsQuickly() {
        // The name is read possessively and only from the start of a line, so neither a long name nor many lines that start like one are read again.
        String longName = "package a" + " . a".repeat(100_000) + " .\nclass SortingTest {\n}\n";
        String manyStarts = "package x\n".repeat(50_000) + "class SortingTest {\n}\n";

        assertThat(analyze(longName).topLevelTypes()).singleElement().satisfies(type -> assertThat(type.qualifiedName()).isEqualTo("SortingTest"));
        assertThat(analyze(manyStarts).topLevelTypes()).singleElement().satisfies(type -> assertThat(type.qualifiedName()).isEqualTo("SortingTest"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "package de.example;", "package de /* note */ . example;", "package de\n    . example\n;", "package/* a */de// b\n.example;" })
    void aPackageNameMayHaveWhitespaceAndCommentsAroundItsDots(String packageDeclaration) {
        AresTestSources.Summary summary = analyze(packageDeclaration + "\n\nclass SortingTest {\n}\n");

        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.qualifiedName()).isEqualTo("de.example.SortingTest"));
        assertThat(AresTestSources.shadowingTopLevelTypes(packageDeclaration + "\n\npublic @interface Policy {\n}\n")).containsExactly("de.example.Policy");
    }

    @Test
    void aPackageNameWithAnEmptyPartIsNoPackageName() {
        assertThat(analyze("package de..example;\n\nclass SortingTest {\n}\n").topLevelTypes()).singleElement()
                .satisfies(type -> assertThat(type.qualifiedName()).isEqualTo("SortingTest"));
    }

    @Test
    void aFileWithoutPackageNamesItsTypesWithoutOne() {
        AresTestSources.Summary summary = analyze("class SortingTest extends de.example.BaseTest {\n\n    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n}\n");

        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> {
            assertThat(type.qualifiedName()).isEqualTo("SortingTest");
            assertThat(type.superclass()).containsExactly("de.example.BaseTest");
        });
    }

    @Test
    void aSimpleSuperclassNameRefersToItsSingleTypeImport() {
        AresTestSources.Summary summary = analyze("package de.example;\n\nimport java.util.List;\nimport de.base.BaseTest;\n\nclass SortingTest extends BaseTest {\n}\n");

        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.superclass()).containsExactly("de.base.BaseTest"));
    }

    @Test
    void aBodyThatIsNeverClosedRunsToTheEndOfTheFile() {
        AresTestSources.Summary summary = analyze("package de.example;\n\nclass SortingTest {\n\n    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n");

        assertThat(summary.problems()).isEmpty();
        assertThat(AresTestSources.relevantType(summary)).hasValueSatisfying(type -> assertThat(type.containsTests()).isTrue());
    }

    @Test
    void aPolicyOnAnAnnotationTypeIsUnsupported() {
        AresTestSources.Summary summary = analyze("package de.example;\n\n@de.tum.cit.ase.ares.api.Policy(\"SecurityPolicy.yaml\")\n@interface Marker {\n}\n");

        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.POLICY_ON_ANNOTATION_TYPE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest implements @de.tum.cit.ase.ares.api.Policy(\"SecurityPolicy.yaml\") Comparable<SortingTest> {\n}\n",
            "class SortingTest {\n}\n\n@de.tum.cit.ase.ares.api.Policy(\"SecurityPolicy.yaml\")\n" })
    void aPolicyThatAnnotatesNoTopLevelTypeIsUnsupported(String body) {
        assertThat(analyze("package de.example;\n\n" + body).problems()).containsExactly(UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest {\n\n    @Public\n    static class Inner {\n    }\n}\n", "class SortingTest {\n}\n\n@Public\n",
            "class SortingTest {\n\n    static class Inner {\n\n        @HiddenTest\n        void sorts() {\n        }\n    }\n}\n",
            "class SortingTest {\n\n    static class Inner {\n\n        @org.junit.jupiter.api.Test\n        void sorts() {\n        }\n\n        @org.junit.jupiter.api.Test\n        void sortsAgain() {\n        }\n    }\n}\n",
            "class SortingTest implements @A({1}) Runnable {\n\n    static class Inner {\n\n        @HiddenTest\n        void sorts() {\n        }\n    }\n}\n",
            "class SortingTest implements @A({ @org.junit.jupiter.api.Test }) Runnable {\n}\n",
            "class SortingTest {\n}\n{\n    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n}\n" })
    void testsAndMarkersInANestedTypeOrOutsideATypeAreUnsupported(String body) {
        assertThat(analyze("package de.example;\n" + JUPITER_IMPORT + "\n" + body).problems()).containsExactly(UnsupportedReasonType.TESTS_IN_NESTED_TYPE);
    }

    @Test
    void aJUnitMarkerOutsideAnyTypeIsNoTest() {
        AresTestSources.Summary summary = analyze("package de.example;\n\nclass SortingTest {\n}\n\n@org.junit.jupiter.api.Test\n");

        assertThat(summary.problems()).isEmpty();
        assertThat(AresTestSources.relevantType(summary)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest implements @A({\"note\"}) Runnable {", "class SortingTest<T extends @A({1}) Object> {",
            "class SortingTest extends @A(b = @B({1})) Object {", "record SortingTest(@A({1}) int x) {", "enum SortingTest implements @A({1}) Runnable {\n\n    VALUE;" })
    void annotationArgumentsInATypeHeaderDoNotOpenItsBody(String header) {
        AresTestSources.Summary summary = analyze(
                "package de.example;\n\n" + header + "\n\n    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n\n    public void run() {\n    }\n}\n");

        assertThat(summary.problems()).isEmpty();
        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> {
            assertThat(type.qualifiedName()).isEqualTo("de.example.SortingTest");
            assertThat(type.containsTests()).isTrue();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest<T extends @A({1}) Object> extends BaseTest {", "class SortingTest<@A({1}) T> extends BaseTest {",
            "class SortingTest extends @A BaseTest {", "class SortingTest extends @A({1}) BaseTest {", "class SortingTest extends de.example.@A BaseTest {",
            "class SortingTest<T extends @A(x = 1 > 0) Object> extends BaseTest {", "class SortingTest<T extends de.example.@A Object> extends BaseTest {",
            "class SortingTest<@A(@B({1})) T> extends BaseTest {", "class SortingTest extends de.example. @A(x = \"(\") BaseTest {" })
    void anAnnotatedHeaderStillNamesItsSuperclass(String header) {
        // Type annotations may stand in the type parameters and before the superclass or its simple name (JLS 9.7.4), with arguments that contain braces.
        AresTestSources.Summary summary = analyze("package de.example;\n\n" + header + "\n}\n");

        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.superclass()).containsExactly("de.example.BaseTest"));
    }

    @Test
    void anAnnotationThatEndsAHeaderLeavesItsSuperclass() {
        // javac rejects an annotation right before the body, but reading it must neither fail nor lose the superclass in front of it.
        AresTestSources.Summary summary = analyze("package de.example;\n\nclass SortingTest extends BaseTest @A {\n}\n");

        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.superclass()).containsExactly("de.example.BaseTest"));
    }

    @Test
    void aTypeHeaderWithAParenthesisThatIsNotClosedOpensNoBody() {
        // Such a header does not compile, so the type is not read rather than guessing where its body starts.
        AresTestSources.Summary summary = analyze(
                "package de.example;\n\nclass SortingTest implements @A(( Runnable {\n\n    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n}\n");

        assertThat(summary.topLevelTypes()).isEmpty();
        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.TESTS_IN_NESTED_TYPE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "@ExtendWith(de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class)",
            "import de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension;\n@ExtendWith(JupiterSecurityExtension.class)",
            JUPITER_IMPORT + "@ExtendWith(JupiterSecurityExtension.class)", "@ExtendWith(de.tum.cit.ase.ares.api.jupiter . /* Ares */ JupiterSecurityExtension.class)",
            "@ExtendWith({ Other.class, de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class })",
            "@ExtendWith /* JUnit */ (de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class)",
            "@ExtendWith(de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class" })
    void registeringTheSecurityExtensionDirectlyIsUnsupported(String registration) {
        AresTestSources.Summary summary = analyze("package de.example;\n\n" + registration + "\nclass SortingTest {\n}\n");

        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES);
    }

    @ParameterizedTest
    @ValueSource(strings = { "@ExtendWith(JupiterSecurityExtension.class)", JUPITER_IMPORT + "@ExtendWith(de.example.JupiterSecurityExtension.class)",
            JUPITER_IMPORT + "@ExtendWith(MyJupiterSecurityExtension.class)", JUPITER_IMPORT + "@ExtendWith(de.example . JupiterSecurityExtension.class)",
            JUPITER_IMPORT + "@ExtendWith(JupiterSecurityExtension.class)\nclass JupiterSecurityExtension {\n}\n" })
    void anotherExtensionOfTheSameNameIsNoRegistration(String registration) {
        AresTestSources.Summary summary = analyze("package de.example;\n\n" + registration + "\nclass SortingTest {\n}\n");

        assertThat(summary.problems()).isEmpty();
    }

    @Test
    void aMarkerInsideAQualifiedTypeNameDoesNotRegisterTheSandbox() {
        AresTestSources.Summary summary = analyze("package de.example;\n" + JUPITER_IMPORT + "\nclass SortingTest {\n\n    java.lang.@Public String name;\n}\n");

        assertThat(summary.problems()).isEmpty();
        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.registersSandbox()).isFalse());
    }

    @Test
    void aTypeWithOnlyAMarkerOrOnlyAPolicyTakesPartInTheSandboxDecision() {
        AresTestSources.Summary summary = analyze("package de.example;\n" + JUPITER_IMPORT
                + "\n@Public\nclass SortingTest {\n}\n\n@de.tum.cit.ase.ares.api.Policy(\"SecurityPolicy.yaml\")\nclass SearchingTest {\n}\n\nclass Helper {\n}\n");

        assertThat(summary.topLevelTypes()).extracting(AresTestSources.TypeDeclaration::isRelevant).containsExactly(true, true, false);
        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.MULTIPLE_TOP_LEVEL_TYPES);
    }

    @Test
    void aPolicyWhoseArgumentsAreNotEvaluatedIsUnsupported() {
        AresTestSources.Summary summary = analyze("package de.example;\n\n@de.tum.cit.ase.ares.api.Policy(activated = !true)\nclass SortingTest {\n}\n");

        assertThat(summary.problems()).containsExactly(UnsupportedReasonType.UNEVALUABLE_ARGUMENTS);
        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.policies()).hasSize(1));
    }

    @ParameterizedTest
    @ValueSource(strings = { "import de.example.markers.Test;\n\nclass SortingTest {\n\n    @Test\n    void sorts() {\n    }\n}\n",
            "class SortingTest {\n\n    @interface Test {\n    }\n\n    @Test\n    void sorts() {\n    }\n}\n" })
    void anotherAnnotationOfTheSameSimpleNameMakesNoTest(String body) {
        AresTestSources.Summary summary = analyze("package de.example;\n\n" + body);

        assertThat(summary.problems()).isEmpty();
        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.containsTests()).isFalse());
    }

    @Test
    void aComposedTestAnnotationIsNoTestClass() {
        // JUnit allows @Test on an annotation type, which then marks the methods it annotates; the annotation type itself contains no test.
        AresTestSources.Summary summary = analyze("package de.example;\n\n@org.junit.jupiter.api.Test\n@interface SortingCase {\n}\n");

        assertThat(summary.problems()).isEmpty();
        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> assertThat(type.containsTests()).isFalse());
    }

    @Test
    void aParenthesisOfAHeaderThatClosesOnlyAfterTheNextDeclarationOpensNoBody() {
        // The body of a type is searched only up to the next declaration, so the parentheses of a broken header do not swallow the type after it.
        AresTestSources.Summary summary = analyze(
                "package de.example;\n\nclass Broken implements @A(\n\nclass SortingTest {\n\n    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n}\n) Runnable {\n}\n");

        assertThat(summary.problems()).isEmpty();
        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> {
            assertThat(type.qualifiedName()).isEqualTo("de.example.SortingTest");
            assertThat(type.containsTests()).isTrue();
        });
    }

    @Test
    void aHeaderWithTypeParametersThatAreNotClosedIsReadToItsEnd() {
        AresTestSources.Summary summary = analyze(
                "package de.example;\n\nclass SortingTest<T extends Comparable<T> {\n\n    @org.junit.jupiter.api.Test\n    void sorts() {\n    }\n}\n");

        assertThat(summary.topLevelTypes()).singleElement().satisfies(type -> {
            assertThat(type.qualifiedName()).isEqualTo("de.example.SortingTest");
            assertThat(type.superclass()).isEmpty();
            assertThat(type.containsTests()).isTrue();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "import de.example.extension.ExtendWith;\n\n@ExtendWith(de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class)\nclass SortingTest {\n}\n",
            "@ExtendWith(de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class)\nclass SortingTest {\n}\n\n@interface ExtendWith {\n\n    Class<?>[] value();\n}\n",
            "@ExtendWith\nclass SortingTest {\n\n    Object extension = de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class;\n}\n",
            "class SortingTest {\n\n    Object extension = de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class;\n}\n\n@ExtendWith  " })
    void anExtendWithThatIsNotJUnitsOrHasNoArgumentsRegistersNoExtension(String body) {
        AresTestSources.Summary summary = analyze("package de.example;\n\n" + body);

        assertThat(summary.problems()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "@interface Public {\n}\n\n@Public\nclass SortingTest {\n}\n",
            "class SortingTest {\n\n    @interface Public {\n    }\n\n    @Public\n    static class Inner {\n    }\n}\n" })
    void aMarkerTypeThatTheFileDeclaresShadowsTheAresMarker(String body) {
        AresTestSources.Summary summary = analyze("package de.example;\n" + JUPITER_IMPORT + "\n" + body);

        assertThat(summary.problems()).isEmpty();
        assertThat(summary.topLevelTypes()).noneMatch(AresTestSources.TypeDeclaration::registersSandbox);
    }
}
