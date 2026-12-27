package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Course assessment prefers on-time submissions, but must still offer late work once those are exhausted. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AssessmentCandidateDTO(long submissionId, boolean onTime) {
}
