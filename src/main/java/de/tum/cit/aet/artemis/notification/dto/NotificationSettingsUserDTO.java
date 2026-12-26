package de.tum.cit.aet.artemis.notification.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Notification settings need only the account ID and whether the account uses the test user defaults.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record NotificationSettingsUserDTO(long id, boolean testUser) {
}
