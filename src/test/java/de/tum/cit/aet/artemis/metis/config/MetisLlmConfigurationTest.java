package de.tum.cit.aet.artemis.metis.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

import de.tum.cit.aet.artemis.core.config.llm.LlmConfigurationValidator;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignments;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Api;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Endpoint;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.EndpointType;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties.Preset;
import de.tum.cit.aet.artemis.metis.util.MetisTestProperties;

class MetisLlmConfigurationTest {

    private static final LlmProperties CATALOG = new LlmProperties(
            Map.of("local", new Endpoint(EndpointType.OPENAI, "http://localhost:11434/v1", "", Duration.ofSeconds(300), 3, null, null, Map.of(), List.of())),
            Map.of("selfhosted", new Preset("local", "qwen3-coder:30b", Api.RESPONSES, null, 0.2, null, null, null, null, null, null), "embed",
                    new Preset("local", "qwen3-embedding:0.6b", Api.EMBEDDINGS, null, null, null, null, null, null, null, null)),
            null);

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner().withUserConfiguration(MetisConfiguration.class, MetisLlmConfiguration.class);

    @Test
    void shouldAssignThePresetOfTheKeyForChatCalls() {
        contextRunner.withPropertyValues("artemis.metis.enabled=true", "artemis.metis.llm-preset=selfhosted").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(LlmPresetAssignments.class).llmPresetAssignments())
                    .containsExactly(new LlmPresetAssignment("artemis.metis.llm-preset", null, "selfhosted", false, LlmPresetAssignment.Usage.CHAT, false));
        });
    }

    @Test
    void shouldAssignNothingWhenTheModuleIsDisabled() {
        contextRunner.withPropertyValues("artemis.metis.enabled=false", "artemis.metis.llm-preset=selfhosted")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(LlmPresetAssignments.class));
    }

    @Test
    void shouldLetTheServerStartWithAChatPresetOfTheCatalog() {
        assertThatCode(() -> validate("selfhosted")).doesNotThrowAnyException();
    }

    /**
     * Metis sends the code and the answers of students to its model, so nothing stands in for a preset the administrator did not assign: the startup
     * validation of the LLM configuration stops the server and names the key.
     */
    @Test
    void shouldStopTheServerWhenTheModuleIsEnabledWithoutItsPreset() {
        assertThatIllegalStateException().isThrownBy(() -> validate("")).withMessageContaining("Missing preset assignments")
                .withMessageContaining("artemis.metis.llm-preset: <preset>");
    }

    @Test
    void shouldStopTheServerWhenThePresetIsNotInTheCatalog() {
        assertThatIllegalStateException().isThrownBy(() -> validate("unknown")).withMessageContaining("artemis.metis.llm-preset names the unknown preset unknown");
    }

    @Test
    void shouldStopTheServerWhenThePresetIsAnEmbeddingsPreset() {
        assertThatIllegalStateException().isThrownBy(() -> validate("embed")).withMessageContaining("artemis.metis.llm-preset needs a chat preset");
    }

    private static void validate(String preset) {
        var assignments = new MetisLlmConfiguration(MetisTestProperties.with(Map.of("llm-preset", preset)));
        new LlmConfigurationValidator(CATALOG, List.of(assignments), new MockEnvironment()).validate();
    }
}
