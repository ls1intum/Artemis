package de.tum.cit.aet.artemis.hyperion.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Dedicated executor for quiz question pool builds.
 * <p>
 * A build issues one model call per batch of questions it generates and one per batch it checks, so it runs for minutes and must not
 * occupy the shared task executor. It has one thread per lane of the overnight run that {@code HyperionQuizQuestionPoolScheduleService}
 * starts on this executor ({@code artemis.hyperion.quiz-pool.schedule-lanes}) and one more, so a manual build is not queued behind the
 * overnight run. Builds of different courses may run in parallel; builds of the same course are serialised by
 * {@code HyperionQuizQuestionPoolBuildService}.
 */
@Configuration
@Conditional(HyperionEnabled.class)
@Lazy
public class HyperionQuizQuestionPoolAsyncConfiguration {

    /**
     * Bounded pool for quiz question pool builds.
     *
     * @param lanes the courses the overnight run builds at the same time; the scheduling node checks the range at startup
     * @return the executor used by {@code HyperionQuizQuestionPoolTaskService.runBuildAsync} and the overnight run
     */
    @Bean("hyperionQuizQuestionPoolTaskExecutor")
    public ThreadPoolTaskExecutor hyperionQuizQuestionPoolTaskExecutor(@Value("${artemis.hyperion.quiz-pool.schedule-lanes:2}") int lanes) {
        int threads = Math.max(1, lanes) + 1;
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(16);
        executor.setThreadNamePrefix("quiz-pool-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
