package de.tum.cit.aet.artemis.assessment.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The internal note of a result with its author.
 *
 * @param id               the id of the note
 * @param note             the text
 * @param creatorId        the id of the author
 * @param creatorLogin     the login of the author
 * @param creatorFirstName the first name of the author
 * @param creatorLastName  the last name of the author
 * @param creatorImageUrl  the stored profile picture of the author
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AssessmentNoteRowDTO(long id, @Nullable String note, @Nullable Long creatorId, @Nullable String creatorLogin, @Nullable String creatorFirstName,
        @Nullable String creatorLastName, @Nullable String creatorImageUrl) {
}
