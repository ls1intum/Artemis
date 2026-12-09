package de.tum.cit.aet.artemis.exam.dto.supervision;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The planned and the actual room and seat of a student registered for an exam.
 *
 * @param plannedRoom the room number the student was distributed to
 * @param plannedSeat the seat the student was distributed to
 * @param actualRoom  the room number the student actually sits in, if it differs from the planned one
 * @param actualSeat  the seat the student actually sits on, if it differs from the planned one
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSupervisionStudentLocationDTO(@Nullable String plannedRoom, @Nullable String plannedSeat, @Nullable String actualRoom, @Nullable String actualSeat) {
}
