package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.domain.AresApiUse;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReason;
import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;

/**
 * Tests how {@link TestRepositoryCheckout} reads and rewrites the Ares setup in a checkout of an exercise-tests repository.
 */
class TestRepositoryCheckoutTest {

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
        SandboxState state = TestRepositoryCheckout.evaluate(root);
        assertThat(state.status()).isEqualTo(SandboxStatus.UNSUPPORTED);
        assertThat(state.unsupportedReasons()).contains(new UnsupportedReason(location, type));
    }

    private PolicyFileProblem onlyPolicyFileProblem() {
        return TestRepositoryCheckout.evaluate(root).policyFiles().getFirst().problem();
    }

    private static SandboxState evaluate(Map<String, String> sources, BuildFiles buildFiles) {
        return TestRepositoryFiles.evaluate(sources, _ -> PolicyFileContent.of(POLICY), buildFiles);
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void restoresTheAnnotationsOfVeryManyTestMethods() throws IOException {
        // The states of all annotations of a class this large are collected and written back, see TestRepositoryFilesTest for the steps it takes.
        int count = 20_000;
        StringBuilder test = new StringBuilder("""
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                """);
        for (int i = 0; i < count; i++) {
            test.append("@Policy(activated=false)@Test void m").append(i).append("(){}\n");
        }
        test.append("}\n");
        assertThat((long) test.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);
        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(Map.of("test/de/example/SortingTest.java", test.toString()));
        assertThat(states).hasSize(count + 1).containsEntry("de.example.SortingTest#m19999()", false);
        writeSource("test/de/example/SortingTest.java", test.toString().replace("@Policy(activated=false)", "@Policy"));

        int changed = TestRepositoryCheckout.setPolicyAnnotationsActive(root,
                (testClass, method) -> states.getOrDefault(TestRepositoryFiles.annotationKey(testClass, method), true));

        assertThat(changed).isEqualTo(1);
        assertThat(Files.readString(root.resolve("test/de/example/SortingTest.java"))).contains("void m0(){}").doesNotContain("@Policy@Test");
    }

    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void looksUpManyDistinctMemberTypesByTheirSimpleNamesInLittleMemory() {
        // Each method names another member type by its simple name, so whether a declared type shadows the name is looked up for 6,000 names; each lookup
        // keeps the scopes of its name, not a mark for every offset of the source.
        int count = 6_000;
        StringBuilder test = new StringBuilder("""
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                """);
        for (int i = 0; i < count; i++) {
            test.append("static class V").append(i).append("{}\n");
            test.append("@Policy(activated=false)@Test void m").append(i).append("(V").append(i).append(" v){}\n");
        }
        test.append("}\n");
        assertThat((long) test.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long allocatedBefore = threads.getCurrentThreadAllocatedBytes();

        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(Map.of("test/de/example/SortingTest.java", test.toString()));

        assertThat(states).hasSize(count + 1).containsValue(false);
        assertThat(states.keySet()).anyMatch(key -> key.contains("m5999(") && key.contains("de.example.SortingTest.V5999"));
        // A mark for every offset of the source for each name would take more than a gigabyte.
        assertThat(threads.getCurrentThreadAllocatedBytes() - allocatedBefore).isLessThan(1024L * 1024 * 1024);
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void restoresTheAnnotationsOfManyMethodsThatTakeManyMemberTypesQuickly() {
        // Each method names a member type of its class through the class, so the member types of the class are looked up once for every method; they are read
        // once for the class, not again for each method.
        int count = 6_000;
        StringBuilder test = new StringBuilder("""
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                """);
        for (int i = 0; i < count; i++) {
            test.append("static class V").append(i).append("{}\n");
            test.append("@Policy(activated=false)@Test void m").append(i).append("(SortingTest.V").append(i).append(" v){}\n");
        }
        test.append("}\n");
        assertThat((long) test.length()).isLessThan(TestRepositoryFiles.MAX_SOURCE_SIZE);

        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(Map.of("test/de/example/SortingTest.java", test.toString()));

        assertThat(states).hasSize(count + 1).containsValue(false).allSatisfy((key, active) -> assertThat(key).doesNotContain(String.valueOf(AresTestCases.UNRESOLVED_TYPE)));
        assertThat(states.keySet()).anyMatch(key -> key.contains("m5999(") && key.contains("de.example.SortingTest.V5999"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "import java.util.Map.*;|Entry|java.util.Map.Entry", "import java.util.HashMap.*;|Entry|java.util.Map.Entry",
            "import de.example.Holder.*;|Value|Holder.Value" })
    void anImportOnDemandOfATypeNamesItsMemberTypesLikeTheirQualifiedName(String spellings) {
        // A spelling of a parameter type that is only written differently keeps the state of the annotation of its method.
        String[] parts = spellings.split("\\|");
        String holder = "package de.example;\n\nclass Holder {\n    static class Value {\n    }\n}\n";
        String test = """
                package de.example;

                %s
                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                    @Policy(activated = false)
                    @Test
                    void sorts(%s value) {
                    }
                }
                """;

        Map<String, Boolean> imported = TestRepositoryFiles
                .annotationStates(Map.of("test/de/example/SortingTest.java", test.formatted(parts[0], parts[1]), "test/de/example/Holder.java", holder));
        Map<String, Boolean> qualified = TestRepositoryFiles
                .annotationStates(Map.of("test/de/example/SortingTest.java", test.formatted("", parts[2]), "test/de/example/Holder.java", holder));

        assertThat(imported).isEqualTo(qualified).containsValue(false);
    }

    @ParameterizedTest
    @ValueSource(strings = { "class SortingTest<T extends Comparable<Payload>> {|void", "class SortingTest {|<T extends Comparable<Payload>> void" })
    void aTypeThatABoundRefersToIsNoTypeVariable(String headers) {
        // Payload is the imported type, so the method keeps the state of its annotation however its parameter type is spelt.
        String[] parts = headers.split("\\|");
        String payload = "package de.other;\n\npublic class Payload {\n}\n";
        String test = """
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.other.Payload;
                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                %s
                    @Policy(activated = false)
                    @Test
                    %s sorts(%s value) {
                    }
                }
                """;

        Map<String, Boolean> simple = TestRepositoryFiles
                .annotationStates(Map.of("test/de/example/SortingTest.java", test.formatted(parts[0], parts[1], "Payload"), "test/de/other/Payload.java", payload));
        Map<String, Boolean> qualified = TestRepositoryFiles
                .annotationStates(Map.of("test/de/example/SortingTest.java", test.formatted(parts[0], parts[1], "de.other.Payload"), "test/de/other/Payload.java", payload));

        assertThat(simple).isEqualTo(qualified).containsValue(false);
    }

    @Test
    void aNameReachedThroughAMemberTypeDependsOnItsDeclaration() {
        // Holder.Outer.Value is the Value that Outer inherits, so the method is another one once Outer extends another class.
        String test = """
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                    @Policy(activated = false)
                    @Test
                    void sorts(Holder.Outer.Value value) {
                    }
                }
                """;
        String holder = "package de.example;\n\nclass Holder {\n    static class Outer extends %s {\n    }\n}\n";
        Map<String, String> others = Map.of("test/de/example/First.java", "package de.example;\n\nclass First {\n    static class Value {\n    }\n}\n",
                "test/de/example/Second.java", "package de.example;\n\nclass Second {\n    static class Value {\n    }\n}\n");
        Map<String, String> first = new HashMap<>(others);
        first.putAll(Map.of("test/de/example/SortingTest.java", test, "test/de/example/Holder.java", holder.formatted("First")));
        Map<String, String> second = new HashMap<>(others);
        second.putAll(Map.of("test/de/example/SortingTest.java", test, "test/de/example/Holder.java", holder.formatted("Second")));
        Map<String, String> reordered = new HashMap<>(first);
        reordered.put("test/de/example/Holder.java",
                "package de.example;\n\nclass Holder {\n    static class Other {\n    }\n\n    static class Outer extends First {\n    }\n}\n");

        Set<String> firstKeys = TestRepositoryFiles.annotationStates(first).keySet();

        assertThat(TestRepositoryFiles.annotationStates(second).keySet()).isNotEqualTo(firstKeys);
        // Another member type of Holder does not change what Holder.Outer.Value means.
        assertThat(TestRepositoryFiles.annotationStates(reordered).keySet()).isEqualTo(firstKeys);
    }

    @Test
    void aNameReachedThroughAMemberTypeDependsOnTheSupertypesItsDeclarationNames() throws IOException {
        // Holder.Outer extends Base, which inherits Value from First or from Second, so changing the superclass of Base makes the method another one.
        writeSource("test/de/example/Holder.java", "package de.example;\n\nclass Holder {\n    static class Outer extends Base {\n    }\n}\n");
        writeSource("test/de/example/First.java", "package de.example;\n\nclass First {\n    static class Value {\n    }\n}\n");
        writeSource("test/de/example/Second.java", "package de.example;\n\nclass Second {\n    static class Value {\n    }\n}\n");
        writeSource("test/de/example/Base.java", "package de.example;\n\nclass Base extends First {\n}\n");
        String test = """
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                    %s
                    @Test
                    void sorts(Holder.Outer.Value value) {
                    }
                }
                """;
        writeSource("test/de/example/SortingTest.java", test.formatted("@Policy(activated = false)"));
        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(Map.of("test/de/example/SortingTest.java", test.formatted("@Policy(activated = false)"),
                "test/de/example/Holder.java", Files.readString(root.resolve("test/de/example/Holder.java")), "test/de/example/First.java",
                Files.readString(root.resolve("test/de/example/First.java")), "test/de/example/Second.java", Files.readString(root.resolve("test/de/example/Second.java")),
                "test/de/example/Base.java", Files.readString(root.resolve("test/de/example/Base.java"))));
        // The class is switched off and on again after Base changed, and the method, whose Value is now another type, gets the active annotation.
        writeSource("test/de/example/Base.java", "package de.example;\n\nclass Base extends Second {\n}\n");
        writeSource("test/de/example/SortingTest.java", test.formatted("@Policy"));

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, (testClass, method) -> states.getOrDefault(TestRepositoryFiles.annotationKey(testClass, method), true));

        assertThat(Files.readString(root.resolve("test/de/example/SortingTest.java"))).contains("@Policy\n").doesNotContain("activated = false");
    }

    @Test
    void aNameReachedThroughAMemberTypeDependsOnTheMemberTypesItsDeclarationInherits() throws IOException {
        // Holder.Outer extends Base, which Holder inherits from FirstParent or from SecondParent, each with its own Base.Value.
        String parent = "package de.example;\n\nclass %s {\n    static class Base {\n        static class Value {\n        }\n    }\n}\n";
        writeSource("test/de/example/FirstParent.java", parent.formatted("FirstParent"));
        writeSource("test/de/example/SecondParent.java", parent.formatted("SecondParent"));
        String holder = "package de.example;\n\nclass Holder extends %s {\n    static class Outer extends Base {\n    }\n}\n";
        writeSource("test/de/example/Holder.java", holder.formatted("FirstParent"));

        // Value is another type after the change, so the method is another one, which keeps the active annotation it has.
        assertThat(switchOffAndOnAround("Holder.Outer.Value", () -> writeSource("test/de/example/Holder.java", holder.formatted("SecondParent")))).isFalse();
    }

    @Test
    void aMemberTypeAClassDeclaresItselfDependsOnItsSupertypesAlsoWhereAnotherSupertypeIsUnknown() throws IOException {
        // Holder implements a type outside the repository, whose member types are unknown, and declares Outer, which extends First or Second.
        String parent = "package de.example;\n\nclass %s {\n    static class Value {\n    }\n}\n";
        writeSource("test/de/example/First.java", parent.formatted("First"));
        writeSource("test/de/example/Second.java", parent.formatted("Second"));
        String holder = "package de.example;\n\nclass Holder implements org.junit.jupiter.api.extension.Extension {\n    static class Outer extends %s {\n    }\n}\n";
        writeSource("test/de/example/Holder.java", holder.formatted("First"));

        assertThat(switchOffAndOnAround("Holder.Outer.Value", () -> writeSource("test/de/example/Holder.java", holder.formatted("Second")))).isFalse();
    }

    @Test
    void anInheritedMemberTypeDependsOnItsSupertypesWhereAnotherSupertypeIsUnknown() throws IOException {
        // Holder extends Parent and implements a type outside the repository; Parent declares Outer, which extends First or Second.
        String parent = "package de.example;\n\nclass %s {\n    static class Value {\n    }\n}\n";
        writeSource("test/de/example/First.java", parent.formatted("First"));
        writeSource("test/de/example/Second.java", parent.formatted("Second"));
        String declaring = "package de.example;\n\nclass Parent {\n    static class Outer extends %s {\n    }\n}\n";
        writeSource("test/de/example/Parent.java", declaring.formatted("First"));
        writeSource("test/de/example/Holder.java", "package de.example;\n\nclass Holder extends Parent implements org.junit.jupiter.api.extension.Extension {\n}\n");

        assertThat(switchOffAndOnAround("Holder.Outer.Value", () -> writeSource("test/de/example/Parent.java", declaring.formatted("Second")))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "%s static", "%s @Deprecated static", "@Deprecated %s @SuppressWarnings({ \"unused\", \"rawtypes\" }) static", "%s @java.lang . Deprecated static",
            "%s @ java /* the package */ . lang.Deprecated() static",
            "%s /* a comment longer than the modifiers usually are, which a search in a short window before the keyword would not see past, "
                    + "so that it would read the declaration as one without an access modifier */ static" })
    void aNameReachedThroughANestedTypeDependsOnTheAccessOfTheTypesItMayInherit(String modifiers) throws IOException {
        // Inner extends Base: the member type Base of Provider.Parent, which Outer inherits while it is public, or else the imported helpers.Base.
        String parent = "package de.example;\n\nclass %s {\n    public static class Value {\n    }\n}\n";
        writeSource("test/de/example/First.java", parent.formatted("First"));
        writeSource("test/de/example/Second.java", parent.formatted("Second"));
        writeSource("test/helpers/Base.java", "package helpers;\n\npublic class Base extends de.example.Second {\n}\n");
        String provider = "package de.example;\n\nclass Provider {\n    static class Parent {\n        " + modifiers + " class Base extends First {\n        }\n    }\n}\n";
        writeSource("test/de/example/Provider.java", provider.formatted("public"));
        writeSource("test/de/example/Holder.java", """
                package de.example;

                import helpers.Base;

                class Holder {
                    static class Outer extends Provider.Parent {
                        static class Inner extends Base {
                        }
                    }
                }
                """);

        // Value is another type after the change, so the method is another one, which keeps the active annotation it has.
        assertThat(switchOffAndOnAround("Holder.Outer.Inner.Value", () -> writeSource("test/de/example/Provider.java", provider.formatted("private")))).isFalse();
    }

    @Test
    void aNameReachedThroughAMemberTypeDependsOnTheImportOfAMemberTypeOfTheRepository() throws IOException {
        // Outer extends Base, which the import takes from one branch of Types.Group or the other, each Base with its own Value.
        writeSource("test/de/example/Types.java", """
                package de.example;

                class Types {
                    static class Group {
                        static class Left {
                            static class Base {
                                static class Value {
                                }
                            }
                        }
                        static class Right {
                            static class Base {
                                static class Value {
                                }
                            }
                        }
                    }
                }
                """);
        String holder = "package de.example;\n\nimport de.example.Types.Group.%s.Base;\n\nclass Holder {\n    static class Outer extends Base {\n    }\n}\n";
        writeSource("test/de/example/Holder.java", holder.formatted("Left"));

        // Value is another type after the change, so the method is another one, which keeps the active annotation it has.
        assertThat(switchOffAndOnAround("Holder.Outer.Value", () -> writeSource("test/de/example/Holder.java", holder.formatted("Right")))).isFalse();
    }

    @Test
    void aMemberTypeInheritedThroughANestedInterfaceDependsOnTheSupertypesOfThatInterface() throws IOException {
        // SortingTest inherits Value through Holder.Marker, which extends First or Second.
        String parent = "package de.example;\n\ninterface %s {\n    class Value {\n    }\n}\n";
        String holder = "package de.example;\n\nclass Holder {\n    interface Marker extends %s {\n    }\n}\n";
        String test = """
                package de.example;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest implements Holder.Marker {
                    @Policy(activated = false)
                    @Test
                    void sorts(Value value) {
                    }
                }
                """;
        Map<String, String> sources = new HashMap<>(Map.of("test/de/example/SortingTest.java", test, "test/de/example/Holder.java", holder.formatted("First"),
                "test/de/example/First.java", parent.formatted("First"), "test/de/example/Second.java", parent.formatted("Second")));
        Set<String> withFirst = TestRepositoryFiles.annotationStates(sources).keySet();
        sources.put("test/de/example/Holder.java", holder.formatted("Second"));

        // Value is another type after the change, so the method is another one.
        assertThat(TestRepositoryFiles.annotationStates(sources).keySet()).isNotEqualTo(withFirst);
    }

    @Test
    void aNameAWildcardImportOfAMemberTypeProvidesDependsOnTheSupertypesOfThatMemberType() throws IOException {
        // The static import provides Value of Holder.Outer, which Outer inherits from First or from Second.
        String parent = "package de.example;\n\nclass %s {\n    public static class Value {\n    }\n}\n";
        writeSource("test/de/example/First.java", parent.formatted("First"));
        writeSource("test/de/example/Second.java", parent.formatted("Second"));
        String holder = "package de.example;\n\nclass Holder {\n    static class Outer extends %s {\n    }\n}\n";
        writeSource("test/de/example/Holder.java", holder.formatted("First"));
        String test = """
                package de.example;

                import static de.example.Holder.Outer.*;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                    %s
                    @Test
                    void sorts(Value value) {
                    }
                }
                """;
        writeSource("test/de/example/SortingTest.java", test.formatted("@Policy(activated = false)"));
        Map<String, String> sources = new HashMap<>();
        try (var files = Files.walk(root.resolve("test"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                sources.put(root.relativize(file).toString().replace('\\', '/'), Files.readString(file));
            }
        }
        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(sources);
        writeSource("test/de/example/Holder.java", holder.formatted("Second"));
        writeSource("test/de/example/SortingTest.java", test.formatted("@Policy"));

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, (testClass, method) -> states.getOrDefault(TestRepositoryFiles.annotationKey(testClass, method), true));

        // Value is another type after the change, so the method is another one, which keeps the active annotation it has.
        assertThat(Files.readString(root.resolve("test/de/example/SortingTest.java"))).doesNotContain("activated = false");
    }

    @Test
    void aTypeOfTheDefaultPackageNamedLikeOneOfJavaLangStaysApartFromIt() throws IOException {
        // Without a package, the parameter type String is the class of the repository, which java.lang.String is not.
        writeSource("test/String.java", "class String {\n}\n");
        String test = """
                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                    %s
                    @Test
                    void sorts(%s value) {
                    }
                }
                """;
        writeSource("test/SortingTest.java", test.formatted("@Policy(activated = false)", "String"));
        Map<String, String> sources = Map.of("test/String.java", "class String {\n}\n", "test/SortingTest.java", test.formatted("@Policy(activated = false)", "String"));
        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(sources);
        writeSource("test/SortingTest.java", test.formatted("@Policy", "java.lang.String"));

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, (testClass, method) -> states.getOrDefault(TestRepositoryFiles.annotationKey(testClass, method), true));

        // The method takes another type, so it keeps the active annotation it has.
        assertThat(Files.readString(root.resolve("test/SortingTest.java"))).doesNotContain("activated = false");
    }

    @Test
    void aNameReachedThroughAMemberTypeDependsOnTheImportOfItsSupertypeOutsideTheRepository() throws IOException {
        // Outer extends Base, which the import takes from one library or another, each with its own Value.
        String holder = "package de.example;\n\nimport %s.Base;\n\nclass Holder {\n    static class Outer extends Base {\n    }\n}\n";
        writeSource("test/de/example/Holder.java", holder.formatted("com.first"));

        // Value is another type after the change, so the method is another one, which keeps the active annotation it has.
        assertThat(switchOffAndOnAround("Holder.Outer.Value", () -> writeSource("test/de/example/Holder.java", holder.formatted("com.second")))).isFalse();
    }

    @Test
    void aNameReachedThroughATypeNestedInAMemberTypeDependsOnItsSupertypes() throws IOException {
        // Holder.Outer extends Base.Middle.Inner, which extends First or Second, each with its own Value.
        String parent = "package de.example;\n\nclass %s {\n    static class Value {\n    }\n}\n";
        writeSource("test/de/example/First.java", parent.formatted("First"));
        writeSource("test/de/example/Second.java", parent.formatted("Second"));
        String base = "package de.example;\n\nclass Base {\n    static class Middle {\n        static class Inner extends %s {\n        }\n    }\n}\n";
        writeSource("test/de/example/Base.java", base.formatted("First"));
        writeSource("test/de/example/Holder.java", "package de.example;\n\nclass Holder {\n    static class Outer extends Base.Middle.Inner {\n    }\n}\n");

        // Value is another type after the change, so the method is another one, which keeps the active annotation it has.
        assertThat(switchOffAndOnAround("Holder.Outer.Value", () -> writeSource("test/de/example/Base.java", base.formatted("Second")))).isFalse();
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void describesASupertypeThatManyDeclarationsShareOnce() throws IOException {
        // Shared extends 10,000 interfaces and declares Value; Holder.Outer implements 10,000 interfaces that each extend Shared. Each declaration is described
        // once for the key of the method, not once for each interface that reaches it.
        int count = 10_000;
        StringBuilder leaves = new StringBuilder("package de.example;\n\n");
        StringBuilder shared = new StringBuilder("package de.example;\n\ninterface Shared extends ");
        StringBuilder wrappers = new StringBuilder("package de.example;\n\n");
        StringBuilder outer = new StringBuilder("package de.example;\n\nclass Holder {\n    static class Outer implements ");
        for (int index = 0; index < count; index++) {
            String separator = index == 0 ? "" : ", ";
            leaves.append("interface L").append(index).append(" {\n}\n");
            shared.append(separator).append('L').append(index);
            wrappers.append("interface W").append(index).append(" extends Shared {\n}\n");
            outer.append(separator).append('W').append(index);
        }
        writeSource("test/de/example/Leaves.java", leaves.toString());
        writeSource("test/de/example/Shared.java", shared.append(" {\n    class Value {\n    }\n}\n").toString());
        writeSource("test/de/example/Wrappers.java", wrappers.toString());
        writeSource("test/de/example/Holder.java", outer.append(" {\n    }\n}\n").toString());

        // Nothing that decides the name changes, so the method gets its switched-off annotation back.
        assertThat(switchOffAndOnAround("Holder.Outer.Value", () -> {
        })).isTrue();
    }

    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void describesAClassWithVeryManyMemberTypesInLinearTime() throws IOException {
        // Holder inherits Value from Parent and implements a type outside the repository, so the key of the method describes Holder with each of its 30,000
        // member types, each of which is looked up by its name once, not by reading all of them again.
        int count = 30_000;
        StringBuilder holder = new StringBuilder("package de.example;\n\nclass Holder extends Parent implements org.junit.jupiter.api.extension.Extension {\n");
        for (int index = 0; index < count; index++) {
            holder.append("    static class M").append(index).append(" {}\n");
        }
        writeSource("test/de/example/Parent.java", "package de.example;\n\nclass Parent {\n    static class Value {\n    }\n}\n");
        writeSource("test/de/example/Holder.java", holder.append("}\n").toString());

        // Nothing that decides the name changes, so the method gets its switched-off annotation back.
        assertThat(switchOffAndOnAround("Holder.Value", () -> {
        })).isTrue();
    }

    @Test
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void keepsTheKeysOfManyMethodsThatReachTheSameLargeHierarchySmall() throws IOException {
        // As above, with 2,000 interfaces, and 2,000 switched-off test methods whose parameter type is reached through all of them.
        int count = 2_000;
        StringBuilder leaves = new StringBuilder("package de.example;\n\n");
        StringBuilder shared = new StringBuilder("package de.example;\n\ninterface Shared extends ");
        StringBuilder wrappers = new StringBuilder("package de.example;\n\n");
        StringBuilder outer = new StringBuilder("package de.example;\n\nclass Holder {\n    static class Outer implements ");
        StringBuilder test = new StringBuilder("package de.example;\n\nimport org.junit.jupiter.api.Test;\n\nimport de.tum.cit.ase.ares.api.Policy;\n\n"
                + "@de.tum.cit.ase.ares.api.jupiter.Public\n@Policy(value = \"SecurityPolicy.yaml\")\nclass SortingTest {\n");
        for (int index = 0; index < count; index++) {
            String separator = index == 0 ? "" : ", ";
            leaves.append("interface L").append(index).append(" {\n}\n");
            shared.append(separator).append('L').append(index);
            wrappers.append("interface W").append(index).append(" extends Shared {\n}\n");
            outer.append(separator).append('W').append(index);
            test.append("@Policy(activated = false) @Test void sorts").append(index).append("(Holder.Outer.Value value) {}\n");
        }
        Map<String, String> sources = Map.of("test/de/example/Leaves.java", leaves.toString(), "test/de/example/Shared.java",
                shared.append(" {\n    class Value {\n    }\n}\n").toString(), "test/de/example/Wrappers.java", wrappers.toString(), "test/de/example/Holder.java",
                outer.append(" {\n    }\n}\n").toString(), "test/de/example/SortingTest.java", test.append("}\n").toString());

        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(sources);

        // Each key names the hierarchy by a fingerprint, not by its description, which would take more than 2,000 declarations for each of the methods.
        assertThat(states).hasSize(count + 1).containsValue(false);
        assertThat(states.keySet()).allSatisfy(key -> assertThat(key).hasSizeLessThan(500));
    }

    @ParameterizedTest
    @ValueSource(strings = { "class Names", "class Names extends com.library.Constants" })
    void aStaticImportOfAFieldDoesNotNameTheParameterType(String declaration) throws IOException {
        // String is the class of the package, whatever the field of the same name is, and java.lang.String once that class is gone. If Names extends a type
        // outside the repository, String could be a member type it inherits, so the type of the package counts as well.
        writeSource("test/helpers/Names.java", "package helpers;\n\npublic " + declaration + " {\n    public static final int String = 1;\n}\n");
        Path string = root.resolve("test/de/example/String.java");
        writeSource("test/de/example/String.java", "package de.example;\n\nclass String {\n}\n");

        assertThat(switchOffAndOnAround("import static helpers.Names.String;", "String", () -> Files.delete(string))).isFalse();
        writeSource("test/de/example/String.java", "package de.example;\n\nclass String {\n}\n");
        assertThat(switchOffAndOnAround("import static helpers.Names.String;", "String", () -> {
        })).isTrue();
    }

    @Test
    void aStaticImportOfAFieldInTheHeaderOfTheClassDoesNotNameABound() throws IOException {
        // The bound of T is the class of the package, and java.lang.Integer once that class is gone.
        writeSource("test/helpers/Names.java", "package helpers;\n\npublic class Names {\n    public static final int Integer = 1;\n}\n");
        Path bound = root.resolve("test/de/example/Integer.java");
        writeSource("test/de/example/Integer.java", "package de.example;\n\nclass Integer {\n}\n");
        String test = """
                package de.example;

                import static helpers.Names.Integer;

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest<T extends Integer> {
                    @Policy(activated = false)
                    @Test
                    void sorts(T value) {
                    }
                }
                """;
        Map<String, String> sources = new HashMap<>(Map.of("test/helpers/Names.java", Files.readString(root.resolve("test/helpers/Names.java")), "test/de/example/Integer.java",
                Files.readString(bound), "test/de/example/SortingTest.java", test));
        Set<String> withClass = TestRepositoryFiles.annotationStates(sources).keySet();
        sources.remove("test/de/example/Integer.java");

        assertThat(TestRepositoryFiles.annotationStates(sources).keySet()).isNotEqualTo(withClass);
    }

    @Test
    void aStaticImportOfAMemberTypeNamesTheParameterTypeBeforeATypeOfThePackage() throws IOException {
        // The import gives String the member type of Names, so the class of the package does not matter; another static import imports a method of the name.
        writeSource("test/helpers/Names.java", "package helpers;\n\npublic class Names {\n    public static class String {\n    }\n}\n");
        writeSource("test/helpers/Methods.java", "package helpers;\n\npublic class Methods {\n    public static void String() {\n    }\n}\n");
        Path string = root.resolve("test/de/example/String.java");
        writeSource("test/de/example/String.java", "package de.example;\n\nclass String {\n}\n");

        assertThat(switchOffAndOnAround("import static helpers.Methods.String;\nimport static helpers.Names.String;", "String", () -> Files.delete(string))).isTrue();
    }

    @Test
    void aSingleTypeImportNamesTheParameterTypeBeforeAStaticImportOfAField() throws IOException {
        writeSource("test/helpers/Names.java", "package helpers;\n\npublic class Names {\n    public static final int Date = 1;\n}\n");
        Path date = root.resolve("test/de/example/Date.java");
        writeSource("test/de/example/Date.java", "package de.example;\n\nclass Date {\n}\n");

        assertThat(switchOffAndOnAround("import static helpers.Names.Date;\nimport java.util.Date;", "Date", () -> Files.delete(date))).isTrue();
    }

    /** A change between switching the class off and on again that changes what the parameter type means. */
    @FunctionalInterface
    private interface RepositoryChange {

        void apply() throws IOException;
    }

    /**
     * Switches off the test class with a switched-off method that takes the parameter type, applies the change and switches it on again.
     *
     * @return whether the method got its switched-off annotation back
     */
    private boolean switchOffAndOnAround(String parameterType, RepositoryChange change) throws IOException {
        return switchOffAndOnAround("", parameterType, change);
    }

    /**
     * Like {@link #switchOffAndOnAround(String, RepositoryChange)}, for a test class with a further import.
     *
     * @param furtherImport an import of the test class, e.g. {@code import static helpers.Names.String;}
     */
    private boolean switchOffAndOnAround(String furtherImport, String parameterType, RepositoryChange change) throws IOException {
        String test = """
                package de.example;

                %s

                import org.junit.jupiter.api.Test;

                import de.tum.cit.ase.ares.api.Policy;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @Policy(value = "SecurityPolicy.yaml")
                class SortingTest {
                    %s
                    @Test
                    void sorts(%s value) {
                    }
                }
                """;
        writeSource("test/de/example/SortingTest.java", test.formatted(furtherImport, "@Policy(activated = false)", parameterType));
        Map<String, String> sources = new HashMap<>();
        try (var files = Files.walk(root.resolve("test"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                sources.put(root.relativize(file).toString().replace('\\', '/'), Files.readString(file));
            }
        }
        Map<String, Boolean> states = TestRepositoryFiles.annotationStates(sources);
        change.apply();
        writeSource("test/de/example/SortingTest.java", test.formatted(furtherImport, "@Policy", parameterType));

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, (testClass, method) -> states.getOrDefault(TestRepositoryFiles.annotationKey(testClass, method), true));

        return Files.readString(root.resolve("test/de/example/SortingTest.java")).contains("activated = false");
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

        assertThat(TestRepositoryCheckout.evaluate(root).aresApiUses()).containsExactly(new AresApiUse("test/de/example/SortingTest.java", "StrictTimeout"),
                new AresApiUse("test/de/example/SortingTest.java", "structural.*"), new AresApiUse("test/de/example/SortingTest.java", "structural.ClassTestProvider"),
                new AresApiUse("test/de/example/SortingTest.java", "util.ReflectionTestUtils"));
    }

    @Test
    void scansSourcePackagesNamedLikeBuildOutput() throws IOException {
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '2.2.1'\n}\n", StandardCharsets.UTF_8);
        writeTestClass("test/de/example/build/BuildTest.java", "de.example.build", "BuildTest");
        writeTestClass("test/de/example/target/TargetTest.java", "de.example.target", "TargetTest");

        assertThat(TestRepositoryCheckout.findTestClasses(root)).containsExactly("de.example.build.BuildTest", "de.example.target.TargetTest");
        assertThat(TestRepositoryCheckout.setPolicyAnnotationsActive(root, false)).isEqualTo(2);
        assertThat(Files.readString(root.resolve("test/de/example/build/BuildTest.java"))).contains(SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION);
    }

    @Test
    void findsATestClassWhoseTestsAComposedAnnotationOfAnotherFileMarks() throws IOException {
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        FileUtils.writeStringToFile(root.resolve("test/de/example/SortingCase.java").toFile(), "package de.example;\n\n@org.junit.jupiter.api.Test\n@interface SortingCase {\n}\n",
                StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(root.resolve("test/de/example/OtherTest.java").toFile(),
                "package de.example;\n\nclass OtherTest {\n\n    @SortingCase\n    void runs() {\n    }\n}\n", StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.findTestClasses(root)).containsExactly("de.example.OtherTest", "de.example.SortingTest");
    }

    @Test
    void skipsBuildOutputOfTheProjectAndItsModules() throws IOException {
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '2.2.1'\n}\n", StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(root.resolve("module/pom.xml").toFile(), "<project/>", StandardCharsets.UTF_8);
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeTestClass("build/generated/de/example/GeneratedTest.java", "de.example", "GeneratedTest");
        writeTestClass("module/target/generated/de/example/ModuleGeneratedTest.java", "de.example", "ModuleGeneratedTest");

        assertThat(TestRepositoryCheckout.findTestClasses(root)).containsExactly("de.example.SortingTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "@de.tum.cit.ase.ares.api.Policy(value = \"SecurityPolicy.yaml\")",
            "@de.tum.cit.ase.ares.api.Policy(value = \"custom.yaml\", withinPath = \"src, test\")", "@de.tum.cit.ase.ares.api.Policy" })
    void aDeactivateActivateCycleRestoresTheAnnotationExactly(String annotation) throws IOException {
        Path testFile = root.resolve("test/de/example/SortingTest.java");
        String original = "package de.example;\n\n" + annotation + "\nclass SortingTest {\n}\n";
        FileUtils.writeStringToFile(testFile.toFile(), original, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.setPolicyAnnotationsActive(root, false)).isEqualTo(1);
        assertThat(Files.readString(testFile)).contains("activated = false").contains(annotation.contains("custom.yaml") ? "value = \"custom.yaml\"" : "class SortingTest");
        assertThat(TestRepositoryCheckout.setPolicyAnnotationsActive(root, false)).isZero();

        assertThat(TestRepositoryCheckout.setPolicyAnnotationsActive(root, true)).isEqualTo(1);
        assertThat(Files.readString(testFile)).isEqualTo(original);
        assertThat(TestRepositoryCheckout.setPolicyAnnotationsActive(root, true)).isZero();
    }

    @Test
    void keepsTheCustomPolicyOfAnImportedAnnotation() throws IOException {
        Path testFile = root.resolve("test/de/example/SortingTest.java");
        String original = "package de.example;\n\nimport de.tum.cit.ase.ares.api.Policy;\n\n@Policy(\"custom.yaml\")\nclass SortingTest {\n}\n";
        FileUtils.writeStringToFile(testFile.toFile(), original, StandardCharsets.UTF_8);

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, false);
        assertThat(Files.readString(testFile)).contains("@Policy(value = \"custom.yaml\", activated = false)");

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, true);
        assertThat(Files.readString(testFile)).contains("@Policy(value = \"custom.yaml\")");
    }

    @Test
    void aRelativePathToTheRootPolicyUsesThePolicyFile() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("value = \"SecurityPolicy.yaml\"", "\"./SecurityPolicy.yaml\""));

        SandboxState missing = TestRepositoryCheckout.evaluate(root);
        assertThat(missing.status()).isEqualTo(SandboxStatus.MISCONFIGURED);
        assertThat(missing.policyFiles()).singleElement().satisfies(policyFile -> {
            assertThat(policyFile.policyPath()).isEqualTo("SecurityPolicy.yaml");
            assertThat(policyFile.problem()).isEqualTo(PolicyFileProblem.MISSING);
            assertThat(policyFile.referencedBy()).containsExactly("de.example.SortingTest");
        });

        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);
        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void switchingTheAnnotationsLeavesAPolicyOfTheOwnPackageAloneThatAnotherFileDeclares() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // The wildcard import offers the Ares annotation, but the type of the own package, declared in another file, wins (JLS 6.4.1).
        String helper = "package de.example;\n\nimport de.tum.cit.ase.ares.api.*;\n\n@Policy(\"helper\")\nclass Helper {\n}\n";
        writeSource("test/de/example/Helper.java", helper);
        writeSource("test/de/example/Policy.java", "package de.example;\n\n@interface Policy {\n    String value();\n}\n");

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, false);

        assertThat(root.resolve("test/de/example/SortingTest.java")).content().contains("activated = false");
        assertThat(root.resolve("test/de/example/Helper.java")).content().isEqualTo(helper);
    }

    @Test
    void refusesToSwitchOffAnAnnotationIfItsSourceWouldExceedTheSizeTheReadersRead() throws IOException {
        writeBuildFile();
        String source = TEST_CLASS.formatted("de.example", "SortingTest");
        // Just below the limit, which ", activated = false" would cross.
        String padded = source + "// " + "x".repeat((int) TestRepositoryFiles.MAX_SOURCE_SIZE - source.length() - 10) + "\n";
        assertThat((long) padded.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(TestRepositoryFiles.MAX_SOURCE_SIZE);
        writeSource("test/de/example/SortingTest.java", padded);

        assertThatExceptionOfType(TestRepositoryCheckout.SourceTooLargeException.class).isThrownBy(() -> TestRepositoryCheckout.setPolicyAnnotationsActive(root, false))
                .satisfies(exception -> assertThat(exception.path()).isEqualTo("test/de/example/SortingTest.java"));
        assertThat(root.resolve("test/de/example/SortingTest.java")).content().isEqualTo(padded);
    }

    @Test
    void listsTheSourcesThatAreTooLargeToRewriteIfTheyMentionAPolicy() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        String padding = "// " + "x".repeat(1024 * 1024) + "\n";
        writeSource("test/de/example/LargeTest.java", TEST_CLASS.formatted("de.example", "LargeTest") + padding);
        writeSource("test/de/example/LargeData.java", "package de.example;\n\nclass LargeData {\n}\n" + padding);

        assertThat(TestRepositoryCheckout.oversizedPolicySources(root)).containsExactly("test/de/example/LargeTest.java");
    }

    @Test
    void findsThePolicyBelowARootThatIsNotNormalized() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);
        Path notNormalized = Files.createDirectories(root.resolve("module")).resolve("..").resolve(".");

        assertThat(TestRepositoryCheckout.evaluate(notNormalized).status()).isEqualTo(SandboxStatus.CONFIGURED);

        TestRepositoryCheckout.deletePolicyFileIfPolicy(root, TestRepositoryFiles.POLICY_FILE_NAME);
        assertThat(TestRepositoryCheckout.evaluate(notNormalized).status()).isEqualTo(SandboxStatus.MISCONFIGURED);
    }

    @Test
    void deletesOnlyFilesThatHaveTheShapeOfAPolicy() throws IOException {
        writeBuildFile();
        FileUtils.writeStringToFile(root.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), "database: production\n", StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(root.resolve("config/broken.yaml").toFile(), "regardingTheSupervisedCode: [\n", StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(root.resolve("config/other.yaml").toFile(), "regardingTheSupervisedCode: everything\n", StandardCharsets.UTF_8);
        TestRepositoryCheckout.writePolicy(root, "config/Refused.yaml", "regardingTheSupervisedCode:\n  unknownKey: 1\n");

        for (String path : List.of(TestRepositoryFiles.POLICY_FILE_NAME, "config/broken.yaml", "config/other.yaml", "config/Refused.yaml", "config/missing.yaml")) {
            TestRepositoryCheckout.deletePolicyFileIfPolicy(root, path);
        }

        assertThat(root.resolve(TestRepositoryFiles.POLICY_FILE_NAME)).exists();
        assertThat(root.resolve("config/broken.yaml")).exists();
        assertThat(root.resolve("config/other.yaml")).exists();
        assertThat(root.resolve("config/Refused.yaml")).doesNotExist();
    }

    @Test
    void findsThePolicyBelowARootThatIsRelative() throws IOException {
        Path workingDirectory = Path.of("").toAbsolutePath();
        // On Windows, the temporary folder can be on another drive than the working directory, and no relative path leads there.
        assumeTrue(workingDirectory.getRoot().equals(root.getRoot()), "the temporary folder is on another drive than the working directory");
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);
        Files.createDirectories(root.resolve("module"));
        Path relative = workingDirectory.relativize(root).resolve("module").resolve("..");

        assertThat(TestRepositoryCheckout.evaluate(relative).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void findsSymbolicLinksButNotTheGitDirectory() throws IOException {
        Path outside = Files.createDirectories(root.resolve("outside"));
        Path repository = Files.createDirectories(root.resolve("repository"));
        writeTestClass("repository/test/de/example/SortingTest.java", "de.example", "SortingTest");
        FileUtils.writeStringToFile(outside.resolve("Other.java").toFile(), "class Other {\n}\n", StandardCharsets.UTF_8);
        Files.createDirectories(repository.resolve(".git"));
        try {
            Files.createSymbolicLink(repository.resolve("test/de/example/Other.java"), outside.resolve("Other.java"));
            Files.createSymbolicLink(repository.resolve("linked"), outside);
            Files.createSymbolicLink(repository.resolve(".git/ignored"), outside);
        }
        catch (UnsupportedOperationException | IOException e) {
            assumeTrue(false, "The file system does not support symbolic links");
        }

        assertThat(TestRepositoryCheckout.findSymbolicLinks(repository)).containsExactly("linked", "test/de/example/Other.java");
        assertThat(TestRepositoryCheckout.findTestClasses(repository)).containsExactly("de.example.SortingTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "import org.junit.jupiter.params.ParameterizedTest;|@ParameterizedTest", "|@org.junit.jupiter.params.ParameterizedTest",
            "import org.junit.jupiter.api.RepeatedTest;|@RepeatedTest(3)", "|@org.junit.jupiter.api.TestFactory", "import org.junit.jupiter.api.TestTemplate;|@TestTemplate",
            "import org.junit.jupiter.api.Test;|@Test" })
    void recognizesEveryKindOfJUnitTest(String importAndAnnotation) throws IOException {
        String[] parts = importAndAnnotation.split("\\|");
        FileUtils.writeStringToFile(root.resolve("test/de/example/SortingTest.java").toFile(), """
                package de.example;

                %s

                class SortingTest {

                    %s
                    void sorts(int size) {
                    }
                }
                """.formatted(parts[0], parts[1]), StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(root.resolve("test/de/example/SortingTestHelper.java").toFile(), """
                package de.example;

                import org.junit.jupiter.api.TestInstance;

                // Not a test class: @TestInstance configures a test class, and @Testing is no JUnit annotation.
                @TestInstance(TestInstance.Lifecycle.PER_CLASS)
                class SortingTestHelper {

                    @Testing
                    void helps() {
                    }
                }
                """, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.findTestClasses(root)).containsExactly("de.example.SortingTest");
    }

    @Test
    void reportsTheSourcesWithAnnotationsThatCannotBeEvaluatedAsUnsupported() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/ConcatenatedTest.java",
                TEST_CLASS.formatted("de.example", "ConcatenatedTest").replace("value = \"SecurityPolicy.yaml\"", "value = \"Security\" + \"Policy.yaml\""));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        // The state of such a repository is unknown, so it is never reported as active or inactive.
        assertUnsupported(UnsupportedReasonType.UNEVALUABLE_ARGUMENTS, "test/de/example/ConcatenatedTest.java");
    }

    @Test
    void aTestClassThatSwitchesItsPolicyOffDoesNotMakeTheFrameworkInactive() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/ClassTest.java",
                TEST_CLASS.formatted("de.example", "ClassTest").replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION, SecurityPolicyTestAnnotations.INACTIVE_ANNOTATION));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        SandboxState state = TestRepositoryCheckout.evaluate(root);
        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(state.disabledTestClasses()).containsExactly("de.example.ClassTest");

        TestRepositoryCheckout.setPolicyAnnotationsActive(root, false);
        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void reportsTestClassesThatThePolicyDoesNotList() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeTestClass("test/de/example/NewTest.java", "de.example", "NewTest");
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        SandboxState state = TestRepositoryCheckout.evaluate(root);
        assertThat(state.status()).isEqualTo(SandboxStatus.CONFIGURED);
        assertThat(state.policyFiles()).singleElement().satisfies(policyFile -> assertThat(policyFile.missingTestClasses()).containsExactly("de.example.NewTest"));

        assertThat(TestRepositoryCheckout.addTestClassesToPolicy(root, "SecurityPolicy.yaml", List.of("de.example.NewTest"))).isTrue();
        assertThat(TestRepositoryCheckout.evaluate(root).policyFiles()).singleElement().satisfies(policyFile -> assertThat(policyFile.missingTestClasses()).isEmpty());
        assertThat(Files.readString(root.resolve("SecurityPolicy.yaml")))
                .isEqualTo(POLICY.replace("    - \"de.example.SortingTest\"\n", "    - \"de.example.SortingTest\"\n    - \"de.example.NewTest\"\n"));
    }

    @Test
    void refusesToAddTestClassesIfThePolicyWouldExceedTheByteLimitOfTheReaders() throws IOException {
        writeBuildFile();
        // Text outside ASCII takes two bytes per character, so the policy stays below the limit in characters but reaches it in bytes.
        int fill = SecurityPolicyYaml.MAX_POLICY_SIZE - POLICY.getBytes(StandardCharsets.UTF_8).length - 10;
        String policy = POLICY + "# " + "ä".repeat((fill - 3) / 2) + "\n";
        assertThat(policy.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(SecurityPolicyYaml.MAX_POLICY_SIZE);
        assertThat(policy.length()).isLessThan(SecurityPolicyYaml.MAX_POLICY_SIZE / 2 + POLICY.length());
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", policy);

        assertThatExceptionOfType(TestRepositoryCheckout.PolicyTooLargeException.class)
                .isThrownBy(() -> TestRepositoryCheckout.addTestClassesToPolicy(root, "SecurityPolicy.yaml", List.of("de.example.NewTest")));
        assertThat(Files.readString(root.resolve("SecurityPolicy.yaml"))).isEqualTo(policy);
    }

    @Test
    void addsTestClassesToThePolicyFileAtTheCanonicalPath() throws IOException {
        writeBuildFile();
        TestRepositoryCheckout.writePolicy(root, "policies/SecurityPolicy.yaml", POLICY);

        // The annotation may separate the names with a backslash; the evaluation reads policies/SecurityPolicy.yaml, so that file gets the class.
        assertThat(TestRepositoryCheckout.addTestClassesToPolicy(root, "policies\\SecurityPolicy.yaml", List.of("de.example.NewTest"))).isTrue();
        assertThat(Files.readString(root.resolve("policies/SecurityPolicy.yaml")))
                .isEqualTo(POLICY.replace("    - \"de.example.SortingTest\"\n", "    - \"de.example.SortingTest\"\n    - \"de.example.NewTest\"\n"));
        assertThat(TestRepositoryCheckout.addTestClassesToPolicy(root, "../SecurityPolicy.yaml", List.of("de.example.NewTest"))).isFalse();
    }

    @Test
    void namesTestClassesAfterTheirDeclarationAndNotTheirFile() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/Helpers.java", TEST_CLASS.formatted("de.example", "ActualTest"));

        assertThat(TestRepositoryCheckout.findTestClasses(root)).containsExactly("de.example.ActualTest");
    }

    @ParameterizedTest
    @ValueSource(strings = { "import de.tum.cit.ase.ares.api.jupiter . Public;", "import de . tum.cit.ase.ares.api.jupiter /* Ares */ . *;" })
    void anImportWithWhitespaceAroundItsDotsRegistersAres(String aresImport) throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("import de.tum.cit.ase.ares.api.jupiter.Public;", aresImport));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void aClassLiteralOfTheSecurityExtensionOutsideExtendWithRegistersNothing() throws IOException {
        writeBuildFile();
        String extensionField = "    private static final Class<?> EXTENSION = de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class;\n\n";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("    @Test\n", extensionField + "    @Test\n"));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void anExtendWithImportedFromElsewhereRegistersNothing() throws IOException {
        writeBuildFile();
        String registration = "import example.metadata.ExtendWith;\n\n@ExtendWith(de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension.class)\n@Public";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("@Public", registration));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @ParameterizedTest
    @ValueSource(strings = { "import example.metadata.Test;", "import static example.Markers.Test;" })
    void aHelperWhoseTestAnnotationIsImportedFromElsewhereIsNoTestClass(String testImport) throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        // @Test is example.metadata.Test or the member type example.Markers.Test here, so the helper has no JUnit test and needs neither Ares nor a policy.
        writeSource("test/de/example/Helper.java", "package de.example;\n\n" + testImport + "\n\nclass Helper {\n\n    @Test\n    void describes() {\n    }\n}\n");
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void anAresMarkerRightAfterAModifierOrAnotherAnnotationCounts() throws IOException {
        writeBuildFile();
        String policy = SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION;
        // Java needs no whitespace before an @, so final@Public is the modifier final and the annotation @Public.
        String header = "@Public\n" + policy + "\nclass";
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace(header, policy + "@Public\nfinal class"));
        writeSource("test/de/example/OtherTest.java", TEST_CLASS.formatted("de.example", "OtherTest").replace(header, policy + "\nfinal@Public class"));
        String listed = "    - \"de.example.SortingTest\"\n";
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY.replace(listed, listed + "    - \"de.example.OtherTest\"\n"));

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void annotationsWithWhitespaceAfterTheAtSignCount() throws IOException {
        writeBuildFile();
        String spaced = TEST_CLASS.formatted("de.example", "SortingTest").replace("@Public", "@ /* Ares */ Public").replace("    @Test", "    @ Test");
        writeSource("test/de/example/SortingTest.java", spaced.replace("@de.tum.cit.ase.ares.api.Policy", "@ de.tum.cit.ase.ares.api.Policy"));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);
        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);

        // A qualified test annotation written with whitespace makes a test class too, which then needs a policy.
        // Without @Public, only the JUnit annotation makes OtherTest a test class.
        String withoutPolicy = TEST_CLASS.formatted("de.example", "OtherTest").replace(SecurityPolicyTestAnnotations.ACTIVE_ANNOTATION + "\n", "").replace("@Public\n", "");
        writeSource("test/de/example/OtherTest.java", withoutPolicy.replace("    @Test", "    @ org . junit.jupiter.api.Test"));

        assertUnsupported(UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY, "de.example.OtherTest");
    }

    @Test
    void aNestedTypeShadowsAMarkerOnlyWithinItsBody() throws IOException {
        writeBuildFile();
        // Helper.Public is in scope only inside SortingTest's body, so the @Public on SortingTest itself is still the Ares marker.
        writeSource("test/de/example/SortingTest.java",
                TEST_CLASS.formatted("de.example", "SortingTest").replace("import de.tum.cit.ase.ares.api.jupiter.Public;", "import de.tum.cit.ase.ares.api.jupiter.*;")
                        .replace("    @Test\n", "    static class Helper {\n\n        @interface Public {\n        }\n    }\n\n    @Test\n"));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void anUnrelatedClassWithTheNameOfATestClassInAnotherPackageIsNoTestClass() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/helpers/SortingTest.java", "package de.helpers;\n\nclass SortingTest {\n}\n");
        // Java resolves the superclass in the own package first, even though the wildcard import offers the test class of the same name.
        writeSource("test/de/helpers/SortingTestHelper.java", "package de.helpers;\n\nimport de.example.*;\n\nclass SortingTestHelper extends SortingTest {\n}\n");
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void namesThatOnlyResembleAnUnsupportedRegistrationDoNotCount() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java",
                TEST_CLASS.formatted("de.example", "SortingTest")
                        .replace("import org.junit.jupiter.api.Test;\n", "import org.junit.jupiter.api.Test;\nimport de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension;\n")
                        .replace("@Public\n", "@Public\n@de.other.JupiterAresTest\n"));
        TestRepositoryCheckout.writePolicy(root, "SecurityPolicy.yaml", POLICY);

        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void anInvalidPathOfAnActivePolicyIsMisconfiguredButNeverRead() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("SecurityPolicy.yaml", "../outside.yaml"));

        SandboxState state = TestRepositoryCheckout.evaluate(root);
        assertThat(state.status()).isEqualTo(SandboxStatus.MISCONFIGURED);
        assertThat(state.policyFiles()).singleElement().satisfies(policyFile -> assertThat(policyFile.problem()).isEqualTo(PolicyFileProblem.INVALID_PATH));
        assertThatIllegalArgumentException().isThrownBy(() -> TestRepositoryCheckout.writePolicy(root, "../outside.yaml", POLICY));

        // Ares does not read the policy of a switched off annotation, so its path does not matter.
        TestRepositoryCheckout.setPolicyAnnotationsActive(root, false);
        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.INACTIVE);
    }

    @Test
    void reportsPolicyFilesThatAreDirectoriesTooLargeOrNoPolicy() throws IOException {
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");

        Files.createDirectories(root.resolve("SecurityPolicy.yaml"));
        assertThat(onlyPolicyFileProblem()).isEqualTo(PolicyFileProblem.INVALID_PATH);
        Files.delete(root.resolve("SecurityPolicy.yaml"));

        FileUtils.writeStringToFile(root.resolve("SecurityPolicy.yaml").toFile(), "a".repeat(SecurityPolicyYaml.MAX_POLICY_SIZE + 1), StandardCharsets.UTF_8);
        assertThat(onlyPolicyFileProblem()).isEqualTo(PolicyFileProblem.TOO_LARGE);

        FileUtils.writeStringToFile(root.resolve("SecurityPolicy.yaml").toFile(), "key: [unclosed", StandardCharsets.UTF_8);
        assertThat(onlyPolicyFileProblem()).isEqualTo(PolicyFileProblem.UNPARSEABLE);

        FileUtils.writeStringToFile(root.resolve("SecurityPolicy.yaml").toFile(), "thisPolicyFileCompliesToThePolicyVersion: 1\n", StandardCharsets.UTF_8);
        assertThat(onlyPolicyFileProblem()).isEqualTo(PolicyFileProblem.UNPARSEABLE);

        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), "ext {\n    aresVersion = '2.3.0'\n}\n", StandardCharsets.UTF_8);
        assertThat(onlyPolicyFileProblem()).isEqualTo(PolicyFileProblem.TEST_CLASS_LIST_NOT_FOUND);
        assertThat(TestRepositoryCheckout.evaluate(root).status()).isEqualTo(SandboxStatus.CONFIGURED);
    }

    @Test
    void extractsThePermissionsUpToTheNextKeyOfTheSameLevel() {
        String template = """
                regardingTheSupervisedCode:
                  theFollowingResourceAccessesArePermitted:
                    # a comment stays
                    regardingTimeouts:

                      - timeout: 1
                  theFollowingClassesAreTestClasses: [ ]
                """;

        assertThat(TestRepositoryCheckout.extractResourcePermissions(template))
                .contains("  theFollowingResourceAccessesArePermitted:\n    # a comment stays\n    regardingTimeouts:\n\n      - timeout: 1\n");
    }

    @Test
    void extractsThePermissionsUpToTheEndOfTheFile() {
        assertThat(TestRepositoryCheckout.extractResourcePermissions("a:\n  theFollowingResourceAccessesArePermitted:\r\n    regardingTimeouts: [ ]"))
                .contains("  theFollowingResourceAccessesArePermitted:\n    regardingTimeouts: [ ]\n");
    }

    @Test
    void findsNoPermissionsInAPolicyWithoutThem() {
        assertThat(TestRepositoryCheckout.extractResourcePermissions("thisPolicyFileCompliesToThePolicyVersion: 1\n")).isEmpty();
    }

    @Test
    void neverReadsAPolicyBehindASymbolicLink() throws IOException {
        writeBuildFile();
        writeSource("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest").replace("SecurityPolicy.yaml", "policies/SecurityPolicy.yaml"));
        Path outside = Files.createDirectories(root.resolve("elsewhere"));
        FileUtils.writeStringToFile(outside.resolve("SecurityPolicy.yaml").toFile(), POLICY, StandardCharsets.UTF_8);
        try {
            Files.createSymbolicLink(root.resolve("policies"), outside);
        }
        catch (UnsupportedOperationException | IOException e) {
            assumeTrue(false, "The file system does not support symbolic links");
        }

        assertThat(onlyPolicyFileProblem()).isEqualTo(PolicyFileProblem.INVALID_PATH);
        assertThatIllegalArgumentException().isThrownBy(() -> TestRepositoryCheckout.writePolicy(root, "policies/SecurityPolicy.yaml", POLICY));
    }

    @Test
    void readsAndWritesTheAresVersionOfThePomAndNotOneOfAProfile() throws IOException {
        String pom = """
                <project>
                  <profiles>
                    <profile>
                      <id>next</id>
                      <properties>
                        <ares.version>2.3.0</ares.version>
                      </properties>
                    </profile>
                  </profiles>
                  <properties>
                    <ares.version>2.2.1</ares.version>
                  </properties>
                </project>
                """;
        // A profile applies its properties only while it is active, so the pin of the POM itself is the version the build uses.
        assertThat(TestRepositoryFiles.parseAresVersion(null, pom)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("pom.xml").toFile(), pom, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("pom.xml"))).isEqualTo(pom.replace("<ares.version>2.2.1</ares.version>", "<ares.version>2.4.0</ares.version>"));
        assertThat(TestRepositoryFiles.parseAresVersion(null,
                "<project><profiles><profile><properties><ares.version>2.3.0</ares.version></properties></profile></profiles></project>")).isEmpty();
    }

    @Test
    void aLongerVersionThatMakesTheBuildFileTooLargeToBeReadIsRefused() throws IOException {
        // The Gradle build file is one byte below the limit; a version two characters longer would make the readers skip it and read the version of the POM
        // instead.
        String pins = "ext {\n    aresVersion = '2.2.1'\n}\n";
        String gradle = pins + "\n".repeat((int) TestRepositoryFiles.MAX_SOURCE_SIZE - pins.length() - 1);
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradle, StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(root.resolve("pom.xml").toFile(), "<project><properties><ares.version>2.2.1</ares.version></properties></project>", StandardCharsets.UTF_8);

        assertThatExceptionOfType(TestRepositoryCheckout.SourceTooLargeException.class).isThrownBy(() -> TestRepositoryCheckout.writeAresVersion(root, "2.10.10"))
                .satisfies(exception -> assertThat(exception.path()).isEqualTo("build.gradle"));
        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(gradle);
    }

    @ParameterizedTest
    @ValueSource(strings = { "<!-- Profiles go into <profiles> -->\n", "<!-- </profiles> -->\n" })
    void aProfileTagInACommentNeitherStartsNorEndsTheProfiles(String comment) throws IOException {
        String pom = """
                <project>
                  %s
                  <properties>
                    <ares.version>2.2.1</ares.version>
                  </properties>
                  <profiles>
                    <!-- </profiles> -->
                    <profile>
                      <properties>
                        <ares.version>2.3.0</ares.version>
                      </properties>
                    </profile>
                  </profiles>
                </project>
                """.formatted(comment.strip());
        assertThat(TestRepositoryFiles.parseAresVersion(null, pom)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("pom.xml").toFile(), pom, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("pom.xml"))).isEqualTo(pom.replace("<ares.version>2.2.1</ares.version>", "<ares.version>2.4.0</ares.version>"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "def helper() {\n    def aresVersion = '2.3.0'\n    return aresVersion\n}\n", "tasks.register('notes') {\n    String aresVersion = \"2.3.0\"\n}\n",
            "def describe = {\n    final aresVersion = '2.3.0'\n}\n" })
    void aLocalVariableOfAGradleMethodOrClosureIsNoPin(String helper) throws IOException {
        String gradleBuild = helper + "ext { aresVersion = '2.2.1' }\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(helper + "ext { aresVersion = '2.4.0' }\n");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ext { aresVersion = '2.2' + '.1' }\n", "ext { aresVersion = \"${base}.1\" }\n", "ext.aresVersion = '2.2.1'.trim()\n",
            "ext { aresVersion = '2.2.1' }\next.aresVersion = \"${base}.1\"\n", "ext { aresVersion = '2.2.' /* comment */ + '1' }\n",
            "ext.aresVersion = '2.2.' /* first */ /* multi\nline */ + '1'\n" })
    void aGradleExpressionIsNoPin(String gradleBuild) throws IOException {
        // Artemis could neither read the version of an expression nor replace it without changing what the build computes.
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).isEmpty();
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isFalse();
        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(gradleBuild);
        assertThat(TestRepositoryFiles.parseAresVersion(null, "<project><properties><ares.version>${base.version}</ares.version></properties></project>")).isEmpty();
        // Next to a literal pin, an assignment without a readable value leaves the version the build uses unknown.
        assertThat(TestRepositoryFiles.parseAresVersion(null,
                "<project><properties><ares.version>2.2.1</ares.version></properties><properties><ares.version>${base.version}</ares.version></properties></project>")).isEmpty();
        assertThat(TestRepositoryFiles.parseAresVersion("ext { aresVersion = '2.2.1' }\nif (aresVersion == '2.2.1') { println 'Ares 2' }\n", null)).contains("2.2.1");
    }

    @Test
    void pinsOfDifferentVersionsPinNone() throws IOException {
        // The later assignment wins in Gradle, which the reader cannot tell in general, so neither version is read or replaced.
        String gradleBuild = "project.ext.aresVersion = '2.3.0'\nproject.ext.aresVersion = '2.2.1'\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).isEmpty();
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);
        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isFalse();

        // Pins of the same version leave no doubt, and a spaced Maven tag is a pin that is replaced as written.
        assertThat(TestRepositoryFiles.parseAresVersion("project.ext.aresVersion = '2.2.1'\nproject.ext.aresVersion = '2.2.1'\n", null)).contains("2.2.1");
        String pom = "<project><properties><ares.version >2.2.1</ares.version\n></properties></project>";
        assertThat(TestRepositoryFiles.parseAresVersion(null, pom)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("pom.xml").toFile(), pom, StandardCharsets.UTF_8);
        Files.delete(root.resolve("build.gradle"));
        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();
        assertThat(Files.readString(root.resolve("pom.xml"))).isEqualTo(pom.replace("2.2.1", "2.4.0"));
    }

    @Test
    void aGradleBuildThatAssignsTheAresVersionDecidesItEvenNextToAPom() throws IOException {
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", TEST_CLASS.formatted("de.example", "SortingTest"));
        String gradleBuild = "project.ext.aresVersion = '2.3.0'\nproject.ext.aresVersion = '2.2.1'\n";
        String pom = "<project><properties><ares.version>2.2.1</ares.version></properties></project>";
        // The Gradle build uses one of its own pins, so the pin of the POM next to it neither tells nor changes the version of the exercise.
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, pom)).isEmpty();
        var reason = new UnsupportedReason("build.gradle", UnsupportedReasonType.NO_ARES_VERSION_PINNED);
        assertThat(evaluate(sources, new BuildFiles(gradleBuild, pom)).unsupportedReasons()).containsExactly(reason);
        String profilePom = "<project><profiles><profile><properties><ares.version>2.3.0</ares.version></properties></profile></profiles></project>";
        assertThat(evaluate(sources, new BuildFiles(gradleBuild, profilePom)).unsupportedReasons()).containsExactly(reason);
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(root.resolve("pom.xml").toFile(), pom, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.detectBuildTool(root)).isEmpty();
        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isFalse();
        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(gradleBuild);
        assertThat(Files.readString(root.resolve("pom.xml"))).isEqualTo(pom);

        assertThat(TestRepositoryFiles.parseAresVersion("ext { aresVersion = \"${base}.1\" }\n", pom)).isEmpty();
        // A Gradle build that does not assign the version where the build reads it leaves it to the POM.
        assertThat(TestRepositoryFiles.parseAresVersion("plugins { id 'java' }\n", pom)).contains("2.2.1");
        assertThat(TestRepositoryFiles.parseAresVersion("// aresVersion = '2.3.0'\n", pom)).contains("2.2.1");
    }

    @Test
    void readsAndWritesOnlyTheAresVersionItselfAndNotALongerName() throws IOException {
        String gradleBuild = "def previous_aresVersion = '2.3.0'\nproject.ext.aresVersion = '2.2.1'\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo("def previous_aresVersion = '2.3.0'\nproject.ext.aresVersion = '2.4.0'\n");
    }

    @ParameterizedTest
    @ValueSource(strings = { "def example = /aresVersion = '2.3.0'/\n", "def example = $/aresVersion = '2.3.0'/$\n", "def example() {\n    return /aresVersion = '2.3.0'/\n}\n" })
    void ignoresAresVersionsInGradleSlashyStrings(String example) throws IOException {
        assertThat(TestRepositoryFiles.parseAresVersion(example + "ext { aresVersion = '2.2.1' }\n", null)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), example + "ext { aresVersion = '2.2.1' }\n", StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(example + "ext { aresVersion = '2.4.0' }\n");
    }

    @ParameterizedTest
    @ValueSource(strings = { "def half = total / 2\n", "def half = n++ / 2\n", "def half = n-- / 2\n", "def half = this / 2\n", "def half = (total) / 2\n",
            "def half = values[0] / 2\n", "def half = { total } / 2\n", "def half = \"total\" / 2\n" })
    void readsAndWritesAnAresVersionAfterADivision(String division) throws IOException {
        String gradleBuild = division + "ext { aresVersion = '2.2.1' }\ndef third = total / 3\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(gradleBuild.replace("2.2.1", "2.4.0"));
    }

    @Test
    void aGeneratedPolicyListsTestClassesWithUnicodeNamesCompletely() throws IOException {
        writeBuildFile();
        // The file name stays ASCII, so the test does not depend on how the file system encodes names; Java only requires it for public classes.
        writeTestClass("test/de/buecher/SortingTest.java", "de.bücher", "SortingÜTest");

        String policy = TestRepositoryCheckout.generateDefaultPolicy(root, BuildTool.GRADLE, Optional.of("de.bücher"), "");

        assertThat(policy).contains("    - \"de.bücher.SortingÜTest\"\n");
    }

    @ParameterizedTest
    @ValueSource(strings = { "def notes = \"\"\"\naresVersion = '9.9.9'\n\"\"\"\n", "def notes = '''aresVersion = \"9.9.9\"'''\n", "def quote = 'it\\'s aresVersion = \"9.9.9\"'\n",
            "def path = $/ $$ $/ aresVersion = '9.9.9' /$\n", "def pattern = / \\/ aresVersion = '9.9.9' /\n" })
    void ignoresAresVersionsInGradleStringsWithEscapesAndTripleQuotes(String example) throws IOException {
        String gradleBuild = example + "ext { aresVersion = '2.2.1' }\n";
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(gradleBuild.replace("2.2.1", "2.4.0"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "ext { aresVersion = '2.2.1' }\n/* aresVersion = '9.9.9'", "ext { aresVersion = '2.2.1' }\n// aresVersion = '9.9.9'",
            "ext { aresVersion = '2.2.1' }\ndef notes = 'aresVersion = \"9.9.9\"", "def notes = 'unclosed\next { aresVersion = '2.2.1' }\n",
            "def broken = + /\next { aresVersion = '2.2.1' }\n", "ext { aresVersion = '2.2.1' }\napply" })
    void readsTheAresVersionNextToCommentsAndStringsThatAreNotClosed(String gradleBuild) throws IOException {
        assertThat(TestRepositoryFiles.parseAresVersion(gradleBuild, null)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), gradleBuild, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo(gradleBuild.replace("2.2.1", "2.4.0"));
    }

    @Test
    void pinsTheVersionInAMavenBuildOutsideAnUnclosedComment() throws IOException {
        String pom = "<project><properties><ares.version>2.2.1</ares.version>\n<!-- <ares.version>9.9.9</ares.version>";
        assertThat(TestRepositoryFiles.parseAresVersion(null, pom)).contains("2.2.1");
        FileUtils.writeStringToFile(root.resolve("pom.xml").toFile(), pom, StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("pom.xml"))).isEqualTo(pom.replace("2.2.1", "2.4.0"));
    }

    @Test
    void pinsNoVersionWithoutABuildFileThatPinsOne() {
        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isFalse();
    }

    @Test
    void aTestClassWithTwoPoliciesIsUnsupportedAndHasNoAnnotationState() {
        String source = TEST_CLASS.formatted("de.example", "SortingTest").replace("class SortingTest",
                "@de.tum.cit.ase.ares.api.Policy(value = \"Other.yaml\")\nclass SortingTest");
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", source);

        assertThat(evaluate(sources, new BuildFiles("ext {\n    aresVersion = '2.2.1'\n}\n", null)).unsupportedReasons())
                .containsExactly(new UnsupportedReason("de.example.SortingTest", UnsupportedReasonType.UNEVALUABLE_ARGUMENTS));
        assertThat(TestRepositoryFiles.annotationStates(sources)).isEmpty();
    }

    @Test
    void theAnnotationStatesResolveTheSimpleNameLikeTheEvaluation() {
        // A type of the same package in another file shadows the Ares Policy that the wildcard import provides.
        String test = """
                package de.example;

                import de.tum.cit.ase.ares.api.*;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")
                class SortingTest {

                    @org.junit.jupiter.api.Test
                    @Policy(activated = false)
                    @de.tum.cit.ase.ares.api.Policy("Stress.yaml")
                    void runs() {
                    }
                }
                """;
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", test, "test/de/example/Policy.java",
                "package de.example;\n\npublic @interface Policy {\n    boolean activated();\n}\n");

        // Only the qualified annotation is Ares', and it is switched on.
        assertThat(TestRepositoryFiles.annotationStates(sources)).containsEntry("de.example.SortingTest#runs()", true);
    }

    @Test
    void theAnnotationStatesResolveTheSimpleNamesAcrossTheRepositoryLikeTheEvaluation() {
        // The helper's @Test is the annotation type of the package, not JUnit's, so the file has a single test class, which is switched off.
        String source = """
                package de.example;

                import org.junit.jupiter.api.*;

                @de.tum.cit.ase.ares.api.jupiter.Public
                @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml", activated = false)
                class SortingTest {

                    @org.junit.jupiter.api.Test
                    void runs() {
                    }
                }

                class Helper {

                    @Test
                    void helps() {
                    }
                }
                """;
        Map<String, String> sources = Map.of("test/de/example/SortingTest.java", source, "test/de/example/Test.java", "package de.example;\n\npublic @interface Test {\n}\n");

        assertThat(TestRepositoryFiles.annotationStates(sources)).containsEntry("de.example.SortingTest", false);
    }

    @Test
    void readsNoPolicyOutsideTheRootAndNoPolicyThatIsNoUtf8() throws IOException {
        Path absoluteRoot = root.toAbsolutePath().normalize();
        FileUtils.writeByteArrayToFile(root.resolve(TestRepositoryFiles.POLICY_FILE_NAME).toFile(), new byte[] { (byte) 0xC3, (byte) 0x28 });

        assertThat(TestRepositoryCheckout.readPolicyFile(absoluteRoot, "../outside.yaml").problem()).isEqualTo(PolicyFileProblem.INVALID_PATH);
        assertThat(TestRepositoryCheckout.readPolicyFile(absoluteRoot, TestRepositoryFiles.POLICY_FILE_NAME).problem()).isEqualTo(PolicyFileProblem.UNPARSEABLE);
        assertThat(TestRepositoryCheckout.addTestClassesToPolicy(root, "missing.yaml", List.of("de.example.SortingTest"))).isFalse();
    }

    @Test
    void aJavaSourceThatIsNoUtf8FailsTheEvaluation() throws IOException {
        writeBuildFile();
        FileUtils.writeByteArrayToFile(root.resolve("test/SortingTest.java").toFile(), new byte[] { (byte) 0xC3, (byte) 0x28 });

        assertThatThrownBy(() -> TestRepositoryCheckout.evaluate(root)).isInstanceOf(UncheckedIOException.class);
    }

    @Test
    void skipsJavaSourcesAndBuildFilesAboveTheSizeLimitLikeTheReaderOfACommit() throws IOException {
        String padding = "// padding\n".repeat(110_000);
        writeBuildFile();
        writeTestClass("test/de/example/SortingTest.java", "de.example", "SortingTest");
        writeSource("test/de/example/HugeTest.java", TEST_CLASS.formatted("de.example", "HugeTest") + padding);

        assertThat(TestRepositoryCheckout.javaSources(root)).containsOnlyKeys("test/de/example/SortingTest.java");

        writeSource("build.gradle", "ext {\n    aresVersion = '2.2.1'\n}\n" + padding);

        assertThat(TestRepositoryCheckout.detectBuildTool(root)).isEmpty();
        assertThat(TestRepositoryCheckout.readAresVersion(root)).isEmpty();
    }

    @Test
    void findsNoSourcesInARepositoryThatDoesNotExist() {
        assertThat(TestRepositoryCheckout.javaSources(root.resolve("missing"))).isEmpty();
        assertThat(TestRepositoryFiles.isJavaSourcePath("test//de/example/SortingTest.java", _ -> false)).isTrue();
    }

    @Test
    void aPolicyBelowAFileIsAnInvalidPathAndOneBelowAMissingDirectoryIsMissing() throws IOException {
        FileUtils.writeStringToFile(root.resolve("notes.txt").toFile(), "notes", StandardCharsets.UTF_8);
        Path absoluteRoot = root.toAbsolutePath().normalize();

        // No file can be below notes.txt, so repairing the policy could not write it there.
        assertThat(TestRepositoryCheckout.readPolicyFile(absoluteRoot, "notes.txt/SecurityPolicy.yaml").problem()).isEqualTo(PolicyFileProblem.INVALID_PATH);
        assertThat(TestRepositoryCheckout.readPolicyFile(absoluteRoot, "notes.txt/nested/SecurityPolicy.yaml").problem()).isEqualTo(PolicyFileProblem.INVALID_PATH);
        assertThat(TestRepositoryCheckout.readPolicyFile(absoluteRoot, "policies/SecurityPolicy.yaml").problem()).isEqualTo(PolicyFileProblem.MISSING);
    }

    @Test
    void refusesToWriteOrDeleteAPolicyWhereThereIsNoFile() throws IOException {
        Files.createDirectories(root.resolve(TestRepositoryFiles.POLICY_FILE_NAME).resolve("nested"));
        FileUtils.writeStringToFile(root.resolve("notes.txt").toFile(), "notes", StandardCharsets.UTF_8);

        assertThatIllegalArgumentException().isThrownBy(() -> TestRepositoryCheckout.writePolicy(root, TestRepositoryFiles.POLICY_FILE_NAME, POLICY));
        assertThatIllegalArgumentException().isThrownBy(() -> TestRepositoryCheckout.writePolicy(root, "../SecurityPolicy.yaml", POLICY));
        assertThatIllegalArgumentException().isThrownBy(() -> TestRepositoryCheckout.writePolicy(root, "notes.txt/SecurityPolicy.yaml", POLICY));
        // A directory at the path of a policy is no policy file, so deleting the policy leaves it alone.
        TestRepositoryCheckout.deletePolicyFileIfPolicy(root, TestRepositoryFiles.POLICY_FILE_NAME);
        assertThat(root.resolve(TestRepositoryFiles.POLICY_FILE_NAME).resolve("nested")).isDirectory();
    }

    @Test
    void aGeneratedPolicyWithoutPackageAndTestClassesHasAnEmptyList() {
        String policy = TestRepositoryCheckout.generateDefaultPolicy(root, BuildTool.MAVEN, Optional.of(" "), "");

        assertThat(policy).contains("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ\n  theFollowingClassesAreTestClasses: [ ]\n").doesNotContain("theSupervisedCodeUsesTheFollowingPackage");
    }

    @Test
    void pinsTheVersionOnlyWhereTheBuildReadsIt() throws IOException {
        FileUtils.writeStringToFile(root.resolve("build.gradle").toFile(), "// aresVersion = '2.3.0'\ndef aresVersion = '2.2.1'\n", StandardCharsets.UTF_8);

        assertThat(TestRepositoryCheckout.writeAresVersion(root, "2.4.0")).isTrue();

        assertThat(Files.readString(root.resolve("build.gradle"))).isEqualTo("// aresVersion = '2.3.0'\ndef aresVersion = '2.4.0'\n");
    }
}
