package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.model.ChatModel;

import de.tum.cit.aet.artemis.aiworker.api.WorkloadApi;
import de.tum.cit.aet.artemis.core.service.llm.LlmClientService;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationAssignment;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationParameters;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.ProviderFailureCooldown;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.RepairModel;

/** Model selection, spend and deadline policy shared by all authoring tools. */
public final class WorkerGenerationPolicy {

    private final LlmClientService llmClientService;

    private final ProviderFailureCooldown cooldown = new ProviderFailureCooldown() {

        private final Map<String, Instant> deadlines = new ConcurrentHashMap<>();

        @Override
        public @Nullable Instant cooldownUntil(String key) {
            Instant deadline = deadlines.get(key);
            return deadline != null && deadline.isAfter(Instant.now()) ? deadline : null;
        }

        @Override
        public void startCooldown(String key, Instant until) {
            deadlines.entrySet().removeIf(entry -> !entry.getValue().isAfter(Instant.now()));
            deadlines.put(key, until);
        }
    };

    public WorkerGenerationPolicy(LlmClientService llmClientService) {
        this.llmClientService = llmClientService;
    }

    public ProviderFailureCooldown cooldown() {
        return cooldown;
    }

    /**
     * Resolves the preset core assigned to this run in the worker's own configuration. Core and workers must carry the same {@code artemis.llm} block; a
     * worker without the preset, or with transport retries for it, fails the run at its start instead of producing unaccounted calls.
     *
     * @param llmPreset the preset assigned by core
     * @return the configured chat model with transport retries disabled
     */
    public ChatModel workerModel(String llmPreset) {
        try {
            llmClientService.preset(llmPreset);
        }
        catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "This AI worker has no LLM preset '" + llmPreset + "' under artemis.llm.presets; configure the same artemis.llm block on core and workers", e);
        }
        if (llmClientService.effectiveMaxRetries(llmPreset) != 0) {
            throw new IllegalStateException("The LLM preset '" + llmPreset + "' enables transport retries; exercise generation needs max-retries 0 on the preset or its endpoint");
        }
        return llmClientService.chatModel(llmPreset);
    }

    /**
     * Resolves the run's repair preset like its primary preset, so a worker without it fails the run at its start rather than at the handoff. A repair preset equal to the
     * primary one would hand the repair to the same model, so it disables the handoff.
     *
     * @param parameters the authorized generation settings
     * @return the distinct repair model, or null when handoff is disabled
     */
    @Nullable
    public RepairModel repairModel(GenerationParameters parameters) {
        String repairPreset = parameters.repairLlmPreset();
        if (repairPreset == null || repairPreset.equals(parameters.llmPreset())) {
            return null;
        }
        ChatModel repair = workerModel(repairPreset);
        return new RepairModel(repairPreset, repair, repair.getOptions());
    }

    public static BooleanSupplier stopVerification(BooleanSupplier stopping, Instant authoringDeadline) {
        BooleanSupplier cancelled = stopping instanceof WorkloadApi.StopSignal signal ? signal.cancelled() : stopping;
        Instant drainDeadline = authoringDeadline.isAfter(Instant.MAX.minus(GenerationAssignment.AUTHORING_DRAIN_WINDOW)) ? Instant.MAX
                : authoringDeadline.plus(GenerationAssignment.AUTHORING_DRAIN_WINDOW);
        return () -> cancelled.getAsBoolean() || !Instant.now().isBefore(drainDeadline);
    }

    public static BooleanSupplier stopAuthoring(BooleanSupplier cancelled, WorkerUsageRecorder usage, Instant authoringDeadline) {
        return () -> cancelled.getAsBoolean() || usage.shouldStopAuthoring() || !Instant.now().isBefore(authoringDeadline);
    }

}
