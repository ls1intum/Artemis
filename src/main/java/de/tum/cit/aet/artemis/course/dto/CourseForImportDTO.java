package de.tum.cit.aet.artemis.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseRelation;

/**
 * DTO containing {@link Course} information.
 *
 * @param testCourse whether the course is a test course
 * @param relation   how the course relates to the course the material is imported into, {@link CourseRelation#OTHER} if it is not known
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseForImportDTO(long id, String title, String shortName, String semester, boolean testCourse, CourseRelation relation) {

    public CourseForImportDTO(Course course, CourseRelation relation) {
        this(course.getId(), course.getTitle(), course.getShortName(), course.getSemester(), course.isTestCourse(), relation);
    }
}
