package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport.Kind;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult.TestFailureEvidence;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopRunner;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderFailureCooldown;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.WorkerUsageRecorder;

class StructuredDraftReviewTest {

    private static final String PROBE = """
            {"issues":[],"examples":[{"name":"test_interior","input":"assignment.tickets.fare(2)","expected":"4"}],
            "path":"solution/tickets.py","line":4,"replacement":"return min(12, 3 * stops)"}
            """;

    private static final List<TestFailureEvidence> DIFFERENT = List.of(new TestFailureEvidence("test_interior", "assert 6 == 4"));

    private final DraftVerifier verifier = mock();

    private final ChatModel model = mock();

    private final PythonAuthoringTools author = new PythonAuthoringTools(List.of(), verifier, mock());

    private final WorkerUsageRecorder usage = new WorkerUsageRecorder(100_000, 0.5, ignored -> {
    });

    @BeforeEach
    void prepare() {
        when(verifier.verify(any())).thenReturn(new VerificationResult(true, true, true, 3, List.of()));
        author.submit(PythonFixture.INTRO, PythonFixture.TASKS, List.of(new PythonDraft.Module("tickets", PythonFixture.SOLUTION, PythonFixture.STARTER)), PythonFixture.TESTS);
        assertThat(author.verification().mechanicallyVerified()).isTrue();
    }

    private GenerationOutput review() throws IOException {
        return reviewWithContext(128_000);
    }

    private GenerationOutput reviewWithContext(int tokens) throws IOException {
        var runner = new AgentLoopRunner(List.of(model), tokens, Duration.ofMinutes(5), ProviderFailureCooldown.disabled());
        var parameters = PythonFixture.assignment("sha256:" + "a".repeat(64)).parameters();
        var review = new StructuredDraftReview(runner, parameters, usage, () -> false, mock(), verifier, PythonFixture.INTRO);
        var result = review.review(PythonFixture.INTRO, GenerationBuildTool.PYTEST, author);
        assertThat(result.candidate()).isEqualTo(author.candidate());
        assertThat(result.verifiedDigest()).isEqualTo(author.candidate().sha256());
        return result;
    }

    @Test
    void reportsConflictingAnswerWithoutTreatingTheReviewerAsTheAuthority() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.toolCall("independent", PROBE));
        when(verifier.review(any())).thenReturn(DIFFERENT);
        var result = review();
        assertThat(result.review().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
            assertThat(finding.requirement()).contains("fare(2)");
        });
        assertThat(result.usage().modelCalls()).isOne();
    }

    @Test
    void recognizesAFaultAlreadyDetectedByTheSuite() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.toolCall("independent", PROBE));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of(new TestFailureEvidence("test_short_trip", "assert 9 == 6")));
        var result = review();
        assertThat(result.review().findings()).isEmpty();
        assertThat(result.terminationReason()).isEqualTo("CONVERGED");
    }

    @Test
    void preservesContractFindingsWhenExecutableExamplesAreInconclusive() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.toolCall("independent", PROBE.replace("[]", """
                [{"problem":"OMISSION","quote":"tram fare","correction":"No fare calculation."},
                 {"problem":"STARTER","quote":"invented sentence","correction":"Unsupported claim."}]""")));
        when(verifier.review(any())).thenReturn(List.of());
        assertThat(review().review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.UNCOVERED_REQUIREMENT, Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "false,\"expected\":\"4\",\"alongside\":\"test_cap\"", "true,\"expected\":\"5\",\"alongside\":\"test_cap\"",
            "true,\"expected\":\"4\",\"alongside\":\"unknown\"" })
    void declinesUnconfirmedExamples(String answer) throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.toolCall("independent", PROBE), PythonFixture.toolCall("confirm", "{\"approved\":" + answer + "}"));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of());
        var result = review();
        assertThat(result.review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        assertThat(result.usage().modelCalls()).isEqualTo(2);
    }

    @Test
    void failedProbeIsNotEvidenceThatTheTestsCatchTheFault() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.toolCall("independent", PROBE));
        when(verifier.review(any())).thenThrow(new IOException("build output"));
        var result = review();
        assertThat(result.review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        assertThat(result.terminationReason()).isEqualTo("REVIEW_UNAVAILABLE");
    }

    @Test
    void anInsufficientContextRetainsTheVerifiedDraftAndAccounting() throws IOException {
        var result = reviewWithContext(256);
        assertThat(result.terminationReason()).isEqualTo("REVIEW_UNAVAILABLE");
        assertThat(result.accountingState()).isEqualTo(GenerationOutput.AccountingState.COMPLETE);
        verify(model, never()).call(any(Prompt.class));
    }

    @Test
    void respectsTheSharedTurnBudget() throws IOException {
        usage.recordTurn();
        usage.recordTurn();
        usage.recordTurn();
        assertThat(review().review().findings()).containsExactly(SpecFidelityReport.MANUAL_REVIEW);
        verify(model, never()).call(any(Prompt.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "2", "fare(2)", "tickets.fare(2)", "assignment.tickets.fare(2)" })
    void resolvesAShortExampleAgainstTheOnlyDefinedFunction(String input) {
        var example = new ReviewProbe.Example("test_extra", input, "4");
        var probe = new ReviewProbe(List.of(example), "tickets.py", 4, "return min(12, 3 * stops)");
        var resolved = probe.resolve(author.draft(), GenerationBuildTool.PYTEST);
        assertThat(resolved.path()).isEqualTo("solution/tickets.py");
        assertThat(resolved.examples().getFirst().input()).isEqualTo("assignment.tickets.fare(2)");
    }

    @Test
    void rejectsDuplicateNamesNonSolutionAndMissingLines() {
        var example = new ReviewProbe.Example("test_single", "assignment.tickets.fare(1)", "2");
        assertThatThrownBy(() -> new ReviewProbe(List.of(example, example), "solution/tickets.py", 1, "y")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReviewProbe(List.of(example), "template/tickets.py", 1, "y").changeSolution(author.draft())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReviewProbe(List.of(example), "solution/tickets.py", 50, "0").changeSolution(author.draft())).isInstanceOf(IllegalArgumentException.class);
        assertThat(new ReviewProbe.Example("test_single", "assignment.tickets.fare(f())", "2").canAdd(GenerationBuildTool.PYTEST)).isFalse();
        assertThat(new ReviewProbe.Example("test_single", "Assignment.double (-1)", "-2").canAdd(GenerationBuildTool.DUNE)).isTrue();
    }
}
