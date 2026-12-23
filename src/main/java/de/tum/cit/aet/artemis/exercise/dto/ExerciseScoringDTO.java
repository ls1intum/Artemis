package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/** Exercise fields required to group participant scores and calculate the course denominator. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseScoringDTO(long id, ExerciseMode mode, IncludedInOverallScore includedInOverallScore, double maxPoints) {
}
