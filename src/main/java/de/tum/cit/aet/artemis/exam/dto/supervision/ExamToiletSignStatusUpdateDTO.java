package de.tum.cit.aet.artemis.exam.dto.supervision;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignStatus;

/**
 * The state a room sets on the toilet signs of its group.
 *
 * @param status the new state
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamToiletSignStatusUpdateDTO(@NotNull ToiletSignStatus status) {
}
