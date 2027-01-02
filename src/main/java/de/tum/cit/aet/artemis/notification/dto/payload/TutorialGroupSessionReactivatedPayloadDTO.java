package de.tum.cit.aet.artemis.notification.dto.payload;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The payload of the tutorial group session reactivated notification.
 *
 * @param groupTitle   the title of the tutorial group
 * @param groupId      the tutorial group involved
 * @param sessionDates when the sessions start, formatted in the time zone of the course and separated by commas
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupSessionReactivatedPayloadDTO(@Nullable String groupTitle, @Nullable Long groupId, @Nullable String sessionDates)
        implements CourseNotificationPayloadDTO {
}
