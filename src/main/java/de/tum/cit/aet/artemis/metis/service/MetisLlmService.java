package de.tum.cit.aet.artemis.metis.service;

import java.io.IOException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.metis.config.MetisEnabled;
import de.tum.cit.aet.artemis.metis.config.MetisProperties;

/**
 * The transport of every Metis LLM call: generation, regeneration and rating all go through {@link #complete}.
 * <p>
 * Each preset has isolated batch and interactive clients. Batch work can retry, while a live request has a single attempt.
 * The isolated clients never send code or answers to tracing. The student's current choice determines the preset after
 * the call acquires its permit, even if a different user initiated it.
 * <p>
 * It bounds the calls of this node with a fair semaphore of {@code artemis.metis.llm.max-concurrent-calls} permits.
 * Batch calls (generation and rating backfill on the Metis executor) wait for a permit as long as it takes; interactive
 * calls (a live rating or a regeneration that a person waits for) wait at most
 * {@code interactive-permit-wait-seconds} and count themselves in {@link #interactiveWaiting()}, so the dispatcher can
 * hold back new batch work while they wait. After three interactive calls in a row that the endpoint answered as
 * unavailable, interactive calls fail fast for a minute instead of each waiting for the full timeout; a waiting answer is
 * then stored unrated at once and rated later by the backfill. Every response is recorded for token tracking, billed to
 * the attribution of the call.
 * <p>
 * The service never logs or keeps prompt content, also not when the endpoint quotes it in an error: a failed call keeps only
 * the types of its exceptions and the status code. Integration tests replace the service with a mock, which makes it the
 * test seam of the module.
 */
@Conditional(MetisEnabled.class)
@Lazy
@Service
public class MetisLlmService {

    private static final Logger log = LoggerFactory.getLogger(MetisLlmService.class);

    /** Interactive calls in a row that the endpoint answered as unavailable before interactive calls pause. */
    static final int INTERACTIVE_FAILURES_BEFORE_PAUSE = 3;

    /** How long interactive calls fail fast once they paused. */
    static final Duration INTERACTIVE_PAUSE = Duration.ofSeconds(60);

    /** The width of the column that stores the model of a generated check. */
    private static final int MAX_MODEL_LENGTH = 100;

    /** Bad request, payload too large and unprocessable content: this request can never succeed, e.g. a context that is too long. */
    private static final Set<Integer> REJECTED_STATUS_CODES = Set.of(400, 413, 422);

    /** Bounds the walk along a cause chain, which could in theory loop back onto itself. */
    private static final int MAX_CAUSE_DEPTH = 32;

    /**
     * Tracks the actual preset of a synchronous batch task, including failures. A student's preference may
     * have changed since the claim, so the dispatcher cannot infer this from the queue or re-read it afterwards.
     * Each binding ends with the task, even when the executor reuses its thread or invokes tasks inline.
     */
    static final ScopedValue<BatchRoute> BATCH_ROUTE = ScopedValue.newInstance();

    static final class BatchRoute {

        @Nullable
        private String preset;

        private final Predicate<String> paused;

        BatchRoute(Predicate<String> paused) {
            this.paused = paused;
        }

        @Nullable
        String preset() {
            return preset;
        }

        void select(String destination) {
            if (preset != null && !preset.equals(destination)) {
                throw new MetisLlmException(MetisLlmException.Kind.DEFERRED, "The Metis batch destination changed before a retry");
            }
            if (paused.test(destination)) {
                throw new MetisLlmException(MetisLlmException.Kind.DEFERRED, "The Metis batch destination is paused");
            }
            preset = destination;
        }
    }

    private final Map<String, Route> routes = new HashMap<>();

    private final MetisAiConsentService consentService;

    private final LLMTokenUsageService llmTokenUsageService;

    private final Semaphore permits;

    private final int interactivePermitWaitSeconds;

    private final AtomicInteger interactiveWaiting = new AtomicInteger();

    /**
     * How a call waits for its permit and which client it uses.
     */
    public enum Mode {
        /** Background work on the Metis executor: waits for a permit as long as it takes, a failed request is retried. */
        BATCH,
        /** A person waits for the answer: waits for a permit only briefly, a failed request is never retried. */
        INTERACTIVE
    }

    /**
     * What a call is for; its id appears in the token usage records.
     */
    public enum Pipeline {

        /** The questions of a check. */
        QUESTION_GENERATION("METIS_QUESTION_GENERATION"),
        /** One new question that replaces a generated one. */
        QUESTION_REGENERATION("METIS_QUESTION_REGENERATION"),
        /** The rating of an answer, with an optional follow-up question. */
        ANSWER_RATING("METIS_ANSWER_RATING");

        private final String pipelineId;

        Pipeline(String pipelineId) {
            this.pipelineId = pipelineId;
        }

        /**
         * The id under which the token usage of this pipeline is recorded.
         *
         * @return the pipeline id
         */
        public String pipelineId() {
            return pipelineId;
        }
    }

    /**
     * Who the call is billed to in the token usage records.
     *
     * @param courseId   the course of the exercise
     * @param exerciseId the exercise
     * @param studentId  the owner of the submitted code, whose current AI preference selects the preset
     * @param userId     the student whose code is processed, or the instructor who asked for a regeneration
     */
    public record Attribution(long courseId, long exerciseId, long studentId, long userId) {

        /** Ordinary calls are billed to the student. */
        public Attribution(long courseId, long exerciseId, long studentId) {
            this(courseId, exerciseId, studentId, studentId);
        }
    }

    /**
     * The answer of one call.
     *
     * @param text  the raw text of the answer, never blank
     * @param model the model id the endpoint reported, or the model of the preset if it reported none; at most 100 characters
     */
    public record Completion(String text, String model) {
    }

    public MetisLlmService(LlmClientService llmClientService, MetisProperties properties, LLMTokenUsageService llmTokenUsageService, MetisAiConsentService consentService) {
        this.consentService = consentService;
        MetisProperties.Llm llm = properties.llm();
        for (String preset : List.of(properties.localPreset(), properties.cloudPreset())) {
            if (!preset.isEmpty()) {
                routes.put(preset, new Route(llmClientService, llm, preset));
            }
        }
        this.llmTokenUsageService = llmTokenUsageService;
        int maxConcurrentCalls = llm.maxConcurrentCalls();
        this.permits = new Semaphore(maxConcurrentCalls, true);
        this.interactivePermitWaitSeconds = llm.interactivePermitWaitSeconds();
        int maxConcurrentTasks = properties.generation().maxConcurrentTasks();
        if (maxConcurrentCalls <= maxConcurrentTasks) {
            log.warn("artemis.metis.llm.max-concurrent-calls ({}) should exceed artemis.metis.generation.max-concurrent-tasks ({}): otherwise running generation tasks "
                    + "can hold every permit that live ratings need", maxConcurrentCalls, maxConcurrentTasks);
        }
    }

    /**
     * Number of interactive calls on this node that are waiting for a permit right now; the dispatcher starts no batch
     * work while it is above 0.
     *
     * @return the number of waiting interactive calls
     */
    public int interactiveWaiting() {
        return interactiveWaiting.get();
    }

    /**
     * Makes one chat call. The prompts are sent as plain text, never through template rendering, because they contain
     * student code with braces.
     *
     * @param pipeline     what the call is for
     * @param mode         how the call waits for its permit and which client it uses
     * @param systemPrompt the rendered system prompt
     * @param userPrompt   the rendered user prompt
     * @param attribution  who the call is billed to
     * @return the text of the answer and the model that produced it
     * @throws MetisLlmException {@code NO_CONSENT} if the current choice excludes every preset,
     *                               {@code DEFERRED} if the batch destination changed or is paused,
     *                               {@code UNAVAILABLE} if the endpoint or permit is unavailable,
     *                               {@code REJECTED} if the endpoint refused the request, or
     *                               {@code INVALID_OUTPUT} if the answer has no text
     */
    public Completion complete(Pipeline pipeline, Mode mode, String systemPrompt, String userPrompt, Attribution attribution) {
        ChatResponse response;
        Route route;
        // Avoid a second preference lookup on the healthy path. A paused route must not occupy a place
        // in the shared queue or hold back work for students using a healthy route.
        if (mode == Mode.INTERACTIVE && routes.values().stream().anyMatch(routeToCheck -> routeToCheck.isInteractivePaused(TimeUtil.now()))) {
            authorizedRoute(attribution.studentId()).checkInteractivePause();
        }
        acquirePermit(mode);
        try {
            route = authorizedRoute(attribution.studentId());
            checkBatchRoute(mode, route);
            response = LlmClientService.withRetryGuard(() -> {
                if (authorizedRoute(attribution.studentId()) != route) {
                    throw new MetisLlmException(MetisLlmException.Kind.DEFERRED, "The student changed their AI preference before a Metis retry");
                }
                checkBatchRoute(mode, route);
            }, () -> route.call(pipeline, mode, systemPrompt, userPrompt));
        }
        finally {
            permits.release();
        }
        // Every response counts, including one whose text turns out to be unusable: its tokens were spent all the same
        llmTokenUsageService.trackChatResponseTokenUsage(withoutGenerations(response), LLMServiceType.METIS, pipeline.pipelineId(),
                builder -> builder.withCourse(attribution.courseId()).withExercise(attribution.exerciseId()).withUser(attribution.userId()));
        String text = LLMTokenUsageService.extractResponseText(response);
        if (response == null || text == null || text.isBlank()) {
            throw new MetisLlmException(MetisLlmException.Kind.INVALID_OUTPUT, "The Metis LLM endpoint returned no text for " + pipeline.pipelineId());
        }
        return new Completion(text, route.reportedModel(response));
    }

    /**
     * Classifies the failure of a call by walking its cause chain. The first exception that tells what happened decides:
     * the endpoint refused the request ({@code REJECTED} for status 400, 413 and 422), or the endpoint or the network is
     * unavailable (other status codes, I/O errors and timeouts). Authentication and model-not-found errors are deliberately
     * unavailable, since they are configuration problems of the whole endpoint rather than of one request. Everything
     * that cannot be recognised counts as unavailable as well, an answer the client could not read among it, which is the
     * conservative choice: repeated failures of one check still end as failed through the transient failure count of the
     * dispatcher.
     *
     * @param failure what the call threw
     * @return the kind of the failure
     */
    static MetisLlmException.Kind classify(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof RestClientResponseException answer) {
                return REJECTED_STATUS_CODES.contains(answer.getStatusCode().value()) ? MetisLlmException.Kind.REJECTED : MetisLlmException.Kind.UNAVAILABLE;
            }
            if (current instanceof ResourceAccessException || current instanceof IOException || current instanceof TimeoutException) {
                return MetisLlmException.Kind.UNAVAILABLE;
            }
            current = current.getCause();
        }
        return MetisLlmException.Kind.UNAVAILABLE;
    }

    private static void checkBatchRoute(Mode mode, Route route) {
        if (mode == Mode.BATCH && BATCH_ROUTE.isBound()) {
            BATCH_ROUTE.get().select(route.preset);
        }
    }

    private Route authorizedRoute(long studentId) {
        return consentService.presetForStudent(studentId).map(routes::get)
                .orElseThrow(() -> new MetisLlmException(MetisLlmException.Kind.NO_CONSENT, "No Metis preset is authorized for this student"));
    }

    private void acquirePermit(Mode mode) {
        try {
            if (mode == Mode.BATCH) {
                permits.acquire();
                return;
            }
            boolean acquired;
            interactiveWaiting.incrementAndGet();
            try {
                acquired = permits.tryAcquire(interactivePermitWaitSeconds, TimeUnit.SECONDS);
            }
            finally {
                interactiveWaiting.decrementAndGet();
            }
            if (!acquired) {
                // Local load rather than a broken endpoint, so it does not count towards the interactive pause
                throw new MetisLlmException(MetisLlmException.Kind.UNAVAILABLE, "No Metis LLM permit became free within " + interactivePermitWaitSeconds + " seconds");
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MetisLlmException(MetisLlmException.Kind.UNAVAILABLE, "Interrupted while waiting for a Metis LLM permit", e);
        }
    }

    /**
     * Describes the failure of a call without any of its messages: the types along its cause chain, with the status code the endpoint answered with. A message
     * can quote the prompt, and with it the student's code or answers, for instance when the endpoint names the input it refused.
     *
     * @param failure what the call threw
     * @return the types of the failure and its causes, outermost first
     */
    static String describe(Throwable failure) {
        StringBuilder description = new StringBuilder();
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (depth > 0) {
                description.append(", caused by ");
            }
            description.append(current.getClass().getSimpleName());
            if (current instanceof RestClientResponseException answer) {
                description.append(" (status ").append(answer.getStatusCode().value()).append(')');
            }
            current = current.getCause();
        }
        return description.toString();
    }

    /**
     * The response as the token usage tracker gets it: with its metadata, which holds the model and the token counts the tracker reads, but without its
     * generations. They hold the generated questions and the ratings, which quote the code and the answers of the student, and the tracker is a bean outside
     * this module, whose arguments {@code LoggingAspect} writes to the debug log.
     *
     * @param response the response of the endpoint, if it sent one
     * @return the response without its generations, or {@code null} without a response
     */
    @Nullable
    private static ChatResponse withoutGenerations(@Nullable ChatResponse response) {
        return response == null ? null : new ChatResponse(List.of(), response.getMetadata());
    }

    /** A failure on one preset must never redirect a prompt or pause interactive calls to the other preset. */
    private static final class Route {

        private final String preset;

        private final ChatClient batchClient;

        private final ChatClient interactiveClient;

        private final String configuredModel;

        private int consecutiveInteractiveFailures;

        @Nullable
        private ZonedDateTime interactivePausedUntil;

        private Route(LlmClientService llmClientService, MetisProperties.Llm llm, String preset) {
            this.preset = preset;
            batchClient = ChatClient.create(llmClientService.isolatedChatModel(preset, Duration.ofSeconds(llm.batchTimeoutSeconds()), llm.batchMaxRetries()));
            interactiveClient = ChatClient.create(llmClientService.isolatedChatModel(preset, Duration.ofSeconds(llm.interactiveTimeoutSeconds()), 0));
            configuredModel = Objects.requireNonNullElse(llmClientService.preset(preset).model(), "");
            log.info("Metis uses the LLM preset {} (model {})", preset, configuredModel);
        }

        @Nullable
        private ChatResponse call(Pipeline pipeline, Mode mode, String systemPrompt, String userPrompt) {
            if (mode == Mode.INTERACTIVE) {
                checkInteractivePause();
            }
            ChatClient client = mode == Mode.INTERACTIVE ? interactiveClient : batchClient;
            try {
                ChatResponse response = client.prompt().system(systemPrompt).user(userPrompt).call().chatResponse();
                if (mode == Mode.INTERACTIVE) {
                    recordInteractiveAnswer();
                }
                return response;
            }
            catch (MetisLlmException e) {
                throw e;
            }
            catch (Exception e) {
                MetisLlmException.Kind kind = classify(e);
                if (mode == Mode.INTERACTIVE) {
                    if (kind == MetisLlmException.Kind.UNAVAILABLE) {
                        recordInteractiveUnavailable();
                    }
                    else {
                        recordInteractiveAnswer();
                    }
                }
                // Neither the message nor the cause goes on: either can quote the prompt, and the exception may be logged on its way up
                String failure = describe(e);
                log.debug("Metis LLM call {} ({}) failed as {}: {}", pipeline.pipelineId(), mode, kind, failure);
                throw new MetisLlmException(kind, "The Metis LLM call " + pipeline.pipelineId() + " failed: " + failure);
            }
        }

        private String reportedModel(ChatResponse response) {
            // A response always has metadata, since Spring AI puts empty metadata into one that comes without; an endpoint may still leave the model out of it
            String reported = response.getMetadata().getModel();
            String model = StringUtils.hasText(reported) ? reported.strip() : configuredModel;
            return model.length() > MAX_MODEL_LENGTH ? model.substring(0, MAX_MODEL_LENGTH) : model;
        }

        private void checkInteractivePause() {
            if (isInteractivePaused(TimeUtil.now())) {
                throw new MetisLlmException(MetisLlmException.Kind.UNAVAILABLE, "Interactive Metis LLM calls are paused after repeated failures of the endpoint");
            }
        }

        private synchronized boolean isInteractivePaused(ZonedDateTime now) {
            return interactivePausedUntil != null && now.isBefore(interactivePausedUntil);
        }

        /**
         * The endpoint answered an interactive call, even if only to refuse it, so it is not broken.
         */
        private synchronized void recordInteractiveAnswer() {
            consecutiveInteractiveFailures = 0;
        }

        private synchronized void recordInteractiveUnavailable() {
            consecutiveInteractiveFailures++;
            if (consecutiveInteractiveFailures >= INTERACTIVE_FAILURES_BEFORE_PAUSE) {
                consecutiveInteractiveFailures = 0;
                interactivePausedUntil = TimeUtil.now().plus(INTERACTIVE_PAUSE);
                log.warn("The Metis LLM endpoint was unavailable for {} interactive calls in a row; interactive calls fail fast until {}", INTERACTIVE_FAILURES_BEFORE_PAUSE,
                        interactivePausedUntil);
            }
        }
    }
}
