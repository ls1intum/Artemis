package de.tum.cit.aet.artemis.exercise.dto;

import java.util.List;

import org.jspecify.annotations.NonNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/** No peer identifiers or individual peer results leave the application server. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExercisePeerComparisonDTO(
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, description = "Left out if no exercise matches") @NonNull List<ExercisePeerScoreDTO> exercises,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int groupCount, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int peerCount,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasMore) {
}
