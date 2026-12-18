package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.TreeFormatter;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.sandbox.domain.AresApiUse;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReason;
import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;

/**
 * Tests how {@link TestRepositoryFiles} reads the Ares setup of an exercise-tests repository from the content of its files.
 */
class TestRepositoryFilesTest {

    private static final String TEST_CLASS = """
            package %s;

            import org.junit.jupiter.api.Test;

            import de.tum.cit.ase.ares.api.jupiter.Public;

            @Public
            @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class %s {

                @Test
                void runs() {
                }
            }
            """;

    /** An annotation type of the package of the test classes with the simple name of the Ares policy annotation. */
    private static final String SAME_PACKAGE_POLICY = "package de.example;\n\npublic @interface Policy {\n    String value();\n}\n";

    /** {@link #SAME_PACKAGE_POLICY} as one line of a {@link CsvSource}, whose line breaks the test restores. */
    private static final String SAME_PACKAGE_POLICY_IN_ONE_LINE = "package de.example;\\n\\npublic @interface Policy {\\n    String value();\\n}\\n";

    /** A test class with a {@code @Policy}, whose header and test method markers the tests fill in. */
    private static final String TEST_CLASS_WITH_MARKERS = """
            package de.example;

            import org.junit.jupiter.api.Test;

            %s

            %s@de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
            class %s {

                @Test
                %s
                void runs() {
                }
            }
            """;

    /** The supertypes the tests extend: one declares its own annotation named like the Ares test marker, one declares none. */
    private static final Map<String, String> SUPERTYPES = Map.of("test/de/example/Base.java",
            "package de.example;\n\npublic class Base {\n\n    public @interface PublicTest {\n    }\n}\n", "test/de/example/Markers.java",
            "package de.example;\n\npublic interface Markers {\n\n    @interface HiddenTest {\n    }\n}\n", "test/de/example/Plain.java",
            "package de.example;\n\npublic class Plain {\n}\n");

    private static final String POLICY = """
            thisPolicyFileCompliesToThePolicyVersion: 1
            regardingTheSupervisedCode:
              theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
              theSupervisedCodeUsesTheFollowingPackage: "de.example"
              theFollowingClassesAreTestClasses:
                - "de.example.SortingTest"
              theFollowingResourceAccessesArePermitted:
                regardingFileSystemInteractions: [ ]
                regardingNetworkConnections: [ ]
                regardingCommandExecutions: [ ]
                regardingThreadCreations: [ ]
                regardingPackageImports: [ ]
                regardingTimeouts: [ ]
            """;

    @TempDir
    private Path root;

    private void writeBuildFile() throws IOException {
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '2.2.1'\n}\n", StandardCharsets.UTF_8);
    }

    private void writeSource(String relativePath, String source) throws IOException {
        FileUtils.writeStringToFile(root.resolve(relativePath).toFile(), source, StandardCharsets.UTF_8);
    }

    private void writeTestClass(String relativePath, String packageName, String className) throws IOException {
        FileUtils.writeStringToFile(root.resolve(relativePath).toFile(), TEST_CLASS.formatted(packageName, className), StandardCharsets.UTF_8);
    }

    private void assertUnsupported(UnsupportedReasonType type, String location) {
        SandboxState state = evaluateFiles();
        assertThat(state.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(state.unsupportedReasons()).contains(new UnsupportedReason(location, type));
    }

    private static SandboxState evaluate(Map<String, String> sources, BuildFiles buildFiles) {
        return TestRepositoryFiles.evaluate(sources, _ -> PolicyFileContent.of(POLICY), buildFiles);
    }

    /**
     * Evaluates the files written to {@link #root} from their content, the way {@link TestRepositoryCommitFiles} evaluates a commit.
     */
    private SandboxState evaluateFiles() {
        try (Stream<Path> paths = Files.walk(root)) {
            Set<String> files = paths.filter(Files::isRegularFile).map(path -> root.relativize(path).toString().replace('\\', '/')).collect(Collectors.toSet());
            Map<String, String> sources = new TreeMap<>();
            for (String file : files) {
                if (TestRepositoryFiles.isJavaSourcePath(file, files::contains)) {
                    sources.put(file, readFile(file));
                }
            }
            return TestRepositoryFiles.evaluate(sources, path -> files.contains(path) ? PolicyFileContent.of(readFile(path)) : PolicyFileContent.failed(PolicyFileProblem.MISSING),
                    new BuildFiles(files.contains("build.gradle") ? readFile("build.gradle") : null, files.contains("pom.xml") ? readFile("pom.xml") : null));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String readFile(String path) {
        try {
            return Files.readString(root.resolve(path));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void skipsBuildOutputInTheSameWayForCheckoutsAndCommittedTrees() {
        Set<String> files = Set.of("build.gradle", "module/pom.xml", "build/generated/GeneratedTest.java", "module/target/generated/ModuleTest.java",
                "test/de/example/build/BuildTest.java", "test/de/example/target/TargetTest.java", "other/build/OtherTest.java", ".gradle/cache/CachedTest.java",
                "test/de/example/SortingTest.java");

        assertThat(files.stream().filter(path -> TestRepositoryFiles.isJavaSourcePath(path, files::contains)).sorted()).containsExactly("other/build/OtherTest.java",
                "test/de/example/SortingTest.java", "test/de/example/build/BuildTest.java", "test/de/example/target/TargetTest.java");
    }

    @Test
    void anEmptySegmentOfAPathNeitherHidesNorShiftsABuildOutputDirectory() {
        Set<String> files = Set.of("build.gradle");

        // An empty name between two slashes names no directory, so the build directory after it still lies next to the root build file.
        assertThat(TestRepositoryFiles.isJavaSourcePath("/build/generated/GeneratedTest.java", files::contains)).isFalse();
        assertThat(TestRepositoryFiles.isJavaSourcePath("test//de/example/SortingTest.java", files::contains)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest {|    @de.tum.cit.ase.ares.api.Policy\n    private int size;\n}",
            "class SortingTest {|    @Test\n    void runs() {\n    }\n\n" + "    @de.tum.cit.ase.ares.api.Policy\n    static class Nested {\n    }\n}",
            // A record names its components in parentheses after its name, like the parameters of a method.
            "class SortingTest {|    @Test\n    void runs() {\n    }\n\n" + "    @de.tum.cit.ase.ares.api.Policy(\"Stress.yaml\")\n    record Data(int size) {\n    }\n}" })
    void policiesOnFieldsAndNestedTypesAreUnsupported(String classAndBody) throws IOException {
        writeBuildFile();
        String[] parts = classAndBody.split("\\|");
        writeSource("test/de/example/SortingTest.java", "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\n@de.tum.cit.ase.ares.api.jupiter.Public\n"
                + "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")\n" + parts[0] + "\n" + parts[1] + "\n");

        assertUnsupported(UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE, "test/de/example/SortingTest.java");
    }

    @Test
    void severalTestTypesInOneFileAreUnsupported() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest") + TEST_CLASS.formatted("de.example", "OtherTest")
                .replace("package de.example;\n", "").replace("import org.junit.jupiter.api.Test;\n", "").replace("import de.tum.cit.ase.ares.api.jupiter.Public;\n", ""));

        assertUnsupported(UnsupportedReasonType.MULTIPLE_TOP_LEVEL_TYPES, "test/de/example/SortingTest.java");
    }

    @Test
    void aTestClassWithoutItsOwnPolicyIsUnsupported() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/HiddenTest.java", TEST_CLASS.formatted("de.example", "HiddenTest").replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n", "")
                .replace("jupiter.Public;", "jupiter.Hidden;").replace("@Public", "@Hidden"));

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.HiddenTest");
    }

    @Test
    void aSubclassThatOnlyInheritsThePolicyIsUnsupported() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/MoreSortingTest.java", "package de.example;\n\nclass MoreSortingTest extends SortingTest {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "de.example . SortingTest", "de.example /* base */ .\n        SortingTest" })
    void aSubclassThatNamesItsSuperclassWithSpacesAroundTheDotsIsATestClassToo(String superclass) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/MoreSortingTest.java", "package de.example;\n\nclass MoreSortingTest extends " + superclass + " {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "MoreSortingTest<T extends @A({1}) Object> extends SortingTest", "MoreSortingTest extends @A({1}) SortingTest",
            "MoreSortingTest extends de.example.@A SortingTest" })
    void aSubclassWithAnAnnotatedHeaderIsATestClassToo(String header) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/MoreSortingTest.java", "package de.example;\n\nclass " + header + " {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.MoreSortingTest");
    }

    @Test
    void aSubclassOfATestClassWithAUnicodeNameIsATestClassToo() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingÜTest");
        writeSource("test/de/example/MoreSortingTest.java", "package de.example;\n\nclass MoreSortingTest extends SortingÜTest {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "@de.tum.cit.ase.ares.api.jupiter.JupiterAresTest", "@Public$Tag", "@PublicÜ", "@de.tum.cit.ase.ares.api.jupiter.Public$Tag" })
    void aTestClassThatDoesNotRegisterAresThroughItsMarkersIsUnsupported(String registration) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/OtherTest.java", TEST_CLASS.formatted("de.example", "OtherTest").replace("@Public", registration));

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "de.example.OtherTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "@org.junit.jupiter.api.extension.ExtendWith(de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class)",
            "@ ExtendWith({ Other.class, de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class })",
            "@org.junit.jupiter.api.extension.ExtendWith(de.tum.cit.ase.ares.api.jupiter . JupiterSecurityExtension.class)" })
    void aTestClassThatRegistersTheSecurityExtensionDirectlyIsUnsupported(String registration) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/OtherTest.java", TEST_CLASS.formatted("de.example", "OtherTest").replace("@Public", registration));

        // The class has no marker, and the file registers the extension itself, which the Security Framework does not manage.
        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "de.example.OtherTest");
        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "test/de/example/OtherTest.java");
    }

    @ParameterizedTest
    @ValueSource(strings = { "@PublicTest$Tag", "@PublicTestÜ", "@de.tum.cit.ase.ares.api.jupiter.PublicTest$Tag" })
    void aMethodAnnotationWhoseNameOnlyStartsWithAnAresMarkerDoesNotRegisterAres(String annotation) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/OtherTest.java", TEST_CLASS.formatted("de.example", "OtherTest").replace("jupiter.Public;", "jupiter.*;").replace("@Public\n", "")
                .replace("@Test\n", "@Test\n    " + annotation + "\n"));

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "de.example.OtherTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "@org.junit.jupiter.api.Test", "@org.junit.jupiter.params.ParameterizedTest @Retention(RetentionPolicy.RUNTIME) public",
            "@Documented @org.junit.jupiter.api.RepeatedTest(value = 3) @Retention(RetentionPolicy.RUNTIME)" })
    void aTestThatAComposedJUnitAnnotationOfAnotherFileMarksMakesItsClassATestClass(String metaAnnotations) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/support/SortingCase.java", """
                package de.example.support;

                import java.lang.annotation.*;

                %s @interface SortingCase {
                }
                """.formatted(metaAnnotations));
        // Composed again in a third file, so the test annotation only reaches the class through two annotation types.
        writeSource("test/de/example/support/QuickSortingCase.java", "package de.example.support;\n\n@SortingCase\n@interface QuickSortingCase {\n}\n");
        writeSource("test/de/example/OtherTest.java", """
                package de.example;

                import de.example.support.*;

                class OtherTest {

                    @QuickSortingCase
                    void runs() {
                    }
                }
                """);

        // JUnit runs the method without the sandbox, so the repository is not configured.
        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "de.example.OtherTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "    @org.junit.jupiter.api.\\u0054est\n", "    // \\u000a@org.junit.jupiter.api.Test\n",
            "    @org.junit.jupiter.api.Test\n    String s = \"\\u0022;\n" })
    void aSourceThatJavaReadsDifferentlyThroughAUnicodeEscapeIsUnsupported(String escaped) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // Java translates the escape first, so the method is a JUnit test that runs without the sandbox, or the rest of the source reads differently.
        writeSource("test/de/example/OtherTest.java", "package de.example;\n\nclass OtherTest {\n\n" + escaped + "    void runs() {\n    }\n}\n");

        assertUnsupported(UnsupportedReasonType.UNICODE_ESCAPE, "test/de/example/OtherTest.java");
    }

    @Test
    void aSourceWithACharacterThatJavaIgnoresInIdentifiersIsUnsupported() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // Java leaves the zero width non-joiner out of the identifier, so the method is a JUnit test that runs without the sandbox.
        writeSource("test/de/example/OtherTest.java",
                "package de.example;\n\nclass OtherTest {\n\n    @org.junit.jupiter.api.Te" + (char) 0x200C + "st\n    void runs() {\n    }\n}\n");

        assertUnsupported(UnsupportedReasonType.UNICODE_ESCAPE, "test/de/example/OtherTest.java");
    }

    @Test
    void aUnicodeEscapeInTheTextOfALiteralIsRead() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/Names.java", "package de.example;\n\nclass Names {\n\n    static final String NAME = \"Ren\\u00e9\";\n    char c = '\\u0041';\n}\n");

        assertThat(evaluateFiles().unsupportedReasons()).isEmpty();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsALongRunOfBackslashesInALiteralQuickly() {
        // Each run of backslashes is counted once, so whether one of them starts an escape is not decided by reading the run again from each of them.
        String backslashes = "\\".repeat(400_000);
        String source = "package de.example;\n\nclass Names {\n    static final String PATH = \"" + backslashes + "\\u0041\";\n}\n";
        assertThat((long) source.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        // The escape is in the text of a literal and ends nothing, so Java reads the source as it is written.
        assertThat(ComposedTestAnnotations.hasUnreadableUnicodeEscape(source, AresPolicyAnnotations.mask(source))).isFalse();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsALongChainOfComposedTestAnnotationsQuickly() {
        // Each annotation type carries the next one, and only the last carries the test annotation, so the chain is found from its end.
        int length = 20_000;
        StringBuilder chain = new StringBuilder("package de.example;\n\n");
        for (int link = 0; link < length; link++) {
            chain.append("@C").append(link + 1).append(" @interface C").append(link).append(" {}\n");
        }
        chain.append("@org.junit.jupiter.api.Test @interface C").append(length).append(" {}\n");

        assertThat(ComposedTestAnnotations.find(List.of(chain.toString()))).hasSize(length + 1).contains("C0");
    }

    @Test
    void aMarkerTheFileDeclaresItselfDoesNotRegisterAres() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // The declared annotation shadows the Ares one that the wildcard import provides.
        writeSource("test/de/example/OtherTest.java", TEST_CLASS.formatted("de.example", "OtherTest").replace("import de.tum.cit.ase.ares.api.jupiter.Public;",
                "import de.tum.cit.ase.ares.api.jupiter.*;\n\n@interface Public {\n}"));

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "de.example.OtherTest");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "de.example|package de.example;", "de.example|package de /* note */ . example;", "de.example|package de\\n    . example\\n;",
            "de /* note */ . example|package de.example;" })
    void aPolicyTypeOfTheSamePackageShadowsTheAresPolicyOfAWildcardImport(String testPackage, String policyPackage) {
        // javac binds @Policy to de.example.Policy, because a type of the own package wins over a type-import-on-demand (JLS 6.4.1), however the package is spelt.
        String sortingTest = TEST_CLASS.formatted(testPackage, "SortingTest").replace("@de.tum.cit.ase.ares.api.Policy(", "@Policy(")
                .replace("import de.tum.cit.ase.ares.api.jupiter.Public;", "import de.tum.cit.ase.ares.api.*;\nimport de.tum.cit.ase.ares.api.jupiter.Public;");
        String policy = SAME_PACKAGE_POLICY.replace("package de.example;", policyPackage.replace("\\n", "\n"));
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", sortingTest, "test/de/example/Policy.java", policy);

        SandboxState state = evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        assertThat(state.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(state.unsupportedReasons()).contains(new UnsupportedReason("de.example.SortingTest", UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "import de.tum.cit.ase.ares.api.*;|@de.tum.cit.ase.ares.api.Policy(|test/de/example/Policy.java|" + SAME_PACKAGE_POLICY_IN_ONE_LINE,
            "import de.tum.cit.ase.ares.api.Policy;|@Policy(|test/de/example/Policy.java|" + SAME_PACKAGE_POLICY_IN_ONE_LINE,
            "import de.tum.cit.ase.ares.api.*;|@Policy(|test/de/example/Markers.java|package de.example;\\n\\nclass Markers {\\n\\n    @interface Policy {\\n        String value();\\n    }\\n}\\n",
            "import de.tum.cit.ase.ares.api.*;|@Policy(|test/de/other/Policy.java|package de.other;\\n\\npublic @interface Policy {\\n    String value();\\n}\\n" })
    void aPolicyTypeThatDoesNotShadowTheAresPolicyKeepsItsSandbox(String importDeclaration, String annotation, String otherPath, String otherSource) {
        // A qualified name or a single-type import wins over a type of the own package, and a member type or a type of another package shadows nothing here.
        String sortingTest = TEST_CLASS.formatted("de.example", "SortingTest").replace("@de.tum.cit.ase.ares.api.Policy(", annotation)
                .replace("import de.tum.cit.ase.ares.api.jupiter.Public;", importDeclaration + "\nimport de.tum.cit.ase.ares.api.jupiter.Public;");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", sortingTest, otherPath, otherSource.replace("\\n", "\n"));

        assertThat(evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null)).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "@Policy(\"Other.yaml\")\\nclass Before {\\n}\\nclass Policy {\\n}|true",
            "class Policy {\\n}\\n@Policy(\"Other.yaml\")\\nclass After {\\n}|false" })
    void aLocalTypeShadowsTheAresPolicyOnlyFromItsDeclarationOn(String statements, boolean unsupported) {
        // javac binds @Policy of Before to the Ares annotation, because a local class is in scope only from its declaration on (JLS 6.3).
        String body = statements.replace("\\n", "\n        ");
        String sortingTest = TEST_CLASS.formatted("de.example", "SortingTest").replace("@de.tum.cit.ase.ares.api.Policy(", "@Policy(")
                .replace("import de.tum.cit.ase.ares.api.jupiter.Public;", "import de.tum.cit.ase.ares.api.Policy;\nimport de.tum.cit.ase.ares.api.jupiter.Public;")
                .replace("    void runs() {\n    }", "    void runs() {\n        " + body + "\n    }");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", sortingTest);

        SandboxState state = evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        UnsupportedReason reason = new UnsupportedReason("test/de/example/SortingTest.java", UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
        if (unsupported) {
            assertThat(state.unsupportedReasons()).contains(reason);
        }
        else {
            assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        }
    }

    @Test
    void aMemberTypeShadowsTheAresPolicyInTheWholeBodyThatDeclaresIt() {
        // javac binds @Policy of Inner to the member type, because a member type is in scope in the whole body that declares it (JLS 6.3), also before it.
        String members = """
                @Policy("Other.yaml")
                static class Inner {
                }

                @interface Policy {
                    String value();
                }

                @Test
                void runs() {
                }""";
        String sortingTest = TEST_CLASS.formatted("de.example", "SortingTest").replace("@de.tum.cit.ase.ares.api.Policy(", "@Policy(")
                .replace("import de.tum.cit.ase.ares.api.jupiter.Public;", "import de.tum.cit.ase.ares.api.Policy;\nimport de.tum.cit.ase.ares.api.jupiter.Public;")
                .replace("    @Test\n    void runs() {\n    }", members);
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", sortingTest);

        assertThat(evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null)).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "import de.tum.cit.ase.ares.api.jupiter.*;\\nimport org.junit.jupiter.api.extension.*;|test/de/example/ExtendWith.java|false",
            "import de.tum.cit.ase.ares.api.jupiter.*;\\nimport org.junit.jupiter.api.extension.*;||true",
            "import de.tum.cit.ase.ares.api.jupiter.*;\\nimport org.junit.jupiter.api.extension.ExtendWith;|test/de/example/ExtendWith.java|true" })
    void anExtendWithTypeOfTheSamePackageRegistersNoJUnitExtension(String imports, String otherPath, boolean unsupported) {
        // javac binds @ExtendWith to de.example.ExtendWith, which registers no JUnit extension, unless the file imports JUnit's annotation by name.
        String sortingTest = TEST_CLASS.formatted("de.example", "SortingTest").replace("import de.tum.cit.ase.ares.api.jupiter.Public;", imports.replace("\\n", "\n"))
                .replace("@Public", "@Public\n@ExtendWith(JupiterSecurityExtension.class)");
        Map<String, String> sources = new HashMap<>(Map.of("test/de/example/SortingTest.java", sortingTest));
        if (otherPath != null) {
            sources.put(otherPath, "package de.example;\n\npublic @interface ExtendWith {\n    Class<?>[] value();\n}\n");
        }

        SandboxState state = evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        UnsupportedReason reason = new UnsupportedReason("test/de/example/SortingTest.java", UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES);
        if (unsupported) {
            assertThat(state.unsupportedReasons()).contains(reason);
        }
        else {
            assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "import org.junit.jupiter.api.*;|test/de/example/Test.java|false", "import org.junit.jupiter.api.*;||true",
            "import org.junit.jupiter.api.Test;|test/de/example/Test.java|true" })
    void aTestTypeOfTheSamePackageDeclaresNoJUnitTest(String imports, String otherPath, boolean unsupported) {
        // javac binds @Test to de.example.Test, which declares no JUnit test, unless the file imports JUnit's annotation by name.
        String helper = TEST_CLASS.formatted("de.example", "HelperTest").replace("import org.junit.jupiter.api.Test;", imports)
                .replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n", "").replace("@Public\n", "").replace("import de.tum.cit.ase.ares.api.jupiter.Public;\n\n", "");
        Map<String, String> sources = new HashMap<>(
                Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"), "test/de/example/HelperTest.java", helper));
        if (otherPath != null) {
            sources.put(otherPath, "package de.example;\n\npublic @interface Test {\n}\n");
        }

        SandboxState state = evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        // Without a JUnit test the helper is no test class, so it needs no Ares marker of its own.
        UnsupportedReason reason = new UnsupportedReason("de.example.HelperTest", UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES);
        if (unsupported) {
            assertThat(state.unsupportedReasons()).contains(reason);
        }
        else {
            assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        }
    }

    @Test
    void aMarkerTypeOfTheSamePackageShadowsTheAresMarkerOfAWildcardImport() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/OtherTest.java",
                TEST_CLASS.formatted("de.example", "OtherTest").replace("import de.tum.cit.ase.ares.api.jupiter.Public;", "import de.tum.cit.ase.ares.api.jupiter.*;"));
        writeSource("test/de/example/Public.java", "package de.example;\n\npublic @interface Public {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "de.example.OtherTest");
    }

    @Test
    void aTestMarkerTypeOfTheSamePackageShadowsTheAresTestMarkerOfAWildcardImport() {
        String sortingTest = TEST_CLASS.formatted("de.example", "SortingTest")
                .replace("import de.tum.cit.ase.ares.api.jupiter.Public;\n\n@Public\n", "import de.tum.cit.ase.ares.api.jupiter.*;\n\n").replace("@Test\n", "@PublicTest\n");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", sortingTest, "test/de/example/PublicTest.java",
                "package de.example;\n\npublic @interface PublicTest {\n}\n");

        // Without the Ares marker the method is no test, so the sandbox is not registered either.
        assertThat(evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null)).status()).isNotEqualTo(SandboxStatus.CONFIGURED);
        assertThat(evaluate(Map.of("test/de/example/SortingTest.java", sortingTest), new BuildFiles("ext { aresVersion = '2.2.1' }\n", null)).status())
                .isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void anInheritedMemberTypeDoesNotShadowAnImportedTestAnnotation() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/Base.java", "package de.example;\n\npublic class Base {\n\n    public @interface Test {\n    }\n}\n");
        writeSource("test/de/example/Helper.java",
                "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nclass Helper extends Base {\n\n    @Test\n    void helps() {\n    }\n}\n");

        // javac binds @Test in Helper to the inherited Base.Test, but the analysis does not follow supertypes, so Helper counts as a test class without a
        // policy; the error only ever makes the repository unsupported.
        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.Helper");
    }

    private static SandboxState evaluateWithSupertypes(String imports, String classMarker, String header, String methodMarker) {
        Map<String, String> sources = new HashMap<>(SUPERTYPES);
        sources.put("test/de/example/SortingTest.java", TEST_CLASS_WITH_MARKERS.formatted(imports, classMarker, header, methodMarker));
        return evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "import de.tum.cit.ase.ares.api.jupiter.PublicTest;|SortingTest extends Base|@PublicTest",
            "import de.tum.cit.ase.ares.api.jupiter.*;|SortingTest extends Base|@PublicTest",
            "import de.tum.cit.ase.ares.api.jupiter.HiddenTest;|SortingTest implements Markers|@HiddenTest",
            "import de.tum.cit.ase.ares.api.jupiter.PublicTest;|SortingTest extends de.library.LibraryBase|@PublicTest",
            "import de.tum.cit.ase.ares.api.jupiter.PublicTest;|SortingTest extends Plain|@PublicTest" })
    void aSimpleTestMarkerInAClassWithASupertypeDoesNotRegisterTheSandbox(String imports, String header, String methodMarker) {
        // An annotation type that the class inherits from a supertype shadows the imported Ares marker in its body (JLS 6.4.1, 8.5). Whether a supertype,
        // also one of a library, declares one is not known per file, so the simple name does not count as the Ares marker there.
        SandboxState state = evaluateWithSupertypes(imports, "", header, methodMarker);

        assertThat(state.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(state.unsupportedReasons()).contains(new UnsupportedReason("de.example.SortingTest", UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "import de.tum.cit.ase.ares.api.jupiter.PublicTest;||SortingTest|@PublicTest",
            "import de.tum.cit.ase.ares.api.jupiter.PublicTest;||SortingTest<X extends Comparable<X>>|@PublicTest",
            "||SortingTest extends Base|@de.tum.cit.ase.ares.api.jupiter.PublicTest", "import de.tum.cit.ase.ares.api.jupiter.Public;|@Public\\n|SortingTest extends Base|",
            "import de.tum.cit.ase.ares.api.jupiter.Hidden;|@Hidden\\n|SortingTest implements Markers|" })
    void anAresMarkerThatNoInheritedTypeShadowsRegistersTheSandbox(String imports, String classMarker, String header, String methodMarker) {
        // An annotation of the class itself lies outside its body, where no inherited member type is in scope (JLS 6.3), and a qualified name is never shadowed.
        SandboxState state = evaluateWithSupertypes(Objects.toString(imports, ""), Objects.toString(classMarker, "").replace("\\n", "\n"), header,
                Objects.toString(methodMarker, ""));

        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void aTestClassThatOnlyUsesJupiterAresTestIsUnsupported() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/OtherTest.java", "package de.example;\n\n@de.tum.cit.ase.ares.api.jupiter.JupiterAresTest\nclass OtherTest {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "test/de/example/OtherTest.java");
    }

    @Test
    void aSubclassInAnotherPackageFoundThroughAWildcardImportIsATestClass() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/other/MoreSortingTest.java", "package de.other;\n\nimport de.example.*;\n\nclass MoreSortingTest extends SortingTest {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.other.MoreSortingTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "import de.bücher.SortingÜTest;", "import de.bücher.*;" })
    void aSubclassInAnotherPackageOfAnImportedTestClassWithAUnicodeNameIsATestClass(String importDeclaration) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/buecher/SortingTest.java", "de.bücher", "SortingÜTest");
        writeSource("test/de/other/MoreSortingTest.java", "package de.other;\n\n" + importDeclaration + "\n\nclass MoreSortingTest extends SortingÜTest {\n}\n");

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.other.MoreSortingTest");
    }

    @Test
    void plainJUnitTestsAreUnsupported() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java",
                "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nclass SortingTest {\n\n    @Test\n    void sorts() {\n    }\n}\n");

        assertUnsupported(UnsupportedReasonType.NO_ARES_2, "de.example.SortingTest");
    }

    @Test
    void ares1TestsAreUnsupported() throws IOException {
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), "dependencies {\n    testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.15.0'\n}\n",
                StandardCharsets.UTF_8);
        writeSource("test/de/example/SortingTest.java", "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nimport de.tum.in.test.api.jupiter.Public;\n\n"
                + "@Public\nclass SortingTest {\n\n    @Test\n    void sorts() {\n    }\n}\n");

        assertUnsupported(UnsupportedReasonType.ARES_1, "build.gradle");
        assertUnsupported(UnsupportedReasonType.NO_ARES_VERSION_PINNED, "build.gradle");
    }

    @Test
    void testsThatUseAres1AreUnsupportedWithoutADependencyInTheBuildFile() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java", "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nimport de.tum.in.test.api.jupiter.Public;\n\n"
                + "@Public\nclass SortingTest {\n\n    @Test\n    void sorts() {\n    }\n}\n");

        // The Ares 1 sandbox of the tests runs independently of the Security Framework, so their missing Ares 2 setup is no further reason.
        SandboxState state = evaluateFiles();
        assertThat(state.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(state.unsupportedReasons()).contains(new UnsupportedReason("build.gradle", UnsupportedReasonType.ARES_1))
                .noneMatch(reason -> reason.type() == UnsupportedReasonType.NO_ARES_2);
    }

    @Test
    void twoPolicyAnnotationsOnATestClassAreUnsupported() {
        String sortingTest = TEST_CLASS.formatted("de.example", "SortingTest").replace("@Public\n", "@Public\n@de.tum.cit.ase.ares.api.Policy(value = \"OtherPolicy.yaml\")\n");

        SandboxState state = evaluate(Map.of("test/de/example/SortingTest.java", sortingTest), new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        assertThat(state.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(state.unsupportedReasons()).contains(new UnsupportedReason("de.example.SortingTest", UnsupportedReasonType.UNEVALUABLE_ARGUMENTS));
    }

    @Test
    void aSubclassWithItsOwnPolicyIsATestClassOnlyOnce() {
        String moreSortingTest = TEST_CLASS.formatted("de.example", "MoreSortingTest").replace("class MoreSortingTest {", "class MoreSortingTest extends SortingTest {");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"), "test/de/example/MoreSortingTest.java",
                moreSortingTest);

        SandboxState state = evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(state.policyFiles()).singleElement().satisfies(policyFile -> {
            assertThat(policyFile.referencedBy()).containsExactly("de.example.MoreSortingTest", "de.example.SortingTest");
            assertThat(policyFile.missingTestClasses()).containsExactly("de.example.MoreSortingTest");
        });
    }

    @Test
    void aRepositoryWithoutTestClassesIsInactive() {
        SandboxState state = evaluate(Map.of("src/de/example/Sorting.java", "package de.example;\n\nclass Sorting {\n}\n"),
                new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        assertThat(state.status()).isEqualTo(SandboxStatus.INACTIVE);
        assertThat(state.unsupportedReasons()).isEmpty();
    }

    @Test
    void aPolicyPathOutsideTheRepositoryMisconfiguresTheSandbox() {
        String sortingTest = TEST_CLASS.formatted("de.example", "SortingTest").replace("\"SecurityPolicy.yaml\"", "\"../SecurityPolicy.yaml\"");

        SandboxState state = evaluate(Map.of("test/de/example/SortingTest.java", sortingTest), new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        // The path is rejected before anything is read, so the reader of the test is never asked for it.
        assertThat(state.status()).isEqualTo(SandboxStatus.MISCONFIGURED);
        assertThat(state.policyFiles()).containsExactly(new PolicyFile("../SecurityPolicy.yaml", List.of("de.example.SortingTest"), PolicyFileProblem.INVALID_PATH, List.of()));
    }

    @Test
    void aPolicyFileWithoutATestClassListKeepsTheSandboxConfigured() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String policy = "regardingTheSupervisedCode:\n  theSupervisedCodeUsesTheFollowingPackage: \"de.example\"\n";

        // For a version other than the verified one, any YAML mapping is a policy, so Ares runs, but the list of test classes is neither checked nor updated.
        SandboxState state = TestRepositoryFiles.evaluate(sources, _ -> PolicyFileContent.of(policy), new BuildFiles("ext { aresVersion = '2.3.0' }\n", null));

        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(state.policyFiles()).singleElement().extracting(PolicyFile::problem).isEqualTo(PolicyFileProblem.TEST_CLASS_LIST_NOT_FOUND);
    }

    private Repository createBareRepository() throws IOException {
        Path gitDirectory = root.resolve("tests.git");
        Repository repository = new Repository(new FileRepositoryBuilder().setBare().setGitDir(gitDirectory.toFile()).setup(), gitDirectory,
                new LocalVCRepositoryUri(URI.create("https://artemis.example.com"), "ABC", "abc-tests"));
        repository.create(true);
        return repository;
    }

    @Test
    void readsWhichNewPathsTheGitignoreFilesOfACommitIgnore() throws IOException {
        try (Repository repository = createBareRepository(); ObjectInserter objects = repository.newObjectInserter(); RevWalk revWalk = new RevWalk(repository)) {
            TreeFormatter policies = new TreeFormatter();
            // The nearest .gitignore with a matching rule decides, also against a rule of the root.
            policies.append(".gitignore", FileMode.REGULAR_FILE, objects.insert(Constants.OBJ_BLOB, "*.yaml\n!SecurityPolicy4.yaml\n".getBytes(StandardCharsets.UTF_8)));
            TreeFormatter tree = new TreeFormatter();
            tree.append(".gitignore", FileMode.REGULAR_FILE,
                    objects.insert(Constants.OBJ_BLOB, "SecurityPolicy2.yaml\ngenerated/\n!policies/SecurityPolicy5.yaml\n".getBytes(StandardCharsets.UTF_8)));
            tree.append("policies", FileMode.TREE, objects.insert(policies));
            ObjectId treeId = objects.insert(tree);
            objects.flush();
            Predicate<String> ignored = TestRepositoryCommitFiles.ignoredPaths(repository, revWalk.parseTree(treeId));

            assertThat(ignored.test("SecurityPolicy2.yaml")).isTrue();
            assertThat(ignored.test("SecurityPolicy3.yaml")).isFalse();
            // A rule for the name matches in every directory below, and a file in an ignored directory is ignored, too.
            assertThat(ignored.test("tests/SecurityPolicy2.yaml")).isTrue();
            assertThat(ignored.test("generated/SecurityPolicy3.yaml")).isTrue();
            assertThat(ignored.test("policies/SecurityPolicy3.yaml")).isTrue();
            assertThat(ignored.test("policies/SecurityPolicy4.yaml")).isFalse();
            assertThat(ignored.test("policies/SecurityPolicy5.yaml")).isTrue();
        }
    }

    @Test
    void anUnreadableGitignoreFileLeavesOpenOnlyThePathsOfItsDirectory() throws IOException {
        try (Repository repository = createBareRepository(); ObjectInserter objects = repository.newObjectInserter(); RevWalk revWalk = new RevWalk(repository)) {
            // A nested .gitignore above the size that is read may ignore anything below its directory, but none of the paths above it.
            TreeFormatter fixtures = new TreeFormatter();
            fixtures.append(".gitignore", FileMode.REGULAR_FILE, objects.insert(Constants.OBJ_BLOB, "#".repeat(1024 * 1024 + 1).getBytes(StandardCharsets.UTF_8)));
            // An executable .gitignore holds rules as well.
            TreeFormatter tree = new TreeFormatter();
            tree.append(".gitignore", FileMode.EXECUTABLE_FILE, objects.insert(Constants.OBJ_BLOB, "SecurityPolicy2.yaml\n".getBytes(StandardCharsets.UTF_8)));
            tree.append("fixtures", FileMode.TREE, objects.insert(fixtures));
            ObjectId treeId = objects.insert(tree);
            objects.flush();

            Predicate<String> ignored = TestRepositoryCommitFiles.ignoredPaths(repository, revWalk.parseTree(treeId));

            assertThat(ignored.test("SecurityPolicy2.yaml")).isTrue();
            assertThat(ignored.test("SecurityPolicy3.yaml")).isFalse();
            assertThat(ignored.test("fixtures/SecurityPolicy3.yaml")).isTrue();
            assertThat(ignored.test("fixturesX/SecurityPolicy3.yaml")).isFalse();
        }
    }

    @Test
    void readsAPolicyFileOfACommitOnlyBelowDirectories() throws IOException {
        try (Repository repository = createBareRepository(); ObjectInserter objects = repository.newObjectInserter(); RevWalk revWalk = new RevWalk(repository)) {
            ObjectId policy = objects.insert(Constants.OBJ_BLOB, POLICY.getBytes(StandardCharsets.UTF_8));
            TreeFormatter directory = new TreeFormatter();
            directory.append("other.yaml", FileMode.REGULAR_FILE, policy);
            // Git sorts the entries of a tree by name.
            TreeFormatter tree = new TreeFormatter();
            tree.append("dir", FileMode.TREE, objects.insert(directory));
            tree.append("file", FileMode.REGULAR_FILE, policy);
            tree.append("link", FileMode.SYMLINK, objects.insert(Constants.OBJ_BLOB, "dir".getBytes(StandardCharsets.UTF_8)));
            ObjectId treeId = objects.insert(tree);
            objects.flush();
            RevTree commitTree = revWalk.parseTree(treeId);

            assertThat(TestRepositoryCommitFiles.readPolicyFile(repository, commitTree, "dir/other.yaml").content()).isEqualTo(POLICY);
            assertThat(TestRepositoryCommitFiles.readPolicyFile(repository, commitTree, "dir/SecurityPolicy.yaml").problem()).isEqualTo(PolicyFileProblem.MISSING);
            assertThat(TestRepositoryCommitFiles.readPolicyFile(repository, commitTree, "absent/SecurityPolicy.yaml").problem()).isEqualTo(PolicyFileProblem.MISSING);
            // Like in a checkout, a path below a file or a symbolic link is invalid rather than missing, so it is never repaired.
            assertThat(TestRepositoryCommitFiles.readPolicyFile(repository, commitTree, "file/SecurityPolicy.yaml").problem()).isEqualTo(PolicyFileProblem.INVALID_PATH);
            assertThat(TestRepositoryCommitFiles.readPolicyFile(repository, commitTree, "link/SecurityPolicy.yaml").problem()).isEqualTo(PolicyFileProblem.INVALID_PATH);
        }
    }

    @Test
    void aPolicyFileOfACommitWhoseContentCannotBeReadIsUnparseable() throws IOException {
        try (Repository repository = createBareRepository(); ObjectInserter objects = repository.newObjectInserter(); RevWalk revWalk = new RevWalk(repository)) {
            // The tree names a blob that the object database does not hold, as in a damaged repository.
            TreeFormatter tree = new TreeFormatter();
            tree.append(TestRepositoryFiles.POLICY_FILE_NAME, FileMode.REGULAR_FILE, ObjectId.fromString("0123456789abcdef0123456789abcdef01234567"));
            ObjectId treeId = objects.insert(tree);
            objects.flush();
            RevTree commitTree = revWalk.parseTree(treeId);

            assertThat(TestRepositoryCommitFiles.readPolicyFile(repository, commitTree, TestRepositoryFiles.POLICY_FILE_NAME).problem()).isEqualTo(PolicyFileProblem.UNPARSEABLE);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "../outside.yaml", "/etc/policy.yaml", ".git/config", "C:\\policy.yaml", "", "  ", "a\0b.yaml", "\\policy.yaml", ".", ".git", "..",
            "a/../../policy.yaml", "x\\..\\.git\\config", "a\\..\\..\\policy.yaml", ".GIT/config", ".Git", "./.gIt/hooks/pre-commit.yaml" })
    void rejectsPolicyPathsOutsideTheRepository(String path) {
        assertThat(TestRepositoryFiles.validatePolicyPath(path)).isEmpty();
        assertThat(TestRepositoryFiles.validatePolicyPath("./policies/../SecurityPolicy.yaml")).contains("SecurityPolicy.yaml");
        // A backslash separates names, so the path is normalized as the checkout resolves it.
        assertThat(TestRepositoryFiles.validatePolicyPath(".\\policies\\..\\SecurityPolicy.yaml")).contains("SecurityPolicy.yaml");
    }

    @Test
    void readsTheAresVersionFromBuildFileContents() {
        assertThat(TestRepositoryFiles.parseAresVersion("ext {\n    aresVersion = '2.3.0'\n}\n", null)).contains("2.3.0");
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<project><properties><ares.version>2.2.1</ares.version></properties></project>")).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<project/>")).isEmpty();
    }

    @Test
    void ignoresAresVersionsInComments() {
        String gradleBuild = "// aresVersion = '2.3.0'\n/* aresVersion = \"9.9.9\" */\nrepositories { maven { url 'https://example.org/maven' } }\ndef aresVersion = '2.2.1'\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion("// aresVersion = '2.3.0'\n", null)).isEmpty();
        assertThat(TestRepositoryFiles.parseAresVersion(null,
                "<project><properties><!-- <ares.version>2.3.0</ares.version> -->\n<ares.version>2.2.1</ares.version></properties></project>")).contains("2.2.1");
    }

    @Test
    void ignoresAresVersionsInGradleStrings() {
        assertThat(TestRepositoryFiles.parseAresVersion("def example = \"aresVersion = '2.3.0'\"\next { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
        // A string within an interpolation is part of the string around it.
        assertThat(TestRepositoryFiles.parseAresVersion("def example = \"${ \"aresVersion = '9.9.9'\" }\"\next { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "ext { aresVersion = '2.2.1' } // Replaced artemis-java-test-sandbox with Ares 2\\n||false",
            "/* artemis-java-test-sandbox */ ext { aresVersion = '2.2.1' }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation group: 'de.tum.in.ase', name: 'artemis-java-test-sandbox' }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = \"de.tum.in.ase:artemis-java-test-sandbox:${ares1Version}\"\\ndependencies { testImplementation ares1 }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ntasks.register('hint') { doLast { println 'artemis-java-test-sandbox' } }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ntasks.register('hint') { doLast { println 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' } }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ntasks.register('hint') { doLast { println hint } }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation(['group': 'de.tum.in.ase', 'name': 'artemis-java-test-sandbox', 'version': '1.13.0']) }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = [group: 'de.tum.in.ase', name: 'artemis-java-test-sandbox']\\ndependencies { testImplementation ares1 }\\n||true",
            "ext { aresVersion = '2.2.1'\\n    libs = [ares: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'] }\\ndependencies { testImplementation libs.ares }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies.add('testImplementation', 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0')\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies({ testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' })\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = ('de.tum.in.ase:artemis-java-test-sandbox:1.13.0')\\ndependencies { testImplementation ares1 }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"${ares1}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"${ares1 + ''}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"${'it\\'s' ? ares1 : ''}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies {\\n    testImplementation(/*note*/\"${ares1}\")\\n}\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"org.example:${'hint'}:1.0\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation 'org.example:hint:1.0' }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"org.example:\\${hint}:1.0\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${\"note\" ? ares1 : ''}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"\"\"${\"note\" ? ares1 : ''}\"\"\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${\"${ares1}\"}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${\"}\" ? ares1 : ''}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${({ -> '' })() + ares1}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${({ -> '}' })() + ares1}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${[1].collect { it }.isEmpty() ? '' : ares1}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$ares1/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$ ${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = /\\$ares1/ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/\\$ares1/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${\"x\" ? ares1 : ''}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${ /}/ + ares1 }\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${ $/}/$ + ares1 }\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${\\nares1}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$hint/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$ares1/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$/$ares1/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$$ares1/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$${ares1}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef note = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${\"note\"}:1.0\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef note = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${\"x\"} note\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"org.example:${'{'}:hint}\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"org.example:${({ -> '}' })()}:hint\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$$${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$${ares1}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$$$${ares1}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$$$$${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$$$$$${ares1}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$$$ares1/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$$$$ares1/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}x$/$$$${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}x$/$$${ares1}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$note$$${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}\\n$$${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$$${ares1}${''}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$$ares1${''}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/$$$$${ares1}/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = \"${ $/$$${ares1}/$ }\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${ $/${''}/$ }$$${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${ \"${''}\" }$$${ares1}/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}${ $/$$${ares1}/$ }/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}${ $/${''}$$${ares1}/$ }/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation \"${ /* 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' */ 'org.example:helper:1.0' }\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation \"${ // 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\n 'org.example:helper:1.0' }\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation \"\"\"${ /* 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' */ 'org.example:helper:1.0' }\"\"\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation(/${ /* 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' */ 'org.example:helper:1.0' }/) }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation \"${ \"${ /* 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' */ 'org.example:helper:1.0' }\" }\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation \"${ 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' }\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation \"${ '/* x */' + 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' }\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation \"${ \"// x\" ; 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' }\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"${ /* c */ ares1 }\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\nprintln name: 'artemis-java-test-sandbox'\\n||false",
            "ext { aresVersion = '2.2.1' }\\ntasks.register('hint') { doLast { println name: 'artemis-java-test-sandbox' } }\\n||false",
            "('de.tum.in.ase:artemis-java-test-sandbox:1.13.0')\\next { aresVersion = '2.2.1' }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef libs = ['ares1': 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']\\ndependencies { testImplementation libs.ares1 }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = [core: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']\\ndependencies { testImplementation legacy.core }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = [core: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']\\ndependencies { testImplementation legacy }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = [core: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']\\ndef deps = [core: 'x:y:1']\\ndependencies { testImplementation deps.core }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef all = [legacy: [name: 'artemis-java-test-sandbox']]\\ndependencies { testImplementation all.legacy }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef all = [legacy: [name: 'artemis-java-test-sandbox']]\\ndef deps = [legacy: 'x:y:1']\\ndependencies { testImplementation deps.legacy }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies.add('testImplementation', /de.tum.in.ase:artemis-java-test-sandbox:1.13.0/)\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation $/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/$ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = /de.tum.in.ase:artemis-java-test-sandbox:1.13.0/\\ndependencies { testImplementation ares1 }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ntasks.register('hint') { doLast { println(/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/) } }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef libs = [ares_1: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']\\ndependencies { testImplementation \"$libs.ares_1\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = /* Ares 1 */ 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation ares1 }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"${'''note''' ? ares1 : ''}\" }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = /a$$ares1/ }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = /ares1$/ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { def label = $/${''}$$$ ares1/$ }\\n||false",
            "ext { aresVersion = '2.2.1' }\\n// ends at a lone carriage return\\rdependencies { testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { def note = 'see /de.tum.in.ase:artemis-java-test-sandbox:1.13.0/ for history' }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation files('libs/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/x.jar') }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation(group: 'a', name: 'artemis-java-test-sandbox', version: '1') }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation('''de.tum.in.ase:artemis-java-test-sandbox:1.13.0''') }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation(files($/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/helper.jar/$)) }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'"
                    + "\\ndependencies { testImplementation((/$legacy . note/).split(' ')[0]) }\\n||true",
            "ext { aresVersion = '2.2.1' }\\next.ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'" + "\\ndependencies { testImplementation project.ext.ares1 }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = [a: [b: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']]\\ndef other = [legacy: [a: [b: 'x:y:1']]]"
                    + "\\ndependencies { testImplementation other.legacy.a.b }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [legacy: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0', current: 'x:y:1']"
                    + "\\ndependencies { testImplementation(/${ deps . current }/) }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [legacy: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0', current: 'x:y:1']"
                    + "\\ndependencies { testImplementation(/${ deps . legacy }/) }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [:]\\ndeps.legacy = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'"
                    + "\\ndependencies { testImplementation deps.legacy }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [:]\\ndeps.legacy = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'"
                    + "\\ndependencies { testImplementation deps.current }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [legacy: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0', current: 'x:y:1']"
                    + "\\ndependencies { testImplementation(/${ deps/* note */ . current }/) }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [legacy: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0', current: 'x:y:1']"
                    + "\\ndependencies { testImplementation(/${ deps/* note */ . legacy }/) }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef deps = ['legacy$core': 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0', legacy: [core: 'x:y:1']]"
                    + "\\ndependencies { testImplementation deps.legacy.core }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef deps = ['legacy.core': 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']" + "\\ndependencies { testImplementation deps }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation(group: 'g', name: '''artemis-java-test-sandbox''', version: '1') }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { testImplementation(group: 'g', name: $/artemis-java-test-sandbox/$, version: '1') }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [legacy: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0', current: 'x:y:1']"
                    + "\\ndependencies { testImplementation(deps['current']) }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [legacy: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0', current: 'x:y:1']"
                    + "\\ndependencies { testImplementation(deps['legacy']) }\\n||true",
            "|<project><properties><ares.version>2.2.1</ares.version></properties><dependencies><dependency><artifactId>other</artifactId><exclusions>"
                    + "<exclusion><groupId>de.tum.in.ase</groupId><artifactId>artemis-java-test-sandbox</artifactId></exclusion></exclusions>"
                    + "</dependency></dependencies></project>|false",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [current: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']"
                    + "\\ndependencies { testImplementation(/$deps.current['note']/.tokenize('[')[0]) }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndependencies { def note = 'a name: /artemis-java-test-sandbox/ b' }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = $/de.tum.in.ase:artemis-java-test-sandbox:1.13.0/$\\ndependencies { testImplementation legacy }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef d = [a: [c: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'], b: [c: 'x:y:1']]"
                    + "\\ndependencies { testImplementation d.b.c }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef d = [a: [c: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'], b: [c: 'x:y:1']]"
                    + "\\ndependencies { testImplementation d.a.c }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef d = [a: [c: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'], b: [c: 'x:y:1']]"
                    + "\\ndependencies { testImplementation d }\\n||true",
            "|<project><!-- replaced artemis-java-test-sandbox --><properties><ares.version>2.2.1</ares.version></properties></project>|false",
            "|<project><properties><ares.version>2.2.1</ares.version></properties><dependencies><dependency><artifactId> artemis-java-test-sandbox </artifactId>"
                    + "</dependency></dependencies></project>|true",
            "|<project><properties><ares.version>2.2.1</ares.version></properties><dependencies><dependency>"
                    + "<artifactId><![CDATA[artemis-java-test-sandbox]]></artifactId></dependency></dependencies></project>|true",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = (/* note */ 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0')\\ndependencies { testImplementation legacy }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef deps = [current: 'prefix']\\ndef legacy = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'"
                    + "\\ndependencies { testImplementation(\"$deps.current['$legacy']\".split(\"'\")[1]) }\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef legacy = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'"
                    + "\\ndependencies { testImplementation(\"prefix['$legacy']\".split(\"'\")[1]) }\\n||true" })
    void onlyADependencyOnAres1MakesTheBuildUnsupported(String gradleBuild, String mavenPom, boolean ares1) {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String gradle = gradleBuild == null ? null : gradleBuild.replace("\\n", "\n").replace("\\r", "\r");
        UnsupportedReason reason = new UnsupportedReason(gradle != null ? "build.gradle" : "pom.xml", UnsupportedReasonType.ARES_1);

        // A comment that mentions the library, e.g. after the migration to Ares 2, declares no dependency on it.
        if (ares1) {
            assertThat(evaluate(sources, new BuildFiles(gradle, mavenPom)).unsupportedReasons()).contains(reason);
        }
        else {
            assertThat(evaluate(sources, new BuildFiles(gradle, mavenPom)).unsupportedReasons()).noneMatch(unsupported -> unsupported.type() == UnsupportedReasonType.ARES_1);
        }
    }

    @Test
    void readsAnEntryOfAMapHoweverLongItsOtherEntriesAre() {
        // The entries of a map are reached in one pass over its brackets, so an unrelated entry of 1,100 characters does not hide the one after it.
        String deps = "def deps = [current: '%s', legacy: 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0']".formatted("x".repeat(1_100));
        String gradleBuild = "ext { aresVersion = '2.2.1' }\n%s\ndependencies { testImplementation deps.legacy }\n".formatted(deps);
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));

        assertThat(evaluate(sources, new BuildFiles(gradleBuild, null)).unsupportedReasons()).contains(new UnsupportedReason("build.gradle", UnsupportedReasonType.ARES_1));
    }

    @Test
    @Timeout(20)
    void readsAReferenceOfVeryManyNamesInTheSameStepsAsAShortOne() {
        // Keeping every name of a reference from one on would need the square of its length in characters, which a build file of 80 KB is enough for.
        String reference = "a" + ".a".repeat(40_000);
        String gradleBuild = "ext { aresVersion = '2.2.1' }\ndef a = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\ndependencies { testImplementation %s }\n"
                .formatted(reference);
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));

        // The declaration reads the entry a.a.…, which names no value of the build, so it declares no dependency on Ares 1.
        assertThat(evaluate(sources, new BuildFiles(gradleBuild, null)).unsupportedReasons()).noneMatch(unsupported -> unsupported.type() == UnsupportedReasonType.ARES_1);
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsTheAresVersionAfterALongCommentFullOfPinsQuickly() {
        // A pin-shaped line in a comment is no assignment the build reads, so it is not followed to the end of the comment again for every such line.
        String gradleBuild = "/*\n" + "aresVersion = '9.9.9' /*\n".repeat(10_000) + "*/\next { aresVersion = '2.2.1' }\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsTheAresVersionOfABuildFileFullOfPinsQuickly() {
        // Whether a pin declares a local variable is decided without reading the build file from its start again for every pin.
        String pins = "ext {\n" + "    aresVersion = '2.2.1'\n".repeat(40_000) + "}\n";
        assertThat((long) pins.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);
        assertThat(TestRepositoryFiles.parseAresVersion(pins, null)).contains("2.2.1");
        String localVariables = "void helper() {\n" + "    def aresVersion = '9.9.9'\n".repeat(35_000) + "}\next { aresVersion = '2.2.1' }\n";
        assertThat(TestRepositoryFiles.parseAresVersion(localVariables, null)).contains("2.2.1");
    }

    @Test
    void aClassThatExtendsANestedClassIsNotSupported() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // Middle inherits the tests of SortingTest, and Leaf inherits them through Middle, whose supertypes Artemis does not read.
        writeSource("test/de/example/Bridge.java", "package de.example;\n\nclass Bridge {\n    static class Middle extends SortingTest {\n    }\n}\n");
        writeSource("test/de/example/Leaf.java", "package de.example;\n\nclass Leaf extends Bridge.Middle {\n}\n");
        writeSource("SecurityPolicy.yaml", POLICY);

        assertUnsupported(UnsupportedReasonType.NESTED_SUPERCLASS, "de.example.Leaf");
    }

    @ParameterizedTest
    @ValueSource(strings = { "import de.other.Bridge;", "import de.other.*;" })
    void aClassThatExtendsANestedClassOfAnImportedTypeIsNotSupported(String importOfBridge) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // Bridge is imported, so Bridge.Middle names its member type, through which Leaf inherits the tests of SortingTest.
        writeSource("test/de/other/Bridge.java", "package de.other;\n\npublic class Bridge {\n    public static class Middle extends de.example.SortingTest {\n    }\n}\n");
        writeSource("test/de/example/Leaf.java", "package de.example;\n\n" + importOfBridge + "\n\nclass Leaf extends Bridge.Middle {\n}\n");
        writeSource("SecurityPolicy.yaml", POLICY);

        assertUnsupported(UnsupportedReasonType.NESTED_SUPERCLASS, "de.example.Leaf");
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void evaluatesALongChainOfTestClassesQuickly() throws IOException {
        // Each class is visited once from its superclass, and the classes a test class extends are followed only up to the limit, not again in full for every
        // class of the chain; the member types of each class are read once for the whole repository, without recursion.
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        StringBuilder chain = new StringBuilder("package de.example;\n\n");
        for (int index = 0; index < 20_000; index++) {
            chain.append("class C").append(index).append(" extends ").append(index == 19_999 ? "SortingTest" : "C" + (index + 1)).append(" {\n}\n");
        }
        assertThat((long) chain.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);
        writeSource("test/de/example/Chain.java", chain.toString());

        // One evaluation for all assertions, so that the time limit is not spent on evaluating the same chain three times.
        SandboxState state = evaluateFiles();
        assertThat(state.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(state.unsupportedReasons())
                .contains(new UnsupportedReason("de.example.C0", UnsupportedReasonType.TEST_CLASS_HIERARCHY_TOO_DEEP),
                        new UnsupportedReason("de.example.C0", UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY))
                .doesNotContain(new UnsupportedReason("de.example.C19999", UnsupportedReasonType.TEST_CLASS_HIERARCHY_TOO_DEEP));
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsABuildFileFullOfAres1NotationsAndDeclarationsQuickly() {
        // Whether a notation is declared or used by a declaration is decided without reading the declarations again for every notation.
        String gradleBuild = "def hint = 'de.tum.in.ase:artemis-java-test-sandbox'\n".repeat(10_000) + "dependencies { testImplementation other }\n".repeat(10_000);
        assertThat((long) gradleBuild.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(BuildFileSyntax.ares1Dependencies(new BuildFiles(gradleBuild, null)).any()).isFalse();
        assertThat(BuildFileSyntax.ares1Dependencies(new BuildFiles(gradleBuild + "dependencies { testImplementation hint }\n", null)).any()).isTrue();
    }

    @Test
    void theSignaturesOfAClassOfVeryManyAnnotatedMethodsAreReadOnce() {
        // The signatures are indexed by name once, so finding the one of each annotated method does not read all of them again, which would be quadratic.
        int count = 2_000;
        StringBuilder test = new StringBuilder("package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nimport de.tum.cit.ase.ares.api.Policy;\n\n"
                + "@de.tum.cit.ase.ares.api.jupiter.Public\n@Policy(value = \"SecurityPolicy.yaml\")\nclass SortingTest {\n");
        for (int i = 0; i < count; i++) {
            test.append("@Policy(activated=false)@Test void m").append(i).append("(int value){}\n");
        }
        List<AresTestSources.Summary> summaries = TestRepositoryFiles.summaries(Map.of("test/de/example/SortingTest.java", test.append("}\n").toString()));
        AresTestSources.TypeDeclaration type = AresTestSources.relevantType(summaries.getFirst()).orElseThrow();
        AtomicInteger reads = new AtomicInteger();
        List<AresTestCases.TestSignature> counted = new AbstractList<>() {

            @Override
            public AresTestCases.TestSignature get(int index) {
                reads.incrementAndGet();
                return type.testSignatures().get(index);
            }

            @Override
            public int size() {
                return type.testSignatures().size();
            }
        };
        AresTestSources.TypeDeclaration countingType = new AresTestSources.TypeDeclaration(type.simpleName(), type.qualifiedName(), type.superclass(), type.supertypes(),
                type.policies(), type.methodPolicies(), type.registersSandbox(), type.containsTests(), counted, type.methodSignatures(), type.memberTypes(), type.interfaceType());

        Map<String, String> signatures = TestRepositoryFiles.methodSignatures(countingType, TestRepositoryFiles.RestorationTypes.of(summaries));

        assertThat(signatures).hasSize(count).containsEntry("m1999", "m1999(int)");
        assertThat(reads.get()).isLessThanOrEqualTo(2 * count);
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aTestClassWithVeryManyDirectSupertypesReadsEachOfThemOnce() {
        // Each pending type keeps how far it has read its supertypes, so resolving one of them does not start the others again, which would be quadratic.
        int count = 20_000;
        StringBuilder interfaces = new StringBuilder("package de.example;\n\n");
        StringBuilder header = new StringBuilder("SortingTest implements ");
        for (int i = 0; i < count; i++) {
            interfaces.append("interface Wide").append(i).append(" {\n}\n");
            header.append(i == 0 ? "" : ", ").append("Wide").append(i);
        }
        String test = TEST_CLASS.formatted("de.example", "SortingTest").replace("class SortingTest", "class " + header).replace("    void runs()",
                "    void runs(java.util.Date date)");
        assertThat((long) interfaces.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);
        assertThat((long) test.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        SandboxState state = evaluate(Map.of("test/de/example/Wide.java", interfaces.toString(), "test/de/example/SortingTest.java", test),
                new BuildFiles("ext { aresVersion = '2.2.1' }\n", null));

        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAStringFullOfEscapedOrUnclosedInterpolationsQuickly() {
        // Each start of an interpolation is read once, also an escaped one or one that is not closed.
        String hint = "def hint = 'de.tum.in.ase:artemis-java-test-sandbox'\n";
        String escaped = hint + "dependencies { testImplementation \"" + "\\${".repeat(250_000) + "hint\" }\n";
        String unclosed = hint + "dependencies { testImplementation \"" + "$x{${".repeat(150_000) + "hint\" }\n";
        assertThat((long) escaped.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);
        assertThat((long) unclosed.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(BuildFileSyntax.ares1Dependencies(new BuildFiles(escaped, null)).any()).isFalse();
        assertThat(BuildFileSyntax.ares1Dependencies(new BuildFiles(unclosed, null)).any()).isFalse();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsDeeplyNestedInterpolationsQuickly() {
        // Strings within interpolations are read on a stack, without recursion, and each character once.
        String ares1 = "def ares1 = 'de.tum.in.ase:artemis-java-test-sandbox'\n";
        String closed = ares1 + "dependencies { testImplementation " + "\"${".repeat(150_000) + "ares1" + "}\"".repeat(150_000) + " }\n";
        String unclosed = ares1 + "dependencies { testImplementation " + "\"${".repeat(150_000) + "ares1 }\n";
        assertThat((long) closed.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(BuildFileSyntax.ares1Dependencies(new BuildFiles(closed, null)).any()).isTrue();
        assertThat(BuildFileSyntax.ares1Dependencies(new BuildFiles(unclosed, null)).any()).isFalse();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsABuildFileFullOfUnclosedSlashyStringsQuickly() {
        // Once a slashy string is not closed, no later one of its kind is either, so the rest of the file is not read again for each of them.
        String slashes = "x = /" + "\\/".repeat(450_000) + "\next { aresVersion = '2.2.1' }\n";
        assertThat(TestRepositoryFiles.parseAresVersion(slashes, null)).contains("2.2.1");
        String dollarSlashes = "x = (" + "$/(".repeat(300_000) + "\next { aresVersion = '2.2.1' }\n";
        assertThat(TestRepositoryFiles.parseAresVersion(dollarSlashes, null)).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ext { aresVersion = '2.2.1' }\n", "ext.aresVersion = '2.2.1'; // Ares 2\n", "ext.aresVersion = \"2.2.1\" /* Ares 2 */\n", "ext.aresVersion = '2.2.1'",
            "ext { aresVersion = '2.2.1' /* Ares 2 */ /* pinned */ }\n", "ext { aresVersion /* pinned */ = '2.2.1' }\n", "ext { aresVersion = /* pinned */ '2.2.1' }\n",
            "ext {\n    aresVersion = // pinned\n        '2.2.1'\n}\n", "ext {aresVersion = '2.2.1'}\n" })
    void aCompleteLiteralIsAPin(String gradleBuild) {
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        // The Gradle build decides the version, whatever the POM next to it pins.
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, "<project><properties><ares.version>2.3.0</ares.version></properties></project>")).contains("2.2.1");
    }

    @Test
    void aPinKeepsTheCommentsAroundItsAssignment() {
        assertThat(BuildFileSyntax.aresVersionPins("ext { aresVersion /* pinned */ = /* Ares 2 */ '2.2.1' }\n", BuildTool.GRADLE)).singleElement().satisfies(pin -> {
            assertThat(pin.group(1)).isEqualTo("aresVersion /* pinned */ = /* Ares 2 */ '");
            assertThat(pin.group(2)).isEqualTo("2.2.1");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "ext { aresVersion /* pinned */ = \"${base}.1\" }\n", "ext { aresVersion = /* pinned */ '2.2' + '.1' }\n" })
    void anAssignmentWithACommentThatPinsNoReadableVersionDoesNotFallBackToTheMavenPin(String gradleBuild) {
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, "<project><properties><ares.version>2.3.0</ares.version></properties></project>")).isEmpty();
    }

    @Test
    void aMavenProfileThatPinsTheAresVersionMakesTheBuildUnsupported() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String rootPin = "<project><properties><ares.version>2.2.1</ares.version></properties>";
        String profile = "<profiles><profile><activation><activeByDefault>true</activeByDefault></activation>"
                + "<properties><ares.version>2.3.0</ares.version></properties></profile></profiles>";
        var reason = new UnsupportedReason("pom.xml", UnsupportedReasonType.ARES_VERSION_IN_MAVEN_PROFILE);

        // While the profile is active, Maven uses its version instead of the one of the POM, which Artemis would read and change.
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + profile)).unsupportedReasons()).containsExactly(reason);
        assertThat(evaluate(sources, new BuildFiles(null, "<project>" + profile)).unsupportedReasons()).containsExactly(reason);
        // XML allows whitespace before the > of a tag.
        String spacedProfile = profile.replace("<profiles>", "<profiles >").replace("</profiles>", "</profiles\n>");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + spacedProfile)).unsupportedReasons()).containsExactly(reason);
        // A reference to another property replaces the version of the POM as well, e.g. with next.ares.version = 2.3.0.
        String referencingProfile = profile.replace("<ares.version>2.3.0</ares.version>", "<ares.version>${next.ares.version}</ares.version>");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + referencingProfile)).unsupportedReasons()).containsExactly(reason);
        // Maven reads a CDATA section as the text of the element.
        String cdataProfile = profile.replace("<ares.version>2.3.0</ares.version>", "<ares.version><![CDATA[2.3.0]]></ares.version>");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + cdataProfile)).unsupportedReasons()).containsExactly(reason);
        String spacedProperty = profile.replace("<ares.version>2.3.0</ares.version>", "<ares.version >2.3.0</ares.version\n>");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + spacedProperty)).unsupportedReasons()).containsExactly(reason);
        // A Gradle build that pins the version is the one the exercise uses, and a profile in a comment pins nothing.
        assertThat(evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", "<project>" + profile)).unsupportedReasons()).isEmpty();
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + "<!-- " + profile + " -->")).unsupportedReasons()).isEmpty();
        // Profiles that are not closed last to the end of the POM.
        String unclosedProfile = profile.replace("</profiles>", "");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + unclosedProfile)).unsupportedReasons()).containsExactly(reason);
    }

    @Test
    void readsADependencyAndAVersionOnlyWhereTheBuildDeclaresThem() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        // A dependencyManagement only pins the version of a dependency that is declared elsewhere, so the library is no dependency of this build.
        String managed = "<project><properties><ares.version>2.2.1</ares.version></properties><dependencyManagement><dependencies><dependency>"
                + "<groupId>de.tum.in.ase</groupId><artifactId>artemis-java-test-sandbox</artifactId></dependency></dependencies></dependencyManagement></project>";
        assertThat(evaluate(sources, new BuildFiles(null, managed)).unsupportedReasons()).isEmpty();
        // The text of a CDATA section is no markup, so a tag within it opens no element and hides no property of the project.
        String cdata = "<project><description><![CDATA[<tag>]]></description><properties><ares.version>2.2.1</ares.version></properties></project>";
        assertThat(TestRepositoryFiles.parseAresVersion(null, cdata)).contains("2.2.1");
        // A comment between the names of a receiver does not hide it, so the write to the map of its own still sets no project property.
        assertThat(TestRepositoryFiles.parseAresVersion("ext { aresVersion = '2.2.1' }\nversions. /* note */ aresVersion = '2.3.0'\n", null)).contains("2.2.1");
        // Groovy closes a string of tripled quotes with the last three quotes of a run, so the pin after it is code, in both quote styles.
        assertThat(TestRepositoryFiles.parseAresVersion("def label = \"${\"\"\"a\"\"\"\"}\"\next { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion("def label = '''a''''\next { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
        // The delimiter of the other kind within a comment or a CDATA section is part of its text and opens no section of its own.
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<project><!-- <![CDATA[ --><properties><ares.version>2.2.1</ares.version></properties></project>"))
                .contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion(null,
                "<project><description><![CDATA[<!--]]></description><properties><ares.version>2.2.1</ares.version></properties></project>")).contains("2.2.1");
    }

    @Test
    void readsAPomWhoseRootIsAPropertiesElement() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        // The properties of a POM are the children of its project or of a profile, so an element without a parent defines none, and reading it throws nothing.
        String rootProperties = "<properties><ares.version>2.2.1</ares.version></properties>";

        assertThat(TestRepositoryFiles.parseAresVersion(null, rootProperties)).isEmpty();
        assertThat(evaluate(sources, new BuildFiles(null, rootProperties)).unsupportedReasons())
                .contains(new UnsupportedReason("pom.xml", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
    }

    @Test
    @Timeout(30)
    void readsAPomOfVeryManyCommentsInTheSameStepsAsOneOfAFew() {
        // The next opening of each kind is searched again only once it lies behind, so the POM is read once however many comments it holds.
        String commented = "<project>" + "<!--x-->".repeat(120_000) + "<properties><ares.version>2.2.1</ares.version></properties></project>";

        assertThat(TestRepositoryFiles.parseAresVersion(null, commented)).contains("2.2.1");
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsAPomOfVeryManyDefinitionsBeforeAnUnclosedCommentInTheSameStepsAsOneOfAFew() {
        // Each definition reaches the comment that is not closed; its end is searched once, not again for each definition.
        String pom = "<project><properties>" + "<ares.version>".repeat(70_000) + "<!--" + " ".repeat(10_000)
                + "</properties><properties><ares.version>2.2.1</ares.version></properties></project>";

        // The rest of the POM is the comment, so it defines no version.
        assertThat(TestRepositoryFiles.parseAresVersion(null, pom)).isEmpty();
    }

    @Test
    @Timeout(30)
    void readsAPomOfVeryManyNestedElementsInTheSameStepsAsAShallowOne() {
        // The context of an element is kept while the elements are read, so no tag reads the ones above it again, which would be quadratic.
        String nested = "<project><build><plugins><plugin><configuration>" + "<a>".repeat(100_000)
                + "</configuration></plugin></plugins></build><properties><ares.version>2.2.1</ares.version></properties></project>";

        // The elements that are not closed hold the properties after them, so this POM pins no version Maven would read either.
        assertThat(TestRepositoryFiles.parseAresVersion(null, nested)).isEmpty();
    }

    @Test
    void readsTheAresVersionOnlyWhereTheBuildReadsIt() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        // A write to a map of its own sets no project property, so it neither pins the version nor disagrees with the pin that does.
        String ownObject = "ext { aresVersion = '2.2.1' }\ndef versions = [:]\nversions.aresVersion = '2.3.0'\n";
        assertThat(TestRepositoryFiles.parseAresVersion(ownObject, null)).contains("2.2.1");
        assertThat(evaluate(sources, new BuildFiles(ownObject, null)).unsupportedReasons()).isEmpty();
        // The project property itself counts, however it is written.
        assertThat(TestRepositoryFiles.parseAresVersion("project.ext.aresVersion = '2.2.1'\n", null)).contains("2.2.1");
        // The properties of a plugin configuration are the plugin's own, so an element of the same name there is no second pin.
        String pluginProperties = "<project><properties><ares.version>2.2.1</ares.version></properties><build><plugins><plugin><configuration>"
                + "<properties><ares.version>2.3.0</ares.version></properties></configuration></plugin></plugins></build></project>";
        assertThat(TestRepositoryFiles.parseAresVersion(null, pluginProperties)).contains("2.2.1");
        assertThat(evaluate(sources, new BuildFiles(null, pluginProperties)).unsupportedReasons()).isEmpty();
    }

    @Test
    void namesTheBuildFileThatRefersToAres1OrPinsNoVersion() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String ares1Pom = "<project><dependencies><dependency><artifactId>artemis-java-test-sandbox</artifactId></dependency></dependencies></project>";
        String ares1Gradle = "dependencies { testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' }\n";

        assertThat(evaluate(sources, new BuildFiles(null, ares1Pom)).unsupportedReasons()).containsExactly(new UnsupportedReason("pom.xml", UnsupportedReasonType.ARES_1),
                new UnsupportedReason("pom.xml", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        assertThat(evaluate(sources, new BuildFiles(ares1Gradle, null)).unsupportedReasons()).containsExactly(new UnsupportedReason("build.gradle", UnsupportedReasonType.ARES_1),
                new UnsupportedReason("build.gradle", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        assertThat(evaluate(sources, new BuildFiles(null, "<project/>")).unsupportedReasons())
                .containsExactly(new UnsupportedReason("pom.xml", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        // A Gradle build that assigns the version decides it, also if Artemis cannot read it, so the pin of the POM next to it does not count.
        assertThat(evaluate(sources, new BuildFiles("ext { aresVersion = \"${base}.1\" }\n", "<project><properties><ares.version>2.2.1</ares.version></properties></project>"))
                .unsupportedReasons()).containsExactly(new UnsupportedReason("build.gradle", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        assertThat(evaluate(sources, new BuildFiles(null, null)).unsupportedReasons())
                .containsExactly(new UnsupportedReason("build.gradle", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        // Each build file that declares the library is named, so a POM that declares it next to a Gradle build that does not names the POM.
        assertThat(evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", ares1Pom)).unsupportedReasons())
                .containsExactly(new UnsupportedReason("pom.xml", UnsupportedReasonType.ARES_1));
        assertThat(evaluate(sources, new BuildFiles(ares1Gradle + "ext { aresVersion = '2.2.1' }\n", ares1Pom)).unsupportedReasons())
                .containsExactly(new UnsupportedReason("build.gradle", UnsupportedReasonType.ARES_1), new UnsupportedReason("pom.xml", UnsupportedReasonType.ARES_1));
    }

    @Test
    void aBlankPolicyPathNamesNoPolicyFile() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("SecurityPolicy.yaml", " "));

        SandboxState state = evaluate(sources, new BuildFiles("ext {\n    aresVersion = '2.2.1'\n}\n", null));

        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(state.policyFiles()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "def example = /aresVersion = '2.3.0'/\n", "def example = $/aresVersion = '2.3.0'/$\n", "def example() {\n    return /aresVersion = '2.3.0'/\n}\n" })
    void ignoresAresVersionsInGradleSlashyStrings(String example) {
        assertThat(TestRepositoryFiles.parseAresVersion(example + "ext { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
    }

    @Test
    void readsTheMavenPinAfterAPluginWithAGreaterThanSignInAnAttribute() {
        // The > in the quoted value does not end the tag, so the properties after the build section are still those of the project.
        String pom = "<project><build><plugins><plugin><configuration><target><echo message=\">\"/></target></configuration></plugin></plugins></build>"
                + "<properties><ares.version>2.2.1</ares.version></properties></project>";
        assertThat(TestRepositoryFiles.parseAresVersion(null, pom)).contains("2.2.1");
    }

    @Test
    void aSlashyStringMayStartAfterALineBreakThatEndsAStatement() {
        // The line break ends the statement, so the / opens a slashy string whose text is no pin.
        assertThat(TestRepositoryFiles.parseAresVersion("def n = 1\n/aresVersion = '9.9.9';/\next { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
        // A lone carriage return is a line break, too.
        assertThat(TestRepositoryFiles.parseAresVersion("def n = 1\r/aresVersion = '9.9.9';/\rext { aresVersion = '2.2.1' }\r", null)).contains("2.2.1");
        // Within parentheses the expression goes on, so the / divides.
        assertThat(TestRepositoryFiles.parseAresVersion("def n = (1\n/ 2)\next { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "'", "\"" })
    void aLineContinuationWithACarriageReturnStaysInItsString(String quote) {
        // In a file with CRLF line breaks, the backslash continues the string over the whole line break.
        String other = "'".equals(quote) ? "\"" : "'";
        String gradle = "def note = " + quote + "a\\\r\naresVersion = " + other + "9.9.9" + other + quote + "\r\next { aresVersion = '2.2.1' }\r\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradle, null)).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "def half = total / 2\n", "def half = n++ / 2\n", "def half = n-- / 2\n", "def half = this / 2\n", "def half = (total) / 2\n",
            "def half = values[0] / 2\n", "def half = { total } / 2\n", "def half = \"total\" / 2\n" })
    void readsAnAresVersionAfterADivision(String division) {
        // A / after an operand divides and opens no slashy string, which would otherwise hide the pin after it.
        assertThat(TestRepositoryFiles.parseAresVersion(division + "ext { aresVersion = '2.2.1' }\ndef third = total / 3\n", null)).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "def notes = \"\"\"\naresVersion = '9.9.9'\n\"\"\"\n", "def notes = '''aresVersion = \"9.9.9\"'''\n", "def quote = 'it\\'s aresVersion = \"9.9.9\"'\n",
            "def path = $/ $$ $/ aresVersion = '9.9.9' /$\n", "def pattern = / \\/ aresVersion = '9.9.9' /\n" })
    void ignoresAresVersionsInGradleStringsWithEscapesAndTripleQuotes(String example) {
        assertThat(TestRepositoryFiles.parseAresVersion(example + "ext { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ext { aresVersion = '2.2.1' }\n/* aresVersion = '9.9.9'", "ext { aresVersion = '2.2.1' }\n// aresVersion = '9.9.9'",
            "ext { aresVersion = '2.2.1' }\ndef notes = 'aresVersion = \"9.9.9\"", "def notes = 'unclosed\next { aresVersion = '2.2.1' }\n",
            "def broken = + /\next { aresVersion = '2.2.1' }\n", "ext { aresVersion = '2.2.1' }\napply",
            "ext { aresVersion = '2.2.1' }\ndef notes = \"\"\"\naresVersion = '9.9.9'\n", "ext { aresVersion = '2.2.1' }\ndef notes = \"costs $",
            "ext { aresVersion = '2.2.1' }\ndef notes = \"$base", "ext { aresVersion = '2.2.1' }\ndef path = $/$$", "ext { aresVersion = '2.2.1' }\ndef path = $/${''}$$$" })
    void readsTheAresVersionNextToCommentsAndStringsThatAreNotClosed(String gradleBuild) {
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion(null,
                "<project><properties><ares.version>2.2.1</ares.version>\n<!-- <ares.version>9.9.9</ares.version></properties></project>")).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "def helper() {\n    def aresVersion = '2.3.0'\n    return aresVersion\n}\n", "tasks.register('notes') {\n    String aresVersion = \"2.3.0\"\n}\n",
            "def describe = {\n    final aresVersion = '2.3.0'\n}\n", "def helper() {\n    /* local */def aresVersion = '2.3.0'\n}\n" })
    void aLocalVariableOfAGradleMethodOrClosureIsNoPin(String helper) {
        assertThat(TestRepositoryFiles.parseAresVersion(helper + "ext { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ext { aresVersion = '2.2' + '.1' }\n", "ext { aresVersion = \"${base}.1\" }\n", "ext.aresVersion = '2.2.1'.trim()\n",
            "ext { aresVersion = '2.2.1' }\next.aresVersion = \"${base}.1\"\n", "ext { aresVersion = '2.2.' /* comment */ + '1' }\n",
            "ext.aresVersion = '2.2.' /* first */ /* multi\nline */ + '1'\n", "project.ext.aresVersion = '2.3.0'\nproject.ext.aresVersion = '2.2.1'\n",
            "def base = '9.9.9'\next {\n    aresVersion = // note\rbase\n        '2.2.1'\n}\n" })
    void aGradleExpressionOrPinsOfDifferentVersionsPinNoVersion(String gradleBuild) {
        // Artemis can read neither the version of an expression nor the one of two different pins, of which the later one wins in Gradle.
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).isEmpty();
    }

    @Test
    void pinsOfTheSameVersionAndComparisonsPinIt() {
        assertThat(TestRepositoryFiles.parseAresVersion("project.ext.aresVersion = '2.2.1'\nproject.ext.aresVersion = '2.2.1'\n", null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion("ext { aresVersion = '2.2.1' }\nif (aresVersion == '2.2.1') { println 'Ares 2' }\n", null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<project><properties><ares.version >2.2.1</ares.version\n></properties></project>")).contains("2.2.1");
        // A reference to another property is no pin, and next to a pin it leaves the version the build uses unknown.
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<project><properties><ares.version>${base.version}</ares.version></properties></project>")).isEmpty();
        assertThat(TestRepositoryFiles.parseAresVersion(null,
                "<project><properties><ares.version>2.2.1</ares.version></properties><properties><ares.version>${base.version}</ares.version></properties></project>")).isEmpty();
    }

    @Test
    void reportsThePartsOfAresTheTestsUseBesidesTheSandbox() throws IOException {
        writeBuildFile();
        writeSource(TestRepositoryFiles.POLICY_FILE_NAME, POLICY);
        writeSource("test/de/example/SortingTest.java", """
                package de.example;

                import static de.tum.cit.ase.ares.api.util.ReflectionTestUtils.*;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.StrictTimeout;
                import de.tum.cit.ase.ares.api.jupiter.*;
                import de.tum.cit.ase.ares.api.structural.*;

                // de.tum.cit.ase.ares.api.InAComment is no use
                @Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                @StrictTimeout(5)
                class SortingTest {

                    private static final String TEXT = "de.tum.cit.ase.ares.api.InAString";

                    @Test
                    void runs() {
                        de.tum.cit.ase.ares.api.structural.ClassTestProvider provider = null;
                    }
                }
                """);
        writeTestClass("test/de/example/OnlySandboxTest.java", "de.example", "OnlySandboxTest");

        // The jupiter markers and the policy belong to the sandbox, and a name in a comment or a string is no use.
        assertThat(evaluateFiles().aresApiUses()).containsExactly(new AresApiUse("test/de/example/SortingTest.java", "StrictTimeout"),
                new AresApiUse("test/de/example/SortingTest.java", "structural.*"), new AresApiUse("test/de/example/SortingTest.java", "structural.ClassTestProvider"),
                new AresApiUse("test/de/example/SortingTest.java", "util.ReflectionTestUtils"));
    }

    /**
     * @return a test class like {@link #TEST_CLASS} that a subclass in another package can extend
     */
    private static String publicTestClass(String packageName, String className) {
        return TEST_CLASS.formatted(packageName, className).replace("\nclass ", "\npublic class ");
    }

    @Test
    void aPolicyOnATestMethodIsReadForThatTestCase() throws IOException {
        writeBuildFile();
        writeSource(TestRepositoryFiles.POLICY_FILE_NAME, POLICY);
        writeSource("Stress.yaml", POLICY);
        writeSource("test/de/example/SortingTest.java", """
                package de.example;

                import org.junit.jupiter.api.Test;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class SortingTest {

                    @de.tum.cit.ase.ares.api.Policy(value = "Stress.yaml")
                    @Test
                    void sortsManyElements() {
                    }
                }
                """);

        SandboxState state = evaluateFiles();

        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(state.policyFiles()).extracting(PolicyFile::policyPath, PolicyFile::referencedBy)
                .containsExactly(tuple("SecurityPolicy.yaml", List.of("de.example.SortingTest")), tuple("Stress.yaml", List.of("de.example.SortingTest#sortsManyElements")));
        assertThat(state.policyFiles()).allSatisfy(policyFile -> assertThat(policyFile.missingTestClasses()).isEmpty());
    }

    @Test
    void policyPathsThatNameTheSameFileAreOnePolicyFile() throws IOException {
        writeBuildFile();
        writeSource(TestRepositoryFiles.POLICY_FILE_NAME, POLICY);
        String methodPolicy = "    @de.tum.cit.ase.ares.api.Policy(value = \"./test/../SecurityPolicy.yaml\")\n";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n", methodPolicy + "    @Test\n"));

        SandboxState state = evaluateFiles();

        // An annotation gives its policy path in normalized form, so both spellings name one policy file with both references.
        List<String> references = List.of("de.example.SortingTest", "de.example.SortingTest#runs");
        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(state.policyFiles()).extracting(PolicyFile::policyPath, PolicyFile::referencedBy).containsExactly(tuple("SecurityPolicy.yaml", references));
    }

    @Test
    void anActiveTestMethodInASwitchedOffTestClassIsUnsupported() throws IOException {
        writeBuildFile();
        String switchedOff = TEST_CLASS.formatted("de.example", "SortingTest").replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION,
                SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/example/SortingTest.java", switchedOff.replace("    @Test\n", "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // Ares runs the test method with the sandbox, so reporting the class as switched off would hide it.
        assertUnsupported(UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS, "de.example.SortingTest");
    }

    @Test
    void aSwitchedOffSubclassThatInheritsAnActiveTestMethodIsUnsupported() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/MoreSortingTest.java", "package de.example;\n\nimport de.tum.cit.ase.ares.api.jupiter.Public;\n\n@Public\n"
                + SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION + "\nclass MoreSortingTest extends SortingTest {\n}\n");
        writeSource("SecurityPolicy.yaml", POLICY);
        assertThat(evaluateFiles().unsupportedReasons()).isEmpty();

        // Ares reads the annotation of the inherited test method first, so the subclass runs it with the sandbox.
        String withMethodPolicy = TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n",
                "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n");
        writeSource("test/de/example/SortingTest.java", withMethodPolicy);

        assertUnsupported(UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @CsvSource({ "de.example, void, false", "de.other, void, true", "de.other, public void, false" })
    void aSwitchedOffSubclassThatOverridesTheActiveTestMethodRunsItWithoutTheSandbox(String subclassPackage, String declaration, boolean unsupported) throws IOException {
        writeBuildFile();
        String withMethodPolicy = publicTestClass("de.example", "SortingTest").replace("    @Test\n    void runs()",
                "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    " + declaration + " runs()");
        writeSource("test/de/example/SortingTest.java", withMethodPolicy);
        String override = """
                package %s;

                import org.junit.jupiter.api.Test;

                import de.example.SortingTest;
                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    public void runs() {
                    }
                }
                """.formatted(subclassPackage, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/" + subclassPackage.replace('.', '/') + "/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // JUnit runs the override, which has no annotation of its own, unless a package-private method of another package cannot be overridden.
        assertKeepsAnInheritedActivePolicy(subclassPackage + ".MoreSortingTest", unsupported);
    }

    @ParameterizedTest
    @CsvSource({ "java.util.Date, false", "java.sql.Date, true" })
    void anOverrideMustTakeTheSameParameterTypesAsTheInheritedTestMethod(String importedDate, boolean unsupported) throws IOException {
        writeBuildFile();
        String withMethodPolicy = publicTestClass("de.example", "SortingTest").replace("    @Test\n    void runs()",
                "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)");
        writeSource("test/de/example/SortingTest.java", withMethodPolicy);
        String override = """
                package de.other;

                import %s;

                import org.junit.jupiter.api.Test;

                import de.example.SortingTest;
                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    public void runs(Date date) {
                    }
                }
                """.formatted(importedDate, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/other/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // A method with a parameter of another type with the same simple name is an overload, so the inherited test still runs with the sandbox.
        assertKeepsAnInheritedActivePolicy("de.other.MoreSortingTest", unsupported);
    }

    @Test
    void anOverrideWhoseParameterTypesComeFromWildcardImportsKeepsTheInheritedPolicy() throws IOException {
        writeBuildFile();
        String testImport = "import org.junit.jupiter.api.Test;";
        String withWildcardImport = TEST_CLASS.formatted("de.example", "SortingTest").replace(testImport, "import java.util.*;\n\n" + testImport);
        String methodPolicy = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n";
        String parent = withWildcardImport.replace("    @Test\n    void runs()", methodPolicy + "    @Test\n    void runs(Date date)");
        writeSource("test/de/example/SortingTest.java", parent);
        String override = """
                package de.example;

                import java.sql.*;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    void runs(Date date) {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // Date may be java.util.Date in one file and java.sql.Date in the other, so the inherited test may still run with the sandbox.
        assertUnsupported(UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "<Date extends java.sql.Date>", "<X, Date extends java.sql.Date>", "<@Flag Date extends java.sql.Date>",
            "<@Wrap(@Flag(true)) Date extends java.sql.Date>", "<@Flag(1 > 0) Date extends java.sql.Date>" })
    void anOverrideWhoseParameterTypeIsATypeVariableKeepsTheInheritedPolicy(String typeParameters) throws IOException {
        writeBuildFile();
        writeTypeAnnotations();
        String methodPolicy = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n";
        String annotated = methodPolicy + "    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String override = """
                package de.example;

                import java.util.Date;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    public %s void runs(Date date) {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION, typeParameters);
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // The type variable Date erases to java.sql.Date, so runs(Date) is an overload and the inherited test still runs with the sandbox.
        assertUnsupported(UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "T extends java.util.Date|java.util.Date|java.util.Date|false|",
            "T extends java.util.Date & java.io.Serializable|java.util.Date|java.util.Date|false|", "T extends Date|java.util.Date|java.util.Date|false|",
            "T|java.lang.Object|java.lang.Object|false|", "T extends java.util.Date|java.util.Date|java.sql.Timestamp|true|",
            "T extends Other|Other|Other|true|org.example.library.*" })
    void anOverrideOfATestWithATypeVariableParameterMatchesTheErasureOfTheVariable(String typeParameter, String typeArgument, String parameterType, boolean unsupported,
            String libraryImport) throws IOException {
        writeBuildFile();
        // Other comes from a library on the classpath through a wildcard import, so Java resolves it, but Artemis only reads the sources of the repository.
        String imports = libraryImport == null ? "" : "import " + libraryImport + ";\n\n";
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(T value)";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("class SortingTest {", "class SortingTest<" + typeParameter + "> {")
                .replace("    @Test\n    void runs()", annotated)
                .replace("import org.junit.jupiter.api.Test;", "import java.util.Date;\n\n" + imports + "import org.junit.jupiter.api.Test;");
        writeSource("test/de/example/SortingTest.java", parent);
        writeSource("test/de/example/MoreSortingTest.java",
                importingOverride("MoreSortingTest extends SortingTest<" + typeArgument + ">", "public void runs(" + parameterType + " value)")
                        .replace("import org.junit.jupiter.api.Test;", imports + "import org.junit.jupiter.api.Test;"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // runs(T) erases to its leftmost bound, or to Object without one; an override with that type replaces it, so the switched-off subclass inherits no
        // active method policy. runs(Timestamp) in a subclass of SortingTest<Date> is an overload, and a bound the file does not resolve stays unknown, so
        // both keep the inherited test.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", unsupported);
    }

    @ParameterizedTest
    @CsvSource({ "a.Outer, false", "b.Outer, true" })
    void anOverrideMustNameTheSameOuterTypeForANestedParameterType(String childImport, boolean unsupported) throws IOException {
        writeBuildFile();
        for (String outerPackage : List.of("a", "b")) {
            writeSource("test/" + outerPackage + "/Outer.java", "package " + outerPackage + ";\n\npublic class Outer {\n\n    public static class Inner {\n    }\n}\n");
        }
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(Outer.Inner value)";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated);
        writeSource("test/de/example/SortingTest.java", parent.replace("import org.junit.jupiter.api.Test;", "import a.Outer;\nimport org.junit.jupiter.api.Test;"));
        String override = """
                package de.example;

                import %s;
                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    public void runs(Outer.Inner value) {
                    }
                }
                """.formatted(childImport, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // Outer.Inner names a.Outer.Inner in one file and b.Outer.Inner in the other, so only the same import makes it an override.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", unsupported);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "MoreSortingTest|    java.util.Map<String, Date> dates;|false", "MoreSortingTest<Date extends java.sql.Date>||true",
            "MoreSortingTest<@Flag(1 > 0) Date>||true" })
    void onlyATypeVariableInScopeShadowsAnImportedParameterType(String declaration, String field, boolean unsupported) throws IOException {
        writeBuildFile();
        writeTypeAnnotations();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String override = """
                package de.example;

                import java.util.Date;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class %s extends SortingTest {

                %s

                    @Test
                    public void runs(Date date) {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION, declaration, field == null ? "" : field);
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // Date in the type argument of a field declares nothing, so runs(Date) overrides the inherited test; a type variable of the class shadows the import.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", unsupported);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "Date||java.util.Date|java.util.Date|Date", "Outer|public static class Inner { }|a.Outer.Inner|a.Outer|Outer.Inner" })
    void anOverrideWhoseParameterTypeIsAnInheritedMemberTypeKeepsTheInheritedPolicy(String member, String memberBody, String parentType, String childImport, String childType)
            throws IOException {
        writeBuildFile();
        writeSource("test/a/Outer.java", "package a;\n\npublic class Outer {\n\n    public static class Inner {\n    }\n}\n");
        String memberType = "    public static class " + member + " {\n" + (memberBody == null ? "" : "        " + memberBody + "\n") + "    }\n\n";
        String annotated = memberType + "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(" + parentType + " value)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String override = """
                package de.example;

                import %s;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    public void runs(%s value) {
                    }
                }
                """.formatted(childImport, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION, childType);
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // The inherited member type of SortingTest shadows the import, so the method is an overload and the inherited test still runs with the sandbox.
        assertUnsupported(UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @CsvSource({ "'', false", "MoreSortingTest, true", "Shapes, true", "SortingTest, true" })
    void aMemberTypeInScopeChangesAQualifiedParameterTypeThatStartsInLowerCase(String declaringClass, boolean unsupported) throws IOException {
        writeBuildFile();
        writeSource("test/a/Inner.java", "package a;\n\npublic class Inner {\n}\n");
        String memberType = "    public static class a {\n\n        public static class Inner {\n        }\n    }\n\n";
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(a.Inner value)";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated);
        // The superclass keeps its member type to itself: a private member type is not inherited.
        String privateMemberType = memberType.replace("    public static class a", "    private static class a");
        writeSource("test/de/example/SortingTest.java",
                "SortingTest".equals(declaringClass) ? parent.replace("class SortingTest {\n\n", "class SortingTest {\n\n" + privateMemberType) : parent);
        // A superinterface of the subclass in another file may declare the member type, too.
        writeSource("test/de/example/Shapes.java", "package de.example;\n\ninterface Shapes {\n\n" + ("Shapes".equals(declaringClass) ? memberType : "") + "}\n");
        String override = """
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest implements Shapes {

                %s    @Test
                    public void runs(a.Inner value) {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION, "MoreSortingTest".equals(declaringClass) ? memberType : "");
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // a.Inner names the type Inner of the package a in both classes, so the subclass overrides the test. A member type a in scope of only one of the two
        // makes it the member type a.Inner there: declared in the subclass, inherited from its superinterface, or private in the superclass, which the subclass
        // does not inherit. The method is then an overload and the inherited test still runs with the sandbox.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", unsupported);
    }

    @Test
    void anOverrideWhoseParameterTypeIsShadowedByAMemberTypeKeepsTheInheritedPolicy() throws IOException {
        writeBuildFile();
        String methodPolicy = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", methodPolicy + "    @Test\n    void runs(java.util.Date date)");
        writeSource("test/de/example/SortingTest.java", parent);
        String override = """
                package de.example;

                import java.util.Date;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    static class Date {
                    }

                    @Test
                    void runs(Date date) {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // The member type MoreSortingTest.Date shadows the import, so runs(Date) is an overload and the inherited test still runs with the sandbox.
        assertUnsupported(UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS, "de.example.MoreSortingTest");
    }

    @ParameterizedTest
    @CsvSource({ "de.example, true", "de.other, false" })
    void aPackagePrivateMemberTypeIsInheritedOnlyInItsPackage(String subclassPackage, boolean unsupported) throws IOException {
        writeBuildFile();
        String annotated = "    static class Date {\n    }\n\n    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", publicTestClass("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String override = """
                package %s;

                import java.util.Date;

                import org.junit.jupiter.api.Test;

                import de.example.SortingTest;
                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    public void runs(Date date) {
                    }
                }
                """.formatted(subclassPackage, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/" + subclassPackage.replace('.', '/') + "/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // SortingTest.Date shadows the import only in a subclass of its own package, where runs(Date) is an overload rather than an override.
        assertKeepsAnInheritedActivePolicy(subclassPackage + ".MoreSortingTest", unsupported);
    }

    @ParameterizedTest
    @CsvSource({ "de.example, true", "de.other, false" })
    void aPackagePrivateMemberTypeIsInheritedOnlyThroughClassesOfItsPackage(String middlePackage, boolean unsupported) throws IOException {
        writeBuildFile();
        String annotated = "    static class Date {\n    }\n\n    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", publicTestClass("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String middle = """
                package %s;

                import de.example.SortingTest;
                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                public class MiddleSortingTest extends SortingTest {
                }
                """.formatted(middlePackage, SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION);
        writeSource("test/" + middlePackage.replace('.', '/') + "/MiddleSortingTest.java", middle);
        String leaf = importingOverride("MoreSortingTest extends MiddleSortingTest", "public void runs(Date date)");
        String imports = "import java.util.Date;\n\nimport " + middlePackage + ".MiddleSortingTest;\n";
        writeSource("test/de/example/MoreSortingTest.java", leaf.replace("import java.util.Date;\n", imports));
        writeSource("SecurityPolicy.yaml", POLICY);

        // A class of another package does not inherit SortingTest.Date, so neither do its subclasses, even in the package of SortingTest. The active
        // MiddleSortingTest inherits runs(java.util.Date) with its own policy in both cases.
        var middleInherits = new UnsupportedReason(middlePackage + ".MiddleSortingTest", UnsupportedReasonType.INHERITED_METHOD_POLICY);
        var leafKeeps = new UnsupportedReason("de.example.MoreSortingTest", UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS);
        assertThat(evaluateFiles().unsupportedReasons()).containsExactlyInAnyOrderElementsOf(unsupported ? List.of(middleInherits, leafKeeps) : List.of(middleInherits));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aSupertypeThatSeveralBranchesOfTheHierarchyShareIsVisitedOnce(boolean baseDeclaresDate) throws IOException {
        writeBuildFile();
        // 30 layers of two interfaces that each extend both interfaces of the layer below: visiting every path would take about 2^30 steps per interface.
        for (int layer = 0; layer < 30; layer++) {
            String supertypes = layer == 0 ? "" : " extends Layer" + (layer - 1) + "A, Layer" + (layer - 1) + "B";
            for (String side : List.of("A", "B")) {
                // Only one interface at the bottom declares a member type, so its name stays unambiguous and finding it takes the traversal of the whole graph.
                String body = layer == 0 && baseDeclaresDate && "A".equals(side) ? " {\n\n    class Date {\n    }\n}\n" : " {\n}\n";
                writeSource("test/de/example/Layer" + layer + side + ".java", "package de.example;\n\ninterface Layer" + layer + side + supertypes + body);
            }
        }
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/example/MoreSortingTest.java", importingOverride("MoreSortingTest extends SortingTest implements Layer29A, Layer29B", "public void runs(Date date)"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // The member type Layer0A.Date shadows the import, so runs(Date) is an overload and the inherited test still runs with the sandbox. Without it,
        // runs(Date) overrides the inherited test.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", baseDeclaresDate);
    }

    @ParameterizedTest
    // JUnit runs no test method that a subclass overrides, also if the override is no test itself. A call of the method with type arguments, e.g. in the
    // initializer of a field, overrides nothing.
    @CsvSource({ "'', true", "'    @Test\n    void runs() {\n    }\n', false", "'    @Override\n    void runs() {\n    }\n\n    @Test\n    void sorts() {\n    }\n', false",
            "'    final Object all = this.<String>runs();\n\n    @Test\n    void sorts() {\n    }\n', true",
            "'    {\n        this.<java.util.List<String>>runs();\n    }\n\n    @Test\n    void sorts() {\n    }\n', true" })
    void anActiveSubclassThatInheritsATestMethodWithItsOwnPolicyIsUnsupported(String override, boolean unsupported) throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    void runs()";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String subclass = TEST_CLASS.formatted("de.example", "MoreSortingTest").replace("class MoreSortingTest", "class MoreSortingTest extends SortingTest");
        writeSource("test/de/example/MoreSortingTest.java", subclass.replace("    @Test\n    void runs() {\n    }\n", override.replace("\\n", "\n")));
        writeSource("SecurityPolicy.yaml", POLICY);

        // Ares runs the inherited runs() of MoreSortingTest with the annotation of SortingTest#runs, whatever policy MoreSortingTest is assigned to.
        UnsupportedReason reason = new UnsupportedReason("de.example.MoreSortingTest", UnsupportedReasonType.INHERITED_METHOD_POLICY);
        if (unsupported) {
            assertThat(evaluateFiles().unsupportedReasons()).contains(reason);
        }
        else {
            assertThat(evaluateFiles().unsupportedReasons()).doesNotContain(reason);
        }
    }

    @ParameterizedTest
    // A constructor overrides nothing, also if an inherited test method has its name. A method with that name does, and the dimensions of the array it
    // returns may follow its parameters.
    @CsvSource({ "public MoreSortingTest(), true", "public DynamicTest[] MoreSortingTest(), false", "public DynamicTest MoreSortingTest()[], false" })
    void onlyAMethodOfTheSubclassOverridesAnInheritedTestMethod(String declaration, boolean unsupported) throws IOException {
        writeBuildFile();
        String imports = "import org.junit.jupiter.api.DynamicTest;\nimport org.junit.jupiter.api.Test;\nimport org.junit.jupiter.api.TestFactory;";
        String factory = "    @TestFactory\n    public DynamicTest[] MoreSortingTest() {\n        return null;\n    }\n\n    @Test\n    void runs()";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("import org.junit.jupiter.api.Test;", imports);
        writeSource("test/de/example/SortingTest.java", parent.replace("    @Test\n    void runs()", "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n" + factory));
        String body = declaration.contains("DynamicTest") ? "        return null;\n" : "";
        String member = "    " + declaration + " {\n" + body + "    }\n\n    @Test\n    void runs()";
        String subclass = TEST_CLASS.formatted("de.example", "MoreSortingTest").replace("import org.junit.jupiter.api.Test;", imports);
        String extending = subclass.replace("class MoreSortingTest", "class MoreSortingTest extends SortingTest");
        writeSource("test/de/example/MoreSortingTest.java", extending.replace("    @Test\n    void runs()", member));
        writeSource("SecurityPolicy.yaml", POLICY);

        UnsupportedReason reason = new UnsupportedReason("de.example.MoreSortingTest", UnsupportedReasonType.INHERITED_METHOD_POLICY);
        if (unsupported) {
            assertThat(evaluateFiles().unsupportedReasons()).contains(reason);
        }
        else {
            assertThat(evaluateFiles().unsupportedReasons()).doesNotContain(reason);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void anAnnotatedOverrideSharesItsNameOnlyWithInheritedTestsThatAreNotOverridden(boolean overridesBoth) throws IOException {
        writeBuildFile();
        String imports = "import org.junit.jupiter.api.Test;\nimport org.junit.jupiter.params.ParameterizedTest;\nimport org.junit.jupiter.params.provider.ValueSource;";
        String overload = "\n    @ParameterizedTest\n    @ValueSource(ints = 1)\n    void runs(int size) {\n    }\n";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("import org.junit.jupiter.api.Test;", imports);
        writeSource("test/de/example/SortingTest.java", parent.replace("    void runs() {\n    }\n", "    void runs() {\n    }\n" + overload));
        String overrides = "    void runs() {\n    }\n" + (overridesBoth ? "\n    @Override\n    void runs(int size) {\n    }\n" : "");
        String subclass = TEST_CLASS.formatted("de.example", "MoreSortingTest").replace("class MoreSortingTest", "class MoreSortingTest extends SortingTest");
        String annotated = subclass.replace("    @Test\n", "    @de.tum.cit.ase.ares.api.Policy(\"Stress.yaml\")\n    @Test\n");
        writeSource("test/de/example/MoreSortingTest.java", annotated.replace("    void runs() {\n    }\n", overrides));
        writeSource("SecurityPolicy.yaml", POLICY);
        writeSource("Stress.yaml", POLICY);

        // SortingTest declares runs() and runs(int). If MoreSortingTest overrides both, its annotated runs() is the only test of that name it runs. Otherwise
        // the inherited runs(int) runs next to it under the same name, and an entry could not tell which of the two uses which policy.
        UnsupportedReason reason = new UnsupportedReason("de.example.MoreSortingTest", UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
        if (overridesBoth) {
            assertThat(evaluateFiles().unsupportedReasons()).doesNotContain(reason);
        }
        else {
            assertThat(evaluateFiles().unsupportedReasons()).contains(reason);
        }
    }

    @ParameterizedTest
    // A test method of the subclass that shares the name of the inherited runs() runs next to it; with an annotation of its own, an entry could not tell
    // which of the two uses which policy. Without one, both use the policy of the class, and an override is the only runs() that JUnit runs.
    @CsvSource({ "'@de.tum.cit.ase.ares.api.Policy(\"Stress.yaml\")', '@ParameterizedTest\n    @ValueSource(ints = 1)\n    void runs(int size)', true",
            "'', '@ParameterizedTest\n    @ValueSource(ints = 1)\n    void runs(int size)', false",
            "'@de.tum.cit.ase.ares.api.Policy(\"Stress.yaml\")', '@Test\n    void runs()', false" })
    void anAnnotatedTestMethodThatSharesTheNameOfAnInheritedTestIsUnsupported(String annotation, String declaration, boolean unsupported) throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String subclass = TEST_CLASS.formatted("de.example", "MoreSortingTest").replace("class MoreSortingTest", "class MoreSortingTest extends SortingTest")
                .replace("import org.junit.jupiter.api.Test;",
                        "import org.junit.jupiter.api.Test;\nimport org.junit.jupiter.params.ParameterizedTest;\n" + "import org.junit.jupiter.params.provider.ValueSource;")
                .replace("    @Test\n    void runs()", "    " + (annotation.isEmpty() ? "" : annotation + "\n    ") + declaration.replace("\\n", "\n"));
        writeSource("test/de/example/MoreSortingTest.java", subclass);
        writeSource("SecurityPolicy.yaml", POLICY);
        writeSource("Stress.yaml", POLICY);

        UnsupportedReason reason = new UnsupportedReason("de.example.MoreSortingTest", UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE);
        if (unsupported) {
            assertThat(evaluateFiles().unsupportedReasons()).contains(reason);
        }
        else {
            assertThat(evaluateFiles().unsupportedReasons()).doesNotContain(reason);
        }
    }

    @Test
    void theSuperclassIsTheFirstExistingCandidateEvenIfItIsNoTestClass() throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs()";
        writeSource("test/de/tests/Base.java", publicTestClass("de.tests", "Base").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/helpers/Base.java", "package de.helpers;\n\npublic class Base {\n}\n");
        String child = TEST_CLASS.formatted("de.helpers", "Child").replace("class Child", "class Child extends Base").replace("void runs()", "void sorts()")
                .replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/helpers/Child.java", child.replace("import org.junit.jupiter.api.Test;", "import de.tests.*;\nimport org.junit.jupiter.api.Test;"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // Child extends de.helpers.Base of its own package, not the test class de.tests.Base of the wildcard import, so it inherits no test method.
        assertThat(evaluateFiles().unsupportedReasons()).noneMatch(reason -> reason.location().equals("de.helpers.Child"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "Marker<Date>", "Marker<@Flag(1 > 0) Date>" })
    void aTypeArgumentOfASupertypeDeclaresNoTypeVariable(String marker) throws IOException {
        writeBuildFile();
        writeTypeAnnotations();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/example/Marker.java", "package de.example;\n\ninterface Marker<T> {\n}\n");
        writeSource("test/de/example/MoreSortingTest.java", importingOverride("MoreSortingTest extends SortingTest implements " + marker, "public void runs(Date date)"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // Date in Marker<Date> is the imported java.util.Date, also after an annotation whose argument contains a >, so runs(Date) overrides the inherited test.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", false);
    }

    @Test
    void aTypeVariableOfAMemberTypeDoesNotShadowAnImportedParameterType() throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String override = """
                package de.example;

                import java.util.Date;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    static class Helper<Date> {
                    }

                    @Test
                    public void runs(Date date) {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/example/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // The type variable Date is in scope in the body of Helper only, so runs(Date) names java.util.Date and overrides the inherited test.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", false);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "void helper() { class Date { } }|false", "static class Outer { static class Date { } }|false", "private static class Date { }|false",
            "public static class Date { }|true" })
    void onlyADirectMemberTypeOfASuperclassShadowsAnImportedParameterType(String parentMember, boolean unsupported) throws IOException {
        writeBuildFile();
        String annotated = "    " + parentMember + "\n\n    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/example/MoreSortingTest.java", importingOverride("MoreSortingTest extends SortingTest", "public void runs(Date date)"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // A local type of a method, a type nested in a member type and a private member type are not inherited, so runs(Date) overrides the test.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", unsupported);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "class SortingTest|MoreSortingTest extends SortingTest implements Dates",
            "class SortingTest implements Dates|MoreSortingTest extends SortingTest", "class SortingTest implements MoreDates|MoreSortingTest extends SortingTest" })
    void aMemberTypeInheritedFromAnInterfaceShadowsAnImportedParameterType(String parentDeclaration, String childDeclaration) throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated);
        writeSource("test/de/example/SortingTest.java", parent.replace("class SortingTest", parentDeclaration));
        writeSource("test/de/example/Dates.java", "package de.example;\n\ninterface Dates {\n\n    class Date {\n    }\n}\n");
        writeSource("test/de/example/MoreDates.java", "package de.example;\n\ninterface MoreDates extends Dates {\n}\n");
        writeSource("test/de/example/MoreSortingTest.java", importingOverride(childDeclaration, "public void runs(Date date)"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // Dates.Date shadows the import in every class that implements Dates, so runs(Date) is an overload and the inherited test still runs with the sandbox.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", true);
    }

    @Test
    void aMemberTypeOfASubclassDoesNotShadowTheParameterTypeOfAnOverrideInItsSuperclass() throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String middle = importingOverride("MiddleSortingTest extends SortingTest", "public void runs(Date date)");
        writeSource("test/de/example/MiddleSortingTest.java", middle.replace(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION));
        String leaf = importingOverride("MoreSortingTest extends MiddleSortingTest", "public void check()");
        writeSource("test/de/example/MoreSortingTest.java", leaf.replace("    @Test\n", "    static class Date {\n    }\n\n    @Test\n"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // MiddleSortingTest overrides runs(java.util.Date); the member type Date of MoreSortingTest is not in scope there.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", false);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aTestInterfaceIsNotSupported(boolean implementedBySwitchedOffClass) throws IOException {
        writeBuildFile();
        // Either the interface carries the policy for its default test, or the test has an active policy of its own while the class switches the sandbox off.
        String interfacePolicy = implementedBySwitchedOffClass ? "" : SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION;
        String methodPolicy = implementedBySwitchedOffClass ? SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION : "";
        String sharedTests = """
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                interface SharedTests {

                    %s
                    @Test
                    default void sharedTest() {
                    }
                }
                """.formatted(interfacePolicy, methodPolicy);
        writeSource("test/de/example/SharedTests.java", sharedTests);
        String implementing = TEST_CLASS.formatted("de.example", "SortingTest").replace("class SortingTest", "class SortingTest implements SharedTests");
        if (implementedBySwitchedOffClass) {
            implementing = implementing.replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        }
        writeSource("test/de/example/SortingTest.java", implementing);
        writeSource("SecurityPolicy.yaml", POLICY);

        // JUnit runs sharedTest() in SortingTest as well, under an annotation that neither the assignments nor the state of SortingTest show.
        assertUnsupported(UnsupportedReasonType.TEST_INTERFACE, "test/de/example/SharedTests.java");
    }

    @ParameterizedTest
    @ValueSource(strings = { "@net.jqwik.api.Example", "@net.jqwik.api.Example\n    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION })
    void anInterfaceWithAJqwikExampleIsNotSupported(String annotations) throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SharedTests.java", "package de.example;\n\ninterface SharedTests {\n\n    " + annotations + "\n    default void sharedTest() {\n    }\n}\n");
        String implementing = TEST_CLASS.formatted("de.example", "SortingTest").replace("class SortingTest", "class SortingTest implements SharedTests");
        writeSource("test/de/example/SortingTest.java", implementing);
        writeSource("SecurityPolicy.yaml", POLICY);

        // jqwik runs sharedTest() in SortingTest as well, also when only the method carries a @Policy annotation.
        assertUnsupported(UnsupportedReasonType.TEST_INTERFACE, "test/de/example/SharedTests.java");
    }

    @Test
    void anInterfaceWithTestsIsNamedOnce() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SharedTests.java",
                "package de.example;\n\nimport org.junit.jupiter.api.Test;\n\ninterface SharedTests {\n\n    @Test\n    default void sharedTest() {\n    }\n}\n");
        String implementing = TEST_CLASS.formatted("de.example", "SortingTest").replace("class SortingTest", "class SortingTest implements SharedTests");
        writeSource("test/de/example/SortingTest.java", implementing);
        writeSource("SecurityPolicy.yaml", POLICY);

        // The interface has neither @Public nor @Policy, which the reason for the interface already covers.
        assertThat(evaluateFiles().unsupportedReasons()).containsExactly(new UnsupportedReason("test/de/example/SharedTests.java", UnsupportedReasonType.TEST_INTERFACE));
    }

    @Test
    void anInterfaceWithoutTestsOrAresAnnotationsIsSupported() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/Answers.java", "package de.example;\n\ninterface Answers {\n\n    default int answer() {\n        return 42;\n    }\n}\n");
        String implementing = TEST_CLASS.formatted("de.example", "SortingTest").replace("class SortingTest", "class SortingTest implements Answers");
        writeSource("test/de/example/SortingTest.java", implementing);
        writeSource("SecurityPolicy.yaml", POLICY);

        assertThat(evaluateFiles().status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "MoreSortingTest extends SortingTest implements example.library.Marker",
            "MoreSortingTest extends SortingTest implements java.util.RandomAccess, Cloneable" })
    void aSupertypeOutsideTheRepositoryMayShadowAnImportedParameterType(String declaration) throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/example/MoreSortingTest.java", importingOverride(declaration, "public void runs(Date date)"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // A member type Date of a library interface, or of a type of the package that Cloneable may name, would shadow the import, so runs(Date) may be an
        // overload and the inherited test may still run with the sandbox.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", true);
    }

    @Test
    void aSupertypeOfTheJdkWithoutAMemberTypeOfTheNameDoesNotShadowAnImportedParameterType() throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/example/MoreSortingTest.java",
                importingOverride("MoreSortingTest extends SortingTest implements java.io.Serializable, java.util.RandomAccess", "public void runs(Date date)"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // The member types of the JDK are known, and neither interface has one named Date, so runs(Date) overrides the inherited test.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", false);
    }

    @ParameterizedTest
    @ValueSource(strings = { "MoreSortingTest extends SortingTest", "MoreSortingTest extends @Flag SortingTest",
            "MoreSortingTest extends @Flag(1 > 0) de . example . SortingTest" })
    void anAnnotatedOrSpacedSuperclassIsTheSuperclass(String declaration) throws IOException {
        writeBuildFile();
        writeTypeAnnotations();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/example/MoreSortingTest.java", importingOverride(declaration, "public void check()"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // The switched-off MoreSortingTest inherits runs(Date) with its own active policy, however its superclass is written.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", true);
    }

    @Test
    void typeArgumentsSeparateTheSuperclassFromTheNextKeyword() throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs()";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated);
        writeSource("test/de/example/SortingTest.java", parent.replace("class SortingTest", "class SortingTest<T>"));
        writeSource("test/de/example/MoreSortingTest.java", importingOverride("MoreSortingTest extends SortingTest<String>implements java.io.Serializable", "public void check()"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // Java needs no whitespace after the >, so SortingTest is the superclass and MoreSortingTest inherits runs() with its own active policy.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", true);
    }

    @ParameterizedTest
    @CsvSource({ "protected, false", "'', true" })
    void theModifiersOfAnInheritedTestMethodMayPrecedeItsAnnotations(String modifier, boolean unsupported) throws IOException {
        writeBuildFile();
        String annotated = "    " + modifier + " @SuppressWarnings({ \"unused\" })\n    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    void runs()";
        writeSource("test/de/example/SortingTest.java", publicTestClass("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        String override = """
                package de.other;

                import org.junit.jupiter.api.Test;

                import de.example.SortingTest;
                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @Test
                    protected void runs() {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/other/MoreSortingTest.java", override);
        writeSource("SecurityPolicy.yaml", POLICY);

        // A protected method is overridden in another package as well; a package-private one is not.
        assertKeepsAnInheritedActivePolicy("de.other.MoreSortingTest", unsupported);
    }

    @Test
    void aTestMethodOfANestedTypeDoesNotOverrideAnInheritedTest() throws IOException {
        writeBuildFile();
        String methodPolicy = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n";
        String parent = TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", methodPolicy + "    @Test\n    void runs()");
        writeSource("test/de/example/SortingTest.java", parent);
        String group = """
                package de.example;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class MoreSortingTest extends SortingTest {

                    @net.jqwik.api.Group
                    class Inner {

                        @net.jqwik.api.Example
                        void runs() {
                        }
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
        writeSource("test/de/example/MoreSortingTest.java", group);
        writeSource("SecurityPolicy.yaml", POLICY);

        // Inner.runs() is a test of the group, so MoreSortingTest still runs the inherited runs() with the sandbox.
        assertUnsupported(UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS, "de.example.MoreSortingTest");
    }

    private void assertKeepsAnInheritedActivePolicy(String testClass, boolean expected) {
        UnsupportedReason reason = new UnsupportedReason(testClass, UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS);
        SandboxState state = evaluateFiles();
        if (expected) {
            assertThat(state.unsupportedReasons()).contains(reason);
        }
        else {
            // The subclass is recognized as a switched-off test class, not ignored.
            assertThat(state.unsupportedReasons()).doesNotContain(reason);
            assertThat(state.status()).as("unsupported reasons %s", state.unsupportedReasons()).isEqualTo(SandboxStatus.CONFIGURED);
            assertThat(state.disabledTestClasses()).contains(testClass);
        }
    }

    /**
     * @return a switched-off test class that imports {@code java.util.Date} and declares one test method
     */
    private static String importingOverride(String declaration, String method) {
        return """
                package de.example;

                import java.util.Date;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.jupiter.Public;

                @Public
                %s
                class %s {

                    @Test
                    %s {
                    }
                }
                """.formatted(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION, declaration, method);
    }

    /**
     * Writes the type annotations {@code @Flag} and {@code @Wrap} that the fixtures put on type parameters, type arguments and supertypes, so the fixtures
     * are valid Java.
     */
    private void writeTypeAnnotations() throws IOException {
        String target = "package de.example;\n\nimport java.lang.annotation.ElementType;\nimport java.lang.annotation.Target;\n\n"
                + "@Target({ ElementType.TYPE_USE, ElementType.TYPE_PARAMETER })\n";
        writeSource("test/de/example/Flag.java", target + "@interface Flag {\n\n    boolean value() default true;\n}\n");
        writeSource("test/de/example/Wrap.java", target + "@interface Wrap {\n\n    Flag value();\n}\n");
    }
}
