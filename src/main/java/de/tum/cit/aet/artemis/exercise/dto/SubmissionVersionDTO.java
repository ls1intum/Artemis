package de.tum.cit.aet.artemis.exercise.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A DTO representing a submission version.
 *
 * @param id          the id of the submission version
 * @param createdDate the date the submission version was created
 * @param content     the content of the submission version
 * @param submission  the submission DTO, the submission version belongs to
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionVersionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdDate,
        String content, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SubmissionWithParticipationDTO submission) {

    /** The submission reference is shared by the entire history and has already been loaded for authorization. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record VersionRowDTO(long id, Instant createdDate, String content) {
    }
}
