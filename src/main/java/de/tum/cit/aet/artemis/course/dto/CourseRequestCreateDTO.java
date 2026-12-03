package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The data of a course request, used both to create a request and to edit a pending one.
 *
 * @param gradeRelevant        whether the results of the course count towards official grades. A test course can never be grade relevant. When omitted, it defaults to
 *                                 {@code true} for a regular course and to {@code false} for a test course.
 * @param additionalTestCourse whether accepting the request also creates a test course next to the requested course. It is not available for a request that is a test course
 *                                 itself.
 * @param previousCourseId     the earlier instance of the same recurring course, null if there is none. The requester must be at least an editor of it, and it is no test
 *                                 course. Accepting the request puts the new course into the series of the previous course. A test course cannot have one.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseRequestCreateDTO(@NotBlank @Size(max = 255) String title, @NotBlank @Size(max = 255) String shortName, @NotBlank @Size(max = 25) String semester,
        @NotNull ZonedDateTime startDate, @NotNull ZonedDateTime endDate, boolean testCourse, @Nullable Boolean gradeRelevant, @NotBlank String reason,
        boolean additionalTestCourse, @Nullable Long previousCourseId) {

    /**
     * Creates the data of a request that continues no earlier course.
     */
    public CourseRequestCreateDTO(String title, String shortName, String semester, ZonedDateTime startDate, ZonedDateTime endDate, boolean testCourse,
            @Nullable Boolean gradeRelevant, String reason, boolean additionalTestCourse) {
        this(title, shortName, semester, startDate, endDate, testCourse, gradeRelevant, reason, additionalTestCourse, null);
    }
}
