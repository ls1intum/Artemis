package de.tum.cit.aet.artemis.metis.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignments;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetDestination;
import de.tum.cit.aet.artemis.core.config.llm.LlmProperties;

/** Registers every configured Metis route for startup validation by the shared LLM catalog. */
@Configuration
@Conditional(MetisEnabled.class)
@Lazy
public class MetisLlmConfiguration implements LlmPresetAssignments {

    private final MetisProperties properties;

    private final LlmProperties catalog;

    public MetisLlmConfiguration(MetisProperties properties, LlmProperties catalog) {
        this.catalog = catalog;
        this.properties = properties;
    }

    @Override
    public List<LlmPresetAssignment> llmPresetAssignments() {
        if (!properties.llmPreset().isEmpty()) {
            if (!properties.localLlmPreset().isEmpty() || !properties.cloudLlmPreset().isEmpty()) {
                throw new IllegalStateException("Remove artemis.metis.llm-preset when using local-llm-preset or cloud-llm-preset.");
            }
            if (properties.llm().hosting() == null) {
                throw new IllegalStateException("Set artemis.metis.llm.hosting explicitly for artemis.metis.llm-preset or use local-llm-preset or cloud-llm-preset.");
            }
            validateHosting();
            return List.of(LlmPresetAssignment.ofSingle("artemis.metis.llm-preset", properties.llmPreset(), LlmPresetAssignment.Usage.CHAT));
        }
        if (properties.llm().hosting() != null) {
            throw new IllegalStateException("Remove artemis.metis.llm.hosting when using local-llm-preset or cloud-llm-preset.");
        }
        List<LlmPresetAssignment> assignments = new ArrayList<>();
        if (!properties.localLlmPreset().isEmpty()) {
            assignments.add(LlmPresetAssignment.ofSingle("artemis.metis.local-llm-preset", properties.localLlmPreset(), LlmPresetAssignment.Usage.CHAT));
        }
        if (!properties.cloudLlmPreset().isEmpty()) {
            assignments.add(LlmPresetAssignment.ofSingle("artemis.metis.cloud-llm-preset", properties.cloudLlmPreset(), LlmPresetAssignment.Usage.CHAT));
        }
        if (assignments.isEmpty()) {
            throw new IllegalStateException("Configure artemis.metis.local-llm-preset or artemis.metis.cloud-llm-preset before enabling Metis.");
        }
        if (properties.localLlmPreset().equals(properties.cloudLlmPreset())) {
            throw new IllegalStateException("Use different presets for local and cloud inference in Metis.");
        }
        validateHosting();
        return assignments;
    }

    private void validateHosting() {
        var cloud = LlmPresetDestination.of(catalog, properties.cloudPreset());
        if (cloud != null && cloud != LlmPresetDestination.AZURE_HTTPS) {
            throw new IllegalStateException("The Metis cloud preset must use an HTTPS Azure OpenAI or Microsoft Foundry endpoint covered by the account AI choice.");
        }
        var local = LlmPresetDestination.of(catalog, properties.localPreset());
        if (local != null && local != LlmPresetDestination.UNCLASSIFIED) {
            throw new IllegalStateException("The Metis local preset must use a valid endpoint on university infrastructure. Azure and public OpenAI endpoints are not allowed.");
        }
    }
}
