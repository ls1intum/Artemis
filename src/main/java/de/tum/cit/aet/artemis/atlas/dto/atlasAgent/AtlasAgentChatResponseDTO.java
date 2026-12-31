package de.tum.cit.aet.artemis.atlas.dto.atlasAgent;

import java.time.ZonedDateTime;
import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for Atlas Agent chat responses.
 * Contains the agent's message, preview data for competencies and relations, and metadata.
 * Uses unified array-based approach for both competencies and relations.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AtlasAgentChatResponseDTO(@Size(max = 10000) String message, @NotNull @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ZonedDateTime timestamp,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean competenciesModified, @Nullable List<CompetencyPreviewDTO> competencyPreviews,
        @Nullable List<CompetencyRelationPreviewDTO> relationPreviews, @Nullable RelationGraphPreviewDTO relationGraphPreview,
        @Nullable ExerciseCompetencyMappingDTO exerciseMappingPreview) {
}
