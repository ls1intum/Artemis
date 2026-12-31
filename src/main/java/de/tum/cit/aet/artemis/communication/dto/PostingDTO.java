package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Posting;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A saved message or answer.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostingDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AuthorDTO author,
        ZonedDateTime creationDate, ZonedDateTime updatedDate, String content, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @JsonProperty("isSaved") boolean isSaved,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SavedPostStatus savedPostStatus, List<ReactionDTO> reactions,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) PostingConversationDTO conversation, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) PostingType postingType,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "ID of the message, or of the message that the answer belongs to") Long referencePostId) {

    public PostingDTO(Posting post, boolean isSaved, SavedPostStatus savedPostStatus) {
        this(post.getId(), new AuthorDTO(post.getAuthor()), post.getCreationDate(), post.getUpdatedDate(), post.getContent(), isSaved, savedPostStatus,
                post.getReactions().stream().map(ReactionDTO::new).toList(), new PostingConversationDTO(post.getConversation()), getSavedPostType(post), getReferencePostId(post));
    }

    static PostingType getSavedPostType(Posting posting) {
        if (posting instanceof AnswerPost) {
            return PostingType.ANSWER;
        }
        else {
            return PostingType.POST;
        }
    }

    static Long getReferencePostId(Posting posting) {
        if (posting instanceof AnswerPost) {
            return ((AnswerPost) posting).getPost().getId();
        }
        else {
            return posting.getId();
        }
    }
}
