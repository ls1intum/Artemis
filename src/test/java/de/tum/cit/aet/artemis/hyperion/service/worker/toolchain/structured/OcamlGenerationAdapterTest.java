package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.ResourceLock;

import de.tum.cit.aet.artemis.aiworker.config.DockerConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSandboxConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSettings;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.DockerSandboxService;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.SandboxTestPolicy;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;

class OcamlGenerationAdapterTest {

    private static final String SIGNATURE = "val double : int -> int";

    private static final String SOLUTION = "let double n = 2 * n";

    private static final String STARTER = "let double _ = failwith \"TODO\"";

    private static final List<GradedDraft.Task> TASKS = List.of(new GradedDraft.Task("Double", "Double the given number.", List.of("test_positive", "test_zero")));

    private static final List<OcamlAuthoringTools.Example> EXAMPLES = List.of(new OcamlAuthoringTools.Example("test_positive", "Assignment.double 3", "6"),
            new OcamlAuthoringTools.Example("test_zero", "Assignment.double 0", "0"));

    private static GradedDraft draft(String solution, String starter) throws IOException {
        return OcamlAuthoringTools.create(OcamlAuthoringTools.projectFiles(PythonFixture.template("ocaml")), "Twice the input.", TASKS, SIGNATURE, solution, starter, EXAMPLES);
    }

    @Test
    void publishesOneSharedInterfaceAndOnlyArtemisBuildInputs() throws IOException {
        var draft = draft(SOLUTION, STARTER);
        Map<String, String> files = draft.snapshot().files().stream().collect(Collectors.toMap(WorkspaceFile::path, f -> new String(f.content(), StandardCharsets.UTF_8)));
        assertThat(files).containsEntry("template/src/assignment.ml", STARTER).containsEntry("solution/src/assignment.ml", SOLUTION);
        for (String path : List.of("template/src/assignment.mli", "solution/src/assignment.mli", "tests/assignment/assignment.mli", "tests/solution/solution.mli")) {
            assertThat(files).containsEntry(path, SIGNATURE);
        }
        assertThat(files.get("tests/checker/checker.ml")).contains("let studentDir = \"assignment\"");
        assertThat(files.get("tests/run.sh")).contains("dune build").doesNotContain("${solutionWorkingDirectory}");
        assertThat(files.get("tests/test/test.ml")).contains("check \"test_positive\" (fun () -> Assignment.double 3) (6);").doesNotContain("(* cases *)");
        assertThat(files.get("problem-statement.md")).contains("[task][Double](test_positive,test_zero)");
        assertThat(draft.tests()).containsExactlyInAnyOrder("test_positive", "test_zero");
        assertThat(OcamlAuthoringTools.projectFiles(draft.snapshot())).hasSameSizeAs(OcamlAuthoringTools.projectFiles(PythonFixture.template("ocaml")));
    }

    @Test
    void replacesTheRunScriptWithoutChangingItsRepositoryMode() {
        for (boolean executable : List.of(true, false)) {
            var script = new WorkspaceFile("tests/run.sh", "echo source".getBytes(StandardCharsets.UTF_8), executable);
            var project = OcamlAuthoringTools.projectFiles(new WorkspaceSnapshot(List.of(script)));
            assertThat(project).filteredOn(file -> file.path().equals(script.path())).singleElement().satisfies(file -> {
                assertThat(file.executable()).isEqualTo(executable);
                assertThat(new String(file.content(), StandardCharsets.UTF_8)).contains("dune build").doesNotContain("echo source");
            });
        }
    }

    @Test
    void rejectsDuplicateExpressionsUnrelatedModulesAndMissingCases() {
        var repeated = new OcamlAuthoringTools.Example("test_repeat", EXAMPLES.getFirst().expression(), "6");
        assertThatThrownBy(() -> OcamlAuthoringTools.create(List.of(), "Double", TASKS, SIGNATURE, SOLUTION, STARTER, List.of(EXAMPLES.getFirst(), repeated)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unique");
        assertThatThrownBy(() -> OcamlAuthoringTools.create(List.of(), "Double", TASKS, SIGNATURE, SOLUTION, STARTER, List.of())).isInstanceOf(IllegalArgumentException.class);
        var unsupported = new WorkspaceSnapshot(List.of(GradedDraft.source("solution/src/custom.ml", SOLUTION)));
        assertThatThrownBy(() -> OcamlAuthoringTools.projectFiles(unsupported)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("standard");
    }

    @Test
    void reportsOnlyExpectedStarterFailuresAsGradingEvidence() throws IOException {
        String report = "<testsuite><testcase classname='Exercise' name='test_one'><failure message='Not implemented'/></testcase></testsuite>";
        Set<String> names = Set.of("test_one");
        assertThat(DraftVerifier.checkReport(report, names, false, GenerationBuildTool.DUNE)).hasSize(1);
        assertThatThrownBy(() -> DraftVerifier.checkReport(report.replace("Not implemented", "Timeout"), names, false, GenerationBuildTool.DUNE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Unexpected");
    }

    @Test
    void bindsAnExtraGradingCaseWithoutChangingTheOriginalSuite() throws IOException {
        DraftVerifier verifier = mock();
        when(verifier.verify(any())).thenReturn(new VerificationResult(true, true, true, 2, List.of()));
        var tools = new OcamlAuthoringTools(OcamlAuthoringTools.projectFiles(PythonFixture.template("ocaml")), verifier, mock());
        tools.submit("Twice the input.", TASKS, SIGNATURE, SOLUTION, STARTER, EXAMPLES);
        var input = new ReviewProbe.Example("test_negative", "double (-2)", "-4");
        assertThatThrownBy(() -> tools.reviewTests(List.of(input))).isInstanceOf(IllegalArgumentException.class);
        var probe = new ReviewProbe(List.of(input), "assignment.ml", 1, "let double n = abs (2 * n)").resolve(tools.draft(), GenerationBuildTool.DUNE);
        var sample = probe.examples().getFirst();
        assertThat(sample.input()).isEqualTo("Assignment.double (-2)");
        var repaired = tools.extend(new ReviewProbe.Addition(sample, "test_positive"));
        assertThat(new String(tools.reviewTests(List.of(sample)).content(), java.nio.charset.StandardCharsets.UTF_8)).contains("test_negative").doesNotContain("test_zero");
        assertThat(repaired.tests()).containsAll(tools.draft().tests()).contains("test_negative");
        assertThat(tools.draft().tests()).doesNotContain("test_negative");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AI_WORKER_OCAML_TEST_IMAGE", matches = "sha256:[a-f0-9]{64}")
    @ResourceLock(SandboxTestPolicy.SANDBOX_RESOURCE)
    void qualifiesTheRealDuneHarnessAndRejectsCompilationFailuresAndTrivialStarters() throws IOException {
        String image = System.getenv("AI_WORKER_OCAML_TEST_IMAGE");
        var settings = new WorkerSettings("ocaml-" + UUID.randomUUID(), image, "runc", 1024 * 1024 * 1024, 100_000, 128, Duration.ofSeconds(10), Duration.ofSeconds(45),
                Duration.ofMinutes(2), 1, "hyperion-generation", "ocaml-dune");
        try (var docker = new DockerConfiguration().dockerClient()) {
            var sandbox = new DockerSandboxService(docker, new WorkerSandboxConfiguration().sandboxPolicy(settings, docker));
            var adapter = new OcamlGenerationAdapterService(sandbox, mock(), image);
            assertThat(adapter.toolchain()).isEqualTo(GenerationToolchain.OCAML_DUNE);
            assertThat(adapter.prepareImage(false)).isEqualTo(image);
            var environment = sandbox.forExecution(UUID.randomUUID());
            String session = environment.createSession();
            try {
                var verifier = new DraftVerifier(environment, session, () -> false, GenerationBuildTool.DUNE);
                assertThat(verifier.verify(draft("let double = 4", STARTER)).mechanicallyVerified()).isFalse();
                assertThat(verifier.verify(draft(SOLUTION, "let double _ = 0")).mechanicallyVerified()).isFalse();
                var result = verifier.verify(draft(SOLUTION, STARTER));
                assertThat(result.mechanicallyVerified()).as(result.report()).isTrue();
                assertThat(result.testCount()).isEqualTo(2);
                var tools = new OcamlAuthoringTools(OcamlAuthoringTools.projectFiles(PythonFixture.template("ocaml")), verifier, mock());
                var original = draft(SOLUTION, STARTER);
                tools.restrictChanges(original.snapshot(), GradingContext.Revision.TESTS);
                tools.submit("Twice the input.", TASKS, "invalid", "invalid", "invalid", EXAMPLES);
                assertThat(tools.verification().mechanicallyVerified()).as(tools.verification().report()).isTrue();
                var sample = new ReviewProbe.Example("test_negative", "Assignment.double (-2)", "-4");
                var probe = new ReviewProbe(List.of(sample), "solution/src/assignment.ml", 1, "let double n = abs (2 * n)");
                assertThat(probe.evaluate(tools, verifier).result()).isEqualTo(ReviewProbe.Result.SURVIVED);
                var repaired = tools.extend(new ReviewProbe.Addition(sample, "test_positive"));
                assertThat(verifier.verify(repaired).mechanicallyVerified()).isTrue();
                assertThat(verifier.review(probe.changeSolution(repaired))).singleElement().satisfies(failure -> assertThat(failure.testName()).isEqualTo(sample.name()));
            }
            finally {
                environment.destroySession(session);
            }
        }
    }
}
