package de.tum.cit.aet.artemis.exam.dto.supervision;

import jakarta.validation.constraints.NotBlank;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A student registered for an exam with the identifiers a seating plan can show and the planned and actual room and seat.
 *
 * @param login              the login of the student
 * @param firstName          the first name of the student
 * @param lastName           the last name of the student
 * @param registrationNumber the registration number of the student
 * @param plannedRoom        the room number the student was distributed to
 * @param plannedSeat        the seat the student was distributed to
 * @param actualRoom         the room number the student actually sits in, if it differs from the planned one
 * @param actualSeat         the seat the student actually sits on, if it differs from the planned one
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSupervisionStudentLocationDTO(@NotBlank String login, @Nullable String firstName, @Nullable String lastName, @Nullable String registrationNumber,
        @Nullable String plannedRoom, @Nullable String plannedSeat, @Nullable String actualRoom, @Nullable String actualSeat) {
}
