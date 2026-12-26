package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Activity and feedback for messages in the window. Session counts also require creation in that window. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardMessageStatsDTO(long total, long uniqueUsers, long activeSessions, long llmMessages, long thumbsUp, long thumbsDown, long sessionsWithThumbsUp,
        long sessionsWithThumbsDown) {
}
