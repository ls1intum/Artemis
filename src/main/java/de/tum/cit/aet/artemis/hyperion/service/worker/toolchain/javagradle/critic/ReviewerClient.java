package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;

import com.knuddels.jtokkit.api.EncodingType;

import de.tum.cit.aet.artemis.aiworker.api.LlmChatOptions;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderFailureClass;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderFailureCooldown;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderRetryPolicy;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderUsageSink;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.PromptTemplates;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.WorkerUsageRecorder;

/**
 * Bounded provider access shared by every reviewer pass: it renders the pass's system-prompt template, computes the output-token budget that still fits the configured context
 * window, applies the provider cooldown, and meters the response.
 * <p>
 * One owner for this policy means a new review pass cannot accidentally ship its own retry, budget, or metering behaviour.
 */
final class ReviewerClient {

    private static final Logger log = LoggerFactory.getLogger(ReviewerClient.class);

    /** Per-pass cap for visible output plus hidden reasoning. A review makes two baseline calls and at most one bounded oracle-correction call. */
    private static final int CRITIC_MAX_OUTPUT_TOKENS = 32_768;

    private static final int MIN_CRITIC_OUTPUT_TOKENS = 4_096;

    private static final int CRITIC_CONTEXT_SAFETY_TOKENS = 1_024;

    private static final JTokkitTokenCountEstimator TOKEN_ESTIMATOR = new JTokkitTokenCountEstimator(EncodingType.O200K_BASE);

    // Null when no AI provider is configured. Each pass then decides for itself: a pass whose verdict can block returns an explicit unavailable verdict rather than a silent
    // clean one, while an advisory pass that only offers extra material (contract-witness authoring) returns nothing at all.
    @Nullable
    private final ChatClient chatClient;

    private final PromptTemplates templateService;

    @Nullable
    private final String configuredModel;

    private final Duration providerHardFailureCooldown;

    private final ProviderFailureCooldown providerFailureCooldown;

    private final int contextWindowTokens;

    private final boolean usesLegacyMaxTokens;

    @Nullable
    private final Integer configuredMaxOutputTokens;

    @Nullable
    private final ChatOptions configuredOptions;

    /** Sends a request again after a failure that provably produced no completion. */
    private ProviderRetryPolicy providerRetries = new ProviderRetryPolicy();

    ReviewerClient(@Nullable ChatClient chatClient, PromptTemplates templateService, @Nullable String configuredModel, Duration providerHardFailureCooldown,
            ProviderFailureCooldown providerFailureCooldown, int contextWindowTokens, @Nullable ChatOptions configuredOptions) {
        this.configuredOptions = configuredOptions;
        this.chatClient = chatClient;
        this.templateService = templateService;
        this.configuredModel = configuredModel == null || configuredModel.isBlank() ? null : configuredModel;
        this.providerHardFailureCooldown = providerHardFailureCooldown;
        this.providerFailureCooldown = providerFailureCooldown;
        this.contextWindowTokens = contextWindowTokens;
        Integer maxCompletionTokens = configuredOptions instanceof LlmChatOptions llmOptions ? llmOptions.getMaxCompletionTokens() : null;
        this.usesLegacyMaxTokens = maxCompletionTokens == null && configuredOptions != null && configuredOptions.getMaxTokens() != null;
        this.configuredMaxOutputTokens = maxCompletionTokens != null ? maxCompletionTokens : configuredOptions == null ? null : configuredOptions.getMaxTokens();
    }

    /** The provider options this client starts from, so a profile that changes no provider option inherits exactly what the deployment configured. */
    @Nullable
    ChatOptions configuredOptions() {
        return configuredOptions;
    }

    /** Whether an AI reviewer is configured at all; a blocking pass returns an explicit unavailable verdict rather than an empty one when it is not. */
    boolean configured() {
        return chatClient != null;
    }

    boolean canReviewConcurrently(@Nullable Consumer<ChatResponse> usageSink) {
        return usageSink instanceof WorkerUsageRecorder worker && worker.canReviewConcurrently(contextWindowTokens);
    }

    void setProviderRetryTimingForTests(long baseMillis, long capMillis) {
        this.providerRetries = new ProviderRetryPolicy(baseMillis, capMillis);
    }

    /** One output-capped, tool-free reviewer call, sent again after a failure that provably produced no completion. */
    @Nullable
    String call(String systemPromptTemplate, String userPrompt, @Nullable Consumer<ChatResponse> usageSink, BooleanSupplier cancelled) {
        return call(systemPromptTemplate, userPrompt, usageSink, cancelled, CRITIC_MAX_OUTPUT_TOKENS);
    }

    /**
     * Renders the reviewer system prompt from its classpath template and issues one bounded call. Rendering happens here so every pass shares one loading path and the output-token
     * budget is computed from the prompt that is actually sent.
     */
    @Nullable
    String call(String systemPromptTemplate, String userPrompt, @Nullable Consumer<ChatResponse> usageSink, BooleanSupplier cancelled, int maxOutputTokens) {
        if (cancelled.getAsBoolean()) {
            return null;
        }
        String systemPrompt = templateService.render(systemPromptTemplate, Map.of());
        int outputTokens = reviewerOutputTokens(systemPrompt, userPrompt, maxOutputTokens);
        LlmChatOptions.Builder options = configuredOptions instanceof LlmChatOptions llmOptions ? llmOptions.mutate() : LlmChatOptions.builder();
        if (configuredOptions != null && !(configuredOptions instanceof LlmChatOptions)) {
            options.temperature(configuredOptions.getTemperature()).topP(configuredOptions.getTopP()).frequencyPenalty(configuredOptions.getFrequencyPenalty())
                    .presencePenalty(configuredOptions.getPresencePenalty()).stopSequences(configuredOptions.getStopSequences());
        }
        if (usesLegacyMaxTokens) {
            options.maxCompletionTokens(null).maxTokens(outputTokens);
        }
        else {
            options.maxTokens(null).maxCompletionTokens(outputTokens);
        }
        if (configuredModel != null) {
            options.model(configuredModel);
        }
        AtomicBoolean attempted = new AtomicBoolean();
        ChatResponse response;
        try {
            response = providerRetries.execute(() -> {
                attempted.set(false);
                return providerFailureCooldown.execute(ProviderFailureCooldown.keyForModel(configuredModel), providerHardFailureCooldown, () -> {
                    attempted.set(true);
                    return chatClient.prompt().system(systemPrompt).user(userPrompt).options(options).call().chatResponse();
                });
            }, cancelled, null, "reviewer call");
        }
        catch (RuntimeException error) {
            log.warn("Reviewer provider call failed ({}, {})", ProviderFailureClass.of(error), ProviderFailureClass.describe(error));
            if (attempted.get() && !ProviderFailureClass.of(error).provesNoUsage()) {
                try {
                    markUsageUncertain(usageSink);
                }
                catch (RuntimeException accountingFailure) {
                    if (accountingFailure != error) {
                        accountingFailure.addSuppressed(error);
                    }
                    throw accountingFailure;
                }
            }
            throw error;
        }
        if (response == null) {
            if (attempted.get()) {
                markUsageUncertain(usageSink);
            }
        }
        else if (usageSink != null) {
            usageSink.accept(response);
        }
        return response == null || response.getResult() == null || response.getResult().getOutput() == null ? null : response.getResult().getOutput().getText();
    }

    private static void markUsageUncertain(@Nullable Consumer<ChatResponse> usageSink) {
        if (usageSink instanceof ProviderUsageSink providerUsageSink) {
            providerUsageSink.markUncertain();
        }
    }

    private int reviewerOutputTokens(String systemPrompt, String userPrompt, int maxOutputTokens) {
        long promptTokens = (long) TOKEN_ESTIMATOR.estimate(systemPrompt) + TOKEN_ESTIMATOR.estimate(userPrompt);
        long available = (long) contextWindowTokens - promptTokens - CRITIC_CONTEXT_SAFETY_TOKENS;
        if (available < MIN_CRITIC_OUTPUT_TOKENS) {
            throw new IllegalArgumentException("The review prompt leaves insufficient context for a complete verdict.");
        }
        long providerLimit = configuredMaxOutputTokens == null || configuredMaxOutputTokens <= 0 ? Long.MAX_VALUE : configuredMaxOutputTokens;
        return (int) Math.min(Math.min(maxOutputTokens, available), providerLimit);
    }
}
