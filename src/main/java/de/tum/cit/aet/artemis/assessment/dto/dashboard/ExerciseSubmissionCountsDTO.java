package de.tum.cit.aet.artemis.assessment.dto.dashboard;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Distinct submitted participations on either side of the exercise due date. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseSubmissionCountsDTO(long exerciseId, long onTime, long late) {
}
