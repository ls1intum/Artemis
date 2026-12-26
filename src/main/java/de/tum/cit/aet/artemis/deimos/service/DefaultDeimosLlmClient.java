package de.tum.cit.aet.artemis.deimos.service;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.deimos.config.DeimosEnabled;
import de.tum.cit.aet.artemis.deimos.config.DeimosLimits;
import de.tum.cit.aet.artemis.deimos.config.DeimosLlmConfiguration;
import de.tum.cit.aet.artemis.deimos.dto.DeimosFailureType;
import de.tum.cit.aet.artemis.deimos.dto.DeimosLlmRequest;
import de.tum.cit.aet.artemis.deimos.dto.DeimosLlmResponse;
import de.tum.cit.aet.artemis.deimos.exception.DeimosLlmException;

/**
 * Calls the {@link ChatClient} of the Deimos LLM preset and turns its answer into a {@link DeimosLlmResponse}.
 * <p>
 * The raw assistant text is parsed here rather than through Spring AI's {@code responseEntity(...)} converter. Reasoning
 * models routinely wrap their answer in a preamble or a fenced block, and the strict converter throws on anything that
 * is not bare JSON, which turns a cosmetic formatting difference into a failed participation. Parsing the text directly
 * lets those responses be recovered while still rejecting genuinely unusable ones.
 * <p>
 * Transport retries are configured once via {@code max-retries} of the preset or its endpoint and performed by the
 * shared LLM client. On top of those, an unparseable but otherwise successful response, a failure class the transport
 * retries never cover, is attempted up to {@link DeimosLimits#MAX_ANALYSIS_ATTEMPTS_PROPERTY} times (default
 * {@link DeimosLimits#DEFAULT_MAX_ANALYSIS_ATTEMPTS}, so one re-ask; {@code 1} disables it). The re-ask is confined to
 * {@link DeimosFailureType#LLM_UNPARSEABLE}: authentication, rate-limit and timeout failures propagate at once, so the
 * batch is not multiplied by retrying errors a fresh call cannot fix. In the worst case, every first response being
 * unusable, the model calls are multiplied by the attempt count, and the HTTP requests per participation are bounded by
 * {@code attempts * (transport retries + 1)}.
 */
@Conditional(DeimosEnabled.class)
@Lazy
@Service
public class DefaultDeimosLlmClient implements DeimosLlmClient {

    private static final Logger log = LoggerFactory.getLogger(DefaultDeimosLlmClient.class);

    private static final Pattern FENCED_BLOCK_PATTERN = Pattern.compile("```(?:json)?\\s*+(.*?)```", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static final String MALICIOUS_FIELD = "malicious";

    /**
     * How often an opening brace that is never closed is treated as prose and the text after it scanned again. Each
     * recovery is one linear pass, so this bounds the work a response full of unmatched braces can cause.
     */
    private static final int MAX_UNMATCHED_BRACE_RECOVERIES = 8;

    /**
     * A classification stated anywhere in the response, also where no object can be recovered: prose with an unmatched
     * brace or quote derails the balanced-object scan, and must not hide a later contradicting verdict. Each character of
     * the key may be written literally or as a JSON Unicode escape.
     */
    private static final Pattern CLASSIFICATION_PATTERN = Pattern
            .compile("\"" + MALICIOUS_FIELD.chars().mapToObj(character -> "(?:%c|\\\\u(?i:%04x))".formatted(character, character)).collect(Collectors.joining())
                    + "\"\\s*+:\\s*+(true|false)\\b");

    private static final String CREDENTIALS_REJECTED_MESSAGE = "LLM endpoint rejected the credentials (HTTP %d): API key missing or wrong, or not authorised for this endpoint or model";

    /**
     * Upper bound on the causes inspected when classifying a failure. Real chains are a handful of wrappers deep.
     */
    private static final int MAX_CAUSE_DEPTH = 32;

    // Trailing tokens are rejected so a response containing an early guess followed by a corrected verdict is not
    // silently resolved to the first object; such a response falls through to the fenced and balanced candidates.
    // Nothing is coerced: "true", 1 or an empty string in place of the classification, or a number or boolean in place
    // of the rationale, is not a verdict the model actually gave.
    // A repeated key is rejected as well, even with the same shape: an object stating its rationale twice is no
    // unambiguous answer, and binding would silently keep only one of them.
    private static final ObjectMapper OBJECT_MAPPER = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .withCoercionConfig(LogicalType.Boolean,
                    config -> config.setCoercion(CoercionInputShape.String, CoercionAction.Fail).setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail)
                            .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail).setCoercion(CoercionInputShape.Float, CoercionAction.Fail))
            .withCoercionConfig(LogicalType.Textual, config -> config.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail).setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    private final ChatClient chatClient;

    private final int maxAnalysisAttempts;

    public DefaultDeimosLlmClient(LlmClientService llmClientService, @Value("${" + DeimosLlmConfiguration.KEY + "}") String preset,
            @Value("${" + DeimosLimits.MAX_ANALYSIS_ATTEMPTS_PROPERTY + ":" + DeimosLimits.DEFAULT_MAX_ANALYSIS_ATTEMPTS + "}") int maxAnalysisAttempts) {
        this.chatClient = llmClientService.chatClient(preset.strip());
        this.maxAnalysisAttempts = maxAnalysisAttempts;
    }

    @Override
    public DeimosLlmResponse analyze(DeimosLlmRequest request) {
        int attempt = 1;
        while (true) {
            try {
                return attemptAnalysis(request);
            }
            catch (DeimosLlmException ex) {
                if (ex.getFailureType() != DeimosFailureType.LLM_UNPARSEABLE || attempt >= maxAnalysisAttempts) {
                    throw ex;
                }
                log.warn("Re-asking the LLM for participation {} after an unparseable response (attempt {} of {})", request.participationId(), attempt, maxAnalysisAttempts);
                attempt++;
            }
        }
    }

    /**
     * One attempt to classify a participation: calls the preset's chat client and turns its answer into a verdict. A
     * successful call whose answer is empty, truncated or carries no valid verdict object is reported as
     * {@link DeimosFailureType#LLM_UNPARSEABLE}, which {@link #analyze} may re-ask.
     *
     * @param request the system and user prompt and the participation id
     * @return the parsed verdict
     * @throws DeimosLlmException if the call fails or its answer yields no valid verdict
     */
    private DeimosLlmResponse attemptAnalysis(DeimosLlmRequest request) {
        ChatResponse chatResponse;
        try {
            chatResponse = chatClient.prompt().system(request.systemPrompt()).user(request.userPrompt()).call().chatResponse();
        }
        catch (Exception ex) {
            OptionalInt rejectedStatus = credentialRejectionStatus(ex);
            if (rejectedStatus.isPresent()) {
                // Fixed text and no cause: the provider exception can carry the rejected request, and a cause attached here
                // would be printed in full wherever this exception is logged.
                throw new DeimosLlmException(DeimosFailureType.LLM_AUTHENTICATION_FAILED, String.format(Locale.ROOT, CREDENTIALS_REJECTED_MESSAGE, rejectedStatus.getAsInt()));
            }
            throw new DeimosLlmException(classifyCallFailure(ex), "LLM call failed for participation " + request.participationId() + ": " + ex.getMessage(), ex);
        }

        Generation generation = chatResponse != null ? chatResponse.getResult() : null;
        // A verdict object can be complete although the provider stopped generating at the output limit, and the text cut
        // off after it could have revised the classification. Such a response is not a finished answer.
        if (generation != null && generation.getMetadata().getFinishReasonCategory() == FinishReasonCategory.TRUNCATED) {
            throw new DeimosLlmException(DeimosFailureType.LLM_UNPARSEABLE, "LLM response for participation " + request.participationId() + " was cut off at the output limit");
        }
        String content = generation != null ? generation.getOutput().getText() : null;
        if (content == null || content.isBlank()) {
            throw new DeimosLlmException(DeimosFailureType.LLM_UNPARSEABLE, "LLM returned an empty response for participation " + request.participationId());
        }

        return parseVerdict(content).orElseThrow(() -> new DeimosLlmException(DeimosFailureType.LLM_UNPARSEABLE,
                "LLM response for participation " + request.participationId() + " contained no valid verdict object"));
    }

    /**
     * Extracts the verdict from a raw assistant response.
     * <p>
     * Candidates are grouped into tiers of decreasing confidence: the whole trimmed response, then the contents of any
     * fenced block, then any balanced JSON object found in the text. The first tier that yields a verdict decides, so a
     * model may refine its rationale inside a fence. Fences are not stripped indiscriminately, because the required JSON
     * is frequently the fenced content itself.
     * <p>
     * Within a tier, identical verdicts are collapsed, since the same object is usually recovered by more than one
     * candidate. Two <em>differing</em> verdicts in the same tier are rejected instead of resolved by position: nothing
     * in a bare sequence of objects says which one is the final answer, and taking the first would report a malicious
     * participation as benign. Verdicts with differing classifications are rejected across tiers as well, because a
     * fence does not mark the final answer either: a fenced object may be a quoted example followed by the actual
     * answer. Classifications stated outside a recoverable object count as well. The response is then counted as
     * {@code LLM_UNPARSEABLE} and can be re-run, rather than silently resolved in the dangerous direction. So is a
     * response whose balanced objects could not all be found, since a differing verdict could hide among the rest.
     *
     * @param content the raw assistant response
     * @return the parsed verdict, or empty if no tier yielded exactly one valid verdict or the classifications differ
     */
    static Optional<DeimosLlmResponse> parseVerdict(String content) {
        List<String> balancedObjects = balancedJsonObjects(content);
        if (balancedObjects == null) {
            log.warn("LLM response contained more than {} unmatched opening braces, rejecting it as unparseable", MAX_UNMATCHED_BRACE_RECOVERIES);
            return Optional.empty();
        }
        List<List<String>> tiers = candidateTiers(content, balancedObjects);
        List<Set<DeimosLlmResponse>> verdictsPerTier = new ArrayList<>();
        Map<VerdictRejection, Long> rejectionCounts = new EnumMap<>(VerdictRejection.class);
        for (List<String> tier : tiers) {
            var distinctVerdicts = new LinkedHashSet<DeimosLlmResponse>();
            for (String candidate : tier) {
                ParseOutcome outcome = tryParse(candidate);
                if (outcome.verdict() != null) {
                    distinctVerdicts.add(outcome.verdict());
                }
                else {
                    rejectionCounts.merge(outcome.rejection(), 1L, Long::sum);
                }
            }
            verdictsPerTier.add(distinctVerdicts);
        }
        Stream<Boolean> parsedClassifications = verdictsPerTier.stream().flatMap(Set::stream).map(DeimosLlmResponse::malicious);
        Stream<Boolean> statedClassifications = CLASSIFICATION_PATTERN.matcher(content).results().map(match -> Boolean.parseBoolean(match.group(1)));
        if (Stream.concat(parsedClassifications, statedClassifications).distinct().count() > 1) {
            log.warn("LLM response contained verdicts with differing classifications, rejecting it as ambiguous");
            return Optional.empty();
        }
        for (Set<DeimosLlmResponse> distinctVerdicts : verdictsPerTier) {
            if (distinctVerdicts.size() == 1) {
                return Optional.of(distinctVerdicts.iterator().next());
            }
            if (distinctVerdicts.size() > 1) {
                log.warn("LLM response contained {} differing verdicts at the same confidence level, rejecting it as ambiguous", distinctVerdicts.size());
                return Optional.empty();
            }
        }
        long statedClassificationCount = CLASSIFICATION_PATTERN.matcher(content).results().count();
        log.warn("LLM response yielded no usable verdict: {} balanced objects, {} fenced blocks, {} stated classifications, candidate rejections {}", balancedObjects.size(),
                tiers.get(1).size(), statedClassificationCount, rejectionCounts);
        return Optional.empty();
    }

    private static List<List<String>> candidateTiers(String content, List<String> balancedObjects) {
        List<String> fencedBlocks = new ArrayList<>();
        Matcher fencedMatcher = FENCED_BLOCK_PATTERN.matcher(content);
        while (fencedMatcher.find()) {
            fencedBlocks.add(fencedMatcher.group(1).strip());
        }

        return List.of(List.of(content.strip()), fencedBlocks, balancedObjects);
    }

    /**
     * Finds balanced top-level JSON objects in arbitrary text.
     * <p>
     * String- and escape-aware: braces inside a string value (a rationale quoting the student's code, for instance)
     * must not change the nesting depth, otherwise the scanner would cut the object short. Quotes only delimit strings
     * inside an object, so a stray quote in the prose around it cannot swallow the rest of the text.
     * <p>
     * An opening brace that is never closed is prose as well, for example in a sentence before the answer. Its object is
     * dropped and the text after the brace is scanned again, keeping the objects found before it, so a later verdict is
     * still found.
     *
     * @param text the text to scan
     * @return every balanced top-level object found, in order of appearance, or {@code null} if the text contains more
     *         than {@link #MAX_UNMATCHED_BRACE_RECOVERIES} unmatched opening braces, so not all objects could be found
     */
    private static @Nullable List<String> balancedJsonObjects(String text) {
        List<String> objects = new ArrayList<>();
        int from = 0;
        for (int recoveries = 0; recoveries <= MAX_UNMATCHED_BRACE_RECOVERIES; recoveries++) {
            int unmatchedBrace = collectBalancedJsonObjects(text, from, objects);
            if (unmatchedBrace < 0) {
                return objects;
            }
            from = unmatchedBrace + 1;
        }
        return null;
    }

    /**
     * Scans the text from the given index once, adding every balanced top-level object to {@code objects}.
     *
     * @param text    the text to scan
     * @param from    the index to start at
     * @param objects receives the balanced objects, in order of appearance
     * @return the index of the opening brace of an object that is never closed, or {@code -1} if there is none
     */
    private static int collectBalancedJsonObjects(String text, int from, List<String> objects) {
        int depth = 0;
        int start = -1;
        int i = from;
        while (i < text.length()) {
            char currentChar = text.charAt(i);
            if (currentChar == '"' && depth > 0) {
                i = endOfString(text, i);
            }
            else if (currentChar == '{') {
                if (depth == 0) {
                    start = i;
                }
                depth++;
            }
            else if (currentChar == '}' && depth > 0) {
                depth--;
                if (depth == 0) {
                    objects.add(text.substring(start, i + 1));
                }
            }
            i++;
        }
        return depth > 0 ? start : -1;
    }

    /**
     * Finds the quote closing a JSON string, skipping escaped characters.
     *
     * @param text         the text to scan
     * @param openingQuote the index of the opening quote
     * @return the index of the closing quote, or the length of the text if the string is never closed
     */
    private static int endOfString(String text, int openingQuote) {
        int i = openingQuote + 1;
        while (i < text.length()) {
            char currentChar = text.charAt(i);
            if (currentChar == '"') {
                return i;
            }
            // A backslash escapes the character after it, which therefore cannot close the string.
            i += currentChar == '\\' ? 2 : 1;
        }
        return text.length();
    }

    /**
     * Parses one candidate, requiring both fields to be present and correctly typed.
     * <p>
     * Deliberately does not bind straight onto the {@code boolean} component of {@link DeimosLlmResponse}: a response
     * missing {@code malicious} would silently deserialise to {@code false}, i.e. a security tool would report "benign"
     * for an answer it never actually understood. {@link VerdictCandidate} keeps a missing field recognisable. A missing
     * or blank {@code rationale} is rejected for the same reason: the rationale is the only thing an instructor can
     * review, and a verdict without one is not usable evidence. A field stated twice is rejected, whatever its shapes:
     * binding would keep only one occurrence, so such an object is not an unambiguous answer.
     *
     * @param candidate the candidate text
     * @return the parsed verdict, or the reason the candidate is not a valid verdict object
     */
    private static ParseOutcome tryParse(String candidate) {
        if (candidate.isBlank()) {
            return ParseOutcome.rejected(VerdictRejection.NOT_JSON);
        }
        try {
            VerdictCandidate verdict = OBJECT_MAPPER.readValue(candidate, VerdictCandidate.class);
            if (verdict == null) {
                return ParseOutcome.rejected(VerdictRejection.NOT_JSON);
            }
            if (verdict.malicious() == null) {
                return ParseOutcome.rejected(VerdictRejection.MALICIOUS_ABSENT);
            }
            if (verdict.rationale() == null) {
                return ParseOutcome.rejected(VerdictRejection.RATIONALE_ABSENT);
            }
            if (verdict.rationale().isBlank()) {
                return ParseOutcome.rejected(VerdictRejection.RATIONALE_BLANK);
            }
            return ParseOutcome.parsed(new DeimosLlmResponse(verdict.malicious(), verdict.rationale()));
        }
        catch (Exception ex) {
            // Fixed text and no exception: a Jackson parse message can echo rejected tokens, i.e. student code, and
            // DEBUG is not a redaction boundary.
            log.debug("Deimos verdict candidate could not be parsed as JSON");
            return ParseOutcome.rejected(VerdictRejection.NOT_JSON);
        }
    }

    /**
     * The two fields of a verdict as the model wrote them, boxed so that a missing field stays {@code null} instead of
     * turning into {@code false}. Any other field is ignored.
     *
     * @param malicious the classification, or {@code null} if absent
     * @param rationale the rationale, or {@code null} if absent
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record VerdictCandidate(@Nullable Boolean malicious, @Nullable String rationale) {
    }

    /**
     * Why a candidate was not accepted as a verdict. Logged only in aggregate as a diagnostic, and never together with
     * any response content.
     */
    private enum VerdictRejection {
        NOT_JSON, MALICIOUS_ABSENT, RATIONALE_ABSENT, RATIONALE_BLANK
    }

    /**
     * The result of parsing one candidate: either the verdict, or the reason it was rejected. Exactly one is set.
     *
     * @param verdict   the parsed verdict, or {@code null} if the candidate was rejected
     * @param rejection the rejection reason, or {@code null} if a verdict was parsed
     */
    private record ParseOutcome(@Nullable DeimosLlmResponse verdict, @Nullable VerdictRejection rejection) {

        private static ParseOutcome parsed(DeimosLlmResponse verdict) {
            return new ParseOutcome(verdict, null);
        }

        private static ParseOutcome rejected(VerdictRejection rejection) {
            return new ParseOutcome(null, rejection);
        }
    }

    /**
     * Finds an HTTP 401 or 403 answer of the LLM endpoint anywhere in the cause chain.
     * <p>
     * Checked over the whole chain before any of the heuristics in {@link #classifyCallFailure}, so a wrapper whose
     * message happens to mention a timeout, or an outer {@link IOException}, cannot hide that the credentials were
     * rejected.
     *
     * @param exception the exception thrown by the chat client
     * @return the rejecting HTTP status, or empty if the credentials were not rejected
     */
    static OptionalInt credentialRejectionStatus(Throwable exception) {
        for (Throwable current : causeChain(exception)) {
            if (current instanceof RestClientResponseException serviceException) {
                int status = serviceException.getStatusCode().value();
                if (status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value()) {
                    return OptionalInt.of(status);
                }
            }
        }
        return OptionalInt.empty();
    }

    /**
     * Returns the cause chain of an exception, bounded in length and stopping at the first repeated element, so a cyclic
     * chain cannot loop forever.
     *
     * @param exception the outermost exception
     * @return the exception followed by its causes
     */
    private static List<Throwable> causeChain(Throwable exception) {
        List<Throwable> chain = new ArrayList<>();
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = exception; current != null && chain.size() < MAX_CAUSE_DEPTH && visited.add(current); current = current.getCause()) {
            chain.add(current);
        }
        return chain;
    }

    /**
     * Maps a failure surviving the transport retries onto a reportable failure type.
     *
     * @param exception the exception thrown by the chat client
     * @return the matching failure type
     */
    private static DeimosFailureType classifyCallFailure(Exception exception) {
        for (Throwable current : causeChain(exception)) {
            if (current instanceof RestClientResponseException response && response.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
                return DeimosFailureType.LLM_RATE_LIMITED;
            }
            if (current instanceof SocketTimeoutException || current instanceof HttpTimeoutException || current instanceof TimeoutException) {
                return DeimosFailureType.LLM_TIMEOUT;
            }
            DeimosFailureType classifiedByMessage = classifyByMessage(current.getMessage());
            if (classifiedByMessage != null) {
                return classifiedByMessage;
            }
            if (current instanceof IOException) {
                return DeimosFailureType.LLM_ERROR;
            }
        }
        return DeimosFailureType.LLM_ERROR;
    }

    private static @Nullable DeimosFailureType classifyByMessage(@Nullable String message) {
        if (message == null) {
            return null;
        }
        String lowerCaseMessage = message.toLowerCase(Locale.ROOT);
        if (lowerCaseMessage.contains("429") || lowerCaseMessage.contains("rate limit") || lowerCaseMessage.contains("too many requests")) {
            return DeimosFailureType.LLM_RATE_LIMITED;
        }
        if (lowerCaseMessage.contains("timeout") || lowerCaseMessage.contains("timed out")) {
            return DeimosFailureType.LLM_TIMEOUT;
        }
        return null;
    }
}
