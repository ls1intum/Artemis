package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.ComplaintDTO;

/**
 * A submission together with the complaint that was filed against it, as the assessment dashboard lists them.
 *
 * @param submission the submission, already anonymized by the caller
 * @param complaint  the complaint, already anonymized by the caller
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionWithComplaintDTO(SubmissionResponseDTO submission, ComplaintDTO complaint) {
}
