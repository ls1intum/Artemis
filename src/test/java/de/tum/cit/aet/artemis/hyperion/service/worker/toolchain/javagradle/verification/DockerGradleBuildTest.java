package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceAccessMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.dockerjava.api.DockerClient;

import tools.jackson.dataformat.yaml.YAMLMapper;

import de.tum.cit.aet.artemis.aiworker.config.DockerConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSandboxConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSettings;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.DockerSandboxService;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.SandboxTestPolicy;
import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief.Mode;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationResources;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.RepositoryRole;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.agent.SandboxAgentTools;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.ContractWitness;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.SemanticMutant;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.CollectedReports;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.GenerationWorkspace;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.SandboxBuildCommands;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

/**
 * Actual offline canonical Gradle and Maven builds; a shell-only image cannot satisfy this contract.
 * Every test has its own sandbox, so the tests run side by side, but never next to the tests of the sandbox isolation.
 */
@EnabledIfEnvironmentVariable(named = "HYPERION_GRADLE_TEST_IMAGE", matches = "sha256:[a-f0-9]{64}")
@Execution(ExecutionMode.CONCURRENT)
@ResourceLock(value = SandboxTestPolicy.SANDBOX_RESOURCE, mode = ResourceAccessMode.READ)
class DockerGradleBuildTest {

    /** A sandbox may use two processors, and the CI runner has four: more sandboxes at a time would only slow each other down. */
    private static final Semaphore SANDBOX_SLOTS = new Semaphore(2);

    private final GenerationResources resources = new GenerationResources();

    private final SandboxBuildCommands commands = new SandboxBuildCommands(resources);

    private final GenerationWorkspace workspace = new GenerationWorkspace(resources);

    private final GenerationInput exercise = new GenerationInput(1, "de.tum.cit.aet.reference", "Count passing scores.", false, Set.of(), Set.of(), GenerationBuildTool.GRADLE);

    private static final ContractWitness HIGH_SCORE_WITNESS = new ContractWitness("R1", "testScoreAboveOneHundred", """
            /*
             import fixture.NotARealImport;
             */
            import java.util.HashSet;
            import java.util.Set;

            @Test
            void testScoreAboveOneHundred() throws java.io.IOException {
                int score = Integer.parseInt(java.nio.file.Files.readString(java.nio.file.Path.of("fixtures/witness-scores.txt")).strip());
                String importExample = ""\"
                        import fixture.NotARealImport;
                        ""\";
                assertEquals(1L, importExample.lines().count());
                assertTrue(importExample.contains("NotARealImport"));
                Set<Integer> observed = new HashSet<>();
                observed.add(score);
                assertEquals(Set.of(150), observed);
                assertNotNull(getClazz("de.tum.cit.aet.reference.ScoreCalculator"));
                assertThrows(SecurityException.class, UnregisteredFixtureReader::readFixture);
                assertEquals(1, ScoreCalculator.countPassing(new int[] {score}), "R1: every score at least 50 passes");
            }
            """, "incorrectly rejects passing scores above 100");

    private DockerClient docker;

    private DockerSandboxService sandbox;

    @BeforeEach
    void setup() {
        SANDBOX_SLOTS.acquireUninterruptibly();
        docker = new DockerConfiguration().dockerClient();
        var settings = new WorkerSettings("gradle-test-" + UUID.randomUUID(), System.getenv("HYPERION_GRADLE_TEST_IMAGE"), "runc", 2L * 1024 * 1024 * 1024, 200_000, 256,
                Duration.ofSeconds(10), Duration.ofSeconds(45), Duration.ofMinutes(2), 1, "hyperion-generation", "java-gradle");
        sandbox = new DockerSandboxService(docker, new WorkerSandboxConfiguration().sandboxPolicy(settings, docker));
    }

    @AfterEach
    void cleanup() throws IOException {
        try {
            sandbox.destroyActiveSessions();
            docker.close();
        }
        finally {
            SANDBOX_SLOTS.release();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void emptyRepositoryRootsRemainReadableAfterSeedingAndReset(boolean reset) {
        String session = sandbox.createSession();
        WorkspaceSnapshot sourceOnlyTemplate = new WorkspaceSnapshot(List.of(new WorkspaceFile("template/src/Old.java", "class Old {}".getBytes(StandardCharsets.UTF_8), false)));
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.GENERATE, sourceOnlyTemplate, true);
        if (reset) {
            sandbox.resetSession(session);
            workspace.materializeRepositoryFiles(sandbox, session, exercise, Mode.GENERATE, seed.repositoryTextFiles(), seed.repositoryMetadata(), seed.repositoryBinaryFiles(),
                    exercise.problemStatement(), null, null);
        }

        JavaSourceSnapshot sources = JavaSourceSnapshot.capture(sandbox, session);
        assertThat(sources.templateFiles()).isEmpty();
        assertThat(sources.solutionFiles()).isEmpty();
        assertThat(sources.testsFiles()).isEmpty();
        for (RepositoryRole role : List.of(RepositoryRole.TEMPLATE, RepositoryRole.SOLUTION, RepositoryRole.TESTS)) {
            var extracted = workspace.extractRepository(sandbox, session, role, seed.repositoryMetadata().get(role));
            assertThat(extracted.extractionFailed()).as("%s extraction after reset=%s", role, reset).isFalse();
            assertThat(extracted.files()).isEmpty();
        }
    }

    @Test
    void largeFileWritesAndEditsUseArchiveTransfer() throws IOException {
        String session = sandbox.createSession();
        var tools = new SandboxAgentTools(sandbox, session, null, null);
        String prefix = "preserve this prefix\n".repeat(8_000);
        String path = "solution/nested/large.md";
        assertThat(tools.writeFile(path, prefix + "replace this suffix")).startsWith("Wrote ");
        assertThat(tools.writeFile(path, prefix + "replace this suffix")).startsWith("No change:");
        assertThat(tools.editFile(path, "replace this suffix", "replace this suffix")).startsWith("No change:");
        assertThat(tools.authoringProgress().mutations()).isEqualTo(1);
        assertThat(tools.editFile(path, "replace this suffix", "updated suffix")).startsWith("Replaced 1");
        assertThat(tools.authoringProgress().mutations()).isEqualTo(2);
        try (var archive = sandbox.copyOut(session, "/workspace/" + path)) {
            assertThat(WorkspaceArchive.readTar(archive, "")).containsExactlyEntriesOf(Map.of("large.md", prefix + "updated suffix"));
        }
    }

    @Test
    void theCompilerContextGivenToReviewersExecutesWithTheRealAresHarness() throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, probeSnapshot(), true);
        String context = ContractWitnessProbe.compilationContext();
        String source = "package de.tum.cit.aet.reference;\n" + context.substring(0, context.lastIndexOf('}')) + """
                    @Test
                    @StrictTimeout(1)
                    void checksTheAdvertisedApi() {
                        assertNotNull(getClazz("de.tum.cit.aet.reference.ScoreCalculator"));
                        assertEquals(1, ScoreCalculator.countPassing(new int[] {150}));
                    }
                }
                """;
        String path = "test/de/tum/cit/aet/reference/" + ContractWitnessProbe.PROBE_CLASS_NAME + ".java";
        writeWorkspaceFiles(session, ContractWitnessProbe.workspaceOverlay(seed.testsSeedSnapshot(), path, source));
        installVerifyScript(session, exercise);

        BuildSummary result = build(session, "solution");

        assertThat(result.exitCode()).as(result.buildDiagnostic()).isZero();
        assertThat(result.testNames()).contains("checksTheAdvertisedApi");
    }

    @Test
    void contractWitnessRunsUnderAresAndRestoresTheCandidatePolicy() throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, probeSnapshot(), true);

        var outcomes = new DifferentialVerifier(commands, _ -> true).evaluateContractWitnesses(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY,
                List.of(HIGH_SCORE_WITNESS), candidateRestorer(session, seed));

        assertThat(outcomes).singleElement().satisfies(outcome -> {
            assertThat(outcome.disposition()).as(outcome.diagnostic()).isEqualTo(ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED);
        });
        assertCandidateRestored(session, seed);
    }

    @Test
    void retainedWitnessStillRunsAfterTheRepairedSolutionAdoptsItsExactMethod() throws IOException {
        var original = probeSnapshot();
        Map<String, String> tests = new LinkedHashMap<>();
        original.files().stream().filter(file -> file.path().startsWith("tests/"))
                .forEach(file -> tests.put(file.path().substring("tests/".length()), new String(file.content(), StandardCharsets.UTF_8)));
        String host = tests.get("test/de/tum/cit/aet/reference/ScoreCalculatorTest.java");
        String adopted = ContractWitnessProbe.buildProbeSource(host, List.of(HIGH_SCORE_WITNESS)).replace(ContractWitnessProbe.PROBE_CLASS_NAME, "AdoptedWitnessTest");
        tests.put("test/de/tum/cit/aet/reference/AdoptedWitnessTest.java", adopted);
        String policy = AresSecurityPolicy.registerTestClasses(tests);
        List<WorkspaceFile> files = new ArrayList<>(original.files().stream().filter(file -> !file.path().equals("tests/SecurityPolicy.yaml")).toList());
        files.add(new WorkspaceFile("tests/SecurityPolicy.yaml", policy.getBytes(StandardCharsets.UTF_8), false));
        files.add(new WorkspaceFile("tests/test/de/tum/cit/aet/reference/AdoptedWitnessTest.java", adopted.getBytes(StandardCharsets.UTF_8), false));
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, new WorkspaceSnapshot(files), true);

        var outcomes = new DifferentialVerifier(commands, _ -> true).evaluateContractWitnesses(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY,
                List.of(HIGH_SCORE_WITNESS), candidateRestorer(session, seed));

        assertThat(outcomes).singleElement().satisfies(outcome -> {
            assertThat(outcome.witness()).isEqualTo(HIGH_SCORE_WITNESS);
            assertThat(outcome.disposition()).as(outcome.diagnostic()).isEqualTo(ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED);
        });
        assertCandidateRestored(session, seed);
        installVerifyScript(session, exercise);
        BuildSummary graded = build(session, "solution");
        assertThat(graded.exitCode()).as(graded.buildDiagnostic()).isZero();
        assertThat(graded.testNames()).contains(HIGH_SCORE_WITNESS.testName()).noneMatch(name -> name.contains("HyperionProbe"));
    }

    @Test
    void semanticMutantCounterexampleRunsUnderAresAndRestoresTheCandidatePolicy() throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, probeSnapshot(), true);
        String path = "src/de/tum/cit/aet/reference/ScoreCalculator.java";
        String original = seed.repositoryTextFiles().get(RepositoryRole.SOLUTION).get(path);
        var mutant = new SemanticMutant("R1", path, original, original.replace("score >= 50", "score >= 50 && score <= 100"), HIGH_SCORE_WITNESS);

        var outcomes = new DifferentialVerifier(commands, _ -> true).evaluateSemanticMutants(sandbox, session, exercise, seed.testsSeedSnapshot(),
                seed.repositoryTextFiles().get(RepositoryRole.SOLUTION), SeededStructuralTests.EMPTY, List.of(mutant), candidateRestorer(session, seed));

        assertThat(outcomes).singleElement().satisfies(outcome -> {
            assertThat(outcome.disposition()).as(outcome.diagnostic()).isEqualTo(SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE);
        });
        assertCandidateRestored(session, seed);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void probeBuildFailureRestoresTheExactPolicyAndRemovesTemporarySources(boolean semanticMutant) throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        Runnable restore = candidateRestorer(session, seed);
        if (semanticMutant) {
            var host = ContractWitnessProbe.host(seed.testsSeedSnapshot()).orElseThrow();
            String path = ContractWitnessProbe.probePath(host.getKey(), seed.testsSeedSnapshot().keySet());
            var overlay = ContractWitnessProbe.workspaceOverlay(seed.testsSeedSnapshot(), path,
                    ContractWitnessProbe.buildProbeSource(host.getValue(), List.of(HIGH_SCORE_WITNESS)));
            assertThatThrownBy(() -> SemanticMutantWorkspaceProbe.run(sandbox, session, null, overlay, restore, () -> {
                throw new IllegalStateException("injected build failure");
            })).isInstanceOf(IllegalStateException.class).hasMessage("injected build failure");
        }
        else {
            assertThatThrownBy(
                    () -> ContractWitnessEvaluator.evaluate(sandbox, session, exercise.id(), seed.testsSeedSnapshot(), List.of(HIGH_SCORE_WITNESS), restore, false, _ -> {
                        throw new IllegalStateException("injected build failure");
                    }, _ -> {
                        throw new AssertionError("starter build must not run after a failed reference build");
                    })).isInstanceOf(DifferentialVerifier.VerificationInfrastructureException.class);
        }
        assertCandidateRestored(session, seed);
    }

    private Runnable candidateRestorer(String session, GenerationWorkspace.WorkspaceSeed seed) {
        return () -> workspace.materializeRepositoryFiles(sandbox, session, exercise, Mode.ADAPT, seed.repositoryTextFiles(), seed.repositoryMetadata(),
                seed.repositoryBinaryFiles(), exercise.problemStatement(), null, null);
    }

    private void assertCandidateRestored(String session, GenerationWorkspace.WorkspaceSeed seed) {
        JavaSourceSnapshot restored = JavaSourceSnapshot.capture(sandbox, session);
        assertThat(restored.testsFiles()).containsExactlyInAnyOrderEntriesOf(seed.testsSeedSnapshot());
        assertThat(restored.solutionFiles()).containsExactlyInAnyOrderEntriesOf(seed.repositoryTextFiles().get(RepositoryRole.SOLUTION));
        assertThat(restored.templateFiles()).containsExactlyInAnyOrderEntriesOf(seed.repositoryTextFiles().get(RepositoryRole.TEMPLATE));
        assertThat(restored.testsFiles().keySet()).noneMatch(path -> path.contains(ContractWitnessProbe.PROBE_CLASS_NAME));
    }

    @Test
    void specificationDerivedEnumGraderAcceptsImplicitGenericSuperclassButRejectsErasedMember() throws IOException {
        String session = sandbox.createSession();
        var workspaceSeed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        installVerifyScript(session, exercise);
        ApprovedSpecRegistry specifications = new ApprovedSpecRegistry();
        specifications.approve(session, """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | RoastProfile | Declare the profile and its labels | student-creates |
                ## Public API
                ```java
                public enum RoastProfile { LIGHT; public java.util.List<String> labels(); }
                ```
                """);
        // As the orchestrator does: the seeded policy is the baseline the server writes its test-class list into.
        StructuralOracleSeeder seeder = new StructuralOracleSeeder(workspace, specifications);
        seeder.captureBaseline(session, workspaceSeed.testsSeedSnapshot());
        SeededStructuralTests seeded = seeder.seedIfStructuralDiff(sandbox, session, exercise);
        assertThat(seeded.testNames()).contains("testClass[GenericApi:RoastProfile]");
        String path = "solution/src/de/tum/cit/aet/reference/RoastProfile.java";
        writeWorkspaceFiles(session, Map.of(path, """
                package de.tum.cit.aet.reference;
                public enum RoastProfile {
                    LIGHT;
                    public java.util.List<String> labels() { return java.util.List.of("light"); }
                }
                """));
        var correct = build(session, "solution");
        assertThat(correct.exitCode()).as(correct.buildDiagnostic()).isZero();
        assertThat(correct.testNames()).contains("testClass[GenericApi:RoastProfile]");

        writeWorkspaceFiles(session, Map.of(path, """
                package de.tum.cit.aet.reference;
                public enum RoastProfile {
                    LIGHT;
                    public java.util.List labels() { return java.util.List.of("light"); }
                }
                """));
        var erased = build(session, "solution");
        assertThat(erased.exitCode()).isNotZero();
        assertThat(erased.testFailedNames()).contains("testClass[GenericApi:RoastProfile]");
        assertThat(erased.testFailedNames()).doesNotContain("testMethods[RoastProfile]");
    }

    /** Student-owned JUnit classes compile in the assignment source set, and Ares enforces their approved annotations. */
    @Test
    void specificationDerivedMethodGraderAcceptsTheApprovedAnnotationsAndRejectsTheirAbsence() throws IOException {
        String session = sandbox.createSession();
        var workspaceSeed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        installVerifyScript(session, exercise);
        ApprovedSpecRegistry specifications = new ApprovedSpecRegistry();
        specifications.approve(session, """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | ScoreChecks | Checks students write | student-creates |
                ## Public API
                ```java
                public class ScoreChecks {
                    @java.lang.annotation.Native public static final int LIMIT = 3;
                    @org.junit.jupiter.api.Test public void checkNullInput();
                    @Override public String toString();
                }
                ```
                """);
        StructuralOracleSeeder seeder = new StructuralOracleSeeder(workspace, specifications);
        seeder.captureBaseline(session, workspaceSeed.testsSeedSnapshot());
        SeededStructuralTests seeded = seeder.seedIfStructuralDiff(sandbox, session, exercise);
        assertThat(seeded.testNames()).contains("testMethods[ScoreChecks]", "testAttributes[ScoreChecks]");
        String path = "solution/src/de/tum/cit/aet/reference/ScoreChecks.java";
        // @Native has source retention, so reflection never sees it and the oracle must not expect it.
        String annotated = """
                package de.tum.cit.aet.reference;
                public class ScoreChecks {
                    @java.lang.annotation.Native public static final int LIMIT = 3;
                    @org.junit.jupiter.api.Test public void checkNullInput() { org.junit.jupiter.api.Assertions.assertTrue(true); }
                    @Override public String toString() { return "checks"; }
                }
                """;
        writeWorkspaceFiles(session, Map.of(path, annotated));
        seeder.seedIfStructuralDiff(sandbox, session, exercise);
        var correct = build(session, "solution");
        assertThat(correct.exitCode()).as(correct.buildDiagnostic()).isZero();
        assertThat(correct.testNames()).contains("testMethods[ScoreChecks]", "testAttributes[ScoreChecks]");

        writeWorkspaceFiles(session, Map.of(path, annotated.replace("@org.junit.jupiter.api.Test ", "")));
        var unannotated = build(session, "solution");
        assertThat(unannotated.exitCode()).isNotZero();
        assertThat(unannotated.testFailedNames()).contains("testMethods[ScoreChecks]");
    }

    // Both build tools must report the seeded dynamic check by its display name; surefire names flat dynamic tests genericApi()[n].
    @ParameterizedTest
    @EnumSource(value = GenerationBuildTool.class, names = { "GRADLE", "MAVEN" })
    void specificationDerivedGenericGraderRejectsErasedApiAndAcceptsRenamedTypeParameter(GenerationBuildTool buildTool) throws IOException {
        boolean maven = buildTool == GenerationBuildTool.MAVEN;
        var input = maven ? new GenerationInput(1, "de.tum.cit.aet.reference", "Count passing scores.", false, Set.of(), Set.of(), buildTool) : exercise;
        String session = sandbox.createSession();
        var workspaceSeed = workspace.seedWorkspace(sandbox, session, input, Mode.ADAPT, maven ? mavenSnapshot("java/test/maven/projectTemplate/pom.xml") : snapshot(), true);
        installVerifyScript(session, input);
        ApprovedSpecRegistry specifications = new ApprovedSpecRegistry();
        specifications.approve(session, """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | Box | Own generic type | student-creates |
                ## Public API
                ```java
                public class Box<T> {
                    public Box(T value) { ... }
                    public T get();
                    public java.util.List<T> values();
                }
                ```
                """);
        StructuralOracleSeeder seeder = new StructuralOracleSeeder(workspace, specifications);
        seeder.captureBaseline(session, workspaceSeed.testsSeedSnapshot());
        SeededStructuralTests seeded = seeder.seedIfStructuralDiff(sandbox, session, input);
        assertThat(seeded.testNames()).contains("testClass[GenericApi:Box]");
        String path = "solution/src/de/tum/cit/aet/reference/Box.java";
        writeWorkspaceFiles(session, Map.of(path, """
                package de.tum.cit.aet.reference;
                public class Box<E> {
                    private final E value;
                    public Box(E value) { this.value = value; }
                    public E get() { return value; }
                    public java.util.List<E> values() { return java.util.List.of(value); }
                }
                """));
        var correct = build(session, "solution");
        assertThat(correct.exitCode()).as(correct.buildDiagnostic()).isZero();
        assertThat(correct.testNames()).contains("testClass[GenericApi:Box]");

        writeWorkspaceFiles(session, Map.of(path, """
                package de.tum.cit.aet.reference;
                public class Box<T> {
                    private final Object value;
                    public Box(Object value) { this.value = value; }
                    public Object get() { return value; }
                    public java.util.List<Object> values() { return java.util.List.of(value); }
                }
                """));
        var erased = build(session, "solution");
        assertThat(erased.exitCode()).isNotZero();
        assertThat(erased.testFailedNames()).contains("testClass[GenericApi:Box]");
        assertThat(erased.testFailedNames()).doesNotContain("testMethods[Box]", "testConstructors[Box]");

        writeWorkspaceFiles(session, Map.of(path, """
                package de.tum.cit.aet.reference;
                public class Box<Object> {
                    private final java.lang.Object value;
                    public Box(java.lang.Object value) { this.value = value; }
                    public java.lang.Object get() { return value; }
                    public java.util.List<java.lang.Object> values() { return java.util.List.of(value); }
                }
                """));
        var shadowed = build(session, "solution");
        assertThat(shadowed.exitCode()).isNotZero();
        assertThat(shadowed.testFailedNames()).contains("testClass[GenericApi:Box]");
        assertThat(shadowed.testFailedNames()).doesNotContain("testMethods[Box]", "testConstructors[Box]");
    }

    @Test
    void installedReflectionApiPreservesResultsAndStudentExceptions() throws IOException {
        String session = sandbox.createSession();
        workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        installVerifyScript(session, exercise);
        String source = """
                package de.tum.cit.aet.reference;
                import static org.junit.jupiter.api.Assertions.*;
                import static de.tum.cit.ase.ares.api.util.ReflectionTestUtils.*;
                import org.junit.jupiter.api.*;
                import de.tum.cit.ase.ares.api.jupiter.Public;
                import de.tum.cit.ase.ares.api.Policy;
                import de.tum.cit.ase.ares.api.StrictTimeout;
                @Public
                @Policy(value = "SecurityPolicy.yaml")
                @DisplayNameGeneration(DisplayNameGenerator.Simple.class)
                class ScoreCalculatorTest {
                    @Test
                    @StrictTimeout(1)
                    void reflectionUsesDeclaredTypesAndPreservesExceptions() {
                        Class<?> owner = getClazz("de.tum.cit.aet.reference.ScoreCalculator");
                        var method = getMethod(owner, "countPassing", int[].class);
                        assertEquals(2, (int) invokeMethod(null, method, (Object) new int[] { 10, 60, 100 }));
                        assertThrows(NullPointerException.class, () -> invokeMethodRethrowing(null, method, (Object) null));
                    }
                }
                """;
        String path = "tests/test/de/tum/cit/aet/reference/ScoreCalculatorTest.java";
        writeWorkspaceFiles(session, Map.of(path, source.replace("ares.api.util", "ares.util")));
        var wrongImport = build(session, "solution");
        assertThat(wrongImport.exitCode()).isNotZero();
        assertThat(wrongImport.buildDiagnostic()).contains("ares.util does not exist");
        writeWorkspaceFiles(session, Map.of(path, source));
        var correct = build(session, "solution");
        assertThat(correct.exitCode()).as(correct.buildDiagnostic()).isZero();
        assertThat(correct.testNames()).contains("reflectionUsesDeclaredTypesAndPreservesExceptions");
        writeWorkspaceFiles(session, Map.of(path, source.replace("invokeMethodRethrowing", "invokeMethod")));
        var wrappedException = build(session, "solution");
        assertThat(wrappedException.exitCode()).isNotZero();
        assertThat(wrappedException.testFailedNames()).contains("reflectionUsesDeclaredTypesAndPreservesExceptions");
    }

    @Test
    void instructorFixturesResetSharedStatePerTestWithoutChangingTheExerciseApi() throws IOException {
        String session = sandbox.createSession();
        workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        installVerifyScript(session, exercise);
        String calculator = new String(read("hyperion/readiness/java/solution/src/de/tum/cit/aet/reference/ScoreCalculator.java"), StandardCharsets.UTF_8);
        calculator = calculator.substring(0, calculator.lastIndexOf('}')) + "private static int nextId; public static int nextId() { return nextId++; }\n}";
        String source = """
                package de.tum.cit.aet.reference;
                import static org.junit.jupiter.api.Assertions.*;
                import org.junit.jupiter.api.*;
                import de.tum.cit.ase.ares.api.jupiter.Public;
                import de.tum.cit.ase.ares.api.Policy;
                import de.tum.cit.ase.ares.api.StrictTimeout;
                @Public
                @Policy(value = "SecurityPolicy.yaml")
                @DisplayNameGeneration(DisplayNameGenerator.Simple.class)
                @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
                class ScoreCalculatorTest {
                    @BeforeAll
                    static void resetState() throws Exception {
                        var counter = ScoreCalculator.class.getDeclaredField("nextId");
                        counter.setAccessible(true);
                        counter.setInt(null, 0);
                    }
                    @Test @Order(1) @StrictTimeout(1)
                    void firstScenario() { assertEquals(0, ScoreCalculator.nextId()); assertEquals(1, ScoreCalculator.nextId()); }
                    @Test @Order(2) @StrictTimeout(1)
                    void secondScenario() { assertEquals(0, ScoreCalculator.nextId()); assertEquals(1, ScoreCalculator.nextId()); }
                }
                """;
        String path = "tests/test/de/tum/cit/aet/reference/ScoreCalculatorTest.java";
        writeWorkspaceFiles(session, Map.of("solution/src/de/tum/cit/aet/reference/ScoreCalculator.java", calculator, path, source));
        var sharedFixture = build(session, "solution");
        assertThat(sharedFixture.testFailedNames()).as(sharedFixture.buildDiagnostic()).containsExactly("secondScenario");
        writeWorkspaceFiles(session, Map.of(path, source.replace("@BeforeAll", "@BeforeEach").replace("static void resetState", "void resetState")));
        var isolatedFixture = build(session, "solution");
        assertThat(isolatedFixture.exitCode()).as(isolatedFixture.buildDiagnostic()).isZero();
        assertThat(isolatedFixture.testNames()).contains("firstScenario", "secondScenario");
        assertThat(isolatedFixture.failures()).isZero();
    }

    @Test
    void oneGradleDaemonSurvivesFixtureCompilationAndFreshBuildsWithChangedSources() throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        workspace.stageBuildReadinessFixture(sandbox, session, exercise);
        assertThat(new DifferentialVerifier(commands, _ -> true).checkBuildEnvironment(sandbox, session, exercise)).isEmpty();
        try (var tar = sandbox.copyOut(session, SandboxBuildCommands.reportsDirectoryFor("solution"))) {
            assertThat(CollectedReports.read(tar, "solution")).isEmpty();
        }
        String daemon = gradleDaemonPid(session);
        installVerifyScript(session, exercise);
        var passing = build(session, "solution");
        assertThat(passing.exitCode()).as(passing.buildDiagnostic()).isZero();
        assertThat(passing.tests()).isEqualTo(4);

        writeWorkspaceFiles(session, Map.of("solution/src/Removed.java", "class Removed { invalid }"));
        var broken = build(session, "solution");
        assertThat(broken.exitCode()).isNotZero();
        assertThat(broken.tests()).isZero();

        candidateRestorer(session, seed).run();
        var restored = build(session, "solution");
        assertThat(restored.exitCode()).as(restored.buildDiagnostic()).isZero();
        assertThat(restored.testNames()).containsExactlyInAnyOrderElementsOf(passing.testNames());
        assertThat(gradleDaemonPid(session)).isEqualTo(daemon);
    }

    @Test
    void editAndRecheckInWarmJavaProcessesBeforeIndependentGrading() throws IOException {
        String session = sandbox.createSession();
        // Load the complete authored draft, including the source files removed from an empty generation seed.
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        var verifier = new DifferentialVerifier(commands, _ -> true);
        workspace.stageBuildReadinessFixture(sandbox, session, exercise);
        assertThat(verifier.checkBuildEnvironment(sandbox, session, exercise)).isEmpty();
        String testPath = "de/tum/cit/aet/reference/ScoreCalculatorTest.java";
        String test = new String(read("hyperion/readiness/java/tests/behavior/" + testPath), StandardCharsets.UTF_8);
        String withResource = test.replace("void testRepresentativeScores() {", """
                void testRepresentativeScores() {
                        org.junit.jupiter.api.Assertions.assertNotNull(ScoreCalculatorTest.class.getResource("/example/cases.txt"));
                        Class<?> loaded = de.tum.cit.ase.ares.api.util.ReflectionTestUtils.getClazz(ScoreCalculator.class.getName());
                        org.junit.jupiter.api.Assertions.assertSame(ScoreCalculator.class, loaded);
                        var method = de.tum.cit.ase.ares.api.util.ReflectionTestUtils.getMethod(loaded, "countPassing", int[].class);
                        var count = de.tum.cit.ase.ares.api.util.ReflectionTestUtils.invokeMethod(null, method, new int[] { 70, 5, 65 });
                        org.junit.jupiter.api.Assertions.assertEquals(2, count);
                """);
        writeWorkspaceFiles(session, Map.of("tests/test/" + testPath, withResource, "tests/test/example/cases.txt", "73,18,91,50,42"));
        verifier.prepareFeedback(sandbox, session, exercise, seed.testsSeedSnapshot());
        var first = verifier.selfCheckTestsStage(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY);
        assertThat(first.solutionPassed()).as(first.toObservation()).isTrue();
        assertThat(first.exactTestNames()).containsExactlyInAnyOrder("testPublicApi", "testRepresentativeScores", "testBoundaryScores", "testEmptyInput");
        assertThat(first.templateTests()).isEqualTo(4);
        assertThat(first.templateWronglyPassing()).containsExactly("testPublicApi");
        assertThat(first.templateFailureEvidence()).extracting(AgentVerifyReport.TestFailureEvidence::testName).containsExactlyInAnyOrder("testRepresentativeScores",
                "testBoundaryScores", "testEmptyInput");
        var processes = feedbackProcesses(session);
        String solution = "src/de/tum/cit/aet/reference/ScoreCalculator.java";
        String correct = seed.repositoryTextFiles().get(RepositoryRole.SOLUTION).get(solution);
        String helper = "solution/src/de/tum/cit/aet/reference/Threshold.java";
        writeWorkspaceFiles(session, Map.of("solution/" + solution, correct.replace(">= 50", "> Threshold.VALUE"), helper,
                "package de.tum.cit.aet.reference; class Threshold { static final int VALUE = 50; }"));
        var wrong = verifier.selfCheckTestsStage(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY);
        assertThat(wrong.solutionFailedNames()).as(wrong.toObservation()).contains("testBoundaryScores");

        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "rm", "/workspace/" + helper).isSuccess()).isTrue();
        var broken = verifier.selfCheckTestsStage(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY);
        assertThat(broken.solutionTests()).isZero();
        assertThat(broken.solutionBuildDiagnostic()).contains("Threshold");
        writeWorkspaceFiles(session, Map.of("solution/" + solution, correct));
        var restored = verifier.selfCheckTestsStage(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY);
        assertThat(restored.solutionPassed()).as(restored.toObservation()).isTrue();
        assertThat(feedbackProcesses(session)).isEqualTo(processes);
        assertThat(verifier.finishFeedback()).isTrue();
        assertThat(verifier.finishFeedback()).isFalse();
        sandbox.resetSession(session);
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "test", "!", "-e", "/tmp/hyperion-feedback").isSuccess()).isTrue();
        candidateRestorer(session, seed).run();
        installVerifyScript(session, exercise);
        BuildSummary grading = build(session, "solution", "behavior-isolated");
        assertThat(grading.tests()).as(grading.buildDiagnostic()).isEqualTo(4);
        assertThat(grading.testNames()).containsExactlyInAnyOrderElementsOf(first.exactTestNames());
        assertThat(grading.failures()).isZero();
    }

    @Test
    void warmStructuralChecksUseOnlySeededTestsAndRecognizeNestedTypes() throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        var verifier = new DifferentialVerifier(commands, _ -> true);
        workspace.stageBuildReadinessFixture(sandbox, session, exercise);
        assertThat(verifier.checkBuildEnvironment(sandbox, session, exercise)).isEmpty();
        verifier.prepareFeedback(sandbox, session, exercise, seed.testsSeedSnapshot());
        var specifications = new ApprovedSpecRegistry();
        specifications.approve(session, """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | Stations | Group station readings | student-creates |
                | Reading | Supplied nested measurement | supplied |
                | Forecast | List the station measurements | student-creates |
                ## Public API
                ```java
                public class Stations {
                    public record Reading(int value) {}
                    public static java.util.List<String> warmest(java.util.List<Stations.Reading> readings);
                }
                public class Forecast {
                    public java.util.List<Stations.Reading> readings();
                }
                ```
                """);
        var seeder = new StructuralOracleSeeder(workspace, specifications);
        seeder.captureBaseline(session, seed.testsSeedSnapshot());
        var structural = seeder.seedIfStructuralDiff(sandbox, session, exercise);
        assertThat(structural.testNames()).contains("testClass[GenericApi:Stations]", "testClass[GenericApi:Forecast]");
        String path = "solution/src/de/tum/cit/aet/reference/Stations.java";
        String correct = """
                package de.tum.cit.aet.reference;
                public class Stations {
                    public record Reading(int value) {}
                    public static java.util.List<String> warmest(java.util.List<Reading> readings) { return java.util.List.of(); }
                }
                """;
        String otherPath = "solution/src/de/tum/cit/aet/reference/Forecast.java";
        String other = """
                package de.tum.cit.aet.reference;
                public class Forecast {
                    public java.util.List<Stations.Reading> readings() { return java.util.List.of(); }
                }
                """;
        writeWorkspaceFiles(session, Map.of(path, correct, otherPath, other));
        var first = verifier.selfCheckTestsStage(sandbox, session, exercise, seed.testsSeedSnapshot(), structural);
        assertThat(first.solutionPassed()).as(first.toObservation()).isTrue();
        assertThat(first.exactTestNames()).containsAll(structural.testNames()).contains("testBoundaryScores");
        var processes = feedbackProcesses(session);
        writeWorkspaceFiles(session, Map.of(path, correct.replace("List<Reading>", "List<Integer>"), otherPath, other.replace("Stations.Reading", "Integer")));
        var wrong = verifier.selfCheckTestsStage(sandbox, session, exercise, seed.testsSeedSnapshot(), structural);
        assertThat(wrong.solutionFailedNames()).as(wrong.toObservation()).contains("testClass[GenericApi:Stations]", "testClass[GenericApi:Forecast]");
        assertThat(feedbackProcesses(session)).isEqualTo(processes);
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "test", "-s", "/tmp/hyperion-feedback/solution/lane/test/de/tum/cit/aet/reference/test.json").isSuccess()).isTrue();
    }

    @Test
    void reviewUsesWarmProcessesForMutantsAndWitnessesAndRestoresTheDraft() throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        var verifier = new DifferentialVerifier(commands, _ -> true);
        var restore = candidateRestorer(session, seed);
        installVerifyScript(session, exercise);
        assertThat(build(session, "solution", "behavior-isolated").failures()).isZero();
        restore.run();
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "rm", "/opt/aiworker/verify.sh").isSuccess()).isTrue();
        verifier.prepareFeedback(sandbox, session, exercise, seed.testsSeedSnapshot());
        var witness = new ContractWitness("R1", "high", "@Test void high() { assertEquals(1, ScoreCalculator.countPassing(new int[]{150})); }", "rejects high scores");
        String path = "src/de/tum/cit/aet/reference/ScoreCalculator.java";
        var solution = seed.repositoryTextFiles().get(RepositoryRole.SOLUTION);
        String original = solution.get(path);
        var mutant = new SemanticMutant("R1", path, original, original.replace("score >= 50", "score >= 50 && score <= 100"), witness);
        var mutants = verifier.evaluateSemanticMutants(sandbox, session, exercise, seed.testsSeedSnapshot(), solution, SeededStructuralTests.EMPTY, List.of(mutant), restore);
        assertThat(mutants).singleElement()
                .satisfies(outcome -> assertThat(outcome.disposition()).as(outcome.diagnostic()).isEqualTo(SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE));
        var processes = feedbackProcesses(session);
        assertCandidateRestored(session, seed);

        var witnesses = verifier.evaluateContractWitnesses(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY, List.of(witness), restore);
        assertThat(witnesses).singleElement()
                .satisfies(outcome -> assertThat(outcome.disposition()).as(outcome.diagnostic()).isEqualTo(ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED));
        var invalid = new ContractWitness("R1", "broken", "@Test void broken() { missingMethod(); }", "malformed");
        var wrong = new ContractWitness("R1", "wrong", "@Test void wrong() { assertEquals(2, ScoreCalculator.countPassing(new int[]{50})); }", "incorrect expectation");
        var malformed = new SemanticMutant("R1", path, original, mutant.mutantSource(), invalid);
        var mistaken = new SemanticMutant("R1", path, original, mutant.mutantSource(), wrong);
        var mixed = verifier.evaluateSemanticMutants(sandbox, session, exercise, seed.testsSeedSnapshot(), solution, SeededStructuralTests.EMPTY,
                List.of(malformed, mutant, mistaken), restore);
        assertThat(mixed).as(mixed.toString()).extracting(SemanticMutantOutcome::disposition).containsExactly(SemanticMutantOutcome.Disposition.INCONCLUSIVE,
                SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE, SemanticMutantOutcome.Disposition.REFERENCE_TEST_FAILED);
        assertCandidateRestored(session, seed);

        var lower = new ContractWitness("R1", "lower", "@Test void lower() { assertEquals(0, ScoreCalculator.countPassing(new int[]{49})); }", "passes below fifty");
        var example = new ContractWitness("R1", "worked", "@Test void worked() { assertEquals(1, ScoreCalculator.countPassing(new int[]{50})); }", "missed boundary",
                "One score passes.");
        var replay = verifier.evaluateContractWitnesses(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY, List.of(example, witness), restore);
        assertThat(replay).extracting(ContractWitnessOutcome::disposition).containsExactlyInAnyOrder(ContractWitnessOutcome.Disposition.EXAMPLE_PASSED,
                ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED);
        var batch = verifier.evaluateContractWitnesses(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY, List.of(invalid, witness, wrong, lower),
                restore);
        assertThat(batch).as(batch.toString()).extracting(ContractWitnessOutcome::disposition).containsExactlyInAnyOrder(ContractWitnessOutcome.Disposition.INCONCLUSIVE,
                ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED,
                ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED);
        assertThat(batch).filteredOn(outcome -> outcome.witness().equals(invalid)).singleElement().satisfies(outcome -> assertThat(outcome.diagnostic()).contains("missingMethod"));
        assertCandidateRestored(session, seed);
        assertThat(feedbackProcesses(session)).isEqualTo(processes);
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "test", "!", "-e", "/opt/aiworker/verify.sh").isSuccess()).isTrue();
    }

    @Test
    void stoppedFeedbackCheckIsInconclusiveAndTheNextProposalStillRuns() throws IOException {
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, snapshot(), true);
        var verifier = new DifferentialVerifier(commands, _ -> true);
        var restore = candidateRestorer(session, seed);
        installVerifyScript(session, exercise);
        assertThat(build(session, "solution", "behavior-isolated").failures()).isZero();
        restore.run();
        verifier.prepareFeedback(sandbox, session, exercise, seed.testsSeedSnapshot());
        var stopped = new ContractWitness("R1", "blocked", "@Test void blocked() { while (true) { } }", "execution does not finish");
        var first = verifier.evaluateContractWitnesses(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY, List.of(stopped), restore);
        assertThat(first).extracting(ContractWitnessOutcome::disposition).containsExactly(ContractWitnessOutcome.Disposition.INCONCLUSIVE);
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "ps -eo args | grep '[J]avaFeedback[.]java solution'").stdout()).isBlank();
        var valid = new ContractWitness("R1", "high", "@Test void high() { assertEquals(1, ScoreCalculator.countPassing(new int[]{150})); }", "rejects high scores");
        var next = verifier.evaluateContractWitnesses(sandbox, session, exercise, seed.testsSeedSnapshot(), SeededStructuralTests.EMPTY, List.of(valid), restore);
        assertThat(next).extracting(ContractWitnessOutcome::disposition).containsExactly(ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED);
        assertCandidateRestored(session, seed);
    }

    private String feedbackProcesses(String session) {
        var result = sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "ps -eo pid,args | awk '/[j]ava .*JavaFeedback[.]java/ {print $1}'");
        assertThat(result.stdout().lines().toList()).as(result.combinedOutput()).hasSize(2);
        return result.stdout();
    }

    private String gradleDaemonPid(String session) {
        var result = sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "ps -eo pid,args | awk '/[o]rg.gradle.launcher.daemon.bootstrap.GradleDaemon/ {print $1}'");
        assertThat(result.isSuccess()).as(result.combinedOutput()).isTrue();
        assertThat(result.stdout().strip()).matches("[0-9]+");
        return result.stdout().strip();
    }

    /** A mirror ahead of the Plugin Portal and Maven Central must not block the readiness probe before authoring. */
    @ParameterizedTest
    @ValueSource(strings = { "artemisMavenCentralMirror", "anyOtherRepository" })
    void readinessUsesCachedDependenciesWithAMavenCentralMirror(String mirrorName) throws IOException {
        String session = sandbox.createSession();
        workspace.seedWorkspace(sandbox, session, exercise, Mode.GENERATE, snapshot(mirrorName), false);
        workspace.stageBuildReadinessFixture(sandbox, session, exercise);

        assertThat(new DifferentialVerifier(commands, _ -> true).checkBuildEnvironment(sandbox, session, exercise)).isEmpty();
    }

    /**
     * Learner-test probes executed once under the real Ares harness. The grader only counts the learner test's calls: removing the body is detected, suppressing its assertion is
     * not, and the survivor stays an open obligation once the starter already contains the learner work and it can no longer be re-executed.
     */
    @Test
    void learnerTestProbesRunUnderTheRealHarness() throws IOException {
        var verifier = new DifferentialVerifier(commands, _ -> true);
        String learner = """
                package de.tum.cit.aet.reference;
                public class LearnerCheck {
                    @org.junit.jupiter.api.BeforeEach
                    public void setUp() { /* supplied empty setup */ }

                    @org.junit.jupiter.api.Test
                    public void verifiesSum() {
                        Toolbox.observations++;
                        org.junit.jupiter.api.Assertions.assertEquals(5, Toolbox.sum(2, 3));
                    }
                }
                """;
        String support = """
                package de.tum.cit.aet.reference;
                public class Toolbox {
                    public static int observations;
                    public static int sum(int a, int b) { return a + b; }
                }
                """;
        String instructor = """
                package de.tum.cit.aet.reference;
                import static org.junit.jupiter.api.Assertions.*;
                import org.junit.jupiter.api.Test;
                import de.tum.cit.ase.ares.api.Policy;
                import de.tum.cit.ase.ares.api.StrictTimeout;
                import de.tum.cit.ase.ares.api.jupiter.Public;
                @Public @Policy("SecurityPolicy.yaml")
                @org.junit.jupiter.api.DisplayNameGeneration(org.junit.jupiter.api.DisplayNameGenerator.Simple.class)
                class ScoreCalculatorTest {
                    @Test @StrictTimeout(5) void testLearnerAssertions() {
                        Toolbox.observations = 0;
                        assertDoesNotThrow(() -> new LearnerCheck().verifiesSum());
                        assertEquals(1, Toolbox.observations);
                    }
                }
                """;
        List<WorkspaceFile> files = new ArrayList<>(
                snapshot().files().stream().filter(file -> !file.path().equals("tests/test/de/tum/cit/aet/reference/ScoreCalculatorTest.java")).toList());
        files.add(new WorkspaceFile("tests/test/de/tum/cit/aet/reference/ScoreCalculatorTest.java", instructor.getBytes(StandardCharsets.UTF_8), false));
        String path = "src/de/tum/cit/aet/reference/LearnerCheck.java";
        files.add(new WorkspaceFile("solution/" + path, learner.getBytes(StandardCharsets.UTF_8), false));
        files.add(new WorkspaceFile("template/" + path, learner
                .replace("org.junit.jupiter.api.Assertions.assertEquals(5, Toolbox.sum(2, 3));", "throw new UnsupportedOperationException();").getBytes(StandardCharsets.UTF_8),
                false));
        for (String lane : List.of("template", "solution")) {
            files.add(new WorkspaceFile(lane + "/src/de/tum/cit/aet/reference/Toolbox.java", support.getBytes(StandardCharsets.UTF_8), false));
        }
        files.add(new WorkspaceFile("test-plan.json",
                "{\"tests\":[{\"name\":\"testLearnerAssertions\",\"seam\":\"S1\",\"seamWeightTier\":3,\"visibility\":\"ALWAYS\"}]}".getBytes(StandardCharsets.UTF_8), false));
        String session = sandbox.createSession();
        var seed = workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, new WorkspaceSnapshot(files), true);
        var specifications = new ApprovedSpecRegistry();
        specifications.approve(session, """
                ## Design
                | Type | Role | Template status |
                |---|---|---|
                | LearnerCheck | Tests the learner writes | stubbed |
                ## Public API
                ```java
                public class LearnerCheck {
                    @org.junit.jupiter.api.Test public void verifiesSum();
                }
                ```
                """);
        var seeder = new StructuralOracleSeeder(workspace, specifications);
        seeder.captureBaseline(session, seed.testsSeedSnapshot());
        var structural = seeder.seedIfStructuralDiff(sandbox, session, exercise);
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "test ! -e /workspace/verify.sh").isSuccess())
                .as("source-destructive verification is available only through server-managed tools").isTrue();

        var outcomes = assessmentOutcomes(verifier, session, structural);

        assertThat(learnerProbe(outcomes, SemanticMutant.Evidence.EMPTY_STUDENT_TESTS)).isEqualTo(SemanticMutantOutcome.Disposition.KILLED_BY_GRADED_SUITE);
        assertThat(learnerProbe(outcomes, SemanticMutant.Evidence.NON_FAILING_STUDENT_TESTS)).isEqualTo(SemanticMutantOutcome.Disposition.SURVIVED_GRADED_SUITE);
        assertThat(JavaSourceSnapshot.capture(sandbox, session).solutionFiles()).containsEntry(path, learner);

        var before = JavaSourceSnapshot.capture(sandbox, session);
        sandbox.copyIn(session, "/workspace/template", WorkspaceArchive.buildWorkspaceTarStream(Map.of(path, learner), Map.of()));
        try {
            assertThat(assessmentOutcomes(verifier, session, structural)).anySatisfy(unresolved -> {
                assertThat(unresolved.disposition()).isEqualTo(SemanticMutantOutcome.Disposition.INCONCLUSIVE);
                assertThat(unresolved.diagnostic()).contains("previously confirmed", "Preserve the assigned learner work");
            });
        }
        finally {
            before.restore(sandbox, session);
        }
    }

    private static SemanticMutantOutcome.Disposition learnerProbe(List<SemanticMutantOutcome> outcomes, SemanticMutant.Evidence evidence) {
        var matching = outcomes.stream().filter(outcome -> outcome.mutant().evidence() == evidence && outcome.mutant().ruleId().endsWith("#verifiesSum")).toList();
        assertThat(matching).as("%s probe of verifiesSum in %s", evidence, outcomes).hasSize(1);
        return matching.getFirst().disposition();
    }

    /** The output-only probe compiles and runs the reference main inside the sandbox image, whose tools, paths and limits exist only there. */
    @Test
    void transcriptCaptureRunsTheReferenceMainInsideTheSandbox() throws IOException {
        String sourcePath = "src/de/tum/cit/aet/reference/ScoreCalculator.java";
        String reference = """
                package de.tum.cit.aet.reference;
                public class ScoreCalculator {
                    public static void main(String[] args) {
                        System.out.println("Bücher: " + Math.addExact(1, 1));
                    }
                }
                """;
        List<WorkspaceFile> files = new ArrayList<>();
        snapshot().files().stream().filter(file -> file.path().startsWith("tests/")).forEach(files::add);
        files.add(new WorkspaceFile("solution/" + sourcePath, reference.getBytes(StandardCharsets.UTF_8), false));
        files.add(new WorkspaceFile("template/" + sourcePath, reference.getBytes(StandardCharsets.UTF_8), false));
        String session = sandbox.createSession();
        workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, new WorkspaceSnapshot(files), true);

        var capture = sandbox.exec(session, OutputOnlyMainProbe.CAPTURE_TIMEOUT, "sh", "-c",
                OutputOnlyMainProbe.captureCommand(new OutputOnlyMainProbe.Target(sourcePath, "ScoreCalculator", "de.tum.cit.aet.reference.ScoreCalculator")));

        assertThat(capture.timedOut()).isFalse();
        assertThat(OutputOnlyMainProbe.transcript(capture)).as(OutputOnlyMainProbe.skipReason(capture)).hasValue("Bücher: 2\n");
    }

    private List<SemanticMutantOutcome> assessmentOutcomes(DifferentialVerifier verifier, String session, SeededStructuralTests structural) {
        var sources = JavaSourceSnapshot.capture(sandbox, session);
        String plan = GenerationWorkspace.readRootArtifact(sandbox, session, "test-plan.json");
        List<SemanticMutantOutcome> outcomes = new ArrayList<>();
        try {
            outcomes.addAll(verifier.probeOutputOnlyMains(sandbox, session, exercise, sources.testsFiles(), sources.templateFiles(), sources.solutionFiles(), plan, structural,
                    Set.of(), () -> sources.restore(sandbox, session), _ -> {
                    }));
            outcomes.addAll(verifier.probeStudentTestAssertions(sandbox, session, exercise, sources.templateFiles(), sources.solutionFiles(), plan, structural,
                    () -> sources.restore(sandbox, session), _ -> {
                    }));
        }
        finally {
            sources.restore(sandbox, session);
        }
        return outcomes;
    }

    @Test
    void pristineSolutionPassesAndTemplateFailsWithFreshParsedReports() throws IOException {
        String session = sandbox.createSession();
        var seed = snapshot();
        workspace.seedWorkspace(sandbox, session, exercise, Mode.ADAPT, seed, true);
        installVerifyScript(session, exercise);

        var solution = build(session, "solution");
        assertThat(solution.exitCode()).as(solution.buildDiagnostic()).isZero();
        assertThat(solution.tests()).isEqualTo(4);
        assertThat(solution.failures()).isZero();
        var ordinarySolution = ordinaryBuild(session, seed, "solution");
        assertThat(ordinarySolution.exitCode()).as(ordinarySolution.buildDiagnostic()).isEqualTo(solution.exitCode());
        assertThat(ordinarySolution.testNames()).containsExactlyInAnyOrderElementsOf(solution.testNames());
        assertThat(ordinarySolution.failures()).isEqualTo(solution.failures());
        assertThat(solution.testNames()).containsExactlyInAnyOrder("testPublicApi", "testRepresentativeScores", "testBoundaryScores", "testEmptyInput");

        var template = build(session, "template");
        assertThat(template.tests()).as(template.buildDiagnostic()).isEqualTo(4);
        assertThat(template.exitCode()).isNotZero();
        var ordinaryTemplate = ordinaryBuild(session, seed, "template");
        assertThat(ordinaryTemplate.exitCode()).isEqualTo(template.exitCode());
        assertThat(ordinaryTemplate.testNames()).containsExactlyInAnyOrderElementsOf(template.testNames());
        assertThat(ordinaryTemplate.testFailedNames()).containsExactlyInAnyOrderElementsOf(template.testFailedNames());
        assertThat(template.testFailedNames()).containsExactlyInAnyOrder("testRepresentativeScores", "testBoundaryScores", "testEmptyInput");

        // A second successful lane must not pick up the failing template's reports or its compiled classes.
        var repeated = build(session, "solution");
        assertThat(repeated.exitCode()).as(repeated.buildDiagnostic()).isZero();
        assertThat(repeated.tests()).isEqualTo(4);
        assertThat(repeated.failures()).isZero();

        var isolated = build(session, "solution", "behavior-isolated");
        assertThat(isolated.exitCode()).as(isolated.buildDiagnostic()).isZero();
        assertThat(isolated.testNames()).containsExactlyInAnyOrderElementsOf(solution.testNames());
        assertThat(isolated.failures()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = { "java/test/maven/projectTemplate/pom.xml", "java/maven_maven/test/projectTemplate/pom.xml" })
    void mavenSolutionPassesAndTemplateFailsOfflineWithTheMavenHarness(String pomTemplate) throws IOException {
        var mavenExercise = new GenerationInput(1, "de.tum.cit.aet.reference", "Count passing scores.", false, Set.of(), Set.of(), GenerationBuildTool.MAVEN);
        String session = sandbox.createSession();
        workspace.seedWorkspace(sandbox, session, mavenExercise, Mode.ADAPT, mavenSnapshot(pomTemplate), true);
        installVerifyScript(session, mavenExercise);

        var solution = build(session, "solution");
        assertThat(solution.exitCode()).as(solution.buildDiagnostic()).isZero();
        assertThat(solution.testNames()).containsExactlyInAnyOrder("testPublicApi", "testRepresentativeScores", "testBoundaryScores", "testEmptyInput");
        assertThat(solution.failures()).isZero();

        var template = build(session, "template");
        assertThat(template.tests()).as(template.buildDiagnostic()).isEqualTo(4);
        assertThat(template.exitCode()).isNotZero();
        assertThat(template.testFailedNames()).containsExactlyInAnyOrder("testRepresentativeScores", "testBoundaryScores", "testEmptyInput");

        var isolated = build(session, "solution", "behavior-isolated");
        assertThat(isolated.exitCode()).as(isolated.buildDiagnostic()).isZero();
        assertThat(isolated.testNames()).containsExactlyInAnyOrderElementsOf(solution.testNames());
        assertThat(isolated.failures()).isZero();
    }

    /** The Gradle seed with the rendered Maven test harness in place of the Gradle one, as exercise creation produces it. */
    private WorkspaceSnapshot mavenSnapshot(String pomTemplate) throws IOException {
        List<WorkspaceFile> files = new ArrayList<>();
        for (WorkspaceFile file : snapshot().files()) {
            if (file.path().equals("tests/SecurityPolicy.yaml")) {
                String policy = new String(file.content(), StandardCharsets.UTF_8).replace("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ");
                files.add(new WorkspaceFile(file.path(), policy.getBytes(StandardCharsets.UTF_8), false));
            }
            else if (!file.path().startsWith("tests/") || file.path().startsWith("tests/test/")) {
                files.add(file);
            }
        }
        String pom = new String(read(pomTemplate), StandardCharsets.UTF_8);
        for (String block : List.of("static-code-analysis", "maven-central-mirror")) {
            pom = pom.replaceAll("(?s)<!--%" + block + "-start%-->.*?<!--%" + block + "-stop%-->", "");
        }
        pom = pom.replace("${studentWorkingDirectory}", "/assignment/src").replace("${exerciseNamePomXml}", "hyperion-readiness").replace("${exerciseName}", "hyperion-readiness")
                .replace("${packageName}", "de.tum.cit.aet.reference").replace("${packaging}", "jar");
        files.add(new WorkspaceFile("tests/pom.xml", pom.getBytes(StandardCharsets.UTF_8), false));
        return new WorkspaceSnapshot(files);
    }

    private BuildSummary ordinaryBuild(String session, WorkspaceSnapshot seed, String lane) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        Set<String> executable = new LinkedHashSet<>();
        for (var file : seed.files()) {
            String path;
            if (file.path().startsWith("tests/")) {
                path = file.path().substring("tests/".length());
            }
            else if (file.path().startsWith(lane + "/")) {
                path = "assignment/" + file.path().substring(lane.length() + 1);
            }
            else {
                continue;
            }
            files.put(path, file.content());
            if (file.executable()) {
                executable.add(path);
            }
        }
        assertThat(sandbox.exec(session, Duration.ofSeconds(10), "sh", "-c", "rm -rf /tmp/ordinary-ci; mkdir /tmp/ordinary-ci").isSuccess()).isTrue();
        sandbox.copyIn(session, "/tmp/ordinary-ci", WorkspaceArchive.buildFilesTarStream(Map.of(), files, executable));
        List<String> phases = new ArrayList<>();
        try (var input = resources.getResource(Path.of("templates/phases/java/plain_gradle.yaml")).getInputStream()) {
            for (var phase : YAMLMapper.builder().build().readTree(input)) {
                phases.add(phase.required("script").asString());
            }
        }
        var result = sandbox.exec(session, Duration.ofMinutes(3), "sh", "-c",
                "set -e; if [ ! -d /tmp/hyperion-gradle-home ]; then mkdir /tmp/hyperion-gradle-home; cp -a /root/.gradle/. /tmp/hyperion-gradle-home/; fi; "
                        + "cd /tmp/ordinary-ci && export GRADLE_USER_HOME=/tmp/hyperion-gradle-home GRADLE_OPTS=-Dorg.gradle.daemon=false && " + String.join("\n", phases));
        assertThat(result.timedOut()).as(result.combinedOutput()).isFalse();
        if (lane.equals("solution")) {
            assertThat(result.exitCode()).as(result.combinedOutput()).isZero();
        }
        Map<String, byte[]> reports = new LinkedHashMap<>();
        try (var tar = sandbox.copyOut(session, "/tmp/ordinary-ci/build/test-results/test")) {
            WorkspaceArchive.readTar(tar, "test").forEach((name, content) -> {
                if (name.endsWith(".xml")) {
                    reports.put(reports.size() + "__junit.xml", content.getBytes(StandardCharsets.UTF_8));
                }
            });
        }
        return BuildSummary.fromReports(reports, result.exitCode(), result.combinedOutput());
    }

    private void installVerifyScript(String session, GenerationInput input) {
        sandbox.copyIn(session, SandboxBuildCommands.PRISTINE_VERIFY_DIR,
                WorkspaceArchive.buildWorkspaceTarStream(Map.of(SandboxBuildCommands.VERIFY_SCRIPT_NAME, commands.verifyScriptContent(input)), Map.of()));
    }

    private void writeWorkspaceFiles(String session, Map<String, String> files) {
        sandbox.copyIn(session, "/workspace", WorkspaceArchive.buildWorkspaceTarStream(files, Map.of()));
    }

    private BuildSummary build(String session, String lane) throws IOException {
        return build(session, lane, "");
    }

    private BuildSummary build(String session, String lane, String mode) throws IOException {
        var result = sandbox.exec(session, Duration.ofMinutes(3), "sh", SandboxBuildCommands.PRISTINE_VERIFY_PATH, lane, mode);
        assertThat(result.timedOut()).as(result.combinedOutput()).isFalse();
        try (var tar = sandbox.copyOut(session, SandboxBuildCommands.reportsDirectoryFor(lane))) {
            return BuildSummary.fromReports(CollectedReports.read(tar, lane), result.exitCode(), result.combinedOutput());
        }
    }

    private WorkspaceSnapshot probeSnapshot() throws IOException {
        List<WorkspaceFile> files = new ArrayList<>();
        for (WorkspaceFile file : snapshot().files()) {
            String text = new String(file.content(), StandardCharsets.UTF_8);
            if (file.path().equals("tests/SecurityPolicy.yaml")) {
                text = text.replace("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION");
            }
            else if (file.path().equals("tests/test/de/tum/cit/aet/reference/ScoreCalculatorTest.java")) {
                // A separate top-level class is not exempted by the host test class's policy entry.
                text += """

                        final class UnregisteredFixtureReader {
                            static String readFixture() throws java.io.IOException {
                                return java.nio.file.Files.readString(java.nio.file.Path.of("fixtures/witness-scores.txt"));
                            }
                        }
                        """;
            }
            else {
                files.add(file);
                continue;
            }
            files.add(new WorkspaceFile(file.path(), text.getBytes(StandardCharsets.UTF_8), file.executable()));
        }
        files.add(new WorkspaceFile("tests/fixtures/witness-scores.txt", "150\n".getBytes(StandardCharsets.UTF_8), false));
        return new WorkspaceSnapshot(files);
    }

    private WorkspaceSnapshot snapshot() throws IOException {
        return snapshot(null);
    }

    private WorkspaceSnapshot snapshot(@Nullable String mirrorName) throws IOException {
        List<WorkspaceFile> files = new ArrayList<>();
        for (String path : List.of("build.gradle", "settings.gradle", "gradlew", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
                "gradle/AresReservedPackages.gradle")) {
            byte[] bytes = read("java/test/gradle/projectTemplate/" + path);
            if (path.endsWith(".gradle")) {
                String text = new String(bytes, StandardCharsets.UTF_8);
                List<String> removedBlocks = mirrorName == null ? List.of("static-code-analysis", "sequential", "maven-central-mirror")
                        : List.of("static-code-analysis", "sequential");
                for (String block : removedBlocks) {
                    text = text.replaceAll("(?ms)^[^\\n]*// %" + block + "-start%[^\\n]*\\n.*?^[^\\n]*// %" + block + "-stop%[^\\n]*\\n?", "");
                }
                if (mirrorName != null && (path.equals("build.gradle") || path.equals("settings.gradle"))) {
                    assertThat(text).contains("${mavenCentralMirrorUrl}", "'artemisMavenCentralMirror'");
                    text = text.replace("${mavenCentralMirrorUrl}", "https://maven-central-mirror.invalid/releases").replace("'artemisMavenCentralMirror'", "'" + mirrorName + "'");
                }
                bytes = text.replace("${exerciseNamePomXml}", "hyperion-readiness").replace("${studentWorkingDirectoryNoSlash}", "assignment/src").getBytes(StandardCharsets.UTF_8);
            }
            files.add(new WorkspaceFile("tests/" + path, bytes, path.equals("gradlew")));
        }
        files.add(new WorkspaceFile("tests/SecurityPolicy.yaml", read("hyperion/readiness/java/tests/SecurityPolicy.yaml"), false));
        String sourcePath = "src/de/tum/cit/aet/reference/ScoreCalculator.java";
        files.add(new WorkspaceFile("solution/" + sourcePath, read("hyperion/readiness/java/solution/" + sourcePath), false));
        files.add(new WorkspaceFile("template/" + sourcePath, """
                package de.tum.cit.aet.reference;
                public final class ScoreCalculator {
                    private ScoreCalculator() {}
                    public static int countPassing(int[] scores) {
                        throw new UnsupportedOperationException("Not implemented");
                    }
                }
                """.getBytes(StandardCharsets.UTF_8), false));
        for (String area : List.of("behavior", "structural")) {
            String test = area.equals("behavior") ? "ScoreCalculatorTest.java" : "ScoreCalculatorStructureTest.java";
            String path = "de/tum/cit/aet/reference/" + test;
            files.add(new WorkspaceFile("tests/test/" + path, read("hyperion/readiness/java/tests/" + area + "/" + path), false));
        }
        return new WorkspaceSnapshot(files);
    }

    private byte[] read(String path) throws IOException {
        try (var input = resources.getResource(Path.of("templates", path)).getInputStream()) {
            byte[] bytes = input.readAllBytes();
            return path.endsWith(".java") ? GenerationResources.javaGradleFixture(new String(bytes, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8) : bytes;
        }
    }
}
