package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The columns of a course that decide whether a user may enroll in it, and those that are shown before enrolling. It is read from the database and never serialized.
 *
 * @param id                            the course identifier
 * @param title                         the course title
 * @param description                   the optional course description
 * @param semester                      the optional semester label
 * @param enrollmentConfirmationMessage the optional confirmation message
 * @param enrollmentEnabled             whether enrollment is enabled, if configured
 * @param enrollmentStartDate           the optional start of the enrollment period
 * @param enrollmentEndDate             the optional end of the enrollment period
 * @param onlineCourse                  whether this is an online course, if configured
 * @param limitedToOtherOrganizations   whether the course is limited to organizations of which the user is not a member
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record EnrollableCourseDTO(long id, String title, @Nullable String description, @Nullable String semester, @Nullable String enrollmentConfirmationMessage,
        @Nullable Boolean enrollmentEnabled, @Nullable ZonedDateTime enrollmentStartDate, @Nullable ZonedDateTime enrollmentEndDate, @Nullable Boolean onlineCourse,
        boolean limitedToOtherOrganizations) {
}
