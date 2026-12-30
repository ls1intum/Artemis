package de.tum.cit.aet.artemis.atlas.dto.atlasAgent;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for representing a single message in the conversation history.
 * Uses unified array-based approach for both competencies and relations.
 *
 * @param content                The message content
 * @param isUser                 Whether the message is from the user (true) or the agent (false)
 * @param competencyPreviews     Optional list of competency preview data
 * @param relationPreviews       Optional list of relation preview data
 * @param relationGraphPreview   Optional relation graph preview data
 * @param exerciseMappingPreview Optional exercise-to-competency mapping preview data
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AtlasAgentHistoryMessageDTO(String content, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isUser,
        @Nullable List<CompetencyPreviewDTO> competencyPreviews, @Nullable List<CompetencyRelationPreviewDTO> relationPreviews,
        @Nullable RelationGraphPreviewDTO relationGraphPreview, @Nullable ExerciseCompetencyMappingDTO exerciseMappingPreview) {

}
