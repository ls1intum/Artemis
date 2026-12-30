package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.Set;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The newest version of an exam room as the room overview and the import preview list it.
 *
 * @param roomNumber            the room number, which identifies the room
 * @param alternativeRoomNumber another number of the room, if it has one
 * @param name                  the name of the room
 * @param alternativeName       a short or alternative name of the room, if it has one
 * @param building              the building the room is in
 * @param numberOfSeats         the number of seats of the room, whatever their condition
 * @param layoutStrategies      the layouts of the room with their capacities, left out of the JSON when the room has none
 * @param numberOfExams         the number of exams that use a version of this room
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomDTO(@NotNull String roomNumber, @Nullable String alternativeRoomNumber, @NotNull String name, @Nullable String alternativeName, @NotNull String building,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int numberOfSeats, Set<ExamRoomLayoutStrategyDTO> layoutStrategies,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long numberOfExams) {
}
