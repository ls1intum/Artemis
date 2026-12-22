package de.tum.cit.aet.artemis.metis.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    private static final LlmProperties CATALOG = catalog("https://example.openai.azure.com");

    private static LlmProperties catalog(String cloudUrl) {
        return catalog(cloudUrl, EndpointType.MICROSOFT_FOUNDRY);
    }

    private static LlmProperties catalog(String cloudUrl, EndpointType type) {
        return new LlmProperties(
                Map.of("local", new Endpoint(EndpointType.OPENAI, "http://localhost:11434/v1", "", Duration.ofSeconds(300), 3, null, null, Map.of(), List.of()), "azure",
                        new Endpoint(type, cloudUrl, "key", Duration.ofSeconds(300), 3, null, null, Map.of(), List.of())),
                Map.of("external", new Preset("azure", "example", Api.RESPONSES, null, 0.2, null, null, null, null, null, null), "selfhosted",
                        new Preset("local", "qwen3-coder:30b", Api.RESPONSES, null, 0.2, null, null, null, null, null, null), "embed",
                        new Preset("local", "qwen3-embedding:0.6b", Api.EMBEDDINGS, null, null, null, null, null, null, null, null)),
                null);
    }

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner().withBean(LlmProperties.class, () -> CATALOG)
            .withUserConfiguration(MetisConfiguration.class, MetisLlmConfiguration.class);

    @Test
    void shouldRegisterBothPresetsForChat() {
        contextRunner.withPropertyValues("artemis.metis.enabled=true", "artemis.metis.local-llm-preset= selfhosted ", "artemis.metis.cloud-llm-preset=external").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(LlmPresetAssignments.class).llmPresetAssignments()).containsExactly(
                    LlmPresetAssignment.ofSingle("artemis.metis.local-llm-preset", "selfhosted", LlmPresetAssignment.Usage.CHAT),
                    LlmPresetAssignment.ofSingle("artemis.metis.cloud-llm-preset", "external", LlmPresetAssignment.Usage.CHAT));
        });
    }

    @Test
    void shouldAssignNothingWhenTheModuleIsDisabled() {
        contextRunner.withPropertyValues("artemis.metis.enabled=false").run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(LlmPresetAssignments.class));
    }

    @Test
    void shouldAcceptASingleExplicitRoute() {
        assertThatCode(() -> validate(Map.of("local-llm-preset", "selfhosted"))).doesNotThrowAnyException();
        assertThatCode(() -> validate(Map.of("cloud-llm-preset", "external"))).doesNotThrowAnyException();
        assertThatCode(() -> validate(Map.of("llm-preset", "selfhosted", "llm.hosting", "local"))).doesNotThrowAnyException();
    }

    @Test
    void shouldStopTheServerWhenNeitherRouteIsConfigured() {
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("local-llm-preset", " "))).withMessageContaining("artemis.metis.local-llm-preset")
                .withMessageContaining("artemis.metis.cloud-llm-preset");
    }

    @Test
    void shouldRejectAnUnclassifiedLegacyPreset() {
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("llm-preset", "selfhosted"))).withMessageContaining("artemis.metis.llm.hosting");
    }

    @Test
    void shouldRejectConflictingDeclarations() {
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("llm.hosting", "LOCAL", "cloud-llm-preset", "external")))
                .withMessageContaining("artemis.metis.llm.hosting");
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("llm-preset", "selfhosted", "llm.hosting", "CLOUD", "local-llm-preset", "local")))
                .withMessageContaining("artemis.metis.llm-preset");
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("local-llm-preset", "selfhosted", "cloud-llm-preset", "selfhosted")))
                .withMessageContaining("different presets");
    }

    @Test
    void shouldValidateEachConfiguredRouteAgainstTheCatalog() {
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("local-llm-preset", "selfhosted", "cloud-llm-preset", "unknown")))
                .withMessageContaining("artemis.metis.cloud-llm-preset names the unknown preset unknown");
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("local-llm-preset", "embed", "cloud-llm-preset", "external")))
                .withMessageContaining("artemis.metis.local-llm-preset needs a chat preset");
    }

    @Test
    void shouldApplyTheSameHostingChecksToLegacyAndExplicitAssignments() {
        assertThatCode(() -> validate(Map.of("llm-preset", "external", "llm.hosting", "cloud"))).doesNotThrowAnyException();
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("llm-preset", "selfhosted", "llm.hosting", "cloud"))).withMessageContaining("HTTPS Azure");
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("cloud-llm-preset", "selfhosted"))).withMessageContaining("HTTPS Azure");
        assertThatIllegalStateException().isThrownBy(() -> validate(Map.of("local-llm-preset", "external"))).withMessageContaining("university infrastructure");
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://example.org", "http://example.openai.azure.com", "https://example.openai.azure.com.example.org",
            "https://example.openai.azure.com@example.org", "invalid url" })
    void shouldCheckTheActualCloudDestinationEvenForTheFoundryProtocol(String url) {
        var config = new MetisLlmConfiguration(MetisTestProperties.with(Map.of("cloud-llm-preset", "external")), catalog(url));
        assertThatIllegalStateException().isThrownBy(config::llmPresetAssignments).withMessageContaining("HTTPS Azure");
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://api.openai.com/v1", "http://example.openai.azure.com", "https://EXAMPLE.SERVICES.AI.AZURE.COM./v1",
            "https://example.cognitiveservices.azure.com" })
    void shouldRejectKnownCloudHostsDisguisedAsLocalOpenAiServers(String url) {
        var catalog = catalog(url, EndpointType.OPENAI);
        for (var settings : List.of(Map.of("local-llm-preset", "external"), Map.of("llm-preset", "external", "llm.hosting", "local"))) {
            var config = new MetisLlmConfiguration(MetisTestProperties.with(settings), catalog);
            assertThatIllegalStateException().isThrownBy(config::llmPresetAssignments).withMessageContaining("university infrastructure");
        }
    }

    private static void validate(Map<String, String> settings) {
        var assignments = new MetisLlmConfiguration(MetisTestProperties.with(settings), CATALOG);
        new LlmConfigurationValidator(CATALOG, List.of(assignments), new MockEnvironment()).validate();
    }
}
