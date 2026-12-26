package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A student whose graded participation has reached the requested preparation state. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StartedExerciseDTO(long exerciseId, long studentId) {
}
