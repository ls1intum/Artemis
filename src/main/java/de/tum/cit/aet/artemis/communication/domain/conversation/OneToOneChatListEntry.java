package de.tum.cit.aet.artemis.communication.domain.conversation;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.CourseRole;

/**
 * One row of the course's direct-message list, containing a participant and at most one of their roles in that course.
 */
public record OneToOneChatListEntry(long chatId, ZonedDateTime creationDate, @Nullable ZonedDateTime lastMessageDate, @Nullable Long creatorId, @Nullable String creatorLogin,
        @Nullable String creatorFirstName, @Nullable String creatorLastName, @Nullable String creatorImageUrl, long memberId, String memberLogin, @Nullable String memberFirstName,
        @Nullable String memberLastName, @Nullable String memberImageUrl, @Nullable CourseRole memberRole) {
}
