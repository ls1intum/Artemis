package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A result with its assessor as the submission details report it.
 *
 * @param result   the result
 * @param assessor the assessor, null for a result without one
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionResultWithAssessorRowDTO(SubmissionResultRowDTO result, @Nullable ParticipantUserDTO assessor) {

    /** The query creates the joined assessor even if it does not exist. */
    public SubmissionResultWithAssessorRowDTO {
        assessor = result.assessorId() == null ? null : assessor;
    }
}
