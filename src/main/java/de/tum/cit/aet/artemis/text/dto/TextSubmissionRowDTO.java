package de.tum.cit.aet.artemis.text.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;

/** The columns of a text submission. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TextSubmissionRowDTO(long id, @Nullable String text, @Nullable Language language, @Nullable Boolean submitted, @Nullable ZonedDateTime submissionDate,
        @Nullable SubmissionType type) {

    /** A submission without a stored value is not submitted. */
    public TextSubmissionRowDTO {
        submitted = Boolean.TRUE.equals(submitted);
    }
}
