package de.tum.cit.aet.artemis.sandbox.config;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;

import java.util.List;
import java.util.concurrent.Executor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import de.tum.cit.aet.artemis.core.async.ExceptionHandlingAsyncTaskExecutor;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignments;

/**
 * Connects the policy suggestion of the sandbox to the LLM catalog under {@code artemis.llm}: it registers its one preset key, so that the startup fails
 * when the suggestion is enabled without a preset, and it provides the workers that run the suggestions.
 */
@Conditional({ SandboxEnabled.class, SandboxPolicySuggestionEnabled.class })
@Lazy
@Configuration
public class SandboxPolicySuggestionConfiguration implements LlmPresetAssignments {

    /** The key that assigns the preset of the policy suggestion. */
    public static final String LLM_PRESET_KEY = "artemis.sandbox.policy-suggestion.llm-preset";

    /** The name of the executor that runs the suggestions. */
    public static final String EXECUTOR = "sandboxPolicySuggestionExecutor";

    /** The name of the executor that runs the automatic applications of suggestions. */
    public static final String LOOP_EXECUTOR = "sandboxPolicySuggestionLoopExecutor";

    /** A suggestion waits for the model most of its time, and each instructor starts at most one per exercise, so a few workers and a short queue suffice. */
    private static final int WORKERS = 2;

    private static final int QUEUED_SUGGESTIONS = 10;

    /** An automatic application mostly waits for suggestions and builds, for up to hours, and runs at most once per exercise. */
    private static final int LOOP_WORKERS = 2;

    private final String preset;

    public SandboxPolicySuggestionConfiguration(@Value("${" + LLM_PRESET_KEY + ":}") String preset) {
        this.preset = preset;
    }

    @Override
    public List<LlmPresetAssignment> llmPresetAssignments() {
        return List.of(LlmPresetAssignment.ofSingle(LLM_PRESET_KEY, preset, LlmPresetAssignment.Usage.CHAT));
    }

    /**
     * The executor that runs the suggestions, apart from the shared executor: a suggestion takes as long as the model needs, which would hold a shared
     * worker for minutes. A suggestion that finds the workers and the queue full is rejected, which the service reports to the instructor.
     * <p>
     * In the {@code test} profile it is a {@link SyncTaskExecutor}, so that a test sees the finished suggestion right after the request that started it.
     *
     * @param environment the environment
     * @return a synchronous executor under the {@code test} profile, otherwise a dedicated bounded thread pool
     */
    @Bean(name = EXECUTOR)
    public Executor sandboxPolicySuggestionExecutor(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of(SPRING_PROFILE_TEST))) {
            return new SyncTaskExecutor();
        }
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(WORKERS);
        executor.setMaxPoolSize(WORKERS);
        executor.setQueueCapacity(QUEUED_SUGGESTIONS);
        executor.setThreadNamePrefix("sandbox-suggestion-");
        return new ExceptionHandlingAsyncTaskExecutor(executor);
    }

    /**
     * The executor that runs the automatic applications of suggestions, apart from the one of the suggestions: an application waits for its suggestions,
     * which need a worker of that executor themselves, and for builds, so it must not hold one of their workers. It has no queue, so a start either gets a
     * worker or is refused.
     * <p>
     * In the {@code test} profile it is a {@link SyncTaskExecutor}, like the one of the suggestions.
     *
     * @param environment the environment
     * @return a synchronous executor under the {@code test} profile, otherwise a dedicated bounded thread pool
     */
    @Bean(name = LOOP_EXECUTOR)
    public Executor sandboxPolicySuggestionLoopExecutor(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of(SPRING_PROFILE_TEST))) {
            return new SyncTaskExecutor();
        }
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(LOOP_WORKERS);
        executor.setMaxPoolSize(LOOP_WORKERS);
        // No application waits in a queue: one that waited could count as interrupted before a worker took it, because only a running one reports. A start
        // that finds every worker busy is refused instead, which the service reports to the instructor.
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("sandbox-suggestion-loop-");
        return new ExceptionHandlingAsyncTaskExecutor(executor);
    }
}
