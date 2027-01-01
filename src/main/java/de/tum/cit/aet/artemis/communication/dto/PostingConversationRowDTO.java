package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;

/**
 * Database projection of the conversation of a posting.
 *
 * @param type         the type in the form of {@link ConversationRefDTO#type()}
 * @param name         the name of a channel or a group chat
 * @param examExercise whether the exercise of the channel belongs to an exam, which hides the channel from students
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostingConversationRowDTO(long id, long courseId, String type, @Nullable String name, @Nullable Boolean isPublic, @Nullable Boolean isAnnouncementChannel,
        @Nullable Boolean isArchived, @Nullable Boolean isCourseWide, @Nullable ZonedDateTime lastMessageDate, @Nullable Long exerciseId,
        @Nullable ZonedDateTime exerciseReleaseDate, boolean examExercise, @Nullable Long examId, @Nullable ZonedDateTime examVisibleDate) {

    /** @return false while the exercise or exam of the channel is hidden from students. Follows {@link Channel#isVisibleToStudents()} */
    public boolean isVisibleToStudents() {
        if (exerciseId != null) {
            return !examExercise && (exerciseReleaseDate == null || exerciseReleaseDate.isBefore(ZonedDateTime.now()));
        }
        return examId == null || (examVisibleDate != null && examVisibleDate.isBefore(ZonedDateTime.now()));
    }

    public ConversationRefDTO toReference() {
        return new ConversationRefDTO(id, type, name, isPublic, isAnnouncementChannel, isArchived, isCourseWide, lastMessageDate);
    }
}
