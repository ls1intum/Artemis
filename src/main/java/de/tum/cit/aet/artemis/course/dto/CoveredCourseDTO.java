package de.tum.cit.aet.artemis.course.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * The fields of a course that the ingestion coverage of the global search reports. It is read from the database and never serialized. The names are those of the attributes of
 * {@link Course}, because the derived queries select them by name.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CoveredCourseDTO(long id, String title, ZonedDateTime startDate, ZonedDateTime endDate, String semester) {

    public static CoveredCourseDTO of(Course course) {
        return new CoveredCourseDTO(course.getId(), course.getTitle(), course.getStartDate(), course.getEndDate(), course.getSemester());
    }
}
