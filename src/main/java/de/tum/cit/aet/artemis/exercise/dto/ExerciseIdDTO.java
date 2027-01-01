package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The id of an exercise that a search found. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseIdDTO(long id) {
}
