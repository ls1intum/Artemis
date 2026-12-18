package de.tum.cit.aet.artemis.exam.dto.supervision;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A room assigned to an exam, as the staff supervising the exam sees it.
 *
 * @param id           the id of the room
 * @param roomNumber   the number of the room
 * @param name         the name of the room
 * @param building     the building the room is in
 * @param studentCount the number of students seated in the room
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSupervisionRoomDTO(@NotNull Long id, @NotBlank String roomNumber, @NotBlank String name, @NotBlank String building, int studentCount) {
}
