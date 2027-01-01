package de.tum.cit.aet.artemis.hyperion.service.worker;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_AIWORKER;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.hyperion.protocol.ExecutionIdentity;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationAssignment;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;

/** Routes each assignment to a qualified adapter on the shared worker. */
@Service
@Lazy
@Primary
@Profile(PROFILE_AIWORKER)
@ConditionalOnProperty(name = "artemis.aiworker.workload", havingValue = "hyperion-generation")
public class DefaultGenerationEngineService implements GenerationEngine {

    private final Map<GenerationToolchain, ToolchainGenerationAdapter> adapters;

    private final Map<String, String> additionalProfiles;

    public DefaultGenerationEngineService(@Value("${artemis.aiworker.profile}") String profile, List<ToolchainGenerationAdapter> adapters) {
        var primary = new GenerationToolchain(profile);
        var installed = new HashMap<GenerationToolchain, ToolchainGenerationAdapter>();
        var images = new HashMap<String, String>();
        for (var candidate : adapters) {
            var toolchain = candidate.toolchain();
            boolean selected = primary.equals(toolchain);
            String digest = candidate.prepareImage(selected);
            if (!selected) {
                if (digest == null) {
                    continue;
                }
                images.put(toolchain.id(), digest);
            }
            if (installed.putIfAbsent(toolchain, candidate) != null) {
                throw new IllegalArgumentException("Duplicate generation adapter: " + toolchain.id());
            }
        }
        if (!installed.containsKey(primary)) {
            throw new IllegalArgumentException("No installed generation adapter for toolchain: " + profile);
        }
        this.adapters = Map.copyOf(installed);
        additionalProfiles = Map.copyOf(images);
    }

    @Override
    public Map<String, String> additionalProfiles() {
        return additionalProfiles;
    }

    @Override
    public GenerationOutput generate(GenerationAssignment assignment, BooleanSupplier cancelled, GenerationObserver progress, Consumer<GenerationOutput> checkpoint) {
        var toolchain = assignment.brief().toolchain();
        var adapter = adapters.get(toolchain);
        String image = additionalProfiles.get(toolchain.id());
        if (adapter == null || image != null && !image.equals(assignment.imageDigest())) {
            throw new IllegalArgumentException("Assignment does not match this worker's toolchain");
        }
        return adapter.generate(assignment, cancelled, progress, checkpoint);
    }

    @Override
    public boolean requestCancel(ExecutionIdentity identity) {
        return adapters.values().stream().anyMatch(adapter -> adapter.requestCancel(identity));
    }
}
