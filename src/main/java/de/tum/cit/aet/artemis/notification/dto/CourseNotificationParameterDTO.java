package de.tum.cit.aet.artemis.notification.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One placeholder with its owning notification ID so that a page of notifications can share a parameter query.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseNotificationParameterDTO(long notificationId, String key, String value) {
}
