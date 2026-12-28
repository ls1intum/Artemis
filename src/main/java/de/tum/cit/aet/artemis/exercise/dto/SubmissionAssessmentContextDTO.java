package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionAssessmentContextDTO(Long participationId, Long exerciseId, boolean programming, boolean hasResult, boolean testRun) {
}
