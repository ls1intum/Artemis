package de.tum.cit.aet.artemis.exam.dto.supervision;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.supervision.SeatingPlanIdentifier;

/**
 * The seats of the students in one exam room, each labelled with a single identifier of the student.
 *
 * @param roomId     the id of the room
 * @param roomNumber the number of the room
 * @param roomName   the name of the room
 * @param identifier the identifier that the labels show
 * @param entries    one entry per student seated in the room, ordered by label
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSupervisionSeatingPlanDTO(@NotNull Long roomId, @NotBlank String roomNumber, @NotBlank String roomName, @NotNull SeatingPlanIdentifier identifier,
        @Nullable List<ExamSupervisionSeatingPlanEntryDTO> entries) {
}
