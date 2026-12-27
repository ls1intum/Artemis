package de.tum.cit.aet.artemis.assessment.dto.dashboard;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;

/** One row per exercise and request type. Only submitted responses close requests. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseComplaintCountDTO(long exerciseId, ComplaintType type, long total, long answered) {
}
