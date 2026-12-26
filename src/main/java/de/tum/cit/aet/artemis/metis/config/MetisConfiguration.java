package de.tum.cit.aet.artemis.metis.config;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import de.tum.cit.aet.artemis.core.async.ExceptionHandlingAsyncTaskExecutor;

/**
 * Spring configuration of the Metis module: registers {@link MetisProperties} and builds the executor of the module.
 * <p>
 * The module has no client of an LLM provider of its own. {@link MetisLlmConfiguration} assigns a preset of {@code artemis.llm}, and
 * {@code MetisLlmService} gets the models of that preset from {@code LlmClientService}, so student code only ever reaches the model an
 * administrator assigned to Metis.
 */
@Lazy
@Configuration(proxyBeanMethods = false)
@Conditional(MetisEnabled.class)
@EnableConfigurationProperties(MetisProperties.class)
public class MetisConfiguration {

    /** Name of the executor bean that runs generation and rating backfill tasks. */
    public static final String METIS_TASK_EXECUTOR = "metisTaskExecutor";

    /**
     * The executor of the generation and rating backfill tasks.
     * <p>
     * Its pool and its queue both have the size {@code generation.max-concurrent-tasks}: a finishing task submits its
     * successor while its own thread is still busy, which a queue of zero would reject, and the dispatcher keeps queued
     * plus running tasks at the pool size. A full executor rejects (abort policy) instead of running the task on the
     * submitting thread, because generation must never run on the scheduler thread. The wrapper carries the submitter's
     * authentication over to the task. Under the {@code test} profile the tasks run synchronously on the caller.
     *
     * @param properties  the Metis configuration
     * @param environment the environment, to detect the test profile
     * @return the executor
     */
    @Bean(name = METIS_TASK_EXECUTOR)
    @Lazy
    Executor metisTaskExecutor(MetisProperties properties, Environment environment) {
        if (environment.acceptsProfiles(Profiles.of(SPRING_PROFILE_TEST))) {
            return new SyncTaskExecutor();
        }
        int size = properties.generation().maxConcurrentTasks();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(size);
        executor.setMaxPoolSize(size);
        executor.setQueueCapacity(size);
        executor.setThreadNamePrefix("metis-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        return new ExceptionHandlingAsyncTaskExecutor(executor);
    }
}
