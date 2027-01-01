package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A student participation with the exercise it belongs to.
 *
 * @param participation the participation and its participant
 * @param exerciseId    the exercise of the participation
 * @param attempt       the number of the attempt, for test exams
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseParticipationRowDTO(ParticipationRowDTO participation, long exerciseId, int attempt) {
}
