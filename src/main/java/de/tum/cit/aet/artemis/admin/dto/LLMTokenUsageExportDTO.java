package de.tum.cit.aet.artemis.admin.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;

/** One request with its trace metadata. Traces without requests still produce a header-only export. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LLMTokenUsageExportDTO(long traceId, @Nullable LLMServiceType serviceType, @Nullable Long userId, @Nullable Long exerciseId, @Nullable ZonedDateTime time,
        @Nullable Long requestId, @Nullable String model, @Nullable String pipeline, @Nullable Integer inputTokens, @Nullable Integer outputTokens,
        @Nullable Integer cachedInputTokens, @Nullable Integer cacheWriteInputTokens, @Nullable Double totalCostUsd) {
}
