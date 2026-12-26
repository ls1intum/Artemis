package de.tum.cit.aet.artemis.communication.domain.conversation;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.CourseRole;

/**
 * One row of the course's direct and group chat list, containing a participant and at most one of their roles in that course.
 */
public record ChatListEntry(long chatId, ZonedDateTime creationDate, @Nullable ZonedDateTime lastMessageDate, @Nullable Long creatorId, @Nullable String creatorLogin,
        @Nullable String creatorFirstName, @Nullable String creatorLastName, @Nullable String creatorImageUrl, long memberId, String memberLogin, @Nullable String memberFirstName,
        @Nullable String memberLastName, @Nullable String memberImageUrl, @Nullable CourseRole memberRole, boolean groupChat, @Nullable String groupName) {
}
