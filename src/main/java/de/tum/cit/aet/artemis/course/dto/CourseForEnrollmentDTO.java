package de.tum.cit.aet.artemis.course.dto;

import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The limited course information shown before a user enrolls.
 *
 * @param id                            the course identifier
 * @param title                         the course title
 * @param description                   the optional course description
 * @param semester                      the optional semester label
 * @param enrollmentConfirmationMessage the optional confirmation message
 * @param prerequisites                 the prerequisites of the course
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseForEnrollmentDTO(long id, String title, @Nullable String description, @Nullable String semester, @Nullable String enrollmentConfirmationMessage,
        Set<CoursePrerequisiteDTO> prerequisites) {

    /**
     * Maps a course and its prerequisites for enrollment.
     *
     * @param course        the course to map
     * @param prerequisites the prerequisites of the course
     * @return the enrollment response
     */
    public static CourseForEnrollmentDTO of(EnrollableCourseDTO course, Set<CoursePrerequisiteDTO> prerequisites) {
        return new CourseForEnrollmentDTO(course.id(), course.title(), course.description(), course.semester(), course.enrollmentConfirmationMessage(), prerequisites);
    }
}
