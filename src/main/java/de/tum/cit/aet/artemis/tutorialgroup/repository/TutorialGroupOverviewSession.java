package de.tum.cit.aet.artemis.tutorialgroup.repository;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSessionStatus;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupFreePeriodDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupSummaryDTO.TutorialGroupSummarySessionDTO;

/** One session of a tutorial group, used to find the next session and to compute the average attendance in the course overview. */
public record TutorialGroupOverviewSession(long tutorialGroupId, long id, ZonedDateTime start, ZonedDateTime end, @Nullable TutorialGroupSessionStatus status,
        @Nullable String statusExplanation, @Nullable String location, @Nullable Integer attendanceCount, @Nullable Long freePeriodId, @Nullable ZonedDateTime freePeriodStart,
        @Nullable ZonedDateTime freePeriodEnd, @Nullable String freePeriodReason) {

    /** Returns the session as the overview shows it. */
    public TutorialGroupSummarySessionDTO toSummary() {
        var freePeriod = freePeriodId == null ? null : new TutorialGroupFreePeriodDTO(freePeriodId, freePeriodStart, freePeriodEnd, freePeriodReason);
        return new TutorialGroupSummarySessionDTO(id, start, end, status, statusExplanation, location, freePeriod, attendanceCount);
    }
}
