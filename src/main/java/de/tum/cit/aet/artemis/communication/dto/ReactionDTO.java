package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.Reaction;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A reaction on a posting.
 *
 * <p>
 * {@code relatedPostId} does not identify a posting on its own: {@link de.tum.cit.aet.artemis.communication.domain.Post} and
 * {@link de.tum.cit.aet.artemis.communication.domain.AnswerPost} are numbered independently, so the same value regularly exists in both. Clients
 * send {@code postingType} to say which one they mean. It is optional so that clients released before it existed keep working, and the server
 * falls back to resolving the id within the course.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ReactionDTO(@Schema(description = "Set only in responses. The server refuses a new reaction with an ID.") Long id, AuthorDTO user, ZonedDateTime creationDate,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotBlank String emojiId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "ID of the message or answer") @Positive long relatedPostId,
        @Schema(description = "Whether relatedPostId belongs to a message or an answer. Required if a message and an answer in the course both have this ID. Always set in responses.") PostingType postingType) {

    /**
     * Maps a Reaction entity to a ReactionDTO for data transfer to clients.
     *
     * @param reaction the Reaction entity to map from
     */
    public ReactionDTO(Reaction reaction) {
        this(reaction.getId(), AuthorDTO.fromUser(reaction.getUser()), reaction.getCreationDate(), reaction.getEmojiId(), relatedPostIdOrThrow(reaction),
                reaction.getAnswerPost() != null ? PostingType.ANSWER : PostingType.POST);
    }

    static ReactionDTO of(PostReactionDTO reaction, PostingType postingType) {
        return new ReactionDTO(reaction.id(), reaction.user().toAuthor(), reaction.creationDate(), reaction.emojiId(), reaction.postingId(), postingType);
    }

    /**
     * Determines the related post-ID for the reaction
     *
     * @param reaction the Reaction entity
     * @return the ID of the associated Post or AnswerPost
     * @throws BadRequestAlertException if neither association exists
     */
    private static long relatedPostIdOrThrow(Reaction reaction) {
        if (reaction.getPost() != null) {
            return reaction.getPost().getId();
        }
        if (reaction.getAnswerPost() != null) {
            return reaction.getAnswerPost().getId();
        }
        throw new BadRequestAlertException("Reaction must be associated with a Post or AnswerPost.", "reaction", "missingAssociation");
    }
}
