package de.tum.cit.aet.artemis.metis.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignments;

/** Registers every configured Metis route for startup validation by the shared LLM catalog. */
@Configuration
@Conditional(MetisEnabled.class)
@Lazy
public class MetisLlmConfiguration implements LlmPresetAssignments {

    private final MetisProperties properties;

    public MetisLlmConfiguration(MetisProperties properties) {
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
        return assignments;
    }
}
