package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.AnswerPost;

/**
 * Database projection of an answer without its reactions.
 *
 * @param conversationId the conversation of the answered post, null for a post of a plagiarism case
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AnswerPostRowDTO(long id, long postId, @Nullable Long conversationId, PostingAuthorRowDTO author, @Nullable ZonedDateTime creationDate,
        @Nullable ZonedDateTime updatedDate, @Nullable String content, @Nullable Boolean resolvesPost, boolean hasForwardedMessages, boolean verified) {

    /** @return whether Iris wrote the answer and no tutor has approved it, so that students must not see it. See {@link AnswerPost#isUnverifiedIrisReply()} */
    public boolean isUnverifiedIrisReply() {
        return !verified && author.isBot();
    }
}
