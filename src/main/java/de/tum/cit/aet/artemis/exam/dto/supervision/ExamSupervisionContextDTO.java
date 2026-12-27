package de.tum.cit.aet.artemis.exam.dto.supervision;

import java.time.ZonedDateTime;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the staff of an exam needs to supervise it on site: the exam and its rooms.
 *
 * @param examId    the id of the exam
 * @param title     the title of the exam
 * @param startDate when the working time starts
 * @param endDate   when the working time ends
 * @param rooms     the rooms assigned to the exam, ordered by room number
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSupervisionContextDTO(@NotNull Long examId, @NotBlank String title, @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime endDate,
        @Nullable List<ExamSupervisionRoomDTO> rooms) {
}
