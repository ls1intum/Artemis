package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A row of seats of an exam room: all seats with the same y coordinate.
 *
 * @param label the label of the row, absent if the seats of the row carry no common row label
 * @param y     the y coordinate of the row; a greater value is further from the front
 * @param seats the seats of the row, from left to right
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomRowDTO(@Nullable String label, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double y, List<ExamRoomSeatDTO> seats) {
}
