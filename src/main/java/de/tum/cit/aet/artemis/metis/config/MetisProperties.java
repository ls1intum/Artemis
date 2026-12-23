package de.tum.cit.aet.artemis.metis.config;

import java.time.Duration;
import java.util.Objects;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import de.tum.cit.aet.artemis.metis.domain.MetisQuestion;

/**
 * Configuration of the Metis module under {@code artemis.metis}.
 * <p>
 * Model assignments have no defaults. Binding is strict: a typo under {@code artemis.metis} or an invalid value fails startup on
 * purpose instead of silently falling back to a default. The record is registered by {@link MetisConfiguration}, so it
 * only exists while the module is enabled.
 *
 * @param enabled        the module switch, read by {@link MetisEnabled}; bound here only so that strict binding accepts it
 * @param localLlmPreset the catalog preset for university infrastructure
 * @param cloudLlmPreset the catalog preset for cloud processing
 * @param llmPreset      legacy single preset, accepted only with an explicit hosting declaration
 * @param llm            call limits and the hosting of a legacy preset
 * @param generation     the generation of the questions after the due date
 * @param conversation   the conversation with the student
 */
@Validated
@ConfigurationProperties(prefix = "artemis.metis", ignoreUnknownFields = false)
public record MetisProperties(@DefaultValue("false") boolean enabled, @DefaultValue("") String localLlmPreset, @DefaultValue("") String cloudLlmPreset,
        @DefaultValue("") String llmPreset, @Valid @DefaultValue Llm llm, @Valid @DefaultValue Generation generation, @Valid @DefaultValue Conversation conversation) {

    public MetisProperties {
        localLlmPreset = Objects.requireNonNullElse(localLlmPreset, "").strip();
        cloudLlmPreset = Objects.requireNonNullElse(cloudLlmPreset, "").strip();
        llmPreset = Objects.requireNonNullElse(llmPreset, "").strip();
    }

    /** @return the local preset, or an empty string when local inference is unavailable */
    public String localPreset() {
        return llm.hosting() == Hosting.LOCAL && !llmPreset.isEmpty() ? llmPreset : localLlmPreset;
    }

    /** @return the cloud preset, or an empty string when cloud inference is unavailable */
    public String cloudPreset() {
        return llm.hosting() == Hosting.CLOUD && !llmPreset.isEmpty() ? llmPreset : cloudLlmPreset;
    }

    /**
     * Where the model of the preset runs, which decides whose AI consent suffices.
     */
    public enum Hosting {
        /** The model runs on university-owned infrastructure: students who chose local or cloud AI take part. */
        LOCAL,
        /** The model is a cloud service: only students who chose cloud AI take part. */
        CLOUD
    }

    /**
     * Limits shared by the two routes. Model names, options and credentials belong to the catalog.
     *
     * @param hosting                      the location of the legacy single preset, with no implicit location
     * @param batchTimeoutSeconds          the time limit of one batch call (generation, rating backfill)
     * @param interactiveTimeoutSeconds    the time limit of one interactive call (live rating, regeneration)
     * @param batchMaxRetries              the HTTP retries of a batch call; an interactive call is never retried
     * @param maxConcurrentCalls           the permits per node for all Metis LLM calls
     * @param interactivePermitWaitSeconds how long an interactive call waits for a permit before it counts as unavailable
     */
    public record Llm(@Nullable Hosting hosting, @DefaultValue("180") @Positive int batchTimeoutSeconds, @DefaultValue("60") @Positive int interactiveTimeoutSeconds,
            @DefaultValue("2") @PositiveOrZero int batchMaxRetries, @DefaultValue("4") @Positive int maxConcurrentCalls,
            @DefaultValue("10") @Positive int interactivePermitWaitSeconds) {
    }

    /**
     * The generation of the questions, which runs on the scheduling node.
     *
     * @param schedulerEnabled              whether the generation poller runs at all (tests switch it off)
     * @param pollIntervalSeconds           the fixed delay between two ticks of the poller
     * @param delayAfterDueDateSeconds      how old an effective due date must be before its participation is processed; at least the grace period of
     *                                          programming submissions is waited for in any case
     * @param enableDelayMinutes            how long the scheduling node must have seen a configuration enabled before checks are created
     * @param horizonDays                   how far back the automatic sweeps look
     * @param maxConcurrentTasks            the size of the Metis executor and of its queue
     * @param minChangedLines               the changed lines a file needs to become a focus file candidate
     * @param maxFocusFileCharacters        the largest focus file whose full content is sent; also the cap for one diff
     * @param maxPromptCharacters           the budget of one generation prompt
     * @param maxProblemStatementCharacters the excerpt of the problem statement in the prompt
     * @param maxTransientFailures          the generation attempts with an unavailable LLM after which a check fails
     */
    public record Generation(@DefaultValue("true") boolean schedulerEnabled, @DefaultValue("30") @Positive int pollIntervalSeconds,
            @DefaultValue("60") @PositiveOrZero int delayAfterDueDateSeconds, @DefaultValue("10") @PositiveOrZero int enableDelayMinutes,
            @DefaultValue("30") @Positive int horizonDays, @DefaultValue("2") @Positive int maxConcurrentTasks, @DefaultValue("5") @Positive int minChangedLines,
            @DefaultValue("12000") @Positive int maxFocusFileCharacters, @DefaultValue("60000") @Positive int maxPromptCharacters,
            @DefaultValue("6000") @Positive int maxProblemStatementCharacters, @DefaultValue("3") @Positive int maxTransientFailures) {
    }

    /**
     * The conversation with the student.
     *
     * @param answerGraceSeconds  the grace after the question deadline and after the window end
     * @param maxAnswerCharacters the length longer answers are cut to; at most the size of the column that stores an answer
     */
    public record Conversation(@DefaultValue("15") @PositiveOrZero int answerGraceSeconds,
            @DefaultValue("5000") @Positive @Max(MetisQuestion.MAX_ANSWER_TEXT_LENGTH) int maxAnswerCharacters) {
    }

    /**
     * Upper bound of one answer request: the permit wait and one interactive call (interactive calls are never retried),
     * plus the answer grace as a margin (85 s with the defaults). The repair on reading the own check and the rating
     * backfill leave an answer alone for this long, because the request that stored it may still wait for its rating.
     *
     * @return how long an answer request can take at most
     */
    public Duration answerSettleTime() {
        return Duration.ofSeconds((long) llm.interactivePermitWaitSeconds() + llm.interactiveTimeoutSeconds() + conversation.answerGraceSeconds());
    }
}
