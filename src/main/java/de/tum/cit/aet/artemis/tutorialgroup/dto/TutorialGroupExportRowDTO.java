package de.tum.cit.aet.artemis.tutorialgroup.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One group with its optional schedule for the instructor export. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupExportRowDTO(long id, String title, @Nullable Integer dayOfWeek, @Nullable String startTime, @Nullable String endTime, @Nullable String location,
        @Nullable String campus, @Nullable String language, @Nullable String additionalInformation, @Nullable Integer capacity, @Nullable Boolean isOnline) {
}
