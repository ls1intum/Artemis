package de.tum.cit.aet.artemis.exam.dto.room;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;

// @formatter:off
@JsonInclude(JsonInclude.Include.NON_EMPTY)
record ExamRoomForAttendanceCheckerDTO(
    long id,
    @NotBlank String roomNumber,
    @Nullable String alternativeRoomNumber,
    @NotBlank String name,
    @Nullable String alternativeName,
    @NotBlank String building,
    @NotNull List<ExamSeatDTO> seats
) {
    static ExamRoomForAttendanceCheckerDTO from(ExamRoom examRoom) {
        return new ExamRoomForAttendanceCheckerDTO(
            examRoom.getId(),
            examRoom.getRoomNumber(),
            examRoom.getAlternativeRoomNumber(),
            examRoom.getName(),
            examRoom.getAlternativeName(),
            examRoom.getBuilding(),
            examRoom.getSeats()
        );
    }
}

@JsonInclude(JsonInclude.Include.NON_EMPTY)
record ExamUserLocationDTO(
    @Nullable Long roomId,  // null if legacy version
    @NotBlank String roomNumber,  // examUser.plannedRoom if legacy version
    @NotBlank String seatName  // examUser.plannedSeat if legacy version
) {
    static Map<String, Map<String, ExamUserLocationDTO>> index(Set<ExamRoom> rooms) {
        Map<String, Map<String, ExamUserLocationDTO>> locations = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (var room : rooms) {
            var seats = locations.computeIfAbsent(room.getRoomNumber(), key -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER));
            for (var seat : room.getSeats()) {
                seats.putIfAbsent(seat.name(), new ExamUserLocationDTO(room.getId(), room.getRoomNumber(), seat.name()));
            }
        }
        return locations;
    }

    static ExamUserLocationDTO resolve(Map<String, Map<String, ExamUserLocationDTO>> locations, String room, String seat) {
        var location = locations.getOrDefault(room, Map.of()).get(seat);
        // Legacy assignments can coexist with managed rooms in the same exam.
        return location != null ? location : new ExamUserLocationDTO(null, room, seat);
    }
}

// The e-mail address is not needed to check the attendance, so it is not sent to the teaching assistants operating the app
@JsonInclude(JsonInclude.Include.NON_EMPTY)
record ExamUserWithExamRoomAndSeatDTO (
    @NotBlank @Size(max = 50) String login,
    // Names are nullable because not everyone has a first and/or last name
    @Nullable @Size(max = 50) String firstName,
    @Nullable @Size(max = 50) String lastName,
    @Nullable @Size(max = 10) String registrationNumber,
    @Nullable String imageUrl,
    boolean didCheckImage,
    boolean didCheckName,
    boolean didCheckRegistrationNumber,
    boolean didCheckLogin,
    @Nullable String signingImagePath,
    @NotNull ExamUserLocationDTO plannedLocation,
    @Nullable ExamUserLocationDTO actualLocation
) {
    static ExamUserWithExamRoomAndSeatDTO from(ExamUserAttendanceDTO user, Map<String, Map<String, ExamUserLocationDTO>> locations) {
        var planned = ExamUserLocationDTO.resolve(locations,
                StringUtils.hasText(user.plannedRoom()) ? user.plannedRoom() : "No Room set",
                StringUtils.hasText(user.plannedSeat()) ? user.plannedSeat() : "No Seat set");
        var actual = user.actualRoom() == null || user.actualSeat() == null ? null
                : ExamUserLocationDTO.resolve(locations, user.actualRoom(), user.actualSeat());
        return new ExamUserWithExamRoomAndSeatDTO(
            user.login(), user.firstName(), user.lastName(), user.registrationNumber(),
            ServedFileUrl.examUserImage(user.id(), user.studentImagePath()),
            user.didCheckImage(), user.didCheckName(), user.didCheckRegistrationNumber(), user.didCheckLogin(),
            ServedFileUrl.examUserSignature(user.id(), user.signingImagePath()), planned, actual
        );
    }
}

/**
 * DTO containing all relevant information for the attendance checker app.
 * This DTO and all its children are exclusively sent from the server to the client.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AttendanceCheckerAppExamInformationDTO(
    long examId,
    @NotBlank String examTitle,
    @NotNull ZonedDateTime startDate,
    @NotNull ZonedDateTime endDate,
    @NotNull ExamMode examMode,
    long courseId,
    @NotBlank String courseTitle,
    @Nullable Set<ExamRoomForAttendanceCheckerDTO> examRoomsUsedInExam,  // not sent for the legacy version, which has no rooms
    @NotEmpty Set<ExamUserWithExamRoomAndSeatDTO> examUsersWithExamRoomAndSeat
) {
    /**
     * Create an AttendanceCheckerAppExamInformationDTO from the given exam and its rooms
     *
     * @param exam the exam
     * @param examRooms the rooms used in the exam
     * @param examUsers the registered students
     * @return information for the attendance checker app
     */
    public static AttendanceCheckerAppExamInformationDTO from(Exam exam, Set<ExamRoom> examRooms, List<ExamUserAttendanceDTO> examUsers) {
        var locations = ExamUserLocationDTO.index(examRooms);
        return new AttendanceCheckerAppExamInformationDTO(
            exam.getId(),
            exam.getTitle(),
            exam.getStartDate(),
            exam.getEndDate(),
            exam.getExamMode(),
            exam.getCourse().getId(),
            exam.getCourse().getTitle(),
            examRooms.stream().map(ExamRoomForAttendanceCheckerDTO::from).collect(Collectors.toSet()),
            examUsers.stream().map(user -> ExamUserWithExamRoomAndSeatDTO.from(user, locations)).collect(Collectors.toSet())
        );
    }
}
// @formatter:on
