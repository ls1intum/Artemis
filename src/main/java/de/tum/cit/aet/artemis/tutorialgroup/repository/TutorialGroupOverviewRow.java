package de.tum.cit.aet.artemis.tutorialgroup.repository;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupSummaryDTO.TutorialGroupSummaryScheduleDTO;

/** One tutorial group of the course overview with its tutor, its schedule and the id of its channel. */
public record TutorialGroupOverviewRow(long id, String title, @Nullable Integer capacity, @Nullable String campus, @Nullable String language,
        @Nullable String additionalInformation, Boolean isOnline, @Nullable Long tutorId, @Nullable String tutorLogin, @Nullable String tutorFirstName,
        @Nullable String tutorLastName, @Nullable String tutorImageUrl, @Nullable Long channelId, @Nullable Long scheduleId, @Nullable Integer dayOfWeek,
        @Nullable String startTime, @Nullable String endTime, @Nullable Integer repetitionFrequency, @Nullable String location, @Nullable String validFromInclusive,
        @Nullable String validToInclusive) {

    /** Returns the schedule, or null if the group has none. */
    public @Nullable TutorialGroupSummaryScheduleDTO schedule() {
        return scheduleId == null ? null
                : new TutorialGroupSummaryScheduleDTO(scheduleId, dayOfWeek, startTime, endTime, repetitionFrequency, location, validFromInclusive, validToInclusive);
    }
}
