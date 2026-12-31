package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ApprovedStructuralContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void enumGenericSuperclassRetainsItsOwnTypeArgument() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public enum RoastProfile { LIGHT; public java.util.List<String> labels(); }
                ```
                """, Set.of("RoastProfile"));

        assertThat(parsed.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(parsed.contract().toOracle("example")).get(0);
        assertThat(oracle.at("/genericApi/signatures").toString()).contains("superclass:Enum<RoastProfile>", "method:labels[]:List<String>");
    }

    /** Ares matches member annotations exactly and reads an absent list as none, so an approved {@code @Test} must reach the oracle or a correct solution fails testMethods. */
    @Test
    void approvedAnnotationsReachTheOracleAsAresSimpleNames() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                @DisplayName("validator") public class CommandLineValidatorTest {
                    @Deprecated public String label;
                    @Deprecated public CommandLineValidatorTest() { ... }
                    @org.junit.jupiter.api.Test @SuppressWarnings("unused") public void testNullInput();
                    @Override public String toString();
                    public void helper();
                }
                ```
                """, Set.of("CommandLineValidatorTest"));

        assertThat(parsed.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(parsed.contract().toOracle("example")).get(0);
        assertThat(oracle.at("/class/annotations").toString()).isEqualTo("[\"DisplayName\"]");
        assertThat(oracle.at("/attributes/0/annotations").toString()).isEqualTo("[\"Deprecated\"]");
        assertThat(oracle.at("/constructors/0/annotations").toString()).isEqualTo("[\"Deprecated\"]");
        JsonNode methods = oracle.get("methods");
        assertThat(methods.findValues("name").stream().map(JsonNode::asString)).containsExactly("testNullInput", "toString", "helper");
        // Compiler-only annotations never reach runtime reflection, so they are left out like the absent list of an unannotated member.
        assertThat(methods.get(0).get("annotations").toString()).isEqualTo("[\"Test\"]");
        assertThat(methods.get(1).has("annotations")).isFalse();
        assertThat(methods.get(2).has("annotations")).isFalse();

        String solution = """
                package example;
                import org.junit.jupiter.api.Test;
                @DisplayName("validator") public class CommandLineValidatorTest {
                    @Deprecated public String label;
                    @Deprecated public CommandLineValidatorTest() {}
                    @Test public void testNullInput() {}
                    @Override public String toString() { return ""; }
                    public void helper() {}
                }
                """;
        assertThat(parsed.contract().solutionOracleMismatches(Map.of("example/CommandLineValidatorTest.java", solution), "example")).isEmpty();
        assertThat(parsed.contract().solutionOracleMismatches(Map.of("example/CommandLineValidatorTest.java", solution.replace("@Test public", "public")), "example"))
                .singleElement().asString().contains("testNullInput");
    }

    /** A Public API block may omit the import of a {@code java.lang.annotation} type; its retention still decides whether the oracle requires it. */
    @Test
    void anUnimportedSourceRetainedAnnotationStaysOutOfTheOracle() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Buffer {
                    @Native public static final int DEFAULT_SIZE = 10;
                }
                ```
                """, Set.of("Buffer"));

        assertThat(parsed.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(parsed.contract().toOracle("example")).get(0);
        assertThat(oracle.at("/attributes/0").has("annotations")).as("@Native has source retention").isFalse();
    }

    /** Ares sees only runtime-retained annotations; one the compiler discards must not reach the oracle, or a matching solution fails its structural check. */
    @Test
    void annotationsWithoutRuntimeRetentionStayOutOfTheOracle() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Buffer {
                    @java.lang.annotation.Native public static final int DEFAULT_SIZE = 10;
                    @Deprecated public static final int LEGACY_SIZE = 5;
                    @SafeVarargs @SuppressWarnings("unchecked") public static final void fill(Object first);
                }
                ```
                """, Set.of("Buffer"));

        assertThat(parsed.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(parsed.contract().toOracle("example")).get(0);
        assertThat(oracle.at("/attributes/0/name").asString()).isEqualTo("DEFAULT_SIZE");
        assertThat(oracle.at("/attributes/0").has("annotations")).as("@Native has source retention").isFalse();
        assertThat(oracle.at("/attributes/1/annotations").toString()).isEqualTo("[\"Deprecated\"]");
        assertThat(oracle.at("/methods/0/annotations").toString()).isEqualTo("[\"SafeVarargs\"]");
        String solution = """
                package example;
                public class Buffer {
                    @java.lang.annotation.Native public static final int DEFAULT_SIZE = 10;
                    @Deprecated public static final int LEGACY_SIZE = 5;
                    @SafeVarargs @SuppressWarnings("unchecked") public static final void fill(Object first) {}
                }
                """;
        assertThat(parsed.contract().solutionOracleMismatches(Map.of("example/Buffer.java", solution), "example")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "extends", "implements" })
    void genericSupertypesRetainTheirApprovedArguments(String relationship) {
        String declaration = "public class Box " + relationship + " Base<String> {}";
        var parsed = ApprovedStructuralContract.parse("## Public API\n```java\n" + declaration + "\n```", Set.of("Box"));
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Box.java", declaration))).isEmpty();
        for (String replacement : Set.of("Base", "Base<Integer>")) {
            Map<String, String> source = Map.of("Box.java", declaration.replace("Base<String>", replacement));
            assertThat(parsed.contract().solutionSurfaceReasons(source)).isNotEmpty();
            assertThat(parsed.contract().templateSurfaceReasons(source, Set.of("Box"))).isNotEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "public Document() {}" })
    void explicitAndImplicitPublicDefaultConstructorsAreEquivalent(String constructor) {
        var parsed = ApprovedStructuralContract.parse("## Public API\n```java\npublic class Document { " + constructor + " }\n```", Set.of("Document"));
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Document.java", "public class Document {}"))).isEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Document.java", "public class Document { public Document() {} }"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "private", "protected", "" })
    void nonPublicConstructorCannotSatisfyPublicDefaultConstructor(String visibility) {
        var parsed = ApprovedStructuralContract.parse("## Public API\n```java\npublic class Document {}\n```", Set.of("Document"));
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Document.java", "public class Document { " + visibility + " Document() {} }")))
                .anyMatch(reason -> reason.contains("public API"));
    }

    @Test
    void studentOwnedConstructorIsOmittedOnlyFromTemplateContract() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Document {
                    /** @studentCreates */
                    public Document(int value);
                }
                ```
                """, Set.of("Document"));
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.contract().templateSurfaceReasons(Map.of("Document.java", "public class Document {}"), Set.of("Document"))).isEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Document.java", "public class Document {}"))).isNotEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Document.java", "public class Document { public Document(int value) {} }"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/** @studentCreates body of warmest */ public int warmest();", "/** @studentCreates test body */ public void testWarmest();",
            "public void update(); // /** @studentCreates */ add the throws clause later", "/* @studentCreates */ public void update() throws ChangeException;",
            "public void update() throws ChangeException; // @studentCreates", "/** @studentCreates */ public int count;", "/** @studentCreates */ public class Nested {}" })
    void misplacedOwnershipMarkersCannotSilentlyChangeTheApprovedContract(String member) {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Document {
                    %s
                }
                ```
                """.formatted(member), Set.of("Document"), Set.of());

        assertThat(parsed.errors()).anyMatch(reason -> reason.contains("@studentCreates") && reason.contains("constructor or method"));
    }

    @Test
    void studentCreatedMethodRetainsItsCheckedExceptionInTheSolutionContract() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Document {
                    public Document();
                    /** @studentCreates */
                    public void update() throws ChangeException;
                }
                ```
                ```java
                public class ChangeException extends Exception {}
                ```
                """, Set.of("Document", "ChangeException"), Set.of("ChangeException"));

        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.contract().templateDependencies(Set.of("Document"), Set.of("ChangeException"))).isEmpty();
        assertThat(parsed.contract().templateSurfaceReasons(Map.of("Document.java", "public class Document { public Document() {} }"), Set.of("Document"))).isEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Document.java", """
                public class Document {
                    public Document() {}
                    public void update() throws ChangeException {}
                }
                """, "ChangeException.java", "public class ChangeException extends Exception {}"))).isEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Document.java", "public class Document { public Document() {} public void update() {} }",
                "ChangeException.java", "public class ChangeException extends Exception {}"))).anyMatch(reason -> reason.contains("throws=[ChangeException]"));
    }

    @Test
    void unboundedGenericClassSeedsErasedAresSignaturesAndAnIndependentGenericContract() throws Exception {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Container<T> {
                    public Container(T value) { ... }
                    public T get();
                    public java.util.List<T> values();
                    public void replace(T[] values);
                }
                ```
                """, Set.of("Container"));

        assertThat(parsed.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(parsed.contract().toOracle("example")).get(0);
        assertThat(oracle.at("/genericApi/parameterCount").asInt()).isEqualTo(1);
        assertThat(oracle.at("/genericApi/signatures").toString()).contains("method:get[]:$0", "method:values[]:List<$0>", "method:replace[$0[]]:void", "constructor:[$0]");
        assertThat(oracle.at("/methods/0/returnType").asString()).isEqualTo("Object");
        assertThat(oracle.at("/methods/2/parameters/0").asString()).isEqualTo("Object[]");
        assertThat(oracle.at("/constructors/0/parameters/0").asString()).isEqualTo("Object");
    }

    @Test
    void genericVariablesRemainDistinctFromShadowedQualifiedClasses() throws Exception {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Container<Object> {
                    public Object get();
                    public java.lang.Object raw();
                    public java.util.List<Object> values();
                    public java.util.List<java.lang.Object> rawValues();
                }
                ```
                """, Set.of("Container"));
        assertThat(parsed.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(parsed.contract().toOracle("example")).get(0);
        assertThat(oracle.at("/genericApi/signatures").toString()).contains("method:get[]:$0", "method:raw[]:Object", "method:values[]:List<$0>",
                "method:rawValues[]:List<Object>");
    }

    @Test
    void boundedTypeParametersStillFailClosed() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Container<T extends Number> {}
                ```
                """, Set.of("Container"));
        assertThat(parsed.errors()).anyMatch(reason -> reason.contains("bounded type parameter"));
    }

    @Test
    void methodCreationLeavesExistingClassAndOperationsInTheStarter() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Palette {
                    public int size();
                    /** @studentCreates */
                    public void add(String color);
                }
                ```
                """, Set.of("Palette"), Set.of());
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.contract().templateSurfaceReasons(Map.of("Palette.java", "public class Palette { public int size() { return 0; } }"), Set.of("Palette"))).isEmpty();
        assertThat(parsed.contract().templateSurfaceReasons(Map.of("Palette.java", "public class Palette { public int size() { return 0; } public void add(String color) {} }"),
                Set.of("Palette")))
                .anyMatch(reason -> reason.contains("extra") && reason.contains("add") && reason.contains("@studentCreates") && reason.contains("solution-only declarations")
                        && reason.contains("supplied callers"));
        assertThat(parsed.contract().templateSurfaceReasons(Map.of("Palette.java", "public class Palette {}"), Set.of("Palette")))
                .anyMatch(reason -> reason.contains("missing") && reason.contains("size"));
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Palette.java", "public class Palette { public int size() { return 0; } }")))
                .anyMatch(reason -> reason.contains("missing") && reason.contains("add"));
    }

    @Test
    void unapprovedHelperIsNotMisreportedAsStudentDeclarationWork() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Palette {
                    public int size();
                }
                ```
                """, Set.of("Palette"), Set.of());

        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.contract().templateSurfaceReasons(Map.of("Palette.java", "public class Palette { public int size() { return 0; } public void debug() {} }"),
                Set.of("Palette"))).anyMatch(reason -> reason.contains("extra") && reason.contains("debug")).noneMatch(reason -> reason.contains("solution-only declarations"));
    }

    @Test
    void constructorCreationPreservesTheStartersImplicitConstructor() {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Palette {
                    /** @studentCreates */
                    public Palette(int capacity) { ... }
                }
                ```
                """, Set.of("Palette"), Set.of());
        assertThat(parsed.errors()).isEmpty();
        assertThat(parsed.contract().templateSurfaceReasons(Map.of("Palette.java", "public class Palette {}"), Set.of("Palette"))).isEmpty();
        assertThat(parsed.contract().solutionSurfaceReasons(Map.of("Palette.java", "public class Palette { public Palette(int capacity) {} }"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "private final int code; Mode(int code) { this.code = code; } public int code() { return code; }",
            "private Mode(int code) {} public int code() { return 1; }", "private int helper() { return 1; } Mode(int code) {} public int code() { return helper(); }" })
    void enumPrivateImplementationMembersAreNotInventedPublicApi(String implementation) {
        var result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public enum Mode { FAST(1); public int code(); }
                ```
                """, Set.of("Mode"));

        assertThat(result.errors()).isEmpty();
        assertThat(result.contract().solutionSurfaceReasons(Map.of("src/Mode.java", "public enum Mode { FAST(1); " + implementation + " }"))).isEmpty();
    }

    @Test
    void completedEnumContractRequiresTheExtensionWithoutAdmittingOtherConstants() {
        var completed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public enum Mode { FIRST, SECOND, ADDED; }
                ```
                """, Set.of("Mode"));
        assertThat(completed.errors()).isEmpty();
        assertThat(completed.contract().solutionSurfaceReasons(Map.of("Mode.java", "public enum Mode { FIRST, SECOND, ADDED; }"))).isEmpty();
        assertThat(completed.contract().solutionSurfaceReasons(Map.of("Mode.java", "public enum Mode { FIRST, SECOND; }"))).anyMatch(reason -> reason.contains("enum:ADDED"));
        assertThat(completed.contract().solutionSurfaceReasons(Map.of("Mode.java", "public enum Mode { FIRST, SECOND, ADDED, INVENTED; }")))
                .anyMatch(reason -> reason.contains("enum:INVENTED"));
    }

    @Test
    void privateInterfaceHelperDoesNotBecomeAContractMethod() {
        var result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public interface Label { default String label() { return ""; } }
                ```
                """, Set.of("Label"));

        assertThat(result.errors()).isEmpty();
        assertThat(result.contract().solutionSurfaceReasons(Map.of("src/Label.java", """
                public interface Label {
                    default String label() { return format(); }
                    private String format() { return "ready"; }
                }
                """))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "public", "protected" })
    void enumVisibleImplementationFieldsStillRequireAnApprovedContract(String visibility) {
        var result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public enum Mode { FAST; }
                ```
                """, Set.of("Mode"));

        assertThat(result.errors()).isEmpty();
        assertThat(result.contract().solutionSurfaceReasons(Map.of("src/Mode.java", "public enum Mode { FAST; " + visibility + " int unexpected; }")))
                .anyMatch(reason -> reason.contains("extra") && reason.contains("unexpected"));
    }

    @Test
    void parsesFencedJavaByAstOwnerWithoutInventingAttributes() throws Exception {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API

                ### NearestStrategy
                ```java
                public class NearestStrategy implements DispatchStrategy {
                    public NearestStrategy();
                    @Override
                    public Elevator selectElevator(List<Elevator> elevators, int callFloor);
                }
                ```

                ### ElevatorDispatcher
                ```java
                public class ElevatorDispatcher {
                    public ElevatorDispatcher(List<Elevator> elevators, DispatchStrategy initialStrategy) { ... }
                    public void setStrategy(DispatchStrategy strategy);
                    public Elevator dispatch(int callFloor);
                }
                ```

                ## Testing Strategy
                """, Set.of("NearestStrategy", "ElevatorDispatcher"));

        assertThat(result.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(result.contract().toOracle("seededexercise"));
        assertThat(oracle.toString()).contains("\"name\":\"NearestStrategy\"", "\"interfaces\":[\"DispatchStrategy\"]", "\"name\":\"selectElevator\"",
                "\"parameters\":[\"List\",\"int\"]", "\"name\":\"ElevatorDispatcher\"").doesNotContain("attributes", "classNearestStrategyimplements");
    }

    @Test
    void keepsCrossOwnerTypesWithTheDeclaringAstType() throws Exception {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ### Alpha
                ```java
                public class Alpha {
                    public Alpha();
                    public Beta combine(Beta input, Gamma fallback);
                }
                ```
                ### Beta
                ```java
                public class Beta { public Beta(); }
                ```
                ### Gamma
                ```java
                public class Gamma { public Gamma(); }
                ```
                ## Testing Strategy
                """, Set.of("Alpha", "Beta", "Gamma"));

        assertThat(result.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(result.contract().toOracle("example"));
        JsonNode alpha = oracle.get(0);
        assertThat(alpha.path("methods").toString()).contains("combine", "Beta", "Gamma");
    }

    @Test
    void rejectsMissingAndUnparseableStudentCreatedApis() {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ### Alpha
                Alpha implements `work` somehow.
                """, Set.of("Alpha", "Beta"));

        assertThat(result.errors()).anyMatch(error -> error.contains("Alpha needs one exact Java declaration"))
                .anyMatch(error -> error.contains("Beta needs one exact Java declaration"));
    }

    @Test
    void rendersNegativeTypeKindChecksAndTheImplicitPublicConstructor() throws Exception {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Worker {
                    public static int work(int input);
                }
                ```
                """, Set.of("Worker"));

        assertThat(result.errors()).isEmpty();
        JsonNode oracle = MAPPER.readTree(result.contract().toOracle("example"));
        assertThat(oracle.at("/0/class/isInterface").asBoolean()).isFalse();
        assertThat(oracle.at("/0/class/isEnum").asBoolean()).isFalse();
        assertThat(oracle.at("/0/class/isAbstract").asBoolean()).isFalse();
        assertThat(oracle.at("/0/constructors/0/modifiers/0").asString()).isEqualTo("public");
    }

    @Test
    void serializesExactExceptionDeclarationsForNonGenericMethodsAndConstructors() throws Exception {
        var parsed = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Reader {
                    public Reader() throws java.io.IOException;
                    public int read() throws java.sql.SQLException, java.io.IOException;
                    public void close();
                }
                ```
                """, Set.of("Reader"));
        assertThat(parsed.errors()).isEmpty();
        var oracle = MAPPER.readTree(parsed.contract().toOracle("example"));
        assertThat(oracle.at("/0/genericApi/signatures")).hasSize(3);
        assertThat(oracle.at("/0/genericApi/signatures").toString()).contains("constructor:[]:throws=[java.io.IOException]",
                "method:read[]:int:throws=[java.io.IOException, java.sql.SQLException]", "method:close[]:void:throws=[]");
    }

    @Test
    void serializesTheImplicitConstructorsEmptyExceptionContract() throws Exception {
        var parsed = ApprovedStructuralContract.parse("## Public API\n```java\npublic class Reader {}\n```", Set.of("Reader"));
        var oracle = MAPPER.readTree(parsed.contract().toOracle("example"));
        assertThat(oracle.at("/0/genericApi/signatures/0").asString()).isEqualTo("constructor:[]:throws=[]");
    }

    @Test
    void rejectsAuthorityTheStructuralGraderCannotRepresentExactly() {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public record RecordType(int value) {}
                ```
                ```java
                public class VarargsType {
                    public void add(String... values);
                }
                ```
                """, Set.of("RecordType", "VarargsType"));

        assertThat(result.errors()).anyMatch(error -> error.contains("RecordType uses a record")).anyMatch(error -> error.contains("VarargsType uses a varargs"));
    }

    @Test
    void rejectsPackagePrivateApiAndTypesNotDeclaredByTheDesign() {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                class Worker {
                    void work();
                }
                public class Invented {
                    public void escape();
                }
                ```
                """, Set.of("Worker"), Set.of("Worker"));

        assertThat(result.errors()).anyMatch(error -> error.contains("Worker must be declared public")).anyMatch(error -> error.contains("package-private signatures"))
                .anyMatch(error -> error.contains("Invented") && error.contains("no row in ## Design"));
    }

    @Test
    void retainsGenericSourceTypesForExactSurfaceComparison() {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class Box {
                    public java.util.List<String> values();
                }
                ```
                """, Set.of("Box"), Set.of());

        assertThat(result.errors()).isEmpty();
        assertThat(result.contract()
                .solutionSurfaceReasons(java.util.Map.of("src/Box.java", "public class Box { public java.util.List<Integer> values() { return java.util.List.of(); } }")))
                .singleElement().satisfies(reason -> assertThat(reason).contains("List<String>", "List<Integer>"));
    }

    @Test
    void treatsImportedAndFullyQualifiedGenericTypesAsTheSameApiWhileRenderingAresSimpleNames() throws Exception {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public interface DispatchStrategy {
                    Elevator select(java.util.List<Elevator> elevators, int callFloor);
                }
                ```
                ```java
                public class Elevator {}
                ```
                """, Set.of("DispatchStrategy", "Elevator"), Set.of("DispatchStrategy"));

        assertThat(result.errors()).isEmpty();
        assertThat(result.contract().solutionSurfaceReasons(java.util.Map.of("src/DispatchStrategy.java", """
                package seededexercise;
                import java.util.List;
                public interface DispatchStrategy {
                    Elevator select(List<Elevator> elevators, int callFloor);
                }
                """, "src/Elevator.java", "package seededexercise; public class Elevator {}"))).isEmpty();

        JsonNode oracle = MAPPER.readTree(result.contract().toOracle("seededexercise", Set.of("DispatchStrategy")));
        assertThat(oracle.at("/0/methods/0/parameters/0").asString()).isEqualTo("List");
    }

    @Test
    void doesNotConfuseAnExerciseTypeWithAnEquallyNamedLibraryType() {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class List {}
                ```
                ```java
                public class Box {
                    public java.util.List<List> values();
                }
                ```
                """, Set.of("Box", "List"), Set.of());

        assertThat(result.errors()).isEmpty();
        assertThat(result.contract().solutionSurfaceReasons(java.util.Map.of("src/List.java", "package example; public class List {}", "src/Box.java", """
                package example;
                public class Box {
                    public java.util.List<List> values() { return java.util.List.of(); }
                }
                """))).isEmpty();
    }

    @Test
    void projectsOnlyStudentCreatedTypesWhileRetainingTheWholeDesignContract() throws Exception {
        ApprovedStructuralContract.ParseResult result = ApprovedStructuralContract.parse("""
                ## Public API
                ```java
                public class GivenType { public int value(); }
                ```
                ```java
                public interface StudentType { int work(); }
                ```
                """, Set.of("GivenType", "StudentType"), Set.of("StudentType"));

        assertThat(result.errors()).isEmpty();
        var oracle = MAPPER.readTree(result.contract().toOracle("example", Set.of("StudentType")));
        assertThat(oracle).hasSize(1);
        assertThat(oracle.at("/0/class/name").asString()).isEqualTo("StudentType");
        assertThat(result.contract().typeNames()).containsExactlyInAnyOrder("GivenType", "StudentType");
    }
}
