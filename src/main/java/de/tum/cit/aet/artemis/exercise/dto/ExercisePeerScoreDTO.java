package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import io.swagger.v3.oas.annotations.media.Schema;

/** Nullable scores distinguish missing evidence from an assessed zero. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExercisePeerScoreDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long exerciseId, @Nullable String exerciseTitle,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ExerciseType exerciseType, @Nullable ZonedDateTime releaseDate,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ZonedDateTime deadline, @Nullable Double ownScore, @Nullable Double peerAverage,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long peerCount) {
}
