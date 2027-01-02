package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.exception.NotFoundException;

import de.tum.cit.aet.artemis.aiworker.api.SandboxApi;
import de.tum.cit.aet.artemis.aiworker.config.DockerConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSandboxConfiguration;
import de.tum.cit.aet.artemis.aiworker.config.WorkerSettings;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.DockerSandboxService;
import de.tum.cit.aet.artemis.aiworker.service.sandbox.SandboxTestPolicy;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationAssignment;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;

/** Never pulls an image or starts a service. Set AI_WORKER_PYTHON_TEST_IMAGE to a local immutable LocalCI Python image ID. */
@EnabledIfEnvironmentVariable(named = "AI_WORKER_PYTHON_TEST_IMAGE", matches = "sha256:[a-f0-9]{64}")
@ResourceLock(SandboxTestPolicy.SANDBOX_RESOURCE)
class PythonDockerTest {

    private static final String IMAGE = System.getenv("AI_WORKER_PYTHON_TEST_IMAGE");

    private DockerClient docker;

    private DockerSandboxService sandbox;

    @BeforeEach
    void setup() {
        docker = new DockerConfiguration().dockerClient();
        var settings = new WorkerSettings("pytest-" + UUID.randomUUID(), IMAGE, "runc", 512 * 1024 * 1024, 100_000, 64, Duration.ofSeconds(10), Duration.ofSeconds(45),
                Duration.ofMinutes(2), 1, "hyperion-generation", "python-pytest");
        sandbox = new DockerSandboxService(docker, new WorkerSandboxConfiguration().sandboxPolicy(settings, docker));
    }

    @AfterEach
    void cleanup() throws IOException {
        sandbox.destroyActiveSessions();
        docker.close();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "HYPERION_GRADLE_TEST_IMAGE", matches = "sha256:[a-f0-9]{64}")
    void simultaneousJavaAndPythonSessionsHaveIndependentFilesAndCleanup() {
        var settings = new WorkerSettings("mixed-" + UUID.randomUUID(), System.getenv("HYPERION_GRADLE_TEST_IMAGE"), "runc", 1024 * 1024 * 1024, 100_000, 128,
                Duration.ofSeconds(10), Duration.ofSeconds(45), Duration.ofMinutes(2), 2, "hyperion-generation", "java-gradle");
        var worker = new DockerSandboxService(docker, new WorkerSandboxConfiguration().sandboxPolicy(settings, docker));
        var javaId = UUID.randomUUID();
        var pythonId = UUID.randomUUID();
        var java = worker.forExecution(javaId);
        var python = worker.resolveImage(IMAGE).sandbox().forExecution(pythonId);
        var timeout = Duration.ofSeconds(20);
        try {
            var javaSession = java.createSession();
            var pythonSession = python.createSession();
            assertThat(javaSession).isNotEqualTo(pythonSession);
            assertThat(java.exec(javaSession, timeout, "sh", "-c", "echo 'class Main {}' > /workspace/Main.java && javac /workspace/Main.java").exitCode()).isZero();
            assertThat(python.exec(pythonSession, timeout, "python3", "-c", "import pathlib, pytest; assert not pathlib.Path('/workspace/Main.java').exists()").exitCode())
                    .isZero();
            worker.destroyExecution(pythonId);
            assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> docker.inspectContainerCmd(pythonSession).exec());
            assertThat(java.exec(javaSession, timeout, "test", "-f", "/workspace/Main.class").exitCode()).isZero();
            assertThat(docker.inspectContainerCmd(javaSession).exec().getRestartCount()).isZero();
        }
        finally {
            worker.destroyExecution(pythonId);
            worker.destroyExecution(javaId);
        }
    }

    @Test
    void addsOnlyAnIndependentlyConfirmedCounterexampleAndRechecksBothImplementations() throws IOException {
        var clients = mock(LlmClientService.class);
        var model = mock(ChatModel.class);
        when(clients.chatModel("testpreset")).thenReturn(model);
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.submission(PythonFixture.SOLUTION, "first"), PythonFixture.text("independent", """
                {"issues":[],"coverage":[],"examples":[{"name":"test_interior","input":"assignment.tickets.fare(2)","expected":"4"},
                {"name":"test_zero","input":"assignment.tickets.fare(0)","expected":"0"}],"path":"solution/tickets.py",
                "line":4,"replacement":"return min(12, 2 * stops if stops >= 3 else 0)"}
                """), PythonFixture.text("confirm", """
                {"approved":true,"expected":"4","alongside":"test_short_trip"}
                """));
        List<GenerationOutput> checkpoints = new ArrayList<>();
        var result = new PythonGenerationAdapterService(sandbox, clients, "python:1").generate(PythonFixture.assignment(IMAGE), () -> false, mock(GenerationObserver.class),
                checkpoints::add);
        assertThat(checkpoints).singleElement().satisfies(saved -> assertThat(saved.verification().testCount()).isEqualTo(3));
        assertThat(result.review().findings()).isEmpty();
        assertThat(result.verification().mechanicallyVerified()).isTrue();
        assertThat(result.verification().testCount()).isEqualTo(4);
        assertThat(result.verifiedDigest()).isEqualTo(result.candidate().sha256()).isNotEqualTo(checkpoints.getFirst().verifiedDigest());
        assertThat(result.usage().modelCalls()).isEqualTo(3);
        assertThat(result.candidate().files()).filteredOn(file -> file.path().equals("solution/tickets.py")).singleElement()
                .satisfies(file -> assertThat(file.content()).isEqualTo(PythonFixture.SOLUTION.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void scopedTestRevisionGradesTheSavedCodeEvenWhenTheModelSubmitsAnInvalidReplacement() throws IOException {
        var base = PythonFixture.assignment(IMAGE);
        var original = PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS.replace("fare(10)", "fare(9)"));
        var brief = new ExerciseBrief("Tram tickets", "tickets", "assignment", PythonFixture.INTRO, "Check the cap at ten stops.", ExerciseBrief.Mode.ADAPT, null,
                GenerationToolchain.PYTHON_PYTEST, GenerationBuildTool.PYTEST);
        var assignment = new GenerationAssignment(base.identity(), brief, base.parameters(), original.snapshot(), base.authoringDeadline(), IMAGE,
                new GradingContext(false, original.tests(), Set.of(), GradingContext.Revision.TESTS));
        var clients = mock(LlmClientService.class);
        var model = mock(ChatModel.class);
        when(clients.chatModel("testpreset")).thenReturn(model);
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.submission("invalid syntax", "first"), PythonFixture.text("independent", "No probe"));
        var result = new PythonGenerationAdapterService(sandbox, clients, "python:1").generate(assignment, () -> false, mock(), mock());

        assertThat(result.verification().mechanicallyVerified()).as(result.verification().report()).isTrue();
        assertThat(result.candidate()).isEqualTo(PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS).snapshot());
    }

    @Test
    void qualifiesTheImageAndCorrectsABrokenSolutionInOneOfflineContainer() throws IOException {
        var clients = mock(LlmClientService.class);
        new PythonGenerationAdapterService(sandbox, clients, "python:1").prepareImage(true);
        var assignment = PythonFixture.assignment(IMAGE);
        var isolated = spy(sandbox.forExecution(assignment.identity().executionId()));
        var api = mock(SandboxApi.class);
        when(api.forExecution(assignment.identity().executionId())).thenReturn(isolated);
        var model = mock(ChatModel.class);
        when(clients.chatModel("testpreset")).thenReturn(model);
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.submission(PythonFixture.SOLUTION.replace("min(12, 2 * stops)", "2 * stops"), "incorrect"),
                PythonFixture.submission(PythonFixture.SOLUTION, "corrected"));
        List<String> sessions = new ArrayList<>();
        doAnswer(call -> {
            String id = call.getArgument(0);
            sessions.add(id);
            var container = docker.inspectContainerCmd(id).exec();
            assertThat(container.getHostConfig().getNetworkMode()).isEqualTo("none");
            assertThat(container.getConfig().getUser()).isEqualTo("1000:1000");
            assertThat(container.getRestartCount()).isZero();
            return call.callRealMethod();
        }).when(isolated).resetSession(any());
        List<GenerationOutput> checkpoints = new ArrayList<>();
        var result = new PythonGenerationAdapterService(api, clients, "python:1").generate(assignment, () -> false, mock(GenerationObserver.class), checkpoints::add);
        assertThat(result.verification().mechanicallyVerified()).as(result.verification().report()).isTrue();
        assertThat(result.verification().testCount()).isEqualTo(3);
        assertThat(result.candidate().files()).extracting(WorkspaceFile::path).contains("solution/tickets.py", "template/tickets.py", "tests/behavior/test_exercise.py",
                "tests/behavior/__init__.py", "tests/structural/__init__.py", "problem-statement.md", "tests/readme.md").doesNotContain("tests/__init__.py", "solution/policy.py");
        assertThat(result.verifiedDigest()).isEqualTo(result.candidate().sha256());
        assertThat(result.review().hasBlockingFindings()).isTrue();
        assertThat(result.usage().modelCalls()).isEqualTo(3);
        assertThat(checkpoints).singleElement().extracting(GenerationOutput::candidate).isEqualTo(result.candidate());
        verify(isolated).createSession();
        verify(isolated, times(3)).resetSession(sessions.getFirst());
        verify(isolated).destroySession(sessions.getFirst());
        assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> docker.inspectContainerCmd(sessions.getFirst()).exec());
    }

    @Test
    void rejectsIncorrectImplementationsBadStartersAndMalformedTestsWithoutReusingOldReports() throws IOException {
        String session = sandbox.createSession();
        try {
            var verifier = new DraftVerifier(sandbox, session, () -> false, GenerationBuildTool.PYTEST);
            var valid = PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS);
            assertThat(verifier.verify(valid).mechanicallyVerified()).isTrue();
            for (String faulty : List.of("def fare(stops): return 6", "def fare(stops): return min(12, 2 * stops)", "def fare(stops): return stops")) {
                assertThat(verifier.verify(PythonFixture.draft(faulty, PythonFixture.STARTER, PythonFixture.TESTS)).solutionPassed()).isFalse();
            }
            for (String starter : List.of("def fare(", PythonFixture.SOLUTION, "def wrong(): pass", "def fare(): return 0", "def fare(stops): return 6")) {
                var result = verifier.verify(PythonFixture.draft(PythonFixture.SOLUTION, starter, PythonFixture.TESTS));
                assertThat(result.solutionPassed()).isTrue();
                assertThat(result.mechanicallyVerified()).isFalse();
            }
            for (String tests : List.of(PythonFixture.TESTS + "\ninvalid syntax", PythonFixture.TESTS.replace("def test_cap", "@pytest.mark.skip\ndef test_cap"),
                    PythonFixture.TESTS.replace("def test_cap()", "def test_cap(missing_fixture)"))) {
                assertThat(verifier.verify(PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, tests)).mechanicallyVerified()).isFalse();
            }
        }
        finally {
            sandbox.destroySession(session);
        }
    }
}
