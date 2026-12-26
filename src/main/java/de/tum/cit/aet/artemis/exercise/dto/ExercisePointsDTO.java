package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/** Points and assessment eligibility for the course management detail view. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExercisePointsDTO(long id, IncludedInOverallScore includedInOverallScore, double maxPoints, boolean manualAssessment) {
}
