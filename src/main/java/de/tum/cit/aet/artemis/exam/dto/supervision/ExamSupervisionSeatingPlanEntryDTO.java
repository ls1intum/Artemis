package de.tum.cit.aet.artemis.exam.dto.supervision;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A student on a seating plan.
 *
 * @param label the chosen identifier of the student, absent if the student has no value for it
 * @param seat  the seat of the student, absent if the student has a room but no seat
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSupervisionSeatingPlanEntryDTO(@Nullable String label, @Nullable String seat) {
}
