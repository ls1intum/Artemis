package de.tum.cit.aet.artemis.exam.dto.room;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.room.SeatCondition;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A seat of a row of an exam room.
 *
 * @param label     the label of the seat within its row, absent if the seat has none
 * @param condition the condition of the seat
 * @param x         the x coordinate of the seat
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomSeatDTO(@Nullable String label, @NotNull SeatCondition condition, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) double x) {
}
