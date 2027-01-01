package de.tum.cit.aet.artemis.tutorialgroup.dto;

import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupSessionStatus;

/**
 * REST response payload for the tutorial group overview list of a course.
 * <p>
 * {@code TutorialGroupService.findAllForCourse} decides what the requesting user may see. The tutor, the number of registered users and
 * the course title are private and stay empty for users who do not have managing rights for the tutorial group. Course staff see the tutor
 * name and the number of registered users of every group, which the management overview needs to tell the groups apart and to show their capacity.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupSummaryDTO(Long id, String title, @Nullable Integer capacity, @Nullable String campus, @Nullable String language, @Nullable String additionalInformation,
        Boolean isOnline, @Nullable TutorialGroupSummaryScheduleDTO tutorialGroupSchedule, @Nullable List<TutorialGroupSummarySessionDTO> tutorialGroupSessions,
        @Nullable ChannelDTO channel, @Nullable Boolean isUserRegistered, @Nullable Boolean isUserTutor, @Nullable Integer numberOfRegisteredUsers,
        @Nullable Boolean capacityReached, @Nullable String teachingAssistantName, @Nullable Long teachingAssistantId, @Nullable String teachingAssistantImageUrl,
        @Nullable String courseTitle, @Nullable TutorialGroupSummarySessionDTO nextSession, @Nullable Double averageAttendance, @Nullable Integer attendancePercentage) {

    /**
     * The recurring schedule a tutorial group's sessions are generated from.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TutorialGroupSummaryScheduleDTO(Long id, @Nullable Integer dayOfWeek, @Nullable String startTime, @Nullable String endTime, @Nullable Integer repetitionFrequency,
            @Nullable String location, @Nullable String validFromInclusive, @Nullable String validToInclusive) {
    }

    /**
     * A single tutorial group session as exposed in the overview list, optionally annotated with the
     * free period that cancelled it.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TutorialGroupSummarySessionDTO(Long id, @Nullable ZonedDateTime start, @Nullable ZonedDateTime end, @Nullable TutorialGroupSessionStatus status,
            @Nullable String statusExplanation, @Nullable String location, @Nullable TutorialGroupFreePeriodDTO tutorialGroupFreePeriod, @Nullable Integer attendanceCount) {
    }
}
