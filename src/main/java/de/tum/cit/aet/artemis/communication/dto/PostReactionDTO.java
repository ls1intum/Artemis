package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Database projection of a reaction on a post or an answer. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostReactionDTO(long postingId, long id, PostingAuthorRowDTO user, String emojiId, @Nullable ZonedDateTime creationDate) {

    /** @return only the identity and display name visible on a reaction */
    public ReactionResponseDTO toResponse() {
        return new ReactionResponseDTO(id, user.toNameReference(), emojiId, creationDate);
    }
}
