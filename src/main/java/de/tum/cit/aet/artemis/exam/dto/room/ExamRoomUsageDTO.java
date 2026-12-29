package de.tum.cit.aet.artemis.exam.dto.room;

import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * How many exams use a version of an exam room.
 *
 * @param roomNumber    the room number
 * @param numberOfExams the number of distinct exams that use any version of the room
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomUsageDTO(@NotBlank String roomNumber, long numberOfExams) {
}
