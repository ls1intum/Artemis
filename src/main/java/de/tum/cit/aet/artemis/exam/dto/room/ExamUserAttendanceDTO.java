package de.tum.cit.aet.artemis.exam.dto.room;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Attendance data without user accounts, email addresses or exam details. Image paths are stored file names. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamUserAttendanceDTO(long id, String login, String firstName, String lastName, String registrationNumber, String studentImagePath, boolean didCheckImage,
        boolean didCheckName, boolean didCheckRegistrationNumber, boolean didCheckLogin, String signingImagePath, String plannedRoom, String plannedSeat, String actualRoom,
        String actualSeat) {
}
