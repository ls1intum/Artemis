package de.tum.cit.aet.artemis.notification.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The account defaults and selected course preset. A null preset means no choice yet, while zero means custom settings.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseNotificationPresetDTO(long userId, boolean testUser, @Nullable Short settingPreset) {
}
