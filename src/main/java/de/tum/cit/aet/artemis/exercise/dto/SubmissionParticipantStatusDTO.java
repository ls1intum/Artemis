package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Tells whether the user a submission belongs to still exists.
 *
 * @param submissionId the submission
 * @param active       whether a user with the login of the student exists and is not deleted; false for a team
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionParticipantStatusDTO(long submissionId, boolean active) {
}
