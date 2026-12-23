package de.tum.cit.aet.artemis.exercise.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A DTO representing a submission version.
 *
 * @param id          the id of the submission version
 * @param createdDate the date the submission version was created
 * @param content     the content of the submission version
 * @param submission  the submission DTO, the submission version belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionVersionDTO(long id, Instant createdDate, String content, SubmissionWithParticipationDTO submission) {

    /** The submission reference is shared by the entire history and has already been loaded for authorization. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record VersionRowDTO(long id, Instant createdDate, String content) {
    }
}
