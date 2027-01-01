package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The seats of one exam room.
 *
 * @param examRoomId the id of the exam room
 * @param seats      the seats in the stored order
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomSeatsDTO(long examRoomId, List<ExamSeatDTO> seats) {
}
