package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.Set;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An exam room as listed in the exam room overview. Only sent from server to client.
 *
 * @param roomNumber       the room number
 * @param name             the name of the room
 * @param building         the building of the room
 * @param numberOfSeats    the number of seats in the room
 * @param layoutStrategies left out of the JSON when the room has no layout strategies because of the {@code JsonInclude.Include.NON_EMPTY}, so the specification marks
 *                             it as optional
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomDTO(@NotNull String roomNumber, @NotNull String name, @NotNull String building, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int numberOfSeats,
        Set<ExamRoomLayoutStrategyDTO> layoutStrategies) {
}
