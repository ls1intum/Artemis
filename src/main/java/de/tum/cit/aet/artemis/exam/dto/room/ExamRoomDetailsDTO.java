package de.tum.cit.aet.artemis.exam.dto.room;

import java.util.List;
import java.util.Set;

import jakarta.validation.constraints.NotBlank;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The newest version of an exam room with its seating plan.
 * <p>
 * Empty collections are left out of the JSON, so the specification marks them as optional.
 *
 * @param roomNumber            the room number, which identifies the room
 * @param alternativeRoomNumber another number of the room, if it has one
 * @param name                  the name of the room
 * @param alternativeName       a short or alternative name of the room, if it has one
 * @param building              the building the room is in
 * @param rows                  the rows of seats, from the front row to the back row
 * @param layoutStrategies      the layouts of the room with their capacities
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomDetailsDTO(@NotBlank String roomNumber, @Nullable String alternativeRoomNumber, @NotBlank String name, @Nullable String alternativeName,
        @NotBlank String building, List<ExamRoomRowDTO> rows, Set<ExamRoomLayoutStrategyDTO> layoutStrategies) {
}
