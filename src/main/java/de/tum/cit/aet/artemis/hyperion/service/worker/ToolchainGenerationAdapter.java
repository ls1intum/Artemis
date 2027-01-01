package de.tum.cit.aet.artemis.hyperion.service.worker;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.hyperion.protocol.GenerationToolchain;

/** Qualified language/toolchain implementation, including its authoring and mandatory verification policy. */
public interface ToolchainGenerationAdapter extends GenerationEngine {

    /** @return the exact capability this adapter implements */
    GenerationToolchain toolchain();

    /**
     * Qualifies this adapter once at startup. The primary profile uses the supervisor's sandbox.
     *
     * @param primary whether the operator selected this as the primary profile
     * @return an additional image digest, or null for a primary or unavailable profile
     */
    default @Nullable String prepareImage(boolean primary) {
        return null;
    }
}
