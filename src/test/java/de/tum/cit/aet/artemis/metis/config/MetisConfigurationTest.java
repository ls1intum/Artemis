package de.tum.cit.aet.artemis.metis.config;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.async.ExceptionHandlingAsyncTaskExecutor;
import de.tum.cit.aet.artemis.metis.domain.MetisQuestion;
import de.tum.cit.aet.artemis.metis.util.MetisTestProperties;

class MetisConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner().withUserConfiguration(MetisConfiguration.class)
            .withPropertyValues("artemis.metis.enabled=true");

    @Test
    void shouldBindThePresetWithoutSurroundingWhitespace() {
        contextRunner.withPropertyValues("artemis.metis.local-llm-preset= selfhosted ").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(MetisProperties.class).localLlmPreset()).isEqualTo("selfhosted");
        });
    }

    @Test
    void shouldFailWhenAnUnknownKeyIsConfigured() {
        contextRunner.withPropertyValues("artemis.metis.llm.unknown=x").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(UnboundConfigurationPropertiesException.class);
        });
    }

    /**
     * The endpoint, its key, the model and its options belong to the preset under {@code artemis.llm}. A file that still gives Metis one of its own
     * stops the server instead of leaving the administrator with a model that is not the one the file names.
     */
    @ParameterizedTest
    @ValueSource(strings = { "base-url=http://localhost:11434/v1", "api-key=secret", "model=qwen3-coder:30b", "temperature=0.2" })
    void shouldRefuseAnEndpointOrAModelOfItsOwn(String keyOfAnOwnEndpoint) {
        contextRunner.withPropertyValues("artemis.metis.llm." + keyOfAnOwnEndpoint).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(UnboundConfigurationPropertiesException.class);
        });
    }

    @Test
    void shouldFailWhenTheConcurrentTasksAreNegative() {
        contextRunner.withPropertyValues("artemis.metis.generation.max-concurrent-tasks=-1").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @Test
    void shouldRefuseAnAnswerLengthThatTheColumnOfAnAnswerCannotHold() {
        contextRunner.withPropertyValues("artemis.metis.conversation.max-answer-characters=" + MetisQuestion.MAX_ANSWER_TEXT_LENGTH)
                .run(context -> assertThat(context.getBean(MetisProperties.class).conversation().maxAnswerCharacters()).isEqualTo(MetisQuestion.MAX_ANSWER_TEXT_LENGTH));
        contextRunner.withPropertyValues("artemis.metis.conversation.max-answer-characters=" + (MetisQuestion.MAX_ANSWER_TEXT_LENGTH + 1)).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @Test
    void shouldCreateNothingWhenTheModuleIsDisabled() {
        new ApplicationContextRunner().withUserConfiguration(MetisConfiguration.class).withPropertyValues("artemis.metis.enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(MetisProperties.class).doesNotHaveBean(MetisConfiguration.METIS_TASK_EXECUTOR);
        });
    }

    @Test
    void shouldBindTheDefaultsOfTheRecord() {
        contextRunner.run(context -> {
            MetisProperties properties = context.getBean(MetisProperties.class);
            assertThat(properties.enabled()).isTrue();
            assertThat(properties.llmPreset()).as("no preset is assigned by default").isEmpty();
            assertThat(properties.localPreset()).isEmpty();
            assertThat(properties.cloudPreset()).isEmpty();
            assertThat(properties.llm().hosting()).isNull();
            assertThat(properties.llm().batchTimeoutSeconds()).isEqualTo(180);
            assertThat(properties.llm().interactiveTimeoutSeconds()).isEqualTo(60);
            assertThat(properties.llm().batchMaxRetries()).isEqualTo(2);
            assertThat(properties.llm().maxConcurrentCalls()).isEqualTo(4);
            assertThat(properties.llm().interactivePermitWaitSeconds()).isEqualTo(10);
            assertThat(properties.generation().schedulerEnabled()).isTrue();
            assertThat(properties.generation().pollIntervalSeconds()).isEqualTo(30);
            assertThat(properties.generation().delayAfterDueDateSeconds()).isEqualTo(60);
            assertThat(properties.generation().enableDelayMinutes()).isEqualTo(10);
            assertThat(properties.generation().horizonDays()).isEqualTo(30);
            assertThat(properties.generation().maxConcurrentTasks()).isEqualTo(2);
            assertThat(properties.generation().minChangedLines()).isEqualTo(5);
            assertThat(properties.generation().maxFocusFileCharacters()).isEqualTo(12000);
            assertThat(properties.generation().maxPromptCharacters()).isEqualTo(60000);
            assertThat(properties.generation().maxProblemStatementCharacters()).isEqualTo(6000);
            assertThat(properties.generation().maxTransientFailures()).isEqualTo(3);
            assertThat(properties.conversation().answerGraceSeconds()).isEqualTo(15);
            assertThat(properties.conversation().maxAnswerCharacters()).isEqualTo(5000);
            assertThat(properties.answerSettleTime()).isEqualTo(Duration.ofSeconds(85));
            // the unit test helper binds exactly what the application binds
            assertThat(MetisTestProperties.with(Map.of("enabled", "true"))).isEqualTo(properties);
        });
    }

    @Test
    void shouldBindTheHostingRegardlessOfCase() {
        contextRunner.withPropertyValues("artemis.metis.llm.hosting=cloud").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(MetisProperties.class).llm().hosting()).isEqualTo(MetisProperties.Hosting.CLOUD);
        });
    }

    @Test
    void shouldRunTasksSynchronouslyUnderTheTestProfile() {
        contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles(SPRING_PROFILE_TEST))
                .run(context -> assertThat(context.getBean(MetisConfiguration.METIS_TASK_EXECUTOR, Executor.class)).isInstanceOf(SyncTaskExecutor.class));
    }

    @Test
    void shouldSizeThePoolAndTheQueueByTheConcurrentTasks() {
        contextRunner.withPropertyValues("artemis.metis.generation.max-concurrent-tasks=3").run(context -> {
            Executor executor = context.getBean(MetisConfiguration.METIS_TASK_EXECUTOR, Executor.class);
            assertThat(executor).isInstanceOf(ExceptionHandlingAsyncTaskExecutor.class);
            ThreadPoolTaskExecutor pool = (ThreadPoolTaskExecutor) ReflectionTestUtils.getField(executor, "executor");
            assertThat(pool).isNotNull();
            assertThat(pool.getCorePoolSize()).isEqualTo(3);
            assertThat(pool.getMaxPoolSize()).isEqualTo(3);
            assertThat(pool.getQueueCapacity()).isEqualTo(3);
            assertThat(pool.getThreadNamePrefix()).isEqualTo("metis-");
            // generation must never fall back to running on the submitting thread
            assertThat(pool.getThreadPoolExecutor().getRejectedExecutionHandler()).isInstanceOf(ThreadPoolExecutor.AbortPolicy.class);
        });
    }

    @Test
    void shouldRejectATaskWhenThePoolAndTheQueueAreFull() {
        contextRunner.withPropertyValues("artemis.metis.generation.max-concurrent-tasks=1").run(context -> {
            Executor executor = context.getBean(MetisConfiguration.METIS_TASK_EXECUTOR, Executor.class);
            CountDownLatch running = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            try {
                executor.execute(() -> {
                    running.countDown();
                    awaitQuietly(release);
                });
                assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
                // the successor a finishing task submits while its own thread is still busy waits in the queue
                executor.execute(() -> awaitQuietly(release));
                assertThatThrownBy(() -> executor.execute(() -> {
                })).isInstanceOf(RejectedExecutionException.class);
            }
            finally {
                release.countDown();
            }
        });
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
