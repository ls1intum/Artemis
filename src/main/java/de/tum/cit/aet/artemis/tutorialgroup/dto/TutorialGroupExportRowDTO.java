package de.tum.cit.aet.artemis.tutorialgroup.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One group and its optional schedule, repeated per registration only when the instructor requests students. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupExportRowDTO(long id, String title, @Nullable Integer dayOfWeek, @Nullable String startTime, @Nullable String endTime, @Nullable String location,
        @Nullable String campus, @Nullable String language, @Nullable String additionalInformation, @Nullable Integer capacity, @Nullable Boolean isOnline,
        @Nullable Long studentId, @Nullable String registrationNumber, @Nullable String firstName, @Nullable String lastName) {
}
