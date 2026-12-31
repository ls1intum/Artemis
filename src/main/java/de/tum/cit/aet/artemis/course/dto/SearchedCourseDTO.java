package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;

/**
 * The fields of a course that the global search needs to build its access filter and to rank and label its results. It is read from the database and never serialized.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SearchedCourseDTO(long id, String title, @Nullable ZonedDateTime endDate, CourseInformationSharingConfiguration courseInformationSharingConfiguration) {

    public static SearchedCourseDTO of(Course course) {
        return new SearchedCourseDTO(course.getId(), course.getTitle(), course.getEndDate(), course.getCourseInformationSharingConfiguration());
    }
}
