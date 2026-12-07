package de.tum.cit.aet.artemis.hyperion.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignments;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.OutputShape;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;

/**
 * Provides the language models of the quiz question pool: the presets assigned under {@code artemis.hyperion.quiz-pool.generator-llm-preset} and
 * {@code artemis.hyperion.quiz-pool.judge-llm-preset}. Both are set or neither; without them the pool is not configured and builds are refused.
 * The pool sends lecture material to these models, so the administrator chooses their endpoint explicitly.
 */
@Service
@Lazy(false)
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolModelService implements LlmPresetAssignments {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolModelService.class);

    private static final String PROMPT_REPAIR_JSON_SYSTEM = "/prompts/hyperion/repair_json_system.st";

    private static final String PROMPT_REPAIR_JSON_USER = "/prompts/hyperion/repair_json_user.st";

    /** A model of the pool. */
    enum Model {
        /** Writes the questions. */
        GENERATOR,
        /** Judges the questions. */
        JUDGE
    }

    static final String GENERATOR_KEY = "artemis.hyperion.quiz-pool.generator-llm-preset";

    static final String JUDGE_KEY = "artemis.hyperion.quiz-pool.judge-llm-preset";

    private final LlmClientService llmClientService;

    private final HyperionPromptTemplateService templateService;

    /** The presets and schemas whose endpoint refused the structured output; their calls go without it from then on. */
    private final Set<String> unconstrainedCalls = ConcurrentHashMap.newKeySet();

    @Nullable
    private final String generatorPreset;

    @Nullable
    private final String judgePreset;

    public HyperionQuizQuestionPoolModelService(LlmClientService llmClientService, HyperionPromptTemplateService templateService,
            @Value("${" + GENERATOR_KEY + ":}") String generatorPreset, @Value("${" + JUDGE_KEY + ":}") String judgePreset) {
        this.llmClientService = llmClientService;
        this.templateService = templateService;
        this.generatorPreset = generatorPreset.isBlank() ? null : generatorPreset.strip();
        this.judgePreset = judgePreset.isBlank() ? null : judgePreset.strip();
    }

    /**
     * The pool is optional: without both keys it is off. Once one key is set, the other is required as well.
     */
    @Override
    public List<LlmPresetAssignment> llmPresetAssignments() {
        if (generatorPreset == null && judgePreset == null) {
            return List.of();
        }
        return List.of(LlmPresetAssignment.ofSingle(GENERATOR_KEY, generatorPreset, LlmPresetAssignment.Usage.CHAT),
                LlmPresetAssignment.ofSingle(JUDGE_KEY, judgePreset, LlmPresetAssignment.Usage.CHAT));
    }

    /**
     * Returns whether both presets of the pool are assigned.
     *
     * @return whether builds can run
     */
    public boolean isConfigured() {
        return generatorPreset != null && judgePreset != null;
    }

    /**
     * Fails unless both presets of the pool are assigned, so that a build stops before it claims any work.
     *
     * @throws ServiceUnavailableAlertException if the pool is not configured
     */
    public void checkConfigured() {
        if (!isConfigured()) {
            throw notConfigured();
        }
    }

    /**
     * Returns the model that generates the pool's questions.
     *
     * @return the model name, empty when the pool is not configured
     */
    public String generatorModel() {
        return isConfigured() ? llmClientService.preset(generatorPreset).model() : "";
    }

    /**
     * Returns the model that judges the pool's questions.
     *
     * @return the model name, empty when the pool is not configured
     */
    public String judgeModel() {
        return isConfigured() ? llmClientService.preset(judgePreset).model() : "";
    }

    /**
     * Asks a model of the pool for output of the given shape. The call asks the endpoint to constrain the answer to the shape's JSON schema,
     * and the prompt still describes the format, so an endpoint that ignores the constraint gets the same instructions as before. An endpoint
     * that refuses the constraint is asked again without it, and from then on every call of that preset and schema goes without it. An
     * answer that still cannot be read is repaired once with the same model (see {@link HyperionStructuredOutputs#read}). After every call,
     * the repair's included and whatever its outcome, {@code afterEachCall} tells whether the build that asks may go on; when it may not, no
     * further call is made and the answer is discarded as {@link Reading#STOPPED}, so that the caller stores nothing from it.
     *
     * @param model         the model to ask
     * @param systemPrompt  the system prompt
     * @param userPrompt    the user prompt
     * @param shape         the output to ask for
     * @param usage         records the token usage of every response, the repair's included
     * @param afterEachCall runs after every call and returns whether the build may go on, such as while it still holds its lease
     * @param <T>           the output type
     * @return the output and how it was read
     * @throws ServiceUnavailableAlertException if the pool is not configured
     * @throws RuntimeException                 if the call itself fails while the build may go on; a failed repair is reported in the answer instead
     */
    public <T> Answer<T> ask(Model model, String systemPrompt, String userPrompt, OutputShape<T> shape, Consumer<ChatResponse> usage, BooleanSupplier afterEachCall) {
        return ask(model, systemPrompt, userPrompt, null, shape, usage, afterEachCall);
    }

    /**
     * Asks a model of the pool about an image for output of the given shape, as {@link #ask(Model, String, String, OutputShape, Consumer, BooleanSupplier)}
     * does; the user message carries the prompt and the image. The repair of an unreadable answer sees only the answer.
     *
     * @param model         the model to ask, which must accept images
     * @param systemPrompt  the system prompt
     * @param userPrompt    the user prompt
     * @param jpeg          the image, as JPEG
     * @param shape         the output to ask for
     * @param usage         records the token usage of every response, the repair's included
     * @param afterEachCall runs after every call and returns whether the build may go on, such as while it still holds its lease
     * @param <T>           the output type
     * @return the output and how it was read
     * @throws ServiceUnavailableAlertException if the pool is not configured
     * @throws RuntimeException                 if the call itself fails while the build may go on, also when the endpoint refuses images
     */
    public <T> Answer<T> askAboutImage(Model model, String systemPrompt, String userPrompt, byte[] jpeg, OutputShape<T> shape, Consumer<ChatResponse> usage,
            BooleanSupplier afterEachCall) {
        return ask(model, systemPrompt, userPrompt, jpeg, shape, usage, afterEachCall);
    }

    /**
     * Returns the usage consumer of a pool call for {@link #ask} and {@link #askAboutImage}: it records every response of the call, the repair's
     * included, as one model call of Hyperion for the course and the user. A response without usage data still leaves a row, unpriced and
     * without token counts, so that the recorded calls stay complete.
     *
     * @param llmTokenUsageService stores the usage
     * @param pipelineId           the pipeline the call belongs to
     * @param courseId             the course the usage is attributed to
     * @param userId               the user the usage is attributed to; may be {@code null}
     * @return the consumer that records each response
     */
    static Consumer<ChatResponse> usageTracker(LLMTokenUsageService llmTokenUsageService, String pipelineId, long courseId, @Nullable Long userId) {
        return response -> llmTokenUsageService.trackModelCallTokenUsage(response, LLMServiceType.HYPERION, pipelineId, builder -> builder.withCourse(courseId).withUser(userId));
    }

    private <T> Answer<T> ask(Model model, String systemPrompt, String userPrompt, byte @Nullable [] jpeg, OutputShape<T> shape, Consumer<ChatResponse> usage,
            BooleanSupplier afterEachCall) {
        String preset = presetOf(model);
        ChatResponse response;
        try {
            response = call(preset, systemPrompt, userPrompt, jpeg, shape.jsonSchema(), afterEachCall);
        }
        catch (RuntimeException e) {
            if (!afterEachCall.getAsBoolean()) {
                return Answer.unusable(Reading.STOPPED);
            }
            throw e;
        }
        if (response == null) {
            return Answer.unusable(Reading.STOPPED);
        }
        usage.accept(response);
        if (!afterEachCall.getAsBoolean()) {
            return Answer.unusable(Reading.STOPPED);
        }
        AtomicBoolean mayGoOn = new AtomicBoolean(true);
        Answer<T> answer = HyperionStructuredOutputs.read(response, shape, broken -> {
            String repaired = repair(preset, broken, shape, usage, afterEachCall);
            mayGoOn.set(afterEachCall.getAsBoolean());
            return mayGoOn.get() ? repaired : null;
        });
        return mayGoOn.get() ? answer : Answer.unusable(Reading.STOPPED);
    }

    /**
     * Asks the preset to rewrite a broken answer as valid JSON of the shape, changing nothing else.
     *
     * @return the rewritten text, or {@code null} when the call failed or the build may not go on after the endpoint refused the schema
     */
    private @Nullable String repair(String preset, String broken, OutputShape<?> shape, Consumer<ChatResponse> usage, BooleanSupplier afterEachCall) {
        String systemPrompt = templateService.render(PROMPT_REPAIR_JSON_SYSTEM, Map.of());
        String userPrompt = templateService.render(PROMPT_REPAIR_JSON_USER, Map.of("format", shape.format(), "answer", broken));
        try {
            ChatResponse response = call(preset, systemPrompt, userPrompt, null, shape.jsonSchema(), afterEachCall);
            if (response == null) {
                return null;
            }
            usage.accept(response);
            return LLMTokenUsageService.extractResponseText(response);
        }
        catch (RuntimeException e) {
            log.warn("Quiz question pool: the repair of an unreadable answer of LLM preset {} failed: {}", preset, e.getMessage());
            return null;
        }
    }

    /**
     * Calls the preset with the answer constrained to the schema, or without the schema once its endpoint refused it. A refusal is a call, so the
     * build checks whether it may go on before it asks again without the schema.
     *
     * @return the response, or {@code null} when the endpoint refused the schema and the build may not go on
     */
    private @Nullable ChatResponse call(String preset, String systemPrompt, String userPrompt, byte @Nullable [] jpeg, String jsonSchema, BooleanSupplier afterEachCall) {
        ChatClient client = llmClientService.chatClient(preset);
        Consumer<ChatClient.PromptUserSpec> user = spec -> {
            spec.text(userPrompt);
            if (jpeg != null) {
                spec.media(MimeTypeUtils.IMAGE_JPEG, new ByteArrayResource(jpeg));
            }
        };
        String constrained = preset + "\n" + jsonSchema;
        if (!unconstrainedCalls.contains(constrained)) {
            try {
                return client.prompt().options(llmClientService.structuredOutputOptions(preset, jsonSchema)).system(systemPrompt).user(user).call().chatResponse();
            }
            catch (RuntimeException e) {
                if (!LlmClientService.isStructuredOutputRejection(e)) {
                    throw e;
                }
                if (unconstrainedCalls.add(constrained)) {
                    log.warn("Quiz question pool: the endpoint of LLM preset {} refused a structured output; its calls with this schema now go without it: {}", preset,
                            e.getMessage());
                }
                if (!afterEachCall.getAsBoolean()) {
                    return null;
                }
            }
        }
        return client.prompt().system(systemPrompt).user(user).call().chatResponse();
    }

    private String presetOf(Model model) {
        return requireConfigured(model == Model.GENERATOR ? generatorPreset : judgePreset);
    }

    private String requireConfigured(@Nullable String preset) {
        if (!isConfigured() || preset == null) {
            throw notConfigured();
        }
        return preset;
    }

    /**
     * Creates the exception reported when a build is requested while the pool has no presets assigned.
     *
     * @return the exception
     */
    public static ServiceUnavailableAlertException notConfigured() {
        return new ServiceUnavailableAlertException("The quiz question pool has no LLM presets assigned", "QuizQuestionPool", "quizQuestionPoolModelNotConfigured");
    }
}
