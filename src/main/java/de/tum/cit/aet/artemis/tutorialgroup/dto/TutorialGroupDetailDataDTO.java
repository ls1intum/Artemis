package de.tum.cit.aet.artemis.tutorialgroup.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.tutorialgroup.util.RawTutorialGroupDTO;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupAttendance;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupDetailDataDTO(@NotNull Long id, @NotNull String title, @Nullable String language, @NotNull Boolean isOnline, @NotNull String tutorName,
        @NotNull String tutorLogin, @NotNull Long tutorId, @Nullable String tutorImageUrl, @Nullable Integer capacity, @Nullable String campus,
        @Nullable String additionalInformation, @Nullable Long groupChannelId, @Nullable Long tutorChatId, @Nullable List<TutorialGroupSessionDTO> sessions,
        @Nullable Double averageAttendance, @Nullable Integer attendancePercentage) {

    /**
     * Builds the detail data of a tutorial group. The attendance percentage is derived here from the average attendance and the capacity, the same way the overview list
     * derives it, see {@link TutorialGroupAttendance}.
     *
     * @param rawDto            the raw data of the tutorial group
     * @param sessions          the sessions of the tutorial group
     * @param tutorChatId       the id of the chat between the requesting user and the tutor, if there is one
     * @param averageAttendance the average attendance of the last sessions that took place, or {@code null} if there is none
     * @return the detail data
     */
    public static TutorialGroupDetailDataDTO from(RawTutorialGroupDTO rawDto, List<TutorialGroupSessionDTO> sessions, Long tutorChatId, @Nullable Double averageAttendance) {
        return new TutorialGroupDetailDataDTO(rawDto.groupId(), rawDto.title(), rawDto.language(), rawDto.isOnline(), rawDto.tutorName(), rawDto.tutorLogin(), rawDto.tutorId(),
                rawDto.tutorImageUrl(), rawDto.capacity(), rawDto.campus(), rawDto.additionalInformation(), rawDto.groupChannelId(), tutorChatId, sessions, averageAttendance,
                TutorialGroupAttendance.percentage(averageAttendance, rawDto.capacity()));
    }
}
