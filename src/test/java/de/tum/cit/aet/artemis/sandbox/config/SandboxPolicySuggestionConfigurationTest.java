package de.tum.cit.aet.artemis.sandbox.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.mock.env.MockEnvironment;

import de.tum.cit.aet.artemis.core.async.ExceptionHandlingAsyncTaskExecutor;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;

class SandboxPolicySuggestionConfigurationTest {

    @Test
    void assignsItsPresetForChatRequests() {
        SandboxPolicySuggestionConfiguration configuration = new SandboxPolicySuggestionConfiguration("selfhosted");

        assertThat(configuration.llmPresetAssignments())
                .containsExactly(LlmPresetAssignment.ofSingle("artemis.sandbox.policy-suggestion.llm-preset", "selfhosted", LlmPresetAssignment.Usage.CHAT));
        // Without a preset, the assignment is reported as missing, which stops the server at startup instead of failing the first suggestion.
        assertThat(new SandboxPolicySuggestionConfiguration("").llmPresetAssignments().getFirst().preset()).isNull();
    }

    @Test
    void runsSuggestionsOnWorkersOfItsOwn() throws Exception {
        Executor executor = new SandboxPolicySuggestionConfiguration("selfhosted").sandboxPolicySuggestionExecutor(new MockEnvironment());

        assertThat(executor).isInstanceOf(ExceptionHandlingAsyncTaskExecutor.class);
        ExceptionHandlingAsyncTaskExecutor workers = (ExceptionHandlingAsyncTaskExecutor) executor;
        workers.afterPropertiesSet();
        try {
            CompletableFuture<String> worker = new CompletableFuture<>();
            workers.execute(() -> worker.complete(Thread.currentThread().getName()));
            // A suggestion waits for the model for minutes, so it must not run in the thread of the request that starts it.
            assertThat(worker.get(10, TimeUnit.SECONDS)).startsWith("sandbox-suggestion-");
        }
        finally {
            workers.destroy();
        }
    }

    @Test
    void runsSuggestionsWithinTheRequestInTests() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");

        Executor executor = new SandboxPolicySuggestionConfiguration("selfhosted").sandboxPolicySuggestionExecutor(environment);

        assertThat(executor).isInstanceOf(SyncTaskExecutor.class);
    }
}
