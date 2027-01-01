package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.Set;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.format.annotation.DateTimeFormat;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.Explode;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/** The last deadline and ID of the newer page form a cursor, including when several exercises share a deadline. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExercisePeerFilterDTO(@Parameter(description = "Part of the exercise title") String search,
        @Parameter(description = "Exercise type, all types if it is left out. An unknown value matches no exercise.", schema = @Schema(implementation = ExerciseType.class)) String type,
        @Parameter(description = "IDs of the exercises to leave out, separated by commas", array = @ArraySchema(schema = @Schema(implementation = Long.class, minimum = "1")), explode = Explode.FALSE) Set<@NotNull @Positive Long> excludedIds,
        @Parameter(description = "Deadline of the last exercise of the newer page") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) ZonedDateTime before,
        @Parameter(description = "ID of the last exercise of the newer page") @Positive Long beforeId) {

    public ExercisePeerFilterDTO {
        search = search == null ? "" : search.strip();
        type = type == null ? "" : type;
        excludedIds = excludedIds == null ? Set.of() : excludedIds;
    }
}
