package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One visible channel with the dates used by the sidebar. No linked entities are loaded. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ChannelListEntryDTO(long id, ZonedDateTime creationDate, ZonedDateTime lastMessageDate, Long creatorId, String creatorLogin, String creatorFirstName,
        String creatorLastName, String creatorImageUrl, String name, String description, String topic, boolean isPublic, boolean announcement, boolean archived, boolean courseWide,
        Long exerciseId, Long lectureId, Long examId, ZonedDateTime startDate, ZonedDateTime endDate) {
}
