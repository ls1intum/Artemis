package de.tum.cit.aet.artemis.notification.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.notification.domain.GlobalNotificationType;

/** An explicitly stored preference, before applying defaults for missing notification types. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record GlobalNotificationPreferenceDTO(GlobalNotificationType notificationType, boolean enabled) {
}
