package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One previous exercise attempt of the student starting a practice exam. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseAttemptIdDTO(long exerciseId, long participationId) {
}
