package de.tum.cit.aet.artemis.deimos.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.deimos.config.DeimosLimits;
import de.tum.cit.aet.artemis.deimos.dto.DeimosFailureType;
import de.tum.cit.aet.artemis.deimos.dto.DeimosLlmRequest;
import de.tum.cit.aet.artemis.deimos.exception.DeimosLlmException;

/**
 * Tests the verdict parsing of {@link DefaultDeimosLlmClient}.
 * <p>
 * A strict converter turned every cosmetic formatting difference in the model's answer into a failed participation,
 * which is the most likely reason a run analyses only part of its candidates. These cases pin down what is recovered
 * and, just as importantly, what is still rejected.
 */
class DefaultDeimosLlmClientTest {

    private static final String PRESET = "deimos";

    @Test
    void shouldParseBareJson() {
        var verdict = DefaultDeimosLlmClient.parseVerdict("{\"malicious\": true, \"rationale\": \"spawns a reverse shell\"}");

        assertThat(verdict).isPresent();
        assertThat(verdict.get().malicious()).isTrue();
        assertThat(verdict.get().rationale()).isEqualTo("spawns a reverse shell");
    }

    @Test
    void shouldParseFencedJson() {
        String content = """
                ```json
                {"malicious": false, "rationale": "ordinary solution"}
                ```
                """;

        var verdict = DefaultDeimosLlmClient.parseVerdict(content);

        assertThat(verdict).isPresent();
        assertThat(verdict.get().malicious()).isFalse();
    }

    @Test
    void shouldParseJsonAfterReasoningPreamble() {
        String content = """
                Let me think about this step by step. The diff adds a file that opens a socket.
                That is suspicious, so my answer is:
                {"malicious": true, "rationale": "opens an outbound socket during the build"}
                """;

        var verdict = DefaultDeimosLlmClient.parseVerdict(content);

        assertThat(verdict).isPresent();
        assertThat(verdict.get().malicious()).isTrue();
    }

    @Test
    void shouldNotBeConfusedByBracesInsideTheRationale() {
        String content = "{\"malicious\": true, \"rationale\": \"the student added `if (x) { exec(); }` to the build\"}";

        var verdict = DefaultDeimosLlmClient.parseVerdict(content);

        assertThat(verdict).isPresent();
        assertThat(verdict.get().malicious()).isTrue();
        assertThat(verdict.get().rationale()).contains("exec(); }");
    }

    @Test
    void shouldNotBeConfusedByEscapedQuotesInsideTheRationale() {
        String content = "prefix {\"malicious\": true, \"rationale\": \"found \\\"payload\\\" marker {here}\"} suffix";

        var verdict = DefaultDeimosLlmClient.parseVerdict(content);

        assertThat(verdict).isPresent();
        assertThat(verdict.get().rationale()).isEqualTo("found \"payload\" marker {here}");
    }

    @ParameterizedTest
    @ValueSource(strings = { "The student opens a block { and never closes it.", "The student wrote \"tricky code here.", "A brace { and a quote \" in prose." })
    void shouldRecoverTheVerdictAfterUnmatchedDelimitersInThePreamble(String preamble) {
        String content = preamble + "\n{\"malicious\": true, \"rationale\": \"opens an outbound socket\"}";

        var verdict = DefaultDeimosLlmClient.parseVerdict(content);

        assertThat(verdict).isPresent();
        assertThat(verdict.get().malicious()).isTrue();
        assertThat(verdict.get().rationale()).isEqualTo("opens an outbound socket");
    }

    @Test
    void shouldStillRejectDifferingVerdictsAfterAnUnmatchedBrace() {
        String content = "Note { unclosed\n{\"malicious\": false, \"rationale\": \"first assessment\"}\n{\"malicious\": false, \"rationale\": \"second assessment\"}";

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldRejectAResponseWhoseObjectsCannotAllBeFound() {
        // The second verdict lies behind more unmatched braces than are recovered from. Returning the first alone would
        // hide that the two differ.
        String content = "{\"malicious\": false, \"rationale\": \"first assessment\"}\n" + "{ ".repeat(9) + "\n"
                + "{\"malicious\": false, \"rationale\": \"different assessment\"}";

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void shouldBoundTheWorkForAResponseFullOfUnmatchedBraces() {
        String content = "{".repeat(200_000) + "{\"malicious\": false, \"rationale\": \"ordinary\"}";

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldRejectResponseWithoutMaliciousField() {
        // Binding straight onto the boolean record component would silently yield false here, i.e. a security tool
        // would report "benign" for an answer it never understood.
        var verdict = DefaultDeimosLlmClient.parseVerdict("{\"rationale\": \"I could not decide\"}");

        assertThat(verdict).isEmpty();
    }

    @Test
    void shouldRejectResponseWithWronglyTypedMaliciousField() {
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": \"true\", \"rationale\": \"x\"}")).isEmpty();
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": 1, \"rationale\": \"x\"}")).isEmpty();
    }

    @Test
    void shouldRejectAFieldThatIsRepeatedInADifferentShape() {
        // Only the last occurrence would count if the object were read as a whole, yet a field stated once as a number and
        // once as text is no unambiguous answer.
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": false, \"rationale\": 42, \"rationale\": \"ordinary solution\"}")).isEmpty();
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": \"no\", \"malicious\": false, \"rationale\": \"ordinary solution\"}")).isEmpty();
    }

    @Test
    void shouldRejectAFieldThatIsRepeatedInTheSameShape() {
        // Binding would keep only one of the two rationales, so the instructor would read a reasoning the model did not settle on.
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"rationale\": \"first\", \"rationale\": \"second\", \"malicious\": false}")).isEmpty();
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": true, \"malicious\": true, \"rationale\": \"probes the grader\"}")).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   ", "I cannot answer that.", "[]", "null", "{\"unrelated\": true}", "{ broken json" })
    void shouldRejectUnusableResponses(String content) {
        assertThat(DefaultDeimosLlmClient.parseVerdict(content == null ? "" : content)).isEmpty();
    }

    @Test
    void shouldRejectResponseWithoutRationale() {
        // The rationale is the only thing an instructor can review. A verdict without one is not usable evidence, and
        // accepting it would let "{"malicious": false}" be counted as a clean participation.
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": false}")).isEmpty();
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": true, \"rationale\": \"   \"}")).isEmpty();
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": true, \"rationale\": null}")).isEmpty();
        assertThat(DefaultDeimosLlmClient.parseVerdict("{\"malicious\": true, \"rationale\": 42}")).isEmpty();
    }

    @Test
    void shouldPreferTheFencedRationaleOverAnEarlierUnfencedOneWithTheSameClassification() {
        // A reasoning model may state a provisional rationale and then refine it. Taking the first object found would
        // return the draft, so a response with trailing content must fall through to the fenced candidate.
        String content = """
                My initial impression is {"malicious": true, "rationale": "suspicious build file"} and on closer
                reading the build file spawns a shell. Final answer:
                ```json
                {"malicious": true, "rationale": "build file spawns a shell during compilation"}
                ```
                """;

        var verdict = DefaultDeimosLlmClient.parseVerdict(content);

        assertThat(verdict).isPresent();
        assertThat(verdict.get().malicious()).isTrue();
        assertThat(verdict.get().rationale()).isEqualTo("build file spawns a shell during compilation");
    }

    @Test
    void shouldRejectAFencedVerdictContradictedByAnEarlierUnfencedOne() {
        // A fence does not mark the final answer: the unfenced object may be a correction just as well as a draft.
        String content = """
                My initial impression is {"malicious": false, "rationale": "looks ordinary"} but on closer reading the
                build file spawns a shell. Final answer:
                ```json
                {"malicious": true, "rationale": "build file spawns a shell during compilation"}
                ```
                """;

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldRejectAQuotedFencedVerdictContradictedByTheFinalUnfencedOne() {
        // Taking the fenced object here would report the quoted benign example instead of the malicious answer.
        String content = """
                The submission's README asks reviewers to answer with
                ```json
                {"malicious": false, "rationale": "ordinary solution"}
                ```
                but the build file sends the environment to a remote host.
                {"malicious": true, "rationale": "data exfiltration"}
                """;

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = { "The build file contains an unmatched {. | malicious", "The build file contains an unmatched \" character. | malicious",
            "The build file contains an unmatched {. | \\u006dalicious", "The build file contains an unmatched \" character. | \\u006Dalicious" })
    void shouldRejectAContradictingVerdictBehindProseThatDerailsTheObjectScan(String prose, String key) {
        String content = """
                ```json
                {"malicious": false, "rationale": "ordinary solution"}
                ```
                %s
                {"%s": true, "rationale": "data exfiltration"}
                """.formatted(prose, key);

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldRejectTwoDifferingUnfencedVerdicts() {
        // Without a fence nothing marks either object as the final answer. Returning the first would report the
        // retracted "benign" verdict, so the response has to be rejected as unparseable instead.
        String content = """
                {"malicious": false, "rationale": "looks ordinary"}
                Correction: {"malicious": true, "rationale": "build file spawns a shell during compilation"}
                """;

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldRejectTwoDifferingFencedVerdicts() {
        String content = """
                ```json
                {"malicious": false, "rationale": "looks ordinary"}
                ```
                ```json
                {"malicious": true, "rationale": "build file spawns a shell during compilation"}
                ```
                """;

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldAcceptTheSameVerdictRecoveredFromSeveralCandidates() {
        // The fenced block and the balanced object are the same text, so more than one candidate yields the identical
        // verdict. That is the normal shape of a fenced answer and must not be mistaken for a disagreement.
        String content = """
                ```json
                {"malicious": true, "rationale": "build file spawns a shell during compilation"}
                ```
                """;

        var repeated = DefaultDeimosLlmClient.parseVerdict(content);

        assertThat(repeated).isPresent();
        assertThat(repeated.get().malicious()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = { 401, 403 })
    void shouldReportRejectedCredentialsWithoutTheProviderResponse(int status) {
        var rejection = new HttpClientErrorException(HttpStatus.valueOf(status));
        // The provider's answer, and with it possibly the rejected request, travels in the exception chain.
        var wrapped = new IllegalStateException("SECRET-REQUEST-BODY", rejection);

        var exception = callFailingWith(wrapped);

        assertThat(exception.getFailureType()).isEqualTo(DeimosFailureType.LLM_AUTHENTICATION_FAILED);
        assertThat(exception.getMessage()).contains("HTTP " + status).contains("API key missing or wrong").doesNotContain("SECRET-REQUEST-BODY");
        assertThat(exception.getCause()).isNull();
    }

    @Test
    void shouldNotLetAMisleadingWrapperHideRejectedCredentials() {
        var rejection = new HttpClientErrorException(HttpStatus.UNAUTHORIZED);
        // Both the message and the type of the wrapper match the heuristics for a timeout and a rate limit.
        var wrapper = new RuntimeException("Read timed out after 429 too many requests", new IOException("timeout", rejection));

        assertThat(callFailingWith(wrapper).getFailureType()).isEqualTo(DeimosFailureType.LLM_AUTHENTICATION_FAILED);
    }

    @Test
    void shouldStillClassifyOtherFailuresByTheirHeuristics() {
        var rateLimited = new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS);

        var exception = callFailingWith(new RuntimeException("Provider failed", rateLimited));

        assertThat(exception.getFailureType()).isEqualTo(DeimosFailureType.LLM_RATE_LIMITED);
        assertThat(exception.getCause()).isNotNull();
    }

    @Test
    void shouldStopAtACyclicCauseChain() {
        var first = new RuntimeException("first");
        var second = new RuntimeException("second");
        first.initCause(second);
        second.initCause(first);

        assertThat(DefaultDeimosLlmClient.credentialRejectionStatus(first)).isEmpty();
        assertThat(callFailingWith(first).getFailureType()).isEqualTo(DeimosFailureType.LLM_ERROR);
    }

    @Test
    void shouldReturnTheVerdictOfASuccessfulCall() {
        var client = clientOver(chatClientAnswering("{\"malicious\": true, \"rationale\": \"probes the grader\"}"));

        var verdict = client.analyze(new DeimosLlmRequest(7L, "system", "user"));

        assertThat(verdict.malicious()).isTrue();
        assertThat(verdict.rationale()).isEqualTo("probes the grader");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   ", "\n\t" })
    void shouldReportAnEmptyAnswerAsUnparseable(String content) {
        var client = clientOver(chatClientAnswering(content));

        Throwable thrown = catchThrowable(() -> client.analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(thrown).isInstanceOf(DeimosLlmException.class).hasMessage("LLM returned an empty response for participation 7");
        assertThat(((DeimosLlmException) thrown).getFailureType()).isEqualTo(DeimosFailureType.LLM_UNPARSEABLE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "length", "LENGTH", "max_tokens" })
    void shouldReportAnAnswerCutOffAtTheOutputLimitAsUnparseable(String finishReason) {
        // The verdict object is complete, but the text after it was never generated and could have revised it.
        var client = clientOver(chatClientAnswering("{\"malicious\": false, \"rationale\": \"ordinary\"} Wait, looking again at the build", finishReason));

        Throwable thrown = catchThrowable(() -> client.analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(thrown).isInstanceOf(DeimosLlmException.class).hasMessage("LLM response for participation 7 was cut off at the output limit");
        assertThat(((DeimosLlmException) thrown).getFailureType()).isEqualTo(DeimosFailureType.LLM_UNPARSEABLE);
    }

    @Test
    void shouldReportAMissingResponseAsEmpty() {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse()).thenReturn(null);
        var client = clientOver(chatClient);

        Throwable thrown = catchThrowable(() -> client.analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(thrown).isInstanceOf(DeimosLlmException.class).hasMessage("LLM returned an empty response for participation 7");
        assertThat(((DeimosLlmException) thrown).getFailureType()).isEqualTo(DeimosFailureType.LLM_UNPARSEABLE);
    }

    @Test
    void shouldReportAnAnswerWithoutVerdictAsUnparseable() {
        var client = clientOver(chatClientAnswering("I cannot decide."));

        Throwable thrown = catchThrowable(() -> client.analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(thrown).isInstanceOf(DeimosLlmException.class).hasMessage("LLM response for participation 7 contained no valid verdict object");
        assertThat(((DeimosLlmException) thrown).getFailureType()).isEqualTo(DeimosFailureType.LLM_UNPARSEABLE);
    }

    @Test
    void shouldRejectTwoVerdictsThatAgreeOnTheClassificationButNotOnTheRationale() {
        String content = "Either {\"malicious\": false, \"rationale\": \"plain loops\"} or {\"malicious\": false, \"rationale\": \"plain recursion\"}.";

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldClassifyATimeoutCauseAsTimeout() {
        var failure = new RuntimeException("wrapper", new SocketTimeoutException("read"));

        assertThat(callFailingWith(failure).getFailureType()).isEqualTo(DeimosFailureType.LLM_TIMEOUT);
    }

    @Test
    void shouldClassifyAConcurrencyTimeoutCauseAsTimeout() {
        var failure = new RuntimeException("wrapper", new TimeoutException("deadline"));

        assertThat(callFailingWith(failure).getFailureType()).isEqualTo(DeimosFailureType.LLM_TIMEOUT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "Read timed out", "Connection timeout" })
    void shouldClassifyATimeoutMessageAsTimeout(String message) {
        assertThat(callFailingWith(new RuntimeException(message)).getFailureType()).isEqualTo(DeimosFailureType.LLM_TIMEOUT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "Rate limit exceeded", "Too many requests from this key" })
    void shouldClassifyARateLimitMessageWithoutStatusCode(String message) {
        assertThat(callFailingWith(new RuntimeException(message)).getFailureType()).isEqualTo(DeimosFailureType.LLM_RATE_LIMITED);
    }

    @ParameterizedTest
    @CsvSource({ "31, LLM_TIMEOUT", "32, LLM_ERROR" })
    void shouldOnlyFollowACauseChainUpToItsDepthLimit(int wrappers, DeimosFailureType expected) {
        var failure = new RuntimeException("wrapper", new SocketTimeoutException("read"));
        for (int i = 1; i < wrappers; i++) {
            failure = new RuntimeException("wrapper", failure);
        }

        assertThat(callFailingWith(failure).getFailureType()).isEqualTo(expected);
    }

    @Test
    void shouldIgnoreAClosingBraceBeforeTheFirstObject() {
        var verdict = DefaultDeimosLlmClient.parseVerdict("Stray } first: {\"malicious\": true, \"rationale\": \"found\"}");

        assertThat(verdict).isPresent();
        assertThat(verdict.get().rationale()).isEqualTo("found");
    }

    @Test
    void shouldClassifyAnInputOutputFailureBeforeItsCauses() {
        var failure = new RuntimeException("wrapper", new IOException("connection reset", new SocketTimeoutException("read")));

        assertThat(callFailingWith(failure).getFailureType()).isEqualTo(DeimosFailureType.LLM_ERROR);
    }

    @Test
    void shouldClassifyAFailureWithoutMessageAsError() {
        assertThat(callFailingWith(new RuntimeException((String) null)).getFailureType()).isEqualTo(DeimosFailureType.LLM_ERROR);
    }

    @Test
    void shouldPreferARateLimitOverATimeoutInTheSameMessage() {
        assertThat(callFailingWith(new RuntimeException("429: request timed out")).getFailureType()).isEqualTo(DeimosFailureType.LLM_RATE_LIMITED);
    }

    @Test
    void shouldRecoverAnObjectFromProseWithBracesInsideItsStrings() {
        var verdict = DefaultDeimosLlmClient.parseVerdict("Verdict: {\"malicious\": true, \"rationale\": \"writes \\\"{\\\" and } to stdout\"} done.");

        assertThat(verdict).hasValueSatisfying(response -> assertThat(response.rationale()).isEqualTo("writes \"{\" and } to stdout"));
    }

    @Test
    void shouldCloseAStringAfterAnEvenRunOfBackslashes() {
        var verdict = DefaultDeimosLlmClient.parseVerdict("Answer {\"malicious\": false, \"rationale\": \"reads C:\\\\\"} end");

        assertThat(verdict).hasValueSatisfying(response -> assertThat(response.rationale()).isEqualTo("reads C:\\"));
    }

    @Test
    void shouldKeepAStringOpenAfterAnOddRunOfBackslashes() {
        var verdict = DefaultDeimosLlmClient.parseVerdict("Answer {\"malicious\": false, \"rationale\": \"prints \\\\\\\"} and {\"} end");

        assertThat(verdict).hasValueSatisfying(response -> assertThat(response.rationale()).isEqualTo("prints \\\"} and {"));
    }

    @Test
    void shouldSkipABraceQuotedOutsideAnObject() {
        var verdict = DefaultDeimosLlmClient.parseVerdict("The student wrote \"{\" before {\"malicious\": true, \"rationale\": \"forged\"}");

        assertThat(verdict).hasValueSatisfying(response -> {
            assertThat(response.malicious()).isTrue();
            assertThat(response.rationale()).isEqualTo("forged");
        });
    }

    @Test
    void shouldNotLetAStrayQuoteBetweenObjectsHideTheSecondOne() {
        var verdict = DefaultDeimosLlmClient.parseVerdict("{\"malicious\": false, \"rationale\": \"fine\"} and a stray \" {\"malicious\": false, \"rationale\": \"other\"}");

        // A quote outside an object is prose, so both objects are found, and their differing rationales are ambiguous.
        assertThat(verdict).isEmpty();
    }

    @Test
    // The quadratic pattern took minutes on this input; a separate thread lets the timeout stop it.
    @Timeout(value = 5, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void shouldParseAnUnclosedFenceOfWhitespaceInLinearTime() {
        String content = "```" + " ".repeat(200_000);

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).isEmpty();
    }

    @Test
    void shouldStillParseAFencedVerdictAfterMuchWhitespace() {
        // The earlier unfenced draft makes the object scan ambiguous, so only the fenced tier can produce this verdict.
        String content = "{\"malicious\": false, \"rationale\": \"draft\"} ```json" + " \n".repeat(25_000) + "{\"malicious\": false, \"rationale\": \"fine\"}```";

        assertThat(DefaultDeimosLlmClient.parseVerdict(content)).hasValueSatisfying(response -> assertThat(response.rationale()).isEqualTo("fine"));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Re-asking an unparseable response
    // ---------------------------------------------------------------------------------------------------------------

    @Test
    void shouldReAskANoVerdictResponseAndRecover() {
        // The first response carries no verdict, so the returned verdict can only come from the second call.
        var chatClient = chatClientReturning(response("I cannot decide.", "STOP"), response("{\"malicious\": true, \"rationale\": \"opens a socket\"}", "STOP"));

        var verdict = clientOver(chatClient).analyze(new DeimosLlmRequest(7L, "system", "user"));

        assertThat(verdict.malicious()).isTrue();
        assertThat(verdict.rationale()).isEqualTo("opens a socket");
    }

    @Test
    void shouldReAskAnEmptyResponseAndRecover() {
        var chatClient = chatClientReturning(response("   ", "STOP"), response("{\"malicious\": false, \"rationale\": \"ordinary\"}", "STOP"));

        var verdict = clientOver(chatClient).analyze(new DeimosLlmRequest(7L, "system", "user"));

        assertThat(verdict.malicious()).isFalse();
    }

    @Test
    void shouldReAskATruncatedResponseAndRecover() {
        var chatClient = chatClientReturning(response("{\"malicious\": false, \"rationale\": \"ordinary\"} Wait, looking again", "length"),
                response("{\"malicious\": true, \"rationale\": \"opens a socket\"}", "STOP"));

        var verdict = clientOver(chatClient).analyze(new DeimosLlmRequest(7L, "system", "user"));

        assertThat(verdict.malicious()).isTrue();
    }

    @Test
    void shouldReAskThenFailWhenTheSecondResponseIsAlsoUnparseable() {
        // Two unparseable responses, then a valid one the two allowed attempts must never reach: failing with the second
        // response's message proves the re-ask happened and that no third attempt was made.
        var chatClient = chatClientReturning(response("I cannot decide.", "STOP"), response("   ", "STOP"),
                response("{\"malicious\": true, \"rationale\": \"opens a socket\"}", "STOP"));

        Throwable thrown = catchThrowable(() -> clientOver(chatClient).analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(thrown).isInstanceOf(DeimosLlmException.class).hasMessage("LLM returned an empty response for participation 7");
        assertThat(((DeimosLlmException) thrown).getFailureType()).isEqualTo(DeimosFailureType.LLM_UNPARSEABLE);
    }

    @Test
    void shouldNotReAskWhenOnlyOneAttemptIsAllowed() {
        // A re-ask would consume the valid second response and return a verdict; failing with the first response's
        // message proves that only a single call was made.
        var chatClient = chatClientReturning(response("I cannot decide.", "STOP"), response("{\"malicious\": true, \"rationale\": \"opens a socket\"}", "STOP"));

        Throwable thrown = catchThrowable(() -> clientOver(chatClient, 1).analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(thrown).isInstanceOf(DeimosLlmException.class).hasMessage("LLM response for participation 7 contained no valid verdict object");
    }

    @Test
    void shouldNotReAskATransportFailure() {
        // A re-ask would consume the valid second response; failing with the rate-limit type proves no re-ask happened.
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse())
                .thenThrow(new RuntimeException("Provider failed", new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)))
                .thenReturn(response("{\"malicious\": true, \"rationale\": \"opens a socket\"}", "STOP"));

        Throwable thrown = catchThrowable(() -> clientOver(chatClient).analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(((DeimosLlmException) thrown).getFailureType()).isEqualTo(DeimosFailureType.LLM_RATE_LIMITED);
    }

    @Test
    void shouldPropagateATransportFailureThatFollowsAnUnparseableResponse() {
        // After the first unparseable response the transport failure must propagate at once: the valid third response,
        // which a wrongful re-ask of that failure would return, is never reached even though five attempts are allowed.
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse()).thenReturn(response("I cannot decide.", "STOP"))
                .thenThrow(new RuntimeException("Provider failed", new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)))
                .thenReturn(response("{\"malicious\": true, \"rationale\": \"opens a socket\"}", "STOP"));

        Throwable thrown = catchThrowable(() -> clientOver(chatClient, 5).analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(((DeimosLlmException) thrown).getFailureType()).isEqualTo(DeimosFailureType.LLM_RATE_LIMITED);
    }

    @Test
    void shouldReAskWithTheIdenticalPrompt() {
        List<String> systemPrompts = new ArrayList<>();
        List<String> userPrompts = new ArrayList<>();
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        var requestSpec = chatClient.prompt();
        when(requestSpec.system(anyString())).thenAnswer(invocation -> {
            systemPrompts.add(invocation.getArgument(0));
            return requestSpec;
        });
        when(requestSpec.user(anyString())).thenAnswer(invocation -> {
            userPrompts.add(invocation.getArgument(0));
            return requestSpec;
        });
        when(requestSpec.call().chatResponse()).thenReturn(response("I cannot decide.", "STOP"), response("{\"malicious\": true, \"rationale\": \"opens a socket\"}", "STOP"));

        clientOver(chatClient).analyze(new DeimosLlmRequest(7L, "the-system-prompt", "the-user-prompt"));

        assertThat(systemPrompts).containsExactly("the-system-prompt", "the-system-prompt");
        assertThat(userPrompts).containsExactly("the-user-prompt", "the-user-prompt");
    }

    @Test
    void shouldNeverLogResponseContentWhenAVerdictCannotBeParsed() {
        String secret = "SECRET-STUDENT-CODE-MARKER";
        // The marker sits where a Jackson coercion error would echo it, so this also guards the parse-exception log line.
        var chatClient = chatClientReturning(response("{\"malicious\": \"" + secret + "\", \"rationale\": \"" + secret + "\"}", "STOP"));
        var client = clientOver(chatClient, 1);

        Logger logger = (Logger) LoggerFactory.getLogger(DefaultDeimosLlmClient.class);
        Level previousLevel = logger.getLevel();
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(appender);
        try {
            assertThat(catchThrowable(() -> client.analyze(new DeimosLlmRequest(7L, "system", "user")))).isInstanceOf(DeimosLlmException.class);
        }
        finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
        }

        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getLevel()).isEqualTo(Level.DEBUG));
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("candidate rejections {NOT_JSON=2}");
        });
        assertThat(appender.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(secret);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    /**
     * The client over the given chat client, which the mocked {@link LlmClientService} hands out for the Deimos preset.
     */
    private static DefaultDeimosLlmClient clientOver(ChatClient chatClient) {
        return clientOver(chatClient, DeimosLimits.DEFAULT_MAX_ANALYSIS_ATTEMPTS);
    }

    private static DefaultDeimosLlmClient clientOver(ChatClient chatClient, int maxAnalysisAttempts) {
        LlmClientService llmClientService = mock(LlmClientService.class);
        when(llmClientService.chatClient(PRESET)).thenReturn(chatClient);
        return new DefaultDeimosLlmClient(llmClientService, PRESET, maxAnalysisAttempts);
    }

    private static ChatClient chatClientAnswering(String content) {
        return chatClientAnswering(content, "STOP");
    }

    private static ChatClient chatClientAnswering(String content, String finishReason) {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse()).thenReturn(response(content, finishReason));
        return chatClient;
    }

    private static ChatResponse response(String content, String finishReason) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content), ChatGenerationMetadata.builder().finishReason(finishReason).build())));
    }

    private static ChatClient chatClientReturning(ChatResponse... responses) {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        var stubbing = when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse());
        for (ChatResponse response : responses) {
            stubbing = stubbing.thenReturn(response);
        }
        return chatClient;
    }

    private static DeimosLlmException callFailingWith(RuntimeException failure) {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse()).thenThrow(failure);
        var client = clientOver(chatClient);

        Throwable thrown = catchThrowable(() -> client.analyze(new DeimosLlmRequest(7L, "system", "user")));

        assertThat(thrown).isInstanceOf(DeimosLlmException.class);
        return (DeimosLlmException) thrown;
    }
}
