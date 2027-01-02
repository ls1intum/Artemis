package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.aiworker.api.LlmChatOptions;
import de.tum.cit.aet.artemis.hyperion.protocol.ConfirmedExample;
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
            {"issues":[],"coverage":[],"examples":[{"name":"test_interior","input":"assignment.tickets.fare(2)","expected":"4"}],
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
        if (!result.terminationReason().equals("CONVERGED")) {
            assertThat(result.candidate()).isEqualTo(author.candidate());
        }
        assertThat(result.verifiedDigest()).isEqualTo(result.candidate().sha256());
        return result;
    }

    @Test
    void verifiesExamplesInATemporarySuiteAndRejectsMismatchesOrIncompleteEvidence() throws IOException {
        var tool = GenerationBuildTool.PYTEST;
        author.requireExamples(ConfirmedExample.parse("@example tickets.fare(2) => 4\n@example tickets.fare(3) => 6", tool), tool);
        var original = author.draft();
        var temporary = ReviewProbe.withExamples(original, author, author.instructorExamples());
        assertThat(temporary.tests()).containsExactlyInAnyOrder("test_instructor_1", "test_instructor_2");
        assertThat(original.tests()).doesNotContain("test_instructor_1", "test_instructor_2");
        assertThat(new String(author.reviewTests(author.instructorExamples()).content(), StandardCharsets.UTF_8)).contains("result = assignment.tickets.fare(2)",
                "assert not isinstance(result, bool) and result == 4");
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(List.of(new TestFailureEvidence("test_instructor_2", "wrong answer"))).thenThrow(new IOException());

        var success = author.verifyCandidate(original);
        assertThat(success.verifiedExamples()).isEqualTo(2);
        assertThat(success.testCount()).isEqualTo(3);
        var failure = author.verifyCandidate(original);
        assertThat(failure.mechanicallyVerified()).isFalse();
        assertThat(failure.report()).contains("tickets.fare(3) => 6");
        var missing = author.verifyCandidate(original);
        assertThat(missing.mechanicallyVerified()).isFalse();
        assertThat(missing.report()).contains("Could not run");
    }

    @Test
    void rendersCExamplesAsDataAndQualifiesOcamlAndPythonFunctions() {
        var c = new CAuthoringTools(List.of(), verifier, mock(), new JsonMapper());
        c.requireExamples(ConfirmedExample.parse("@example 2 3 => total is 5", GenerationBuildTool.GCC), GenerationBuildTool.GCC);
        assertThat(new String(c.reviewTests(c.instructorExamples()).content(), StandardCharsets.UTF_8)).contains("\"input\":\"2 3\"", "\"expected\":\"total is 5\"");
        var ocaml = new OcamlAuthoringTools(List.of(), verifier, mock());
        ocaml.requireExamples(ConfirmedExample.parse("@example fare 2 (-3) => 0", GenerationBuildTool.DUNE), GenerationBuildTool.DUNE);
        assertThat(new String(ocaml.reviewTests(ocaml.instructorExamples()).content(), StandardCharsets.UTF_8)).contains("Assignment.fare 2 (-3)) (0)");
        author.requireExamples(ConfirmedExample.parse("@example tickets.valid(0) => false", GenerationBuildTool.PYTEST), GenerationBuildTool.PYTEST);
        assertThat(new String(author.reviewTests(author.instructorExamples()).content(), StandardCharsets.UTF_8)).contains("result = assignment.tickets.valid(0)",
                "assert result is False");
    }

    @Test
    void checksTheSameFaultAgainstTheConfirmedCases() throws IOException {
        author.requireExamples(ConfirmedExample.parse("@example tickets.fare(3) => 6", GenerationBuildTool.PYTEST), GenerationBuildTool.PYTEST);
        var proposed = new ReviewProbe.Example("test_proposed", "assignment.tickets.fare(0)", "0");
        var probe = new ReviewProbe(List.of(proposed), "solution/tickets.py", 4, "return min(12, 3 * stops)");
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(List.of(new TestFailureEvidence("test_instructor_1", "wrong answer"))).thenReturn(List.of());
        var evidence = probe.evaluate(author, verifier);
        assertThat(evidence.result()).isEqualTo(ReviewProbe.Result.SURVIVED);
        assertThat(evidence.example().input()).isEqualTo("assignment.tickets.fare(3)");
    }

    @Test
    void reportsConflictingAnswerWithoutTreatingTheReviewerAsTheAuthority() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", "```json\n" + PROBE + "```"));
        when(verifier.review(any())).thenReturn(DIFFERENT);
        var result = review();
        assertThat(result.review().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
            assertThat(finding.requirement()).contains("fare(2)");
        });
        assertThat(result.usage().modelCalls()).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = { "[]", "[{\"name\":\"test_pair\",\"input\":[2,3],\"expected\":\"5\"}]", "[{\"name\":\"!\",\"input\":\"2\",\"expected\":\"4\"}]" })
    void preservesQuotedFindingsWhenTheExecutableCheckIsMalformed(String examples) throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", """
                {"issues":[{"problem":"OMISSION","quote":"tram fare","correction":"No fare calculation."}],
                "coverage":[],"examples":%s,"path":"solution/tickets.py","line":4,"replacement":"return 0"}
                """.formatted(examples)));
        var result = review();
        assertThat(result.review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.UNCOVERED_REQUIREMENT, Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        assertThat(result.usage().modelCalls()).isOne();
        verify(verifier, never()).review(any());
    }

    @Test
    void cannotInferAnAllClearFromAMissingIssuesField() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE.replace("\"issues\":[],", "")));
        assertThat(review().review().hasBlockingFindings()).isTrue();
        verify(verifier, never()).review(any());
    }

    @Test
    void cannotApproveAProseReview() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", "The tests seem sufficient."));
        var result = review();
        assertThat(result.terminationReason()).isEqualTo("REVIEW_UNAVAILABLE");
        assertThat(result.review().hasBlockingFindings()).isTrue();
    }

    @Test
    void constrainsTheReviewAndFlagsAnUnrequestedGradedRequirement() throws IOException {
        when(model.call(any(Prompt.class))).thenAnswer(call -> {
            Prompt prompt = call.getArgument(0);
            assertThat(prompt.getUserMessage().getText()).contains("1 | \"def test_cap():\\n    assert fare(10) == 12",
                    "2 | \"def test_negative():\\n    with pytest.raises(ValueError):\\n        fare(-1)", "3 | \"def test_short_trip():\\n    assert fare(3) == 6");
            assertThat(((LlmChatOptions) prompt.getOptions()).getOutputSchema())
                    .containsSubsequence("\"issues\"", "\"INVENTED\"", "\"coverage\"", "\"path\"", "\"line\"", "\"replacement\"", "\"examples\"", "\"input\"", "\"expected\"")
                    .doesNotContain("int32");
            return PythonFixture.text("independent", PROBE.replaceFirst("\\[\\]", """
                    [{"problem":"INVENTED","quote":"Raise ValueError","correction":"No exception was requested."}]"""));
        });
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of(new TestFailureEvidence("test_short_trip", "assert 9 == 6")));
        var result = review();
        assertThat(result.review().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.INVENTED_REQUIREMENT);
            assertThat(finding.requirement()).isEqualTo("Raise ValueError");
        });
        assertThat(result.usage().modelCalls()).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = { "tram fare", "Require a bicycle" })
    void refusesToCallAnInstructorRequirementOrAnUnverifiableQuoteInvented(String quote) throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE.replaceFirst("\\[\\]", """
                [{"problem":"INVENTED","quote":"%s","correction":"Remove the extra task."}]""".formatted(quote))));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of(new TestFailureEvidence("test_short_trip", "assert 9 == 6")));
        var result = review();
        assertThat(result.review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, 0, 4 })
    void missingOrInventedTestEvidenceStillWarnsWhenTheGradingSuiteDetectsTheFault(int witness) throws IOException {
        var result = reviewCoverage("three stops", witness);
        assertThat(result.review().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.UNCOVERED_REQUIREMENT);
            assertThat(finding.requirement()).contains("three stops");
            assertThat(finding.detail()).doesNotContain("assert", "fare(");
        });
    }

    @Test
    void validCoverageGapSurvivesMalformedExampleInput() throws IOException {
        var malformed = PROBE.replace("\"coverage\":[]", "\"coverage\":[{\"quote\":\"three stops\",\"witness\":0}]").replace("\"assignment.tickets.fare(2)\"", "[2]");
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", malformed));
        assertThat(review().review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.UNCOVERED_REQUIREMENT, Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        verify(verifier, never()).review(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "\"coverage\":[{\"quote\":\"three stops\",\"witness\":[1]}],", "\"coverage\":[null,{}]," })
    void missingOrMalformedCoverageRequiresManualReviewButDoesNotSuppressTheProbe(String coverage) throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE.replace("\"coverage\":[],", coverage)));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of(new TestFailureEvidence("test_short_trip", "assert 9 == 6")));
        assertThat(review().review().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
            assertThat(finding.detail()).contains("test arguments");
        });
        verify(verifier, times(3)).review(any());
    }

    @Test
    void acceptsAnActualGradingAssertionForARequestedInput() throws IOException {
        assertThat(reviewCoverage("three stops", 3).review().findings()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "a free transfer", " " })
    void unsupportedQuoteStillRunsTheIndependentCheck(String quote) throws IOException {
        assertThat(reviewCoverage(quote, 0).review().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.kind()).isEqualTo(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
            assertThat(finding.detail()).contains("test arguments");
        });
        verify(verifier, times(3)).review(any());
    }

    private GenerationOutput reviewCoverage(String quote, int witness) throws IOException {
        String reply = PROBE.replace("\"coverage\":[]", """
                "coverage":[{"quote":"%s","witness":%d}]""".formatted(quote, witness));
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", reply));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of(new TestFailureEvidence("test_short_trip", "assert 9 == 6")));
        var result = review();
        assertThat(result.usage().modelCalls()).isOne();
        return result;
    }

    @Test
    void recognizesAFaultAlreadyDetectedByTheSuite() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of(new TestFailureEvidence("test_short_trip", "assert 9 == 6")));
        var result = review();
        assertThat(result.review().findings()).isEmpty();
        assertThat(result.terminationReason()).isEqualTo("CONVERGED");
    }

    @Test
    void preservesContractFindingsWhenExecutableExamplesAreInconclusive() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE.replaceFirst("\\[\\]", """
                [{"problem":"OMISSION","quote":"tram fare","correction":"No fare calculation."},
                 {"problem":"STARTER","quote":"invented sentence","correction":"Unsupported claim."}]""")));
        when(verifier.review(any())).thenReturn(List.of());
        assertThat(review().review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.UNCOVERED_REQUIREMENT, Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "false,\"expected\":\"4\",\"alongside\":\"test_cap\"", "true,\"expected\":\"5\",\"alongside\":\"test_cap\"",
            "true,\"expected\":\"4\",\"alongside\":\"unknown\"" })
    void declinesUnconfirmedExamples(String answer) throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE), PythonFixture.text("confirm", "{\"approved\":" + answer + "}"));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of());
        var result = review();
        assertThat(result.review().findings()).extracting(SpecFidelityReport.Finding::kind).containsExactly(Kind.EXECUTABLE_EVIDENCE_UNAVAILABLE);
        assertThat(result.usage().modelCalls()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void onlyPromotesAnExampleWhenTheNewSuiteCatchesTheFault(boolean caught) throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE), PythonFixture.text("confirm", """
                {"approved":true,"expected":"4","alongside":"test_short_trip"}
                """));
        when(verifier.review(any())).thenReturn(List.of()).thenReturn(DIFFERENT).thenReturn(List.of()).thenReturn(caught ? DIFFERENT : List.of());
        when(verifier.verify(any())).thenReturn(new VerificationResult(true, true, true, 4, List.of()));
        var result = review();
        assertThat(result.verification().testCount()).isEqualTo(caught ? 4 : 3);
        assertThat(result.review().hasBlockingFindings()).isEqualTo(!caught);
        assertThat(result.candidate().sha256().equals(author.candidate().sha256())).isEqualTo(!caught);
        assertThat(result.usage().modelCalls()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = { "template/tickets.py", "solution/missing.py", "tickets.py/other" })
    void aReviewNeverMutatesAnUnknownSourceOrStarter(String path) throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE.replace("solution/tickets.py", path)));
        assertThat(review().review().hasBlockingFindings()).isTrue();
        verify(verifier, never()).review(any());
    }

    @Test
    void rejectsUnknownCallsAndNonliteralAdditions() {
        var unknown = new ReviewProbe.Example("test_extra", "discount(4)", "0");
        var probe = new ReviewProbe(List.of(unknown), "tickets.py", 4, "return 0");
        assertThatThrownBy(() -> probe.resolve(author.draft(), GenerationBuildTool.PYTEST)).isInstanceOf(ReviewProbe.InvalidProbe.class);
        assertThatThrownBy(() -> author.reviewTests(List.of(unknown))).isInstanceOf(IllegalArgumentException.class);
        for (String invalid : List.of("assignment.fare(2)", "assignment../fare(2)")) {
            assertThatThrownBy(() -> author.reviewTests(List.of(new ReviewProbe.Example("test_valid", invalid, "0")))).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(new ReviewProbe.Example("test_extra", "assignment.tickets.fare(-1)", "fare(-1)").canAdd(GenerationBuildTool.PYTEST)).isFalse();
        assertThat(new ReviewProbe.Example("test_extra", "Assignment.double 1", "f 2").canAdd(GenerationBuildTool.DUNE)).isFalse();
        assertThat(new ReviewProbe.Example("test_extra", "print_endline x", "0").canAdd(GenerationBuildTool.DUNE)).isFalse();
    }

    @Test
    void failedProbeIsNotEvidenceThatTheTestsCatchTheFault() throws IOException {
        when(model.call(any(Prompt.class))).thenReturn(PythonFixture.text("independent", PROBE));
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
