package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.ContractWitness;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.SemanticMutant;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.SemanticMutantOutcome.Disposition;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.SandboxBuildCommands;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

class SemanticMutantExecutionTest {

    private static final String PATH = "src/example/Scheduler.java";

    private static final String ORIGINAL = "package example; public class Scheduler { public int choose() { return 1; } }";

    private static final String MUTANT_SOURCE = "package example; public class Scheduler { public int choose() { return 2; } }";

    private static final ContractWitness COUNTEREXAMPLE = new ContractWitness("R1", "globalChoice",
            "@Test void globalChoice() { assertEquals(1, new Scheduler().choose(), \"global choice\"); }", "chooses only within the first batch");

    private static final SemanticMutant MUTANT = new SemanticMutant("R1", PATH, ORIGINAL, MUTANT_SOURCE, COUNTEREXAMPLE);

    private static final Map<String, String> TESTS = Map.of("test/example/SchedulerTest.java", """
            package example;
            import org.junit.jupiter.api.Test;
            import static org.junit.jupiter.api.Assertions.*;
            class SchedulerTest {
                @Test void existing() { assertEquals(1, new Scheduler().choose(), "existing behavior"); }
            }
            """, "SecurityPolicy.yaml", """
            regardingTheSupervisedCode:
              theFollowingClassesAreTestClasses:
                - "example.SchedulerTest"
              theFollowingResourceAccessesArePermitted: { }
            """);

    @Test
    void rechecksEveryRetainedMutantWhenOnlyTheFirstFourAreKilled() {
        List<SemanticMutant> retained = IntStream.rangeClosed(1, 6).mapToObj(index -> new SemanticMutant("R" + index, PATH, ORIGINAL, MUTANT_SOURCE, COUNTEREXAMPLE)).toList();
        AtomicInteger builds = new AtomicInteger();
        List<SemanticMutantOutcome> outcomes = SemanticMutantExecution.recheck(Map.of(PATH, ORIGINAL), retained, (mutant, _) -> {
            if (mutant == null) {
                return new BuildSummary(1, 0, 0, false, List.of("graded"), List.of(), List.of(), "");
            }
            boolean killed = builds.incrementAndGet() <= 4;
            return new BuildSummary(1, killed ? 1 : 0, killed ? 1 : 0, false, List.of("graded"), killed ? List.of("graded") : List.of(), List.of(), "");
        });
        assertThat(builds).hasValue(6);
        assertThat(outcomes).extracting(SemanticMutantOutcome::mutant).containsExactlyElementsOf(retained);
        assertThat(outcomes.subList(0, 4)).extracting(SemanticMutantOutcome::disposition).containsOnly(Disposition.KILLED_BY_GRADED_SUITE);
        assertThat(outcomes.subList(4, 6)).extracting(SemanticMutantOutcome::disposition).containsExactly(Disposition.SURVIVED_GRADED_SUITE, Disposition.SURVIVED_GRADED_SUITE);
    }

    @Test
    void evaluatesEveryAdmittedProposal() {
        List<SemanticMutant> proposals = IntStream
                .rangeClosed(1,
                        6)
                .mapToObj(index -> new SemanticMutant("R" + index, PATH, ORIGINAL, MUTANT_SOURCE, new ContractWitness("R" + index, "globalChoice" + index,
                        "@Test void globalChoice" + index + "() { assertEquals(1, new Scheduler().choose()); }", "chooses only within the first batch")))
                .toList();
        AtomicInteger builds = new AtomicInteger();

        List<SemanticMutantOutcome> outcomes = SemanticMutantExecution.evaluate(TESTS, Map.of(PATH, ORIGINAL), proposals, (_, _) -> {
            builds.incrementAndGet();
            return new BuildSummary(0, 0, 1, false, List.of(), List.of(), List.of(), "compilation failed");
        }, null);

        assertThat(outcomes).extracting(SemanticMutantOutcome::mutant).containsExactlyElementsOf(proposals);
        assertThat(builds).hasValue(6);
    }

    private static SemanticMutant secondMutant() {
        var witness = new ContractWitness("R2", "anotherChoice", "@Test void anotherChoice() { assertEquals(1, new Scheduler().choose()); }", "another mistake");
        return new SemanticMutant("R2", PATH, ORIGINAL, MUTANT_SOURCE, witness);
    }

    @Test
    void sharesOnlyThePristineRunAndMatchesTheEvidenceByTestName() {
        var calls = new AtomicInteger();
        var referenceCalls = new AtomicInteger();
        var results = SemanticMutantExecution.evaluate(TESTS, Map.of(PATH, ORIGINAL), List.of(MUTANT, secondMutant()), (mutant, overlay) -> {
            calls.incrementAndGet();
            assertThat(mutant).isNotNull();
            if (overlay == null) {
                return new BuildSummary(1, 0, 0, false, List.of("existing"), List.of(), List.of(), "");
            }
            assertThat(mutant).isEqualTo(MUTANT);
            assertThat(overlay.keySet()).noneMatch(path -> path.endsWith(".1"));
            return new BuildSummary(1, 1, 1, false, List.of("globalChoice"), List.of("globalChoice"), List.of(), "");
        }, (overlay, size) -> {
            referenceCalls.incrementAndGet();
            assertThat(size).isEqualTo(2);
            assertThat(overlay.keySet()).anyMatch(path -> path.endsWith(".java.1"));
            return new BuildSummary(2, 1, 1, false, List.of("anotherChoice", "globalChoice"), List.of("anotherChoice"), List.of(), "");
        });
        assertThat(results).extracting(SemanticMutantOutcome::disposition).containsExactly(Disposition.SURVIVED_GRADED_SUITE, Disposition.REFERENCE_TEST_FAILED);
        assertThat(referenceCalls).hasValue(1);
        assertThat(calls).hasValue(3);
    }

    @Test
    void partialReportsAfterATimedOutReferenceBatchAreInconclusive() {
        var results = SemanticMutantExecution.evaluate(TESTS, Map.of(PATH, ORIGINAL), List.of(MUTANT, secondMutant()), (_, _) -> {
            throw new AssertionError("A stopped batch cannot validate a mutant");
        }, (_, _) -> new BuildSummary(1, 1, 1, true, List.of("globalChoice"), List.of("globalChoice"), List.of(), ""));
        assertThat(results).extracting(SemanticMutantOutcome::disposition).containsExactly(Disposition.INCONCLUSIVE, Disposition.INCONCLUSIVE);
    }

    @Test
    void duplicateCounterexampleNamesStillRunIndividually() {
        var calls = new AtomicInteger();
        var results = SemanticMutantExecution.evaluate(TESTS, Map.of(PATH, ORIGINAL), List.of(MUTANT, MUTANT), (mutant, _) -> {
            calls.incrementAndGet();
            return new BuildSummary(1, 0, 0, false, List.of("globalChoice"), List.of(), List.of(), "");
        }, (_, _) -> {
            throw new AssertionError("Names would be ambiguous in one report");
        });
        assertThat(results).hasSize(2);
        assertThat(calls).hasValue(6);
    }

    @Test
    void validatesOnlyAfterAllThreeEnvironmentProbesAndRestoresAroundEach() {
        InteractiveSandbox sandbox = sandbox(reports(List.of("existing"), List.of()), reports(List.of("existing", "globalChoice"), List.of()),
                reports(List.of("existing", "globalChoice"), List.of("globalChoice")));
        AtomicInteger restores = new AtomicInteger();

        List<SemanticMutant> result = verifier()
                .evaluateSemanticMutants(sandbox, "session", javaExercise(), TESTS, Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT), restores::incrementAndGet)
                .stream().filter(outcome -> outcome.disposition() == Disposition.SURVIVED_GRADED_SUITE).map(SemanticMutantOutcome::mutant).toList();

        assertThat(result).containsExactly(MUTANT);
        assertThat(restores).hasValue(6);
    }

    @Test
    void rejectsAMutantTheExistingSuiteAlreadyKills() {
        InteractiveSandbox sandbox = sandbox(reports(List.of("existing"), List.of("existing")), reports(List.of("existing", "globalChoice"), List.of()),
                reports(List.of("existing", "globalChoice"), List.of("existing", "globalChoice")));
        AtomicInteger restores = new AtomicInteger();

        assertThat(verifier().evaluateSemanticMutants(sandbox, "session", javaExercise(), TESTS, Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT),
                restores::incrementAndGet)).singleElement().extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.KILLED_BY_GRADED_SUITE);
        assertThat(restores).hasValue(6);
    }

    @Test
    void aKilledMutantWithANonDiscriminatingCounterexampleIsInconclusive() {
        InteractiveSandbox sandbox = sandbox(reports(List.of("existing"), List.of("existing")), reports(List.of("existing", "globalChoice"), List.of()),
                reports(List.of("existing", "globalChoice"), List.of("existing")));

        assertThat(verifier().evaluateSemanticMutants(sandbox, "session", javaExercise(), TESTS, Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT), () -> {
        })).singleElement().extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.INCONCLUSIVE);
    }

    @Test
    void compileFailureIsInconclusiveRatherThanAKill() {
        InteractiveSandbox sandbox = sandbox(reports(List.of(), List.of()));

        assertThat(verifier().evaluateSemanticMutants(sandbox, "session", javaExercise(), TESTS, Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT), () -> {
        })).singleElement().extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.INCONCLUSIVE);
    }

    @Test
    void preservesAnExecutedPristineReferenceFailureForIndependentAdjudication() {
        InteractiveSandbox sandbox = sandbox(reports(List.of("existing"), List.of()), reports(List.of("existing", "globalChoice"), List.of("globalChoice")));
        AtomicInteger restores = new AtomicInteger();

        assertThat(verifier().evaluateSemanticMutants(sandbox, "session", javaExercise(), TESTS, Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT),
                restores::incrementAndGet)).singleElement().satisfies(outcome -> {
                    assertThat(outcome.disposition()).isEqualTo(Disposition.REFERENCE_TEST_FAILED);
                    assertThat(outcome.diagnostic()).contains("expected behaviour not met");
                });
        assertThat(restores).hasValue(4);
    }

    @Test
    void ordinaryRecheckRequiresAnExecutedFailingTestRatherThanACompileFailure() {
        AtomicInteger killedRestores = new AtomicInteger();
        assertThat(verifier().checkSemanticMutants(sandbox(reports(List.of("globalChoice"), List.of()), reports(List.of("globalChoice"), List.of("globalChoice"))), "session",
                javaExercise(), Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT), killedRestores::incrementAndGet)).singleElement()
                .extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.KILLED_BY_GRADED_SUITE);
        assertThat(killedRestores).hasValue(4);

        AtomicInteger compileFailureRestores = new AtomicInteger();
        assertThat(verifier().checkSemanticMutants(sandbox(reports(List.of(), List.of())), "session", javaExercise(), Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY,
                List.of(MUTANT), compileFailureRestores::incrementAndGet)).singleElement().extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.INCONCLUSIVE);
        assertThat(compileFailureRestores).hasValue(2);
    }

    @Test
    void anAdaptedOrRenamedFailingTestKillsTheProvenMutant() {
        assertThat(verifier().checkSemanticMutants(
                sandbox(reports(List.of("strongerRenamedTest"), List.of()), reports(List.of("strongerRenamedTest"), List.of("strongerRenamedTest"))), "session", javaExercise(),
                Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT), () -> {
                })).singleElement().extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.KILLED_BY_GRADED_SUITE);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { true, false })
    void aMissingBaselineTestMakesTheMutantRecheckInconclusive(boolean remainingTestFails) {
        List<SemanticMutantOutcome> outcomes = SemanticMutantExecution.recheck(Map.of(PATH, ORIGINAL), List.of(MUTANT),
                (mutant, _) -> mutant == null ? new BuildSummary(2, 0, 0, false, List.of("first", "second"), List.of(), List.of(), "")
                        : new BuildSummary(1, remainingTestFails ? 1 : 0, remainingTestFails ? 1 : 0, false, List.of("first"), remainingTestFails ? List.of("first") : List.of(),
                                List.of(), ""));

        assertThat(outcomes).singleElement().extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.INCONCLUSIVE);
    }

    @Test
    void recheckInfrastructureFailureDoesNotClaimThePreviouslyProvenMutantWasKilled() {
        InteractiveSandbox sandbox = mock(InteractiveSandbox.class);
        when(sandbox.exec(anyString(), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(0, "", "", false));
        when(sandbox.copyOut(anyString(), anyString())).thenThrow(new IllegalStateException("reports unavailable"));
        AtomicInteger restores = new AtomicInteger();

        assertThatThrownBy(() -> verifier().checkSemanticMutants(sandbox, "session", javaExercise(), Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT),
                restores::incrementAndGet)).isInstanceOf(DifferentialVerifier.VerificationInfrastructureException.class);
        assertThat(restores).hasValue(2);
    }

    @Test
    void validationPropagatesAFinalRestoreFailureAfterMutatingTheLiveWorkspace() {
        InteractiveSandbox sandbox = sandbox(reports(List.of("existing"), List.of()));
        AtomicInteger restores = new AtomicInteger();
        Runnable failingFinalRestore = () -> {
            if (restores.incrementAndGet() == 2) {
                throw new IllegalStateException("session lost during restore");
            }
        };

        assertThatThrownBy(() -> verifier().evaluateSemanticMutants(sandbox, "session", javaExercise(), TESTS, Map.of(PATH, ORIGINAL), SeededStructuralTests.EMPTY, List.of(MUTANT),
                failingFinalRestore)).isInstanceOf(DifferentialVerifier.VerificationInfrastructureException.class).hasMessageContaining("could not restore");
        assertThat(restores).hasValue(2);
    }

    @Test
    void rejectsCounterexampleNamesAlreadyDeclaredByTheGradedSuite() {
        Map<String, String> collidingTests = Map.of("test/example/SchedulerTest.java",
                "package example; import org.junit.jupiter.api.Test; class SchedulerTest { @Test void globalChoice() {} }");
        AtomicInteger probes = new AtomicInteger();

        var result = SemanticMutantExecution.evaluate(collidingTests, Map.of(PATH, ORIGINAL), List.of(MUTANT), (mutant, probe) -> {
            probes.incrementAndGet();
            throw new AssertionError("a name collision must be rejected before execution");
        }, null);

        assertThat(result).extracting(SemanticMutantOutcome::disposition).containsExactly(Disposition.INCONCLUSIVE);
        assertThat(probes).hasValue(0);
    }

    @Test
    void rejectsANondeterministicCounterexampleBeforeExecution() {
        ContractWitness randomCounterexample = new ContractWitness("R1", "randomChoice",
                "@Test void randomChoice() { assertEquals(1, choose(new Random()), \"R1 global choice\"); }", "chooses within the first batch");
        SemanticMutant randomMutant = new SemanticMutant("R1", PATH, ORIGINAL, MUTANT_SOURCE, randomCounterexample);
        AtomicInteger probes = new AtomicInteger();

        var result = SemanticMutantExecution.evaluate(TESTS, Map.of(PATH, ORIGINAL), List.of(randomMutant), (mutant, probe) -> {
            probes.incrementAndGet();
            throw new AssertionError("a nondeterministic counterexample must be rejected before execution");
        }, null);

        assertThat(result).extracting(SemanticMutantOutcome::disposition).containsExactly(Disposition.INCONCLUSIVE);
        assertThat(probes).hasValue(0);
    }

    @Test
    void aMutantProvenAgainstAnotherSolutionRevisionIsRetiredWithoutRunning() {
        AtomicInteger probes = new AtomicInteger();

        List<SemanticMutantOutcome> result = SemanticMutantExecution.recheck(Map.of(PATH, ORIGINAL + "\n// changed"), List.of(MUTANT), (mutant, probe) -> {
            probes.incrementAndGet();
            throw new AssertionError("stale evidence must not be applied to another solution revision");
        });

        assertThat(result).singleElement().extracting(SemanticMutantOutcome::disposition).isEqualTo(Disposition.INCONCLUSIVE);
        assertThat(probes).hasValue(0);
    }

    private static DifferentialVerifier verifier() {
        SandboxBuildCommands commands = mock(SandboxBuildCommands.class);
        when(commands.verifyScriptContent(any())).thenReturn("#!/bin/sh\n");
        when(commands.pristineSolutionBuildCommand()).thenReturn("sh /hyperion-pristine/verify.sh solution");
        return new DifferentialVerifier(commands, _ -> true);
    }

    private static GenerationInput javaExercise() {
        return new GenerationInput(42, "de.tum", "", false, Set.of(), Set.of(), GenerationBuildTool.GRADLE);
    }

    private static InteractiveSandbox sandbox(TarArchiveInputStream first, TarArchiveInputStream... remaining) {
        InteractiveSandbox sandbox = mock(InteractiveSandbox.class);
        when(sandbox.exec(anyString(), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(0, "", "", false));
        when(sandbox.copyOut(anyString(), anyString())).thenReturn(first, remaining);
        doAnswer(invocation -> {
            try (var archive = new TarArchiveInputStream(invocation.getArgument(2, InputStream.class))) {
                Map<String, String> overlay = WorkspaceArchive.readTar(archive, "");
                if (overlay.containsKey("tests/test/example/HyperionContractWitnessProbeTest.java")) {
                    assertThat(overlay).containsKey("tests/SecurityPolicy.yaml");
                    assertThat(overlay.get("tests/SecurityPolicy.yaml")).contains("    - \"example.HyperionContractWitnessProbeTest\"");
                    // Everything but the test-class list stays as seeded.
                    assertThat(AresSecurityPolicy.derive(overlay.get("tests/SecurityPolicy.yaml"), Map.of(), Map.of(), null))
                            .isEqualTo(AresSecurityPolicy.derive(TESTS.get("SecurityPolicy.yaml"), Map.of(), Map.of(), null));
                }
            }
            return null;
        }).when(sandbox).copyIn(anyString(), anyString(), any());
        return sandbox;
    }

    private static TarArchiveInputStream reports(List<String> tests, List<String> failed) {
        return ReportTarFixtures.junitAndScaReports("solution", tests, failed, Map.of());
    }
}
