package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.aiworker.api.SandboxApi;
import de.tum.cit.aet.artemis.aiworker.config.DockerConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSandboxConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSettings;
import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.DockerSandboxService;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.SandboxTestPolicy;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationAssignment;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

class CGenerationAdapterTest {

    private static final String SOLUTION = """
            #include <stdio.h>
            int main(void) {
                int n;
                if (scanf("%d", &n) == 1) printf("%d\\n", n + 1);
                return 0;
            }
            """;

    private static final String STARTER = "int main(void) { return 0; }";

    private static final List<CAuthoringTools.Example> EXAMPLES = List.of(new CAuthoringTools.Example("test_next", "4", "5"), new CAuthoringTools.Example("test_zero", "0", "1"));

    private static GradedDraft draft(String solution, String starter, List<CAuthoringTools.Example> examples) throws IOException {
        var files = CAuthoringTools.projectFiles(PythonFixture.template("c/gcc"));
        var tasks = List.of(new GradedDraft.Task("Increment", "Print the next integer.", List.of("test_next", "test_zero")));
        return CAuthoringTools.create(files, "Add one. For example, 4 becomes 5.", tasks, solution, starter, examples, new JsonMapper());
    }

    @Test
    void gradesModelSuppliedCasesAndReturnsTheVerifiedDraftForReview() throws IOException {
        var mapper = new JsonMapper();
        String image = "sha256:" + "a".repeat(64);
        var base = PythonFixture.assignment(image);
        var brief = new ExerciseBrief("Increment", "increment", "assignment", "", "Increment an integer", ExerciseBrief.Mode.GENERATE, null, GenerationToolchain.C_GCC,
                GenerationBuildTool.GCC);
        var assignment = new GenerationAssignment(base.identity(), brief, base.parameters(), PythonFixture.template("c/gcc"), base.authoringDeadline(), image,
                base.gradingContext());
        SandboxApi sandbox = mock();
        InteractiveSandbox environment = mock();
        LlmClientService clients = mock();
        ChatModel model = mock();
        when(clients.chatModel("testpreset")).thenReturn(model);
        when(sandbox.forExecution(assignment.identity().executionId())).thenReturn(environment);
        when(environment.createSession()).thenReturn("session");
        when(environment.exec(eq("session"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(0, "", "", false), new SandboxExecResultDTO(1, "", "", false));
        when(environment.copyOut("session", "/workspace/test-reports/results.xml")).thenReturn(report(""), report("<failure message=\"Output mismatch\"/>"));
        record Arguments(String introduction, List<GradedDraft.Task> tasks, String solution, String starter, List<CAuthoringTools.Example> cases) {
        }
        var task = new GradedDraft.Task("Increment", "Print the next integer.", List.of("test_next", "test_zero"));
        var arguments = new Arguments("Add one.", List.of(task), SOLUTION, STARTER, EXAMPLES);
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.toolCall("gcc", mapper.writeValueAsString(arguments)));
        var adapter = new CGenerationAdapterService(sandbox, clients, image, mapper);
        var output = adapter.generate(assignment, () -> false, mock(), mock());
        assertThat(output.verification().mechanicallyVerified()).as(output.verification().report()).isTrue();
        assertThat(output.verifiedDigest()).isEqualTo(output.candidate().sha256());
        assertThat(output.review().hasBlockingFindings()).isTrue();
        verify(environment).destroySession("session");
    }

    private static TarArchiveInputStream report(String failure) {
        var xml = """
                <testsuite><testcase classname="CProgram" name="test_next">%1$s</testcase><testcase classname="CProgram" name="test_zero">%1$s</testcase></testsuite>
                """.formatted(failure);
        return new TarArchiveInputStream(WorkspaceArchive.buildWorkspaceTarStream(Map.of("results.xml", xml), Map.of()));
    }

    @Test
    void rejectsAnUnsuccessfulCBuildEvenIfTheReportClaimsAllTestsPassed() throws IOException {
        InteractiveSandbox sandbox = mock();
        when(sandbox.exec(eq("session"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(1, "", "", false));
        when(sandbox.copyOut("session", "/workspace/test-reports/results.xml")).thenReturn(report(""));
        var verifier = new DraftVerifier(sandbox, "session", () -> false, GenerationBuildTool.GCC);
        var result = verifier.verify(draft(SOLUTION, STARTER, EXAMPLES));
        assertThat(result.mechanicallyVerified()).isFalse();
        assertThat(result.report()).contains("exit code");
    }

    @Test
    void replacesTheSampleAndBindsEachExampleOnce() throws IOException {
        var draft = draft(SOLUTION, STARTER, EXAMPLES);
        assertThat(draft.tests()).containsExactlyInAnyOrder("test_next", "test_zero");
        assertThat(draft.snapshot().files()).extracting(WorkspaceFile::path)
                .contains("tests/testUtils/c/shadow_exec.c", "tests/Tests.py", "tests/cases.json", "template/main.c", "solution/main.c", "template/Makefile", "solution/Makefile",
                        "tests/Makefile", "problem-statement.md")
                .doesNotContain("template/helloWorld.c", "solution/helloWorld.c", "tests/tests/TestOutput.py", "tests/requirements.txt");
    }

    @Test
    void rejectsDuplicateInputsMissingBindingsAndUnrelatedSources() {
        var duplicate = new CAuthoringTools.Example("test_zero", "4", "1");
        assertThatThrownBy(() -> draft(SOLUTION, STARTER, List.of(EXAMPLES.getFirst(), duplicate))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> draft(SOLUTION, STARTER, List.of(EXAMPLES.getFirst()))).isInstanceOf(IllegalArgumentException.class);
        var seed = new WorkspaceSnapshot(List.of(new WorkspaceFile("template/extra.c", new byte[0], false)));
        assertThatThrownBy(() -> CAuthoringTools.projectFiles(seed)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void caseSensitiveBindingsCannotCollapseIntoOneLocalCiTest() {
        var cases = List.of(new CAuthoringTools.Example("test_A", "A", "upper"), new CAuthoringTools.Example("test_a", "a", "lower"));
        var tasks = List.of(new GradedDraft.Task("Classify", "Print the case.", List.of("test_A", "test_a")));
        assertThatThrownBy(() -> CAuthoringTools.create(List.of(), "Classify letters.", tasks, SOLUTION, STARTER, cases, new JsonMapper()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ignoring case");
    }

    @Test
    void starterMustFailByOutputMismatch() throws IOException {
        String report = """
                <testsuite><testcase classname="CProgram" name="test_next"><failure message="Program timed out"/></testcase></testsuite>
                """;
        var expected = Set.of("test_next");
        assertThatThrownBy(() -> DraftVerifier.checkReport(report, expected, false, GenerationBuildTool.GCC)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Program timed out");
        assertThat(DraftVerifier.checkReport(report.replace("Program timed out", "Output mismatch"), expected, false, GenerationBuildTool.GCC)).hasSize(1);
    }

    @Test
    void bindsAnExtraGradingCaseWithoutChangingTheOriginalSuite() throws IOException {
        DraftVerifier verifier = mock();
        when(verifier.verify(any())).thenReturn(new VerificationResult(true, true, true, 2, List.of()));
        var tools = new CAuthoringTools(CAuthoringTools.projectFiles(PythonFixture.template("c/gcc")), verifier, mock(), new JsonMapper());
        tools.submit("Add one.", List.of(new GradedDraft.Task("Increment", "Print the successor.", List.of("test_next", "test_zero"))), SOLUTION, STARTER, EXAMPLES);
        var probe = new ReviewProbe(List.of(new ReviewProbe.Example("test_negative", "-2", "-1")), "main.c", 4, "return 0;").resolve(tools.draft(), GenerationBuildTool.GCC);
        assertThat(probe.path()).isEqualTo("solution/main.c");
        var sample = probe.examples().getFirst();
        assertThat(sample.canAdd(GenerationBuildTool.GCC)).isTrue();
        var repaired = tools.extend(new ReviewProbe.Addition(sample, "test_next"));
        assertThat(new String(tools.reviewTests(List.of(sample)).content(), java.nio.charset.StandardCharsets.UTF_8)).contains("test_negative").doesNotContain("test_zero");
        assertThat(repaired.tests()).containsAll(tools.draft().tests()).contains("test_negative");
        assertThat(tools.draft().tests()).doesNotContain("test_negative");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AI_WORKER_C_TEST_IMAGE", matches = "sha256:[a-f0-9]{64}")
    @ResourceLock(SandboxTestPolicy.SANDBOX_RESOURCE)
    void qualifiesThenGradesInOneOfflineContainerAndRejectsCompilationErrorsAndCrashes() throws IOException {
        String image = System.getenv("AI_WORKER_C_TEST_IMAGE");
        var settings = new WorkerSettings("gcc-" + UUID.randomUUID(), image, "runc", 512 * 1024 * 1024, 100_000, 64, Duration.ofSeconds(10), Duration.ofSeconds(45),
                Duration.ofMinutes(2), 1, "hyperion-generation", "c-gcc");
        try (var docker = new DockerConfiguration().dockerClient()) {
            var sandbox = new DockerSandboxService(docker, new WorkerSandboxConfiguration().sandboxPolicy(settings, docker));
            new CGenerationAdapterService(sandbox, mock(), image, new JsonMapper()).prepareImage(true);
            var environment = sandbox.forExecution(UUID.randomUUID());
            String session = environment.createSession();
            try {
                var verifier = new DraftVerifier(environment, session, () -> false, GenerationBuildTool.GCC);
                var mismatch = verifier.verify(draft(SOLUTION.replace("n + 1", "n + 2"), STARTER, EXAMPLES));
                assertThat(mismatch.mechanicallyVerified()).isFalse();
                assertThat(mismatch.report()).contains("test_next", "Output mismatch for '4'", "Expected '5', got '6'");
                assertThat(verifier.verify(draft("invalid", STARTER, EXAMPLES)).mechanicallyVerified()).isFalse();
                assertThat(verifier.verify(draft(SOLUTION, "invalid", EXAMPLES)).mechanicallyVerified()).isFalse();
                assertThat(verifier.verify(draft(SOLUTION, "int main(void) { return 1; }", EXAMPLES)).mechanicallyVerified()).isFalse();
                assertThat(verifier.verify(draft(SOLUTION, SOLUTION, EXAMPLES)).mechanicallyVerified()).isFalse();
                var result = verifier.verify(draft(SOLUTION, STARTER, EXAMPLES));
                assertThat(result.mechanicallyVerified()).as(result.report()).isTrue();
                var tools = new CAuthoringTools(CAuthoringTools.projectFiles(PythonFixture.template("c/gcc")), verifier, mock(), new JsonMapper());
                var original = draft(SOLUTION, STARTER, EXAMPLES);
                tools.restrictChanges(original.snapshot(), GradingContext.Revision.TESTS);
                tools.submit("Add one.", List.of(new GradedDraft.Task("Increment", "Print the successor.", List.of("test_next", "test_zero"))), "invalid", "invalid", EXAMPLES);
                assertThat(tools.verification().mechanicallyVerified()).as(tools.verification().report()).isTrue();
                var sample = new ReviewProbe.Example("test_negative", "-2", "-1");
                var probe = new ReviewProbe(List.of(sample), "solution/main.c", 4, SOLUTION.lines().toList().get(3).replace("n + 1", "n < 0 ? 0 : n + 1"));
                assertThat(probe.evaluate(tools, verifier).result()).isEqualTo(ReviewProbe.Result.SURVIVED);
                var repaired = tools.extend(new ReviewProbe.Addition(sample, "test_next"));
                assertThat(verifier.verify(repaired).mechanicallyVerified()).isTrue();
                assertThat(verifier.review(probe.changeSolution(repaired))).singleElement().satisfies(failure -> assertThat(failure.testName()).isEqualTo(sample.name()));
            }
            finally {
                environment.destroySession(session);
            }
        }
    }
}
