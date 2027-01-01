package de.tum.cit.aet.artemis.communication.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What decides, together with the membership in the conversation, whether a student may read a posting.
 *
 * @param visibleToStudents false for an Iris reply that no tutor has approved, and while the exercise or exam of the channel is hidden from students
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostingAccessDTO(long id, boolean visibleToStudents) {

    public static PostingAccessDTO of(PostRowDTO post, @Nullable PostingConversationRowDTO conversation) {
        return new PostingAccessDTO(post.id(), conversation != null && conversation.isVisibleToStudents());
    }

    public static PostingAccessDTO of(AnswerPostRowDTO answer, @Nullable PostingConversationRowDTO conversation) {
        return new PostingAccessDTO(answer.id(), !answer.isUnverifiedIrisReply() && conversation != null && conversation.isVisibleToStudents());
    }
}
