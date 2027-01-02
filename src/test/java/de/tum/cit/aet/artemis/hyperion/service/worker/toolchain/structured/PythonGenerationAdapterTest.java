package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.aiworker.api.SandboxApi;
import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.hyperion.protocol.ExerciseBrief;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationAssignment;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;
import de.tum.cit.aet.artemis.hyperion.protocol.GradingContext;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.service.worker.GenerationObserver;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTestCaseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;

class PythonGenerationAdapterTest {

    private static final String IMAGE = "sha256:" + "a".repeat(64);

    private final SandboxApi sandbox = mock();

    private final InteractiveSandbox environment = mock();

    private final LlmClientService clients = mock();

    private final PythonGenerationAdapterService adapter = new PythonGenerationAdapterService(sandbox, clients, "python:1");

    @Test
    void confirmationIncludesTheOriginalStatementWithoutGivingAwaySolutionCode() {
        var brief = new ExerciseBrief("Tickets", "tickets", "assignment", "Only positive integers are in scope.", "Keep the original restrictions.", ExerciseBrief.Mode.ADAPT, null,
                GenerationToolchain.PYTHON_PYTEST, GenerationBuildTool.PYTEST);
        assertThat(StructuredGenerationAdapter.requirements(brief)).contains(brief.prompt(), brief.problemStatement()).doesNotContain("solution/", "tests/");
    }

    @Test
    void keepsVerifiedDraftWhenTheReviewerNeverProvidesAValidProbe() throws IOException {
        var assignment = PythonFixture.assignment(IMAGE);
        ChatModel model = authoringSession(assignment);
        when(environment.exec(eq("session"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(0, "", "", false), new SandboxExecResultDTO(1, "", "", false));
        when(environment.copyOut("session", "/workspace/test-reports/results.xml")).thenReturn(report(true), report(false));
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.submission(PythonFixture.SOLUTION, "first"), PythonFixture.text("independent", "The exercise is correct."));
        var checkpoints = new ArrayList<GenerationOutput>();
        var output = adapter.generate(assignment, () -> false, mock(GenerationObserver.class), checkpoints::add);
        assertThat(output.verification().mechanicallyVerified()).as(output.verification().report()).isTrue();
        assertThat(output.verifiedDigest()).isEqualTo(output.candidate().sha256());
        assertThat(output.terminationReason()).isEqualTo("REVIEW_UNAVAILABLE");
        assertThat(output.review().hasBlockingFindings()).isTrue();
        assertThat(output.review().findings()).singleElement().satisfies(finding -> assertThat(finding.kind()).isEqualTo(SpecFidelityReport.Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE));
        assertThat(output.usage().modelCalls()).isEqualTo(2);
        assertThat(checkpoints).singleElement().extracting(GenerationOutput::accountingState).isEqualTo(GenerationOutput.AccountingState.PENDING);
        verify(environment, times(2)).resetSession("session");
        verify(environment).destroySession("session");
        verify(model, times(2)).call(any(Prompt.class));
    }

    @Test
    void buildTimeoutTerminatesAuthoringWithoutAnotherTurnOrCheckpoint() throws IOException {
        var assignment = PythonFixture.assignment(IMAGE);
        ChatModel model = authoringSession(assignment);
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.submission(PythonFixture.SOLUTION, "first"));
        when(environment.exec(eq("session"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(124, "", "", true));
        var checkpoints = new ArrayList<GenerationOutput>();

        var output = adapter.generate(assignment, () -> false, mock(), checkpoints::add);

        assertThat(output.terminationReason()).isEqualTo("ENVIRONMENT_UNAVAILABLE");
        assertThat(output.verification().mechanicallyVerified()).isFalse();
        assertThat(output.verifiedDigest()).isNull();
        assertThat(checkpoints).isEmpty();
        verify(model).call(any(Prompt.class));
        verify(environment).destroySession("session");
    }

    @Test
    void emptySolutionsExhaustTheTurnBudgetWithoutStartingABuild() throws IOException {
        var assignment = PythonFixture.assignment(IMAGE);
        ChatModel model = authoringSession(assignment);
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.submission("", "one"), PythonFixture.submission("", "two"), PythonFixture.submission("", "three"));

        var output = adapter.generate(assignment, () -> false, mock(), mock());

        assertThat(output.terminationReason()).isEqualTo("MECHANICAL_REPAIR_EXHAUSTED");
        assertThat(output.verification().report()).contains("non-empty", "tickets.py");
        assertThat(output.candidate().files()).isEmpty();
        assertThat(output.verifiedDigest()).isNull();
        verify(environment, never()).resetSession("session");
        verify(environment).destroySession("session");
    }

    @Test
    void variantIncludesOriginalContractAndPreservesGradedNames() throws IOException {
        var base = PythonFixture.assignment(IMAGE);
        var original = PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS);
        var brief = new ExerciseBrief("Variant", "name", "assignment", "Tram tickets", "Switch to rental fees", ExerciseBrief.Mode.ADAPT, null, GenerationToolchain.PYTHON_PYTEST,
                GenerationBuildTool.PYTEST);
        var variant = new GenerationAssignment(base.identity(), brief, base.parameters(), original.snapshot(), base.authoringDeadline(), IMAGE,
                new GradingContext(false, original.tests(), Set.of()));
        var prompt = StructuredGenerationAdapter.authoringPrompt(variant);
        assertThat(prompt).contains("Tram tickets", "Switch to rental fees", PythonFixture.TESTS, PythonFixture.SOLUTION, PythonFixture.STARTER).doesNotContain(".gitignore");
        var hidden = new GenerationAssignment(base.identity(), brief, base.parameters(), original.snapshot(), base.authoringDeadline(), IMAGE,
                new GradingContext(true, original.tests(), Set.of("test_cap")));
        assertThatThrownBy(() -> adapter.generate(hidden, () -> false, mock(), mock())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("hidden tests");
        verifyNoInteractions(sandbox, clients);

        var tools = new PythonAuthoringTools(List.of(), mock(), mock());
        tools.preserveTests(Set.of("test_preserve"));
        var module = new PythonDraft.Module("tickets", PythonFixture.SOLUTION, PythonFixture.STARTER);
        assertThat(tools.submit(PythonFixture.INTRO, PythonFixture.TASKS, List.of(module), PythonFixture.TESTS)).contains("test_preserve");
        assertThat(tools.verification().mechanicallyVerified()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(GradingContext.Revision.class)
    void revisionsVerifyOnlyTheSelectedChangesAndRetainTheOriginalFiles(GradingContext.Revision scope) throws IOException {
        var base = PythonFixture.assignment(IMAGE);
        var original = PythonDraft.create(PythonDraft.scaffolding(base.seed()), "Tram tickets", PythonFixture.TASKS,
                List.of(new PythonDraft.Module("tickets", "# Instructor solution\n" + PythonFixture.SOLUTION, "# Instructor starter\n" + PythonFixture.STARTER)),
                "# Existing checks\n" + PythonFixture.TESTS);
        var brief = new ExerciseBrief("Tram tickets", "tickets", "assignment", "Tram tickets", "Clarify the example", ExerciseBrief.Mode.ADAPT, null,
                GenerationToolchain.PYTHON_PYTEST, GenerationBuildTool.PYTEST);
        var assignment = new GenerationAssignment(base.identity(), brief, base.parameters(), original.snapshot(), base.authoringDeadline(), IMAGE,
                new GradingContext(false, original.tests(), Set.of(), scope));
        assertThat(StructuredGenerationAdapter.authoringPrompt(assignment)).contains("in place", "Instructor solution").doesNotContain("new variant");
        ChatModel model = authoringSession(assignment);
        when(environment.exec(eq("session"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(0, "", "", false), new SandboxExecResultDTO(1, "", "", false));
        when(environment.copyOut("session", "/workspace/test-reports/results.xml")).thenReturn(report(true), report(false));
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.submission(PythonFixture.SOLUTION, "first"), PythonFixture.text("independent", "No probe"));
        var checkpoints = new ArrayList<GenerationOutput>();
        var output = adapter.generate(assignment, () -> false, mock(), checkpoints::add);

        assertThat(output.verification().mechanicallyVerified()).as(output.verification().report()).isTrue();
        var expected = PythonFixture.draft(scope == GradingContext.Revision.EXERCISE ? PythonFixture.SOLUTION : "# Instructor solution\n" + PythonFixture.SOLUTION,
                scope == GradingContext.Revision.EXERCISE ? PythonFixture.STARTER : "# Instructor starter\n" + PythonFixture.STARTER,
                scope == GradingContext.Revision.STATEMENT ? "# Existing checks\n" + PythonFixture.TESTS : PythonFixture.TESTS);
        assertThat(output.candidate()).isEqualTo(expected.snapshot());
        assertThat(checkpoints).singleElement().extracting(GenerationOutput::candidate).isEqualTo(expected.snapshot());
    }

    @Test
    void revisionsCannotSilentlyDropAModuleOrAnInstructorTestFile() throws IOException {
        var base = PythonFixture.assignment(IMAGE);
        var original = PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS);
        var customFiles = new ArrayList<>(original.snapshot().files());
        customFiles.add(GradedDraft.source("tests/behavior/manual_checks.py", "def test_manual(): pass"));
        var brief = new ExerciseBrief("Tram tickets", "tickets", "assignment", "Tram tickets", "Improve tests", ExerciseBrief.Mode.ADAPT, null, GenerationToolchain.PYTHON_PYTEST,
                GenerationBuildTool.PYTEST);
        var assignment = new GenerationAssignment(base.identity(), brief, base.parameters(), new WorkspaceSnapshot(customFiles), base.authoringDeadline(), IMAGE,
                new GradingContext(false, original.tests(), Set.of(), GradingContext.Revision.EXERCISE));
        assertThatThrownBy(() -> adapter.generate(assignment, () -> false, mock(), mock())).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("original grading harness");
        verifyNoInteractions(sandbox, clients);

        var tools = new PythonAuthoringTools(PythonDraft.scaffolding(original.snapshot()), mock(), mock());
        tools.restrictChanges(original.snapshot(), GradingContext.Revision.EXERCISE);
        var renamed = new PythonDraft.Module("renamed", PythonFixture.SOLUTION, PythonFixture.STARTER);
        assertThat(tools.submit(PythonFixture.INTRO, PythonFixture.TASKS, List.of(renamed), PythonFixture.TESTS)).contains("module names");
        assertThat(tools.verification().mechanicallyVerified()).isFalse();
    }

    private ChatModel authoringSession(GenerationAssignment assignment) {
        when(sandbox.forExecution(assignment.identity().executionId())).thenReturn(environment);
        when(environment.createSession()).thenReturn("session");
        ChatModel model = mock();
        when(clients.chatModel("testpreset")).thenReturn(model);
        return model;
    }

    @Test
    void unreadableStarterReportCannotVerifyAnOtherwisePassingSolution() throws IOException {
        var draft = PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS);
        when(environment.exec(eq("session"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(0, "", "", false), new SandboxExecResultDTO(1, "", "", false));
        when(environment.copyOut("session", "/workspace/test-reports/results.xml")).thenReturn(report(true)).thenThrow(new UncheckedIOException(new IOException("missing")));

        var result = new DraftVerifier(environment, "session", () -> false, GenerationBuildTool.PYTEST).verify(draft);

        assertThat(result.mechanicallyVerified()).isFalse();
        assertThat(result.solutionPassed()).isTrue();
        assertThat(result.templateFailed()).isFalse();
        assertThat(result.report()).contains("readable JUnit report");
    }

    @Test
    void passingStarterAndUnrelatedRuntimeExceptionsAreNotGradingEvidence() {
        var passed = "<testsuite name=\"pytest\"><testcase classname=\"behavior.test_exercise\" name=\"test_cap\"/></testsuite>";
        var broken = passed.replace("/>", "><failure message=\"NameError\">NameError</failure></testcase>");
        var expected = Set.of("test_cap");
        assertThatThrownBy(() -> DraftVerifier.checkReport(passed, expected, false, GenerationBuildTool.PYTEST)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Starter already passes");
        assertThatThrownBy(() -> DraftVerifier.checkReport(broken, expected, false, GenerationBuildTool.PYTEST)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NameError");
    }

    @Test
    void reviewRequiresMatchingExitCodeAndAssertionsInsteadOfCrashes() throws IOException {
        var draft = PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS);
        var verifier = new DraftVerifier(environment, "session", () -> false, GenerationBuildTool.PYTEST);
        var failed = new SandboxExecResultDTO(1, "", "", false);
        var passed = new SandboxExecResultDTO(0, "", "", false);
        when(environment.exec(eq("session"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(2, "", "", false), failed, failed, passed, passed, failed);
        when(environment.copyOut("session", "/workspace/test-reports/results.xml")).thenReturn(report(true), report(false), reportWithAssertion(), report(true),
                reportWithAssertion());
        assertThatThrownBy(() -> verifier.review(draft)).hasMessageContaining("independent build failed");
        assertThatThrownBy(() -> verifier.review(draft)).hasMessageContaining("disagrees");
        assertThatThrownBy(() -> verifier.review(draft)).hasMessageContaining("NotImplementedError");
        assertThatThrownBy(() -> verifier.review(draft)).hasMessageContaining("disagrees");
        assertThat(verifier.review(draft)).isEmpty();
        assertThat(verifier.review(draft)).singleElement().satisfies(failure -> assertThat(failure.testName()).isEqualTo("test_cap"));
    }

    private static TarArchiveInputStream reportWithAssertion() {
        String xml = """
                <testsuites><testsuite name="pytest">
                <testcase classname="behavior.test_exercise" name="test_short_trip"/>
                <testcase classname="behavior.test_exercise" name="test_cap"><failure message="assert 14 == 12">assert 14 == 12</failure></testcase>
                <testcase classname="behavior.test_exercise" name="test_negative"/>
                </testsuite></testsuites>
                """;
        return new TarArchiveInputStream(WorkspaceArchive.buildWorkspaceTarStream(Map.of("results.xml", xml), Map.of()));
    }

    private static TarArchiveInputStream report(boolean passed) {
        var xml = new StringBuilder("<testsuites><testsuite name=\"pytest\">");
        for (String name : List.of("test_short_trip", "test_cap", "test_negative")) {
            xml.append("<testcase classname=\"behavior.test_exercise\" name=\"").append(name).append("\">");
            if (!passed) {
                xml.append("<failure message=\"NotImplementedError\">NotImplementedError</failure>");
            }
            xml.append("</testcase>");
        }
        xml.append("</testsuite></testsuites>");
        return new TarArchiveInputStream(WorkspaceArchive.buildWorkspaceTarStream(Map.of("results.xml", xml.toString()), Map.of()));
    }

    @Test
    void missingAdditionalImageLeavesThePrimarySandboxAlone() {
        when(sandbox.resolveImage("python:1")).thenThrow(new IllegalStateException("Image unavailable"));
        assertThat(adapter.prepareImage(false)).isNull();
        verifyNoInteractions(environment, clients);
    }

    @Test
    void unsuitableImageIsNeverAdvertised() {
        when(sandbox.forExecution(any())).thenReturn(environment);
        when(environment.createSession()).thenReturn("qualification");
        when(environment.exec(eq("qualification"), any(), any(String[].class))).thenReturn(new SandboxExecResultDTO(127, "", "pytest unavailable", false));
        assertThatThrownBy(() -> adapter.prepareImage(true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("pytest unavailable");
        verify(environment).destroySession("qualification");
        verifyNoInteractions(clients);
    }

    @Test
    void cancellationAndUnqualifiedAssignmentsNeverStartTheSandboxOrModel() throws IOException {
        var assignment = PythonFixture.assignment(IMAGE);
        var cancelled = adapter.generate(assignment, () -> true, mock(), mock());
        assertThat(cancelled.terminationReason()).isEqualTo("CANCELLED");
        var python = GenerationToolchain.PYTHON_PYTEST;
        for (var unsupported : List.of(new ExerciseBrief("Title", "name", "assignment", "", "brief", ExerciseBrief.Mode.GENERATE),
                new ExerciseBrief("Title", "name", "assignment", "", "brief", ExerciseBrief.Mode.GENERATE, python),
                new ExerciseBrief("Title", "name", "assignment", "", "brief", ExerciseBrief.Mode.ADAPT, null, python, GenerationBuildTool.PYTEST),
                new ExerciseBrief("Title", "name", "other", "", "brief", ExerciseBrief.Mode.GENERATE, null, python, GenerationBuildTool.PYTEST))) {
            var invalid = new GenerationAssignment(assignment.identity(), unsupported, assignment.parameters(), new WorkspaceSnapshot(List.of()), assignment.authoringDeadline(),
                    IMAGE, assignment.gradingContext());
            assertThatThrownBy(() -> adapter.generate(invalid, () -> false, mock(), mock())).isInstanceOf(IllegalArgumentException.class);
        }
        verifyNoInteractions(sandbox, clients);
    }

    @Test
    void generatedTaskReferencesResolveAgainstTheObservedActiveTestNames() throws IOException {
        var draft = PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, PythonFixture.TESTS);
        var statement = draft.snapshot().files().stream().filter(file -> file.path().equals("problem-statement.md")).findFirst().orElseThrow();
        var exercise = new ProgrammingExercise();
        exercise.setId(1L);
        exercise.setProblemStatement(new String(statement.content(), StandardCharsets.UTF_8));
        var testCases = mock(ProgrammingExerciseTestCaseRepository.class);
        var taskService = new ProgrammingExerciseTaskService(mock(), testCases);
        assertThat(taskService.findUnresolvedTaskTestReferences(exercise)).containsExactly("test_short_trip", "test_cap", "test_negative");
        var active = new HashSet<ProgrammingExerciseTestCase>();
        for (String name : draft.tests()) {
            var test = new ProgrammingExerciseTestCase();
            test.setId(active.size() + 1L);
            test.setTestName(name);
            test.setActive(true);
            active.add(test);
        }
        when(testCases.findByExerciseIdAndActive(1L, true)).thenReturn(active);
        assertThat(taskService.findUnresolvedTaskTestReferences(exercise)).isEmpty();
    }

    @Test
    void authoringChecksRejectUnboundDuplicateAndUnownedContent() {
        for (String tests : List.of(PythonFixture.TESTS.replace("test_cap", "test_other"), PythonFixture.TESTS.replace("test_cap", "test_short_trip"), "def nonsense(): pass")) {
            assertThatThrownBy(() -> PythonFixture.draft(PythonFixture.SOLUTION, PythonFixture.STARTER, tests)).isInstanceOf(IllegalArgumentException.class);
        }
        for (String path : List.of("tests/pytest.ini", "tests/conftest.py", "tests/behavior/__init__.py", "template/src/main.py")) {
            var seed = new WorkspaceSnapshot(List.of(new WorkspaceFile(path, "unexpected".getBytes(StandardCharsets.UTF_8), false)));
            assertThatThrownBy(() -> PythonDraft.scaffolding(seed)).isInstanceOf(IllegalArgumentException.class);
        }
        var module = new PythonDraft.Module("../other", PythonFixture.SOLUTION, PythonFixture.STARTER);
        assertThatThrownBy(() -> PythonDraft.create(List.of(), PythonFixture.INTRO, PythonFixture.TASKS, List.of(module), PythonFixture.TESTS))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidReportsDoNotQualifyEitherPerspective() {
        String test = "<testcase classname=\"behavior.test_exercise\" name=\"test_cap\"/>";
        for (String cases : List.of(test + test, test.replace("test_cap", "test_other"), test.replace("behavior.", "other."), test.replace("/>", "><skipped/></testcase>"),
                test.replace("/>", "><error/></testcase>"))) {
            String xml = "<testsuite name=\"pytest\">" + cases + "</testsuite>";
            assertThatThrownBy(() -> DraftVerifier.checkReport(xml, Set.of("test_cap"), true, GenerationBuildTool.PYTEST)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
