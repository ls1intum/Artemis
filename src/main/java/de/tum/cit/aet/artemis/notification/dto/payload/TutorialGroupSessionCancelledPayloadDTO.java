package de.tum.cit.aet.artemis.notification.dto.payload;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The payload of the tutorial group session cancelled notification.
 *
 * @param groupTitle       the title of the tutorial group
 * @param groupId          the tutorial group involved
 * @param sessionDates     when the cancelled sessions would have started, formatted in the time zone of the course and separated by commas
 * @param notificationText why the sessions were cancelled, absent when no reason was given
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupSessionCancelledPayloadDTO(@Nullable String groupTitle, @Nullable Long groupId, @Nullable String sessionDates, @Nullable String notificationText)
        implements CourseNotificationPayloadDTO {
}
