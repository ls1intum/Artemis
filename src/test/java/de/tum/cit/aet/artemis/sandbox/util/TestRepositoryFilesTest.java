package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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

    @Test
    void aMarkerTheFileDeclaresItselfDoesNotRegisterAres() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // The declared annotation shadows the Ares one that the wildcard import provides.
        writeSource("test/de/example/OtherTest.java", TEST_CLASS.formatted("de.example", "OtherTest").replace("import de.tum.cit.ase.ares.api.jupiter.Public;",
                "import de.tum.cit.ase.ares.api.jupiter.*;\n\n@interface Public {\n}"));

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES, "de.example.OtherTest");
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
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<properties><ares.version>2.2.1</ares.version></properties>")).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<project/>")).isEmpty();
    }

    @Test
    void ignoresAresVersionsInComments() {
        String gradleBuild = "// aresVersion = '2.3.0'\n/* aresVersion = \"9.9.9\" */\nrepositories { maven { url 'https://example.org/maven' } }\ndef aresVersion = '2.2.1'\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion("// aresVersion = '2.3.0'\n", null)).isEmpty();
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<!-- <ares.version>2.3.0</ares.version> -->\n<ares.version>2.2.1</ares.version>")).contains("2.2.1");
    }

    @Test
    void ignoresAresVersionsInGradleStrings() {
        assertThat(TestRepositoryFiles.parseAresVersion("def example = \"aresVersion = '2.3.0'\"\next { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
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
            "ext { aresVersion = '2.2.1' }\\ndef ares1 = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies {\\n    testImplementation(/*note*/\"${ares1}\")\\n}\\n||true",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"org.example:${'hint'}:1.0\" }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation 'org.example:hint:1.0' }\\n||false",
            "ext { aresVersion = '2.2.1' }\\ndef hint = 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0'\\ndependencies { testImplementation \"org.example:\\${hint}:1.0\" }\\n||false",
            "|<!-- replaced artemis-java-test-sandbox --><properties><ares.version>2.2.1</ares.version></properties>|false",
            "|<properties><ares.version>2.2.1</ares.version></properties><dependency><artifactId> artemis-java-test-sandbox </artifactId></dependency>|true" })
    void onlyADependencyOnAres1MakesTheBuildUnsupported(String gradleBuild, String mavenPom, boolean ares1) {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String gradle = gradleBuild == null ? null : gradleBuild.replace("\\n", "\n");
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

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_HIERARCHY_TOO_DEEP, "de.example.C0");
        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.C0");
        assertThat(evaluateFiles().unsupportedReasons()).doesNotContain(new UnsupportedReason("de.example.C19999", UnsupportedReasonType.TEST_CLASS_HIERARCHY_TOO_DEEP));
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void readsABuildFileFullOfAres1NotationsAndDeclarationsQuickly() {
        // Whether a notation is declared or used by a declaration is decided without reading the declarations again for every notation.
        String gradleBuild = "def hint = 'de.tum.in.ase:artemis-java-test-sandbox'\n".repeat(10_000) + "dependencies { testImplementation other }\n".repeat(10_000);
        assertThat((long) gradleBuild.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        assertThat(BuildFileSyntax.declaresAres1Dependency(new BuildFiles(gradleBuild, null))).isFalse();
        assertThat(BuildFileSyntax.declaresAres1Dependency(new BuildFiles(gradleBuild + "dependencies { testImplementation hint }\n", null))).isTrue();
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

        assertThat(BuildFileSyntax.declaresAres1Dependency(new BuildFiles(escaped, null))).isFalse();
        assertThat(BuildFileSyntax.declaresAres1Dependency(new BuildFiles(unclosed, null))).isFalse();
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
            "ext {\n    aresVersion = // pinned\n        '2.2.1'\n}\n" })
    void aCompleteLiteralIsAPin(String gradleBuild) {
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        // The Gradle build decides the version, whatever the POM next to it pins.
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, "<properties><ares.version>2.3.0</ares.version></properties>")).contains("2.2.1");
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
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, "<properties><ares.version>2.3.0</ares.version></properties>")).isEmpty();
    }

    @Test
    void aMavenProfileThatPinsTheAresVersionMakesTheBuildUnsupported() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String rootPin = "<properties><ares.version>2.2.1</ares.version></properties>";
        String profile = "<profiles><profile><activation><activeByDefault>true</activeByDefault></activation>"
                + "<properties><ares.version>2.3.0</ares.version></properties></profile></profiles>";
        var reason = new UnsupportedReason("pom.xml", UnsupportedReasonType.ARES_VERSION_IN_MAVEN_PROFILE);

        // While the profile is active, Maven uses its version instead of the one of the POM, which Artemis would read and change.
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + profile)).unsupportedReasons()).containsExactly(reason);
        assertThat(evaluate(sources, new BuildFiles(null, profile)).unsupportedReasons()).containsExactly(reason);
        // XML allows whitespace before the > of a tag.
        String spacedProfile = profile.replace("<profiles>", "<profiles >").replace("</profiles>", "</profiles\n>");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + spacedProfile)).unsupportedReasons()).containsExactly(reason);
        // A reference to another property replaces the version of the POM as well, e.g. with next.ares.version = 2.3.0.
        String referencingProfile = profile.replace("<ares.version>2.3.0</ares.version>", "<ares.version>${next.ares.version}</ares.version>");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + referencingProfile)).unsupportedReasons()).containsExactly(reason);
        String spacedProperty = profile.replace("<ares.version>2.3.0</ares.version>", "<ares.version >2.3.0</ares.version\n>");
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + spacedProperty)).unsupportedReasons()).containsExactly(reason);
        // A Gradle build that pins the version is the one the exercise uses, and a profile in a comment pins nothing.
        assertThat(evaluate(sources, new BuildFiles("ext { aresVersion = '2.2.1' }\n", profile)).unsupportedReasons()).isEmpty();
        assertThat(evaluate(sources, new BuildFiles(null, rootPin + "<!-- " + profile + " -->")).unsupportedReasons()).isEmpty();
    }

    @Test
    void namesTheBuildFileThatRefersToAres1OrPinsNoVersion() {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String ares1Pom = "<dependency><artifactId>artemis-java-test-sandbox</artifactId></dependency>";
        String ares1Gradle = "dependencies { testImplementation 'de.tum.in.ase:artemis-java-test-sandbox:1.13.0' }\n";

        assertThat(evaluate(sources, new BuildFiles(null, ares1Pom)).unsupportedReasons()).containsExactly(new UnsupportedReason("pom.xml", UnsupportedReasonType.ARES_1),
                new UnsupportedReason("pom.xml", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        assertThat(evaluate(sources, new BuildFiles(ares1Gradle, null)).unsupportedReasons()).containsExactly(new UnsupportedReason("build.gradle", UnsupportedReasonType.ARES_1),
                new UnsupportedReason("build.gradle", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        assertThat(evaluate(sources, new BuildFiles(null, "<project/>")).unsupportedReasons())
                .containsExactly(new UnsupportedReason("pom.xml", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        assertThat(evaluate(sources, new BuildFiles(null, null)).unsupportedReasons())
                .containsExactly(new UnsupportedReason("build.gradle", UnsupportedReasonType.NO_ARES_VERSION_PINNED));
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
            "def broken = + /\next { aresVersion = '2.2.1' }\n", "ext { aresVersion = '2.2.1' }\napply" })
    void readsTheAresVersionNextToCommentsAndStringsThatAreNotClosed(String gradleBuild) {
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<ares.version>2.2.1</ares.version>\n<!-- <ares.version>9.9.9</ares.version>")).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "def helper() {\n    def aresVersion = '2.3.0'\n    return aresVersion\n}\n", "tasks.register('notes') {\n    String aresVersion = \"2.3.0\"\n}\n",
            "def describe = {\n    final aresVersion = '2.3.0'\n}\n" })
    void aLocalVariableOfAGradleMethodOrClosureIsNoPin(String helper) {
        assertThat(TestRepositoryFiles.parseAresVersion(helper + "ext { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ext { aresVersion = '2.2' + '.1' }\n", "ext { aresVersion = \"${base}.1\" }\n", "ext.aresVersion = '2.2.1'.trim()\n",
            "ext { aresVersion = '2.2.1' }\next.aresVersion = \"${base}.1\"\n", "ext { aresVersion = '2.2.' /* comment */ + '1' }\n",
            "ext.aresVersion = '2.2.' /* first */ /* multi\nline */ + '1'\n", "project.ext.aresVersion = '2.3.0'\nproject.ext.aresVersion = '2.2.1'\n" })
    void aGradleExpressionOrPinsOfDifferentVersionsPinNoVersion(String gradleBuild) {
        // Artemis can read neither the version of an expression nor the one of two different pins, of which the later one wins in Gradle.
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).isEmpty();
    }

    @Test
    void pinsOfTheSameVersionAndComparisonsPinIt() {
        assertThat(TestRepositoryFiles.parseAresVersion("project.ext.aresVersion = '2.2.1'\nproject.ext.aresVersion = '2.2.1'\n", null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion("ext { aresVersion = '2.2.1' }\nif (aresVersion == '2.2.1') { println 'Ares 2' }\n", null)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<properties><ares.version >2.2.1</ares.version\n></properties>")).contains("2.2.1");
        // A reference to another property is no pin, and next to a pin it leaves the version the build uses unknown.
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<properties><ares.version>${base.version}</ares.version></properties>")).isEmpty();
        assertThat(TestRepositoryFiles.parseAresVersion(null,
                "<properties><ares.version>2.2.1</ares.version></properties><properties><ares.version>${base.version}</ares.version></properties>")).isEmpty();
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
    // JUnit runs no test method that a subclass overrides, also if the override is no test itself.
    @CsvSource({ "'', true", "'    @Test\n    void runs() {\n    }\n', false", "'    @Override\n    void runs() {\n    }\n\n    @Test\n    void sorts() {\n    }\n', false" })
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
    @CsvSource(delimiter = '|', value = { "MoreSortingTest extends SortingTest implements java.io.Serializable",
            "MoreSortingTest extends SortingTest implements java.util.RandomAccess, Cloneable" })
    void aSupertypeOutsideTheRepositoryMayShadowAnImportedParameterType(String declaration) throws IOException {
        writeBuildFile();
        String annotated = "    " + SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n    @Test\n    public void runs(java.util.Date date)";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n    void runs()", annotated));
        writeSource("test/de/example/MoreSortingTest.java", importingOverride(declaration, "public void runs(Date date)"));
        writeSource("SecurityPolicy.yaml", POLICY);

        // A member type Date of a library interface would shadow the import, so runs(Date) may be an overload and the inherited test may still run with the sandbox.
        assertKeepsAnInheritedActivePolicy("de.example.MoreSortingTest", true);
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
