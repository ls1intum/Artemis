package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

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

    /**
     * @param post         the saved post
     * @param conversation the conversation of the post
     * @param reactions    the reactions on the post
     * @param status       the status under which the user saved the post
     * @return the saved post
     */
    public static PostingDTO of(PostRowDTO post, PostingConversationRowDTO conversation, List<PostReactionDTO> reactions, SavedPostStatus status) {
        return new PostingDTO(post.id(), post.author().toAuthor(), post.creationDate(), post.updatedDate(), post.content(), true, status,
                reactions.stream().map(reaction -> ReactionDTO.of(reaction, PostingType.POST)).toList(), PostingConversationDTO.of(conversation), PostingType.POST, post.id());
    }

    /**
     * @param answer       the saved answer
     * @param conversation the conversation of the answered post
     * @param reactions    the reactions on the answer
     * @param status       the status under which the user saved the answer
     * @return the saved answer
     */
    public static PostingDTO of(AnswerPostRowDTO answer, PostingConversationRowDTO conversation, List<PostReactionDTO> reactions, SavedPostStatus status) {
        return new PostingDTO(answer.id(), answer.author().toAuthor(), answer.creationDate(), answer.updatedDate(), answer.content(), true, status,
                reactions.stream().map(reaction -> ReactionDTO.of(reaction, PostingType.ANSWER)).toList(), PostingConversationDTO.of(conversation), PostingType.ANSWER,
                answer.postId());
    }
}
