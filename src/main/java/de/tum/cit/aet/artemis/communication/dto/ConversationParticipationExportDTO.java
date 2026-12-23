package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Conversation label and membership settings for a personal data export. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ConversationParticipationExportDTO(String courseTitle, String conversationType, String conversationName, @Nullable Boolean moderator, boolean muted, boolean hidden,
        boolean favorite, @Nullable ZonedDateTime lastRead) {
}
