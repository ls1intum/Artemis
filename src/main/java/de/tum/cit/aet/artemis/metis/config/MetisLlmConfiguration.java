package de.tum.cit.aet.artemis.metis.config;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignment;
import de.tum.cit.aet.artemis.core.config.llm.LlmPresetAssignments;

/**
 * The LLM preset of Metis under {@code artemis.metis.llm-preset}. Metis sends the code and the answers of students to this model, so the
 * administrator always assigns it explicitly; there is no {@code default}. The server does not start with the module enabled and the key missing.
 */
@Configuration
@Conditional(MetisEnabled.class)
@Lazy
public class MetisLlmConfiguration implements LlmPresetAssignments {

    /** The key that assigns the preset of Metis. */
    public static final String KEY = "artemis.metis.llm-preset";

    private final String preset;

    public MetisLlmConfiguration(MetisProperties properties) {
        this.preset = properties.llmPreset();
    }

    @Override
    public List<LlmPresetAssignment> llmPresetAssignments() {
        return List.of(LlmPresetAssignment.ofSingle(KEY, preset, LlmPresetAssignment.Usage.CHAT));
    }
}
