package de.tum.cit.aet.artemis.notification.dto.payload;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The payload of the tutorial group session cancelled notification.
 *
 * @param groupTitle       the title of the tutorial group
 * @param groupId          the tutorial group involved
 * @param sessionDate      when the session would have started, formatted in the time zone of the course
 * @param notificationText why the session was cancelled, absent when no reason was given
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupSessionCancelledPayloadDTO(@Nullable String groupTitle, @Nullable Long groupId, @Nullable String sessionDate, @Nullable String notificationText)
        implements CourseNotificationPayloadDTO {
}
